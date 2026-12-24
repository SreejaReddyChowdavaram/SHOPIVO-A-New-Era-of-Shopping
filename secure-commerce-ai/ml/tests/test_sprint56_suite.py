"""
SHOPIVO Sprint 56 — Realignment Gates, Abstention-First Routing, FP-Budget Monitor & Extended SQLite Tests.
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
from src.models.graph.realignment_routing import (
    AbstentionFirstRouter,
    CausalRealignmentGate,
    FPBudgetReliabilityMonitor,
)


def test_causal_realignment_gate_decisions_and_guards() -> None:
    gate = CausalRealignmentGate()
    # Stationary -> DO_NOT_REALIGN
    d1 = gate.evaluate(0.05, 0.02, 0.03, 1.0, 500, 0.05, 1.0, timestamp=1.0)
    assert d1["decision"] == "DO_NOT_REALIGN"

    # Clear feature shift + healthy graph -> REALIGN
    d2 = gate.evaluate(0.85, 0.05, 0.06, 1.0, 500, 0.25, 0.95, timestamp=2.0)
    assert d2["decision"] == "REALIGN"

    # Elevated graph drift -> REALIGN_WITH_CAUTION
    d3 = gate.evaluate(0.85, 0.35, 0.10, 1.0, 500, 0.30, 0.90, timestamp=3.0)
    assert d3["decision"] == "REALIGN_WITH_CAUTION"

    # Low model availability -> ABSTAIN
    d4 = gate.evaluate(0.85, 0.10, 0.10, 0.40, 500, 0.30, 0.90, timestamp=4.0)
    assert d4["decision"] == "ABSTAIN"

    # Non-causal timestamp & test_labels rejection
    with pytest.raises(ValueError):
        gate.evaluate(0.10, 0.05, 0.05, 1.0, 100, timestamp=3.5)
    with pytest.raises(ValueError):
        gate.evaluate(0.10, 0.05, 0.05, 1.0, 100, timestamp=5.0, test_labels=np.zeros(10))


def test_abstention_first_router_and_fp_budget_monitor() -> None:
    router = AbstentionFirstRouter()
    rel = np.array([0.95, 0.85, 0.72, 0.55, 0.40])
    dis = np.array([0.02, 0.05, 0.20, 0.10, 0.25])
    rb = router.route_batch(rel, 0.70, dis, feature_drift_norm=0.1, graph_drift_norm=0.1, prevalence_uncertainty=0.1, model_avail_ratio=1.0)
    assert rb["state_counts"]["ML_RELIABLE"] >= 1
    assert rb["state_counts"]["ML_UNCERTAIN"] >= 1
    assert rb["state_counts"]["RESEARCH_RULE_BASELINE_FALLBACK"] >= 1
    assert rb["ml_coverage"] + rb["abstention_plus_fallback_rate"] == pytest.approx(1.0, abs=1e-4)

    with pytest.raises(ValueError):
        router.route_batch(rel, 0.70, dis, fraud_ring_id=np.zeros(5))

    mon = FPBudgetReliabilityMonitor()
    s_ok = mon.assess(25.0, 0.12, 0.12, 0.02, 0.02, 0.04, 0.05)
    assert s_ok["budget_state"] == "BUDGET_STABLE"
    s_bad = mon.assess(25.0, 0.12, 0.45, 0.90, 0.50, 0.20, 0.80)
    assert s_bad["budget_state"] == "BUDGET_ABSTAIN"
    with pytest.raises(ValueError):
        mon.assess(25.0, 0.12, 0.12, 0.0, 0.0, 0.04, 0.05, y_true=np.array([0, 1]))


def test_sqlite_multi_cache_wal_recovery(tmp_path: Path) -> None:
    db = tmp_path / "wal_multi.sqlite"
    c1 = EmbeddingCache(db_path=db, embedding_dim=8)
    embs = np.ones((10, 8), dtype=np.float32)
    oids = [f"o_{i}" for i in range(10)]
    c1.put_batch("order", oids, embs)

    def _w(idx: int) -> bool:
        if idx % 2 == 0:
            c1.put_batch("order", [oids[idx % 10]], embs[idx % 10 : (idx % 10) + 1])
            return True
        f, m = c1.get_batch("order", oids[:5])
        return len(f) == 5 and not m

    with ThreadPoolExecutor(max_workers=8) as pool:
        assert all(pool.map(_w, range(40)))
    c1.close()

    c2 = EmbeddingCache(db_path=db, embedding_dim=8)
    f2, m2 = c2.get_batch("order", oids)
    assert len(f2) == 10 and not m2
    c2.close()
