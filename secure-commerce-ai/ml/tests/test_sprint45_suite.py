"""
SHOPIVO Sprint 45 — GraphSAGE LayerNorm, Cold-Start, 30k Config & Latency Benchmark Tests.
"""

from __future__ import annotations

import sys
from pathlib import Path

import pytest
import torch

ML_ROOT = Path(__file__).resolve().parents[1]
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.data.hin_dataset_generator import DATASET_CONFIGS, generate_synthetic_hin_dataset
from src.graph.hin_builder import build_split_snapshots
from src.models.graph.graph_embeddings import extract_order_embeddings
from src.models.graph.graph_model_utils import get_input_dims, set_graph_seed
from src.models.graph.hetero_graphsage_model import HeteroGraphSAGEClassifier
from src.models.graph.hgt_fraud_model import HGTFraudClassifier
from src.training.sprint44_fusion import train_stabilized_graph_model
from src.training.sprint45_benchmarks import run_inference_latency_benchmark
from src.training.sprint45_cold_start import (
    audit_entity_independent_features,
    evaluate_cold_start_fallbacks,
    train_with_inductive_regularization,
)


def _mini_ds(tmp_path: Path) -> tuple[Path, str]:
    ds_dir = tmp_path / "mini_s45"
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


def test_graphsage_layernorm_variants_empty_edges_and_gradients(tmp_path: Path) -> None:
    ds_dir, _ = _mini_ds(tmp_path)
    snaps = build_split_snapshots(ds_dir)
    tr_g, _ = snaps["train"]
    in_dims = get_input_dims(tr_g)

    for norm_pos in ("post_residual", "post_agg"):
        set_graph_seed(42)
        m = HeteroGraphSAGEClassifier(
            tr_g.metadata(), in_dims, hidden_channels=16, num_layers=2,
            dropout=0.2, use_layer_norm=True, norm_position=norm_pos, feature_dropout=0.15,
        )
        m.train()
        logits = m(tr_g.x_dict, tr_g.edge_index_dict)
        assert torch.isfinite(logits).all()
        loss = logits.pow(2).mean()
        loss.backward()
        for p in m.parameters():
            if p.grad is not None:
                assert torch.isfinite(p.grad).all()

    # Empty edges (isolated entity / graph_disabled) must succeed cleanly
    m_eval = HeteroGraphSAGEClassifier(tr_g.metadata(), in_dims, hidden_channels=16, use_layer_norm=True).eval()
    empty_edges = {et: torch.zeros((2, 0), dtype=torch.long) for et in tr_g.edge_types}
    with torch.no_grad():
        out_empty = m_eval(tr_g.x_dict, empty_edges)
    assert out_empty.shape[0] == tr_g["order"].x.shape[0]
    assert torch.isfinite(out_empty).all()


def test_cold_start_audit_inductive_training_and_fallbacks(tmp_path: Path) -> None:
    ds_dir, ds_hash = _mini_ds(tmp_path)
    audit = audit_entity_independent_features(ds_dir)
    assert audit["status"] == "PASS"

    snaps = build_split_snapshots(ds_dir)
    tr_g, _ = snaps["train"]
    in_dims = get_input_dims(tr_g)

    sage = HeteroGraphSAGEClassifier(tr_g.metadata(), in_dims, hidden_channels=16, use_layer_norm=True, feature_dropout=0.15)
    r = train_with_inductive_regularization(sage, snaps, edge_dropout=0.2, epochs=4, lr=0.005, seed=42)
    assert "pr_auc" in r["test_metrics"]

    hgt = HGTFraudClassifier(tr_g.metadata(), in_dims, hidden_channels=16, num_heads=2, num_layers=2)
    train_stabilized_graph_model(hgt, snaps, epochs=4, lr=0.005, seed=42)
    emb = extract_order_embeddings(hgt, snaps, "hgt_test", ds_hash, 42)
    fb = evaluate_cold_start_fallbacks(snaps, emb, seed=42)
    assert "tabular_only_fallback" in fb
    assert "zero_embedding_fallback" in fb
    assert "mean_train_embedding_fallback" in fb


def test_large_30k_config_and_latency_benchmark(tmp_path: Path) -> None:
    assert "large" in DATASET_CONFIGS
    assert DATASET_CONFIGS["large"]["num_normal_orders_per_split"] == 8800
    assert DATASET_CONFIGS["large"]["num_fraud_rings_per_split"] == 150

    ds_dir, _ = _mini_ds(tmp_path)
    lat = run_inference_latency_benchmark(ds_dir, batch_sizes=(1, 8), seed=42)
    assert len(lat["batch_latencies"]) == 2
    for row in lat["batch_latencies"]:
        assert row["e2e_median_ms"] > 0.0
        assert row["e2e_p95_ms"] >= row["e2e_median_ms"]
        assert row["throughput_orders_per_sec"] > 0.0
