"""
SHOPIVO Sprint 45 — GraphSAGE Stabilization, Cold-Start Generalization & 8-Scenario Matrix.

Implements:
- Objective A: 3-seed GraphSAGE normalization ablation (unnormalized vs post_residual vs post_agg).
- Objective B: Node-feature dropout, inductive edge dropout, entity-independent feature audit,
  and cold-start fallbacks (tabular_only, zero_embedding, mean_train_embedding).
- Objectives C & D: 8-scenario cold-start matrix with Seen vs Unseen entity metric breakdowns.
"""

from __future__ import annotations

import copy
import time
import tracemalloc
from pathlib import Path
from typing import Any, Dict, List, Optional, Sequence, Tuple

import lightgbm as lgb
import numpy as np
import pandas as pd
import torch
import torch.nn as nn

from src.evaluation.advanced_research_eval import compute_advanced_metrics, compute_precision_recall_at_k
from src.evaluation.graph_calibration import _sigmoid, expected_calibration_error
from src.graph.hin_builder import build_hin_graph, build_split_snapshots, load_hin_tables
from src.models.graph.graph_embeddings import analyze_embedding_quality, extract_order_embeddings
from src.models.graph.graph_model_utils import (
    extract_order_features_for_tabular,
    extract_order_split_mask,
    get_input_dims,
    set_graph_seed,
)
from src.models.graph.hetero_graphsage_model import HeteroGraphSAGEClassifier
from src.models.graph.hgt_fraud_model import HGTFraudClassifier
from src.training.graph_training import _evaluate_predictions, _select_validation_threshold
from src.training.sprint44_fusion import run_embedding_fusion, train_stabilized_graph_model


def compute_extended_metrics(y_true: np.ndarray, y_prob: np.ndarray, threshold: float) -> Dict[str, Any]:
    """Compute Sprint 45 extended metrics including ECE, FP/1k, Recall@FPR<=0.05."""
    y_t = np.asarray(y_true, dtype=int)
    y_p = np.asarray(y_prob, dtype=float)
    if len(y_t) == 0 or len(np.unique(y_t)) < 2:
        return {
            "sample_count": int(len(y_t)),
            "fraud_count": int(y_t.sum()) if len(y_t) else 0,
            "status": "SINGLE_CLASS_OR_EMPTY",
            "roc_auc": None,
            "pr_auc": None,
            "f1": None,
        }
    m = _evaluate_predictions(y_t, y_p, threshold)
    m["ece"] = expected_calibration_error(y_t, y_p, n_bins=10)
    # Recall at fixed FPR <= 0.05
    neg_scores = y_p[y_t == 0]
    if len(neg_scores) > 0:
        fpr_th = float(np.quantile(neg_scores, 0.95))
        m["recall_at_fpr_5pct"] = round(float((y_p[y_t == 1] >= fpr_th).mean()), 4)
    else:
        m["recall_at_fpr_5pct"] = None
    return m


def audit_entity_independent_features(dataset_dir: str | Path) -> Dict[str, Any]:
    """Strategy 3: Automated audit verifying zero entity-ID, ring-ID, scenario, or target features."""
    tables = load_hin_tables(dataset_dir)
    forbidden_cols = {"is_fraud", "fraud_ring_id", "scenario", "user_risk_label", "seller_risk_label"}
    violations: List[str] = []
    prefix_violations = 0
    for name, df in tables.items():
        if name.startswith("nodes/"):
            feature_cols = [c for c in df.columns if not c.endswith("_id") and c not in {"split", "timestamp"}]
            bad = forbidden_cols.intersection(feature_cols)
            if bad:
                violations.append(f"{name}: {sorted(bad)}")
            for col in df.columns:
                if col.endswith("_id") and df[col].astype(str).str.contains(r"_[fn]_", regex=True).any():
                    prefix_violations += 1
    return {
        "status": "PASS" if not violations and prefix_violations == 0 else "FAIL",
        "forbidden_feature_violations": violations,
        "revealing_id_prefix_columns": prefix_violations,
    }


