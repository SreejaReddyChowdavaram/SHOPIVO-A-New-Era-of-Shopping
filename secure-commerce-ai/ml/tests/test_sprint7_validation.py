"""
SHOPIVO Sprint 7 — Real-World ML Validation, Generalization & Benchmark Tests.
"""

import json
import sys
from pathlib import Path

import numpy as np
import pandas as pd
import pytest

ML_ROOT = Path(__file__).resolve().parent.parent
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.data.feature_manifest import ALLOWED_FEATURES
from src.experiments.generalization_validator import run_generalization_validation
from src.experiments.readiness_analyzer import analyze_dataset_readiness


def _make_dataset(n: int = 80, seed: int = 42) -> pd.DataFrame:
    rng = np.random.default_rng(seed)
    labels = np.array([1 if i % 4 == 0 else 0 for i in range(n)])
    data = {
        "order_id": np.arange(1, n + 1),
        "customer_hash": [f"usr_{i % 20:04d}" for i in range(n)],
        "evaluated_at": pd.date_range("2026-11-01", periods=n, freq="h").astype(str),
        "is_fraud_label": labels,
    }
    for feat in ALLOWED_FEATURES:
        name = str(feat["name"])
        if name == "has_impossible_travel":
            data[name] = np.where(labels == 1, rng.choice([True, False], n), False)
        else:
            data[name] = np.where(labels == 1, rng.uniform(50, 200, n), rng.uniform(1, 40, n))
    return pd.DataFrame(data)


def test_readiness_separates_technical_statistical_and_operational():
    small_df = _make_dataset(16)
    res = analyze_dataset_readiness(small_df)
    assert res["technical_readiness"] == "READY"
    assert res["statistical_readiness"] == "INSUFFICIENT"
    assert len(res["warnings"]) >= 1

    good_df = _make_dataset(80)
    res2 = analyze_dataset_readiness(good_df)
    assert res2["technical_readiness"] == "READY"
    assert res2["statistical_readiness"] == "READY"
    assert res2["operational_readiness"] == "READY"


def test_generalization_multi_seed_benchmark_and_artifacts(tmp_path):
    df = _make_dataset(80)
    report = run_generalization_validation(
        df=df,
        experiment_name="sprint7-lr",
        algorithm="logistic_regression",
        dataset_version="ds-v7",
        split_strategy="group",
        seeds=[42, 43, 44],
        output_root=str(tmp_path),
    )

    assert report["advisory_only"] is True
    assert report["not_active"] is True
    assert report["validation_status"] == "VALIDATED_OFFLINE"
    assert report["variance"]["f1_mean"] is not None
    assert report["variance"]["f1_std"] >= 0.0
    assert report["benchmark"]["p50_latency_ms"] >= 0.0
    assert report["benchmark"]["p95_latency_ms"] >= 0.0
    assert report["benchmark"]["throughput_req_per_sec"] > 0.0

    exp_dir = tmp_path / report["experiment_id"]
    for fname in [
        "experiment_report.json",
        "experiment_report.csv",
        "metrics_comparison.csv",
        "validation_report.json",
        "calibration_report.json",
        "split_metadata.json",
        "feature_manifest.json",
        "model_metadata.json",
        "checksum_manifest.json",
    ]:
        assert (exp_dir / fname).exists(), f"Missing artifact: {fname}"

    checksums = json.loads((exp_dir / "checksum_manifest.json").read_text(encoding="utf-8"))
    assert "experiment_report.json" in checksums
    assert "model.joblib" in checksums


def test_seed_count_bounded():
    df = _make_dataset(40)
    with pytest.raises(ValueError):
        run_generalization_validation(df, "too-many", "logistic_regression", seeds=[1, 2, 3, 4, 5, 6])
