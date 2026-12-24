"""
Sprint 41 Tests — Synthetic HIN Dataset Generator, Graph Builder, Leakage, Privacy, Integrity & Eval Metrics.
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

import numpy as np
import pandas as pd
import pytest

ML_ROOT = Path(__file__).resolve().parents[1]
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.data.hin_dataset_generator import generate_synthetic_hin_dataset
from src.evaluation.advanced_research_eval import compute_precision_recall_at_k
from src.graph.hin_builder import (
    EDGE_SPECS,
    NODE_TYPES,
    GraphValidationError,
    build_hin_graph,
    build_split_snapshots,
    load_hin_tables,
)


def test_generator_reproducibility_splits_and_rings(tmp_path: Path):
    d1 = tmp_path / "run1"
    d2 = tmp_path / "run2"
    m1 = generate_synthetic_hin_dataset(d1, seed=42)
    m2 = generate_synthetic_hin_dataset(d2, seed=42)

    assert m1["node_counts"] == m2["node_counts"]
    assert m1["edge_counts"] == m2["edge_counts"]
    assert m1["splits"] == m2["splits"]

    for split_name in ("train", "val", "test"):
        assert m1["splits"][split_name]["fraud_orders"] > 0

    lbl = pd.read_csv(d1 / "labels/fraud_labels.csv")
    # Every split has separate fraud rings (no duplicate ring IDs across splits)
    rings_by_split = {s: set(lbl[(lbl["split"] == s) & (lbl["is_fraud"] == 1)]["fraud_ring_id"]) for s in ("train", "val", "test")}
    assert len(rings_by_split["train"] & rings_by_split["val"]) == 0
    assert len(rings_by_split["val"] & rings_by_split["test"]) == 0

    # Chronological ordering across splits
    t_train_max = pd.to_datetime(lbl[lbl["split"] == "train"]["timestamp"], utc=True).max()
    t_val_min = pd.to_datetime(lbl[lbl["split"] == "val"]["timestamp"], utc=True).min()
    t_val_max = pd.to_datetime(lbl[lbl["split"] == "val"]["timestamp"], utc=True).max()
    t_test_min = pd.to_datetime(lbl[lbl["split"] == "test"]["timestamp"], utc=True).min()
    assert t_train_max < t_val_min
    assert t_val_max < t_test_min


def test_generator_safe_overwrite_guard(tmp_path: Path):
    out = tmp_path / "hin"
    generate_synthetic_hin_dataset(out, seed=7)
    with pytest.raises(FileExistsError):
        generate_synthetic_hin_dataset(out, seed=7, overwrite=False)


def test_graph_builder_schema_shapes_and_determinism(tmp_path: Path):
    out = tmp_path / "hin"
    generate_synthetic_hin_dataset(out, seed=99)
    tables = load_hin_tables(out)
    g1, map1 = build_hin_graph(tables, include_reverse_edges=True)
    g2, map2 = build_hin_graph(tables, include_reverse_edges=True)

    assert set(NODE_TYPES).issubset(set(g1.node_types))
    for src_t, rel, dst_t, *_ in EDGE_SPECS:
        assert (src_t, rel, dst_t) in g1.edge_types
        assert (dst_t, f"rev_{rel}", src_t) in g1.edge_types

    assert map1 == map2
    assert g1["order"].x.shape[1] == 5
    assert g1["user"].x.shape[1] == 4
    assert g1["seller"].x.shape[1] == 3
    assert g1["order"].y.shape[0] == g1["order"].x.shape[0]

    snaps = build_split_snapshots(out)
    assert set(snaps.keys()) == {"train", "val", "test"}
    assert snaps["train"][0]["order"].num_nodes < snaps["val"][0]["order"].num_nodes < snaps["test"][0]["order"].num_nodes


def test_point_in_time_leakage_prevention(tmp_path: Path):
    out = tmp_path / "hin"
    generate_synthetic_hin_dataset(out, seed=11)
    tables = load_hin_tables(out)

    # Cutoff at train max timestamp must exclude all val and test orders & future aggregate counts
    orders = tables["nodes/orders.csv"]
    train_cutoff = pd.to_datetime(orders[orders["split"] == "train"]["timestamp"], utc=True).max().isoformat()

    g_train, m_train = build_hin_graph(tables, cutoff_ts=train_cutoff)
    assert g_train["order"].num_nodes == int((orders["split"] == "train").sum())
    assert "val" not in set(g_train["order"].split)
    assert "test" not in set(g_train["order"].split)

    # Inject a future high-value order after train_cutoff for an existing train user
    first_train_user = next(iter(m_train["user"].keys()))
    u_idx = m_train["user"][first_train_user]
    orig_count = float(g_train["user"].x[u_idx][1])

    future_ts = "2026-12-31T00:00:00Z"
    tables["nodes/orders.csv"] = pd.concat([
        tables["nodes/orders.csv"],
        pd.DataFrame([{"order_id": "ord_future_999", "order_amount": 99999.0, "item_count": 10, "timestamp": future_ts, "split": "test"}]),
    ], ignore_index=True)
    tables["edges/user_order.csv"] = pd.concat([
        tables["edges/user_order.csv"],
        pd.DataFrame([{"user_id": first_train_user, "order_id": "ord_future_999", "timestamp": future_ts}]),
    ], ignore_index=True)
    tables["labels/fraud_labels.csv"] = pd.concat([
        tables["labels/fraud_labels.csv"],
        pd.DataFrame([{"order_id": "ord_future_999", "is_fraud": 1, "user_id": first_train_user, "user_risk_label": 1, "seller_id": "sel_0000", "seller_risk_label": 0, "fraud_ring_id": "ring_future", "scenario": "future", "split": "test", "timestamp": future_ts}]),
    ], ignore_index=True)

    g_after, _ = build_hin_graph(tables, cutoff_ts=train_cutoff)
    assert "ord_future_999" not in _["order"]
    assert float(g_after["user"].x[u_idx][1]) == orig_count


def test_privacy_no_pii_or_hashes(tmp_path: Path):
    out = tmp_path / "hin"
    generate_synthetic_hin_dataset(out, seed=5)
    for csv_file in out.rglob("*.csv"):
        text = csv_file.read_text(encoding="utf-8")
        assert "@" not in text
        assert not re.search(r"(password|bcrypt|\$2[aby]\$)", text, re.I)


def test_graph_validation_integrity_errors(tmp_path: Path):
    out = tmp_path / "hin"
    generate_synthetic_hin_dataset(out, seed=3)

    # Invalid endpoint
    t1 = load_hin_tables(out)
    t1["edges/user_order.csv"].loc[0, "user_id"] = "usr_missing_999"
    with pytest.raises(GraphValidationError, match="Invalid source endpoint"):
        build_hin_graph(t1)

    # Missing timestamp
    t2 = load_hin_tables(out)
    t2["nodes/orders.csv"].loc[0, "timestamp"] = ""
    with pytest.raises(GraphValidationError, match="Missing timestamp"):
        build_hin_graph(t2)

    # Duplicate edge
    t3 = load_hin_tables(out)
    t3["edges/user_order.csv"] = pd.concat([t3["edges/user_order.csv"], t3["edges/user_order.csv"].iloc[[0]]], ignore_index=True)
    with pytest.raises(GraphValidationError, match="Duplicate edge"):
        build_hin_graph(t3)


def test_precision_recall_at_k_edge_cases():
    y_true = [1, 0, 1, 0, 0]
    y_score = [0.9, 0.8, 0.7, 0.2, 0.1]
    res = compute_precision_recall_at_k(y_true, y_score, k=3)
    assert res["precision_at_k"] == round(2 / 3, 4)
    assert res["recall_at_k"] == 1.0

    # Ties
    tie_res = compute_precision_recall_at_k([1, 0, 1], [0.5, 0.5, 0.5], k=2)
    assert tie_res["tp_at_k"] == 1

    # No positives
    no_pos = compute_precision_recall_at_k([0, 0, 0], [0.9, 0.5, 0.1], k=2)
    assert no_pos["status"] == "NO_POSITIVES"
    assert no_pos["precision_at_k"] == 0.0
    assert no_pos["recall_at_k"] == 0.0

    # Empty
    empty = compute_precision_recall_at_k([], [], k=5)
    assert empty["status"] == "EMPTY_INPUT"

    # Invalid K & NaN
    with pytest.raises(ValueError):
        compute_precision_recall_at_k([1, 0], [0.9, 0.1], k=0)
    with pytest.raises(ValueError):
        compute_precision_recall_at_k([1, 0], [np.nan, 0.1], k=1)
