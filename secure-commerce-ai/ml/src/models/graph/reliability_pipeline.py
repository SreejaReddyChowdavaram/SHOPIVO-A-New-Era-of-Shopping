"""
SHOPIVO Sprint 58 — End-to-End Auditable 12-Stage Reliability Pipeline,
11-Level Deterministic Precedence Policy & Empirical Validation-Calibrated FP Monitor.

Strictly offline research module. Never accesses production databases or modifies
authoritative rule-based routing.
"""

from __future__ import annotations

import hashlib
import json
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
from src.models.graph.realignment_routing import ROUTING_STATES, AbstentionFirstRouter
from src.models.graph.selective_realignment_calibrated import (
    BUDGET_MONITOR_STATES,
    CalibratedRealignmentGate,
    FeatureTypeAwareRealigner,
    classify_feature_schema,
)

PRECEDENCE_LEVELS = (
    "1_DATA_INTEGRITY_FAILURE",
    "2_INVALID_FEATURE_SCHEMA",
    "3_MISSING_CRITICAL_INPUTS",
    "4_SEVERE_GRAPH_DEGRADATION",
    "5_INVALID_CALIBRATION",
    "6_SEVERE_MODEL_DISAGREEMENT",
    "7_EXCESSIVE_MONITOR_UNCERTAINTY",
    "8_UNRELIABLE_DRIFT_CONDITIONS",
    "9_DEGRADED_MODEL_AVAILABILITY",
    "10_REALIGNMENT_ELIGIBLE",
    "11_NORMAL_RESEARCH_INFERENCE",
)


def _stage_record(
    stage_name: str,
    status: str,
    input_summary: Dict[str, Any],
    output_summary: Dict[str, Any],
    reason_code: str,
    confidence: float,
    uncertainty: float,
    run_id: str,
    config: Optional[Dict[str, Any]] = None,
    failure_info: Optional[str] = None,
) -> Dict[str, Any]:
    return {
        "stage_name": stage_name,
        "status": status,
        "input_summary": input_summary,
        "output_summary": output_summary,
        "reason_code": reason_code,
        "confidence": round(float(np.clip(confidence, 0.0, 1.0)), 4),
        "uncertainty": round(float(np.clip(uncertainty, 0.0, 1.0)), 4),
        "run_id": run_id,
        "config": config or {},
        "failure_info": failure_info,
    }


