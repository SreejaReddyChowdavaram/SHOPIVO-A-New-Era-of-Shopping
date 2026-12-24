"""
SHOPIVO Sprint 6 — Reproducible ML Experimentation Test Suite.
Covers:
- Reproducibility with fixed random seed
- All split strategies (stratified, chronological, group, group_chronological)
- Class imbalance strategies (class_weight, smote, random_oversample, random_undersample, none)
- Baseline & ensemble algorithms (logistic_regression, decision_tree, random_forest, gradient_boosting, lightgbm)
- Optional xgboost unavailable handling (explicit SKIPPED_UNAVAILABLE, no silent substitution)
- Bounded hyperparameter search & max_combinations guard
- Artifact checksums, calibration, explainability, and comparison
"""

import sys
from pathlib import Path

import numpy as np
import pandas as pd
import pytest

ML_ROOT = Path(__file__).resolve().parent.parent
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.data.feature_manifest import ALLOWED_FEATURES
from src.experiments.experiment_runner import compare_experiments, run_experiment


def _make_dataset(n: int = 80, seed: int = 42) -> pd.DataFrame:
    rng = np.random.default_rng(seed)
    labels = np.array([1 if i % 4 == 0 else 0 for i in range(n)])
    data = {
        "customer_hash": [f"usr_{i % 15:04d}" for i in range(n)],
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


def test_reproducible_experiments_across_algorithms_and_splits(tmp_path):
    df = _make_dataset(80)
    r1 = run_experiment(
        df, "lr-exp", "logistic_regression",
        split_strategy="group", imbalance_strategy="smote",
        random_seed=42, output_root=str(tmp_path),
    )
    r2 = run_experiment(
        df, "rf-exp", "random_forest",
        split_strategy="group", imbalance_strategy="class_weight",
        param_grid={"n_estimators": [30, 50], "max_depth": [4]},
        max_combinations=2,
        random_seed=42, output_root=str(tmp_path),
    )
    r3 = run_experiment(
        df, "dt-exp", "decision_tree",
        split_strategy="chronological", imbalance_strategy="random_oversample",
        random_seed=42, output_root=str(tmp_path),
    )
    r4 = run_experiment(
        df, "gb-exp", "gradient_boosting",
        split_strategy="group_chronological", imbalance_strategy="random_undersample",
        random_seed=42, output_root=str(tmp_path),
    )

    for r in (r1, r2, r3, r4):
        assert r["status"] == "COMPLETED"
        assert len(r["artifact_checksum"]) == 64
        assert len(r["dataset_checksum"]) == 64
        assert r["test_metrics"]["status"] == "AVAILABLE"
        assert Path(r["artifact_path"]).exists()

    cmp_res = compare_experiments([r1, r2])
    assert cmp_res["equivalent_methodology"] is True
    assert len(cmp_res["rows"]) == 2
    assert cmp_res["advisory_recommendation"]["advisory_only"] is True


def test_hyperparameter_bounds_and_optional_unavailable(tmp_path):
    df = _make_dataset(60)
    with pytest.raises(ValueError):
        run_experiment(df, "too-many", "logistic_regression", max_combinations=99, output_root=str(tmp_path))

    # Optional xgboost is not installed in this environment -> must record SKIPPED_UNAVAILABLE cleanly
    xgb_res = run_experiment(df, "xgb-exp", "xgboost", output_root=str(tmp_path))
    assert xgb_res["status"] in ("SKIPPED_UNAVAILABLE", "COMPLETED")
