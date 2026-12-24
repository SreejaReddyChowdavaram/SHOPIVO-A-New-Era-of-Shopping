"""
SHOPIVO Sprint 47 — Inductive Merchant, Product & Combined Cold-Start Evaluation.

Implements Phases G, H, I, J using stratified entity isolation (no ID sorting)
and 3-seed evaluation across LightGBM, HGT, LayerNorm GraphSAGE, HGT+LGB,
SAGE+LGB, and cold-start fallback mechanisms.
"""

from __future__ import annotations

from pathlib import Path
from typing import Any, Dict, List, Sequence, Set, Tuple

import lightgbm as lgb
import numpy as np
import pandas as pd
import torch

from src.evaluation.graph_calibration import _sigmoid
from src.graph.hin_builder import build_hin_graph, load_hin_tables
from src.models.graph.graph_embeddings import extract_order_embeddings
from src.models.graph.graph_model_utils import (
    extract_order_features_for_tabular,
    extract_order_split_mask,
    get_input_dims,
)
from src.models.graph.hetero_graphsage_model import HeteroGraphSAGEClassifier
from src.models.graph.hgt_fraud_model import HGTFraudClassifier
from src.training.graph_training import _select_validation_threshold
from src.training.sprint44_fusion import train_stabilized_graph_model
from src.training.sprint45_cold_start import compute_extended_metrics
from src.training.sprint46_stratified_cold_start import (
    _aggregate_seed_metrics,
    sample_stratified_entities,
    validate_cold_start_split,
)


