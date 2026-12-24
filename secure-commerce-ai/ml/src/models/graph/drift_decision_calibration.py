"""
SHOPIVO Sprint 54 — Drift-Aware Decision Calibration & Validation-Only Threshold Selection.

Strictly offline research module. All supervised threshold & calibrator fitting is
restricted to split='val'. Refuses test labels, scenario labels, and fraud-ring IDs.
"""

from __future__ import annotations

from typing import Any, Dict, List, Optional, Sequence

import numpy as np
from sklearn.linear_model import LogisticRegression

from src.models.graph.drift_adaptive_reliability import FORBIDDEN_ADAPTATION_KEYS, _slice_metrics

THRESHOLD_STRATEGIES = (
    "fixed_0.5",
    "val_max_f1",
    "chrono_val_max_f1",
    "precision_constrained",
    "recall_constrained",
    "fpr_constrained",
    "cost_sensitive",
    "calibration_assisted_unlabeled_quantile",
)


def summarize_probability_distribution(probs: np.ndarray) -> Dict[str, float]:
    """Audit probability compression and distribution shift (label-free)."""
    p = np.asarray(probs, dtype=float)
    if len(p) == 0 or not np.isfinite(p).all():
        raise ValueError("Probabilities must be non-empty and finite.")
    return {
        "mean": round(float(np.mean(p)), 4),
        "std": round(float(np.std(p)), 4),
        "p05": round(float(np.quantile(p, 0.05)), 4),
        "p50": round(float(np.quantile(p, 0.50)), 4),
        "p95": round(float(np.quantile(p, 0.95)), 4),
        "p99": round(float(np.quantile(p, 0.99)), 4),
        "frac_ge_0.5": round(float(np.mean(p >= 0.5)), 4),
        "frac_in_0.3_0.7": round(float(np.mean((p >= 0.3) & (p <= 0.7))), 4),
    }


def _grid_thresholds(p: np.ndarray) -> np.ndarray:
    qs = np.linspace(0.02, 0.98, 97)
    cand = np.unique(np.concatenate([np.quantile(p, qs), np.linspace(0.05, 0.95, 37)]))
    return np.clip(cand, 1e-4, 1.0 - 1e-4)


