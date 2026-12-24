"""
SHOPIVO Sprint 49/50 — Offline Feature, Normalized Graph, Embedding, Prediction & Calibration Drift Detector.

Sprint 50 refactors `compute_graph_drift` to be invariant to cumulative graph-size
growth (comparing mean degrees, degree distributions, normalized relation densities,
isolated-node proportions, and entity-sharing ratios rather than raw edge counts).
"""

from __future__ import annotations

from typing import Any, Dict, List, Optional, Sequence, Tuple

import numpy as np
from scipy.stats import ks_2samp, wasserstein_distance
from sklearn.linear_model import LogisticRegression
from torch_geometric.data import HeteroData

from src.evaluation.advanced_research_eval import compute_advanced_metrics
from src.evaluation.graph_calibration import expected_calibration_error

ORDER_FEATURE_SCHEMA: List[Tuple[str, str]] = [
    ("order_amount", "numeric"),
    ("item_count", "count"),
    ("hour_sin", "cyclical"),
    ("hour_cos", "cyclical"),
    ("user_order_seq", "count"),
]


def compute_psi(ref: np.ndarray, cur: np.ndarray, n_bins: int = 10) -> float:
    """Compute Population Stability Index using reference quantile bins."""
    r = np.asarray(ref, dtype=float)
    c = np.asarray(cur, dtype=float)
    r = r[np.isfinite(r)]
    c = c[np.isfinite(c)]
    if len(r) < 5 or len(c) < 5:
        return 0.0
    qs = np.linspace(0.0, 1.0, n_bins + 1)
    edges = np.unique(np.quantile(r, qs))
    if len(edges) < 2:
        return 0.0
    edges[0] = -np.inf
    edges[-1] = np.inf
    r_cnt, _ = np.histogram(r, bins=edges)
    c_cnt, _ = np.histogram(c, bins=edges)
    r_pct = np.clip(r_cnt / max(1, len(r)), 1e-4, 1.0)
    c_pct = np.clip(c_cnt / max(1, len(c)), 1e-4, 1.0)
    psi = float(np.sum((c_pct - r_pct) * np.log(c_pct / r_pct)))
    return round(psi, 4)


def compute_feature_drift(
    X_ref: np.ndarray,
    X_cur: np.ndarray,
    schema: Sequence[Tuple[str, str]] = ORDER_FEATURE_SCHEMA,
) -> Dict[str, Any]:
    """Compute type-aware feature drift metrics between reference and current matrices."""
    per_feature: Dict[str, Dict[str, Any]] = {}
    psi_vals, wass_vals, ks_vals = [], [], []

    for idx in range(X_ref.shape[1]):
        fname, ftype = schema[idx] if idx < len(schema) else (f"feat_{idx}", "numeric")
        r = np.asarray(X_ref[:, idx], dtype=float)
        c = np.asarray(X_cur[:, idx], dtype=float)
        miss_r = float(np.mean(~np.isfinite(r)))
        miss_c = float(np.mean(~np.isfinite(c)))
        r_f = r[np.isfinite(r)]
        c_f = c[np.isfinite(c)]

        psi = compute_psi(r_f, c_f)
        std_r = max(1e-6, float(np.std(r_f))) if len(r_f) else 1.0
        wass = float(wasserstein_distance(r_f, c_f) / std_r) if (len(r_f) and len(c_f)) else 0.0
        ks_res = ks_2samp(r_f, c_f) if (len(r_f) and len(c_f)) else (0.0, 1.0)
        mean_shift = float((np.mean(c_f) - np.mean(r_f)) / std_r) if (len(r_f) and len(c_f)) else 0.0
        med_shift = float((np.median(c_f) - np.median(r_f)) / std_r) if (len(r_f) and len(c_f)) else 0.0
        var_ratio = float(np.var(c_f) / max(1e-8, np.var(r_f))) if (len(r_f) and len(c_f)) else 1.0
        q90_shift = float((np.quantile(c_f, 0.9) - np.quantile(r_f, 0.9)) / std_r) if (len(r_f) and len(c_f)) else 0.0

        psi_vals.append(psi)
        wass_vals.append(wass)
        ks_vals.append(float(ks_res.statistic))

        per_feature[fname] = {
            "feature_type": ftype,
            "psi": psi,
            "normalized_wasserstein": round(wass, 4),
            "ks_stat": round(float(ks_res.statistic), 4),
            "ks_pvalue": round(float(ks_res.pvalue), 6),
            "mean_shift_std": round(mean_shift, 4),
            "median_shift_std": round(med_shift, 4),
            "variance_ratio": round(var_ratio, 4),
            "q90_shift_std": round(q90_shift, 4),
            "missing_rate_delta": round(miss_c - miss_r, 4),
        }

    return {
        "summary": {
            "max_psi": round(max(psi_vals) if psi_vals else 0.0, 4),
            "mean_psi": round(float(np.mean(psi_vals)) if psi_vals else 0.0, 4),
            "max_norm_wasserstein": round(max(wass_vals) if wass_vals else 0.0, 4),
            "max_ks_stat": round(max(ks_vals) if ks_vals else 0.0, 4),
        },
        "per_feature": per_feature,
    }


