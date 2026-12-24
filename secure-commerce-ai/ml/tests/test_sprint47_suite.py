"""
SHOPIVO Sprint 47 — Streaming Graph, Cache Invalidation & Inductive Cold-Start Tests.
"""

from __future__ import annotations

import sys
from pathlib import Path

import pytest
import torch

ML_ROOT = Path(__file__).resolve().parents[1]
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.data.hin_dataset_generator import generate_synthetic_hin_dataset
from src.graph.hin_builder import build_hin_graph, load_hin_tables
from src.graph.streaming_graph_simulator import (
    StreamingGraphSimulator,
    apply_events_to_graph,
    run_cache_failure_recovery_suite,
    verify_streaming_equivalence,
)
from src.models.graph.graph_model_utils import get_input_dims
from src.models.graph.hgt_fraud_model import HGTFraudClassifier
from src.training.sprint47_inductive_cold_start import run_sprint47_cold_start_suite
from src.training.sprint47_streaming_benchmarks import run_streaming_cache_latency_benchmark


def _mini_ds(tmp_path: Path) -> tuple[Path, str]:
    ds_dir = tmp_path / "mini_s47"
    meta = generate_synthetic_hin_dataset(
        output_dir=ds_dir,
        seed=42,
        num_normal_users=60,
        num_normal_sellers=12,
        num_products=40,
        num_normal_orders_per_split=80,
        num_fraud_rings_per_split=2,
        realistic_ambiguity=True,
        overwrite=True,
    )
    return ds_dir, meta["dataset_hash"]


def test_streaming_simulator_replay_dedup_and_equivalence(tmp_path: Path) -> None:
    ds_dir, _ = _mini_ds(tmp_path)
    tables = load_hin_tables(ds_dir)
    g, _ = build_hin_graph(tables, cutoff_ts=None)
    in_dims = get_input_dims(g)
    hgt = HGTFraudClassifier(g.metadata(), in_dims, hidden_channels=16, num_heads=2, num_layers=2).eval()
    with torch.no_grad():
        _ = hgt(g.x_dict, g.edge_index_dict)

    sim1 = StreamingGraphSimulator(g, seed=42)
    sim2 = StreamingGraphSimulator(g, seed=42)
    evs1 = sim1.generate_events(12, mode="mixed", include_duplicates=True, shuffle_order=True)
    evs2 = sim2.generate_events(12, mode="mixed", include_duplicates=True, shuffle_order=True)
    assert [e.event_id for e in evs1] == [e.event_id for e in evs2]

    _, _, st = apply_events_to_graph(g, evs1)
    assert st["applied"] == 12
    assert st["duplicates_skipped"] == 1

    eq_k2 = verify_streaming_equivalence(hgt, g, evs1, num_hops=2)
    assert eq_k2["max_abs_error"] < 1e-4
    assert eq_k2["correctness_status"] == "EXACT_MATCH"


def test_cache_failure_recovery_f1_to_f10(tmp_path: Path) -> None:
    ds_dir, _ = _mini_ds(tmp_path)
    tables = load_hin_tables(ds_dir)
    g, _ = build_hin_graph(tables, cutoff_ts=None)
    hgt = HGTFraudClassifier(g.metadata(), get_input_dims(g), hidden_channels=16, num_heads=2, num_layers=2).eval()
    with torch.no_grad():
        _ = hgt(g.x_dict, g.edge_index_dict)

    res = run_cache_failure_recovery_suite(str(tmp_path), hgt, g)
    assert res["all_passed"] is True


def test_inductive_merchant_product_combined_and_latency(tmp_path: Path) -> None:
    ds_dir, ds_hash = _mini_ds(tmp_path)
    cs = run_sprint47_cold_start_suite(ds_dir, ds_hash, seeds=(42,))
    assert cs["merchant_cold_start"]["status"] == "VALID"
    assert cs["product_cold_start"]["status"] == "VALID"
    assert cs["combined_cold_start"]["status"] == "VALID"

    tables = load_hin_tables(ds_dir)
    g, maps = build_hin_graph(tables, cutoff_ts=None)
    hgt = HGTFraudClassifier(g.metadata(), get_input_dims(g), hidden_channels=48, num_heads=2, num_layers=2).eval()
    with torch.no_grad():
        _ = hgt(g.x_dict, g.edge_index_dict)
    rows = run_streaming_cache_latency_benchmark(
        hgt, g, maps["order"], tmp_path / "lat.sqlite", batch_sizes=(1, 8), repeats=3, seed=42
    )
    assert len(rows) == 6
