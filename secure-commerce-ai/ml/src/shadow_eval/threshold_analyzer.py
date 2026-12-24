"""
SHOPIVO Sprint 3D — Threshold Sensitivity Analyzer.
Advisory only — never modifies registered model thresholds.
"""

from typing import Any, Dict, List, Optional

import numpy as np

from src.shadow_eval.metrics_calculator import compute_classification_metrics


def analyze_thresholds(
    y_true: np.ndarray,
    y_prob: np.ndarray,
    registered_threshold: float = 0.5,
    step: float = 0.05,
    min_precision_constraint: float = 0.80,
    max_fpr_constraint: float = 0.10,
    min_reliable_samples: int = 30,
) -> Dict[str, Any]:
    if len(y_true) == 0 or len(y_prob) == 0:
        return {
            "status": "UNAVAILABLE",
            "reason": "No eligible samples for threshold analysis.",
            "registered_threshold": registered_threshold,
            "advisory_only": True,
            "reliable": False,
            "sweep": [],
        }

    thresholds = [round(t, 2) for t in np.arange(0.05, 0.96, step)]
    sweep: List[Dict[str, Any]] = []

    best_f1_row: Optional[Dict[str, Any]] = None
    best_prec_row: Optional[Dict[str, Any]] = None
    best_fpr_row: Optional[Dict[str, Any]] = None

    for thr in thresholds:
        y_pred = (y_prob >= thr).astype(int)
        m = compute_classification_metrics(y_true, y_pred)
        row = {
            "threshold": thr,
            "precision": m["precision"],
            "recall": m["recall"],
            "f1": m["f1"],
            "specificity": m["specificity"],
            "false_positive_rate": m["false_positive_rate"],
            "false_negative_rate": m["false_negative_rate"],
            "accuracy": m["accuracy"],
            "balanced_accuracy": m["balanced_accuracy"],
            "confusion_matrix": m["confusion_matrix"],
        }
        sweep.append(row)

        if best_f1_row is None or row["f1"] > best_f1_row["f1"]:
            best_f1_row = row
        if row["precision"] >= min_precision_constraint:
            if best_prec_row is None or row["recall"] > best_prec_row["recall"]:
                best_prec_row = row
        if row["false_positive_rate"] <= max_fpr_constraint:
            if best_fpr_row is None or row["recall"] > best_fpr_row["recall"]:
                best_fpr_row = row

    reliable = len(y_true) >= min_reliable_samples and len(np.unique(y_true)) >= 2

    return {
        "status": "AVAILABLE",
        "advisory_only": True,
        "reliable": reliable,
        "sample_size": int(len(y_true)),
        "registered_threshold": registered_threshold,
        "advisory_best_f1_threshold": best_f1_row["threshold"] if (reliable and best_f1_row) else None,
        "advisory_best_precision_constrained_threshold": best_prec_row["threshold"] if (reliable and best_prec_row) else None,
        "advisory_best_fpr_constrained_threshold": best_fpr_row["threshold"] if (reliable and best_fpr_row) else None,
        "note": (
            "Advisory threshold analysis complete."
            if reliable
            else f"Dataset too small or single-class (n={len(y_true)} < {min_reliable_samples}); threshold recommendations withheld."
        ),
        "sweep": sweep,
    }
