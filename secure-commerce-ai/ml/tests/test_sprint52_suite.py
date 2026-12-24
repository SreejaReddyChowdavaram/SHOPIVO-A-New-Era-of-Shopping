"""
SHOPIVO Sprint 52 — Coverage-Constrained Abstention & Selective Performance Tests.
"""

from __future__ import annotations

import sys
from pathlib import Path

import numpy as np
import pytest

ML_ROOT = Path(__file__).resolve().parents[1]
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.models.graph.coverage_abstention import (
    CoverageConstrainedAbstention,
    compute_reliability_scores,
    evaluate_selective_performance,
)


def test_reliability_scores_and_validation_quantile_abstention() -> None:
    rng = np.random.default_rng(42)
    p_val = rng.uniform(0.05, 0.95, 200)
    d_val = rng.uniform(0.0, 0.30, 200)
    scores_val = compute_reliability_scores(p_val, d_val, 5, 5, strategy="multi_signal")
    assert scores_val.shape == (200,)
    assert np.all((scores_val >= 0.0) & (scores_val <= 1.0))

    # Empty / NaN guards
    with pytest.raises(ValueError):
        compute_reliability_scores(np.array([]), np.array([]))
    with pytest.raises(ValueError):
        compute_reliability_scores(np.array([np.nan]), np.array([0.1]))

    # Refuses test-split fit
    with pytest.raises(ValueError):
        CoverageConstrainedAbstention(0.80).fit(scores_val, split="test")

    for target in (0.70, 0.80, 0.90, 0.95):
        pol = CoverageConstrainedAbstention(target_coverage=target)
        pol.fit(scores_val, split="val")
        res = pol.apply(scores_val)
        assert abs(res["actual_coverage"] - target) <= 0.02
        assert res["covered_count"] + res["abstained_count"] == 200

        # Deterministic application
        res2 = pol.apply(scores_val)
        assert np.array_equal(res["covered_mask"], res2["covered_mask"])


def test_selective_performance_and_edge_cases() -> None:
    rng = np.random.default_rng(7)
    y = rng.integers(0, 2, size=100)
    p = np.clip(y * 0.7 + rng.uniform(0.05, 0.25, 100), 0.01, 0.99)
    cov = np.zeros(100, dtype=bool)
    cov[:80] = True
    sel = evaluate_selective_performance(y, p, cov, threshold=0.5)
    assert sel["covered_count"] == 80
    assert sel["abstained_count"] == 20
    assert "pr_auc" in sel["covered"]
    assert "ece" in sel["covered"]
