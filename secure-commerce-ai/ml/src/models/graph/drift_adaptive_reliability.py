"""
SHOPIVO Sprint 53 — Drift-Adaptive Reliability Policies (A-F) & Causal Label-Free Coverage Control.

Strictly offline research module. Never uses test labels, fraud-ring IDs, scenario labels,
or future observations for reliability scoring or threshold adaptation.
"""

from __future__ import annotations

import bisect
from collections import deque
from typing import Any, Deque, Dict, List, Optional, Sequence, Tuple

import numpy as np
from sklearn.metrics import brier_score_loss, log_loss, roc_auc_score

from src.evaluation.drift_detector import compute_calibration_drift
from src.training.sprint45_cold_start import compute_extended_metrics

FORBIDDEN_ADAPTATION_KEYS = frozenset(
    {"y_true", "test_labels", "fraud_labels", "is_fraud", "fraud_ring_id", "scenario", "future_scores"}
)

POLICY_NAMES = (
    "policy_a_multi_signal",
    "policy_b_disagreement_only",
    "policy_c_normalized_disagreement",
    "policy_d_disagreement_drift",
    "policy_e_availability_aware",
    "policy_f_simple_baseline",
)


def _validate_reliability_inputs(
    fused_probs: np.ndarray,
    disagreement_std: np.ndarray,
    available_models: int,
    total_models: int,
    extra_forbidden: Optional[Dict[str, Any]] = None,
) -> Tuple[np.ndarray, np.ndarray]:
    if extra_forbidden:
        bad = FORBIDDEN_ADAPTATION_KEYS.intersection(extra_forbidden.keys())
        if bad:
            raise ValueError(f"Forbidden leakage inputs provided to reliability scoring: {sorted(bad)}")
    p = np.asarray(fused_probs, dtype=float)
    d = np.asarray(disagreement_std, dtype=float)
    if p.ndim != 1 or d.ndim != 1:
        raise ValueError("fused_probs and disagreement_std must be 1D arrays.")
    if len(p) == 0:
        raise ValueError("Cannot compute reliability scores on empty array.")
    if len(p) != len(d):
        raise ValueError("fused_probs and disagreement_std length mismatch.")
    if not np.isfinite(p).all() or not np.isfinite(d).all():
        raise ValueError("Non-finite (NaN/Inf) probabilities or disagreement values.")
    if total_models <= 0 or available_models < 0:
        raise ValueError("Invalid model availability counts.")
    return p, d


def fit_disagreement_scale(val_disagreement_std: np.ndarray, split: str = "val") -> float:
    """Fit robust disagreement normalization scale strictly on validation data."""
    if split == "test":
        raise ValueError("Refusing to fit disagreement scale on 'test' split.")
    d = np.asarray(val_disagreement_std, dtype=float)
    if len(d) == 0 or not np.isfinite(d).all():
        raise ValueError("Validation disagreement array must be non-empty and finite.")
    q95 = float(np.quantile(d, 0.95))
    return float(max(0.15, q95))


