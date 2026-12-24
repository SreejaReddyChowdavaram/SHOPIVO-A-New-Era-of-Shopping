"""
SHOPIVO Sprint 43 — Validation, Generalization, Leakage, Robustness & Explainability Tests.
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

import pytest
import torch

ML_ROOT = Path(__file__).resolve().parents[1]
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.data.hin_dataset_generator import DATASET_CONFIGS, generate_synthetic_hin_dataset
from src.evaluation.graph_leakage_audit import run_graph_leakage_audit
from src.evaluation.graph_robustness import run_robustness_suite
from src.explainability.graph_explainer import (
    check_explanation_consistency,
    explain_order_prediction,
)
from src.graph.hin_builder import build_split_snapshots
from src.models.graph.graph_model_utils import extract_order_split_mask, get_input_dims
from src.models.graph.hetero_graphsage_model import HeteroGraphSAGEClassifier
from src.training.sprint43_experiments import sample_hetero_subgraph


def test_dataset_configs_and_realistic_ambiguity(tmp_path: Path) -> None:
    assert {"sprint41_default", "small", "medium", "large"}.issubset(DATASET_CONFIGS.keys())
    out_dir = tmp_path / "ambig_ds"
    meta = generate_synthetic_hin_dataset(
        output_dir=out_dir,
        seed=42,
        num_normal_users=60,
        num_normal_sellers=12,
        num_products=40,
        num_normal_orders_per_split=80,
        num_fraud_rings_per_split=2,
        realistic_ambiguity=True,
        overwrite=True,
    )
    assert meta["realistic_ambiguity"] is True
    assert meta["synthetic_only"] is True
    assert meta["pii_present"] is False
    assert len(meta["dataset_hash"]) == 64

    # Verify uniform IDs (no _f_ or _n_ prefixes)
    users_text = (out_dir / "nodes" / "users.csv").read_text(encoding="utf-8")
    assert "_f_" not in users_text
    assert "_n_" not in users_text


def test_graph_leakage_audit_passes_on_clean_dataset(tmp_path: Path) -> None:
    ds_dir = tmp_path / "clean_ds"
    generate_synthetic_hin_dataset(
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
    audit_path = tmp_path / "audit.json"
    report = run_graph_leakage_audit(ds_dir, output_path=audit_path)
    assert audit_path.exists()
    assert len(report["checks"]) == 8
    assert report["summary"]["fail"] == 0
    for name, check in report["checks"].items():
        assert check["status"] != "FAIL", f"Unexpected FAIL in {name}: {check}"


def test_bounded_khop_sampling_and_robustness_and_explainability(tmp_path: Path) -> None:
    ds_dir = tmp_path / "gnn_ds"
    generate_synthetic_hin_dataset(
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
    snapshots = build_split_snapshots(ds_dir)
    train_g, _ = snapshots["train"]
    test_g, test_maps = snapshots["test"]
    in_dims = get_input_dims(train_g)

    model = HeteroGraphSAGEClassifier(
        metadata=train_g.metadata(),
        in_channels_dict=in_dims,
        hidden_channels=16,
        num_layers=2,
        dropout=0.1,
    )
    model.eval()

    # 1. Bounded k-hop subgraph sampling
    train_mask = extract_order_split_mask(train_g, "train")
    seed_orders = torch.where(train_mask)[0][:16]
    sub, local_idx = sample_hetero_subgraph(train_g, seed_orders, num_hops=2, fanout=(10, 5), seed=42)
    assert len(local_idx) == len(seed_orders)
    with torch.no_grad():
        logits = model(sub.x_dict, sub.edge_index_dict)[local_idx]
    assert logits.shape == (len(seed_orders),)

    # 2. Robustness suite
    rob = run_robustness_suite(model, test_g, threshold=0.5, seed=42)
    assert "clean_baseline" in rob
    assert "edge_deletion" in rob
    assert "edge_noise" in rob
    assert "feature_noise" in rob
    assert "missing_entity_relations" in rob
    assert "graph_disabled" in rob

    # 3. Privacy-safe graph explainability
    test_mask = extract_order_split_mask(test_g, "test")
    sample_idx = int(torch.where(test_mask)[0][0].item())
    inv_map = {v: k for k, v in test_maps["order"].items()}
    order_id = inv_map[sample_idx]
    expl = explain_order_prediction(model, test_g, sample_idx, order_id)
    assert expl["explanation_type"] == "graph_ablation_and_local_subgraph"
    assert "top_relationships" in expl
    assert "local_subgraph_summary" in expl
    serialized = json.dumps(expl)
    for forbidden in ("email", "phone", "ip_address", "street_address", "card_number"):
        assert forbidden not in serialized

    cons = check_explanation_consistency(model, test_g, sample_idx, order_id, seed=42)
    assert isinstance(cons["top1_consistent"], bool)
    assert cons["score_shift"] >= 0.0
