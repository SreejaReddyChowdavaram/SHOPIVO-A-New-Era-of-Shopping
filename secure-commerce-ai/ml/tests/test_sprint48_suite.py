"""
SHOPIVO Sprint 48 — Adaptive Recomputation, Robustness & Fraud-Ring Generalization Tests.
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
from src.evaluation.graph_robustness_sprint48 import (
    run_12_robustness_scenarios,
    run_fraud_ring_generalization,
)
from src.graph.hin_builder import build_hin_graph, load_hin_tables
from src.models.graph.adaptive_recompute import (
    AdaptiveRecomputeSelector,
    evaluate_thresholds_and_policies,
    measure_workload_strategies,
)
from src.models.graph.graph_model_utils import get_input_dims
from src.models.graph.hgt_fraud_model import HGTFraudClassifier
from src.training.sprint48_benchmarks import run_adaptive_cache_performance_benchmark


def _mini_ds(tmp_path: Path) -> tuple[Path, str]:
    ds_dir = tmp_path / "mini_s48"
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


def test_adaptive_recompute_selector_policies_and_regret(tmp_path: Path) -> None:
    sel = AdaptiveRecomputeSelector("Policy_7_hybrid_adaptive", threshold=0.25, full_graph_ms=100.0)
    assert sel.select({"cache_valid": False})["selected_strategy"] == "safe_rebuild"
    assert sel.select({"cache_valid": True, "impacted_order_ratio": 0.05, "burst_size": 5, "impacted_orders": 10})["selected_strategy"] == "incremental"
    assert sel.select({"cache_valid": True, "impacted_order_ratio": 0.10, "burst_size": 30, "impacted_orders": 80})["selected_strategy"] == "batched_incremental"
    assert sel.select({"cache_valid": True, "impacted_order_ratio": 0.35, "burst_size": 200, "impacted_orders": 500})["selected_strategy"] == "full_recompute"

    ds_dir, _ = _mini_ds(tmp_path)
    tables = load_hin_tables(ds_dir)
    g, _ = build_hin_graph(tables, cutoff_ts=None)
    hgt = HGTFraudClassifier(g.metadata(), get_input_dims(g), hidden_channels=16, num_heads=2, num_layers=2).eval()
    with torch.no_grad():
        _ = hgt(g.x_dict, g.edge_index_dict)

    wl = measure_workload_strategies(hgt, g, burst_sizes=(2, 20), seed=42)
    res = evaluate_thresholds_and_policies(wl, thresholds=(0.10, 0.25, 0.50))
    assert len(res["threshold_sweep"]) == 3
    assert len(res["policy_comparison"]) == 8


def test_robustness_ring_generalization_and_cache_perf(tmp_path: Path) -> None:
    ds_dir, ds_hash = _mini_ds(tmp_path)
    ring_res = run_fraud_ring_generalization(ds_dir, ds_hash, seeds=(42,))
    assert ring_res["split_validation"]["status"] == "VALID"
    assert "hgt_emb_lightgbm" in ring_res["unseen_rings_standard"]

    rob_res = run_12_robustness_scenarios(ds_dir, ds_hash, seed=42)
    assert len(rob_res) == 12

    tables = load_hin_tables(ds_dir)
    g, maps = build_hin_graph(tables, cutoff_ts=None)
    hgt = HGTFraudClassifier(g.metadata(), get_input_dims(g), hidden_channels=48, num_heads=2, num_layers=2).eval()
    with torch.no_grad():
        _ = hgt(g.x_dict, g.edge_index_dict)
    perf = run_adaptive_cache_performance_benchmark(
        hgt, g, maps["order"], tmp_path / "c48.sqlite", batch_sizes=(1, 8), repeats=2, seed=42
    )
    assert len(perf) == 12
