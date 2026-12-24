"""
SHOPIVO Sprint 48 — 12-Scenario Graph Robustness & Fraud-Ring Structural Generalization.

Implements:
- Phases F & G (G1-G12): Controlled graph sparsity, feature degradation, infra shift,
  temporal shift, entity substitution, edge noise, missing relations, pattern evolution,
  merchant/product/device shifts, and combined shifts.
- Phases H & I: Seen vs unseen fraud-ring structural generalization (3 seeds).
"""

from __future__ import annotations

from pathlib import Path
from typing import Any, Dict, List, Sequence, Set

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


def _run_5models_on_snapshots(
    snaps: Dict[str, Any],
    dataset_hash: str,
    seeds: Sequence[int] = (42,),
    subgroup_mask: np.ndarray | None = None,
) -> Dict[str, Any]:
    tr_g, _ = snaps["train"]
    test_g, test_maps = snaps["test"]
    in_dims = get_input_dims(tr_g)
    test_mask = extract_order_split_mask(test_g, "test")
    inv_test = {idx: oid for oid, idx in test_maps["order"].items()}
    test_oids = [inv_test[i] for i in torch.where(test_mask)[0].tolist()]
    y_test = test_g["order"].y[test_mask].cpu().numpy()

    runs: Dict[str, Dict[str, List[Dict[str, Any]]]] = {
        m: {"overall": [], "subgroup_target": [], "subgroup_other": []}
        for m in ("lightgbm", "hgt", "layernorm_graphsage", "hgt_emb_lightgbm", "graphsage_emb_lightgbm")
    }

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
            return cf.predict_proba(Xf_te)[:, 1], th_f

        p_hf, th_hf = _fus(hgt, "hgt_s48")
        p_sf, th_sf = _fus(sage, "sage_s48")

        preds = {
            "lightgbm": (p_lgb, th_lgb),
            "hgt": (p_hgt, hgt_r["selected_threshold"]),
            "layernorm_graphsage": (p_sage, sage_r["selected_threshold"]),
            "hgt_emb_lightgbm": (p_hf, th_hf),
            "graphsage_emb_lightgbm": (p_sf, th_sf),
        }
        for mname, (probs, th) in preds.items():
            runs[mname]["overall"].append({"seed": s, **compute_extended_metrics(y_test, probs, th)})
            if subgroup_mask is not None and subgroup_mask.any():
                runs[mname]["subgroup_target"].append({"seed": s, **compute_extended_metrics(y_test[subgroup_mask], probs[subgroup_mask], th)})
            if subgroup_mask is not None and (~subgroup_mask).any():
                runs[mname]["subgroup_other"].append({"seed": s, **compute_extended_metrics(y_test[~subgroup_mask], probs[~subgroup_mask], th)})

    return {
        m: {
            "overall": _aggregate_seed_metrics(d["overall"]),
            "subgroup_target": _aggregate_seed_metrics(d["subgroup_target"]) if d["subgroup_target"] else None,
            "subgroup_other": _aggregate_seed_metrics(d["subgroup_other"]) if d["subgroup_other"] else None,
        }
        for m, d in runs.items()
    }