class EmpiricalCalibratedFPMonitor:
    """
    Validation-calibrated FP-budget monitor that calibrates stationary bootstrap
    variance on `val` so stationary and pure-prevalence shifts stay BUDGET_STABLE,
    while true drift/uncertainty violations trigger BUDGET_WARNING/UNRELIABLE/ABSTAIN.
    """

    def __init__(self, target_budget_fp_per_1k: float = 25.0) -> None:
        self.target_budget = float(target_budget_fp_per_1k)
        self.val_fp_per_1k: Optional[float] = None
        self.val_pred_pos_rate: Optional[float] = None
        self.val_rate_ratio_p95: float = 1.35
        self.fitted_split: Optional[str] = None

    def fit_val(
        self,
        y_val: np.ndarray,
        p_val: np.ndarray,
        threshold: float,
        split: str = "val",
        n_boot: int = 25,
        seed: int = 42,
        **forbidden: Any,
    ) -> Dict[str, float]:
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

        rng = np.random.default_rng(seed)
        ratios: List[float] = []
        for _ in range(n_boot):
            idx = rng.choice(len(y), size=min(1000, len(y)), replace=True)
            ratios.append(float(np.mean(yp[idx])) / max(1e-4, self.val_pred_pos_rate))
        self.val_rate_ratio_p95 = float(max(1.25, np.quantile(ratios, 0.95) * 1.10))
        self.fitted_split = split
        return {
            "val_fp_per_1k": round(self.val_fp_per_1k, 2),
            "val_pred_pos_rate": round(self.val_pred_pos_rate, 4),
            "val_rate_ratio_p95": round(self.val_rate_ratio_p95, 4),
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
        if self.val_fp_per_1k is None or self.val_pred_pos_rate is None:
            raise RuntimeError("EmpiricalCalibratedFPMonitor must be fitted via fit_val() first.")

        rate_ratio = float(eval_pred_pos_rate / max(1e-4, self.val_pred_pos_rate))
        ci_half = float(1.96 * np.sqrt(max(1e-6, eval_pred_pos_rate * (1.0 - eval_pred_pos_rate)) / max(1, sample_count)))
        sample_unc = float(np.clip((80.0 / max(1, sample_count)) + 1.8 * ci_half, 0.0, 1.0))

        drift_risk = float(
            np.clip(
                0.50 * continuous_feature_drift_norm
                + 0.25 * graph_drift_norm
                + 0.15 * min(1.0, disagreement_mean / 0.25)
                + 0.10 * prevalence_uncertainty,
                0.0,
                1.0,
            )
        )
        uncertainty = float(np.clip(0.55 * sample_unc + 0.25 * prevalence_uncertainty + 0.20 * (1.0 - model_avail_ratio), 0.0, 1.0))
        confidence = float(np.clip(1.0 - uncertainty, 0.0, 1.0))
        # Drift-adjusted estimated FP risk (only scales up under actual feature/graph drift, not pure prevalence shift)
        drift_adj_est_fp_1k = float(self.val_fp_per_1k * (1.0 + 3.0 * continuous_feature_drift_norm + 1.5 * graph_drift_norm))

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
            "estimated_fp_risk_score": round(drift_risk, 4),
            "drift_adjusted_est_fp_per_1k": round(drift_adj_est_fp_1k, 2),
            "monitor_confidence": round(confidence, 4),
            "monitor_uncertainty": round(uncertainty, 4),
            "ci_half_width": round(ci_half, 4),
        }


def evaluate_precedence_policy(
    data_ok: bool,
    schema_ok: bool,
    inputs_ok: bool,
    graph_drift_norm: float,
    calibration_ok: bool,
    disagreement_mean: float,
    monitor_uncertainty: float,
    feature_drift_norm: float,
    model_avail_ratio: float,
    realign_eligible: bool,
    mode: str = "safety_first",
) -> Tuple[str, str, str]:
    """
    Deterministic 11-level precedence policy returning (precedence_level, reason_code, routing_state).
    Supports 'safety_first' (default) and 'availability_first' for experimental comparison.
    """
    if not data_ok:
        return "1_DATA_INTEGRITY_FAILURE", "NON_FINITE_OR_EMPTY_DATA", "RESEARCH_RULE_BASELINE_FALLBACK"
    if not schema_ok:
        return "2_INVALID_FEATURE_SCHEMA", "SCHEMA_MISMATCH", "RESEARCH_RULE_BASELINE_FALLBACK"
    if not inputs_ok:
        return "3_MISSING_CRITICAL_INPUTS", "MISSING_REQUIRED_MODEL_OR_CACHE", "RESEARCH_RULE_BASELINE_FALLBACK"
    if mode == "availability_first" and model_avail_ratio < 0.60:
        return "9_DEGRADED_MODEL_AVAILABILITY", "LOW_MODEL_AVAILABILITY", "RESEARCH_RULE_BASELINE_FALLBACK"
    if graph_drift_norm >= 0.70:
        return "4_SEVERE_GRAPH_DEGRADATION", "SEVERE_GRAPH_STRUCTURAL_DRIFT", "RESEARCH_RULE_BASELINE_FALLBACK"
    if not calibration_ok:
        return "5_INVALID_CALIBRATION", "CALIBRATION_UNAVAILABLE_OR_INVALID", "RESEARCH_RULE_BASELINE_FALLBACK"
    if disagreement_mean >= 0.25:
        return "6_SEVERE_MODEL_DISAGREEMENT", "HIGH_ENSEMBLE_DISAGREEMENT", "ML_ABSTAIN"
    if monitor_uncertainty >= 0.55:
        return "7_EXCESSIVE_MONITOR_UNCERTAINTY", "EXCESSIVE_MONITOR_UNCERTAINTY", "ML_ABSTAIN"
    if feature_drift_norm >= 0.50:
        return "8_UNRELIABLE_DRIFT_CONDITIONS", "SEVERE_FEATURE_DRIFT", "ML_UNCERTAIN"
    if model_avail_ratio < 0.90:
        return "9_DEGRADED_MODEL_AVAILABILITY", "PARTIAL_MODEL_UNAVAILABILITY", "ML_DEGRADED"
    if realign_eligible:
        return "10_REALIGNMENT_ELIGIBLE", "SELECTIVE_REALIGNMENT_ACTIVE", "ML_DEGRADED"
    return "11_NORMAL_RESEARCH_INFERENCE", "ALL_CHECKS_NOMINAL", "ML_RELIABLE"


