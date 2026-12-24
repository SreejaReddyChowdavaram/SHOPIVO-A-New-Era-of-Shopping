"""Sprint 61 unit tests for FeatureHealthMonitor, relation degradation, and independent generators."""

import numpy as np
import pytest
import torch
from torch_geometric.data import HeteroData

from src.evaluation.drift_detector import ORDER_FEATURE_SCHEMA
from src.models.graph.feature_health_and_relations import (
    FEATURE_HEALTH_STATES,
    FeatureHealthMonitor,
    degrade_graph_relation,
    enumerate_relations,
    generate_independent_datasets,
)


def _make_sample_order_features(n: int = 400, seed: int = 42) -> np.ndarray:
    rng = np.random.default_rng(seed)
    amount = rng.lognormal(mean=3.5, sigma=0.7, size=n)
    item_count = rng.integers(1, 6, size=n).astype(float)
    angle = rng.uniform(0, 2 * np.pi, size=n)
    hour_sin = np.sin(angle)
    hour_cos = np.cos(angle)
    user_order_seq = rng.integers(1, 25, size=n).astype(float)
    return np.column_stack([amount, item_count, hour_sin, hour_cos, user_order_seq]).astype(
        np.float32
    )


def _make_sample_hetero_graph(n_users: int = 20, n_orders: int = 50, n_products: int = 10) -> HeteroData:
    data = HeteroData()
    data["user"].x = torch.randn(n_users, 4)
    data["order"].x = torch.tensor(_make_sample_order_features(n=n_orders, seed=7))
    data["product"].x = torch.randn(n_products, 3)

    src_u = torch.randint(0, n_users, (n_orders,))
    dst_o = torch.arange(n_orders)
    data["user", "placed", "order"].edge_index = torch.stack([src_u, dst_o], dim=0)
    data["order", "rev_placed", "user"].edge_index = torch.stack([dst_o, src_u], dim=0)

    dst_p = torch.randint(0, n_products, (n_orders,))
    data["order", "contains", "product"].edge_index = torch.stack([dst_o, dst_p], dim=0)
    data["product", "rev_contains", "order"].edge_index = torch.stack([dst_p, dst_o], dim=0)
    return data


def test_feature_health_stationary_healthy():
    X_val = _make_sample_order_features(500, seed=10)
    X_eval = _make_sample_order_features(500, seed=11)
    mon = FeatureHealthMonitor(schema=ORDER_FEATURE_SCHEMA)
    fit_info = mon.fit_val(X_val, split="val")
    assert fit_info["feature_count"] == len(ORDER_FEATURE_SCHEMA)
    res = mon.assess(X_eval, schema=ORDER_FEATURE_SCHEMA)
    assert res["feature_health_state"] == "FEATURE_HEALTHY"
    assert res["feature_health_state"] in FEATURE_HEALTH_STATES


def test_feature_health_detects_zeroed_block_and_cold_start():
    X_val = _make_sample_order_features(500, seed=10)
    mon = FeatureHealthMonitor(schema=ORDER_FEATURE_SCHEMA)
    mon.fit_val(X_val, split="val")

    # Defect A scenario: order.x[:, 1:] = 0.0 while col 0 remains stationary
    X_zeroed = _make_sample_order_features(400, seed=12)
    X_zeroed[:, 1:] = 0.0
    res_zeroed = mon.assess(X_zeroed, schema=ORDER_FEATURE_SCHEMA)
    assert res_zeroed["feature_health_state"] in ("FEATURE_UNRELIABLE", "FEATURE_INVALID", "FEATURE_DEGRADED")
    assert res_zeroed["feature_health_state"] != "FEATURE_HEALTHY"
    assert res_zeroed["zeroed_block_fraction"] >= 0.8

    # Cold-start: user_order_seq = 1.0 (or 0.0) and item_count constant
    X_cold = _make_sample_order_features(400, seed=13)
    X_cold[:, 4] = 1.0
    res_cold = mon.assess(X_cold, schema=ORDER_FEATURE_SCHEMA)
    assert res_cold["feature_health_state"] != "FEATURE_HEALTHY"


def test_feature_health_detects_nan_inf_and_schema_corruption():
    X_val = _make_sample_order_features(300, seed=10)
    mon = FeatureHealthMonitor(schema=ORDER_FEATURE_SCHEMA)
    mon.fit_val(X_val, split="val")

    X_nan = _make_sample_order_features(100, seed=14)
    X_nan[0, 0] = np.nan
    X_nan[1, 2] = np.inf
    res_nan = mon.assess(X_nan, schema=ORDER_FEATURE_SCHEMA)
    assert res_nan["feature_health_state"] == "FEATURE_INVALID"

    # Dimension mismatch
    X_bad_dim = np.zeros((50, 3), dtype=np.float32)
    res_dim = mon.assess(X_bad_dim, schema=ORDER_FEATURE_SCHEMA)
    assert res_dim["feature_health_state"] == "FEATURE_INVALID"

    # Schema order mismatch
    swapped_schema = list(reversed(ORDER_FEATURE_SCHEMA))
    res_schema = mon.assess(_make_sample_order_features(100, seed=15), schema=swapped_schema)
    assert res_schema["feature_health_state"] == "FEATURE_INVALID"


def test_feature_health_rejects_test_leakage():
    X_val = _make_sample_order_features(200, seed=1)
    mon = FeatureHealthMonitor(schema=ORDER_FEATURE_SCHEMA)
    with pytest.raises(ValueError):
        mon.fit_val(X_val, split="test")
    with pytest.raises(ValueError):
        mon.fit_val(X_val, split="val", test_labels=np.zeros(200))

    mon.fit_val(X_val, split="val")
    with pytest.raises(ValueError):
        mon.assess(X_val, schema=ORDER_FEATURE_SCHEMA, test_labels=np.zeros(200))


def test_relation_enumeration_and_degradation():
    g = _make_sample_hetero_graph(n_users=20, n_orders=60, n_products=10)
    rel_info = enumerate_relations(g)
    assert isinstance(rel_info, dict)

    # Invalid relation ("places" instead of "placed") must raise ValueError
    with pytest.raises(ValueError):
        degrade_graph_relation(g, target_relation="places", drop_fraction=0.5, seed=42)

    # Canonical relation ("placed" or tuple) degrades forward and reverse consistently
    g_deg, meta = degrade_graph_relation(
        g, target_relation=("user", "placed", "order"), drop_fraction=0.5, seed=42, drop_reverse=True
    )
    orig_fwd = g["user", "placed", "order"].edge_index.shape[1]
    deg_fwd = g_deg["user", "placed", "order"].edge_index.shape[1]
    deg_rev = g_deg["order", "rev_placed", "user"].edge_index.shape[1]
    assert deg_fwd < orig_fwd
    assert deg_fwd == deg_rev
    assert abs((deg_fwd / orig_fwd) - 0.5) < 0.15
    assert isinstance(meta, dict)

    # String shorthand "placed" should also resolve unambiguously here
    g_deg2, _ = degrade_graph_relation(g, target_relation="placed", drop_fraction=0.5, seed=42)
    assert g_deg2["user", "placed", "order"].edge_index.shape[1] == deg_fwd


def test_generate_independent_datasets():
    datasets = generate_independent_datasets(seed=42)
    expected = {"gen1_overlapping_nonlinear", "gen2_temporal_heavy_tail", "gen3_sparse_interaction"}
    assert expected.issubset(set(datasets.keys()))
    for name in expected:
        ds = datasets[name]
        assert "X_train" in ds or "X" in ds or len(ds) > 0
