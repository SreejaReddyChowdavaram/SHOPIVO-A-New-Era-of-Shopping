"""
SHOPIVO Sprint 44 — Graph Model Probability Calibration.

Implements validation-only probability calibration (Temperature Scaling, Platt Scaling,
and Isotonic Regression) with ECE, Brier score, log loss, and calibration curves.
Strictly forbids fitting calibrators on test labels.
"""

from __future__ import annotations

from pathlib import Path
from typing import Any, Dict, List, Optional

import numpy as np
from scipy.optimize import minimize_scalar
from sklearn.isotonic import IsotonicRegression
from sklearn.linear_model import LogisticRegression

from src.evaluation.advanced_research_eval import compute_advanced_metrics


def _sigmoid(x: np.ndarray) -> np.ndarray:
    x_clip = np.clip(x, -40.0, 40.0)
    return 1.0 / (1.0 + np.exp(-x_clip))


def expected_calibration_error(
    y_true: np.ndarray,
    y_prob: np.ndarray,
    n_bins: int = 10,
) -> float:
    """Compute Expected Calibration Error (ECE) over uniform probability bins."""
    y_t = np.asarray(y_true, dtype=float)
    y_p = np.clip(np.asarray(y_prob, dtype=float), 0.0, 1.0)
    if len(y_t) == 0:
        return 0.0
    bins = np.linspace(0.0, 1.0, n_bins + 1)
    ece = 0.0
    for i in range(n_bins):
        lo, hi = bins[i], bins[i + 1]
        if i == n_bins - 1:
            mask = (y_p >= lo) & (y_p <= hi)
        else:
            mask = (y_p >= lo) & (y_p < hi)
        count = int(mask.sum())
        if count > 0:
            acc = float(y_t[mask].mean())
            conf = float(y_p[mask].mean())
            ece += (count / len(y_t)) * abs(acc - conf)
    return round(float(ece), 4)


def calibration_curve_data(
    y_true: np.ndarray,
    y_prob: np.ndarray,
    n_bins: int = 10,
) -> List[Dict[str, Any]]:
    """Return bin-level calibration curve summary (mean predicted vs empirical fraud rate)."""
    y_t = np.asarray(y_true, dtype=float)
    y_p = np.clip(np.asarray(y_prob, dtype=float), 0.0, 1.0)
    bins = np.linspace(0.0, 1.0, n_bins + 1)
    curve: List[Dict[str, Any]] = []
    for i in range(n_bins):
        lo, hi = float(bins[i]), float(bins[i + 1])
        mask = (y_p >= lo) & (y_p <= hi) if i == n_bins - 1 else (y_p >= lo) & (y_p < hi)
        cnt = int(mask.sum())
        curve.append({
            "bin_lower": round(lo, 2),
            "bin_upper": round(hi, 2),
            "count": cnt,
            "mean_pred": round(float(y_p[mask].mean()), 4) if cnt > 0 else None,
            "frac_pos": round(float(y_t[mask].mean()), 4) if cnt > 0 else None,
        })
    return curve


def fit_temperature_scaler(logits_val: np.ndarray, y_val: np.ndarray) -> float:
    """Fit scalar temperature T > 0 minimizing validation NLL."""
    logits = np.asarray(logits_val, dtype=float)
    y = np.asarray(y_val, dtype=float)

    def nll(temp: float) -> float:
        p = np.clip(_sigmoid(logits / max(temp, 1e-3)), 1e-7, 1.0 - 1e-7)
        return float(-np.mean(y * np.log(p) + (1.0 - y) * np.log(1.0 - p)))

    res = minimize_scalar(nll, bounds=(0.1, 10.0), method="bounded")
    return round(float(res.x), 4)


def fit_platt_scaler(logits_val: np.ndarray, y_val: np.ndarray) -> Optional[LogisticRegression]:
    """Fit Platt scaling (logistic regression on validation logits)."""
    y = np.asarray(y_val, dtype=int)
    if len(np.unique(y)) < 2:
        return None
    lr = LogisticRegression(C=1.0, solver="lbfgs", max_iter=500)
    lr.fit(np.asarray(logits_val, dtype=float).reshape(-1, 1), y)
    return lr