def compute_policy_reliability(
    policy: str,
    fused_probs: np.ndarray,
    disagreement_std: np.ndarray,
    available_models: int = 5,
    total_models: int = 5,
    feature_drift_norm: float = 0.0,
    graph_drift_norm: float = 0.0,
    disagreement_scale: float = 0.5,
    graph_edge_density_ratio: float = 1.0,
    graph_models_available: int = 4,
    weights_d: Tuple[float, float, float] = (0.65, 0.20, 0.15),
    **kwargs: Any,
) -> np.ndarray:
    """Compute deterministic, finite, label-free reliability scores in [0, 1] for Policies A-F."""
    p, d = _validate_reliability_inputs(
        fused_probs, disagreement_std, available_models, total_models, extra_forbidden=kwargs
    )
    if not np.isfinite(feature_drift_norm) or not np.isfinite(graph_drift_norm):
        raise ValueError("Drift signals must be finite.")
    if not np.isfinite(disagreement_scale) or disagreement_scale <= 0.0:
        raise ValueError("disagreement_scale must be finite and > 0.")

    conf = np.clip(np.abs(p - 0.5) * 2.0, 0.0, 1.0)
    agree = np.clip(1.0 - (d / 0.5), 0.0, 1.0)
    avail_ratio = float(np.clip(available_models / max(1, total_models), 0.0, 1.0))
    f_dr = float(np.clip(feature_drift_norm, 0.0, 1.0))
    g_dr = float(np.clip(graph_drift_norm, 0.0, 1.0))

    if policy == "policy_a_multi_signal":
        return np.clip(0.45 * conf + 0.40 * agree + 0.15 * avail_ratio, 0.0, 1.0)

    if policy == "policy_b_disagreement_only":
        return agree

    if policy == "policy_c_normalized_disagreement":
        return np.clip(1.0 - (d / disagreement_scale), 0.0, 1.0)

    if policy == "policy_d_disagreement_drift":
        w_a, w_f, w_g = weights_d
        w_sum = max(1e-9, w_a + w_f + w_g)
        return np.clip(
            (w_a * agree + w_f * (1.0 - f_dr) + w_g * (1.0 - g_dr)) / w_sum,
            0.0,
            1.0,
        )

    if policy == "policy_e_availability_aware":
        # Missing graph models or sparse edges do NOT collapse reliability to low-confidence.
        # If <2 models remain, fall back to neutral agreement prior (0.90) instead of zero.
        eff_agree = agree if available_models >= 2 else np.full_like(agree, 0.90)
        edge_factor = float(np.clip(graph_edge_density_ratio, 0.0, 1.0))
        graph_avail_factor = float(np.clip(graph_models_available / max(1, total_models - 1), 0.0, 1.0))
        # Tabular backbone ensures graceful degradation floor (0.80 + 0.20 * avail_signal)
        avail_term = 0.80 + 0.10 * avail_ratio + 0.05 * edge_factor + 0.05 * graph_avail_factor
        return np.clip(0.70 * eff_agree + 0.20 * avail_term + 0.10 * (1.0 - f_dr), 0.0, 1.0)

    if policy == "policy_f_simple_baseline":
        return np.clip(0.75 * agree + 0.25 * (1.0 - f_dr), 0.0, 1.0)

    raise ValueError(f"Unknown reliability policy: {policy}")


def _ew_quantile(values: np.ndarray, q: float, alpha: float) -> float:
    """Compute causal exponentially weighted quantile over ordered past observations."""
    n = len(values)
    if n == 1:
        return float(values[0])
    # Most recent element gets highest weight
    powers = np.arange(n - 1, -1, -1, dtype=float)
    weights = (1.0 - alpha) ** powers
    weights /= weights.sum()
    order = np.argsort(values, kind="mergesort")
    sorted_vals = values[order]
    cdf = np.cumsum(weights[order])
    idx = int(np.searchsorted(cdf, q, side="left"))
    idx = min(max(idx, 0), n - 1)
    return float(sorted_vals[idx])


class SortedWindowQuantile:
    """Incremental O(log W) sliding-window quantile structure with O(1) quantile lookup."""

    def __init__(self, window_size: int) -> None:
        self.window_size = int(window_size)
        self._fifo: Deque[float] = deque()
        self._sorted: List[float] = []

    def push(self, val: float) -> None:
        f = float(val)
        if len(self._fifo) >= self.window_size:
            old = self._fifo.popleft()
            idx = bisect.bisect_left(self._sorted, old)
            if idx < len(self._sorted):
                self._sorted.pop(idx)
        self._fifo.append(f)
        bisect.insort(self._sorted, f)

    def __len__(self) -> int:
        return len(self._sorted)

    def quantile(self, q: float) -> float:
        n = len(self._sorted)
        if n == 0:
            raise ValueError("Cannot compute quantile of empty window.")
        if n == 1:
            return self._sorted[0]
        pos = q * (n - 1)
        lo = int(pos)
        hi = min(lo + 1, n - 1)
        frac = pos - lo
        return self._sorted[lo] + frac * (self._sorted[hi] - self._sorted[lo])


