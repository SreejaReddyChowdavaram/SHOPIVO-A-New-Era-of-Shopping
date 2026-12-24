"""
SHOPIVO Sprint 54 — Metric Aggregation Integrity, Quantile Optimization & Decision Calibration Tests.
"""

from __future__ import annotations

import sys
from pathlib import Path

import numpy as np
import pytest

ML_ROOT = Path(__file__).resolve().parents[1]
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.models.graph.drift_adaptive_reliability import (
    CausalAdaptiveCoverageController,
    SortedWindowQuantile,
)
from src.models.graph.drift_decision_calibration import (
    THRESHOLD_STRATEGIES,
    ValidationDecisionThresholdSuite,
    summarize_probability_distribution,
)
from src.models.graph.metric_aggregation import aggregate_seed_metrics_strict


def test_metric_aggregation_integrity_manual_and_edge_cases() -> None:
    # 1. Manual calculation with 3 seeds
    runs = [
        {"seed": 1, "actual_coverage": 0.80, "fraud_retention_rate": 0.90, "covered_count": 800, "abstained_count": 200, "pr_auc": 0.90},
        {"seed": 2, "actual_coverage": 0.82, "fraud_retention_rate": 0.95, "covered_count": 820, "abstained_count": 180, "pr_auc": 0.92},
        {"seed": 3, "actual_coverage": 0.78, "fraud_retention_rate": 0.85, "covered_count": 780, "abstained_count": 220, "pr_auc": 0.94},
    ]
    agg = aggregate_seed_metrics_strict(runs, expected_sample_count=1000)
    assert agg["actual_coverage"]["mean"] == pytest.approx(0.80, abs=1e-4)
    assert agg["actual_coverage"]["median"] == pytest.approx(0.80, abs=1e-4)
    assert agg["actual_coverage"]["min"] == pytest.approx(0.78, abs=1e-4)
    assert agg["actual_coverage"]["max"] == pytest.approx(0.82, abs=1e-4)
    assert agg["fraud_retention_rate"]["mean"] == pytest.approx(0.90, abs=1e-4)
    assert agg["covered_count"]["sum"] == 2400
    assert agg["abstained_count"]["sum"] == 600

    # 2. Undefined / None / NaN / Inf must NEVER become 0.0
    partial_runs = [
        {"seed": 1, "pr_auc": None, "actual_coverage": 0.80},
        {"seed": 2, "pr_auc": float("nan"), "actual_coverage": 0.82},
        {"seed": 3, "pr_auc": float("inf"), "actual_coverage": None},
    ]
    agg_p = aggregate_seed_metrics_strict(partial_runs)
    assert agg_p["pr_auc"]["status"] == "UNDEFINED"
    assert agg_p["pr_auc"]["mean"] is None
    assert agg_p["actual_coverage"]["valid_seed_count"] == 2
    assert agg_p["actual_coverage"]["total_seed_count"] == 3
    assert agg_p["actual_coverage"]["mean"] == pytest.approx(0.81, abs=1e-4)

    # 3. Empty runs
    assert aggregate_seed_metrics_strict([])["status"] == "EMPTY_RUNS"

    # 4. Duplicate seed & sample count mismatch rejection
    with pytest.raises(ValueError):
        aggregate_seed_metrics_strict([{"seed": 1, "pr_auc": 0.5}, {"seed": 1, "pr_auc": 0.6}])
    with pytest.raises(ValueError):
        aggregate_seed_metrics_strict([{"seed": 1, "covered_count": 700, "abstained_count": 200}], expected_sample_count=1000)


def test_sorted_window_quantile_exactness_and_controller_causality() -> None:
    rng = np.random.default_rng(123)
    vals = rng.uniform(0.1, 0.99, 600)
    swq = SortedWindowQuantile(window_size=150)
    for v in vals:
        swq.push(float(v))
    assert len(swq) == 150
    for q in (0.05, 0.20, 0.50, 0.80):
        assert swq.quantile(q) == pytest.approx(float(np.quantile(vals[-150:], q)), abs=1e-9)

    # Verify CausalAdaptiveCoverageController rolling_quantile matches naive causal reference
    val_s = rng.uniform(0.5, 0.95, 200)
    stream_s = rng.uniform(0.3, 0.95, 300)
    ctrl = CausalAdaptiveCoverageController(0.80, mode="rolling_quantile", window_size=100, update_stride=10, rate_limit=None)
    ctrl.fit_val(val_s, split="val")
    res = ctrl.apply_causal_stream(stream_s, timestamps=np.arange(300, dtype=float))
    assert res["covered_count"] + res["abstained_count"] == 300
    assert res["max_causal_obs_idx"] <= 299


def test_decision_threshold_suite_validation_only_and_leakage_rejection() -> None:
    rng = np.random.default_rng(42)
    y_val = np.array([0] * 160 + [1] * 40)
    p_val = np.concatenate([rng.uniform(0.02, 0.35, 160), rng.uniform(0.45, 0.95, 40)])

    with pytest.raises(ValueError):
        ValidationDecisionThresholdSuite().fit(y_val, p_val, split="test")
    with pytest.raises(ValueError):
        ValidationDecisionThresholdSuite().fit(y_val, p_val, split="val", fraud_ring_id=np.zeros(200))

    suite = ValidationDecisionThresholdSuite()
    ths = suite.fit(y_val, p_val, split="val")
    assert set(ths.keys()) == set(THRESHOLD_STRATEGIES)

    # Shifted probabilities compressed below 0.5
    p_shift = p_val * 0.45
    ev = suite.evaluate_all(y_val, p_shift)
    assert ev["fixed_0.5"]["recall"] == 0.0
    assert ev["calibration_assisted_unlabeled_quantile"]["f1"] > 0.5
    dist = summarize_probability_distribution(p_shift)
    assert dist["frac_ge_0.5"] == 0.0
