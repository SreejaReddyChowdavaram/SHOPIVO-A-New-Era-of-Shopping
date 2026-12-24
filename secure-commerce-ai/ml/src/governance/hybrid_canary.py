"""
SHOPIVO Sprint 4 — Hybrid Scoring, Deterministic Canary Bucketing & Passive Rollback Analysis.
Analytical / experimental utilities only; never modifies live checkout or rule engine.
"""

import hashlib
import math
from typing import Any, Dict, List, Optional

ALLOWED_CANARY_PERCENTAGES = {0, 1, 5, 10}


def validate_weights(rule_weight: float, ml_weight: float) -> None:
    if not (math.isfinite(rule_weight) and math.isfinite(ml_weight)):
        raise ValueError("Weights must be finite.")
    if rule_weight < 0.0 or ml_weight < 0.0:
        raise ValueError("Weights must be non-negative.")
    if abs((rule_weight + ml_weight) - 1.0) > 1e-6:
        raise ValueError("rule_weight + ml_weight must equal 1.0.")


def compute_hybrid_score(
    rule_score: Optional[int],
    ml_probability: Optional[float],
    rule_weight: float = 1.0,
    ml_weight: float = 0.0,
    ml_enabled: bool = False,
) -> Dict[str, Any]:
    """
    Experimental bounded hybrid score in [0, 100].
    When ML is disabled or ml_probability is missing/invalid, returns status='ML_UNAVAILABLE'
    with hybrid_score=None and leaves rule_score authoritative.
    """
    validate_weights(rule_weight, ml_weight)
    if rule_score is None or not (0 <= int(rule_score) <= 100):
        raise ValueError("rule_score must be in [0, 100].")

    bounded_rule = int(rule_score)
    if not ml_enabled or ml_probability is None or not math.isfinite(ml_probability) or not (0.0 <= ml_probability <= 1.0):
        return {
            "status": "ML_UNAVAILABLE",
            "rule_score": bounded_rule,
            "ml_probability": None,
            "hybrid_score": None,
            "rule_weight": rule_weight,
            "ml_weight": ml_weight,
        }

    ml_scaled = ml_probability * 100.0
    raw = rule_weight * bounded_rule + ml_weight * ml_scaled
    hybrid = max(0, min(100, int(round(raw))))
    return {
        "status": "COMPUTED_OBSERVATIONAL",
        "rule_score": bounded_rule,
        "ml_probability": round(ml_probability, 6),
        "hybrid_score": hybrid,
        "rule_weight": rule_weight,
        "ml_weight": ml_weight,
    }


def deterministic_canary_bucket(stable_key: str, config_id: int = 0) -> int:
    digest = hashlib.sha256(f"{stable_key}:{config_id}".encode("utf-8")).digest()
    val = (digest[0] << 8) | digest[1]
    return val % 100


def evaluate_canary_assignment(
    stable_key: str,
    canary_percentage: int,
    canary_enabled: bool = False,
    config_id: int = 0,
) -> Dict[str, Any]:
    if canary_percentage not in ALLOWED_CANARY_PERCENTAGES:
        raise ValueError(f"canary_percentage must be one of {sorted(ALLOWED_CANARY_PERCENTAGES)}")
    bucket = deterministic_canary_bucket(stable_key, config_id)
    assigned = bool(canary_enabled and bucket < canary_percentage)
    return {"bucket": bucket, "assigned_to_canary": assigned}


def analyze_passive_rollback(
    total_samples: int,
    failure_rate: float,
    p95_latency_ms: float,
    disagreement_rate: float,
    min_sample_size: int = 30,
    max_failure_rate: float = 0.10,
    max_p95_latency_ms: float = 500.0,
    max_disagreement_rate: float = 0.40,
) -> Dict[str, Any]:
    if total_samples == 0:
        return {"monitoring_status": "NO_DATA", "rollback_recommended": False, "reasons": []}
    if total_samples < min_sample_size:
        return {
            "monitoring_status": "INSUFFICIENT_DATA",
            "rollback_recommended": False,
            "reasons": [f"Sample size {total_samples} < {min_sample_size}"],
        }

    reasons: List[str] = []
    if failure_rate > max_failure_rate:
        reasons.append(f"Failure rate {failure_rate:.3f} > {max_failure_rate:.3f}")
    if p95_latency_ms > max_p95_latency_ms:
        reasons.append(f"P95 latency {p95_latency_ms:.1f}ms > {max_p95_latency_ms:.1f}ms")
    if disagreement_rate > max_disagreement_rate:
        reasons.append(f"Disagreement rate {disagreement_rate:.3f} > {max_disagreement_rate:.3f}")

    return {
        "monitoring_status": "CRITICAL" if reasons else "HEALTHY",
        "rollback_recommended": len(reasons) > 0,
        "reasons": reasons,
    }
