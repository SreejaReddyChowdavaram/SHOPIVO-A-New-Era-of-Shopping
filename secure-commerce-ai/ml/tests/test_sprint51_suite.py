"""
SHOPIVO Sprint 51 — Standardized Outputs, Ensemble Fusion, Reliability & Abstention Tests.
"""

from __future__ import annotations

import sys
from pathlib import Path

import numpy as np
import pytest

ML_ROOT = Path(__file__).resolve().parents[1]
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.models.graph.ensemble_fusion import (
    OfflineEnsembleFusion,
    ResearchReliabilityPolicy,
    StandardizedModelOutput,
    align_model_outputs,
    compute_pairwise_disagreement,
)


def _make_outputs(split: str = "val", seed: int = 42) -> tuple[list[StandardizedModelOutput], np.ndarray]:
    rng = np.random.default_rng(seed)
    n = 120
    oids = [f"ord_{i:04d}" for i in range(n)]
    y = rng.integers(0, 2, size=n)
    p1 = np.clip(y * 0.6 + rng.uniform(0.05, 0.35, n), 0.01, 0.99)
    p2 = np.clip(y * 0.5 + rng.uniform(0.10, 0.40, n), 0.01, 0.99)
    p3 = np.clip(y * 0.55 + rng.uniform(0.05, 0.35, n), 0.01, 0.99)
    outs = [
        StandardizedModelOutput("lightgbm", "v1", split, oids, p1),
        StandardizedModelOutput("hgt_emb_lightgbm", "v1", split, list(reversed(oids)), p2[::-1].copy()),
        StandardizedModelOutput("graphsage_emb_lightgbm", "v1", split, oids, p3),
    ]
    return outs, y


def test_alignment_id_mismatch_duplicates_and_invalid_probs() -> None:
    outs, _ = _make_outputs("val")
    ref_ids, aligned = align_model_outputs(outs)
    assert ref_ids == outs[0].order_ids
    # Reordered hgt_emb_lightgbm must align back to ord_0000..ord_0119
    assert aligned["hgt_emb_lightgbm"].order_ids == ref_ids

    # Duplicate IDs rejected
    dup = StandardizedModelOutput("bad", "v1", "val", ["ord_0000", "ord_0000"], np.array([0.1, 0.2]))
    with pytest.raises(ValueError):
        align_model_outputs([dup])

    # Empty inputs rejected
    with pytest.raises(ValueError):
        align_model_outputs([])

    # Invalid probability (> 1.0 or NaN) rejected
    bad_p = StandardizedModelOutput("bad_p", "v1", "val", ["ord_0000"], np.array([1.5]))
    with pytest.raises(ValueError):
        align_model_outputs([bad_p])

    # ID mismatch rejected
    mism = StandardizedModelOutput("mism", "v1", "val", ["ord_9999"] + ref_ids[1:], outs[0].probabilities)
    with pytest.raises(ValueError):
        align_model_outputs([outs[0], mism])


def test_fusion_leakage_partial_models_and_abstention() -> None:
    val_outs, y_val = _make_outputs("val", seed=42)
    test_outs, _ = _make_outputs("test", seed=99)

    # Test-split fit must be refused
    with pytest.raises(ValueError):
        OfflineEnsembleFusion().fit(test_outs, y_val)

    fus = OfflineEnsembleFusion()
    fit_info = fus.fit(val_outs, y_val)
    assert fit_info["fitted_on"] == "val"

    # Deterministic fusion
    res1 = fus.predict_all_strategies(test_outs)
    res2 = fus.predict_all_strategies(test_outs)
    for k in res1:
        assert np.allclose(res1[k], res2[k])

    # Partial model availability (missing hgt_emb_lightgbm)
    partial_outs = [test_outs[0], StandardizedModelOutput("hgt_emb_lightgbm", "v1", "test", test_outs[0].order_ids, test_outs[0].probabilities, available=False), test_outs[2]]
    res_part = fus.predict_all_strategies(partial_outs)
    assert len(res_part["F7_reliability_weighted"]) == len(test_outs[0].order_ids)

    # Disagreement & Abstention
    _, al = align_model_outputs(test_outs)
    dis = compute_pairwise_disagreement(al)
    pol = ResearchReliabilityPolicy()
    ab = pol.evaluate(res1["F7_reliability_weighted"], dis["per_order_std"], drift_level="CRITICAL", abstain_std_threshold=0.05)
    assert 0.0 <= ab["coverage"] <= 1.0
    assert abs((ab["coverage"] + ab["abstention_rate"]) - 1.0) < 1e-6