class ValidationDecisionThresholdSuite:
    """Fits and evaluates all 8 decision threshold strategies strictly on validation data."""

    def __init__(self, fn_cost: float = 5.0, fp_cost: float = 1.0, min_prec: float = 0.70, min_rec: float = 0.70, max_fpr: float = 0.05) -> None:
        self.fn_cost = float(fn_cost)
        self.fp_cost = float(fp_cost)
        self.min_prec = float(min_prec)
        self.min_rec = float(min_rec)
        self.max_fpr = float(max_fpr)
        self.thresholds: Dict[str, float] = {}
        self.platt: Optional[LogisticRegression] = None
        self.val_pos_rate_cal: Optional[float] = None
        self.fitted_split: Optional[str] = None

    def fit(self, y_val: np.ndarray, p_val: np.ndarray, split: str = "val", **forbidden: Any) -> Dict[str, float]:
        bad = FORBIDDEN_ADAPTATION_KEYS.intersection(forbidden.keys())
        if bad:
            raise ValueError(f"Forbidden leakage keys passed to threshold fit: {sorted(bad)}")
        if split == "test":
            raise ValueError("Refusing to fit decision thresholds on 'test' split.")

        y = np.asarray(y_val, dtype=int)
        p = np.asarray(p_val, dtype=float)
        if len(y) == 0 or len(y) != len(p) or not np.isfinite(p).all():
            raise ValueError("Validation arrays must be non-empty, equal-length, and finite.")
        if len(np.unique(y)) < 2:
            raise ValueError("Validation labels must contain both classes.")

        grid = _grid_thresholds(p)

        def _best_f1(yy: np.ndarray, pp: np.ndarray) -> float:
            best_t, best_v = 0.5, -1.0
            for th in _grid_thresholds(pp):
                yp = (pp >= th).astype(int)
                tp = int(np.sum((yy == 1) & (yp == 1)))
                fp = int(np.sum((yy == 0) & (yp == 1)))
                fn = int(np.sum((yy == 1) & (yp == 0)))
                f1 = (2 * tp) / max(1, 2 * tp + fp + fn)
                if f1 > best_v:
                    best_v, best_t = f1, float(th)
            return best_t

        t_f1 = _best_f1(y, p)
        mid = max(10, len(y) // 2)
        t_chrono = _best_f1(y[mid:], p[mid:]) if len(np.unique(y[mid:])) >= 2 else t_f1

        # Precision-constrained (max recall s.t. precision >= min_prec)
        t_prec, best_rec_p = t_f1, -1.0
        # Recall-constrained (max precision s.t. recall >= min_rec)
        t_rec, best_prec_r = t_f1, -1.0
        # FPR-constrained (max recall s.t. FPR <= max_fpr)
        t_fpr, best_rec_f = t_f1, -1.0
        # Cost-sensitive (min fn_cost*FN + fp_cost*FP)
        t_cost, best_cost = t_f1, float("inf")

        n_pos = max(1, int(np.sum(y == 1)))
        n_neg = max(1, int(np.sum(y == 0)))

        for th in grid:
            yp = (p >= th).astype(int)
            tp = int(np.sum((y == 1) & (yp == 1)))
            fp = int(np.sum((y == 0) & (yp == 1)))
            fn = int(np.sum((y == 1) & (yp == 0)))
            prec = tp / max(1, tp + fp)
            rec = tp / n_pos
            fpr = fp / n_neg
            cost = self.fn_cost * fn + self.fp_cost * fp

            if (tp + fp) > 0 and prec >= self.min_prec and rec > best_rec_p:
                best_rec_p, t_prec = rec, float(th)
            if rec >= self.min_rec and (tp + fp) > 0 and prec > best_prec_r:
                best_prec_r, t_rec = prec, float(th)
            if fpr <= self.max_fpr and rec > best_rec_f:
                best_rec_f, t_fpr = rec, float(th)
            if cost < best_cost:
                best_cost, t_cost = cost, float(th)

        # Platt calibration on validation logits
        logits = np.log(np.clip(p, 1e-6, 1.0 - 1e-6) / (1.0 - np.clip(p, 1e-6, 1.0 - 1e-6))).reshape(-1, 1)
        platt = LogisticRegression(C=1.0, solver="lbfgs")
        platt.fit(logits, y)
        p_cal = platt.predict_proba(logits)[:, 1]
        t_cal = _best_f1(y, p_cal)
        self.platt = platt
        self.val_pos_rate_cal = float(np.clip(np.mean(p_cal >= t_cal), 0.02, 0.50))

        self.thresholds = {
            "fixed_0.5": 0.5,
            "val_max_f1": round(t_f1, 4),
            "chrono_val_max_f1": round(t_chrono, 4),
            "precision_constrained": round(t_prec, 4),
            "recall_constrained": round(t_rec, 4),
            "fpr_constrained": round(t_fpr, 4),
            "cost_sensitive": round(t_cost, 4),
            "calibration_assisted_unlabeled_quantile": round(t_cal, 4),
        }
        self.fitted_split = split
        return dict(self.thresholds)

    def evaluate_all(self, y_eval: np.ndarray, p_eval: np.ndarray, covered_mask: Optional[np.ndarray] = None) -> Dict[str, Any]:
        if self.fitted_split is None or self.platt is None or self.val_pos_rate_cal is None:
            raise RuntimeError("ValidationDecisionThresholdSuite must be fitted on validation data first.")
        y = np.asarray(y_eval, dtype=int)
        p = np.asarray(p_eval, dtype=float)
        if covered_mask is not None:
            mask = np.asarray(covered_mask, dtype=bool)
            y = y[mask]
            p = p[mask]
        if len(y) == 0:
            return {"status": "EMPTY_SLICE"}

        logits = np.log(np.clip(p, 1e-6, 1.0 - 1e-6) / (1.0 - np.clip(p, 1e-6, 1.0 - 1e-6))).reshape(-1, 1)
        p_cal = self.platt.predict_proba(logits)[:, 1]
        # Unlabeled quantile alignment against validation predicted-positive rate (zero test labels used)
        t_unlab_q = float(np.quantile(p_cal, 1.0 - self.val_pos_rate_cal))

        results: Dict[str, Any] = {
            "prob_distribution": summarize_probability_distribution(p),
        }
        for name, th in self.thresholds.items():
            if name == "calibration_assisted_unlabeled_quantile":
                m = _slice_metrics(y, p_cal, threshold=t_unlab_q)
                m["applied_threshold"] = round(t_unlab_q, 4)
            else:
                m = _slice_metrics(y, p, threshold=th)
                m["applied_threshold"] = round(th, 4)
            results[name] = m
        return results