def _node_out_degrees(g: HeteroData, ntype: str) -> np.ndarray:
    n = int(g[ntype].x.shape[0]) if ntype in g.node_types else 0
    if n == 0:
        return np.zeros((0,), dtype=int)
    deg = np.zeros((n,), dtype=int)
    for et in g.edge_types:
        if et[0] == ntype and g[et].edge_index.numel() > 0:
            src = g[et].edge_index[0].cpu().numpy()
            deg += np.bincount(src, minlength=n)[:n]
    return deg


def _entity_sharing_rate(g: HeteroData, edge_type: Tuple[str, str, str], dst_type: str) -> float:
    if edge_type not in g.edge_types or dst_type not in g.node_types:
        return 0.0
    n_dst = int(g[dst_type].x.shape[0])
    ei = g[edge_type].edge_index
    if n_dst == 0 or ei.numel() == 0:
        return 0.0
    counts = np.bincount(ei[1].cpu().numpy(), minlength=n_dst)[:n_dst]
    return float(np.mean(counts > 1))


def compute_graph_drift(g_ref: HeteroData, g_cur: HeteroData) -> Dict[str, Any]:
    """
    Compute size-normalized structural graph drift between two HeteroData snapshots.
    Graph-size scaling (more nodes & edges with stable structure) yields ~0 structural drift.
    """
    ref_nodes = sum(int(g_ref[nt].x.shape[0]) for nt in g_ref.node_types)
    cur_nodes = sum(int(g_cur[nt].x.shape[0]) for nt in g_cur.node_types)
    ref_edges = sum(int(g_ref[et].edge_index.shape[1]) for et in g_ref.edge_types)
    cur_edges = sum(int(g_cur[et].edge_index.shape[1]) for et in g_cur.edge_types)

    ref_mean_deg = ref_edges / max(1, ref_nodes)
    cur_mean_deg = cur_edges / max(1, cur_nodes)
    mean_deg_rel_delta = abs(cur_mean_deg - ref_mean_deg) / max(1e-6, ref_mean_deg)

    # Order degree distribution & isolation
    ord_deg_r = _node_out_degrees(g_ref, "order")
    ord_deg_c = _node_out_degrees(g_cur, "order")
    iso_ord_r = float(np.mean(ord_deg_r == 0)) if len(ord_deg_r) else 0.0
    iso_ord_c = float(np.mean(ord_deg_c == 0)) if len(ord_deg_c) else 0.0
    ord_deg_wass = float(wasserstein_distance(ord_deg_r, ord_deg_c)) if (len(ord_deg_r) and len(ord_deg_c)) else 0.0

    # Relation-level normalized edges per source node
    rel_deg_deltas: Dict[str, float] = {}
    max_rel_delta = 0.0
    for et in g_ref.edge_types:
        src_t = et[0]
        r_src = max(1, int(g_ref[src_t].x.shape[0]))
        c_src = max(1, int(g_cur[src_t].x.shape[0])) if src_t in g_cur.node_types else 1
        r_e = int(g_ref[et].edge_index.shape[1]) / r_src
        c_e = (int(g_cur[et].edge_index.shape[1]) / c_src) if et in g_cur.edge_types else 0.0
        rel_d = abs(c_e - r_e) / max(1e-6, r_e) if r_e > 0 else (1.0 if c_e > 0 else 0.0)
        rel_deg_deltas[f"{et[0]}_{et[1]}_{et[2]}"] = round(rel_d, 4)
        max_rel_delta = max(max_rel_delta, rel_d)

    # Node-type proportion shift
    max_ntype_delta = 0.0
    for nt in g_ref.node_types:
        pr = int(g_ref[nt].x.shape[0]) / max(1, ref_nodes)
        pc = (int(g_cur[nt].x.shape[0]) / max(1, cur_nodes)) if nt in g_cur.node_types else 0.0
        max_ntype_delta = max(max_ntype_delta, abs(pc - pr))

    # Entity sharing rates
    dev_share_r = _entity_sharing_rate(g_ref, ("user", "logged_in_from", "device"), "device")
    dev_share_c = _entity_sharing_rate(g_cur, ("user", "logged_in_from", "device"), "device")
    dev_share_delta = abs(dev_share_c - dev_share_r)

    # Size-normalized structural drift score (0 = structurally identical regardless of scale)
    structural_drift_score = max(
        mean_deg_rel_delta,
        abs(iso_ord_c - iso_ord_r),
        dev_share_delta,
        max_ntype_delta * 2.0,
    )

    return {
        "node_count_ratio_info": round(cur_nodes / max(1, ref_nodes), 4),
        "edge_count_ratio": round(cur_edges / max(1, ref_edges), 4),
        "edge_count_ratio_info": round(cur_edges / max(1, ref_edges), 4),
        "mean_degree_ref": round(ref_mean_deg, 4),
        "mean_degree_cur": round(cur_mean_deg, 4),
        "mean_degree_rel_delta": round(mean_deg_rel_delta, 4),
        "order_degree_median_cur": float(np.median(ord_deg_c)) if len(ord_deg_c) else 0.0,
        "order_degree_max_cur": int(np.max(ord_deg_c)) if len(ord_deg_c) else 0,
        "order_degree_wasserstein": round(ord_deg_wass, 4),
        "isolated_order_ratio_ref": round(iso_ord_r, 4),
        "isolated_order_ratio_cur": round(iso_ord_c, 4),
        "device_sharing_rate_ref": round(dev_share_r, 4),
        "device_sharing_rate_cur": round(dev_share_c, 4),
        "device_sharing_delta": round(dev_share_delta, 4),
        "max_node_type_prop_delta": round(max_ntype_delta, 4),
        "max_relation_degree_rel_delta": round(max_rel_delta, 4),
        "structural_drift_score": round(structural_drift_score, 4),
    }


