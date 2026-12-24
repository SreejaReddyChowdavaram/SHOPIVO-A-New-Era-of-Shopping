"""
SHOPIVO Sprint 4 — Python Governance, Canary & Hybrid Scoring Tests.
"""

import sys
from pathlib import Path
import pytest

ML_ROOT = Path(__file__).resolve().parent.parent
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.governance.hybrid_canary import (
    analyze_passive_rollback,
    compute_hybrid_score,
    evaluate_canary_assignment,
    validate_weights,
)


def test_weight_validation():
    validate_weights(0.7, 0.3)
    with pytest.raises(ValueError):
        validate_weights(0.8, 0.3)
    with pytest.raises(ValueError):
        validate_weights(-0.1, 1.1)


def test_hybrid_score_bounds_and_disabled_handling():
    disabled = compute_hybrid_score(60, 0.9, 0.7, 0.3, ml_enabled=False)
    assert disabled["status"] == "ML_UNAVAILABLE"
    assert disabled["hybrid_score"] is None

    missing = compute_hybrid_score(60, None, 0.7, 0.3, ml_enabled=True)
    assert missing["status"] == "ML_UNAVAILABLE"

    computed = compute_hybrid_score(80, 0.5, 0.7, 0.3, ml_enabled=True)
    assert computed["status"] == "COMPUTED_OBSERVATIONAL"
    assert 0 <= computed["hybrid_score"] <= 100
    assert computed["hybrid_score"] == 71  # 0.7*80 + 0.3*50 = 56 + 15 = 71


def test_deterministic_canary_assignment():
    a1 = evaluate_canary_assignment("usr_abc123", 10, canary_enabled=True, config_id=1)
    a2 = evaluate_canary_assignment("usr_abc123", 10, canary_enabled=True, config_id=1)
    assert a1 == a2

    disabled = evaluate_canary_assignment("usr_abc123", 10, canary_enabled=False, config_id=1)
    assert disabled["assigned_to_canary"] is False

    with pytest.raises(ValueError):
        evaluate_canary_assignment("usr_abc123", 25, canary_enabled=True)


def test_passive_rollback_analysis():
    assert analyze_passive_rollback(0, 0.0, 0.0, 0.0)["monitoring_status"] == "NO_DATA"
    assert analyze_passive_rollback(10, 0.5, 900.0, 0.9)["monitoring_status"] == "INSUFFICIENT_DATA"

    crit = analyze_passive_rollback(50, 0.25, 700.0, 0.50)
    assert crit["monitoring_status"] == "CRITICAL"
    assert crit["rollback_recommended"] is True
    assert len(crit["reasons"]) == 3

    ok = analyze_passive_rollback(50, 0.02, 50.0, 0.10)
    assert ok["monitoring_status"] == "HEALTHY"
    assert ok["rollback_recommended"] is False
