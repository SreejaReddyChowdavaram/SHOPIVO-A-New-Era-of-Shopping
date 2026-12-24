"""
SHOPIVO Sprint 59 — Reliability State Semantics, Baseline-Normalized FP Monitor & Sparsity Tests.
"""

from __future__ import annotations

import sys
from pathlib import Path

import numpy as np
import pytest

ML_ROOT = Path(__file__).resolve().parents[1]
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.models.graph.calibrated_reliability_states import (
    BaselineNormalizedFPMonitor,
    CalibratedReliabilityPipeline,
    evaluate_calibrated_precedence,
)


def test_baseline_normalized_fp_monitor_eliminates_stationary_false_warning() -> None:
    rng = np.random.default_rng(42)
    y_val = np.array([0] * 352 + [1] * 48)
    p_val = np.concatenate([rng.uniform(0.01, 0.25, 352), rng.uniform(0.65, 0.98, 48)])

    mon = BaselineNormalizedFPMonitor(target_budget_fp_per_1k=25.0)
    with pytest.raises(ValueError):
        mon.fit_val(y_val, p_val, 0.24, split="test")
    mon.fit_val(y_val, p_val, 0.24, val_graph_drift_samples=(0.12, 0.15, 0.17, 0.18), val_cont_psi_baseline=0.04, split="val")

    # Stationary with baseline graph_drift=0.17: raw triggers warning, normalized stays BUDGET_STABLE
    res_raw = mon.assess(0.12, 5000, 0.02, 0.17, 0.04, 0.05, 1.0, use_baseline_normalization=False)
    res_norm = mon.assess(0.12, 5000, 0.02, 0.17, 0.04, 0.05, 1.0, use_baseline_normalization=True)
    assert res_raw["budget_state"] in ("BUDGET_WARNING", "BUDGET_UNRELIABLE")
    assert res_norm["budget_state"] == "BUDGET_STABLE"
    assert res_norm["adjusted_graph_drift"] == 0.0

    # Severe drift still triggers BUDGET_UNRELIABLE even with normalization
    res_dr = mon.assess(0.12, 5000, 2.50, 0.45, 0.22, 0.50, 1.0, use_baseline_normalization=True)
    assert res_dr["budget_state"] == "BUDGET_UNRELIABLE"

    with pytest.raises(ValueError):
        mon.assess(0.12, 5000, 0.02, 0.17, 0.04, 0.05, test_labels=y_val)


def test_calibrated_pipeline_state_semantics_and_sparsity_safety() -> None:
    rng = np.random.default_rng(7)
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

    pipe = CalibratedReliabilityPipeline(target_fp_budget=25.0, avail_threshold=0.60, policy_mode="hybrid")
    pipe.fit_val(X_val, y_val, f7_val, dis_val, ids, val_graph_drift_samples=(0.12, 0.15, 0.17), split="val")

    # Stationary -> ML_RELIABLE with ~85% target coverage
    r_ok = pipe.run(X_val, f7_val, dis_val, observed_graph_drift=0.16, model_avail_ratio=1.0)
    assert r_ok["global_route"] == "ML_RELIABLE"
    assert r_ok["target_coverage"] == 0.85
    assert r_ok["fp_monitor"]["budget_state"] == "BUDGET_STABLE"

    # Severe graph sparsity (adj_graph_drift >= 0.20) -> RESEARCH_RULE_BASELINE_FALLBACK
    r_sp = pipe.run(X_val, f7_val, dis_val, observed_graph_drift=0.40, model_avail_ratio=1.0)
    assert r_sp["global_route"] == "RESEARCH_RULE_BASELINE_FALLBACK"
    assert r_sp["ml_coverage"] == 0.0

    # Mild drift -> ML_UNCERTAIN with tightened ~45% coverage
    X_dr = X_val.copy()
    X_dr[:, 0] += 10.0
    r_md = pipe.run(X_dr, f7_val, dis_val, observed_graph_drift=0.16, model_avail_ratio=1.0)
    assert r_md["global_route"] == "ML_UNCERTAIN"
    assert r_md["target_coverage"] == 0.45

    # Availability threshold < 0.60 in hybrid -> RESEARCH_RULE_BASELINE_FALLBACK
    _, _, rt_av = evaluate_calibrated_precedence(True, True, True, True, 0.0, 0.0, 0.05, 0.05, 0.40, False, avail_threshold=0.60, policy_mode="hybrid")
    assert rt_av == "RESEARCH_RULE_BASELINE_FALLBACK"
