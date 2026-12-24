"""
SHOPIVO Sprint 53 — Comprehensive Unit, Causality, Leakage & Selective Coverage Tests.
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
    POLICY_NAMES,
    CausalAdaptiveCoverageController,
    compute_policy_reliability,
    compute_sprint53_selective_metrics,
    fit_disagreement_scale,
)


def test_policies_a_to_f_stability_guards_and_determinism() -> None:
    rng = np.random.default_rng(42)
    p = rng.uniform(0.01, 0.99, 150)
    d = rng.uniform(0.0, 0.40, 150)
    d_scale = fit_disagreement_scale(d, split="val")
    assert d_scale >= 0.15

    for pol in POLICY_NAMES:
        s1 = compute_policy_reliability(pol, p, d, 5, 5, 0.2, 0.1, d_scale, 0.8, 4)
        s2 = compute_policy_reliability(pol, p, d, 5, 5, 0.2, 0.1, d_scale, 0.8, 4)
        assert s1.shape == (150,)
        assert np.isfinite(s1).all()
        assert np.all((s1 >= 0.0) & (s1 <= 1.0))
        assert np.array_equal(s1, s2)

    # Single-order & extreme-score tests
    single = compute_policy_reliability("policy_b_disagreement_only", np.array([0.5]), np.array([0.0]))
    assert single.shape == (1,) and single[0] == 1.0
    extreme = compute_policy_reliability("policy_e_availability_aware", np.array([0.0, 1.0]), np.array([0.0, 1.0]), available_models=1, total_models=5, graph_models_available=0, graph_edge_density_ratio=0.0)
    assert np.isfinite(extreme).all() and np.all(extreme > 0.5)

    # Empty, NaN, Inf, mismatch, forbidden label guards
    with pytest.raises(ValueError):
        compute_policy_reliability("policy_b_disagreement_only", np.array([]), np.array([]))
    with pytest.raises(ValueError):
        compute_policy_reliability("policy_b_disagreement_only", np.array([np.nan]), np.array([0.1]))
    with pytest.raises(ValueError):
        compute_policy_reliability("policy_b_disagreement_only", np.array([np.inf]), np.array([0.1]))
    with pytest.raises(ValueError):
        compute_policy_reliability("policy_b_disagreement_only", np.array([0.5, 0.6]), np.array([0.1]))
    with pytest.raises(ValueError):
        compute_policy_reliability("policy_b_disagreement_only", np.array([0.5]), np.array([0.1]), fraud_labels=np.array([1]))
    with pytest.raises(ValueError):
        fit_disagreement_scale(d, split="test")


def test_causal_adaptive_controller_modes_rate_limit_and_leakage_rejection() -> None:
    rng = np.random.default_rng(7)
    val_scores = rng.uniform(0.65, 0.95, 300)
    # Chronological stream: 300 stable -> 300 shifted lower -> 300 recovered
    s_stream = np.concatenate([
        rng.uniform(0.65, 0.95, 300),
        rng.uniform(0.35, 0.65, 300),
        rng.uniform(0.65, 0.95, 300),
    ])
    ts = np.arange(900, dtype=float)

    with pytest.raises(ValueError):
        CausalAdaptiveCoverageController(0.80).fit_val(val_scores, split="test")

    for mode in ("fixed_val", "rolling_quantile", "ew_quantile"):
        ctrl = CausalAdaptiveCoverageController(
            0.80, mode=mode, window_size=150, ew_alpha=0.02, warmup_min_samples=50, adaptation_delay=5, rate_limit=0.04, update_stride=10
        )
        ctrl.fit_val(val_scores, split="val")
        res = ctrl.apply_causal_stream(s_stream, timestamps=ts)
        assert res["covered_count"] + res["abstained_count"] == 900
        assert res["max_causal_obs_idx"] <= 900 - 5
        if mode != "fixed_val":
            # Verify rate limit respected between consecutive threshold steps
            diffs = np.abs(np.diff(res["thresholds"]))
            assert np.all(diffs <= 0.04 + 1e-9)
            # Adaptive modes should recover coverage in shifted+recovery phases better than fixed_val
            assert res["actual_coverage"] > 0.65

    # Rejects non-chronological timestamps and forbidden test labels
    ctrl_r = CausalAdaptiveCoverageController(0.80, mode="rolling_quantile")
    ctrl_r.fit_val(val_scores, split="val")
    with pytest.raises(ValueError):
        ctrl_r.apply_causal_stream(s_stream[:10], timestamps=np.array([0, 1, 2, 1, 3, 4, 5, 6, 7, 8], dtype=float))
    with pytest.raises(ValueError):
        ctrl_r.apply_causal_stream(s_stream[:10], test_labels=np.zeros(10))


def test_fraud_retention_and_selective_metrics_audit() -> None:
    rng = np.random.default_rng(99)
    y = np.array([0] * 80 + [1] * 20)
    p = np.concatenate([rng.uniform(0.05, 0.35, 80), rng.uniform(0.55, 0.95, 20)])
    d = rng.uniform(0.01, 0.20, 100)
    cov = np.ones(100, dtype=bool)
    cov[:10] = False
    cov[-2:] = False

    sel = compute_sprint53_selective_metrics(y, p, cov, disagreement_std=d, threshold=0.5)
    assert sel["all_orders"]["sample_count"] == 100
    assert sel["retained_orders"]["sample_count"] == 88
    assert sel["abstained_orders"]["sample_count"] == 12
    assert sel["fraud_retention_rate"] == pytest.approx(18 / 20, abs=1e-4)
    assert sel["normal_retention_rate"] == pytest.approx(70 / 80, abs=1e-4)
    assert "fp_per_1000" in sel["retained_orders"]
    assert len(sel["coverage_by_risk_decile"]) == 10
    assert len(sel["coverage_by_disagreement_decile"]) == 10
