"""
SHOPIVO Sprint 3D — Metrics Calculator with Wilson 95% Confidence Intervals.
Handles empty, single-class, and small-sample datasets without fabricating metrics.
"""

import math
from typing import Any, Dict, List, Optional, Tuple

import numpy as np
from sklearn.metrics import (
    accuracy_score,
    average_precision_score,
    balanced_accuracy_score,
    brier_score_loss,
    confusion_matrix,
    f1_score,
    log_loss,
    precision_score,
    recall_score,
    roc_auc_score,
)


def wilson_ci(successes: int, total: int, z: float = 1.96) -> Optional[Tuple[float, float]]:
    """Compute 95% Wilson score confidence interval for a binomial proportion."""
    if total <= 0:
        return None
    p = successes / total
    denom = 1.0 + (z ** 2) / total
    center = (p + (z ** 2) / (2.0 * total)) / denom
    half = (z * math.sqrt((p * (1.0 - p) + (z ** 2) / (4.0 * total)) / total)) / denom
    return (round(max(0.0, center - half), 4), round(min(1.0, center + half), 4))


def compute_classification_metrics(
    y_true: np.ndarray,
    y_pred: np.ndarray,
    y_prob: Optional[np.ndarray] = None,
) -> Dict[str, Any]:
    """
    Compute comprehensive classification & optional probability metrics.
    Class ordering in confusion matrix: [[TN, FP], [FN, TP]].
    """
    n = len(y_true)
    if n == 0:
        return {"status": "UNAVAILABLE", "reason": "Empty evaluation dataset (0 eligible records)."}

    cm = confusion_matrix(y_true, y_pred, labels=[0, 1])
    tn, fp, fn, tp = int(cm[0, 0]), int(cm[0, 1]), int(cm[1, 0]), int(cm[1, 1])

    precision = round(float(precision_score(y_true, y_pred, zero_division=0)), 4)
    recall = round(float(recall_score(y_true, y_pred, zero_division=0)), 4)
    f1 = round(float(f1_score(y_true, y_pred, zero_division=0)), 4)
    accuracy = round(float(accuracy_score(y_true, y_pred)), 4)
    specificity = round(tn / (tn + fp), 4) if (tn + fp) > 0 else 0.0
    fpr = round(fp / (fp + tn), 4) if (fp + tn) > 0 else 0.0
    fnr = round(fn / (fn + tp), 4) if (fn + tp) > 0 else 0.0
    tpr = recall
    tnr = specificity

    unique_classes = len(np.unique(y_true))
    bal_acc = (
        round(float(balanced_accuracy_score(y_true, y_pred)), 4)
        if unique_classes >= 2
        else None
    )

    result: Dict[str, Any] = {
        "status": "AVAILABLE",
        "sample_size": n,
        "accuracy": accuracy,
        "balanced_accuracy": bal_acc,
        "precision": precision,
        "recall": recall,
        "f1": f1,
        "specificity": specificity,
        "false_positive_rate": fpr,
        "false_negative_rate": fnr,
        "true_positive_rate": tpr,
        "true_negative_rate": tnr,
        "confusion_matrix": {"tn": tn, "fp": fp, "fn": fn, "tp": tp, "matrix": [[tn, fp], [fn, tp]]},
        "confidence_intervals_95": {
            "precision": wilson_ci(tp, tp + fp),
            "recall": wilson_ci(tp, tp + fn),
            "false_positive_rate": wilson_ci(fp, fp + tn),
        },
    }

    if y_prob is not None:
        if unique_classes < 2:
            result["roc_auc"] = None
            result["pr_auc"] = None
            result["log_loss"] = None
            result["brier_score"] = round(float(brier_score_loss(y_true, y_prob)), 4)
            result["probability_metrics_note"] = "ROC-AUC, PR-AUC, and Log Loss unavailable: single class in evaluation sample."
        else:
            result["roc_auc"] = round(float(roc_auc_score(y_true, y_prob)), 4)
            result["pr_auc"] = round(float(average_precision_score(y_true, y_prob)), 4)
            clipped = np.clip(y_prob, 1e-15, 1.0 - 1e-15)
            result["log_loss"] = round(float(log_loss(y_true, clipped, labels=[0, 1])), 4)
            result["brier_score"] = round(float(brier_score_loss(y_true, y_prob)), 4)

    return result
