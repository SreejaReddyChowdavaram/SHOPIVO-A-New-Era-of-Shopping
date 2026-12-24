"""
SHOPIVO Sprint 46 — Stratified Cold-Start Validation & Fallback Evaluation.

Fixes Sprint 45's sorted-ID positive-depletion artifact by stratifying entity
isolation across `fraud_only`, `mixed`, and `normal_only` entity pools without
ID sorting, validates split integrity, and evaluates 8 cold-start scenarios +
6 cold-start fallback mechanisms across 3 seeds.
"""

from __future__ import annotations

from pathlib import Path
from typing import Any, Dict, List, Optional, Sequence, Set, Tuple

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


def audit_sprint45_sorted_id_artifact(dataset_dir: str | Path) -> Dict[str, Any]:
    """Objective A: Quantify why Sprint 45 sorted-ID tail slicing depleted fraud positives."""
    tables = load_hin_tables(dataset_dir)
    labels = tables["labels/fraud_labels.csv"]
    users_sorted = sorted(labels["user_id"].unique().tolist())
    tail_25 = set(users_sorted[int(len(users_sorted) * 0.75) :])
    tail_50 = set(users_sorted[int(len(users_sorted) * 0.50) :])

    total_fraud = int((labels["is_fraud"] == 1).sum())
    fraud_in_tail25 = int(((labels["is_fraud"] == 1) & (labels["user_id"].isin(tail_25))).sum())
    fraud_in_tail50 = int(((labels["is_fraud"] == 1) & (labels["user_id"].isin(tail_50))).sum())

    return {
        "total_users": len(users_sorted),
        "total_fraud_orders": total_fraud,
        "sorted_tail_25pct_fraud_orders": fraud_in_tail25,
        "sorted_tail_25pct_fraud_share": round(fraud_in_tail25 / max(1, total_fraud), 4),
        "sorted_tail_50pct_fraud_orders": fraud_in_tail50,
        "sorted_tail_50pct_fraud_share": round(fraud_in_tail50 / max(1, total_fraud), 4),
        "diagnosis": (
            "Sprint 45 sliced sorted user_id/device_id tails. Because fraud-ring users were "
            "generated after normal users, the top 25-50% of sorted IDs contained almost all "
            "fraud positives, depleting train/val positives and leaving seen test orders single-class."
        ),
    }


def sample_stratified_entities(
    entity_fraud_df: pd.DataFrame,
    entity_col: str,
    proportion: float,
    seed: int = 42,
) -> Dict[str, Any]:
    """
    Objective B: Sample `proportion` of entities proportionally across `fraud_only`,
    `mixed`, and `normal_only` strata using a deterministic RNG (no ID sorting).
    """
    rng = np.random.default_rng(seed)
    grouped = entity_fraud_df.groupby(entity_col)["is_fraud"].agg(["sum", "count"])

    strata: Dict[str, List[str]] = {"fraud_only": [], "mixed": [], "normal_only": []}
    for ent_id, row in grouped.iterrows():
        s, c = int(row["sum"]), int(row["count"])
        if s == c:
            strata["fraud_only"].append(str(ent_id))
        elif s == 0:
            strata["normal_only"].append(str(ent_id))
        else:
            strata["mixed"].append(str(ent_id))

    selected: Set[str] = set()
    counts_per_stratum: Dict[str, Dict[str, int]] = {}
    for st_name, pool in strata.items():
        pool_arr = np.array(pool, dtype=object)
        n_pick = int(round(len(pool_arr) * proportion))
        if len(pool_arr) > 0 and proportion > 0.0:
            n_pick = max(1, min(len(pool_arr), n_pick))
            chosen = rng.choice(pool_arr, size=n_pick, replace=False).tolist()
            selected.update(chosen)
        else:
            chosen = []
        counts_per_stratum[st_name] = {"pool": len(pool), "isolated": len(chosen)}

    return {
        "entity_col": entity_col,
        "proportion": proportion,
        "seed": seed,
        "isolated_entities": selected,
        "strata_counts": counts_per_stratum,
    }