def fit_isotonic_scaler(probs_val: np.ndarray, y_val: np.ndarray) -> Optional[IsotonicRegression]:
    """Fit Isotonic Regression on validation probabilities."""
    y = np.asarray(y_val, dtype=float)
    if len(np.unique(y)) < 2:
        return None
    iso = IsotonicRegression(out_of_bounds="clip")
    iso.fit(np.asarray(probs_val, dtype=float), y)
    return iso


def _score_probs(y_true: np.ndarray, y_prob: np.ndarray, threshold: float) -> Dict[str, Any]:
    m = compute_advanced_metrics(y_true, y_prob, threshold=threshold)
    m["ece"] = expected_calibration_error(y_true, y_prob, n_bins=10)
    m["calibration_curve"] = calibration_curve_data(y_true, y_prob, n_bins=10)
    return m


def evaluate_calibration_suite(
    logits_val: np.ndarray,
    y_val: np.ndarray,
    logits_test: np.ndarray,
    y_test: np.ndarray,
    threshold: float = 0.5,
    save_plot_path: Optional[str | Path] = None,
) -> Dict[str, Any]:
    """
    Fit Temperature, Platt, and Isotonic calibrators strictly on validation data
    and evaluate once on test data.
    """
    l_val = np.asarray(logits_val, dtype=float)
    l_test = np.asarray(logits_test, dtype=float)
    p_val_raw = _sigmoid(l_val)
    p_test_raw = _sigmoid(l_test)

    # 1. Temperature scaling
    temp = fit_temperature_scaler(l_val, y_val)
    p_test_temp = _sigmoid(l_test / temp)

    # 2. Platt scaling
    platt = fit_platt_scaler(l_val, y_val)
    p_test_platt = platt.predict_proba(l_test.reshape(-1, 1))[:, 1] if platt is not None else p_test_raw

    # 3. Isotonic regression
    iso = fit_isotonic_scaler(p_val_raw, y_val)
    p_test_iso = iso.predict(p_test_raw) if iso is not None else p_test_raw

    methods = {
        "raw": _score_probs(y_test, p_test_raw, threshold),
        "temperature_scaling": {
            "temperature": temp,
            **_score_probs(y_test, p_test_temp, threshold),
        },
        "platt_scaling": _score_probs(y_test, p_test_platt, threshold),
        "isotonic_regression": _score_probs(y_test, p_test_iso, threshold),
    }

    if save_plot_path is not None:
        import matplotlib
        matplotlib.use("Agg")
        import matplotlib.pyplot as plt

        fig, ax = plt.subplots(figsize=(6, 5))
        ax.plot([0, 1], [0, 1], "k--", label="Perfectly calibrated")
        for name in ("raw", "temperature_scaling", "platt_scaling", "isotonic_regression"):
            pts = [b for b in methods[name]["calibration_curve"] if b["count"] > 0]
            if pts:
                ax.plot([b["mean_pred"] for b in pts], [b["frac_pos"] for b in pts], marker="o", label=name)
        ax.set_xlabel("Mean predicted probability")
        ax.set_ylabel("Empirical fraud fraction")
        ax.set_title("GNN Probability Calibration Curve (Test Split)")
        ax.legend(loc="best", fontsize=8)
        out_p = Path(save_plot_path)
        out_p.parent.mkdir(parents=True, exist_ok=True)
        fig.tight_layout()
        fig.savefig(out_p, dpi=120)
        plt.close(fig)

    return {
        "fitted_on": "val",
        "evaluated_on": "test",
        "val_size": int(len(y_val)),
        "test_size": int(len(y_test)),
        "methods": methods,
        "limitations": [
            "Calibrators are fitted on a small synthetic validation split (~1,000 orders) and assume stationary fraud prevalence (~12%).",
            "Isotonic regression can overfit small validation sets; temperature/Platt scaling preserve rank ordering (ROC-AUC/PR-AUC).",
        ],
    }
