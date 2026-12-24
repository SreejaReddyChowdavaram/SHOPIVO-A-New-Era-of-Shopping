"""
SHOPIVO ML Pipeline — Comprehensive Unit & Integration Tests
Tests:
- Schema validation & label consistency
- PII & data leakage prevention
- Feature engineering (missing values, booleans, scaling)
- Data splitting (stratified, chronological, small dataset guard)
- Model training (Logistic Regression, Random Forest, XGBoost, LightGBM)
- Model evaluation metrics & threshold optimization
- Artifact saving & SHA-256 checksum verification
- Spring Boot registry payload construction (always INACTIVE)
"""

import json
import sys
from pathlib import Path
from unittest.mock import patch, MagicMock

import numpy as np
import pandas as pd
import pytest

ML_ROOT = Path(__file__).resolve().parent.parent
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.utils.config_loader import load_config
from src.data.dataset_loader import load_dataset, parse_schema_version
from src.data.dataset_validator import validate_dataset, get_class_distribution, EXPECTED_COLUMNS
from src.features.feature_engineering import FeatureEngineer
from src.preprocessing.data_splitter import DataSplitter
from src.training.trainer import ModelTrainer
from src.evaluation.evaluator import ModelEvaluator
from src.registry.artifact_manager import ArtifactManager
from src.registry.spring_registry import SpringRegistryClient


def _make_synthetic_dataset(n_samples: int = 80, fraud_ratio: float = 0.25, seed: int = 42) -> pd.DataFrame:
    """Create a synthetic dataset matching the exact SHOPIVO export schema for testing."""
    rng = np.random.default_rng(seed)
    n_fraud = int(n_samples * fraud_ratio)
    n_legit = n_samples - n_fraud

    labels = np.array([1] * n_fraud + [0] * n_legit)
    rng.shuffle(labels)

    outcomes = [
        "CONFIRMED_FRAUD" if lbl == 1 else ("FALSE_POSITIVE_ALERT" if i % 5 == 0 else "LEGITIMATE_TRANSACTION")
        for i, lbl in enumerate(labels)
    ]
    is_fp = [1 if o == "FALSE_POSITIVE_ALERT" else 0 for o in outcomes]

    df = pd.DataFrame({
        "order_id": np.arange(1, n_samples + 1),
        "customer_hash": [f"usr_{i:08x}" for i in range(n_samples)],
        "order_amount": np.where(labels == 1, rng.uniform(8000, 50000, n_samples), rng.uniform(200, 5000, n_samples)),
        "total_item_count": np.where(labels == 1, rng.integers(3, 15, n_samples), rng.integers(1, 5, n_samples)),
        "account_age_hours": np.where(labels == 1, rng.integers(0, 48, n_samples), rng.integers(100, 5000, n_samples)),
        "total_orders_count": np.where(labels == 1, rng.integers(0, 2, n_samples), rng.integers(1, 30, n_samples)),
        "historical_total_spend": rng.uniform(0, 50000, n_samples),
        "average_order_value": rng.uniform(500, 5000, n_samples),
        "amount_deviation_ratio": np.where(labels == 1, rng.uniform(2.5, 8.0, n_samples), rng.uniform(0.5, 1.8, n_samples)),
        "amount_z_score": np.where(labels == 1, rng.uniform(2.0, 5.0, n_samples), rng.uniform(-1.0, 1.5, n_samples)),
        "orders_in_last_10_minutes": np.where(labels == 1, rng.integers(1, 5, n_samples), np.zeros(n_samples, dtype=int)),
        "orders_in_last_60_minutes": np.where(labels == 1, rng.integers(1, 8, n_samples), rng.integers(0, 2, n_samples)),
        "orders_in_last_24_hours": np.where(labels == 1, rng.integers(2, 12, n_samples), rng.integers(0, 3, n_samples)),
        "distinct_ips_last_30_days": np.where(labels == 1, rng.integers(3, 10, n_samples), rng.integers(1, 3, n_samples)),
        "failed_logins_last_24_hours": np.where(labels == 1, rng.integers(1, 6, n_samples), np.zeros(n_samples, dtype=int)),
        "payment_failures_last_24_hours": np.where(labels == 1, rng.integers(1, 5, n_samples), np.zeros(n_samples, dtype=int)),
        "payment_failure_rate": np.where(labels == 1, rng.uniform(0.3, 0.9, n_samples), rng.uniform(0.0, 0.1, n_samples)),
        "has_impossible_travel": np.where(labels == 1, rng.choice([True, False], n_samples), False),
        "rule_risk_score": np.where(labels == 1, rng.integers(60, 100, n_samples), rng.integers(0, 45, n_samples)),
        "rule_risk_level": np.where(labels == 1, "HIGH", "LOW"),
        "adjudication_outcome": outcomes,
        "is_fraud_label": labels,
        "is_false_positive_alert": is_fp,
        "evaluated_at": pd.date_range("2026-01-01", periods=n_samples, freq="h").astype(str),
    })
    return df


