"""
SHOPIVO Sprint 50 — Normalized Graph Drift, Safe Realignment & Adaptive Selector Tests.
"""

from __future__ import annotations

import copy
import sys
from pathlib import Path

import numpy as np
import pytest
import torch

ML_ROOT = Path(__file__).resolve().parents[1]
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.data.hin_dataset_generator import generate_synthetic_hin_dataset
from src.evaluation.drift_detector import DriftDetector, compute_graph_drift
from src.features.safe_feature_realignment import SafeFeatureRealigner
from src.graph.hin_builder import build_split_snapshots
from src.training.sprint50_benchmarks import AdaptiveModelSelectorV2


def test_normalized_graph_drift_size_invariance_and_empty_graphs(tmp_path: Path) -> None:
    ds_a = tmp_path / "ds_a"
    ds_b = tmp_path / "ds_b"
    generate_synthetic_hin_dataset(
        output_dir=ds_a, seed=42, num_normal_users=60, num_normal_sellers=12, num_products=40,
        num_normal_orders_per_split=80, num_fraud_rings_per_split=2, realistic_ambiguity=True, overwrite=True,
    )
    # 2x larger graph with identical structure
    generate_synthetic_hin_dataset(
        output_dir=ds_b, seed=43, num_normal_users=120, num_normal_sellers=24, num_products=80,
        num_normal_orders_per_split=160, num_fraud_rings_per_split=4, realistic_ambiguity=True, overwrite=True,
    )
    ga, _ = build_split_snapshots(ds_a)["test"]
    gb, _ = build_split_snapshots(ds_b)["test"]

    gd_scale = compute_graph_drift(ga, gb)
    assert gd_scale["edge_count_ratio_info"] > 1.5
    assert gd_scale["structural_drift_score"] < 0.15

    # Genuine structural degradation (drop 50% edges) MUST trigger high structural_drift_score
    ga_drop = copy.deepcopy(ga)
    for et in ga_drop.edge_types:
        ei = ga_drop[et].edge_index
        if ei.shape[1] > 0:
            ga_drop[et].edge_index = ei[:, : ei.shape[1] // 2]
    gd_drop = compute_graph_drift(ga, ga_drop)
    assert gd_drop["structural_drift_score"] >= 0.30

    # Empty edges safe handling
    ga_empty = copy.deepcopy(ga)
    for et in ga_empty.edge_types:
        ga_empty[et].edge_index = torch.zeros((2, 0), dtype=torch.long)
    gd_empty = compute_graph_drift(ga, ga_empty)
    assert gd_empty["isolated_order_ratio_cur"] == 1.0


def test_safe_feature_realigner_guards_and_reversibility() -> None:
    rng = np.random.default_rng(42)
    X_val = rng.normal(10.0, 2.0, size=(100, 5))
    X_te = rng.normal(15.0, 3.0, size=(50, 5))

    # Disabled by default -> identity copy
    r_def = SafeFeatureRealigner()
    assert r_def.enabled is False
    assert np.allclose(r_def.transform(X_te), X_te.astype(np.float32))

    # Test-split fit refusal
    with pytest.raises(ValueError):
        SafeFeatureRealigner(enabled=True, mode="frozen_zscore").fit(X_te, reference_split="test")

    # Zero-variance feature safety & reversibility
    X_zv = X_val.copy()
    X_zv[:, 2] = 1.0
    r_z = SafeFeatureRealigner(enabled=True, mode="frozen_zscore")
    r_z.fit(X_zv, reference_split="val", dataset_id="test_ds")
    X_tr = r_z.transform(X_te)
    assert np.isfinite(X_tr).all()
    assert np.allclose(r_z.inverse_transform(X_tr), X_te.astype(np.float32), atol=1e-4)

    # Missing feature & schema mismatch
    with pytest.raises(ValueError):
        r_z.transform(X_te[:, :3])
    with pytest.raises(ValueError):
        r_z.transform(X_te, input_schema=[("bad", "numeric")] * 5)


def test_adaptive_selector_v2_explainable_and_no_false_fallback() -> None:
    sel = AdaptiveModelSelectorV2()
    alert_ok = {"alert_level": "NORMAL", "metrics_snapshot": {"max_psi": 0.05}}
    gd_ok = {"structural_drift_score": 0.04}
    dec1 = sel.select_model(alert_ok, gd_ok, realignment_enabled=False)
    assert dec1["selected_model"] == "hgt_emb_lightgbm"
    assert dec1["fallback_reason"] is None

    # Genuine graph degradation -> lightgbm fallback
    dec2 = sel.select_model(alert_ok, {"structural_drift_score": 0.40}, realignment_enabled=False)
    assert dec2["selected_model"] == "lightgbm"
    assert dec2["fallback_reason"] == "graph_structural_degradation"

    # High feature drift without realignment -> graphsage_emb_lightgbm; with realignment -> hgt_emb_lightgbm
    alert_hi = {"alert_level": "CRITICAL", "metrics_snapshot": {"max_psi": 2.0}}
    assert sel.select_model(alert_hi, gd_ok, realignment_enabled=False)["selected_model"] == "graphsage_emb_lightgbm"
    assert sel.select_model(alert_hi, gd_ok, realignment_enabled=True)["selected_model"] == "hgt_emb_lightgbm"
