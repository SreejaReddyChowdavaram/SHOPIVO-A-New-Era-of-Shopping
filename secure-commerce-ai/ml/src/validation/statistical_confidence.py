"""
SHOPIVO Sprint 12 — Bootstrap Statistical Confidence & Multi-Seed Uncertainty Analyzer.

Computes reproducible bootstrap confidence intervals for fraud detection metrics
without fabricating CIs on empty, single-class, or undersized datasets.
"""

from __future__ import annotations

from typing import Any, Dict, List, Optional

import numpy as np
from sklearn.metrics import (
    average_precision_score,
    balanced_accuracy_score,
    confusion_matrix,
    f1_score,
    precision_score,
    recall_score,
    roc_auc_score,
)


MAX_BOOTSTRAP_ITERATIONS = 1000


def _compute_point_metrics(y_true: np.ndarray, y_prob: np.ndarray, threshold: float) -> Dict[str, Optional[float]]:
    y_pred = (y_prob >= threshold).astype(int)
    tn, fp, fn, tp = confusion_matrix(y_true, y_pred, labels=[0, 1]).ravel()
    spec = float(tn / (tn + fp)) if (tn + fp) > 0 else 0.0
    fpr = float(fp / (fp + tn)) if (fp + tn) > 0 else 0.0
    fnr = float(fn / (fn + tp)) if (fn + tp) > 0 else 0.0

    has_both = len(np.unique(y_true)) >= 2
    return {
        "precision": float(precision_score(y_true, y_pred, zero_division=0)),
        "recall": float(recall_score(y_true, y_pred, zero_division=0)),
        "f1": float(f1_score(y_true, y_pred, zero_division=0)),
        "specificity": spec,
        "balanced_accuracy": float(balanced_accuracy_score(y_true, y_pred)) if has_both else None,
        "roc_auc": float(roc_auc_score(y_true, y_prob)) if has_both else None,
        "pr_auc": float(average_precision_score(y_true, y_prob)) if has_both else None,
        "fpr": fpr,
        "fnr": fnr,
    }


def bootstrap_metric_confidence_intervals(
    y_true: np.ndarray,
    y_prob: np.ndarray,
    threshold: float = 0.5,
    n_bootstrap: int = 200,
    confidence_level: float = 0.95,
    stratified: bool = True,
    seed: int = 42,
    min_samples: int = 30,
    min_positives: int = 5,
    min_negatives: int = 5,
) -> Dict[str, Any]:
    if n_bootstrap < 10 or n_bootstrap > MAX_BOOTSTRAP_ITERATIONS:
        raise ValueError(f"n_bootstrap must be between 10 and {MAX_BOOTSTRAP_ITERATIONS}.")
    if not (0.50 < confidence_level < 0.999):
        raise ValueError("confidence_level must be in (0.50, 0.999).")

    y_t = np.asarray(y_true)
    y_p = np.asarray(y_prob, dtype=float)
    if len(y_t) != len(y_p):
        raise ValueError("y_true and y_prob must have identical lengths.")

    n = len(y_t)
    if n == 0:
        return {
            "status": "NO_DATA",
            "confidence_level": confidence_level,
            "sample_size": 0,
            "positive_count": 0,
            "negative_count": 0,
            "valid_iterations": 0,
            "failed_iterations": 0,
            "metrics": {},
            "limitations": ["Dataset is empty; no confidence intervals computed."],
            "methodology": "Stratified/standard percentile bootstrap; withheld on empty or insufficient samples.",
        }

    pos_idx = np.where(y_t == 1)[0]
    neg_idx = np.where(y_t == 0)[0]
    pos_n = int(len(pos_idx))
    neg_n = int(len(neg_idx))

    if n < min_samples or pos_n < min_positives or neg_n < min_negatives:
        return {
            "status": "INSUFFICIENT_DATA",
            "confidence_level": confidence_level,
            "sample_size": n,
            "positive_count": pos_n,
            "negative_count": neg_n,
            "valid_iterations": 0,
            "failed_iterations": 0,
            "metrics": {},
            "limitations": [
                f"Sample/class counts (n={n}, pos={pos_n}, neg={neg_n}) are below minimum requirements "
                f"(n>={min_samples}, pos>={min_positives}, neg>={min_negatives}); CIs withheld to avoid misleading estimates."
            ],
            "methodology": "Percentile bootstrap withheld below minimum sample/class thresholds.",
        }

    rng = np.random.default_rng(seed)
    point = _compute_point_metrics(y_t, y_p, threshold)
    metric_names = list(point.keys())
    samples: Dict[str, List[float]] = {m: [] for m in metric_names}
    valid_iters = 0
    failed_iters = 0
    failure_reasons: List[str] = []

    for _ in range(n_bootstrap):
        if stratified:
            s_pos = rng.choice(pos_idx, size=pos_n, replace=True)
            s_neg = rng.choice(neg_idx, size=neg_n, replace=True)
            idx = np.concatenate([s_pos, s_neg])
        else:
            idx = rng.choice(np.arange(n), size=n, replace=True)

        yb = y_t[idx]
        pb = y_p[idx]
        if len(np.unique(yb)) < 2:
            failed_iters += 1
            if "Single-class bootstrap resample" not in failure_reasons:
                failure_reasons.append("Single-class bootstrap resample")
            continue

        m_vals = _compute_point_metrics(yb, pb, threshold)
        valid_iters += 1
        for k, v in m_vals.items():
            if v is not None and np.isfinite(v):
                samples[k].append(float(v))

    alpha = (1.0 - confidence_level) / 2.0
    low_q = alpha * 100.0
    high_q = (1.0 - alpha) * 100.0

    ci_report: Dict[str, Dict[str, Any]] = {}
    for k in metric_names:
        vals = samples[k]
        ci_report[k] = {
            "point_estimate": round(point[k], 4) if point[k] is not None else None,
            "lower_bound": round(float(np.percentile(vals, low_q)), 4) if vals else None,
            "upper_bound": round(float(np.percentile(vals, high_q)), 4) if vals else None,
        }

    return {
        "status": "COMPUTED",
        "confidence_level": confidence_level,
        "sample_size": n,
        "positive_count": pos_n,
        "negative_count": neg_n,
        "valid_iterations": valid_iters,
        "failed_iterations": failed_iters,
        "failure_reasons": failure_reasons,
        "metrics": ci_report,
        "limitations": [
            "Bootstrap intervals assume independent or stratified exchangeability and may underestimate uncertainty under strong temporal drift."
        ],
        "methodology": f"{'Stratified' if stratified else 'Standard'} percentile bootstrap (B={n_bootstrap}, seed={seed}, level={confidence_level}).",
    }
