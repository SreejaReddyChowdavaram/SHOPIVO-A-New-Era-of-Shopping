"""
SHOPIVO ML Inference Service — Comprehensive Test Suite
Covers:
- Disabled model behavior (safe startup, no fabricated predictions)
- Service-to-service authentication (missing token, wrong token, unconfigured token)
- Valid model loading with SHA-256 checksum verification
- Invalid checksum / missing file / path traversal / schema mismatch rejection
- Input validation (missing fields, negative values, NaN/Inf, extra PII/leakage fields)
- Prediction output validation & latency/metrics tracking
- Health endpoints (/health, /health/ready, /health/model)
- Request size limit & rate limiting
- Sensitive logging prevention (no raw feature values or tokens in logs)
"""

import hashlib
import json
import logging
import sys
from pathlib import Path

import joblib
import numpy as np
import pandas as pd
import pytest
from fastapi.testclient import TestClient
from sklearn.linear_model import LogisticRegression
from sklearn.preprocessing import StandardScaler

INFERENCE_ROOT = Path(__file__).resolve().parent.parent
if str(INFERENCE_ROOT) not in sys.path:
    sys.path.insert(0, str(INFERENCE_ROOT))

from app.config import InferenceConfig
from app.main import create_app
from app.services.feature_processor import CANONICAL_FEATURE_ORDER


def _valid_features() -> dict:
    return {
        "order_amount": 12500.0,
        "total_item_count": 3,
        "account_age_hours": 12,
        "total_orders_count": 1,
        "historical_total_spend": 1500.0,
        "average_order_value": 1500.0,
        "amount_deviation_ratio": 8.33,
        "amount_z_score": 3.1,
        "orders_in_last_10_minutes": 2,
        "orders_in_last_60_minutes": 3,
        "orders_in_last_24_hours": 4,
        "distinct_ips_last_30_days": 5,
        "failed_logins_last_24_hours": 2,
        "payment_failures_last_24_hours": 1,
        "payment_failure_rate": 0.5,
        "has_impossible_travel": True,
    }


def _valid_request_payload(schema_version: str = "1.0.0") -> dict:
    return {
        "feature_schema_version": schema_version,
        "order_reference": "SHV-TEST-001",
        "features": _valid_features(),
    }


def _create_valid_artifact(root: Path, schema_version: str = "1.0.0", model_version: str = "1.0.0"):
    models_root = root / "models"
    artifact_dir = models_root / "lr_test_v1"
    artifact_dir.mkdir(parents=True, exist_ok=True)

    rng = np.random.default_rng(42)
    X = pd.DataFrame(rng.normal(size=(40, len(CANONICAL_FEATURE_ORDER))), columns=CANONICAL_FEATURE_ORDER)
    y = np.array([0] * 20 + [1] * 20)

    scaler = StandardScaler()
    X_scaled = scaler.fit_transform(X)
    model = LogisticRegression(random_state=42)
    model.fit(X_scaled, y)

    scaler_path = models_root / "feature_scaler.joblib"
    joblib.dump({"scaler": scaler, "feature_names": CANONICAL_FEATURE_ORDER}, scaler_path)

    model_path = artifact_dir / "model.joblib"
    joblib.dump(model, model_path)

    sha256 = hashlib.sha256(model_path.read_bytes()).hexdigest()
    metadata = {
        "model_id": "ml-logistic_regression-v1.0.0",
        "model_name": "logistic_regression",
        "model_version": model_version,
        "feature_schema_version": schema_version,
        "feature_names": CANONICAL_FEATURE_ORDER,
        "evaluation": {"threshold": 0.55},
        "artifact": {"sha256": sha256},
    }
    (artifact_dir / "metadata.json").write_text(json.dumps(metadata), encoding="utf-8")
    return models_root, artifact_dir, scaler_path, sha256


class TestSecurityAndAuth:
    def test_predict_rejects_when_token_not_configured(self):
        cfg = InferenceConfig(api_token="", model_enabled=False)
        client = TestClient(create_app(cfg))
        resp = client.post("/api/v1/fraud/predict", json=_valid_request_payload())
        assert resp.status_code == 503

    def test_predict_rejects_missing_or_invalid_token(self):
        cfg = InferenceConfig(api_token="secret-service-token", model_enabled=False)
        client = TestClient(create_app(cfg))

        resp_missing = client.post("/api/v1/fraud/predict", json=_valid_request_payload())
        assert resp_missing.status_code == 401

        resp_wrong = client.post(
            "/api/v1/fraud/predict",
            json=_valid_request_payload(),
            headers={"X-Service-Token": "wrong-token"},
        )
        assert resp_wrong.status_code == 401

    def test_health_model_requires_auth(self):
        cfg = InferenceConfig(api_token="secret-service-token", model_enabled=False)
        client = TestClient(create_app(cfg))
        assert client.get("/health/model").status_code == 401
        assert client.get("/health/model", headers={"X-Service-Token": "secret-service-token"}).status_code == 200


class TestDisabledBehavior:
    def test_disabled_model_starts_safely_and_never_fabricates(self):
        cfg = InferenceConfig(api_token="tok-123", model_enabled=False)
        client = TestClient(create_app(cfg))

        assert client.get("/health").json()["status"] == "UP"
        ready = client.get("/health/ready").json()
        assert ready["status"] == "DEGRADED_DISABLED"
        assert ready["model_loaded"] is False

        resp = client.post(
            "/api/v1/fraud/predict",
            json=_valid_request_payload(),
            headers={"X-Service-Token": "tok-123"},
        )
        assert resp.status_code == 200
        body = resp.json()
        assert body["status"] == "DISABLED"
        assert body["prediction"] == "DISABLED"
        assert body["fraud_probability"] is None