def _aggregate_runs(runs: List[Dict[str, Any]], keys: Sequence[str]) -> Dict[str, Dict[str, float]]:
    agg: Dict[str, Dict[str, float]] = {}
    for k in keys:
        vals = [float(r[k]) for r in runs if r.get(k) is not None]
        if vals:
            arr = np.array(vals, dtype=float)
            agg[k] = {
                "mean": round(float(arr.mean()), 4),
                "std": round(float(arr.std(ddof=0)), 4),
                "min": round(float(arr.min()), 4),
                "max": round(float(arr.max()), 4),
            }
    return agg


def run_graphsage_stabilization_ablation(
    snapshots: Dict[str, Any],
    dataset_hash: str,
    seeds: Sequence[int] = (42, 123, 2026),
) -> Dict[str, Any]:
    """Objective A: 3-seed comparison of unnormalized vs LayerNorm post_residual vs post_agg."""
    train_g, _ = snapshots["train"]
    val_g, val_maps = snapshots["val"]
    in_dims = get_input_dims(train_g)

    variants = [
        {"name": "unnormalized", "use_layer_norm": False, "norm_position": "post_residual"},
        {"name": "layernorm_post_residual", "use_layer_norm": True, "norm_position": "post_residual"},
        {"name": "layernorm_post_agg", "use_layer_norm": True, "norm_position": "post_agg"},
    ]

    results: List[Dict[str, Any]] = []
    for var in variants:
        seed_runs: List[Dict[str, Any]] = []
        for s in seeds:
            set_graph_seed(s)
            model = HeteroGraphSAGEClassifier(
                metadata=train_g.metadata(),
                in_channels_dict=in_dims,
                hidden_channels=48,
                num_layers=2,
                dropout=0.25,
                use_layer_norm=var["use_layer_norm"],
                norm_position=var["norm_position"],
            )
            res = train_stabilized_graph_model(
                model, snapshots, epochs=28, lr=0.005, grad_clip=1.0, seed=s
            )
            emb = extract_order_embeddings(model, snapshots, var["name"], dataset_hash, s)
            val_idx = [val_maps["order"][oid] for oid in emb["splits"]["val"]["order_ids"]]
            val_y = val_g["order"].y.cpu().numpy()[val_idx]
            qual = analyze_embedding_quality(emb["splits"]["val"]["embeddings"], val_y, "val")

            seed_runs.append({
                "seed": s,
                "best_epoch": res["best_epoch"],
                "val_pr_auc": res["best_val_pr_auc"],
                "final_train_loss": res["history"][-1]["train_loss"],
                "final_val_loss": res["history"][-1]["val_loss"],
                "training_duration_ms": res["training_duration_ms"],
                "mean_l2_norm": qual.get("mean_l2_norm"),
                "dead_dims": qual.get("dead_dims"),
                **res["test_metrics"],
            })

        agg = _aggregate_runs(
            seed_runs,
            ("roc_auc", "pr_auc", "f1", "brier_score", "log_loss", "mean_l2_norm", "training_duration_ms"),
        )
        results.append({
            "variant": var["name"],
            "use_layer_norm": var["use_layer_norm"],
            "norm_position": var["norm_position"],
            "per_seed": seed_runs,
            "aggregate": agg,
        })

    return {"seeds": list(seeds), "variants": results}