def compute_embedding_drift(emb_ref: np.ndarray, emb_cur: np.ndarray) -> Dict[str, Any]:
    """Compute quantitative embedding drift (centroid shift, cosine dist, Wasserstein, norm delta)."""
    r = np.asarray(emb_ref, dtype=float)
    c = np.asarray(emb_cur, dtype=float)
    mu_r, mu_c = r.mean(axis=0), c.mean(axis=0)
    centroid_l2 = float(np.linalg.norm(mu_c - mu_r))

    nr = max(1e-8, float(np.linalg.norm(mu_r)))
    nc = max(1e-8, float(np.linalg.norm(mu_c)))
    cos_dist = float(1.0 - np.dot(mu_r / nr, mu_c / nc))

    var_r = np.maximum(1e-8, r.var(axis=0))
    var_c = c.var(axis=0)
    mean_var_ratio = float(np.mean(var_c / var_r))

    dim_wass = [float(wasserstein_distance(r[:, d], c[:, d])) for d in range(min(r.shape[1], 16))]
    norm_r = float(np.mean(np.linalg.norm(r, axis=1)))
    norm_c = float(np.mean(np.linalg.norm(c, axis=1)))

    return {
        "centroid_l2_shift": round(centroid_l2, 4),
        "cosine_centroid_distance": round(cos_dist, 6),
        "mean_variance_ratio": round(mean_var_ratio, 4),
        "mean_dim_wasserstein": round(float(np.mean(dim_wass)), 4),
        "mean_norm_ref": round(norm_r, 4),
        "mean_norm_cur": round(norm_c, 4),
        "mean_norm_delta": round(norm_c - norm_r, 4),
    }