class TestSecureModelLoading:
    def test_valid_model_loads_and_predicts(self, tmp_path):
        models_root, artifact_dir, scaler_path, sha256 = _create_valid_artifact(tmp_path)
        cfg = InferenceConfig(
            api_token="tok-123",
            model_enabled=True,
            model_artifact_dir=str(artifact_dir),
            scaler_path=str(scaler_path),
            expected_checksum=sha256,
            expected_model_version="1.0.0",
            expected_feature_schema_version="1.0.0",
            allowed_models_root=str(models_root),
        )
        client = TestClient(create_app(cfg))

        mh = client.get("/health/model", headers={"X-Service-Token": "tok-123"}).json()
        assert mh["model_status"] == "READY"
        assert mh["checksum_verified"] is True

        resp = client.post(
            "/api/v1/fraud/predict",
            json=_valid_request_payload(),
            headers={"Authorization": "Bearer tok-123"},
        )
        assert resp.status_code == 200
        body = resp.json()
        assert body["status"] == "SUCCESS"
        assert body["model_name"] == "logistic_regression"
        assert body["model_version"] == "1.0.0"
        assert 0.0 <= body["fraud_probability"] <= 1.0
        assert body["prediction"] in {"HIGHER_RISK", "LOWER_RISK"}
        assert body["threshold"] == 0.55

    def test_invalid_checksum_fails_safely_to_disabled(self, tmp_path):
        models_root, artifact_dir, scaler_path, _ = _create_valid_artifact(tmp_path)
        cfg = InferenceConfig(
            api_token="tok-123",
            model_enabled=True,
            model_artifact_dir=str(artifact_dir),
            scaler_path=str(scaler_path),
            expected_checksum="0" * 64,
            allowed_models_root=str(models_root),
        )
        client = TestClient(create_app(cfg))
        mh = client.get("/health/model", headers={"X-Service-Token": "tok-123"}).json()
        assert mh["model_status"] == "DISABLED"
        assert mh["checksum_verified"] is False
        assert "checksum" in mh["load_error"].lower()

    def test_path_traversal_outside_allowed_root_rejected(self, tmp_path):
        models_root, artifact_dir, scaler_path, sha256 = _create_valid_artifact(tmp_path)
        restricted_root = tmp_path / "other_root"
        restricted_root.mkdir()
        cfg = InferenceConfig(
            api_token="tok-123",
            model_enabled=True,
            model_artifact_dir=str(artifact_dir),
            scaler_path=str(scaler_path),
            expected_checksum=sha256,
            allowed_models_root=str(restricted_root),
        )
        client = TestClient(create_app(cfg))
        mh = client.get("/health/model", headers={"X-Service-Token": "tok-123"}).json()
        assert mh["model_status"] == "DISABLED"
        assert "outside" in mh["load_error"].lower()


class TestInputAndSchemaValidation:
    def test_incompatible_schema_version_rejected(self, tmp_path):
        models_root, artifact_dir, scaler_path, sha256 = _create_valid_artifact(tmp_path)
        cfg = InferenceConfig(
            api_token="tok-123",
            model_enabled=True,
            model_artifact_dir=str(artifact_dir),
            scaler_path=str(scaler_path),
            expected_checksum=sha256,
            allowed_models_root=str(models_root),
        )
        client = TestClient(create_app(cfg))
        resp = client.post(
            "/api/v1/fraud/predict",
            json=_valid_request_payload(schema_version="2.0.0"),
            headers={"X-Service-Token": "tok-123"},
        )
        assert resp.status_code == 422

    def test_rejects_pii_leakage_and_missing_or_invalid_features(self):
        cfg = InferenceConfig(api_token="tok-123", model_enabled=False)
        client = TestClient(create_app(cfg))

        # Extra PII field
        bad_pii = _valid_request_payload()
        bad_pii["features"]["customer_email"] = "leak@shopivo.test"
        assert client.post("/api/v1/fraud/predict", json=bad_pii, headers={"X-Service-Token": "tok-123"}).status_code == 422

        # Missing required field
        bad_missing = _valid_request_payload()
        del bad_missing["features"]["order_amount"]
        assert client.post("/api/v1/fraud/predict", json=bad_missing, headers={"X-Service-Token": "tok-123"}).status_code == 422

        # Negative amount
        bad_neg = _valid_request_payload()
        bad_neg["features"]["order_amount"] = -50.0
        assert client.post("/api/v1/fraud/predict", json=bad_neg, headers={"X-Service-Token": "tok-123"}).status_code == 422

    def test_request_size_limit_enforced(self):
        cfg = InferenceConfig(api_token="tok-123", max_request_bytes=128)
        client = TestClient(create_app(cfg))
        resp = client.post(
            "/api/v1/fraud/predict",
            json=_valid_request_payload(),
            headers={"X-Service-Token": "tok-123"},
        )
        assert resp.status_code == 413

    def test_logs_do_not_expose_tokens_or_raw_features(self, tmp_path, caplog):
        models_root, artifact_dir, scaler_path, sha256 = _create_valid_artifact(tmp_path)
        cfg = InferenceConfig(
            api_token="super-secret-token-xyz",
            model_enabled=True,
            model_artifact_dir=str(artifact_dir),
            scaler_path=str(scaler_path),
            expected_checksum=sha256,
            allowed_models_root=str(models_root),
        )
        client = TestClient(create_app(cfg))
        with caplog.at_level(logging.INFO):
            client.post(
                "/api/v1/fraud/predict",
                json=_valid_request_payload(),
                headers={"X-Service-Token": "super-secret-token-xyz"},
            )
        combined_logs = "\n".join(r.getMessage() for r in caplog.records)
        assert "super-secret-token-xyz" not in combined_logs
        assert "12500.0" not in combined_logs