def _eval_inductive_split(
    tables: Dict[str, pd.DataFrame],
    unseen_order_ids: Set[str],
    scenario_name: str,
    description: str,
    dataset_hash: str,
    seeds: Sequence[int] = (42, 123, 2026),
    include_fallbacks: bool = True,
) -> Dict[str, Any]:
    orders = tables["nodes/orders.csv"]
    labels = tables["labels/fraud_labels.csv"]
    labels["split"] = orders["split"]

    split_check = validate_cold_start_split(orders, labels)
    if split_check["status"] != "VALID":
        return {"scenario": scenario_name, "status": "INVALID", "split_validation": split_check}

    tr_cut = str(orders.loc[orders["split"] == "train", "timestamp"].max())
    va_cut = str(orders.loc[orders["split"] == "val", "timestamp"].max())
    te_cut = str(orders["timestamp"].max())

    snaps = {
        "train": build_hin_graph(tables, cutoff_ts=tr_cut),
        "val": build_hin_graph(tables, cutoff_ts=va_cut),
        "test": build_hin_graph(tables, cutoff_ts=te_cut),
    }

    tr_g, _ = snaps["train"]
    test_g, test_maps = snaps["test"]
    in_dims = get_input_dims(tr_g)
    test_mask = extract_order_split_mask(test_g, "test")
    inv_test = {idx: oid for oid, idx in test_maps["order"].items()}
    test_oids = [inv_test[i] for i in torch.where(test_mask)[0].tolist()]
    is_unseen = np.array([oid in unseen_order_ids for oid in test_oids], dtype=bool)
    y_test = test_g["order"].y[test_mask].cpu().numpy()

    runs: Dict[str, Dict[str, List[Dict[str, Any]]]] = {
        m: {"overall": [], "unseen": [], "seen": []}
        for m in ("lightgbm", "hgt", "layernorm_graphsage", "hgt_emb_lightgbm", "graphsage_emb_lightgbm")
    }

    fallback_summary: Dict[str, Any] = {}

    for s in seeds:
        tab = extract_order_features_for_tabular(snaps)
        X_tr, y_tr = tab["train"]
        X_va, y_va = tab["val"]
        X_te_raw = test_g["order"].x[test_mask].cpu().numpy()
        clf = lgb.LGBMClassifier(n_estimators=100, learning_rate=0.05, num_leaves=15, class_weight="balanced", random_state=s, verbose=-1)
        clf.fit(X_tr, y_tr)
        th_lgb = _select_validation_threshold(y_va, clf.predict_proba(X_va)[:, 1])
        p_lgb = clf.predict_proba(X_te_raw)[:, 1]

        hgt = HGTFraudClassifier(tr_g.metadata(), in_dims, hidden_channels=48, num_heads=2, num_layers=2, dropout=0.25)
        hgt_r = train_stabilized_graph_model(hgt, snaps, epochs=18, lr=0.006, grad_clip=1.0, seed=s)
        p_hgt = _sigmoid(hgt_r["test_logits"])

        sage = HeteroGraphSAGEClassifier(tr_g.metadata(), in_dims, hidden_channels=48, num_layers=2, dropout=0.25, use_layer_norm=True)
        sage_r = train_stabilized_graph_model(sage, snaps, epochs=18, lr=0.005, grad_clip=1.0, seed=s)
        p_sage = _sigmoid(sage_r["test_logits"])

        def _fus(gnn: torch.nn.Module, tag: str):
            emb = extract_order_embeddings(gnn, snaps, tag, dataset_hash, s)
            def _xy(sp: str, target_oids=None):
                g, nm = snaps[sp]
                oids = target_oids if target_oids is not None else emb["splits"][sp]["order_ids"]
                emap = {o: idx for idx, o in enumerate(emb["splits"][sp]["order_ids"])}
                gi = [nm["order"][o] for o in oids]
                ei = [emap[o] for o in oids]
                return np.hstack([g["order"].x.cpu().numpy()[gi], emb["splits"][sp]["embeddings"][ei]]), g["order"].y.cpu().numpy()[gi]
            Xf_tr, yf_tr = _xy("train")
            Xf_va, yf_va = _xy("val")
            Xf_te, _ = _xy("test", test_oids)
            cf = lgb.LGBMClassifier(n_estimators=100, learning_rate=0.05, num_leaves=15, class_weight="balanced", random_state=s, verbose=-1)
            cf.fit(Xf_tr, yf_tr)
            th_f = _select_validation_threshold(yf_va, cf.predict_proba(Xf_va)[:, 1])
            return cf.predict_proba(Xf_te)[:, 1], th_f, cf, Xf_tr, Xf_te, th_f

        p_hf, th_hf, cf_h, Xf_tr_h, Xf_te_h, _ = _fus(hgt, "hgt_s47")
        p_sf, th_sf, _, _, _, _ = _fus(sage, "sage_s47")

        if include_fallbacks and s == seeds[0] and is_unseen.any():
            tab_dim = X_tr.shape[1]
            X_te_zero = Xf_te_h.copy()
            X_te_zero[is_unseen, tab_dim:] = 0.0
            X_te_mean = Xf_te_h.copy()
            X_te_mean[is_unseen, tab_dim:] = Xf_tr_h[:, tab_dim:].mean(axis=0, keepdims=True)
            fallback_summary = {
                "tabular_only_unseen": compute_extended_metrics(y_test[is_unseen], p_lgb[is_unseen], th_lgb),
                "zero_embedding_unseen": compute_extended_metrics(y_test[is_unseen], cf_h.predict_proba(X_te_zero)[:, 1][is_unseen], th_hf),
                "mean_embedding_unseen": compute_extended_metrics(y_test[is_unseen], cf_h.predict_proba(X_te_mean)[:, 1][is_unseen], th_hf),
            }

        preds = {
            "lightgbm": (p_lgb, th_lgb),
            "hgt": (p_hgt, hgt_r["selected_threshold"]),
            "layernorm_graphsage": (p_sage, sage_r["selected_threshold"]),
            "hgt_emb_lightgbm": (p_hf, th_hf),
            "graphsage_emb_lightgbm": (p_sf, th_sf),
        }
        for mname, (probs, th) in preds.items():
            runs[mname]["overall"].append({"seed": s, **compute_extended_metrics(y_test, probs, th)})
            if is_unseen.any():
                runs[mname]["unseen"].append({"seed": s, **compute_extended_metrics(y_test[is_unseen], probs[is_unseen], th)})
            if (~is_unseen).any():
                runs[mname]["seen"].append({"seed": s, **compute_extended_metrics(y_test[~is_unseen], probs[~is_unseen], th)})

    return {
        "scenario": scenario_name,
        "status": "VALID",
        "description": description,
        "split_validation": split_check,
        "test_unseen_count": int(is_unseen.sum()),
        "test_seen_count": int((~is_unseen).sum()),
        "models": {
            m: {
                "overall": {"aggregate": _aggregate_seed_metrics(d["overall"])},
                "unseen": {"aggregate": _aggregate_seed_metrics(d["unseen"])} if d["unseen"] else None,
                "seen": {"aggregate": _aggregate_seed_metrics(d["seen"])} if d["seen"] else None,
            }
            for m, d in runs.items()
        },
        "fallbacks_seed42": fallback_summary,
    }