def train_with_inductive_regularization(
    model: nn.Module,
    snapshots: Dict[str, Any],
    edge_dropout: float = 0.0,
    epochs: int = 25,
    lr: float = 0.005,
    seed: int = 42,
) -> Dict[str, Any]:
    """Strategy 1 & 2: Train GNN with optional training-time edge dropout + feature dropout."""
    if edge_dropout <= 0.0:
        return train_stabilized_graph_model(model, snapshots, epochs=epochs, lr=lr, grad_clip=1.0, seed=seed)

    set_graph_seed(seed)
    t0 = time.perf_counter()
    train_g, _ = snapshots["train"]
    val_g, _ = snapshots["val"]
    test_g, _ = snapshots["test"]

    train_mask = extract_order_split_mask(train_g, "train")
    val_mask = extract_order_split_mask(val_g, "val")
    test_mask = extract_order_split_mask(test_g, "test")

    y_train = train_g["order"].y[train_mask].float()
    pos = float((y_train == 1).sum().item())
    neg = float((y_train == 0).sum().item())
    criterion = nn.BCEWithLogitsLoss(pos_weight=torch.tensor([max(1.0, neg / max(1.0, pos))]))
    optimizer = torch.optim.AdamW(model.parameters(), lr=lr, weight_decay=1e-4)
    scheduler = torch.optim.lr_scheduler.CosineAnnealingLR(optimizer, T_max=max(1, epochs))

    with torch.no_grad():
        _ = model(train_g.x_dict, train_g.edge_index_dict)

    rng = np.random.default_rng(seed)
    best_val_pr = -1.0
    best_state = copy.deepcopy(model.state_dict())
    for _ in range(epochs):
        model.train()
        optimizer.zero_grad()
        dropped_edges = {}
        for et, ei in train_g.edge_index_dict.items():
            if ei.shape[1] > 0:
                keep = rng.random(ei.shape[1]) >= edge_dropout
                dropped_edges[et] = ei[:, torch.from_numpy(keep)]
            else:
                dropped_edges[et] = ei
        logits = model(train_g.x_dict, dropped_edges)[train_mask]
        loss = criterion(logits, y_train)
        loss.backward()
        torch.nn.utils.clip_grad_norm_(model.parameters(), 1.0)
        optimizer.step()
        scheduler.step()

        model.eval()
        with torch.no_grad():
            val_p = torch.sigmoid(model(val_g.x_dict, val_g.edge_index_dict)[val_mask]).cpu().numpy()
            val_pr = float(_evaluate_predictions(val_g["order"].y[val_mask].cpu().numpy(), val_p, 0.5).get("pr_auc") or 0.0)
            if val_pr > best_val_pr:
                best_val_pr = val_pr
                best_state = copy.deepcopy(model.state_dict())

    model.load_state_dict(best_state)
    model.eval()
    with torch.no_grad():
        vp = torch.sigmoid(model(val_g.x_dict, val_g.edge_index_dict)[val_mask]).cpu().numpy()
        yv = val_g["order"].y[val_mask].cpu().numpy()
        th = _select_validation_threshold(yv, vp)
        tp = torch.sigmoid(model(test_g.x_dict, test_g.edge_index_dict)[test_mask]).cpu().numpy()
        yt = test_g["order"].y[test_mask].cpu().numpy()

    return {
        "best_val_pr_auc": round(best_val_pr, 4),
        "selected_threshold": th,
        "training_duration_ms": round((time.perf_counter() - t0) * 1000.0, 2),
        "val_metrics": _evaluate_predictions(yv, vp, th),
        "test_metrics": _evaluate_predictions(yt, tp, th),
        "best_state_dict": best_state,
    }


def evaluate_cold_start_fallbacks(
    snapshots: Dict[str, Any],
    hgt_emb: Dict[str, Any],
    seed: int = 42,
) -> Dict[str, Any]:
    """Strategy 4: Evaluate tabular_only, zero_embedding, and mean_train_embedding fallbacks when test graph is absent."""
    tab = extract_order_features_for_tabular(snapshots)
    X_tr_tab, y_tr = tab["train"]
    X_va_tab, y_va = tab["val"]
    X_te_tab, y_te = tab["test"]

    # Align embeddings
    def _align(split_name: str) -> Tuple[np.ndarray, np.ndarray, np.ndarray]:
        g, nm = snapshots[split_name]
        oids = hgt_emb["splits"][split_name]["order_ids"]
        idx = [nm["order"][o] for o in oids]
        return g["order"].x.cpu().numpy()[idx], hgt_emb["splits"][split_name]["embeddings"], g["order"].y.cpu().numpy()[idx]

    Xtr_t, Xtr_e, ytr_a = _align("train")
    Xva_t, Xva_e, yva_a = _align("val")
    Xte_t, Xte_e, yte_a = _align("test")

    # 1. Tabular-only fallback
    clf_tab = lgb.LGBMClassifier(n_estimators=100, learning_rate=0.05, num_leaves=15, class_weight="balanced", random_state=seed, verbose=-1)
    clf_tab.fit(X_tr_tab, y_tr)
    th_tab = _select_validation_threshold(y_va, clf_tab.predict_proba(X_va_tab)[:, 1])
    res_tab = compute_extended_metrics(y_te, clf_tab.predict_proba(X_te_tab)[:, 1], th_tab)

    # Fusion model trained on [tab, hgt_emb]
    clf_fus = lgb.LGBMClassifier(n_estimators=100, learning_rate=0.05, num_leaves=15, class_weight="balanced", random_state=seed, verbose=-1)
    clf_fus.fit(np.hstack([Xtr_t, Xtr_e]), ytr_a)
    th_fus = _select_validation_threshold(yva_a, clf_fus.predict_proba(np.hstack([Xva_t, Xva_e]))[:, 1])

    # 2. Zero-embedding fallback (simulating unavailable graph embedding at inference)
    zero_e = np.zeros_like(Xte_e)
    res_zero = compute_extended_metrics(yte_a, clf_fus.predict_proba(np.hstack([Xte_t, zero_e]))[:, 1], th_fus)

    # 3. Mean-train-embedding fallback
    mean_e = np.tile(Xtr_e.mean(axis=0, keepdims=True), (len(Xte_e), 1))
    res_mean = compute_extended_metrics(yte_a, clf_fus.predict_proba(np.hstack([Xte_t, mean_e]))[:, 1], th_fus)

    return {
        "tabular_only_fallback": res_tab,
        "zero_embedding_fallback": res_zero,
        "mean_train_embedding_fallback": res_mean,
    }


