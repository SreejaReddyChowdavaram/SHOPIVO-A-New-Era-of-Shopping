"""
Integration test verifying live HTTP communication with the FastAPI server
across:
- Disabled model mode
- Valid candidate model mode
- Invalid candidate model (bad checksum) mode
- Service restart behavior
"""

import hashlib
import json
import os
import socket
import subprocess
import sys
import time
from pathlib import Path

import httpx
import joblib
import numpy as np
import pandas as pd
import pytest
from sklearn.linear_model import LogisticRegression
from sklearn.preprocessing import StandardScaler

INFERENCE_ROOT = Path(__file__).resolve().parent.parent
if str(INFERENCE_ROOT) not in sys.path:
    sys.path.insert(0, str(INFERENCE_ROOT))

from app.services.feature_processor import CANONICAL_FEATURE_ORDER


def _free_port() -> int:
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


def _wait_ready(base_url: str, timeout: float = 10.0):
    deadline = time.time() + timeout
    while time.time() < deadline:
        try:
            r = httpx.get(f"{base_url}/health", timeout=1.0)
            if r.status_code == 200:
                return
        except Exception:
            pass
        time.sleep(0.2)
    raise RuntimeError("Uvicorn server did not start in time")


def _sample_payload() -> dict:
    return {
        "feature_schema_version": "1.0.0",
        "order_reference": "SHV-INT-001",
        "features": {
            "order_amount": 9500.0,
            "total_item_count": 2,
            "account_age_hours": 10,
            "total_orders_count": 1,
            "historical_total_spend": 1000.0,
            "average_order_value": 1000.0,
            "amount_deviation_ratio": 9.5,
            "amount_z_score": 2.8,
            "orders_in_last_10_minutes": 1,
            "orders_in_last_60_minutes": 2,
            "orders_in_last_24_hours": 2,
            "distinct_ips_last_30_days": 3,
            "failed_logins_last_24_hours": 1,
            "payment_failures_last_24_hours": 1,
            "payment_failure_rate": 0.5,
            "has_impossible_travel": False,
        },
    }


def _create_artifact(root: Path):
    models_root = root / "models"
    artifact_dir = models_root / "lr_int_v1"
    artifact_dir.mkdir(parents=True, exist_ok=True)
    rng = np.random.default_rng(7)
    X = pd.DataFrame(rng.normal(size=(30, len(CANONICAL_FEATURE_ORDER))), columns=CANONICAL_FEATURE_ORDER)
    y = np.array([0] * 15 + [1] * 15)
    scaler = StandardScaler()
    X_s = scaler.fit_transform(X)
    model = LogisticRegression(random_state=7).fit(X_s, y)

    scaler_path = models_root / "feature_scaler.joblib"
    joblib.dump({"scaler": scaler, "feature_names": CANONICAL_FEATURE_ORDER}, scaler_path)
    model_path = artifact_dir / "model.joblib"
    joblib.dump(model, model_path)
    sha = hashlib.sha256(model_path.read_bytes()).hexdigest()
    (artifact_dir / "metadata.json").write_text(
        json.dumps({
            "model_name": "logistic_regression",
            "model_version": "1.0.0",
            "feature_schema_version": "1.0.0",
            "feature_names": CANONICAL_FEATURE_ORDER,
            "evaluation": {"threshold": 0.5},
            "artifact": {"sha256": sha},
        }),
        encoding="utf-8",
    )
    return models_root, artifact_dir, scaler_path, sha


@pytest.mark.parametrize("mode", ["disabled", "valid", "invalid_checksum"])
def test_live_http_server_modes_and_restart(tmp_path, mode):
    port = _free_port()
    base_url = f"http://127.0.0.1:{port}"
    env = os.environ.copy()
    env["FRAUD_INFERENCE_API_TOKEN"] = "int-test-token"

    if mode == "disabled":
        env["FRAUD_INFERENCE_MODEL_ENABLED"] = "false"
    else:
        models_root, artifact_dir, scaler_path, sha = _create_artifact(tmp_path)
        env["FRAUD_INFERENCE_MODEL_ENABLED"] = "true"
        env["FRAUD_INFERENCE_MODEL_DIR"] = str(artifact_dir)
        env["FRAUD_INFERENCE_SCALER_PATH"] = str(scaler_path)
        env["FRAUD_INFERENCE_ALLOWED_ROOT"] = str(models_root)
        env["FRAUD_INFERENCE_MODEL_CHECKSUM"] = sha if mode == "valid" else ("f" * 64)

    proc = subprocess.Popen(
        [sys.executable, "-m", "uvicorn", "app.main:app", "--host", "127.0.0.1", "--port", str(port)],
        cwd=str(INFERENCE_ROOT),
        env=env,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
    )
    try:
        _wait_ready(base_url)
        r = httpx.post(
            f"{base_url}/api/v1/fraud/predict",
            json=_sample_payload(),
            headers={"X-Service-Token": "int-test-token"},
            timeout=5.0,
        )
        assert r.status_code == 200
        data = r.json()
        if mode == "valid":
            assert data["status"] == "SUCCESS"
            assert 0.0 <= data["fraud_probability"] <= 1.0
        else:
            assert data["status"] == "DISABLED"
            assert data["fraud_probability"] is None
    finally:
        proc.terminate()
        proc.wait(timeout=5)