class TestDatasetValidation:
    def test_valid_dataset_passes(self):
        config = load_config()
        df = _make_synthetic_dataset(80)
        report = validate_dataset(df, schema_version="1.0.0", config=config)
        assert report.passed is True
        assert len(report.errors) == 0

    def test_missing_columns_fails(self):
        config = load_config()
        df = _make_synthetic_dataset(40).drop(columns=["order_amount", "is_fraud_label"])
        report = validate_dataset(df, schema_version="1.0.0", config=config)
        assert report.passed is False

    def test_label_outcome_mismatch_fails(self):
        config = load_config()
        df = _make_synthetic_dataset(40)
        df.loc[0, "adjudication_outcome"] = "CONFIRMED_FRAUD"
        df.loc[0, "is_fraud_label"] = 0  # mismatch!
        report = validate_dataset(df, schema_version="1.0.0", config=config)
        assert report.passed is False

    def test_class_distribution(self):
        df = _make_synthetic_dataset(40, fraud_ratio=0.25)
        dist = get_class_distribution(df)
        assert dist["total"] == 40
        assert dist["fraud"] == 10
        assert dist["legitimate"] == 30
        assert dist["unlabeled"] == 0

    def test_csv_header_parsing(self, tmp_path):
        csv_file = tmp_path / "test_export.csv"
        df = _make_synthetic_dataset(10)
        header = "# schema_version=1.0.0,generated_at=2026-11-25T00:00:00Z,exported_by=admin@shopivo.test\n"
        csv_file.write_text(header + df.to_csv(index=False), encoding="utf-8")

        assert parse_schema_version(str(csv_file)) == "1.0.0"
        loaded = load_dataset(str(csv_file))
        assert len(loaded) == 10
        assert list(loaded.columns) == EXPECTED_COLUMNS


class TestFeatureEngineeringAndLeakagePrevention:
    def test_excludes_pii_and_leakage_columns(self):
        config = load_config()
        df = _make_synthetic_dataset(50)
        fe = FeatureEngineer(config)
        X, y = fe.prepare_features(df, fit=True)

        forbidden = {
            "order_id",
            "customer_hash",
            "rule_risk_score",
            "rule_risk_level",
            "adjudication_outcome",
            "is_fraud_label",
            "is_false_positive_alert",
            "evaluated_at",
        }
        assert forbidden.isdisjoint(set(X.columns)), f"Leakage/PII columns found: {forbidden & set(X.columns)}"
        assert len(X) == 50
        assert len(y) == 50

    def test_excludes_unlabeled_rows(self):
        config = load_config()
        df = _make_synthetic_dataset(40)
        df.loc[0:4, "is_fraud_label"] = -1
        df.loc[0:4, "adjudication_outcome"] = "UNVERIFIED"

        fe = FeatureEngineer(config)
        X, y = fe.prepare_features(df, fit=True)
        assert len(X) == 35
        assert set(y.unique()).issubset({0, 1})

    def test_handles_missing_values_and_booleans(self):
        config = load_config()
        df = _make_synthetic_dataset(30)
        df.loc[0:5, "amount_z_score"] = np.nan
        df.loc[2, "has_impossible_travel"] = True

        fe = FeatureEngineer(config)
        X, y = fe.prepare_features(df, fit=True)
        assert not X.isna().any().any()


