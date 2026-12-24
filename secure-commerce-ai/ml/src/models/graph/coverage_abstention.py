"""
SHOPIVO Sprint 52 — Coverage-Constrained Abstention & Validation-Quantile Reliability.

Implements offline research-only coverage-constrained abstention targeting 70%, 80%,
90%, and 95% coverage using validation-derived quantiles (never fitted on test labels).
"""

from __future__ import annotations

from typing import Any, Dict, Optional, Sequence

import numpy as np

from src.evaluation.drift_detector import compute_calibration_drift
from src.training.sprint45_cold_start import compute_extended_metrics


def compute_reliability_scores(
    fused_probs: np.ndarray,
    disagreement_std: np.ndarray,
    available_models: int = 5,
    total_models: int = 5,
    strategy: str = "multi_signal",
) -> np.ndarray:
    """Compute per-order reliability scores in [0, 1] without using target labels."""
    p = np.asarray(fused_probs, dtype=float)
    d = np.asarray(disagreement_std, dtype=float)
    if len(p) == 0:
        raise ValueError("Cannot compute reliability scores on empty array.")
    if len(p) != len(d):
        raise ValueError("fused_probs and disagreement_std length mismatch.")
    if not np.isfinite(p).all() or not np.isfinite(d).all():
        raise ValueError("Non-finite probabilities or disagreement values.")

    conf = np.clip(np.abs(p - 0.5) * 2.0, 0.0, 1.0)
    agree = np.clip(1.0 - (d / 0.5), 0.0, 1.0)
    avail_ratio = float(np.clip(available_models / max(1, total_models), 0.0, 1.0))

    if strategy == "confidence_only":
        return conf
    if strategy == "disagreement_only":
        return agree
    return 0.45 * conf + 0.40 * agree + 0.15 * avail_ratio


class CoverageConstrainedAbstention:
    """Validation-quantile abstention policy targeting a fixed nominal coverage."""

    def __init__(self, target_coverage: float = 0.80, strategy: str = "multi_signal") -> None:
        if not (0.0 < target_coverage <= 1.0):
            raise ValueError("target_coverage must be in (0, 1].")
        self.target_coverage = float(target_coverage)
        self.strategy = strategy
        self.threshold: Optional[float] = None
        self.fitted_split: Optional[str] = None

    def fit(self, val_scores: np.ndarray, split: str = "val") -> float:
        """Fit quantile threshold strictly on validation reliability scores."""
        if split == "test":
            raise ValueError("Refusing to fit coverage threshold on 'test' split.")
        s = np.asarray(val_scores, dtype=float)
        if len(s) == 0 or not np.isfinite(s).all():
            raise ValueError("Validation reliability scores must be non-empty and finite.")
        if self.target_coverage >= 1.0:
            self.threshold = -np.inf
        else:
            self.threshold = float(np.quantile(s, 1.0 - self.target_coverage))
        self.fitted_split = split
        return round(self.threshold, 6) if np.isfinite(self.threshold) else float("-inf")

    def apply(self, scores: np.ndarray) -> Dict[str, Any]:
        """Apply frozen validation threshold to obtain covered & abstained masks."""
        if self.threshold is None:
            raise RuntimeError("CoverageConstrainedAbstention must be fitted on validation data first.")
        s = np.asarray(scores, dtype=float)
        if len(s) == 0 or not np.isfinite(s).all():
            raise ValueError("Scores must be non-empty and finite.")
        covered = s >= self.threshold
        abstained = ~covered
        actual_cov = float(np.mean(covered))
        return {
            "target_coverage": self.target_coverage,
            "actual_coverage": round(actual_cov, 4),
            "coverage_error": round(actual_cov - self.target_coverage, 4),
            "abstention_rate": round(float(np.mean(abstained)), 4),
            "covered_count": int(np.sum(covered)),
            "abstained_count": int(np.sum(abstained)),
            "threshold": round(self.threshold, 6) if np.isfinite(self.threshold) else None,
            "covered_mask": covered,
            "abstained_mask": abstained,
        }


def evaluate_selective_performance(
    y_true: np.ndarray,
    y_prob: np.ndarray,
    covered_mask: np.ndarray,
    threshold: float = 0.5,
) -> Dict[str, Any]:
    """Evaluate selective metrics on covered examples and descriptive stats on abstained."""
    y = np.asarray(y_true, dtype=int)
    p = np.asarray(y_prob, dtype=float)
    cov = np.asarray(covered_mask, dtype=bool)
    ab = ~cov

    out: Dict[str, Any] = {
        "overall": compute_extended_metrics(y, p, threshold),
        "covered_count": int(cov.sum()),
        "abstained_count": int(ab.sum()),
        "covered_fraud_prevalence": round(float(y[cov].mean()), 4) if cov.any() else None,
        "abstained_fraud_prevalence": round(float(y[ab].mean()), 4) if ab.any() else None,
    }
    if cov.any() and len(np.unique(y[cov])) >= 2:
        m_cov = compute_extended_metrics(y[cov], p[cov], threshold)
        m_cov.update(compute_calibration_drift(y[cov], p[cov], threshold))
        out["covered"] = m_cov
    else:
        out["covered"] = {"status": "INSUFFICIENT_OR_SINGLE_CLASS", "sample_count": int(cov.sum())}

    if ab.any() and len(np.unique(y[ab])) >= 2:
        out["abstained"] = compute_extended_metrics(y[ab], p[ab], threshold)
    else:
        out["abstained"] = {"status": "INSUFFICIENT_OR_SINGLE_CLASS", "sample_count": int(ab.sum())}

    return out
