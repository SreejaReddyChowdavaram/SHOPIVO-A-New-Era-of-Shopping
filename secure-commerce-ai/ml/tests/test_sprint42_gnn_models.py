"""
Sprint 42 Tests — HGT, HeteroGraphSAGE, Training Pipeline, Leakage, Evaluation & Benchmark.
"""

from __future__ import annotations

import sys
from pathlib import Path

import numpy as np
import pytest
import torch

ML_ROOT = Path(__file__).resolve().parents[1]
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.data.hin_dataset_generator import generate_synthetic_hin_dataset
from src.graph.hin_builder import build_split_snapshots
from src.models.graph.graph_model_utils import extract_order_split_mask, get_input_dims, set_graph_seed
from src.models.graph.hetero_graphsage_model import HeteroGraphSAGEClassifier
from src.models.graph.hgt_fraud_model import HGTFraudClassifier
from src.training.graph_training import run_graph_benchmark_experiment, train_graph_model


def _make_snapshots(tmp_path: Path):
    ds_dir = tmp_path / "synthetic_hin"
    generate_synthetic_hin_dataset(ds_dir, seed=42, overwrite=True)
    return ds_dir, build_split_snapshots(ds_dir, include_reverse_edges=True)


def test_hgt_and_graphsage_forward_and_probabilities(tmp_path: Path):
    _, snaps = _make_snapshots(tmp_path)
    g_train, _ = snaps["train"]
    metadata = g_train.metadata()
    in_dims = get_input_dims(g_train)

    set_graph_seed(42)
    hgt = HGTFraudClassifier(metadata=metadata, in_channels_dict=in_dims, hidden_channels=16, num_heads=2, num_layers=2)
    hgt_logits = hgt(g_train.x_dict, g_train.edge_index_dict)
    hgt_probs = hgt.predict_proba(g_train.x_dict, g_train.edge_index_dict)
    assert hgt_logits.shape == (g_train["order"].num_nodes,)
    assert hgt_probs.shape == (g_train["order"].num_nodes,)
    assert torch.all((hgt_probs >= 0.0) & (hgt_probs <= 1.0))

    set_graph_seed(42)
    sage = HeteroGraphSAGEClassifier(metadata=metadata, in_channels_dict=in_dims, hidden_channels=16, num_layers=2)
    sage_logits = sage(g_train.x_dict, g_train.edge_index_dict)
    sage_probs = sage.predict_proba(g_train.x_dict, g_train.edge_index_dict)
    assert sage_logits.shape == (g_train["order"].num_nodes,)
    assert sage_probs.shape == (g_train["order"].num_nodes,)
    assert torch.all((sage_probs >= 0.0) & (sage_probs <= 1.0))


def test_training_loss_decreases_and_determinism(tmp_path: Path):
    _, snaps = _make_snapshots(tmp_path)
    g_train, _ = snaps["train"]
    metadata = g_train.metadata()
    in_dims = get_input_dims(g_train)

    set_graph_seed(123)
    m1 = HGTFraudClassifier(metadata=metadata, in_channels_dict=in_dims, hidden_channels=16, num_heads=2, num_layers=2)
    res1 = train_graph_model(m1, snaps, epochs=15, lr=0.02, patience=15, seed=123)

    set_graph_seed(123)
    m2 = HGTFraudClassifier(metadata=metadata, in_channels_dict=in_dims, hidden_channels=16, num_heads=2, num_layers=2)
    res2 = train_graph_model(m2, snaps, epochs=15, lr=0.02, patience=15, seed=123)

    assert res1["history"][-1]["train_loss"] < res1["history"][0]["train_loss"]
    assert res1["test_metrics"]["roc_auc"] == res2["test_metrics"]["roc_auc"]
    assert "best_state_dict" in res1


def test_leakage_isolation_in_splits(tmp_path: Path):
    _, snaps = _make_snapshots(tmp_path)
    g_train, _ = snaps["train"]
    g_val, _ = snaps["val"]
    g_test, _ = snaps["test"]

    assert "val" not in set(g_train["order"].split)
    assert "test" not in set(g_train["order"].split)
    assert int(extract_order_split_mask(g_val, "val").sum()) == 164
    assert int(extract_order_split_mask(g_test, "test").sum()) == 164
    assert g_train["order"].x.shape[1] == 5


def test_end_to_end_benchmark_and_artifacts(tmp_path: Path):
    ds_dir, _ = _make_snapshots(tmp_path)
    out_dir = tmp_path / "graph_experiments"
    comp = run_graph_benchmark_experiment(dataset_dir=ds_dir, output_root=out_dir, seed=42, epochs=12, hidden_channels=16)

    assert set(comp["models"].keys()) == {"HGT", "HeteroGraphSAGE", "LightGBM"}
    for name in ("HGT", "HeteroGraphSAGE", "LightGBM"):
        tm = comp["models"][name]["test_metrics"]
        assert tm["status"] == "COMPUTED"
        assert tm["roc_auc"] is not None
        assert tm["pr_auc"] is not None
        assert "precision_at_10" in tm
        assert "recall_at_10" in tm

    run_dir = out_dir / comp["run_id"]
    assert (run_dir / "checkpoints/hgt_best.pt").exists()
    assert (run_dir / "checkpoints/graphsage_best.pt").exists()
    assert (run_dir / "benchmark_comparison.json").exists()
