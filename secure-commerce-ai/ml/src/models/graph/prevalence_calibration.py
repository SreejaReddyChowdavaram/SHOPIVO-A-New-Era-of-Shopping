"""
SHOPIVO Sprint 55 — Prevalence-Shift Robustness, Label-Free Prevalence Estimation,
Auditable Threshold Calibration & False-Positive Budget Evaluation.

Strictly offline research module. Never uses evaluation labels for threshold fitting,
calibration, prevalence estimation, or policy selection.
"""

from __future__ import annotations

from typing import Any, Dict, List, Optional, Sequence, Tuple

import numpy as np
from sklearn.linear_model import LogisticRegression

from src.models.graph.drift_adaptive_reliability import FORBIDDEN_ADAPTATION_KEYS, _slice_metrics

PREVALENCE_REGIMES: Tuple[Tuple[str, float], ...] = (
    ("P1_1pct", 0.01),
    ("P2_3pct", 0.03),
    ("P3_5pct", 0.05),
    ("P4_8pct", 0.08),
    ("P5_12pct", 0.12),
    ("P6_15pct", 0.15),
    ("P7_20pct", 0.20),
    ("P8_25pct", 0.25),
    ("P9_30pct", 0.30),
)

FP_BUDGETS_PER_1000 = (1, 5, 10, 25, 50, 100)


def resample_for_prevalence(
    y_true: np.ndarray,
    target_prevalence: float,
    total_samples: Optional[int] = None,
    seed: int = 42,
) -> np.ndarray:
    """Deterministically resample indices to achieve `target_prevalence` without modifying features."""
    if not (0.0 < target_prevalence < 1.0):
        raise ValueError("target_prevalence must be in (0, 1).")
    y = np.asarray(y_true, dtype=int)
    pos_idx = np.where(y == 1)[0]
    neg_idx = np.where(y == 0)[0]
    if len(pos_idx) == 0 or len(neg_idx) == 0:
        raise ValueError("Need both positive and negative classes for prevalence resampling.")
    n = int(total_samples) if total_samples is not None else len(y)
    n_pos = max(1, int(round(n * target_prevalence)))
    n_neg = max(1, n - n_pos)
    rng = np.random.default_rng(seed)
    sel_pos = rng.choice(pos_idx, size=n_pos, replace=(n_pos > len(pos_idx)))
    sel_neg = rng.choice(neg_idx, size=n_neg, replace=(n_neg > len(neg_idx)))
    idx = np.concatenate([sel_pos, sel_neg])
    rng.shuffle(idx)
    return idx


def saerens_em_prevalence(
    p_cal: np.ndarray,
    pi_val: float,
    max_iter: int = 50,
    tol: float = 1e-6,
) -> Tuple[float, np.ndarray]:
    """
    Unlabeled EM prior-shift estimator (Saerens et al., 2002).
    Returns (estimated_prevalence, prior_adjusted_posteriors).
    """
    p = np.clip(np.asarray(p_cal, dtype=float), 1e-6, 1.0 - 1e-6)
    pi_v = float(np.clip(pi_val, 1e-4, 1.0 - 1e-4))
    pi_hat = pi_v
    post = p.copy()
    for _ in range(max_iter):
        r1 = pi_hat / pi_v
        r0 = (1.0 - pi_hat) / (1.0 - pi_v)
        num = r1 * p
        den = num + r0 * (1.0 - p)
        post = num / np.maximum(1e-12, den)
        new_pi = float(np.clip(np.mean(post), 1e-4, 1.0 - 1e-4))
        if abs(new_pi - pi_hat) < tol:
            pi_hat = new_pi
            break
        pi_hat = new_pi
    return float(pi_hat), np.clip(post, 1e-6, 1.0 - 1e-6)


