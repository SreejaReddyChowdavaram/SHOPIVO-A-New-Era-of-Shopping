"""
SHOPIVO Sprint 3D — Model Probability Calibration Analyzer.
Computes Brier score, Expected Calibration Error (ECE), and reliability bins.
Handles empty bins and small-sample warnings honestly.
"""

from typing import Any, Dict, List

import numpy as np
from sklearn.metrics import brier_score_loss


def analyze_calibration(
    y_true: np.ndarray,
    y_prob: np.ndarray,
    n_bins: int = 10,
    min_reliable_samples: int = 30,
) -> Dict[str, Any]:
    n = len(y_true)
    if n == 0 or len(y_prob) == 0:
        return {
            "status": "UNAVAILABLE",
            "reason": "No eligible samples for calibration analysis.",
            "reliable": False,
            "bins": [],
        }

    brier = round(float(brier_score_loss(y_true, y_prob)), 4)
    bin_edges = np.linspace(0.0, 1.0, n_bins + 1)
    bins: List[Dict[str, Any]] = []
    ece = 0.0

    for i in range(n_bins):
        low, high = float(bin_edges[i]), float(bin_edges[i + 1])
        if i == n_bins - 1:
            mask = (y_prob >= low) & (y_prob <= high)
        else:
            mask = (y_prob >= low) & (y_prob < high)

        count = int(mask.sum())
        if count == 0:
            bins.append({
                "bin_range": f"{low:.2f}-{high:.2f}",
                "count": 0,
                "is_empty": True,
                "is_small_bin": True,
                "mean_predicted_prob": None,
                "observed_fraud_rate": None,
                "calibration_gap": None,
            })
            continue

        mean_pred = float(y_prob[mask].mean())
        obs_rate = float(y_true[mask].mean())
        gap = abs(mean_pred - obs_rate)
        ece += (count / n) * gap

        bins.append({
            "bin_range": f"{low:.2f}-{high:.2f}",
            "count": count,
            "is_empty": False,
            "is_small_bin": count < 5,
            "mean_predicted_prob": round(mean_pred, 4),
            "observed_fraud_rate": round(obs_rate, 4),
            "calibration_gap": round(gap, 4),
        })

    reliable = n >= min_reliable_samples and len(np.unique(y_true)) >= 2

    return {
        "status": "AVAILABLE",
        "reliable": reliable,
        "sample_size": n,
        "brier_score": brier,
        "expected_calibration_error": round(ece, 4),
        "n_bins": n_bins,
        "note": (
            "Calibration metrics computed."
            if reliable
            else f"Sample size (n={n}) is below {min_reliable_samples} or single-class; treat calibration metrics as preliminary only."
        ),
        "bins": bins,
    }