class CausalAdaptiveCoverageController:
    """
    Causal, label-free coverage controller supporting:
    - fixed_val: frozen validation quantile (vectorized)
    - rolling_quantile: O(log W) incremental sorted-window sliding quantile
    - ew_quantile: exponentially weighted quantile over past unlabeled reliability scores
    """

    def __init__(
        self,
        target_coverage: float = 0.80,
        mode: str = "rolling_quantile",
        window_size: int = 500,
        ew_alpha: float = 0.01,
        warmup_min_samples: int = 50,
        adaptation_delay: int = 1,
        rate_limit: Optional[float] = 0.05,
        update_stride: int = 25,
    ) -> None:
        if not (0.0 < target_coverage <= 1.0):
            raise ValueError("target_coverage must be in (0, 1].")
        if mode not in ("fixed_val", "rolling_quantile", "ew_quantile"):
            raise ValueError(f"Unsupported adaptation mode: {mode}")
        if window_size < 1:
            raise ValueError("window_size must be >= 1.")
        if adaptation_delay < 1:
            raise ValueError("adaptation_delay must be >= 1 to preserve strict causality.")
        if warmup_min_samples < 1:
            raise ValueError("warmup_min_samples must be >= 1.")
        self.target_coverage = float(target_coverage)
        self.mode = mode
        self.window_size = int(window_size)
        self.ew_alpha = float(ew_alpha)
        self.warmup_min_samples = int(warmup_min_samples)
        self.adaptation_delay = int(adaptation_delay)
        self.rate_limit = float(rate_limit) if rate_limit is not None else None
        self.update_stride = max(1, int(update_stride))
        self.val_threshold: Optional[float] = None
        self.fitted_split: Optional[str] = None

    def fit_val(self, val_scores: np.ndarray, split: str = "val") -> float:
        if split == "test":
            raise ValueError("Refusing to fit coverage threshold on 'test' split.")
        s = np.asarray(val_scores, dtype=float)
        if len(s) == 0 or not np.isfinite(s).all():
            raise ValueError("Validation reliability scores must be non-empty and finite.")
        self.val_threshold = -np.inf if self.target_coverage >= 1.0 else float(np.quantile(s, 1.0 - self.target_coverage))
        self.fitted_split = split
        return float(self.val_threshold)

    def apply_causal_stream(
        self,
        scores: np.ndarray,
        timestamps: Optional[Sequence[float]] = None,
        order_ids: Optional[Sequence[str]] = None,
        **forbidden_kwargs: Any,
    ) -> Dict[str, Any]:
        """
        Evaluate a chronological stream of unlabeled reliability scores.
        At index t, adaptation only uses observations in [max(0, t - delay - W + 1), t - delay].
        """
        bad = FORBIDDEN_ADAPTATION_KEYS.intersection(forbidden_kwargs.keys())
        if bad:
            raise ValueError(f"Forbidden leakage arguments passed to apply_causal_stream: {sorted(bad)}")
        if self.val_threshold is None:
            raise RuntimeError("Controller must be fitted via fit_val() before apply_causal_stream().")

        s = np.asarray(scores, dtype=float)
        n = len(s)
        if n == 0 or not np.isfinite(s).all():
            raise ValueError("Stream scores must be non-empty and finite.")
        if order_ids is not None and len(order_ids) != n:
            raise ValueError("order_ids length mismatch.")
        if timestamps is not None:
            ts = np.asarray(timestamps, dtype=float)
            if len(ts) != n:
                raise ValueError("timestamps length mismatch.")
            if np.any(np.diff(ts) < 0):
                raise ValueError("Chronological order violation: timestamps must be non-decreasing.")

        if self.target_coverage >= 1.0:
            covered = np.ones(n, dtype=bool)
            thresholds = np.full(n, -np.inf, dtype=float)
            return {
                "target_coverage": 1.0,
                "actual_coverage": 1.0,
                "coverage_error": 0.0,
                "abstention_rate": 0.0,
                "covered_count": n,
                "abstained_count": 0,
                "covered_mask": covered,
                "abstained_mask": ~covered,
                "thresholds": thresholds,
                "threshold_std": 0.0,
                "max_causal_obs_used": 0,
            }

        q = 1.0 - self.target_coverage
        cur_th = float(self.val_threshold)

        # Fast vectorized path for fixed_val
        if self.mode == "fixed_val":
            covered = s >= cur_th
            thresholds = np.full(n, cur_th, dtype=float)
            actual_cov = float(np.mean(covered))
            return {
                "target_coverage": self.target_coverage,
                "actual_coverage": round(actual_cov, 4),
                "coverage_error": round(actual_cov - self.target_coverage, 4),
                "abstention_rate": round(float(1.0 - actual_cov), 4),
                "covered_count": int(np.sum(covered)),
                "abstained_count": int(np.sum(~covered)),
                "covered_mask": covered,
                "abstained_mask": ~covered,
                "thresholds": thresholds,
                "threshold_mean": round(cur_th, 6),
                "threshold_std": 0.0,
                "max_causal_obs_idx": -1,
            }

        thresholds = np.empty(n, dtype=float)
        covered = np.empty(n, dtype=bool)
        max_obs_idx = -1
        win = SortedWindowQuantile(self.window_size) if self.mode == "rolling_quantile" else None
        pushed_up_to = 0

        for t in range(n):
            end_obs = t - self.adaptation_delay + 1  # exclusive upper bound; max index used is t - delay
            if win is not None and end_obs > pushed_up_to:
                for idx_obs in range(pushed_up_to, end_obs):
                    win.push(float(s[idx_obs]))
                pushed_up_to = end_obs
            if end_obs >= self.warmup_min_samples and (t % self.update_stride == 0):
                max_obs_idx = max(max_obs_idx, end_obs - 1)
                if win is not None:
                    cand_th = win.quantile(q)
                else:
                    start_obs = max(0, end_obs - self.window_size)
                    cand_th = _ew_quantile(s[start_obs:end_obs], q, self.ew_alpha)
                if self.rate_limit is not None:
                    delta = float(np.clip(cand_th - cur_th, -self.rate_limit, self.rate_limit))
                    cur_th = cur_th + delta
                else:
                    cur_th = cand_th
            thresholds[t] = cur_th
            covered[t] = bool(s[t] >= cur_th)

        actual_cov = float(np.mean(covered))
        return {
            "target_coverage": self.target_coverage,
            "actual_coverage": round(actual_cov, 4),
            "coverage_error": round(actual_cov - self.target_coverage, 4),
            "abstention_rate": round(float(1.0 - actual_cov), 4),
            "covered_count": int(np.sum(covered)),
            "abstained_count": int(np.sum(~covered)),
            "covered_mask": covered,
            "abstained_mask": ~covered,
            "thresholds": thresholds,
            "threshold_mean": round(float(np.mean(thresholds)), 6),
            "threshold_std": round(float(np.std(thresholds)), 6),
            "max_causal_obs_idx": max_obs_idx,
        }