def validate_cold_start_split(orders: pd.DataFrame, labels: pd.DataFrame) -> Dict[str, Any]:
    """Automated check ensuring train, val, and test each retain positives and negatives."""
    merged = orders[["order_id", "split"]].merge(labels[["order_id", "is_fraud", "fraud_ring_id"]], on="order_id")
    split_stats: Dict[str, Dict[str, Any]] = {}
    valid = True
    for sp in ("train", "val", "test"):
        sub = merged[merged["split"] == sp]
        pos = int((sub["is_fraud"] == 1).sum())
        neg = int((sub["is_fraud"] == 0).sum())
        if pos == 0 or neg == 0:
            valid = False
        split_stats[sp] = {
            "total": int(len(sub)),
            "pos": pos,
            "neg": neg,
            "fraud_rate": round(pos / max(1, len(sub)), 4),
        }
    return {"status": "VALID" if valid else "INVALID", "splits": split_stats}


def _aggregate_seed_metrics(runs: List[Dict[str, Any]]) -> Dict[str, Dict[str, float]]:
    keys = ("roc_auc", "pr_auc", "f1", "precision", "recall", "balanced_accuracy", "brier_score", "log_loss", "ece")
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


def _run_scenario_multiseed(
    tables: Dict[str, pd.DataFrame],
    unseen_order_ids: Set[str],
    scenario_name: str,
    isolation_desc: str,
    dataset_hash: str,
    seeds: Sequence[int] = (42, 123, 2026),
    drop_test_edges_rate: float = 0.0,
    degrade_isolated_features: bool = False,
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

    test_g, test_maps = snaps["test"]
    if drop_test_edges_rate > 0.0:
        rng = np.random.default_rng(42)
        for et in test_g.edge_types:
            ei = test_g[et].edge_index
            if ei.shape[1] > 0:
                keep = rng.random(ei.shape[1]) >= drop_test_edges_rate
                test_g[et].edge_index = ei[:, torch.from_numpy(keep)]

    if degrade_isolated_features and unseen_order_ids:
        iso_idx = [test_maps["order"][oid] for oid in unseen_order_ids if oid in test_maps["order"]]
        if iso_idx:
            test_g["order"].x[iso_idx, 1:] = 0.0

    tr_g, _ = snaps["train"]
    in_dims = get_input_dims(tr_g)
    test_mask = extract_order_split_mask(test_g, "test")
    inv_test = {idx: oid for oid, idx in test_maps["order"].items()}
    test_oids = [inv_test[i] for i in torch.where(test_mask)[0].tolist()]
    is_unseen = np.array([oid in unseen_order_ids for oid in test_oids], dtype=bool)
    y_test = test_g["order"].y[test_mask].cpu().numpy()

    model_runs: Dict[str, Dict[str, List[Dict[str, Any]]]] = {
        m: {"overall": [], "unseen": [], "seen": []}
        for m in ("lightgbm", "hgt", "layernorm_graphsage", "hgt_emb_lightgbm", "graphsage_emb_lightgbm")
    }

    for s in seeds:
        # 1. LightGBM
        tab = extract_order_features_for_tabular(snaps)
        X_tr, y_tr = tab["train"]
        X_va, y_va = tab["val"]
        X_te_raw = test_g["order"].x[test_mask].cpu().numpy()
        clf = lgb.LGBMClassifier(n_estimators=100, learning_rate=0.05, num_leaves=15, class_weight="balanced", random_state=s, verbose=-1)
        clf.fit(X_tr, y_tr)
        th_lgb = _select_validation_threshold(y_va, clf.predict_proba(X_va)[:, 1])
        p_lgb = clf.predict_proba(X_te_raw)[:, 1]

        # 2. HGT
        hgt = HGTFraudClassifier(tr_g.metadata(), in_dims, hidden_channels=48, num_heads=2, num_layers=2, dropout=0.25)
        hgt_r = train_stabilized_graph_model(hgt, snaps, epochs=20, lr=0.006, grad_clip=1.0, seed=s)
        p_hgt = _sigmoid(hgt_r["test_logits"])

        # 3. LayerNorm GraphSAGE
        sage = HeteroGraphSAGEClassifier(tr_g.metadata(), in_dims, hidden_channels=48, num_layers=2, dropout=0.25, use_layer_norm=True)
        sage_r = train_stabilized_graph_model(sage, snaps, epochs=20, lr=0.005, grad_clip=1.0, seed=s)
        p_sage = _sigmoid(sage_r["test_logits"])

        # 4 & 5. Embedding + LightGBM Fusion
        def _fus_probs(gnn_model: torch.nn.Module, name: str) -> Tuple[np.ndarray, float]:
            emb = extract_order_embeddings(gnn_model, snaps, name, dataset_hash, s)
            def _xy(sp: str, target_oids: Optional[List[str]] = None):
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

        p_hf, th_hf = _fus_probs(hgt, "hgt_s46")
        p_sf, th_sf = _fus_probs(sage, "sage_s46")

        preds = {
            "lightgbm": (p_lgb, th_lgb),
            "hgt": (p_hgt, hgt_r["selected_threshold"]),
            "layernorm_graphsage": (p_sage, sage_r["selected_threshold"]),
            "hgt_emb_lightgbm": (p_hf, th_hf),
            "graphsage_emb_lightgbm": (p_sf, th_sf),
        }
        for mname, (probs, th) in preds.items():
            model_runs[mname]["overall"].append({"seed": s, **compute_extended_metrics(y_test, probs, th)})
            if is_unseen.any():
                model_runs[mname]["unseen"].append({"seed": s, **compute_extended_metrics(y_test[is_unseen], probs[is_unseen], th)})
            if (~is_unseen).any():
                model_runs[mname]["seen"].append({"seed": s, **compute_extended_metrics(y_test[~is_unseen], probs[~is_unseen], th)})

    return {
        "scenario": scenario_name,
        "status": "VALID",
        "isolation_description": isolation_desc,
        "split_validation": split_check,
        "test_unseen_count": int(is_unseen.sum()),
        "test_seen_count": int((~is_unseen).sum()),
        "models": {
            m: {
                "overall": {"aggregate": _aggregate_seed_metrics(d["overall"]), "per_seed": d["overall"]},
                "unseen": {"aggregate": _aggregate_seed_metrics(d["unseen"])} if d["unseen"] else None,
                "seen": {"aggregate": _aggregate_seed_metrics(d["seen"])} if d["seen"] else None,
            }
            for m, d in model_runs.items()
        },
    }


def evaluate_all_cold_start_fallbacks(
    tables: Dict[str, pd.DataFrame],
    unseen_order_ids: Set[str],
    dataset_hash: str,
    seed: int = 42,
) -> Dict[str, Any]:
    """Objective E: Evaluate all 6 cold-start fallback mechanisms on stratified 25% unseen users."""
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
    tr_g, _ = snaps["train"]
    in_dims = get_input_dims(tr_g)
    hgt = HGTFraudClassifier(tr_g.metadata(), in_dims, hidden_channels=48, num_heads=2, num_layers=2, dropout=0.25)
    train_stabilized_graph_model(hgt, snaps, epochs=20, lr=0.006, grad_clip=1.0, seed=seed)
    emb = extract_order_embeddings(hgt, snaps, "hgt_fb46", dataset_hash, seed)

    def _align(sp: str):
        g, nm = snaps[sp]
        oids = emb["splits"][sp]["order_ids"]
        idx = [nm["order"][o] for o in oids]
        return oids, g["order"].x.cpu().numpy()[idx], emb["splits"][sp]["embeddings"], g["order"].y.cpu().numpy()[idx]

    _, Xtr_t, Xtr_e, ytr = _align("train")
    _, Xva_t, Xva_e, yva = _align("val")
    te_oids, Xte_t, Xte_e, yte = _align("test")
    unseen_mask = np.array([o in unseen_order_ids for o in te_oids], dtype=bool)

    # 1. Tabular-only & 6. Feature-only cold-start
    clf_t = lgb.LGBMClassifier(n_estimators=100, learning_rate=0.05, num_leaves=15, class_weight="balanced", random_state=seed, verbose=-1)
    clf_t.fit(Xtr_t, ytr)
    th_t = _select_validation_threshold(yva, clf_t.predict_proba(Xva_t)[:, 1])
    p_tab = clf_t.predict_proba(Xte_t)[:, 1]

    # Fusion model
    clf_f = lgb.LGBMClassifier(n_estimators=100, learning_rate=0.05, num_leaves=15, class_weight="balanced", random_state=seed, verbose=-1)
    clf_f.fit(np.hstack([Xtr_t, Xtr_e]), ytr)
    th_f = _select_validation_threshold(yva, clf_f.predict_proba(np.hstack([Xva_t, Xva_e]))[:, 1])

    # 2. Zero embedding for unseen
    Xte_zero = Xte_e.copy()
    Xte_zero[unseen_mask] = 0.0
    p_zero = clf_f.predict_proba(np.hstack([Xte_t, Xte_zero]))[:, 1]

    # 3. Mean train embedding for unseen
    Xte_mean = Xte_e.copy()
    Xte_mean[unseen_mask] = Xtr_e.mean(axis=0, keepdims=True)
    p_mean = clf_f.predict_proba(np.hstack([Xte_t, Xte_mean]))[:, 1]

    # 4. Type-specific (amount-quartile) prototype embedding from train
    q_edges = np.quantile(Xtr_t[:, 0], [0.0, 0.25, 0.5, 0.75, 1.0])
    Xte_proto = Xte_e.copy()
    for i in np.where(unseen_mask)[0]:
        q_idx = min(3, max(0, int(np.searchsorted(q_edges[1:-1], Xte_t[i, 0]))))
        mask_q = (Xtr_t[:, 0] >= q_edges[q_idx]) & (Xtr_t[:, 0] <= q_edges[q_idx + 1] + 1e-6)
        Xte_proto[i] = Xtr_e[mask_q].mean(axis=0) if mask_q.any() else Xtr_e.mean(axis=0)
    p_proto = clf_f.predict_proba(np.hstack([Xte_t, Xte_proto]))[:, 1]

    # 5. Missing-neighborhood fallback (0 edges passed to HGT)
    te_g, te_maps = snaps["test"]
    empty_edges = {et: torch.zeros((2, 0), dtype=torch.long) for et in te_g.edge_types}
    with torch.no_grad():
        no_nb_emb = hgt.encode_order_embeddings(te_g.x_dict, empty_edges).cpu().numpy()
    te_g_idx = [te_maps["order"][o] for o in te_oids]
    Xte_nonb = Xte_e.copy()
    Xte_nonb[unseen_mask] = no_nb_emb[te_g_idx][unseen_mask]
    p_nonb = clf_f.predict_proba(np.hstack([Xte_t, Xte_nonb]))[:, 1]

    return {
        "fallback_1_tabular_only": compute_extended_metrics(yte, p_tab, th_t),
        "fallback_2_zero_embedding_unseen": compute_extended_metrics(yte, p_zero, th_f),
        "fallback_3_mean_train_embedding_unseen": compute_extended_metrics(yte, p_mean, th_f),
        "fallback_4_type_prototype_embedding_unseen": compute_extended_metrics(yte, p_proto, th_f),
        "fallback_5_missing_neighborhood_unseen": compute_extended_metrics(yte, p_nonb, th_f),
        "fallback_6_feature_only_unseen_subgroup": compute_extended_metrics(yte[unseen_mask], p_tab[unseen_mask], th_t),
    }


def run_stratified_cold_start_suite(
    dataset_dir: str | Path,
    dataset_hash: str,
    seeds: Sequence[int] = (42, 123, 2026),
) -> Dict[str, Any]:
    """Objective C & D: Run corrected S1-S8 stratified cold-start matrix across 3 seeds."""
    base = load_hin_tables(dataset_dir)
    labels_base = base["labels/fraud_labels.csv"]
    ud_base = base["edges/user_device.csv"].merge(labels_base[["user_id", "is_fraud"]].drop_duplicates("user_id"), on="user_id", how="left")
    ud_base["is_fraud"] = ud_base["is_fraud"].fillna(0).astype(int)

    def _isolate_users(prop: float, seed: int = 42):
        t = {k: v.copy() for k, v in base.items()}
        samp = sample_stratified_entities(t["labels/fraud_labels.csv"], "user_id", prop, seed=seed)
        iso_o = set(t["labels/fraud_labels.csv"].loc[t["labels/fraud_labels.csv"]["user_id"].isin(samp["isolated_entities"]), "order_id"])
        t["nodes/orders.csv"].loc[t["nodes/orders.csv"]["order_id"].isin(iso_o), "split"] = "test"
        return t, iso_o, samp["strata_counts"]

    def _isolate_devices(prop: float, seed: int = 42):
        t = {k: v.copy() for k, v in base.items()}
        samp = sample_stratified_entities(ud_base, "device_id", prop, seed=seed)
        iso_u = set(t["edges/user_device.csv"].loc[t["edges/user_device.csv"]["device_id"].isin(samp["isolated_entities"]), "user_id"])
        iso_o = set(t["labels/fraud_labels.csv"].loc[t["labels/fraud_labels.csv"]["user_id"].isin(iso_u), "order_id"])
        t["nodes/orders.csv"].loc[t["nodes/orders.csv"]["order_id"].isin(iso_o), "split"] = "test"
        return t, iso_o, samp["strata_counts"]

    scenarios: Dict[str, Any] = {}
    scenarios["S1_chronological"] = _run_scenario_multiseed(
        {k: v.copy() for k, v in base.items()}, set(), "S1_chronological", "none", dataset_hash, seeds
    )

    t2, o2, sc2 = _isolate_users(0.10)
    scenarios["S2_user_10pct"] = _run_scenario_multiseed(t2, o2, "S2_user_10pct", f"10% stratified users {sc2}", dataset_hash, seeds)

    t3, o3, sc3 = _isolate_users(0.25)
    scenarios["S3_user_25pct"] = _run_scenario_multiseed(t3, o3, "S3_user_25pct", f"25% stratified users {sc3}", dataset_hash, seeds)

    t4, o4, sc4 = _isolate_users(0.50)
    scenarios["S4_user_50pct"] = _run_scenario_multiseed(t4, o4, "S4_user_50pct", f"50% stratified users {sc4}", dataset_hash, seeds)

    t5a, o5a, sc5a = _isolate_devices(0.10)
    scenarios["S5_device_10pct"] = _run_scenario_multiseed(t5a, o5a, "S5_device_10pct", f"10% stratified devices {sc5a}", dataset_hash, seeds)

    t5b, o5b, sc5b = _isolate_devices(0.25)
    scenarios["S5_device_25pct"] = _run_scenario_multiseed(t5b, o5b, "S5_device_25pct", f"25% stratified devices {sc5b}", dataset_hash, seeds)

    t6 = {k: v.copy() for k, v in t3.items()}
    o6 = o3 | o5b
    t6["nodes/orders.csv"].loc[t6["nodes/orders.csv"]["order_id"].isin(o6), "split"] = "test"
    scenarios["S6_combined_user_device_25pct"] = _run_scenario_multiseed(
        t6, o6, "S6_combined_user_device_25pct", "25% stratified users + 25% stratified devices", dataset_hash, seeds
    )

    scenarios["S7_cold_start_feature_degradation"] = _run_scenario_multiseed(
        {k: v.copy() for k, v in t3.items()}, o3, "S7_cold_start_feature_degradation",
        "25% stratified users + degraded historical order features", dataset_hash, seeds, degrade_isolated_features=True
    )

    t8 = {k: v.copy() for k, v in base.items()}
    rng = np.random.default_rng(42)
    norm_te_u = sorted(set(t8["labels/fraud_labels.csv"].loc[
        (t8["labels/fraud_labels.csv"]["split"] == "test") & (t8["labels/fraud_labels.csv"]["is_fraud"] == 0), "user_id"
    ]))
    if len(norm_te_u) >= 10:
        pool = t8["edges/user_device.csv"]["device_id"].iloc[:10].tolist()
        m_ud = t8["edges/user_device.csv"]["user_id"].isin(norm_te_u[: len(norm_te_u) // 2])
        t8["edges/user_device.csv"].loc[m_ud, "device_id"] = rng.choice(pool, size=int(m_ud.sum()), replace=True)
    scenarios["S8_infra_sharing_shift"] = _run_scenario_multiseed(
        t8, set(), "S8_infra_sharing_shift", "50% normal test users shifted to shared devices", dataset_hash, seeds
    )

    fallbacks = evaluate_all_cold_start_fallbacks({k: v.copy() for k, v in t3.items()}, o3, dataset_hash, seed=seeds[0])

    return {"scenarios": scenarios, "fallbacks_on_S3_user_25pct": fallbacks}
