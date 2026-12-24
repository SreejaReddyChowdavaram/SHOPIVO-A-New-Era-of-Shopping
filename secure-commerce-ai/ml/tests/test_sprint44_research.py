"""
SHOPIVO Sprint 44 — Stabilization, Calibration, Embeddings, Fusion & Explainability Tests.
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

import numpy as np
import pytest

ML_ROOT = Path(__file__).resolve().parents[1]
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.data.hin_dataset_generator import generate_synthetic_hin_dataset
from src.evaluation.graph_calibration import (
    evaluate_calibration_suite,
    expected_calibration_error,
    fit_temperature_scaler,
)
from src.graph.hin_builder import build_split_snapshots
from src.models.graph.graph_embeddings import analyze_embedding_quality, extract_order_embeddings
from src.models.graph.graph_model_utils import get_input_dims, set_graph_seed
from src.models.graph.hgt_fraud_model import HGTFraudClassifier
from src.training.sprint44_experiments import LayerNormHeteroGraphSAGE
from src.training.sprint44_fusion import (
    run_calibrated_blend,
    run_embedding_fusion,
    train_stabilized_graph_model,
)


def _make_mini_dataset(tmp_path: Path) -> tuple[Path, str]:
    ds_dir = tmp_path / "mini_hin"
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


def test_calibration_suite_and_split_isolation(tmp_path: Path) -> None:
    rng = np.random.default_rng(42)
    y_val = rng.integers(0, 2, size=120)
    logits_val = rng.normal(0, 2.0, size=120) + (y_val * 1.5 - 0.75)
    y_test = rng.integers(0, 2, size=120)
    logits_test = rng.normal(0, 2.0, size=120) + (y_test * 1.5 - 0.75)

    plot_p = tmp_path / "cal.png"
    res = evaluate_calibration_suite(logits_val, y_val, logits_test, y_test, threshold=0.5, save_plot_path=plot_p)
    assert res["fitted_on"] == "val"
    assert res["evaluated_on"] == "test"
    assert plot_p.exists()
    for m in ("raw", "temperature_scaling", "platt_scaling", "isotonic_regression"):
        assert "ece" in res["methods"][m]
        assert "brier_score" in res["methods"][m]
        assert "calibration_curve" in res["methods"][m]
    assert 0.0 <= expected_calibration_error(y_test, np.full_like(y_test, 0.5, dtype=float)) <= 1.0
    assert fit_temperature_scaler(logits_val, y_val) > 0.0


def test_stabilized_hgt_embeddings_fusion_and_shap(tmp_path: Path) -> None:
    ds_dir, ds_hash = _make_mini_dataset(tmp_path)
    snaps = build_split_snapshots(ds_dir)
    tr_g, _ = snaps["train"]
    in_dims = get_input_dims(tr_g)

    set_graph_seed(42)
    hgt = HGTFraudClassifier(tr_g.metadata(), in_dims, hidden_channels=16, num_heads=2, num_layers=2, dropout=0.2)
    res1 = train_stabilized_graph_model(hgt, snaps, epochs=6, lr=0.005, grad_clip=1.0, seed=42)
    assert res1["peak_memory_mb"] >= 0.0
    assert len(res1["history"]) >= 1

    # Seed reproducibility check
    set_graph_seed(42)
    hgt2 = HGTFraudClassifier(tr_g.metadata(), in_dims, hidden_channels=16, num_heads=2, num_layers=2, dropout=0.2)
    res2 = train_stabilized_graph_model(hgt2, snaps, epochs=6, lr=0.005, grad_clip=1.0, seed=42)
    assert res1["best_val_pr_auc"] == res2["best_val_pr_auc"]

    # Embedding extraction & deterministic ordering
    emb_dir = tmp_path / "emb"
    emb = extract_order_embeddings(hgt, snaps, "hgt", ds_hash, seed=42, output_dir=emb_dir)
    assert (emb_dir / "hgt_seed42_embedding_manifest.json").exists()
    for sp in ("train", "val", "test"):
        oids = emb["splits"][sp]["order_ids"]
        assert oids == sorted(oids)
        assert emb["splits"][sp]["embeddings"].shape[1] == 16

    # Embedding quality + PCA plot
    val_g, val_maps = snaps["val"]
    val_idx = [val_maps["order"][oid] for oid in emb["splits"]["val"]["order_ids"]]
    val_y = val_g["order"].y.cpu().numpy()[val_idx]
    pca_p = tmp_path / "pca.png"
    qual = analyze_embedding_quality(emb["splits"]["val"]["embeddings"], val_y, "val", plot_path=pca_p)
    assert pca_p.exists()
    assert qual["embedding_dim"] == 16

    # Fusion + SHAP breakdown
    fus = run_embedding_fusion(snaps, emb, seed=42, compute_shap=True)
    assert fus["tabular_dim"] == 5
    assert fus["embedding_dim"] == 16
    assert "shap_breakdown" in fus
    sb = fus["shap_breakdown"]
    assert abs((sb["tabular_share_pct"] + sb["graph_embedding_share_pct"]) - 100.0) <= 0.1

    # Calibrated blend (Experiment F)
    blend = run_calibrated_blend(
        np.full(len(res1["y_val"]), 0.2),
        np.full(len(res1["y_test"]), 0.2),
        res1["val_logits"],
        res1["test_logits"],
        res1["y_val"],
        res1["y_test"],
    )
    assert "meta_weights" in blend
    assert "pr_auc" in blend["test_metrics"]


def test_layernorm_graphsage_diagnostic_forward(tmp_path: Path) -> None:
    ds_dir, _ = _make_mini_dataset(tmp_path)
    snaps = build_split_snapshots(ds_dir)
    tr_g, _ = snaps["train"]
    in_dims = get_input_dims(tr_g)
    ln_sage = LayerNormHeteroGraphSAGE(tr_g.metadata(), in_dims, hidden_channels=16, num_layers=2, dropout=0.2)
    res = train_stabilized_graph_model(ln_sage, snaps, epochs=5, lr=0.005, grad_clip=1.0, seed=42)
    assert "pr_auc" in res["test_metrics"]