def _slice_metrics(y: np.ndarray, p: np.ndarray, threshold: float = 0.5, k_frac: float = 0.05) -> Dict[str, Any]:
    n = len(y)
    if n == 0:
        return {"status": "EMPTY", "sample_count": 0}
    n_pos = int(np.sum(y == 1))
    n_neg = int(np.sum(y == 0))
    base: Dict[str, Any] = {
        "sample_count": n,
        "fraud_count": n_pos,
        "fraud_prevalence": round(float(n_pos / n), 4),
    }
    if n_pos == 0 or n_neg == 0:
        base["status"] = "SINGLE_CLASS_OR_EMPTY"
        return base

    ext = compute_extended_metrics(y, p, threshold)
    cal = compute_calibration_drift(y, p, threshold)
    y_pred = (p >= threshold).astype(int)
    tp = int(np.sum((y == 1) & (y_pred == 1)))
    fp = int(np.sum((y == 0) & (y_pred == 1)))
    tn = int(np.sum((y == 0) & (y_pred == 0)))
    fn = int(np.sum((y == 1) & (y_pred == 0)))

    specificity = tn / max(1, tn + fp)
    fpr = fp / max(1, tn + fp)
    fnr = fn / max(1, tp + fn)
    k = max(1, int(np.ceil(k_frac * n)))
    top_k_idx = np.argsort(-p, kind="mergesort")[:k]
    tp_k = int(np.sum(y[top_k_idx] == 1))

    base.update(ext)
    base.update(
        {
            "ece": cal.get("ece"),
            "brier_score": round(float(brier_score_loss(y, p)), 4),
            "log_loss": round(float(log_loss(y, np.clip(p, 1e-6, 1.0 - 1e-6))), 4),
            "roc_auc": round(float(roc_auc_score(y, p)), 4),
            "specificity": round(float(specificity), 4),
            "fpr": round(float(fpr), 4),
            "fnr": round(float(fnr), 4),
            "precision_at_k": round(float(tp_k / k), 4),
            "recall_at_k": round(float(tp_k / max(1, n_pos)), 4),
            "fp_per_1000": round(float((fp / n) * 1000.0), 2),
        }
    )
    return base


