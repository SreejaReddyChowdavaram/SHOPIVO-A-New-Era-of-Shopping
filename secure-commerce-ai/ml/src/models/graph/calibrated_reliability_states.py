"""
SHOPIVO Sprint 59 — Validation-Calibrated Reliability State Semantics,
Baseline-Normalized FP Monitoring & Hybrid Precedence Pipeline.

Strictly offline research module. All thresholds fitted on validation data only.
"""

from __future__ import annotations

from typing import Any, Dict, List, Optional, Sequence, Tuple

import numpy as np

from src.evaluation.drift_detector import ORDER_FEATURE_SCHEMA, compute_psi
from src.models.graph.drift_adaptive_reliability import (
    FORBIDDEN_ADAPTATION_KEYS,
    CausalAdaptiveCoverageController,
    compute_policy_reliability,
    fit_disagreement_scale,
)
from src.models.graph.prevalence_calibration import AuditableThresholdCalibrator
from src.models.graph.selective_realignment_calibrated import (
    CalibratedRealignmentGate,
    FeatureTypeAwareRealigner,
)

STATE_SEMANTICS: Dict[str, Dict[str, Any]] = {
    "ML_RELIABLE": {
        "required": "data_ok, schema_ok, cal_ok, avail>=avail_th, adj_graph_drift<caution, adj_cont_psi<moderate, dis<severe",
        "forbidden": "severe_drift, severe_graph_sparsity, high_monitor_uncertainty, missing_critical_inputs",
        "coverage_target": 0.85,
        "decision_policy": "val_calibrated_or_em",
        "abstention_policy": "low_abstention_quantile_15pct",
    },
    "ML_DEGRADED": {
        "required": "data_ok, schema_ok, cal_ok, partial_model_outage OR moderate_graph_sparsity OR realignment_active",
        "forbidden": "data_integrity_failure, invalid_calibration, avail<avail_th",
        "coverage_target": 0.65,
        "decision_policy": "conservative_calibrated",
        "abstention_policy": "tightened_abstention_35pct",
    },
    "ML_UNCERTAIN": {
        "required": "elevated_feature_drift OR moderate_disagreement OR elevated_monitor_uncertainty",
        "forbidden": "severe_graph_degradation, invalid_calibration",
        "coverage_target": 0.45,
        "decision_policy": "unlabeled_quantile_or_conservative",
        "abstention_policy": "aggressive_abstention_55pct",
    },
    "ML_ABSTAIN": {
        "required": "severe_disagreement OR excessive_monitor_uncertainty OR severe_combined_drift",
        "forbidden": "normal_inference_output",
        "coverage_target": 0.00,
        "decision_policy": "abstain_all",
        "abstention_policy": "100pct_abstention",
    },
    "RESEARCH_RULE_BASELINE_FALLBACK": {
        "required": "data_integrity_failure OR schema_mismatch OR cache_failure OR invalid_cal OR severe_graph_degradation OR avail<avail_th",
        "forbidden": "ml_scoring_output",
        "coverage_target": 0.00,
        "decision_policy": "offline_rule_baseline_sim",
        "abstention_policy": "100pct_fallback",
    },
}


