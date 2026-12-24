"""
SHOPIVO Sprint 55 — Prevalence Shift, Auditable Calibration, FP Budgets, Cold-Start & SQLite Concurrency Tests.
"""

from __future__ import annotations

import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import numpy as np
import pytest

ML_ROOT = Path(__file__).resolve().parents[1]
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.models.graph.embedding_cache import EmbeddingCache
from src.models.graph.prevalence_calibration import (
    AuditableThresholdCalibrator,
    estimate_prevalence_unlabeled,
    resample_for_prevalence,
    saerens_em_prevalence,
)


def test_prevalence_resampling_and_saerens_em_unlabeled() -> None:
    rng = np.random.default_rng(42)
    y = np.array([0] * 880 + [1] * 120)
    idx_25 = resample_for_prevalence(y, 0.25, total_samples=1000, seed=42)
    assert len(idx_25) == 1000
    assert abs(float(y[idx_25].mean()) - 0.25) <= 0.005

    # Saerens EM should move upward when evaluation positives double
    p_cal = np.concatenate([rng.uniform(0.01, 0.15, 750), rng.uniform(0.75, 0.98, 250)])
    pi_em, post = saerens_em_prevalence(p_cal, pi_val=0.12)
    assert pi_em > 0.20
    assert post.shape == (1000,) and np.isfinite(post).all()

    est = estimate_prevalence_unlabeled(p_cal, pi_val=0.12, feature_drift_norm=0.0, disagreement_mean=0.02, avail_ratio=1.0)
    assert est["saerens_em"] > est["val_baseline"]
    # High drift/uncertainty damps conservative estimate back toward pi_val
    est_unc = estimate_prevalence_unlabeled(p_cal, pi_val=0.12, feature_drift_norm=1.0, disagreement_mean=0.25, avail_ratio=0.5)
    assert est_unc["uncertainty"] > 0.8
    assert abs(est_unc["conservative_bounded"] - 0.12) < abs(est["conservative_bounded"] - 0.12)


def test_auditable_calibrator_strict_guards_and_fp_budgets() -> None:
    rng = np.random.default_rng(7)
    y_val = np.array([0] * 440 + [1] * 60)
    p_val = np.concatenate([rng.uniform(0.01, 0.30, 440), rng.uniform(0.55, 0.95, 60)])
    ids = [f"o_{i}" for i in range(500)]
    ts = np.arange(500, dtype=float)

    cal = AuditableThresholdCalibrator()
    with pytest.raises(ValueError):
        cal.fit(y_val, p_val, split="test")
    with pytest.raises(ValueError):
        cal.fit(y_val, p_val, split="val", fraud_ring_id=np.zeros(500))
    with pytest.raises(ValueError):
        cal.fit(y_val, p_val, split="val", sample_ids=["dup"] * 500)
    with pytest.raises(ValueError):
        cal.fit(y_val, p_val, split="val", timestamps=ts[::-1], require_chronological=True)
    with pytest.raises(ValueError):
        cal.fit(y_val, np.where(np.arange(500) == 0, np.nan, p_val), split="val")

    ths = cal.fit(y_val, p_val, split="val", timestamps=ts, sample_ids=ids, require_chronological=True)
    assert "prevalence_aware_bayes_em" in ths
    assert "conservative_fallback" in ths

    with pytest.raises(ValueError):
        cal.predict_calibrated(p_val, test_labels=y_val)

    ev = cal.evaluate_all_strategies(y_val, p_val)
    assert "budget_1" in ev["fp_budgets"] and "budget_100" in ev["fp_budgets"]


def test_sqlite_embedding_cache_concurrent_stress(tmp_path: Path) -> None:
    db_path = tmp_path / "concurrent_cache.sqlite"
    cache = EmbeddingCache(db_path=db_path, embedding_dim=16)
    rng = np.random.default_rng(99)
    embs = rng.normal(size=(30, 16)).astype(np.float32)
    oids = [f"ord_{i:03d}" for i in range(30)]
    cache.put_batch("order", oids[:15], embs[:15])

    def _worker(i: int) -> bool:
        if i % 2 == 0:
            idx = 15 + (i % 15)
            cache.put_batch("order", [oids[idx]], embs[idx : idx + 1])
            return True
        found, miss = cache.get_batch("order", oids[:10])
        return len(found) == 10 and not miss and all(np.allclose(found[oids[j]], embs[j]) for j in range(10))

    with ThreadPoolExecutor(max_workers=8) as pool:
        results = list(pool.map(_worker, range(80)))

    assert all(results)
    cache.close()
