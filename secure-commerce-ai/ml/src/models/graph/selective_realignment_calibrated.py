"""
SHOPIVO Sprint 57 — Feature-Type-Aware Selective Realignment, Validation-Calibrated
Realignment Gate & Uncertainty-Aware FP-Budget Monitor.

Strictly offline research module. All calibration uses validation data only.
Never uses test labels, fraud-ring IDs, scenario labels, or future observations.
"""

from __future__ import annotations

from typing import Any, Dict, List, Optional, Sequence, Tuple

import numpy as np

from src.evaluation.drift_detector import ORDER_FEATURE_SCHEMA, compute_psi
from src.models.graph.drift_adaptive_reliability import FORBIDDEN_ADAPTATION_KEYS

BUDGET_MONITOR_STATES = (
    "BUDGET_STABLE",
    "BUDGET_WARNING",
    "BUDGET_UNCERTAIN",
    "BUDGET_UNRELIABLE",
    "BUDGET_ABSTAIN",
)


def classify_feature_schema(
    X_ref: np.ndarray,
    schema: Sequence[Tuple[str, str]] = ORDER_FEATURE_SCHEMA,
) -> List[Dict[str, Any]]:
    """Classify features into continuous-numeric vs binary/indicator/cyclical/count/sparse."""
    X = np.asarray(X_ref, dtype=np.float64)
    if X.ndim != 2 or X.shape[1] != len(schema):
        raise ValueError(f"Expected shape (N, {len(schema)}), got {X.shape}.")
    manifest: List[Dict[str, Any]] = []
    for j, (name, declared) in enumerate(schema):
        col = X[:, j]
        uniq = np.unique(col[np.isfinite(col)])
        zero_frac = float(np.mean(col == 0.0))
        is_binary = len(uniq) <= 2 and set(np.round(uniq, 6).tolist()).issubset({0.0, 1.0})
        if is_binary:
            inferred = "indicator" if ("flag" in name or "missing" in name or "ind" in name) else "binary"
            eligible = False
            reason = "binary_or_indicator_preserved"
        elif declared in ("cyclical", "categorical", "binary", "indicator"):
            inferred = declared
            eligible = False
            reason = f"{declared}_encoding_preserved"
        elif declared == "count":
            inferred = "count"
            eligible = False
            reason = "discrete_count_preserved"
        elif zero_frac >= 0.70:
            inferred = "sparse_numeric"
            eligible = False
            reason = "sparse_feature_preserved"
        else:
            inferred = "numeric_continuous"
            eligible = True
            reason = "continuous_numeric_eligible"

        manifest.append({
            "index": j,
            "name": name,
            "declared_type": declared,
            "inferred_type": inferred,
            "unique_count": int(len(uniq)),
            "zero_fraction": round(zero_frac, 4),
            "transform_eligible": eligible,
            "transform_reason": reason,
        })
    return manifest


class FeatureTypeAwareRealigner:
    """
    Selective feature realigner that transforms ONLY eligible continuous numeric columns
    and preserves binary, indicator, cyclical, categorical, count, and sparse columns.
    """

    def __init__(
        self,
        mode: str = "numeric_only_bounded",
        schema: Sequence[Tuple[str, str]] = ORDER_FEATURE_SCHEMA,
        max_z_shift: float = 2.0,
        max_scale_ratio: float = 2.0,
    ) -> None:
        if mode not in ("none", "numeric_only_selective", "numeric_only_bounded"):
            raise ValueError(f"Unsupported selective realignment mode: {mode}")
        self.mode = mode
        self.schema = tuple(schema)
        self.max_z_shift = float(max_z_shift)
        self.max_scale_ratio = float(max_scale_ratio)
        self.manifest: List[Dict[str, Any]] = []
        self.ref_means: Optional[np.ndarray] = None
        self.ref_stds: Optional[np.ndarray] = None
        self.eligible_indices: List[int] = []
        self.fitted_split: Optional[str] = None

    def fit(self, X_ref: np.ndarray, split: str = "val") -> List[Dict[str, Any]]:
        if split == "test":
            raise ValueError("Refusing to fit selective realigner on 'test' split.")
        X = np.asarray(X_ref, dtype=np.float64)
        if not np.isfinite(X).all():
            raise ValueError("Reference matrix contains NaN or Inf.")
        self.manifest = classify_feature_schema(X, self.schema)
        self.ref_means = np.mean(X, axis=0)
        raw_stds = np.std(X, axis=0)
        self.ref_stds = np.where(raw_stds > 1e-6, raw_stds, 1.0)
        self.eligible_indices = [m["index"] for m in self.manifest if m["transform_eligible"]]
        self.fitted_split = split
        return list(self.manifest)

    def transform(self, X_in: np.ndarray) -> np.ndarray:
        if self.ref_means is None or self.ref_stds is None:
            raise RuntimeError("FeatureTypeAwareRealigner must be fitted on validation data first.")
        X = np.asarray(X_in, dtype=np.float64).copy()
        if X.ndim != 2 or X.shape[1] != len(self.schema):
            raise ValueError(f"Expected shape (N, {len(self.schema)}), got {X.shape}.")
        if not np.isfinite(X).all():
            raise ValueError("Input matrix contains NaN or Inf.")
        if self.mode == "none" or not self.eligible_indices or len(X) < 5:
            return X.astype(np.float32)

        for j in self.eligible_indices:
            cur_mu = float(np.mean(X[:, j]))
            cur_std = float(np.std(X[:, j]))
            cur_std = cur_std if cur_std > 1e-6 else 1.0
            ref_mu = float(self.ref_means[j])
            ref_std = float(self.ref_stds[j])

            if self.mode == "numeric_only_selective":
                X[:, j] = ((X[:, j] - cur_mu) / cur_std) * ref_std + ref_mu
            else:
                # Bounded shift & scale transformation
                delta_mu = float(np.clip(cur_mu - ref_mu, -self.max_z_shift * ref_std, self.max_z_shift * ref_std))
                scale = float(np.clip(ref_std / cur_std, 1.0 / self.max_scale_ratio, self.max_scale_ratio))
                X[:, j] = (X[:, j] - (ref_mu + delta_mu)) * scale + ref_mu

        return X.astype(np.float32)