class BaselineNormalizedFPMonitor:
    """
    FP-budget monitor that calibrates stationary validation baselines (graph drift & PSI)
    so baseline chronological growth does not trigger false stationary warnings.
    """

    def __init__(self, target_budget_fp_per_1k: float = 25.0) -> None:
        self.target_budget = float(target_budget_fp_per_1k)
        self.val_fp_per_1k: Optional[float] = None
        self.val_pred_pos_rate: Optional[float] = None
        self.val_graph_drift_baseline: float = 0.0
        self.val_graph_drift_quantiles: Dict[str, float] = {}
        self.val_cont_psi_baseline: float = 0.0
        self.fitted_split: Optional[str] = None

    def fit_val(
        self,
        y_val: np.ndarray,
        p_val: np.ndarray,
        threshold: float,
        val_graph_drift_samples: Sequence[float] = (0.08, 0.12, 0.15, 0.17, 0.18),
        val_cont_psi_baseline: float = 0.04,
        split: str = "val",
        **forbidden: Any,
    ) -> Dict[str, Any]:
        bad = FORBIDDEN_ADAPTATION_KEYS.intersection(forbidden.keys())
        if bad:
            raise ValueError(f"Forbidden leakage keys passed to fit_val: {sorted(bad)}")
        if split == "test":
            raise ValueError("Refusing to fit FP monitor on 'test' split.")
        y = np.asarray(y_val, dtype=int)
        p = np.asarray(p_val, dtype=float)
        if len(y) == 0 or len(y) != len(p) or not np.isfinite(p).all():
            raise ValueError("Validation arrays must be non-empty, equal-length, and finite.")

        yp = (p >= threshold).astype(int)
        n_neg = max(1, int(np.sum(y == 0)))
        self.val_fp_per_1k = float((np.sum((y == 0) & (yp == 1)) / n_neg) * 1000.0)
        self.val_pred_pos_rate = float(np.mean(yp))

        gd_arr = np.asarray(val_graph_drift_samples, dtype=float)
        self.val_graph_drift_quantiles = {
            "p50": round(float(np.quantile(gd_arr, 0.50)), 4),
            "p90": round(float(np.quantile(gd_arr, 0.90)), 4),
            "p95": round(float(np.quantile(gd_arr, 0.95)), 4),
            "p99": round(float(np.quantile(gd_arr, 0.99)), 4),
        }
        self.val_graph_drift_baseline = float(self.val_graph_drift_quantiles["p95"])
        self.val_cont_psi_baseline = float(val_cont_psi_baseline)
        self.fitted_split = split
        return {
            "val_fp_per_1k": round(self.val_fp_per_1k, 2),
            "val_graph_drift_quantiles": self.val_graph_drift_quantiles,
            "val_cont_psi_baseline": round(self.val_cont_psi_baseline, 4),
        }

    def assess(
        self,
        eval_pred_pos_rate: float,
        sample_count: int,
        observed_cont_psi: float,
        observed_graph_drift: float,
        disagreement_mean: float,
        prevalence_uncertainty: float,
        model_avail_ratio: float = 1.0,
        use_baseline_normalization: bool = True,
        **forbidden: Any,
    ) -> Dict[str, Any]:
        bad = FORBIDDEN_ADAPTATION_KEYS.intersection(forbidden.keys())
        if bad:
            raise ValueError(f"Forbidden leakage keys passed to assess(): {sorted(bad)}")
        if self.val_fp_per_1k is None or self.val_pred_pos_rate is None:
            raise RuntimeError("BaselineNormalizedFPMonitor must be fitted via fit_val() first.")

        adj_psi = max(0.0, observed_cont_psi - self.val_cont_psi_baseline) if use_baseline_normalization else observed_cont_psi
        adj_gd = max(0.0, observed_graph_drift - self.val_graph_drift_baseline) if use_baseline_normalization else observed_graph_drift

        f_dr_norm = float(np.clip(adj_psi / 1.0, 0.0, 1.0))
        g_dr_norm = float(np.clip(adj_gd / 0.35, 0.0, 1.0))

        rate_ratio = float(eval_pred_pos_rate / max(1e-4, self.val_pred_pos_rate))
        ci_half = float(1.96 * np.sqrt(max(1e-6, eval_pred_pos_rate * (1.0 - eval_pred_pos_rate)) / max(1, sample_count)))
        sample_unc = float(np.clip((80.0 / max(1, sample_count)) + 1.8 * ci_half, 0.0, 1.0))

        drift_risk = float(
            np.clip(
                0.50 * f_dr_norm
                + 0.25 * g_dr_norm
                + 0.15 * min(1.0, max(0.0, disagreement_mean - 0.08) / 0.20)
                + 0.10 * prevalence_uncertainty,
                0.0,
                1.0,
            )
        )
        uncertainty = float(np.clip(0.55 * sample_unc + 0.25 * prevalence_uncertainty + 0.20 * (1.0 - model_avail_ratio), 0.0, 1.0))
        confidence = float(np.clip(1.0 - uncertainty, 0.0, 1.0))
        drift_adj_est_fp_1k = float(self.val_fp_per_1k * (1.0 + 3.0 * f_dr_norm + 1.5 * g_dr_norm))

        if sample_count < 50 or model_avail_ratio < 0.60 or (drift_risk >= 0.70 and rate_ratio >= 2.5):
            state = "BUDGET_ABSTAIN"
        elif drift_risk >= 0.45 or drift_adj_est_fp_1k > self.target_budget * 2.0:
            state = "BUDGET_UNRELIABLE"
        elif uncertainty >= 0.45:
            state = "BUDGET_UNCERTAIN"
        elif drift_risk >= 0.18 or drift_adj_est_fp_1k > self.target_budget * 1.25:
            state = "BUDGET_WARNING"
        else:
            state = "BUDGET_STABLE"

        return {
            "budget_state": state,
            "target_budget_fp_per_1k": self.target_budget,
            "val_fp_per_1k": round(self.val_fp_per_1k, 2),
            "eval_pred_pos_rate": round(float(eval_pred_pos_rate), 4),
            "adjusted_cont_psi": round(adj_psi, 4),
            "adjusted_graph_drift": round(adj_gd, 4),
            "estimated_fp_risk_score": round(drift_risk, 4),
            "drift_adjusted_est_fp_per_1k": round(drift_adj_est_fp_1k, 2),
            "monitor_confidence": round(confidence, 4),
            "monitor_uncertainty": round(uncertainty, 4),
            "ci_half_width": round(ci_half, 4),
        }


