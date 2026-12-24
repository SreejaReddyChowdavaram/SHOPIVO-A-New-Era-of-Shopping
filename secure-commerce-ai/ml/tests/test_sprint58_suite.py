"""
SHOPIVO Sprint 58 — End-to-End 12-Stage Reliability Pipeline, Precedence Policy & FP Monitor Tests.
"""

from __future__ import annotations

import sys
from pathlib import Path

import numpy as np
import pytest

ML_ROOT = Path(__file__).resolve().parents[1]
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.models.graph.reliability_pipeline import (
    EmpiricalCalibratedFPMonitor,
    OfflineReliabilityPipeline,
    evaluate_precedence_policy,
)


def test_precedence_policy_determinism_and_order() -> None:
    # 1. Data integrity overrides everything
    lvl, rc, rt = evaluate_precedence_policy(False, True, True, 0.0, True, 0.01, 0.01, 0.0, 1.0, False)
    assert lvl == "1_DATA_INTEGRITY_FAILURE" and rt == "RESEARCH_RULE_BASELINE_FALLBACK"

    # 2. Schema mismatch overrides missing inputs & calibration
    lvl2, _, rt2 = evaluate_precedence_policy(True, False, False, 0.0, False, 0.01, 0.01, 0.0, 1.0, False)
    assert lvl2 == "2_INVALID_FEATURE_SCHEMA" and rt2 == "RESEARCH_RULE_BASELINE_FALLBACK"

    # 3. Severe graph drift -> fallback
    lvl4, _, rt4 = evaluate_precedence_policy(True, True, True, 0.75, True, 0.01, 0.01, 0.0, 1.0, False)
    assert lvl4 == "4_SEVERE_GRAPH_DEGRADATION" and rt4 == "RESEARCH_RULE_BASELINE_FALLBACK"

    # 4. Normal inference -> ML_RELIABLE
    lvl11, _, rt11 = evaluate_precedence_policy(True, True, True, 0.05, True, 0.05, 0.10, 0.05, 1.0, False)
    assert lvl11 == "11_NORMAL_RESEARCH_INFERENCE" and rt11 == "ML_RELIABLE"


def test_end_to_end_12_stage_pipeline_and_failure_modes() -> None:
    rng = np.random.default_rng(42)
    n = 400
    X_val = np.column_stack([
        rng.normal(50.0, 10.0, n),
        rng.integers(1, 5, n),
        rng.uniform(-1.0, 1.0, n),
        rng.uniform(-1.0, 1.0, n),
        rng.integers(1, 20, n),
    ])
    y_val = np.array([0] * 352 + [1] * 48)
    f7_val = np.concatenate([rng.uniform(0.01, 0.25, 352), rng.uniform(0.65, 0.98, 48)])
    dis_val = rng.uniform(0.01, 0.08, n)
    ids = [f"v_{i}" for i in range(n)]

    pipe = OfflineReliabilityPipeline(target_coverage=0.80, target_fp_budget=25.0)
    with pytest.raises(ValueError):
        pipe.fit_val(X_val, y_val, f7_val, dis_val, ids, split="test")
    pipe.fit_val(X_val, y_val, f7_val, dis_val, ids, split="val")

    # Stationary nominal run -> BUDGET_STABLE and 12 auditable stages
    res_ok = pipe.run(X_val, f7_val, dis_val, graph_drift_score=0.02, model_avail_ratio=1.0, run_id="t_ok")
    assert len(res_ok["stages"]) == 12
    assert res_ok["global_route"] == "ML_RELIABLE"
    assert res_ok["fp_monitor"]["budget_state"] == "BUDGET_STABLE"
    assert res_ok["ml_coverage"] > 0.70

    # NaN corruption -> 1_DATA_INTEGRITY_FAILURE -> RESEARCH_RULE_BASELINE_FALLBACK
    X_nan = X_val.copy()
    X_nan[0, 0] = np.nan
    res_nan = pipe.run(X_nan, f7_val, dis_val, run_id="t_nan")
    assert res_nan["precedence_level"] == "1_DATA_INTEGRITY_FAILURE"
    assert res_nan["global_route"] == "RESEARCH_RULE_BASELINE_FALLBACK"
    assert res_nan["ml_coverage"] == 0.0

    # Cache failure -> 3_MISSING_CRITICAL_INPUTS -> RESEARCH_RULE_BASELINE_FALLBACK
    res_cache = pipe.run(X_val, f7_val, dis_val, cache_ok=False, run_id="t_cache")
    assert res_cache["precedence_level"] == "3_MISSING_CRITICAL_INPUTS"
    assert res_cache["global_route"] == "RESEARCH_RULE_BASELINE_FALLBACK"

    # Invalid calibration -> 5_INVALID_CALIBRATION -> RESEARCH_RULE_BASELINE_FALLBACK
    res_cal = pipe.run(X_val, f7_val, dis_val, calibration_valid=False, run_id="t_cal")
    assert res_cal["precedence_level"] == "5_INVALID_CALIBRATION"
    assert res_cal["global_route"] == "RESEARCH_RULE_BASELINE_FALLBACK"

    # Leakage guard
    with pytest.raises(ValueError):
        pipe.run(X_val, f7_val, dis_val, test_labels=y_val)