def compute_prediction_drift_and_disagreement(
    probs_ref: Dict[str, np.ndarray],
    probs_cur: Dict[str, np.ndarray],
) -> Dict[str, Any]:
    """Compute prediction score drift per model and pairwise disagreement."""
    score_drift: Dict[str, Any] = {}
    for m in probs_ref:
        r = np.asarray(probs_ref[m], dtype=float)
        c = np.asarray(probs_cur[m], dtype=float)
        score_drift[m] = {
            "psi": compute_psi(r, c),
            "ks_stat": round(float(ks_2samp(r, c).statistic), 4),
            "p50_delta": round(float(np.median(c) - np.median(r)), 4),
            "p90_delta": round(float(np.quantile(c, 0.9) - np.quantile(r, 0.9)), 4),
            "high_risk_rate_ref": round(float(np.mean(r >= 0.5)), 4),
            "high_risk_rate_cur": round(float(np.mean(c >= 0.5)), 4),
            "variance_cur": round(float(np.var(c)), 4),
        }

    pairs = [
        ("lightgbm", "hgt"),
        ("lightgbm", "layernorm_graphsage"),
        ("hgt", "layernorm_graphsage"),
        ("hgt_emb_lightgbm", "graphsage_emb_lightgbm"),
    ]
    disagreement: Dict[str, Any] = {}
    for a, b in pairs:
        if a in probs_cur and b in probs_cur:
            pa, pb = probs_cur[a], probs_cur[b]
            disagreement[f"{a}_vs_{b}"] = {
                "mean_abs_prob_diff": round(float(np.mean(np.abs(pa - pb))), 4),
                "binary_flip_rate": round(float(np.mean((pa >= 0.5) != (pb >= 0.5))), 4),
            }

    return {"score_drift": score_drift, "model_disagreement": disagreement}


def compute_calibration_drift(
    y_true: np.ndarray,
    y_prob: np.ndarray,
    threshold: float = 0.5,
) -> Dict[str, Any]:
    """Compute Brier, log loss, ECE, and logistic calibration slope/intercept."""
    m = compute_advanced_metrics(y_true, y_prob, threshold=threshold)
    ece = expected_calibration_error(y_true, y_prob, n_bins=10)
    p_clip = np.clip(np.asarray(y_prob, dtype=float), 1e-6, 1.0 - 1e-6)
    logits = np.log(p_clip / (1.0 - p_clip)).reshape(-1, 1)
    y = np.asarray(y_true, dtype=int)
    slope, intercept = 1.0, 0.0
    if len(np.unique(y)) >= 2:
        lr = LogisticRegression(C=1e4, solver="lbfgs", max_iter=500)
        lr.fit(logits, y)
        slope = float(lr.coef_[0][0])
        intercept = float(lr.intercept_[0])

    return {
        "brier_score": m.get("brier_score"),
        "log_loss": m.get("log_loss"),
        "ece": ece,
        "calibration_slope": round(slope, 4),
        "calibration_intercept": round(intercept, 4),
    }


