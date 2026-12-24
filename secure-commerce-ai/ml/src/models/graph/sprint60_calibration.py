"""
SHOPIVO Sprint 60 — Baseline-Normalized Disagreement Calibration,
Multi-Signal Graph-Health Calibration & State Transition Stability.

Strictly offline research module. All baselines and thresholds are calibrated
on validation data only. Never uses test labels or production systems.
"""

from __future__ import annotations

from typing import Any, Dict, List, Optional, Sequence, Tuple

import numpy as np

from src.models.graph.drift_adaptive_reliability import FORBIDDEN_ADAPTATION_KEYS

DISAGREEMENT_POLICIES = (
    "raw_absolute",
    "val_percentile",
    "baseline_subtracted",
    "relative_ratio",
    "confidence_aware",
    "availability_adjusted",
    "combined_graph_disagreement",
)

GRAPH_HEALTH_STATES = ("GRAPH_HEALTHY", "GRAPH_DEGRADED", "GRAPH_SEVERE")


class DisagreementCalibrator:
    """
    Calibrates model disagreement baselines strictly on validation data and
    evaluates 7 candidate disagreement policies without test-label leakage.
    """

    def __init__(self) -> None:
        self.baseline_stats: Dict[str, float] = {}
        self.pair_means: Dict[str, float] = {}
        self.fitted_split: Optional[str] = None

    def fit_val(
        self,
        dis_val: np.ndarray,
        model_probs_val: Optional[Dict[str, np.ndarray]] = None,
        split: str = "val",
        **forbidden: Any,
    ) -> Dict[str, Any]:
        bad = FORBIDDEN_ADAPTATION_KEYS.intersection(forbidden.keys())
        if bad:
            raise ValueError(f"Forbidden leakage keys passed to DisagreementCalibrator.fit_val: {sorted(bad)}")
        if split == "test":
            raise ValueError("Refusing to calibrate disagreement baselines on 'test' split.")
        d = np.asarray(dis_val, dtype=float)
        if len(d) == 0 or not np.isfinite(d).all():
            raise ValueError("Validation disagreement array must be non-empty and finite.")

        self.baseline_stats = {
            "mean": round(float(np.mean(d)), 4),
            "std": round(float(np.std(d, ddof=0)), 4),
            "median": round(float(np.median(d)), 4),
            "p75": round(float(np.quantile(d, 0.75)), 4),
            "p90": round(float(np.quantile(d, 0.90)), 4),
            "p95": round(float(np.quantile(d, 0.95)), 4),
            "p99": round(float(np.quantile(d, 0.99)), 4),
            "max": round(float(np.max(d)), 4),
        }
        if model_probs_val:
            names = sorted(model_probs_val.keys())
            for i in range(len(names)):
                for j in range(i + 1, len(names)):
                    a, b = names[i], names[j]
                    self.pair_means[f"{a}__vs__{b}"] = round(float(np.mean(np.abs(model_probs_val[a] - model_probs_val[b]))), 4)
        self.fitted_split = split
        return {"baseline_stats": dict(self.baseline_stats), "pair_means": dict(self.pair_means)}

    def evaluate_policy(
        self,
        policy: str,
        dis_eval: np.ndarray,
        f7_probs: Optional[np.ndarray] = None,
        model_avail_ratio: float = 1.0,
        graph_health_risk: float = 0.0,
        **forbidden: Any,
    ) -> Dict[str, Any]:
        bad = FORBIDDEN_ADAPTATION_KEYS.intersection(forbidden.keys())
        if bad:
            raise ValueError(f"Forbidden leakage keys passed to evaluate_policy: {sorted(bad)}")
        if self.fitted_split is None:
            raise RuntimeError("DisagreementCalibrator must be fitted via fit_val() first.")
        d = np.asarray(dis_eval, dtype=float)
        if len(d) == 0 or not np.isfinite(d).all():
            raise ValueError("Evaluation disagreement array must be non-empty and finite.")

        obs_mean = float(np.mean(d))
        base_mean = max(1e-4, self.baseline_stats["mean"])
        base_p95 = self.baseline_stats["p95"]

        if policy == "raw_absolute":
            score = obs_mean
            uncertain = obs_mean >= 0.15
            severe = obs_mean >= 0.25
        elif policy == "val_percentile":
            # Compare batch mean against val p95 of per-order disagreement (scaled) or val mean + 2*std
            th_unc = max(self.baseline_stats["p75"], base_mean + 0.04)
            th_sev = max(self.baseline_stats["p95"], base_mean + 0.10)
            score = obs_mean
            uncertain = obs_mean >= th_unc
            severe = obs_mean >= th_sev
        elif policy == "baseline_subtracted":
            adj = max(0.0, obs_mean - base_mean)
            score = adj
            uncertain = adj >= 0.04
            severe = adj >= 0.10
        elif policy == "relative_ratio":
            ratio = obs_mean / base_mean
            score = ratio
            uncertain = ratio >= 1.35
            severe = ratio >= 1.90
        elif policy == "confidence_aware":
            conf = np.mean(np.abs(np.asarray(f7_probs, dtype=float) - 0.5) * 2.0) if f7_probs is not None else 0.5
            adj = max(0.0, obs_mean - base_mean) * (1.25 - 0.5 * float(conf))
            score = adj
            uncertain = adj >= 0.045
            severe = adj >= 0.11
        elif policy == "availability_adjusted":
            # Fewer available models naturally reduces pairwise std; normalize by availability factor
            avail_factor = max(0.4, model_avail_ratio)
            adj = max(0.0, (obs_mean / avail_factor) - base_mean)
            score = adj
            uncertain = adj >= 0.05
            severe = adj >= 0.12
        elif policy == "combined_graph_disagreement":
            adj_d = max(0.0, obs_mean - base_mean)
            score = 0.65 * (adj_d / 0.10) + 0.35 * graph_health_risk
            uncertain = score >= 0.40
            severe = score >= 0.85
        else:
            raise ValueError(f"Unknown disagreement policy: {policy}")

        return {
            "policy": policy,
            "observed_mean": round(obs_mean, 4),
            "baseline_mean": round(base_mean, 4),
            "baseline_p95": round(base_p95, 4),
            "policy_score": round(float(score), 4),
            "flag_uncertain": bool(uncertain),
            "flag_severe": bool(severe),
        }