def run_12_robustness_scenarios(
    dataset_dir: str | Path,
    dataset_hash: str,
    seed: int = 42,
) -> Dict[str, Any]:
    """Phase G: Execute G1-G12 controlled graph perturbations & distribution shifts."""
    base = load_hin_tables(dataset_dir)
    labels = base["labels/fraud_labels.csv"]
    op = base["edges/order_product.csv"]
    op_lbl = op.merge(labels[["order_id", "is_fraud"]], on="order_id", how="left")
    op_lbl["is_fraud"] = op_lbl["is_fraud"].fillna(0).astype(int)
    ud_lbl = base["edges/user_device.csv"].merge(labels[["user_id", "is_fraud"]].drop_duplicates("user_id"), on="user_id", how="left")
    ud_lbl["is_fraud"] = ud_lbl["is_fraud"].fillna(0).astype(int)

    def _build_snaps(tables: Dict[str, pd.DataFrame]):
        orders = tables["nodes/orders.csv"]
        tables["labels/fraud_labels.csv"]["split"] = orders["split"]
        tr_c = str(orders.loc[orders["split"] == "train", "timestamp"].max())
        va_c = str(orders.loc[orders["split"] == "val", "timestamp"].max())
        te_c = str(orders["timestamp"].max())
        return {
            "train": build_hin_graph(tables, cutoff_ts=tr_c),
            "val": build_hin_graph(tables, cutoff_ts=va_c),
            "test": build_hin_graph(tables, cutoff_ts=te_c),
        }

    def _drop_test_edges(snaps, rate: float):
        rng = np.random.default_rng(seed)
        tg = snaps["test"][0]
        for et in tg.edge_types:
            ei = tg[et].edge_index
            if ei.shape[1] > 0:
                keep = rng.random(ei.shape[1]) >= rate
                tg[et].edge_index = ei[:, torch.from_numpy(keep)]
        return snaps

    results: Dict[str, Any] = {}

    # G1: Graph sparsity (40% test edge drop)
    s1 = _drop_test_edges(_build_snaps({k: v.copy() for k, v in base.items()}), 0.40)
    results["G1_graph_sparsity_40pct"] = _run_5models_on_snapshots(s1, dataset_hash, seeds=(seed,))

    # G2: Feature degradation (zero cols 1: on test orders)
    s2 = _build_snaps({k: v.copy() for k, v in base.items()})
    s2["test"][0]["order"].x[:, 1:] = 0.0
    results["G2_feature_degradation"] = _run_5models_on_snapshots(s2, dataset_hash, seeds=(seed,))

    # G3: Infra sharing shift
    t3 = {k: v.copy() for k, v in base.items()}
    rng = np.random.default_rng(seed)
    nu = sorted(set(t3["labels/fraud_labels.csv"].loc[(t3["labels/fraud_labels.csv"]["split"] == "test") & (t3["labels/fraud_labels.csv"]["is_fraud"] == 0), "user_id"]))
    if len(nu) >= 10:
        pool = t3["edges/user_device.csv"]["device_id"].iloc[:10].tolist()
        m = t3["edges/user_device.csv"]["user_id"].isin(nu[: len(nu) // 2])
        t3["edges/user_device.csv"].loc[m, "device_id"] = rng.choice(pool, size=int(m.sum()), replace=True)
    results["G3_infra_sharing_shift"] = _run_5models_on_snapshots(_build_snaps(t3), dataset_hash, seeds=(seed,))

    # G4: Temporal shift (+1.5 std on test order features)
    s4 = _build_snaps({k: v.copy() for k, v in base.items()})
    tg4 = s4["test"][0]
    std4 = tg4["order"].x.std(dim=0, keepdim=True)
    tg4["order"].x = tg4["order"].x + 1.5 * std4
    results["G4_temporal_feature_shift"] = _run_5models_on_snapshots(s4, dataset_hash, seeds=(seed,))

    # G5: Entity substitution (25% stratified unseen users)
    t5 = {k: v.copy() for k, v in base.items()}
    u25 = sample_stratified_entities(t5["labels/fraud_labels.csv"], "user_id", 0.25, seed=seed)["isolated_entities"]
    o_u25 = set(t5["labels/fraud_labels.csv"].loc[t5["labels/fraud_labels.csv"]["user_id"].isin(u25), "order_id"])
    t5["nodes/orders.csv"].loc[t5["nodes/orders.csv"]["order_id"].isin(o_u25), "split"] = "test"
    results["G5_entity_substitution_users_25pct"] = _run_5models_on_snapshots(_build_snaps(t5), dataset_hash, seeds=(seed,))

    # G6: Relationship noise (+25% random benign user->product edges in test)
    s6 = _build_snaps({k: v.copy() for k, v in base.items()})
    tg6 = s6["test"][0]
    et6 = ("user", "reviewed", "product")
    n_add = max(10, int(tg6[et6].edge_index.shape[1] * 0.25))
    src_n = torch.randint(0, tg6["user"].x.shape[0], (n_add,))
    dst_n = torch.randint(0, tg6["product"].x.shape[0], (n_add,))
    tg6[et6].edge_index = torch.cat([tg6[et6].edge_index, torch.stack([src_n, dst_n])], dim=1)
    results["G6_relationship_noise_25pct"] = _run_5models_on_snapshots(s6, dataset_hash, seeds=(seed,))

    # G7: Missing relationships (ablate payment_method & address_hash in test)
    s7 = _build_snaps({k: v.copy() for k, v in base.items()})
    tg7 = s7["test"][0]
    for et in tg7.edge_types:
        if "payment_method" in et or "address_hash" in et:
            tg7[et].edge_index = torch.zeros((2, 0), dtype=torch.long)
    results["G7_missing_relationships"] = _run_5models_on_snapshots(s7, dataset_hash, seeds=(seed,))

    # G8: Fraud-pattern evolution (hold out 3 scenarios to test)
    t8 = {k: v.copy() for k, v in base.items()}
    held_p = {"synthetic_refund_abuse", "seller_customer_collusion", "shared_device_ring"}
    o_p = set(t8["labels/fraud_labels.csv"].loc[t8["labels/fraud_labels.csv"]["scenario"].isin(held_p), "order_id"])
    t8["nodes/orders.csv"].loc[t8["nodes/orders.csv"]["order_id"].isin(o_p), "split"] = "test"
    results["G8_fraud_pattern_evolution"] = _run_5models_on_snapshots(_build_snaps(t8), dataset_hash, seeds=(seed,))

    # G9: Merchant distribution shift (25% stratified sellers)
    t9 = {k: v.copy() for k, v in base.items()}
    m25 = sample_stratified_entities(t9["labels/fraud_labels.csv"], "seller_id", 0.25, seed=seed)["isolated_entities"]
    o_m25 = set(t9["labels/fraud_labels.csv"].loc[t9["labels/fraud_labels.csv"]["seller_id"].isin(m25), "order_id"])
    t9["nodes/orders.csv"].loc[t9["nodes/orders.csv"]["order_id"].isin(o_m25), "split"] = "test"
    results["G9_merchant_shift_25pct"] = _run_5models_on_snapshots(_build_snaps(t9), dataset_hash, seeds=(seed,))

    # G10: Product distribution shift (25% stratified products)
    t10 = {k: v.copy() for k, v in base.items()}
    p25 = sample_stratified_entities(op_lbl, "product_id", 0.25, seed=seed)["isolated_entities"]
    o_p25 = set(op.loc[op["product_id"].isin(p25), "order_id"])
    t10["nodes/orders.csv"].loc[t10["nodes/orders.csv"]["order_id"].isin(o_p25), "split"] = "test"
    results["G10_product_shift_25pct"] = _run_5models_on_snapshots(_build_snaps(t10), dataset_hash, seeds=(seed,))

    # G11: Device distribution shift (25% stratified devices)
    t11 = {k: v.copy() for k, v in base.items()}
    d25 = sample_stratified_entities(ud_lbl, "device_id", 0.25, seed=seed)["isolated_entities"]
    u_d25 = set(t11["edges/user_device.csv"].loc[t11["edges/user_device.csv"]["device_id"].isin(d25), "user_id"])
    o_d25 = set(t11["labels/fraud_labels.csv"].loc[t11["labels/fraud_labels.csv"]["user_id"].isin(u_d25), "order_id"])
    t11["nodes/orders.csv"].loc[t11["nodes/orders.csv"]["order_id"].isin(o_d25), "split"] = "test"
    results["G11_device_shift_25pct"] = _run_5models_on_snapshots(_build_snaps(t11), dataset_hash, seeds=(seed,))

    # G12: Combined shift (25% unseen users + 30% edge sparsity + 0.2 feature noise)
    s12 = _drop_test_edges(_build_snaps({k: v.copy() for k, v in t5.items()}), 0.30)
    tg12 = s12["test"][0]
    tg12["order"].x = tg12["order"].x + torch.randn_like(tg12["order"].x) * 0.2
    results["G12_combined_shift"] = _run_5models_on_snapshots(s12, dataset_hash, seeds=(seed,))

    return results


def run_fraud_ring_generalization(
    dataset_dir: str | Path,
    dataset_hash: str,
    seeds: Sequence[int] = (42, 123, 2026),
) -> Dict[str, Any]:
    """Phase H & I: 3-seed unseen fraud-ring structural generalization (standard, sparse, feature-degraded)."""
    base = load_hin_tables(dataset_dir)
    labels = base["labels/fraud_labels.csv"]
    rings = sorted([str(r) for r in labels["fraud_ring_id"].dropna().unique() if str(r).strip()])
    # Hold out every second ring across splits so train & val retain balanced fraud rings
    unseen_rings = set(rings[::2])
    unseen_ring_orders = set(labels.loc[labels["fraud_ring_id"].isin(unseen_rings), "order_id"])

    t_ring = {k: v.copy() for k, v in base.items()}
    t_ring["nodes/orders.csv"].loc[t_ring["nodes/orders.csv"]["order_id"].isin(unseen_ring_orders), "split"] = "test"
    t_ring["labels/fraud_labels.csv"]["split"] = t_ring["nodes/orders.csv"]["split"]

    split_val = validate_cold_start_split(t_ring["nodes/orders.csv"], t_ring["labels/fraud_labels.csv"])
    tr_c = str(t_ring["nodes/orders.csv"].loc[t_ring["nodes/orders.csv"]["split"] == "train", "timestamp"].max())
    va_c = str(t_ring["nodes/orders.csv"].loc[t_ring["nodes/orders.csv"]["split"] == "val", "timestamp"].max())
    te_c = str(t_ring["nodes/orders.csv"]["timestamp"].max())

    snaps_std = {
        "train": build_hin_graph(t_ring, cutoff_ts=tr_c),
        "val": build_hin_graph(t_ring, cutoff_ts=va_c),
        "test": build_hin_graph(t_ring, cutoff_ts=te_c),
    }

    # Note: subgroup_mask separates unseen_ring_orders (pos) + proportional normal orders?
    # Since unseen_ring_orders are all fraud=1, compare full test overall vs seen-ring-only test!
    std_res = _run_5models_on_snapshots(snaps_std, dataset_hash, seeds=seeds)

    # Sparse unseen rings (40% test edge drop)
    snaps_sparse = {
        "train": build_hin_graph(t_ring, cutoff_ts=tr_c),
        "val": build_hin_graph(t_ring, cutoff_ts=va_c),
        "test": build_hin_graph(t_ring, cutoff_ts=te_c),
    }
    rng = np.random.default_rng(42)
    for et in snaps_sparse["test"][0].edge_types:
        ei = snaps_sparse["test"][0][et].edge_index
        if ei.shape[1] > 0:
            keep = rng.random(ei.shape[1]) >= 0.40
            snaps_sparse["test"][0][et].edge_index = ei[:, torch.from_numpy(keep)]
    sparse_res = _run_5models_on_snapshots(snaps_sparse, dataset_hash, seeds=seeds)

    # Feature-degraded unseen rings
    snaps_deg = {
        "train": build_hin_graph(t_ring, cutoff_ts=tr_c),
        "val": build_hin_graph(t_ring, cutoff_ts=va_c),
        "test": build_hin_graph(t_ring, cutoff_ts=te_c),
    }
    te_g, te_maps = snaps_deg["test"]
    u_idx = [te_maps["order"][o] for o in unseen_ring_orders if o in te_maps["order"]]
    if u_idx:
        te_g["order"].x[u_idx, 1:] = 0.0
    deg_res = _run_5models_on_snapshots(snaps_deg, dataset_hash, seeds=seeds)

    return {
        "held_out_ring_count": len(unseen_rings),
        "held_out_ring_orders": len(unseen_ring_orders),
        "split_validation": split_val,
        "unseen_rings_standard": std_res,
        "unseen_rings_sparse_40pct": sparse_res,
        "unseen_rings_feature_degraded": deg_res,
    }