class CalibratedRealignmentGate:
    """Validation-calibrated realignment gate distinguishing stationary vs continuous feature drift."""

    def __init__(self, continuous_indices: Sequence[int] = (0,)) -> None:
        self.continuous_indices = tuple(int(i) for i in continuous_indices)
        self.val_psi_quantiles: Dict[str, float] = {}
        self.psi_skip_max: Optional[float] = None
        self.psi_realign_min: Optional[float] = None
        self.fitted_split: Optional[str] = None

    def fit_val(self, X_val: np.ndarray, split: str = "val", n_boot: int = 30, seed: int = 42) -> Dict[str, float]:
        if split == "test":
            raise ValueError("Refusing to calibrate realignment gate on 'test' split.")
        X = np.asarray(X_val, dtype=float)
        if len(X) < 100 or not np.isfinite(X).all():
            raise ValueError("Validation matrix must have >=100 finite rows.")

        # Chronological val-half vs val-half + bootstrap sub-samples of continuous features
        mid = len(X) // 2
        rng = np.random.default_rng(seed)
        psis: List[float] = []
        for j in self.continuous_indices:
            psis.append(compute_psi(X[:mid, j], X[mid:, j]))
        for _ in range(n_boot):
            idx_a = rng.choice(len(X), size=min(1000, len(X) // 2), replace=False)
            idx_b = rng.choice(len(X), size=min(1000, len(X) // 2), replace=False)
            psis.append(max(compute_psi(X[idx_a, j], X[idx_b, j]) for j in self.continuous_indices))

        arr = np.asarray(psis, dtype=float)
        self.val_psi_quantiles = {
            "p50": round(float(np.quantile(arr, 0.50)), 4),
            "p90": round(float(np.quantile(arr, 0.90)), 4),
            "p95": round(float(np.quantile(arr, 0.95)), 4),
            "p99": round(float(np.quantile(arr, 0.99)), 4),
            "max": round(float(np.max(arr)), 4),
        }
        self.psi_skip_max = float(max(0.10, self.val_psi_quantiles["p95"] * 1.5))
        self.psi_realign_min = float(max(0.20, self.val_psi_quantiles["p99"] * 2.0))
        self.fitted_split = split
        return dict(self.val_psi_quantiles)

    def evaluate(
        self,
        X_val_ref: np.ndarray,
        X_eval: np.ndarray,
        graph_drift_score: float,
        disagreement_mean: float,
        model_avail_ratio: float,
        prevalence_uncertainty: float = 0.0,
        **forbidden: Any,
    ) -> Dict[str, Any]:
        bad = FORBIDDEN_ADAPTATION_KEYS.intersection(forbidden.keys())
        if bad:
            raise ValueError(f"Forbidden leakage keys passed to CalibratedRealignmentGate: {sorted(bad)}")
        if self.psi_skip_max is None or self.psi_realign_min is None:
            raise RuntimeError("CalibratedRealignmentGate must be fitted via fit_val() first.")

        cont_psi = max(compute_psi(X_val_ref[:, j], X_eval[:, j]) for j in self.continuous_indices)
        n = len(X_eval)
        if n < 50 or model_avail_ratio < 0.60 or (graph_drift_score >= 0.45 and disagreement_mean >= 0.25):
            decision = "ABSTAIN"
        elif cont_psi <= self.psi_skip_max:
            decision = "DO_NOT_REALIGN"
        elif graph_drift_score >= 0.30 or disagreement_mean >= 0.18 or prevalence_uncertainty >= 0.45:
            decision = "REALIGN_WITH_CAUTION"
        else:
            decision = "REALIGN"

        return {
            "decision": decision,
            "continuous_psi": round(float(cont_psi), 4),
            "psi_skip_max": round(self.psi_skip_max, 4),
            "psi_realign_min": round(self.psi_realign_min, 4),
        }


class CalibratedFPBudgetMonitor:
    """
    Validation-calibrated, uncertainty-aware FP-budget monitor.
    Explicitly separates estimated FP risk, predicted-positive rate, validation FP rate,
    and sample-size CI uncertainty (never claims ground-truth FP rate without labels).
    """

    def __init__(self, target_budget_fp_per_1k: float = 25.0) -> None:
        self.target_budget = float(target_budget_fp_per_1k)
        self.val_fp_rate: Optional[float] = None
        self.val_pred_pos_rate: Optional[float] = None
        self.baseline_risk_p95: Optional[float] = None
        self.fitted_split: Optional[str] = None

    def fit_val(self, y_val: np.ndarray, p_val: np.ndarray, threshold: float, split: str = "val", **forbidden: Any) -> Dict[str, float]:
        bad = FORBIDDEN_ADAPTATION_KEYS.intersection(forbidden.keys())
        if bad:
            raise ValueError(f"Forbidden leakage keys passed to CalibratedFPBudgetMonitor: {sorted(bad)}")
        if split == "test":
            raise ValueError("Refusing to fit FP-budget monitor on 'test' split.")
        y = np.asarray(y_val, dtype=int)
        p = np.asarray(p_val, dtype=float)
        if len(y) == 0 or len(y) != len(p) or not np.isfinite(p).all():
            raise ValueError("Validation arrays must be non-empty, equal-length, and finite.")
        yp = (p >= threshold).astype(int)
        n_neg = max(1, int(np.sum(y == 0)))
        self.val_fp_rate = float(np.sum((y == 0) & (yp == 1)) / n_neg)
        self.val_pred_pos_rate = float(np.mean(yp))
        self.baseline_risk_p95 = 0.18
        self.fitted_split = split
        return {
            "val_fp_per_1k": round(self.val_fp_rate * 1000.0, 2),
            "val_pred_pos_rate": round(self.val_pred_pos_rate, 4),
            "baseline_risk_p95": self.baseline_risk_p95,
        }

    def assess(
        self,
        eval_pred_pos_rate: float,
        sample_count: int,
        continuous_feature_drift_norm: float,
        graph_drift_norm: float,
        disagreement_mean: float,
        prevalence_uncertainty: float,
        model_avail_ratio: float = 1.0,
        **forbidden: Any,
    ) -> Dict[str, Any]:
        bad = FORBIDDEN_ADAPTATION_KEYS.intersection(forbidden.keys())
        if bad:
            raise ValueError(f"Forbidden leakage keys passed to assess(): {sorted(bad)}")
        if self.val_pred_pos_rate is None or self.val_fp_rate is None:
            raise RuntimeError("CalibratedFPBudgetMonitor must be fitted via fit_val() first.")

        rate_ratio = float(eval_pred_pos_rate / max(1e-4, self.val_pred_pos_rate))
        ci_half_width = float(1.96 * np.sqrt(max(1e-6, eval_pred_pos_rate * (1.0 - eval_pred_pos_rate)) / max(1, sample_count)))
        sample_unc = float(np.clip((100.0 / max(1, sample_count)) + 2.0 * ci_half_width, 0.0, 1.0))

        drift_risk = float(
            np.clip(
                0.45 * continuous_feature_drift_norm
                + 0.25 * graph_drift_norm
                + 0.15 * min(1.0, disagreement_mean / 0.25)
                + 0.15 * prevalence_uncertainty,
                0.0,
                1.0,
            )
        )
        uncertainty = float(np.clip(0.50 * sample_unc + 0.30 * prevalence_uncertainty + 0.20 * (1.0 - model_avail_ratio), 0.0, 1.0))
        confidence = float(np.clip(1.0 - uncertainty, 0.0, 1.0))
        est_fp_per_1k = float(self.val_fp_rate * 1000.0 * max(0.5, rate_ratio) * (1.0 + 1.5 * continuous_feature_drift_norm))

        if sample_count < 50 or model_avail_ratio < 0.60 or (drift_risk >= 0.70 and rate_ratio >= 2.5):
            state = "BUDGET_ABSTAIN"
        elif drift_risk >= 0.45 or est_fp_per_1k > self.target_budget * 2.0:
            state = "BUDGET_UNRELIABLE"
        elif uncertainty >= 0.45:
            state = "BUDGET_UNCERTAIN"
        elif drift_risk >= 0.20 or est_fp_per_1k > self.target_budget * 1.25:
            state = "BUDGET_WARNING"
        else:
            state = "BUDGET_STABLE"

        return {
            "budget_state": state,
            "target_budget_fp_per_1k": self.target_budget,
            "val_fp_per_1k": round(self.val_fp_rate * 1000.0, 2),
            "eval_pred_pos_rate": round(float(eval_pred_pos_rate), 4),
            "estimated_fp_risk_score": round(drift_risk, 4),
            "drift_adjusted_est_fp_per_1k": round(est_fp_per_1k, 2),
            "monitor_confidence": round(confidence, 4),
            "monitor_uncertainty": round(uncertainty, 4),
            "ci_half_width": round(ci_half_width, 4),
        }