class GraphHealthCalibrator:
    """
    Multi-signal graph-health calibrator that prevents baseline subtraction from
    masking real edge/connectivity loss (10%-80% sparsity).
    """

    def __init__(self) -> None:
        self.val_raw_gd_p95: float = 0.18
        self.val_edge_density: float = 1.0
        self.fitted_split: Optional[str] = None

    def fit_val(
        self,
        val_raw_gd_samples: Sequence[float] = (0.08, 0.12, 0.15, 0.17, 0.18),
        val_edge_density: float = 1.0,
        split: str = "val",
        **forbidden: Any,
    ) -> Dict[str, float]:
        bad = FORBIDDEN_ADAPTATION_KEYS.intersection(forbidden.keys())
        if bad:
            raise ValueError(f"Forbidden leakage keys passed to GraphHealthCalibrator.fit_val: {sorted(bad)}")
        if split == "test":
            raise ValueError("Refusing to calibrate graph health on 'test' split.")
        self.val_raw_gd_p95 = float(np.quantile(np.asarray(val_raw_gd_samples, dtype=float), 0.95))
        self.val_edge_density = float(max(1e-6, val_edge_density))
        self.fitted_split = split
        return {"val_raw_gd_p95": round(self.val_raw_gd_p95, 4), "val_edge_density": round(self.val_edge_density, 4)}

    def assess(
        self,
        raw_graph_drift: float,
        edge_retention_ratio: float,
        isolated_node_ratio: float,
        degree_drift: float,
        **forbidden: Any,
    ) -> Dict[str, Any]:
        bad = FORBIDDEN_ADAPTATION_KEYS.intersection(forbidden.keys())
        if bad:
            raise ValueError(f"Forbidden leakage keys passed to GraphHealthCalibrator.assess: {sorted(bad)}")
        if self.fitted_split is None:
            raise RuntimeError("GraphHealthCalibrator must be fitted via fit_val() first.")

        adj_gd = max(0.0, float(raw_graph_drift) - self.val_raw_gd_p95)
        relation_loss = float(np.clip(1.0 - edge_retention_ratio, 0.0, 1.0))
        # Multi-signal risk cannot be masked to 0 by baseline subtraction alone!
        health_risk = float(
            np.clip(
                0.35 * min(1.0, adj_gd / 0.25)
                + 0.35 * min(1.0, relation_loss / 0.70)
                + 0.15 * min(1.0, isolated_node_ratio / 0.50)
                + 0.15 * min(1.0, degree_drift / 0.50),
                0.0,
                1.0,
            )
        )

        if relation_loss >= 0.65 or isolated_node_ratio >= 0.50 or adj_gd >= 0.25 or health_risk >= 0.70:
            state = "GRAPH_SEVERE"
        elif relation_loss >= 0.18 or isolated_node_ratio >= 0.15 or adj_gd >= 0.06 or health_risk >= 0.25:
            state = "GRAPH_DEGRADED"
        else:
            state = "GRAPH_HEALTHY"

        return {
            "graph_health_state": state,
            "raw_graph_drift": round(float(raw_graph_drift), 4),
            "adjusted_graph_drift": round(adj_gd, 4),
            "relation_loss": round(relation_loss, 4),
            "isolated_node_ratio": round(float(isolated_node_ratio), 4),
            "degree_drift": round(float(degree_drift), 4),
            "graph_health_risk": round(health_risk, 4),
        }


