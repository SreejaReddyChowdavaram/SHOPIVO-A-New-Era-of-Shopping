"""
SHOPIVO Sprint 46 — Stratified Cold-Start, Embedding Cache & Incremental Update Tests.
"""

from __future__ import annotations

import sqlite3
import sys
from pathlib import Path

import numpy as np
import pandas as pd
import pytest
import torch

ML_ROOT = Path(__file__).resolve().parents[1]
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.data.hin_dataset_generator import generate_synthetic_hin_dataset
from src.graph.hin_builder import build_hin_graph, load_hin_tables
from src.models.graph.embedding_cache import (
    EmbeddingCache,
    compute_khop_impacted_nodes,
    incremental_recompute_and_compare,
)
from src.models.graph.graph_model_utils import extract_order_split_mask, get_input_dims
from src.models.graph.hgt_fraud_model import HGTFraudClassifier
from src.training.sprint46_benchmarks import run_cache_and_incremental_benchmark
from src.training.sprint46_stratified_cold_start import (
    audit_sprint45_sorted_id_artifact,
    sample_stratified_entities,
    validate_cold_start_split,
)


def _mini_ds(tmp_path: Path) -> Path:
    ds_dir = tmp_path / "mini_s46"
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
    return ds_dir


def test_stratified_sampling_and_invalid_split_detection(tmp_path: Path) -> None:
    ds_dir = _mini_ds(tmp_path)
    audit = audit_sprint45_sorted_id_artifact(ds_dir)
    assert audit["sorted_tail_25pct_fraud_share"] > 0.5

    tables = load_hin_tables(ds_dir)
    labels = tables["labels/fraud_labels.csv"]
    orders = tables["nodes/orders.csv"]

    s1 = sample_stratified_entities(labels, "user_id", 0.25, seed=42)
    s2 = sample_stratified_entities(labels, "user_id", 0.25, seed=42)
    assert s1["isolated_entities"] == s2["isolated_entities"]
    assert s1["strata_counts"]["fraud_only"]["isolated"] >= 1
    assert s1["strata_counts"]["normal_only"]["isolated"] >= 1

    # Valid stratified split retains positives in train/val/test
    iso_o = set(labels.loc[labels["user_id"].isin(s1["isolated_entities"]), "order_id"])
    orders_mod = orders.copy()
    orders_mod.loc[orders_mod["order_id"].isin(iso_o), "split"] = "test"
    assert validate_cold_start_split(orders_mod, labels)["status"] == "VALID"

    # Single-class train split must be flagged INVALID
    orders_bad = orders.copy()
    fraud_ids = set(labels.loc[labels["is_fraud"] == 1, "order_id"])
    orders_bad.loc[orders_bad["order_id"].isin(fraud_ids), "split"] = "test"
    assert validate_cold_start_split(orders_bad, labels)["status"] == "INVALID"


def test_embedding_cache_integrity_versioning_corruption_and_invalidation(tmp_path: Path) -> None:
    db_p = tmp_path / "cache.sqlite"
    cache = EmbeddingCache(db_path=db_p, model_version="v1", model_hash="abc", embedding_dim=8)
    vecs = np.ones((2, 8), dtype=np.float32) * 0.5
    cache.put_batch("order", ["ord_1", "ord_2"], vecs)
    # Duplicate write safety
    cache.put_batch("order", ["ord_1"], vecs[:1])

    found, missing = cache.get_batch("order", ["ord_1", "ord_missing"])
    assert "ord_1" in found and np.allclose(found["ord_1"], vecs[0])
    assert missing == ["ord_missing"]

    # Version mismatch invalidation
    cache_v2 = EmbeddingCache(db_path=db_p, model_version="v2", model_hash="abc", embedding_dim=8)
    found_v2, missing_v2 = cache_v2.get_batch("order", ["ord_1"])
    assert found_v2 == {} and missing_v2 == ["ord_1"]
    cache_v2.close()

    # Corrupt payload rejection & recovery
    conn = sqlite3.connect(str(db_p))
    conn.execute("UPDATE embedding_cache SET embedding_blob = ? WHERE entity_id = ?", (b"badbytes", "ord_2"))
    conn.commit()
    conn.close()
    found_c, missing_c = cache.get_batch("order", ["ord_2"])
    assert found_c == {} and missing_c == ["ord_2"]
    assert cache.stats()["corruptions_rejected"] >= 1

    # Explicit invalidation
    assert cache.invalidate_entities("order", ["ord_1"]) == 1
    found_inv, _ = cache.get_batch("order", ["ord_1"])
    assert found_inv == {}
    cache.close()


def test_incremental_khop_propagation_and_benchmark(tmp_path: Path) -> None:
    ds_dir = _mini_ds(tmp_path)
    tables = load_hin_tables(ds_dir)
    g, maps = build_hin_graph(tables, cutoff_ts=None)
    in_dims = get_input_dims(g)

    hgt = HGTFraudClassifier(g.metadata(), in_dims, hidden_channels=16, num_heads=2, num_layers=2).eval()
    test_mask = extract_order_split_mask(g, "test")
    changed = torch.where(test_mask)[0][:3].tolist()

    impacted_1 = compute_khop_impacted_nodes(g, changed, num_hops=1)
    impacted_2 = compute_khop_impacted_nodes(g, changed, num_hops=2)
    assert len(impacted_2) >= len(impacted_1) >= len(changed)

    cmp_k2 = incremental_recompute_and_compare(hgt, g, maps["order"], changed, num_hops=2, fanout=(500, 500))
    assert cmp_k2["max_abs_error"] < 1e-4
    assert cmp_k2["mean_cosine_similarity"] > 0.9999

    bench = run_cache_and_incremental_benchmark(ds_dir, batch_sizes=(1, 8), repeats=3, seed=42)
    assert bench["cache_stats"]["hit_rate"] == 1.0
    assert len(bench["batch_benchmarks"]) == 8