def evaluate_calibrated_precedence(
    data_ok: bool,
    schema_ok: bool,
    inputs_ok: bool,
    calibration_ok: bool,
    adj_graph_drift: float,
    adj_cont_psi: float,
    disagreement_mean: float,
    monitor_uncertainty: float,
    model_avail_ratio: float,
    realign_eligible: bool,
    avail_threshold: float = 0.60,
    graph_caution_th: float = 0.08,
    graph_severe_th: float = 0.20,
    policy_mode: str = "hybrid",
) -> Tuple[str, str, str]:
    """
    Calibrated precedence policy supporting 'safety_first', 'availability_first', and 'hybrid'.
    Uses baseline-adjusted graph drift & PSI so 40%+ graph sparsity is never mislabeled ML_RELIABLE.
    """
    if not data_ok:
        return "1_DATA_INTEGRITY_FAILURE", "NON_FINITE_OR_EMPTY_DATA", "RESEARCH_RULE_BASELINE_FALLBACK"
    if not schema_ok:
        return "2_INVALID_FEATURE_SCHEMA", "SCHEMA_MISMATCH", "RESEARCH_RULE_BASELINE_FALLBACK"
    if not inputs_ok:
        return "3_MISSING_CRITICAL_INPUTS", "MISSING_REQUIRED_MODEL_OR_CACHE", "RESEARCH_RULE_BASELINE_FALLBACK"
    if not calibration_ok:
        return "4_INVALID_CALIBRATION", "CALIBRATION_UNAVAILABLE_OR_INVALID", "RESEARCH_RULE_BASELINE_FALLBACK"

    if policy_mode in ("availability_first", "hybrid") and model_avail_ratio < avail_threshold:
        return "5_LOW_MODEL_AVAILABILITY", "AVAILABILITY_BELOW_THRESHOLD", "RESEARCH_RULE_BASELINE_FALLBACK"
    if adj_graph_drift >= graph_severe_th:
        return "6_SEVERE_GRAPH_DEGRADATION", "SEVERE_GRAPH_SPARSITY_OR_DRIFT", "RESEARCH_RULE_BASELINE_FALLBACK"
    if disagreement_mean >= 0.25:
        return "7_SEVERE_MODEL_DISAGREEMENT", "HIGH_ENSEMBLE_DISAGREEMENT", "ML_ABSTAIN"
    if monitor_uncertainty >= 0.55:
        return "8_EXCESSIVE_MONITOR_UNCERTAINTY", "EXCESSIVE_MONITOR_UNCERTAINTY", "ML_ABSTAIN"
    if adj_cont_psi >= 0.25 or disagreement_mean >= 0.15:
        return "9_UNRELIABLE_DRIFT_OR_DISAGREEMENT", "FEATURE_DRIFT_OR_UNCERTAINTY", "ML_UNCERTAIN"
    if adj_graph_drift >= graph_caution_th:
        return "10_MODERATE_GRAPH_SPARSITY", "MODERATE_GRAPH_DEGRADATION", "ML_DEGRADED"
    if model_avail_ratio < 0.90:
        return "11_PARTIAL_MODEL_OUTAGE", "PARTIAL_MODEL_UNAVAILABILITY", "ML_DEGRADED"
    if realign_eligible:
        return "12_REALIGNMENT_ACTIVE", "SELECTIVE_REALIGNMENT_ACTIVE", "ML_DEGRADED"
    return "13_NORMAL_RESEARCH_INFERENCE", "ALL_CHECKS_NOMINAL", "ML_RELIABLE"