class StateTransitionStabilizer:
    """
    Compares raw transitions vs hysteresis, minimum dwell time, and EWMA smoothing
    for reliability-state streams under oscillating/repeated/gradual/abrupt drift.
    """

    def __init__(self, mode: str = "hysteresis", min_dwell: int = 3, ewma_alpha: float = 0.35) -> None:
        if mode not in ("raw", "hysteresis", "min_dwell", "ewma"):
            raise ValueError(f"Unsupported transition mode: {mode}")
        self.mode = mode
        self.min_dwell = int(min_dwell)
        self.ewma_alpha = float(ewma_alpha)

    def simulate(self, risk_stream: Sequence[float]) -> Dict[str, Any]:
        r = np.asarray(risk_stream, dtype=float)
        n = len(r)
        if n == 0 or not np.isfinite(r).all():
            raise ValueError("risk_stream must be non-empty and finite.")

        states: List[str] = []
        cur = "ML_RELIABLE"
        dwell = 0
        ew = float(r[0])

        for t in range(n):
            val = float(r[t])
            if self.mode == "ewma":
                ew = self.ewma_alpha * val + (1.0 - self.ewma_alpha) * ew
                v = ew
            else:
                v = val

            if self.mode == "hysteresis":
                # Enter degraded/uncertain at higher threshold, recover at lower threshold
                if cur == "ML_RELIABLE":
                    cand = "ML_ABSTAIN" if v >= 0.75 else ("ML_UNCERTAIN" if v >= 0.45 else "ML_RELIABLE")
                elif cur == "ML_UNCERTAIN":
                    cand = "ML_ABSTAIN" if v >= 0.75 else ("ML_RELIABLE" if v <= 0.30 else "ML_UNCERTAIN")
                else:
                    cand = "ML_UNCERTAIN" if v <= 0.60 else "ML_ABSTAIN"
            else:
                cand = "ML_ABSTAIN" if v >= 0.75 else ("ML_UNCERTAIN" if v >= 0.45 else "ML_RELIABLE")

            if self.mode == "min_dwell":
                if cand != cur:
                    dwell += 1
                    if dwell >= self.min_dwell:
                        cur = cand
                        dwell = 0
                else:
                    dwell = 0
            else:
                cur = cand
            states.append(cur)

        transitions = sum(1 for i in range(1, n) if states[i] != states[i - 1])
        return {
            "mode": self.mode,
            "steps": n,
            "transitions": transitions,
            "oscillation_rate": round(transitions / max(1, n - 1), 4),
            "states": states,
        }
