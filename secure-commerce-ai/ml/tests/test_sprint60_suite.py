"""
SHOPIVO Sprint 60 — Baseline-Normalized Disagreement, Graph-Health & State Transition Tests.
"""

from __future__ import annotations

import sys
from pathlib import Path

import numpy as np
import pytest

ML_ROOT = Path(__file__).resolve().parents[1]
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.models.graph.sprint60_calibration import (
    DISAGREEMENT_POLICIES,
    DisagreementCalibrator,
    GraphHealthCalibrator,
    StateTransitionStabilizer,
)


def test_disagreement_calibrator_7_policies_and_leakage_guards() -> None:
    rng = np.random.default_rng(42)
    dis_val = rng.uniform(0.10, 0.22, 300)
    probs_val = {"m1": rng.uniform(0.1, 0.9, 300), "m2": rng.uniform(0.1, 0.9, 300)}

    dc = DisagreementCalibrator()
    with pytest.raises(ValueError):
        dc.fit_val(dis_val, split="test")
    info = dc.fit_val(dis_val, model_probs_val=probs_val, split="val")
    assert 0.14 <= info["baseline_stats"]["mean"] <= 0.18

    # Stationary evaluation ~0.16: raw_absolute flags uncertain, baseline_subtracted does NOT
    dis_stat = rng.uniform(0.10, 0.22, 300)
    f7_stat = rng.uniform(0.05, 0.95, 300)
    r_raw = dc.evaluate_policy("raw_absolute", dis_stat, f7_stat)
    r_sub = dc.evaluate_policy("baseline_subtracted", dis_stat, f7_stat)
    assert r_raw["flag_uncertain"] is True
    assert r_sub["flag_uncertain"] is False

    # Shifted evaluation ~0.26: baseline_subtracted flags uncertain/severe
    r_dr = dc.evaluate_policy("baseline_subtracted", dis_stat + 0.11, f7_stat)
    assert r_dr["flag_uncertain"] is True

    for pol in DISAGREEMENT_POLICIES:
        res = dc.evaluate_policy(pol, dis_stat, f7_stat, model_avail_ratio=1.0, graph_health_risk=0.0)
        assert np.isfinite(res["policy_score"])

    with pytest.raises(ValueError):
        dc.fit_val(np.array([np.nan, 0.1]), split="val")
    with pytest.raises(ValueError):
        dc.evaluate_policy("baseline_subtracted", dis_stat, test_labels=np.zeros(300))


def test_graph_health_calibrator_not_masked_by_baseline_subtraction() -> None:
    ghc = GraphHealthCalibrator()
    with pytest.raises(ValueError):
        ghc.fit_val(split="test")
    ghc.fit_val(val_raw_gd_samples=(0.12, 0.15, 0.17, 0.18), val_edge_density=1.0, split="val")

    # Stationary -> GRAPH_HEALTHY
    h_ok = ghc.assess(raw_graph_drift=0.17, edge_retention_ratio=1.0, isolated_node_ratio=0.0, degree_drift=0.02)
    assert h_ok["graph_health_state"] == "GRAPH_HEALTHY"

    # 40% edge loss even when adj_gd == 0.0 -> GRAPH_DEGRADED (never masked as healthy!)
    h_40 = ghc.assess(raw_graph_drift=0.17, edge_retention_ratio=0.60, isolated_node_ratio=0.10, degree_drift=0.25)
    assert h_40["adjusted_graph_drift"] == 0.0
    assert h_40["graph_health_state"] == "GRAPH_DEGRADED"

    # 70% edge loss -> GRAPH_SEVERE
    h_70 = ghc.assess(raw_graph_drift=0.65, edge_retention_ratio=0.30, isolated_node_ratio=0.40, degree_drift=0.60)
    assert h_70["graph_health_state"] == "GRAPH_SEVERE"


def test_state_transition_stabilizer_reduces_oscillation() -> None:
    osc = [0.10, 0.48, 0.40, 0.50, 0.38, 0.49, 0.42, 0.10]
    raw = StateTransitionStabilizer("raw").simulate(osc)
    hys = StateTransitionStabilizer("hysteresis").simulate(osc)
    dwell = StateTransitionStabilizer("min_dwell", min_dwell=2).simulate(osc)
    ew = StateTransitionStabilizer("ewma", ewma_alpha=0.4).simulate(osc)
    assert hys["transitions"] < raw["transitions"]
    assert dwell["transitions"] < raw["transitions"]
    assert ew["transitions"] <= raw["transitions"]
