"""
SHOPIVO Sprint 57 — Feature-Type-Aware Selective Realignment, Gate Calibration & FP-Monitor Tests.
"""

from __future__ import annotations

import sys
from pathlib import Path

import numpy as np
import pytest

ML_ROOT = Path(__file__).resolve().parents[1]
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.models.graph.selective_realignment_calibrated import (
    BUDGET_MONITOR_STATES,
    CalibratedFPBudgetMonitor,
    CalibratedRealignmentGate,
    FeatureTypeAwareRealigner,
    classify_feature_schema,
)


def test_feature_classification_and_binary_preservation() -> None:
    rng = np.random.default_rng(42)
    # 5 columns matching ORDER_FEATURE_SCHEMA + synthetic binary test
    X_val = np.column_stack([
        rng.normal(50.0, 10.0, 200),
        rng.integers(1, 5, 200),
        rng.uniform(-1.0, 1.0, 200),
        rng.uniform(-1.0, 1.0, 200),
        rng.integers(1, 20, 200),
    ])
    manifest = classify_feature_schema(X_val)
    assert manifest[0]["transform_eligible"] is True
    assert all(not m["transform_eligible"] for m in manifest[1:])

    # Custom binary + indicator preservation
    custom_schema = [("amt", "numeric"), ("is_vip", "binary"), ("missing_flag", "indicator")]
    X_c = np.column_stack([rng.normal(100.0, 15.0, 200), rng.integers(0, 2, 200), rng.integers(0, 2, 200)])
    rl = FeatureTypeAwareRealigner(mode="numeric_only_bounded", schema=custom_schema)
    with pytest.raises(ValueError):
        rl.fit(X_c, split="test")
    rl.fit(X_c, split="val")

    X_shift = X_c.copy()
    X_shift[:, 0] += 40.0
    X_out = rl.transform(X_shift)
    assert np.array_equal(X_out[:, 1], X_shift[:, 1].astype(np.float32))
    assert np.array_equal(X_out[:, 2], X_shift[:, 2].astype(np.float32))
    assert abs(float(np.mean(X_out[:, 0])) - 100.0) < abs(float(np.mean(X_shift[:, 0])) - 100.0)

    with pytest.raises(ValueError):
        rl.transform(np.where(np.arange(200)[:, None] == 0, np.nan, X_shift))


def test_calibrated_gate_and_fp_monitor_uncertainty() -> None:
    rng = np.random.default_rng(7)
    X_val = np.column_stack([
        rng.normal(50.0, 10.0, 400),
        rng.integers(1, 5, 400),
        rng.uniform(-1.0, 1.0, 400),
        rng.uniform(-1.0, 1.0, 400),
        rng.integers(1, 20, 400),
    ])
    gate = CalibratedRealignmentGate(continuous_indices=(0,))
    with pytest.raises(ValueError):
        gate.fit_val(X_val, split="test")
    q = gate.fit_val(X_val, split="val")
    assert q["p95"] >= 0.0

    # Stationary eval -> DO_NOT_REALIGN
    X_stat = X_val.copy()
    d_stat = gate.evaluate(X_val, X_stat, 0.02, 0.03, 1.0, 0.05)
    assert d_stat["decision"] == "DO_NOT_REALIGN"
    assert d_stat == gate.evaluate(X_val, X_stat, 0.02, 0.03, 1.0, 0.05)  # deterministic

    # Shifted continuous feature -> REALIGN
    X_dr = X_val.copy()
    X_dr[:, 0] += 25.0
    d_dr = gate.evaluate(X_val, X_dr, 0.02, 0.03, 1.0, 0.05)
    assert d_dr["decision"] == "REALIGN"

    # FP-Budget Monitor calibration & uncertainty
    y_val = np.array([0] * 350 + [1] * 50)
    p_val = np.concatenate([rng.uniform(0.01, 0.25, 350), rng.uniform(0.65, 0.98, 50)])
    mon = CalibratedFPBudgetMonitor(25.0)
    with pytest.raises(ValueError):
        mon.fit_val(y_val, p_val, 0.5, split="test")
    mon.fit_val(y_val, p_val, 0.5, split="val")

    res_ok = mon.assess(0.125, 5000, 0.02, 0.02, 0.03, 0.05, 1.0)
    assert res_ok["budget_state"] == "BUDGET_STABLE"
    res_small = mon.assess(0.125, 30, 0.02, 0.02, 0.03, 0.05, 1.0)
    assert res_small["budget_state"] == "BUDGET_ABSTAIN"
    assert res_small["monitor_uncertainty"] > res_ok["monitor_uncertainty"]
    assert res_ok["budget_state"] in BUDGET_MONITOR_STATES

    with pytest.raises(ValueError):
        mon.assess(0.125, 500, 0.0, 0.0, 0.0, 0.0, test_labels=y_val)