def estimate_prevalence_unlabeled(
    p_cal: np.ndarray,
    pi_val: float,
    feature_drift_norm: float = 0.0,
    disagreement_mean: float = 0.0,
    avail_ratio: float = 1.0,
    ew_prev: Optional[float] = None,
    ew_alpha: float = 0.25,
) -> Dict[str, float]:
    """Compare unlabeled prevalence estimators with bounded uncertainty damping."""
    p = np.asarray(p_cal, dtype=float)
    if len(p) == 0 or not np.isfinite(p).all():
        raise ValueError("Probabilities must be non-empty and finite.")

    prob_mean = float(np.mean(p))
    em_est, _ = saerens_em_prevalence(p, pi_val)

    # Uncertainty damping under severe drift, high disagreement, missing models, or small N
    uncertainty = float(
        np.clip(
            0.45 * feature_drift_norm
            + 0.35 * min(1.0, disagreement_mean / 0.25)
            + 0.20 * (1.0 - avail_ratio)
            + (0.25 if len(p) < 100 else 0.0),
            0.0,
            1.0,
        )
    )
    bounded_em = float(np.clip(em_est, max(0.01, pi_val * 0.35), min(0.40, pi_val * 2.5)))
    conservative = float((1.0 - uncertainty) * bounded_em + uncertainty * pi_val)
    rolling_ew = float(conservative if ew_prev is None else (1.0 - ew_alpha) * ew_prev + ew_alpha * conservative)

    return {
        "val_baseline": round(float(pi_val), 4),
        "prob_mean": round(prob_mean, 4),
        "saerens_em": round(em_est, 4),
        "conservative_bounded": round(conservative, 4),
        "rolling_ew": round(rolling_ew, 4),
        "uncertainty": round(uncertainty, 4),
    }