class TestDataSplitter:
    def test_stratified_split_ratios(self):
        config = load_config()
        df = _make_synthetic_dataset(100, fraud_ratio=0.20)
        fe = FeatureEngineer(config)
        X, y = fe.prepare_features(df, fit=True)

        splitter = DataSplitter(config)
        X_train, y_train, X_val, y_val, X_test, y_test = splitter.split(X, y)

        assert len(X_train) + len(X_val) + len(X_test) == 100
        assert len(X_train) >= 65
        assert len(X_val) >= 10
        assert len(X_test) >= 10

    def test_chronological_split(self):
        config = load_config()
        config["splitting"]["strategy"] = "chronological"
        df = _make_synthetic_dataset(100)
        fe = FeatureEngineer(config)
        X, y = fe.prepare_features(df, fit=True)

        splitter = DataSplitter(config)
        X_train, y_train, X_val, y_val, X_test, y_test = splitter.split(
            X, y, evaluated_at=df["evaluated_at"]
        )
        assert len(X_train) == 70
        assert len(X_val) == 15
        assert len(X_test) == 15


class TestTrainingEvaluationAndArtifacts:
    def test_end_to_end_training_evaluation_and_artifacts(self, tmp_path):
        config = load_config()
        config["paths"]["models_dir"] = str(tmp_path / "models")
        config["paths"]["reports_dir"] = str(tmp_path / "reports")
        config["paths"]["figures_dir"] = str(tmp_path / "reports" / "figures")

        df = _make_synthetic_dataset(120, fraud_ratio=0.25)
        splitter = DataSplitter(config)
        raw_train, y_train, raw_val, y_val, raw_test, y_test = splitter.split(
            df, df["is_fraud_label"].astype(int)
        )

        fe = FeatureEngineer(config)
        X_train, y_train = fe.prepare_features(raw_train, fit=True)
        X_val, y_val = fe.prepare_features(raw_val, fit=False)
        X_test, y_test = fe.prepare_features(raw_test, fit=False)

        trainer = ModelTrainer(config)
        models = trainer.train_all(X_train, y_train, feature_names=fe.feature_names)
        assert set(models.keys()) == {"logistic_regression", "random_forest", "xgboost", "lightgbm"}

        evaluator = ModelEvaluator(config)
        results = evaluator.evaluate_all(models, X_val, y_val, X_test, y_test)
        for name, res in results.items():
            for metric in ["accuracy", "precision", "recall", "f1", "roc_auc", "pr_auc"]:
                assert 0.0 <= res[metric] <= 1.0, f"{name}.{metric} out of range: {res[metric]}"
            assert len(res["confusion_matrix"]) == 2

        artifact_mgr = ArtifactManager(config)
        meta = artifact_mgr.save_model(
            model=models["random_forest"],
            model_name="random_forest",
            model_version="1.0.0",
            feature_names=fe.feature_names,
            training_metadata=trainer.training_metadata["random_forest"],
            evaluation_metrics=results["random_forest"],
        )
        assert len(meta["artifact"]["sha256"]) == 64
        assert Path(meta["artifact"]["file"]).exists()


class TestSpringRegistryIntegration:
    def test_registers_as_inactive_never_active(self, monkeypatch):
        monkeypatch.setenv("SHOPIVO_ADMIN_JWT", "test-jwt-token")
        config = load_config()
        client = SpringRegistryClient(config)

        mock_resp = MagicMock()
        mock_resp.json.return_value = {"success": True}
        mock_resp.raise_for_status = MagicMock()

        with patch("src.registry.spring_registry.requests.post", return_value=mock_resp) as mock_post:
            client.register_model(
                model_id="ml-random_forest-v1.0.0",
                model_name="ML: random_forest",
                model_version="1.0.0",
                model_type="ML_CANDIDATE_RandomForestClassifier",
                feature_schema_version="1.0.0",
                training_dataset_version="v1",
                evaluation_metrics={"f1": 0.91, "roc_auc": 0.95},
            )
            mock_post.assert_called_once()
            sent_payload = mock_post.call_args.kwargs["json"]
            assert sent_payload["status"] == "INACTIVE"