class CalibratedReliabilityPipeline:
    """Sprint 59 calibrated 12-stage pipeline where state semantics actively govern coverage & thresholds."""

    def __init__(self, target_fp_budget: float = 25.0, avail_threshold: float = 0.60, policy_mode: str = "hybrid") -> None:
        self.target_fp_budget = float(target_fp_budget)
        self.avail_threshold = float(avail_threshold)
        self.policy_mode = policy_mode
        self.gate = CalibratedRealignmentGate(continuous_indices=(0,))
        self.realigner = FeatureTypeAwareRealigner(mode="numeric_only_bounded")
        self.calibrator = AuditableThresholdCalibrator()
        self.fp_monitor = BaselineNormalizedFPMonitor(target_budget_fp_per_1k=target_fp_budget)
        self.X_val_ref: Optional[np.ndarray] = None
        self.val_d_scale: float = 0.5
        self.val_rel: Optional[np.ndarray] = None
        self.fitted_split: Optional[str] = None

    def fit_val(
        self,
        X_val: np.ndarray,
        y_val: np.ndarray,
        f7_val: np.ndarray,
        dis_val: np.ndarray,
        val_ids: Sequence[str],
        val_graph_drift_samples: Sequence[float] = (0.08, 0.12, 0.15, 0.17, 0.18),
        split: str = "val",
        **forbidden: Any,
    ) -> Dict[str, Any]:
        bad = FORBIDDEN_ADAPTATION_KEYS.intersection(forbidden.keys())
        if bad:
            raise ValueError(f"Forbidden leakage keys passed to fit_val: {sorted(bad)}")
        if split == "test":
            raise ValueError("Refusing to fit CalibratedReliabilityPipeline on 'test' split.")
        self.X_val_ref = np.asarray(X_val, dtype=float).copy()
        psi_q = self.gate.fit_val(self.X_val_ref, split=split)
        self.realigner.fit(self.X_val_ref, split=split)
        self.val_d_scale = fit_disagreement_scale(dis_val, split=split)
        self.calibrator.fit(y_val, f7_val, split=split, timestamps=np.arange(len(y_val), dtype=float), sample_ids=val_ids, require_chronological=True)
        mon_cal = self.fp_monitor.fit_val(
            y_val, f7_val, threshold=self.calibrator.fp_budget_thresholds[25],
            val_graph_drift_samples=val_graph_drift_samples, val_cont_psi_baseline=psi_q["p95"], split=split,
        )
        self.val_rel = compute_policy_reliability("policy_d_disagreement_drift", f7_val, dis_val, 5, 5, 0.0, 0.0, self.val_d_scale)
        self.fitted_split = split
        return {"status": "FITTED_ON_VAL", "psi_q": psi_q, "mon_cal": mon_cal}

    def run(
        self,
        X_eval: Optional[np.ndarray],
        f7_probs: Optional[np.ndarray],
        disagreement_std: Optional[np.ndarray],
        observed_graph_drift: float = 0.0,
        model_avail_ratio: float = 1.0,
        schema: Sequence[Tuple[str, str]] = ORDER_FEATURE_SCHEMA,
        calibration_valid: bool = True,
        cache_ok: bool = True,
        use_baseline_normalization: bool = True,
        **forbidden: Any,
    ) -> Dict[str, Any]:
        bad = FORBIDDEN_ADAPTATION_KEYS.intersection(forbidden.keys())
        if bad:
            raise ValueError(f"Forbidden leakage keys passed to run(): {sorted(bad)}")
        if self.X_val_ref is None or self.val_rel is None:
            raise RuntimeError("Pipeline must be fitted via fit_val() first.")

        data_ok = (
            X_eval is not None and f7_probs is not None and disagreement_std is not None
            and len(X_eval) > 0 and len(X_eval) == len(f7_probs) == len(disagreement_std)
            and bool(np.isfinite(X_eval).all() and np.isfinite(f7_probs).all() and np.isfinite(disagreement_std).all())
        )
        n_obs = len(X_eval) if X_eval is not None else 0
        schema_ok = tuple(schema) == tuple(ORDER_FEATURE_SCHEMA) and (X_eval is not None and X_eval.ndim == 2 and X_eval.shape[1] == len(ORDER_FEATURE_SCHEMA))
        inputs_ok = bool(data_ok and schema_ok and cache_ok and model_avail_ratio > 0.0)
        obs_psi = float(compute_psi(self.X_val_ref[:, 0], X_eval[:, 0])) if (data_ok and schema_ok) else 1.0
        dis_m = float(np.mean(disagreement_std)) if data_ok else 1.0

        if data_ok and schema_ok:
            g_dec = self.gate.evaluate(self.X_val_ref, X_eval, observed_graph_drift, dis_m, model_avail_ratio, 0.3 * min(1.0, obs_psi))
            realign_elig = g_dec["decision"] in ("REALIGN", "REALIGN_WITH_CAUTION")
        else:
            realign_elig = False

        if data_ok and calibration_valid:
            cal_out = self.calibrator.predict_calibrated(f7_probs, min(1.0, obs_psi), dis_m, model_avail_ratio)
            prev_est = cal_out["prevalence_estimates"]
            cal_ok = True
            pred_pos_r = float(np.mean(f7_probs >= self.calibrator.fp_budget_thresholds[25]))
            mon_out = self.fp_monitor.assess(
                pred_pos_r, n_obs, obs_psi, observed_graph_drift, dis_m, prev_est["uncertainty"],
                model_avail_ratio, use_baseline_normalization=use_baseline_normalization,
            )
        else:
            cal_out = None
            cal_ok = False
            mon_out = {"budget_state": "BUDGET_ABSTAIN", "monitor_uncertainty": 1.0, "monitor_confidence": 0.0, "adjusted_cont_psi": obs_psi, "adjusted_graph_drift": observed_graph_drift}

        adj_gd = mon_out["adjusted_graph_drift"]
        adj_psi = mon_out["adjusted_cont_psi"]

        prec_lvl, reason_code, global_route = evaluate_calibrated_precedence(
            data_ok, schema_ok, inputs_ok, cal_ok, adj_gd, adj_psi, dis_m,
            mon_out["monitor_uncertainty"], model_avail_ratio, realign_elig,
            avail_threshold=self.avail_threshold, policy_mode=self.policy_mode,
        )

        # State-dependent behavioral policy
        sem = STATE_SEMANTICS[global_route]
        target_cov = float(sem["coverage_target"])
        if data_ok and cal_ok and target_cov > 0.0:
            ctrl = CausalAdaptiveCoverageController(target_cov, mode="ew_quantile", window_size=300, ew_alpha=0.015, update_stride=50)
            ctrl.fit_val(self.val_rel, split="val")
            rel_s = compute_policy_reliability("policy_d_disagreement_drift", f7_probs, disagreement_std, max(1, int(round(model_avail_ratio * 5))), 5, min(1.0, adj_psi), min(1.0, adj_gd / 0.35), self.val_d_scale)
            app = ctrl.apply_causal_stream(rel_s)
            active_mask = app["covered_mask"]
            ml_cov = app["actual_coverage"]
            # Behavioral decision threshold changes by state:
            if global_route == "ML_UNCERTAIN":
                dec_probs = cal_out["p_cal"]
                dec_th = cal_out["dynamic_thresholds"]["s54_unlabeled_quantile"]
            elif global_route == "ML_DEGRADED":
                dec_probs = cal_out["post_cons"]
                dec_th = cal_out["dynamic_thresholds"]["conservative_fallback"]
            else:
                dec_probs = cal_out["post_cons"]
                dec_th = cal_out["dynamic_thresholds"]["prevalence_aware_bayes_em"]
        else:
            active_mask = np.zeros(n_obs, dtype=bool)
            ml_cov = 0.0
            dec_probs = np.zeros(n_obs, dtype=float)
            dec_th = 0.5

        return {
            "precedence_level": prec_lvl,
            "reason_code": reason_code,
            "global_route": global_route,
            "target_coverage": target_cov,
            "ml_coverage": ml_cov,
            "active_mask": active_mask,
            "decision_probs": dec_probs,
            "decision_threshold": float(dec_th),
            "fp_monitor": mon_out,
        }