def run_sprint47_cold_start_suite(
    dataset_dir: str | Path,
    dataset_hash: str,
    seeds: Sequence[int] = (42, 123, 2026),
) -> Dict[str, Any]:
    """Run Phases G (Merchant), H (Product), and I (Combined) inductive cold-start evaluations."""
    base = load_hin_tables(dataset_dir)
    labels = base["labels/fraud_labels.csv"]
    op = base["edges/order_product.csv"]
    op_lbl = op.merge(labels[["order_id", "is_fraud"]], on="order_id", how="left")
    op_lbl["is_fraud"] = op_lbl["is_fraud"].fillna(0).astype(int)

    # Phase G: 25% Stratified Merchant (Seller) Cold-Start
    t_m = {k: v.copy() for k, v in base.items()}
    m_samp = sample_stratified_entities(t_m["labels/fraud_labels.csv"], "seller_id", 0.25, seed=42)
    m_orders = set(t_m["labels/fraud_labels.csv"].loc[t_m["labels/fraud_labels.csv"]["seller_id"].isin(m_samp["isolated_entities"]), "order_id"])
    t_m["nodes/orders.csv"].loc[t_m["nodes/orders.csv"]["order_id"].isin(m_orders), "split"] = "test"
    merchant_res = _eval_inductive_split(
        t_m, m_orders, "G_merchant_cold_start_25pct", f"25% stratified unseen sellers {m_samp['strata_counts']}", dataset_hash, seeds
    )

    # Phase H: 25% Stratified Product Cold-Start
    t_p = {k: v.copy() for k, v in base.items()}
    p_samp = sample_stratified_entities(op_lbl, "product_id", 0.25, seed=42)
    p_orders = set(op.loc[op["product_id"].isin(p_samp["isolated_entities"]), "order_id"])
    t_p["nodes/orders.csv"].loc[t_p["nodes/orders.csv"]["order_id"].isin(p_orders), "split"] = "test"
    product_res = _eval_inductive_split(
        t_p, p_orders, "H_product_cold_start_25pct", f"25% stratified unseen products {p_samp['strata_counts']}", dataset_hash, seeds
    )

    # Phase I: Combined Unseen User (20%) + Unseen Merchant (20%) + Unseen Product (20%)
    t_c = {k: v.copy() for k, v in base.items()}
    u_samp = sample_stratified_entities(t_c["labels/fraud_labels.csv"], "user_id", 0.20, seed=42)
    m20 = sample_stratified_entities(t_c["labels/fraud_labels.csv"], "seller_id", 0.20, seed=42)
    p20 = sample_stratified_entities(op_lbl, "product_id", 0.20, seed=42)
    u_o = set(t_c["labels/fraud_labels.csv"].loc[t_c["labels/fraud_labels.csv"]["user_id"].isin(u_samp["isolated_entities"]), "order_id"])
    m_o = set(t_c["labels/fraud_labels.csv"].loc[t_c["labels/fraud_labels.csv"]["seller_id"].isin(m20["isolated_entities"]), "order_id"])
    p_o = set(op.loc[op["product_id"].isin(p20["isolated_entities"]), "order_id"])
    comb_o = u_o | m_o | p_o
    t_c["nodes/orders.csv"].loc[t_c["nodes/orders.csv"]["order_id"].isin(comb_o), "split"] = "test"
    combined_res = _eval_inductive_split(
        t_c, comb_o, "I_combined_user_merchant_product_20pct", "20% unseen users + 20% unseen sellers + 20% unseen products", dataset_hash, seeds, include_fallbacks=False
    )

    return {
        "merchant_cold_start": merchant_res,
        "product_cold_start": product_res,
        "combined_cold_start": combined_res,
    }