class DriftDetector:
    """
    Research-only multi-signal drift detector using size-normalized graph drift:
    - Feature PSI: >=0.10 LOW, >=0.25 MODERATE, >=0.50 HIGH, >=1.00 CRITICAL
    - Feature Normalized Wasserstein: >=0.30 MODERATE, >=0.75 HIGH, >=1.20 CRITICAL
    - Normalized Graph Structural Drift Score: >=0.15 MODERATE, >=0.30 HIGH
    - Embedding Cosine Centroid Dist: >=0.05 MODERATE, >=0.15 HIGH
    """

    def evaluate_snapshot(
        self,
        feature_drift: Dict[str, Any],
        graph_drift: Optional[Dict[str, Any]] = None,
        embedding_drift: Optional[Dict[str, Any]] = None,
        prediction_drift: Optional[Dict[str, Any]] = None,
    ) -> Dict[str, Any]:
        max_psi = float(feature_drift["summary"]["max_psi"])
        max_wass = float(feature_drift["summary"]["max_norm_wasserstein"])
        struct_score = float((graph_drift or {}).get("structural_drift_score", 0.0))
        emb_cos = float((embedding_drift or {}).get("cosine_centroid_distance", 0.0))

        signals: List[str] = []
        level_rank = 0  # 0=NORMAL, 1=LOW, 2=MODERATE, 3=HIGH, 4=CRITICAL

        if max_psi >= 1.0 or max_wass >= 1.20:
            level_rank = max(level_rank, 4)
            signals.append(f"critical_feature_shift(psi={max_psi},wass={max_wass})")
        elif max_psi >= 0.50 or max_wass >= 0.75:
            level_rank = max(level_rank, 3)
            signals.append(f"high_feature_shift(psi={max_psi},wass={max_wass})")
        elif max_psi >= 0.25 or max_wass >= 0.30:
            level_rank = max(level_rank, 2)
            signals.append(f"moderate_feature_shift(psi={max_psi},wass={max_wass})")
        elif max_psi >= 0.10:
            level_rank = max(level_rank, 1)
            signals.append(f"low_feature_shift(psi={max_psi})")

        if struct_score >= 0.30:
            level_rank = max(level_rank, 3)
            signals.append(f"high_graph_structural_shift(score={struct_score})")
        elif struct_score >= 0.15:
            level_rank = max(level_rank, 2)
            signals.append(f"moderate_graph_structural_shift(score={struct_score})")

        if emb_cos >= 0.15:
            level_rank = max(level_rank, 3)
            signals.append(f"high_embedding_drift(cos_dist={emb_cos})")
        elif emb_cos >= 0.05:
            level_rank = max(level_rank, 2)
            signals.append(f"moderate_embedding_drift(cos_dist={emb_cos})")

        levels = ("NORMAL", "LOW", "MODERATE", "HIGH", "CRITICAL")
        return {
            "alert_level": levels[level_rank],
            "alert_rank": level_rank,
            "is_drift_detected": level_rank >= 2,
            "triggered_signals": signals,
            "metrics_snapshot": {
                "max_psi": max_psi,
                "max_norm_wasserstein": max_wass,
                "structural_drift_score": struct_score,
                "embedding_cosine_distance": emb_cos,
            },
        }


def evaluate_drift_detector_sequences(
    X_ref: np.ndarray,
    g_ref: HeteroData,
    seeds: Sequence[int] = (42, 123, 2026),
) -> Dict[str, Any]:
    """Evaluate FPR, FNR, precision, recall, and detection delay over synthetic sequences."""
    det = DriftDetector()
    stds = np.maximum(1e-6, X_ref.std(axis=0))

    fp_count, stable_total = 0, 0
    tp_count, fn_count = 0, 0
    delays: List[int] = []

    for s in seeds:
        rng = np.random.default_rng(s)
        for _ in range(5):
            idx = rng.choice(len(X_ref), size=min(400, len(X_ref)), replace=True)
            fd = compute_feature_drift(X_ref, X_ref[idx])
            al = det.evaluate_snapshot(fd)
            stable_total += 1
            if al["is_drift_detected"]:
                fp_count += 1

        for mult in (0.3, 0.8, 1.5):
            X_d = X_ref + mult * stds
            fd = compute_feature_drift(X_ref, X_d)
            al = det.evaluate_snapshot(fd)
            if al["is_drift_detected"]:
                tp_count += 1
                delays.append(1)
            else:
                fn_count += 1

        for step_idx, mult in enumerate((0.0, 0.3, 0.6, 1.0, 1.5)):
            X_step = X_ref + mult * stds
            al = det.evaluate_snapshot(compute_feature_drift(X_ref, X_step))
            if step_idx > 0 and al["is_drift_detected"]:
                delays.append(step_idx)
                break

    fpr = fp_count / max(1, stable_total)
    fnr = fn_count / max(1, tp_count + fn_count)
    prec = tp_count / max(1, tp_count + fp_count)
    rec = tp_count / max(1, tp_count + fn_count)
    return {
        "seeds": list(seeds),
        "stable_windows": stable_total,
        "drifted_windows": tp_count + fn_count,
        "false_positive_rate": round(fpr, 4),
        "false_negative_rate": round(fnr, 4),
        "precision": round(prec, 4),
        "recall": round(rec, 4),
        "mean_detection_delay_steps": round(float(np.mean(delays)), 2) if delays else None,
    }