class OfflineReliabilityPipeline:
    """12-stage auditable offline research reliability pipeline."""

    def __init__(self, target_coverage: float = 0.80, target_fp_budget: float = 25.0) -> None:
        self.target_coverage = float(target_coverage)
        self.target_fp_budget = float(target_fp_budget)
        self.gate = CalibratedRealignmentGate(continuous_indices=(0,))
        self.realigner = FeatureTypeAwareRealigner(mode="numeric_only_bounded")
        self.calibrator = AuditableThresholdCalibrator()
        self.fp_monitor = EmpiricalCalibratedFPMonitor(target_budget_fp_per_1k=target_fp_budget)
        self.controller = CausalAdaptiveCoverageController(target_coverage, mode="ew_quantile", window_size=300, ew_alpha=0.015)
        self.router = AbstentionFirstRouter()
        self.X_val_ref: Optional[np.ndarray] = None
        self.val_d_scale: float = 0.5
        self.fitted_split: Optional[str] = None

    def fit_val(
        self,
        X_val: np.ndarray,
        y_val: np.ndarray,
        f7_val: np.ndarray,
        dis_val: np.ndarray,
        val_ids: Sequence[str],
        split: str = "val",
        **forbidden: Any,
    ) -> Dict[str, Any]:
        bad = FORBIDDEN_ADAPTATION_KEYS.intersection(forbidden.keys())
        if bad:
            raise ValueError(f"Forbidden leakage keys passed to pipeline.fit_val: {sorted(bad)}")
        if split == "test":
            raise ValueError("Refusing to fit OfflineReliabilityPipeline on 'test' split.")
        self.X_val_ref = np.asarray(X_val, dtype=float).copy()
        self.gate.fit_val(self.X_val_ref, split=split)
        self.realigner.fit(self.X_val_ref, split=split)
        self.val_d_scale = fit_disagreement_scale(dis_val, split=split)
        self.calibrator.fit(y_val, f7_val, split=split, timestamps=np.arange(len(y_val), dtype=float), sample_ids=val_ids, require_chronological=True)
        self.fp_monitor.fit_val(y_val, f7_val, threshold=self.calibrator.fp_budget_thresholds[25], split=split)
        val_rel = compute_policy_reliability("policy_d_disagreement_drift", f7_val, dis_val, 5, 5, 0.0, 0.0, self.val_d_scale)
        self.controller.fit_val(val_rel, split=split)
        self.fitted_split = split
        return {"status": "FITTED_ON_VAL", "val_d_scale": round(self.val_d_scale, 4)}

    def run(
        self,
        X_eval: Optional[np.ndarray],
        f7_probs: Optional[np.ndarray],
        disagreement_std: Optional[np.ndarray],
        graph_drift_score: float = 0.0,
        model_avail_ratio: float = 1.0,
        schema: Sequence[Tuple[str, str]] = ORDER_FEATURE_SCHEMA,
        calibration_valid: bool = True,
        cache_ok: bool = True,
        precedence_mode: str = "safety_first",
        run_id: str = "s58_run",
        **forbidden: Any,
    ) -> Dict[str, Any]:
        bad = FORBIDDEN_ADAPTATION_KEYS.intersection(forbidden.keys())
        if bad:
            raise ValueError(f"Forbidden leakage keys passed to pipeline.run: {sorted(bad)}")
        if self.X_val_ref is None:
            raise RuntimeError("Pipeline must be fitted on validation data first.")

        stages: List[Dict[str, Any]] = []

        # 1. Data Quality
        data_ok = (
            X_eval is not None and f7_probs is not None and disagreement_std is not None
            and len(X_eval) > 0 and len(X_eval) == len(f7_probs) == len(disagreement_std)
            and bool(np.isfinite(X_eval).all() and np.isfinite(f7_probs).all() and np.isfinite(disagreement_std).all())
        )
        n_obs = len(X_eval) if X_eval is not None else 0
        stages.append(_stage_record("1_data_quality", "PASS" if data_ok else "FAIL", {"n": n_obs}, {"data_ok": data_ok}, "DATA_OK" if data_ok else "NON_FINITE_OR_EMPTY", 1.0 if data_ok else 0.0, 0.0 if data_ok else 1.0, run_id, failure_info=None if data_ok else "Invalid or non-finite inputs"))

        # 2 & 3. Feature Drift & Graph Drift
        schema_ok = tuple(schema) == tuple(ORDER_FEATURE_SCHEMA) and (X_eval is not None and X_eval.ndim == 2 and X_eval.shape[1] == len(ORDER_FEATURE_SCHEMA))
        cont_psi = float(compute_psi(self.X_val_ref[:, 0], X_eval[:, 0])) if (data_ok and schema_ok) else 1.0
        f_dr = float(np.clip(cont_psi / 1.0, 0.0, 1.0))
        g_dr = float(np.clip(graph_drift_score / 0.5, 0.0, 1.0))
        stages.append(_stage_record("2_feature_drift", "PASS" if schema_ok else "FAIL", {"n": n_obs}, {"cont_psi": round(cont_psi, 4), "f_dr": round(f_dr, 4)}, "PSI_COMPUTED" if schema_ok else "SCHEMA_ERROR", 0.95 if schema_ok else 0.0, f_dr, run_id))
        stages.append(_stage_record("3_graph_drift", "PASS", {"graph_drift_score": round(graph_drift_score, 4)}, {"g_dr": round(g_dr, 4)}, "GRAPH_DRIFT_COMPUTED", 0.95, g_dr, run_id))

        # 4. Feature Manifest Validation
        manifest = classify_feature_schema(self.X_val_ref, ORDER_FEATURE_SCHEMA) if schema_ok else []
        stages.append(_stage_record("4_feature_manifest_validation", "PASS" if schema_ok else "FAIL", {"cols": len(schema)}, {"eligible_count": sum(1 for m in manifest if m["transform_eligible"])}, "MANIFEST_VALID" if schema_ok else "SCHEMA_MISMATCH", 1.0 if schema_ok else 0.0, 0.0 if schema_ok else 1.0, run_id))

        inputs_ok = bool(data_ok and schema_ok and cache_ok and model_avail_ratio > 0.0)
        dis_m = float(np.mean(disagreement_std)) if data_ok else 1.0

        # 5 & 6. Realignment Gate & Selective Realignment
        if data_ok and schema_ok:
            g_dec = self.gate.evaluate(self.X_val_ref, X_eval, graph_drift_score, dis_m, model_avail_ratio, 0.4 * f_dr)
            realign_elig = g_dec["decision"] in ("REALIGN", "REALIGN_WITH_CAUTION")
            X_aligned = self.realigner.transform(X_eval) if realign_elig else X_eval
        else:
            g_dec = {"decision": "ABSTAIN", "continuous_psi": cont_psi}
            realign_elig = False
            X_aligned = X_eval
        stages.append(_stage_record("5_realignment_gate", "PASS", {"cont_psi": round(cont_psi, 4)}, g_dec, g_dec["decision"], 0.9, f_dr, run_id))
        stages.append(_stage_record("6_selective_realignment", "PASS" if (data_ok and schema_ok) else "SKIP", {"eligible": realign_elig}, {"applied": realign_elig}, "APPLIED" if realign_elig else "SKIPPED", 0.95, 0.05, run_id))

        # 7 & 8. Prevalence Estimation & Calibration
        if data_ok and calibration_valid:
            cal_out = self.calibrator.predict_calibrated(f7_probs, f_dr, dis_m, model_avail_ratio)
            prev_est = cal_out["prevalence_estimates"]
            cal_ok = True
        else:
            cal_out = None
            prev_est = {"conservative_bounded": 0.12, "uncertainty": 1.0}
            cal_ok = False
        stages.append(_stage_record("7_prevalence_estimation", "PASS" if cal_ok else "FAIL", {}, prev_est, "EM_ESTIMATED" if cal_ok else "CALIBRATION_INVALID", 1.0 - prev_est["uncertainty"], prev_est["uncertainty"], run_id))
        stages.append(_stage_record("8_calibration", "PASS" if cal_ok else "FAIL", {}, {"cal_ok": cal_ok}, "CALIBRATED" if cal_ok else "INVALID_CALIBRATION", 0.95 if cal_ok else 0.0, 0.05 if cal_ok else 1.0, run_id))

        # 9. FP Monitor
        if data_ok and cal_ok:
            pred_pos_r = float(np.mean(f7_probs >= self.calibrator.fp_budget_thresholds[25]))
            mon_out = self.fp_monitor.assess(pred_pos_r, n_obs, f_dr, g_dr, dis_m, prev_est["uncertainty"], model_avail_ratio)
        else:
            mon_out = {"budget_state": "BUDGET_ABSTAIN", "monitor_uncertainty": 1.0, "monitor_confidence": 0.0}
        stages.append(_stage_record("9_fp_monitor", "PASS" if cal_ok else "FAIL", {}, mon_out, mon_out["budget_state"], mon_out["monitor_confidence"], mon_out["monitor_uncertainty"], run_id))

        # 10. Reliability Decision Precedence
        prec_lvl, reason_code, global_route = evaluate_precedence_policy(
            data_ok, schema_ok, inputs_ok, g_dr, cal_ok, dis_m,
            mon_out["monitor_uncertainty"], f_dr, model_avail_ratio, realign_elig, mode=precedence_mode,
        )
        stages.append(_stage_record("10_reliability_decision", "PASS", {}, {"precedence": prec_lvl, "global_route": global_route}, reason_code, mon_out["monitor_confidence"], mon_out["monitor_uncertainty"], run_id))

        # 11 & 12. Abstention & Research Routing
        if data_ok and cal_ok and global_route not in ("RESEARCH_RULE_BASELINE_FALLBACK", "ML_ABSTAIN"):
            rel_s = compute_policy_reliability("policy_d_disagreement_drift", f7_probs, disagreement_std, max(1, int(round(model_avail_ratio * 5))), 5, f_dr, g_dr, self.val_d_scale)
            app = self.controller.apply_causal_stream(rel_s)
            rb = self.router.route_batch(rel_s, float(np.median(app["thresholds"])), disagreement_std, f_dr, g_dr, prev_est["uncertainty"], model_avail_ratio)
            active_mask = rb["ml_active_mask"]
            ml_cov = rb["ml_coverage"]
            route_freqs = rb["state_frequencies"]
        else:
            active_mask = np.zeros(n_obs, dtype=bool)
            ml_cov = 0.0
            route_freqs = {st: (1.0 if st == global_route else 0.0) for st in ROUTING_STATES}

        stages.append(_stage_record("11_abstention", "PASS", {}, {"ml_coverage": ml_cov}, reason_code, mon_out["monitor_confidence"], mon_out["monitor_uncertainty"], run_id))
        stages.append(_stage_record("12_research_routing", "PASS", {}, {"global_route": global_route, "state_frequencies": route_freqs}, reason_code, mon_out["monitor_confidence"], mon_out["monitor_uncertainty"], run_id))

        return {
            "run_id": run_id,
            "precedence_level": prec_lvl,
            "reason_code": reason_code,
            "global_route": global_route,
            "ml_coverage": ml_cov,
            "active_mask": active_mask,
            "realigned_X": X_aligned,
            "fp_monitor": mon_out,
            "stages": stages,
        }
