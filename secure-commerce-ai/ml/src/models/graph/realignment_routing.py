"""
SHOPIVO Sprint 56 — Causal Realignment Safety Gates, Abstention-First Research Routing & FP-Budget Monitor.

Strictly offline research module. Never uses evaluation labels, fraud-ring IDs,
scenario labels, or future observations. Never modifies production rule-based routing.
"""

from __future__ import annotations

from typing import Any, Dict, List, Optional, Sequence

import numpy as np

from src.models.graph.drift_adaptive_reliability import FORBIDDEN_ADAPTATION_KEYS, _slice_metrics

GATE_DECISIONS = ("REALIGN", "REALIGN_WITH_CAUTION", "DO_NOT_REALIGN", "ABSTAIN")
ROUTING_STATES = (
    "ML_RELIABLE",
    "ML_DEGRADED",
    "ML_UNCERTAIN",
    "ML_ABSTAIN",
    "RESEARCH_RULE_BASELINE_FALLBACK",
)
BUDGET_STATES = ("BUDGET_STABLE", "BUDGET_WARNING", "BUDGET_UNRELIABLE", "BUDGET_ABSTAIN")


class CausalRealignmentGate:
    """Auditable, causal, label-free gate deciding whether to realign, caution, skip, or abstain."""

    def __init__(
        self,
        psi_skip_max: float = 0.15,
        psi_realign_min: float = 0.25,
        graph_drift_caution: float = 0.30,
        graph_drift_abstain: float = 0.45,
        disagreement_abstain: float = 0.25,
        min_samples: int = 50,
        min_avail_ratio: float = 0.60,
        uncertainty_abstain: float = 0.80,
    ) -> None:
        self.thresholds = {
            "psi_skip_max": float(psi_skip_max),
            "psi_realign_min": float(psi_realign_min),
            "graph_drift_caution": float(graph_drift_caution),
            "graph_drift_abstain": float(graph_drift_abstain),
            "disagreement_abstain": float(disagreement_abstain),
            "min_samples": int(min_samples),
            "min_avail_ratio": float(min_avail_ratio),
            "uncertainty_abstain": float(uncertainty_abstain),
        }
        self._last_ts: Optional[float] = None
        self.audit_log: List[Dict[str, Any]] = []

    def evaluate(
        self,
        feature_drift_psi: float,
        graph_drift_score: float,
        disagreement_mean: float,
        model_avail_ratio: float,
        sample_count: int,
        prevalence_uncertainty: float = 0.0,
        temporal_stability: float = 1.0,
        timestamp: float = 0.0,
        **forbidden: Any,
    ) -> Dict[str, Any]:
        bad = FORBIDDEN_ADAPTATION_KEYS.intersection(forbidden.keys())
        if bad:
            raise ValueError(f"Forbidden leakage keys passed to CausalRealignmentGate: {sorted(bad)}")
        vals = (feature_drift_psi, graph_drift_score, disagreement_mean, model_avail_ratio, prevalence_uncertainty, temporal_stability, timestamp)
        if not all(np.isfinite(v) for v in vals):
            raise ValueError("Gate signals must all be finite.")
        if self._last_ts is not None and float(timestamp) < self._last_ts:
            raise ValueError("Causal violation: timestamp decreased in CausalRealignmentGate.")
        self._last_ts = float(timestamp)

        reasons: List[str] = []
        th = self.thresholds
        if sample_count < th["min_samples"]:
            reasons.append("insufficient_sample_count")
        if model_avail_ratio < th["min_avail_ratio"]:
            reasons.append("low_model_availability")
        if graph_drift_score >= th["graph_drift_abstain"] and disagreement_mean >= th["disagreement_abstain"]:
            reasons.append("severe_graph_drift_and_disagreement")
        if prevalence_uncertainty >= th["uncertainty_abstain"] and feature_drift_psi >= th["psi_realign_min"]:
            reasons.append("extreme_prevalence_uncertainty_under_drift")

        if reasons:
            decision = "ABSTAIN"
            conf = round(float(np.clip(1.0 - 0.5 * model_avail_ratio, 0.5, 0.99)), 4)
        elif feature_drift_psi <= th["psi_skip_max"]:
            decision = "DO_NOT_REALIGN"
            reasons.append("stationary_features")
            conf = round(float(np.clip(1.0 - feature_drift_psi, 0.5, 0.99)), 4)
        elif (
            graph_drift_score >= th["graph_drift_caution"]
            or disagreement_mean >= 0.18
            or prevalence_uncertainty >= 0.45
            or temporal_stability < 0.70
        ):
            decision = "REALIGN_WITH_CAUTION"
            if graph_drift_score >= th["graph_drift_caution"]:
                reasons.append("elevated_graph_drift")
            if disagreement_mean >= 0.18:
                reasons.append("elevated_disagreement")
            if prevalence_uncertainty >= 0.45:
                reasons.append("elevated_prevalence_uncertainty")
            if temporal_stability < 0.70:
                reasons.append("reduced_temporal_stability")
            conf = round(float(np.clip(0.75 - 0.3 * prevalence_uncertainty, 0.35, 0.85)), 4)
        else:
            decision = "REALIGN"
            reasons.append("clear_feature_shift_healthy_graph")
            conf = round(float(np.clip(0.85 * model_avail_ratio * temporal_stability, 0.50, 0.98)), 4)

        record = {
            "decision": decision,
            "reasons": reasons,
            "confidence": conf,
            "drift_state": "HIGH" if feature_drift_psi >= th["psi_realign_min"] else ("MODERATE" if feature_drift_psi > th["psi_skip_max"] else "NORMAL"),
            "model_availability": round(float(model_avail_ratio), 4),
            "timestamp": float(timestamp),
            "input_signals": {
                "feature_drift_psi": round(float(feature_drift_psi), 4),
                "graph_drift_score": round(float(graph_drift_score), 4),
                "disagreement_mean": round(float(disagreement_mean), 4),
                "sample_count": int(sample_count),
                "prevalence_uncertainty": round(float(prevalence_uncertainty), 4),
                "temporal_stability": round(float(temporal_stability), 4),
            },
            "thresholds": dict(th),
        }
        self.audit_log.append(record)
        return record