def compute_sprint53_selective_metrics(
    y_true: np.ndarray,
    y_prob: np.ndarray,
    covered_mask: np.ndarray,
    disagreement_std: Optional[np.ndarray] = None,
    threshold: float = 0.5,
    include_all_and_abstained: bool = True,
    include_deciles: bool = True,
) -> Dict[str, Any]:
    """Compute comprehensive metrics on all, retained, and abstained orders + fraud retention audit."""
    y = np.asarray(y_true, dtype=int)
    p = np.asarray(y_prob, dtype=float)
    cov = np.asarray(covered_mask, dtype=bool)
    ab = ~cov

    n_fraud = int(np.sum(y == 1))
    n_norm = int(np.sum(y == 0))
    fraud_ret = float(np.sum(cov & (y == 1)) / max(1, n_fraud)) if n_fraud > 0 else None
    norm_ret = float(np.sum(cov & (y == 0)) / max(1, n_norm)) if n_norm > 0 else None

    out: Dict[str, Any] = {
        "all_orders": _slice_metrics(y, p, threshold) if include_all_and_abstained else {"sample_count": int(len(y))},
        "retained_orders": _slice_metrics(y[cov], p[cov], threshold),
        "abstained_orders": _slice_metrics(y[ab], p[ab], threshold) if include_all_and_abstained else {
            "sample_count": int(ab.sum()),
            "fraud_prevalence": round(float(y[ab].mean()), 4) if ab.any() else None,
        },
        "fraud_retention_rate": round(fraud_ret, 4) if fraud_ret is not None else None,
        "fraud_abstention_rate": round(1.0 - fraud_ret, 4) if fraud_ret is not None else None,
        "normal_retention_rate": round(norm_ret, 4) if norm_ret is not None else None,
        "normal_abstention_rate": round(1.0 - norm_ret, 4) if norm_ret is not None else None,
    }

    if include_deciles:
        risk_deciles: Dict[str, float] = {}
        q_edges = np.quantile(p, np.linspace(0.0, 1.0, 11))
        for i in range(10):
            lo, hi = q_edges[i], q_edges[i + 1]
            mask = (p >= lo) & (p <= hi if i == 9 else p < hi)
            if mask.any():
                risk_deciles[f"D{i + 1}"] = round(float(np.mean(cov[mask])), 4)
        out["coverage_by_risk_decile"] = risk_deciles

        if disagreement_std is not None:
            d = np.asarray(disagreement_std, dtype=float)
            dis_deciles: Dict[str, float] = {}
            d_edges = np.quantile(d, np.linspace(0.0, 1.0, 11))
            for i in range(10):
                lo, hi = d_edges[i], d_edges[i + 1]
                mask = (d >= lo) & (d <= hi if i == 9 else d < hi)
                if mask.any():
                    dis_deciles[f"D{i + 1}"] = round(float(np.mean(cov[mask])), 4)
            out["coverage_by_disagreement_decile"] = dis_deciles

    return out