def _eval_scenario(
    tables: Dict[str, pd.DataFrame],
    unseen_order_ids: set[str],
    scenario_name: str,
    isolated_desc: str,
    dataset_hash: str,
    seed: int = 42,
    drop_test_edges_rate: float = 0.0,
    degrade_isolated_features: bool = False,
) -> Dict[str, Any]:
    """Run LightGBM, HGT, LayerNorm GraphSAGE, and HGT+LGB fusion with seen/unseen breakdown."""
    orders = tables["nodes/orders.csv"]
    labels = tables["labels/fraud_labels.csv"]
    labels["split"] = orders["split"]

    tr_cut = str(orders.loc[orders["split"] == "train", "timestamp"].max())
    va_cut = str(orders.loc[orders["split"] == "val", "timestamp"].max())
    te_cut = str(orders["timestamp"].max())

    snaps = {
        "train": build_hin_graph(tables, cutoff_ts=tr_cut),
        "val": build_hin_graph(tables, cutoff_ts=va_cut),
        "test": build_hin_graph(tables, cutoff_ts=te_cut),
    }

    test_g, test_maps = snaps["test"]
    if drop_test_edges_rate > 0.0:
        rng = np.random.default_rng(seed)
        for et in test_g.edge_types:
            ei = test_g[et].edge_index
            if ei.shape[1] > 0:
                keep = rng.random(ei.shape[1]) >= drop_test_edges_rate
                test_g[et].edge_index = ei[:, torch.from_numpy(keep)]

    if degrade_isolated_features and unseen_order_ids:
        iso_idx = [test_maps["order"][oid] for oid in unseen_order_ids if oid in test_maps["order"]]
        if iso_idx:
            # Mask historical/amount features (keep only minimal 1st col)
            test_g["order"].x[iso_idx, 1:] = 0.0

    tr_g, _ = snaps["train"]
    in_dims = get_input_dims(tr_g)

    # Align test order_ids & unseen mask
    test_mask = extract_order_split_mask(test_g, "test")
    inv_test = {idx: oid for oid, idx in test_maps["order"].items()}
    test_indices = torch.where(test_mask)[0].tolist()
    test_oids = [inv_test[i] for i in test_indices]
    is_unseen = np.array([oid in unseen_order_ids for oid in test_oids], dtype=bool)
    y_test = test_g["order"].y[test_mask].cpu().numpy()

    def _split_metrics(probs: np.ndarray, th: float) -> Dict[str, Any]:
        out = {"overall": compute_extended_metrics(y_test, probs, th)}
        if is_unseen.any():
            out["unseen_entities"] = compute_extended_metrics(y_test[is_unseen], probs[is_unseen], th)
        if (~is_unseen).any():
            out["seen_entities"] = compute_extended_metrics(y_test[~is_unseen], probs[~is_unseen], th)
        return out

    # 1. LightGBM
    tab = extract_order_features_for_tabular(snaps)
    X_tr, y_tr = tab["train"]
    X_va, y_va = tab["val"]
    X_te_raw = test_g["order"].x[test_mask].cpu().numpy()
    clf = lgb.LGBMClassifier(n_estimators=100, learning_rate=0.05, num_leaves=15, class_weight="balanced", random_state=seed, verbose=-1)
    clf.fit(X_tr, y_tr)
    th_lgb = _select_validation_threshold(y_va, clf.predict_proba(X_va)[:, 1])
    p_lgb = clf.predict_proba(X_te_raw)[:, 1]

    # 2. HGT
    hgt = HGTFraudClassifier(tr_g.metadata(), in_dims, hidden_channels=48, num_heads=2, num_layers=2, dropout=0.25)
    hgt_r = train_stabilized_graph_model(hgt, snaps, epochs=22, lr=0.006, grad_clip=1.0, seed=seed)
    p_hgt = _sigmoid(hgt_r["test_logits"])

    # 3. LayerNorm GraphSAGE (with feature_dropout=0.15 for cold-start)
    sage = HeteroGraphSAGEClassifier(
        tr_g.metadata(), in_dims, hidden_channels=48, num_layers=2, dropout=0.25,
        use_layer_norm=True, norm_position="post_residual", feature_dropout=0.15,
    )
    sage_r = train_stabilized_graph_model(sage, snaps, epochs=22, lr=0.005, grad_clip=1.0, seed=seed)
    p_sage = _sigmoid(sage_r["test_logits"])

    # 4. HGT Emb + LightGBM
    hgt_emb = extract_order_embeddings(hgt, snaps, "hgt_cs", dataset_hash, seed)
    # Build aligned arrays matching test_oids order
    def _get_split_xy(sp_name: str, oids_target: Optional[List[str]] = None):
        g, nm = snaps[sp_name]
        oids = oids_target if oids_target is not None else hgt_emb["splits"][sp_name]["order_ids"]
        emb_map = {oid: i for i, oid in enumerate(hgt_emb["splits"][sp_name]["order_ids"])}
        g_idx = [nm["order"][o] for o in oids]
        e_idx = [emb_map[o] for o in oids]
        X = np.hstack([g["order"].x.cpu().numpy()[g_idx], hgt_emb["splits"][sp_name]["embeddings"][e_idx]])
        y = g["order"].y.cpu().numpy()[g_idx]
        return X, y

    Xf_tr, yf_tr = _get_split_xy("train")
    Xf_va, yf_va = _get_split_xy("val")
    Xf_te, _ = _get_split_xy("test", test_oids)
    clf_f = lgb.LGBMClassifier(n_estimators=100, learning_rate=0.05, num_leaves=15, class_weight="balanced", random_state=seed, verbose=-1)
    clf_f.fit(Xf_tr, yf_tr)
    th_f = _select_validation_threshold(yf_va, clf_f.predict_proba(Xf_va)[:, 1])
    p_fus = clf_f.predict_proba(Xf_te)[:, 1]

    return {
        "scenario": scenario_name,
        "isolated_entities": isolated_desc,
        "dataset_hash": dataset_hash,
        "seed": seed,
        "test_total": int(len(y_test)),
        "test_unseen_count": int(is_unseen.sum()),
        "test_seen_count": int((~is_unseen).sum()),
        "models": {
            "lightgbm": _split_metrics(p_lgb, th_lgb),
            "hgt": _split_metrics(p_hgt, hgt_r["selected_threshold"]),
            "layernorm_graphsage": _split_metrics(p_sage, sage_r["selected_threshold"]),
            "hgt_emb_lightgbm": _split_metrics(p_fus, th_f),
        },
    }