class AbstentionFirstRouter:
    """
    Research-only abstention-first router assigning orders to:
    ML_RELIABLE, ML_DEGRADED, ML_UNCERTAIN, ML_ABSTAIN, RESEARCH_RULE_BASELINE_FALLBACK.
    """

    def route_batch(
        self,
        reliability_scores: np.ndarray,
        reliability_threshold: float,
        disagreement_std: np.ndarray,
        feature_drift_norm: float = 0.0,
        graph_drift_norm: float = 0.0,
        prevalence_uncertainty: float = 0.0,
        model_avail_ratio: float = 1.0,
        cold_start_mask: Optional[np.ndarray] = None,
        prob_compression_ratio: float = 0.0,
        **forbidden: Any,
    ) -> Dict[str, Any]:
        bad = FORBIDDEN_ADAPTATION_KEYS.intersection(forbidden.keys())
        if bad:
            raise ValueError(f"Forbidden leakage keys passed to AbstentionFirstRouter: {sorted(bad)}")

        r = np.asarray(reliability_scores, dtype=float)
        d = np.asarray(disagreement_std, dtype=float)
        n = len(r)
        if n == 0 or len(d) != n or not np.isfinite(r).all() or not np.isfinite(d).all():
            raise ValueError("Invalid reliability or disagreement arrays.")

        cs = np.zeros(n, dtype=bool) if cold_start_mask is None else np.asarray(cold_start_mask, dtype=bool)
        states = np.empty(n, dtype=object)

        severe_global = (
            model_avail_ratio < 0.60
            or (feature_drift_norm >= 0.85 and graph_drift_norm >= 0.60)
            or prevalence_uncertainty >= 0.85
        )
        degraded_global = (
            feature_drift_norm >= 0.35
            or graph_drift_norm >= 0.40
            or model_avail_ratio < 0.90
            or prob_compression_ratio >= 0.95
        )

        for i in range(n):
            if severe_global or r[i] < (reliability_threshold - 0.12):
                states[i] = "RESEARCH_RULE_BASELINE_FALLBACK"
            elif r[i] < reliability_threshold:
                states[i] = "ML_ABSTAIN"
            elif d[i] >= 0.18 or prevalence_uncertainty >= 0.50 or cs[i]:
                states[i] = "ML_UNCERTAIN"
            elif degraded_global:
                states[i] = "ML_DEGRADED"
            else:
                states[i] = "ML_RELIABLE"

        ml_active_mask = np.isin(states, ["ML_RELIABLE", "ML_DEGRADED", "ML_UNCERTAIN"])
        abstain_or_fallback = ~ml_active_mask
        counts = {st: int(np.sum(states == st)) for st in ROUTING_STATES}
        freqs = {st: round(counts[st] / n, 4) for st in ROUTING_STATES}

        return {
            "states": states,
            "ml_active_mask": ml_active_mask,
            "abstain_or_fallback_mask": abstain_or_fallback,
            "ml_coverage": round(float(np.mean(ml_active_mask)), 4),
            "abstention_plus_fallback_rate": round(float(np.mean(abstain_or_fallback)), 4),
            "state_counts": counts,
            "state_frequencies": freqs,
        }


class FPBudgetReliabilityMonitor:
    """
    Label-free monitor predicting whether a validation-calibrated FP budget is trustworthy.
    States: BUDGET_STABLE, BUDGET_WARNING, BUDGET_UNRELIABLE, BUDGET_ABSTAIN.
    """

    def assess(
        self,
        budget_target_fp_per_1k: float,
        val_pos_rate: float,
        eval_pred_pos_rate: float,
        feature_drift_norm: float,
        graph_drift_norm: float,
        disagreement_mean: float,
        prevalence_uncertainty: float,
        **forbidden: Any,
    ) -> Dict[str, Any]:
        bad = FORBIDDEN_ADAPTATION_KEYS.intersection(forbidden.keys())
        if bad:
            raise ValueError(f"Forbidden leakage keys passed to FPBudgetReliabilityMonitor: {sorted(bad)}")

        rate_ratio = float(eval_pred_pos_rate / max(1e-4, val_pos_rate))
        risk_score = float(
            np.clip(
                0.35 * feature_drift_norm
                + 0.25 * graph_drift_norm
                + 0.20 * min(1.0, disagreement_mean / 0.25)
                + 0.20 * prevalence_uncertainty,
                0.0,
                1.0,
            )
        )

        if risk_score >= 0.70 or rate_ratio >= 3.0:
            state = "BUDGET_ABSTAIN"
        elif risk_score >= 0.45 or rate_ratio >= 2.0 or rate_ratio <= 0.35:
            state = "BUDGET_UNRELIABLE"
        elif risk_score >= 0.20 or abs(rate_ratio - 1.0) >= 0.40:
            state = "BUDGET_WARNING"
        else:
            state = "BUDGET_STABLE"

        return {
            "budget_target_fp_per_1k": float(budget_target_fp_per_1k),
            "budget_state": state,
            "risk_score": round(risk_score, 4),
            "pred_pos_rate_ratio": round(rate_ratio, 4),
            "budget_confidence": round(1.0 - risk_score, 4),
        }
