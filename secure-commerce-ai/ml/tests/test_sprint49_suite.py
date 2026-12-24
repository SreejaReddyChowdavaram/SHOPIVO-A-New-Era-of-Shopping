"""
SHOPIVO Sprint 49 — Drift Detection, Temporal Shift & Adaptive Reliability Tests.
"""

from __future__ import annotations

import sys
from pathlib import Path

import numpy as np
import pytest

ML_ROOT = Path(__file__).resolve().parents[1]
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.data.hin_dataset_generator import generate_synthetic_hin_dataset
from src.evaluation.drift_detector import (
    DriftDetector,
    compute_calibration_drift,
    compute_embedding_drift,
    compute_feature_drift,
    compute_graph_drift,
    compute_prediction_drift_and_disagreement,
    compute_psi,
    evaluate_drift_detector_sequences,
)
from src.graph.hin_builder import build_split_snapshots
from src.training.sprint49_adaptive_reliability import (
    AdaptiveModelSelector,
    run_temporal_shift_and_reliability_suite,
)


def _mini_ds(tmp_path: Path) -> tuple[Path, str]:
    ds_dir = tmp_path / "mini_s49"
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


def test_drift_metrics_detector_and_selector() -> None:
    rng = np.random.default_rng(42)
    X_ref = rng.normal(0.0, 1.0, size=(300, 5))
    X_stable = rng.normal(0.0, 1.0, size=(300, 5))
    X_shifted = X_ref + 2.0

    assert compute_psi(X_ref[:, 0], X_stable[:, 0]) < 0.25
    assert compute_psi(X_ref[:, 0], X_shifted[:, 0]) >= 0.50

    fd_ok = compute_feature_drift(X_ref, X_stable)
    fd_bad = compute_feature_drift(X_ref, X_shifted)
    det = DriftDetector()
    al_ok = det.evaluate_snapshot(fd_ok)
    al_bad = det.evaluate_snapshot(fd_bad)
    assert al_ok["alert_level"] in {"NORMAL", "LOW"}
    assert al_bad["alert_level"] in {"HIGH", "CRITICAL"}
    assert al_bad["is_drift_detected"] is True

    emb_d = compute_embedding_drift(X_ref, X_shifted)
    assert emb_d["centroid_l2_shift"] > 1.0

    p_ref = {"lightgbm": rng.uniform(0, 1, 100), "hgt": rng.uniform(0, 1, 100)}
    p_cur = {"lightgbm": rng.uniform(0, 1, 100), "hgt": rng.uniform(0, 1, 100)}
    pd_res = compute_prediction_drift_and_disagreement(p_ref, p_cur)
    assert "lightgbm_vs_hgt" in pd_res["model_disagreement"]

    y_bin = rng.integers(0, 2, size=100)
    cal = compute_calibration_drift(y_bin, rng.uniform(0.05, 0.95, 100))
    assert "calibration_slope" in cal and "ece" in cal

    sel = AdaptiveModelSelector()
    assert sel.select_model(al_ok, {"edge_ratio_delta": 0.0}, {})["selected_model"] == "hgt_emb_lightgbm"
    assert sel.select_model(al_bad, {"edge_ratio_delta": 0.0}, {})["selected_model"] == "graphsage_emb_lightgbm"
    assert sel.select_model(al_ok, {"edge_ratio_delta": 0.4}, {})["selected_model"] == "lightgbm"


def test_detector_sequences_and_temporal_suite(tmp_path: Path) -> None:
    ds_dir, ds_hash = _mini_ds(tmp_path)
    snaps = build_split_snapshots(ds_dir)
    val_g, _ = snaps["val"]
    test_g, _ = snaps["test"]
    gd = compute_graph_drift(val_g, test_g)
    assert "edge_count_ratio" in gd

    X_val = val_g["order"].x.cpu().numpy()
    seq_res = evaluate_drift_detector_sequences(X_val, val_g, seeds=(42,))
    assert seq_res["false_positive_rate"] <= 0.2
    assert seq_res["recall"] >= 0.5

    rel = run_temporal_shift_and_reliability_suite(ds_dir, ds_hash, seeds=(42,))
    assert "B6_G4_recovered_via_zscore_realign" in rel["temporal_shift_investigation"]
    assert "R4_severe_drift_1.5std" in rel["reliability_comparison_3seeds"]