def run_cold_start_matrix(
    dataset_dir: str | Path,
    dataset_hash: str,
    seed: int = 42,
) -> Dict[str, Any]:
    """Objective C: Execute all 8 cold-start scenarios with seen/unseen evaluation."""
    base = load_hin_tables(dataset_dir)
    scenarios: Dict[str, Any] = {}

    # S1: Chronological
    scenarios["S1_chronological"] = _eval_scenario(
        {k: v.copy() for k, v in base.items()}, set(), "S1_chronological", "none", dataset_hash, seed
    )

    # S2: 25% Unseen-User Isolation
    t2 = {k: v.copy() for k, v in base.items()}
    users = sorted(t2["labels/fraud_labels.csv"]["user_id"].unique().tolist())
    u25 = set(users[int(len(users) * 0.75) :])
    o25 = set(t2["labels/fraud_labels.csv"].loc[t2["labels/fraud_labels.csv"]["user_id"].isin(u25), "order_id"])
    t2["nodes/orders.csv"].loc[t2["nodes/orders.csv"]["order_id"].isin(o25), "split"] = "test"
    scenarios["S2_unseen_user_25pct"] = _eval_scenario(
        t2, o25, "S2_unseen_user_25pct", f"25% users ({len(u25)})", dataset_hash, seed
    )

    # S3: 50% Unseen-User Isolation
    t3 = {k: v.copy() for k, v in base.items()}
    u50 = set(users[int(len(users) * 0.50) :])
    o50 = set(t3["labels/fraud_labels.csv"].loc[t3["labels/fraud_labels.csv"]["user_id"].isin(u50), "order_id"])
    t3["nodes/orders.csv"].loc[t3["nodes/orders.csv"]["order_id"].isin(o50), "split"] = "test"
    scenarios["S3_unseen_user_50pct"] = _eval_scenario(
        t3, o50, "S3_unseen_user_50pct", f"50% users ({len(u50)})", dataset_hash, seed
    )

    # S4: 25% Device Isolation
    t4 = {k: v.copy() for k, v in base.items()}
    devs = sorted(t4["edges/user_device.csv"]["device_id"].unique().tolist())
    d25 = set(devs[int(len(devs) * 0.75) :])
    u_d25 = set(t4["edges/user_device.csv"].loc[t4["edges/user_device.csv"]["device_id"].isin(d25), "user_id"])
    od25 = set(t4["labels/fraud_labels.csv"].loc[t4["labels/fraud_labels.csv"]["user_id"].isin(u_d25), "order_id"])
    t4["nodes/orders.csv"].loc[t4["nodes/orders.csv"]["order_id"].isin(od25), "split"] = "test"
    scenarios["S4_unseen_device_25pct"] = _eval_scenario(
        t4, od25, "S4_unseen_device_25pct", f"25% devices ({len(d25)})", dataset_hash, seed
    )

    # S5: Combined User + Device Isolation (25%)
    t5 = {k: v.copy() for k, v in base.items()}
    ocomb = o25 | od25
    t5["nodes/orders.csv"].loc[t5["nodes/orders.csv"]["order_id"].isin(ocomb), "split"] = "test"
    scenarios["S5_combined_user_device_25pct"] = _eval_scenario(
        t5, ocomb, "S5_combined_user_device_25pct", "25% users + 25% devices", dataset_hash, seed
    )

    # S6: Cold-Start Feature Degradation (25% users + zeroed historical features)
    scenarios["S6_cold_start_feature_degradation"] = _eval_scenario(
        {k: v.copy() for k, v in t2.items()}, o25, "S6_cold_start_feature_degradation",
        "25% users + degraded order features", dataset_hash, seed, degrade_isolated_features=True
    )

    # S7: Cold-Start Graph Degradation (50% test edge drop)
    scenarios["S7_cold_start_graph_degradation"] = _eval_scenario(
        {k: v.copy() for k, v in t2.items()}, o25, "S7_cold_start_graph_degradation",
        "25% users + 50% test edge drop", dataset_hash, seed, drop_test_edges_rate=0.50
    )

    # S8: Infrastructure Sharing Shift (normal test users share devices more heavily)
    t8 = {k: v.copy() for k, v in base.items()}
    rng = np.random.default_rng(seed)
    normal_test_users = sorted(set(t8["labels/fraud_labels.csv"].loc[
        (t8["labels/fraud_labels.csv"]["split"] == "test") & (t8["labels/fraud_labels.csv"]["is_fraud"] == 0),
        "user_id",
    ]))
    if len(normal_test_users) >= 10:
        shared_pool = t8["edges/user_device.csv"]["device_id"].iloc[:10].tolist()
        mask_ud = t8["edges/user_device.csv"]["user_id"].isin(normal_test_users[: len(normal_test_users) // 2])
        t8["edges/user_device.csv"].loc[mask_ud, "device_id"] = rng.choice(shared_pool, size=int(mask_ud.sum()), replace=True)
    scenarios["S8_infra_sharing_shift"] = _eval_scenario(
        t8, set(), "S8_infra_sharing_shift", "50% normal test users shifted to shared devices", dataset_hash, seed
    )

    return scenarios