class AuditableThresholdCalibrator:
    """
    Validation-only threshold & calibration suite with strict leakage guards.
    Rejects test splits, evaluation labels, fraud-ring IDs, duplicate IDs,
    non-chronological validation inputs, and non-finite probabilities.
    """

    def __init__(self, fn_cost: float = 5.0, fp_cost: float = 1.0) -> None:
        self.fn_cost = float(fn_cost)
        self.fp_cost = float(fp_cost)
        self.thresholds: Dict[str, float] = {}
        self.fp_budget_thresholds: Dict[int, float] = {}
        self.platt: Optional[LogisticRegression] = None
        self.pi_val: Optional[float] = None
        self.val_pos_rate_cal: Optional[float] = None
        self.fitted_split: Optional[str] = None

    def fit(
        self,
        y_val: np.ndarray,
        p_val: np.ndarray,
        split: str = "val",
        timestamps: Optional[Sequence[float]] = None,
        sample_ids: Optional[Sequence[str]] = None,
        require_chronological: bool = False,
        **forbidden: Any,
    ) -> Dict[str, float]:
        bad = FORBIDDEN_ADAPTATION_KEYS.intersection(forbidden.keys())
        if bad:
            raise ValueError(f"Forbidden leakage inputs rejected: {sorted(bad)}")
        if split == "test":
            raise ValueError("Refusing to fit calibration/thresholds on 'test' split.")

        y = np.asarray(y_val, dtype=int)
        p = np.asarray(p_val, dtype=float)
        if len(y) == 0 or len(y) != len(p) or not np.isfinite(p).all():
            raise ValueError("Validation arrays must be non-empty, equal-length, and finite.")
        if np.any((p < 0.0) | (p > 1.0)):
            raise ValueError("Validation probabilities must lie in [0, 1].")
        if len(np.unique(y)) < 2:
            raise ValueError("Validation labels must contain both classes.")

        if sample_ids is not None:
            if len(sample_ids) != len(y) or len(set(sample_ids)) != len(y):
                raise ValueError("Duplicate or mismatched sample_ids detected in calibration data.")

        if require_chronological:
            if timestamps is None:
                raise ValueError("timestamps required when require_chronological=True.")
            ts = np.asarray(timestamps, dtype=float)
            if len(ts) != len(y) or np.any(np.diff(ts) < 0):
                raise ValueError("Non-chronological calibration timestamps rejected.")

        qs = np.linspace(0.02, 0.98, 97)
        grid = np.clip(np.unique(np.concatenate([np.quantile(p, qs), np.linspace(0.05, 0.95, 37)])), 1e-4, 1.0 - 1e-4)

        def _best_f1(yy: np.ndarray, pp: np.ndarray) -> float:
            bt, bv = 0.5, -1.0
            for th in np.clip(np.unique(np.concatenate([np.quantile(pp, qs), np.linspace(0.05, 0.95, 37)])), 1e-4, 1.0 - 1e-4):
                yp = (pp >= th).astype(int)
                tp = int(np.sum((yy == 1) & (yp == 1)))
                fp = int(np.sum((yy == 0) & (yp == 1)))
                fn = int(np.sum((yy == 1) & (yp == 0)))
                f1 = (2 * tp) / max(1, 2 * tp + fp + fn)
                if f1 > bv:
                    bv, bt = f1, float(th)
            return bt

        t_f1 = _best_f1(y, p)
        mid = max(10, len(y) // 2)
        t_chrono = _best_f1(y[mid:], p[mid:]) if len(np.unique(y[mid:])) >= 2 else t_f1

        n_pos = max(1, int(np.sum(y == 1)))
        n_neg = max(1, int(np.sum(y == 0)))
        t_prec, best_rec_p = t_f1, -1.0
        t_rec, best_prec_r = t_f1, -1.0
        t_fpr, best_rec_f = t_f1, -1.0
        t_cost, best_cost = t_f1, float("inf")

        for th in grid:
            yp = (p >= th).astype(int)
            tp = int(np.sum((y == 1) & (yp == 1)))
            fp = int(np.sum((y == 0) & (yp == 1)))
            fn = int(np.sum((y == 1) & (yp == 0)))
            prec = tp / max(1, tp + fp)
            rec = tp / n_pos
            fpr = fp / n_neg
            cost = self.fn_cost * fn + self.fp_cost * fp
            if (tp + fp) > 0 and prec >= 0.70 and rec > best_rec_p:
                best_rec_p, t_prec = rec, float(th)
            if rec >= 0.70 and (tp + fp) > 0 and prec > best_prec_r:
                best_prec_r, t_rec = prec, float(th)
            if fpr <= 0.05 and rec > best_rec_f:
                best_rec_f, t_fpr = rec, float(th)
            if cost < best_cost:
                best_cost, t_cost = cost, float(th)

        # FP budget thresholds on negative validation probabilities
        neg_p = p[y == 0]
        self.fp_budget_thresholds = {
            b: float(np.quantile(neg_p, max(0.0, 1.0 - (b / 1000.0))))
            for b in FP_BUDGETS_PER_1000
        }

        logits = np.log(np.clip(p, 1e-6, 1.0 - 1e-6) / (1.0 - np.clip(p, 1e-6, 1.0 - 1e-6))).reshape(-1, 1)
        platt = LogisticRegression(C=1.0, solver="lbfgs")
        platt.fit(logits, y)
        p_cal = platt.predict_proba(logits)[:, 1]
        t_cal = _best_f1(y, p_cal)

        self.platt = platt
        self.pi_val = float(np.mean(y))
        self.val_pos_rate_cal = float(np.clip(np.mean(p_cal >= t_cal), 0.01, 0.50))
        self.thresholds = {
            "fixed_0.5": 0.5,
            "val_max_f1": round(t_f1, 4),
            "chrono_val_max_f1": round(t_chrono, 4),
            "precision_constrained": round(t_prec, 4),
            "recall_constrained": round(t_rec, 4),
            "fpr_constrained": round(t_fpr, 4),
            "cost_sensitive": round(t_cost, 4),
            "s54_unlabeled_quantile": round(t_cal, 4),
            "prevalence_aware_bayes_em": round(t_cal, 4),
            "conservative_fallback": round(t_f1, 4),
        }
        self.fitted_split = split
        return dict(self.thresholds)

    def predict_calibrated(
        self,
        p_eval: np.ndarray,
        feature_drift_norm: float = 0.0,
        disagreement_mean: float = 0.0,
        avail_ratio: float = 1.0,
        **forbidden: Any,
    ) -> Dict[str, Any]:
        """Compute unlabeled prevalence estimates and per-strategy binary decisions."""
        bad = FORBIDDEN_ADAPTATION_KEYS.intersection(forbidden.keys())
        if bad:
            raise ValueError(f"Forbidden evaluation labels passed to predict_calibrated: {sorted(bad)}")
        if self.platt is None or self.pi_val is None or self.val_pos_rate_cal is None:
            raise RuntimeError("Calibrator must be fitted on validation data first.")

        p = np.asarray(p_eval, dtype=float)
        if len(p) == 0 or not np.isfinite(p).all():
            raise ValueError("Evaluation probabilities must be non-empty and finite.")

        logits = np.log(np.clip(p, 1e-6, 1.0 - 1e-6) / (1.0 - np.clip(p, 1e-6, 1.0 - 1e-6))).reshape(-1, 1)
        p_cal = self.platt.predict_proba(logits)[:, 1]
        prev_est = estimate_prevalence_unlabeled(
            p_cal, self.pi_val, feature_drift_norm, disagreement_mean, avail_ratio
        )

        t_s54 = float(np.quantile(p_cal, 1.0 - self.val_pos_rate_cal))
        # Prevalence-aware EM: adjust posteriors using conservative bounded EM estimate, apply val threshold
        _, post_em = saerens_em_prevalence(p_cal, self.pi_val)
        pi_cons = prev_est["conservative_bounded"]
        r1 = pi_cons / max(1e-4, self.pi_val)
        r0 = (1.0 - pi_cons) / max(1e-4, 1.0 - self.pi_val)
        post_cons = (r1 * p_cal) / np.maximum(1e-12, r1 * p_cal + r0 * (1.0 - p_cal))
        t_em = float(self.thresholds["s54_unlabeled_quantile"])

        # Conservative fallback: blend between val_max_f1 and prevalence-aware quantile damped by uncertainty
        unc = prev_est["uncertainty"]
        t_cons_q = float(np.quantile(p_cal, 1.0 - float(np.clip(pi_cons, 0.01, 0.40))))
        t_cons = float(unc * self.thresholds["val_max_f1"] + (1.0 - unc) * t_cons_q)

        return {
            "p_cal": p_cal,
            "post_em": post_em,
            "post_cons": post_cons,
            "prevalence_estimates": prev_est,
            "dynamic_thresholds": {
                "s54_unlabeled_quantile": t_s54,
                "prevalence_aware_bayes_em": t_em,
                "conservative_fallback": t_cons,
            },
        }

    def evaluate_all_strategies(
        self,
        y_eval: np.ndarray,
        p_eval: np.ndarray,
        covered_mask: Optional[np.ndarray] = None,
        feature_drift_norm: float = 0.0,
        disagreement_mean: float = 0.0,
        avail_ratio: float = 1.0,
    ) -> Dict[str, Any]:
        """Offline evaluation ONLY (after label-free calibration & threshold prediction)."""
        y = np.asarray(y_eval, dtype=int)
        p = np.asarray(p_eval, dtype=float)
        if covered_mask is not None:
            m = np.asarray(covered_mask, dtype=bool)
            y = y[m]
            p = p[m]
        if len(y) == 0:
            return {"status": "EMPTY_SLICE"}

        cal_out = self.predict_calibrated(p, feature_drift_norm, disagreement_mean, avail_ratio)
        res: Dict[str, Any] = {"prevalence_estimates": cal_out["prevalence_estimates"], "strategies": {}, "fp_budgets": {}}

        for name, th in self.thresholds.items():
            if name == "s54_unlabeled_quantile":
                dth = cal_out["dynamic_thresholds"]["s54_unlabeled_quantile"]
                met = _slice_metrics(y, cal_out["p_cal"], threshold=dth)
                met["applied_threshold"] = round(dth, 4)
            elif name == "prevalence_aware_bayes_em":
                dth = cal_out["dynamic_thresholds"]["prevalence_aware_bayes_em"]
                met = _slice_metrics(y, cal_out["post_cons"], threshold=dth)
                met["applied_threshold"] = round(dth, 4)
            elif name == "conservative_fallback":
                dth = cal_out["dynamic_thresholds"]["conservative_fallback"]
                met = _slice_metrics(y, cal_out["p_cal"], threshold=dth)
                met["applied_threshold"] = round(dth, 4)
            else:
                met = _slice_metrics(y, p, threshold=th)
                met["applied_threshold"] = round(th, 4)
            res["strategies"][name] = met

        for b, bth in self.fp_budget_thresholds.items():
            met_b = _slice_metrics(y, p, threshold=bth)
            met_b["budget_fp_per_1000"] = b
            met_b["applied_threshold"] = round(bth, 4)
            res["fp_budgets"][f"budget_{b}"] = met_b

        return res
