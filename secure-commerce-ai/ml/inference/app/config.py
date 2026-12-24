"""
SHOPIVO ML Inference Service — Environment-Driven Configuration.
No secrets or model paths are hardcoded.
"""

import os
from dataclasses import dataclass
from pathlib import Path


@dataclass(frozen=True)
class InferenceConfig:
    service_name: str = "shopivo-fraud-ml-inference"
    service_version: str = "1.0.0"

    # Security: service-to-service token (must be provided via env var)
    api_token: str = ""
    max_request_bytes: int = 65536  # 64 KB
    rate_limit_per_minute: int = 300

    # Model loading: MUST be explicitly configured — never auto-discovers directories
    model_enabled: bool = False
    model_artifact_dir: str = ""
    scaler_path: str = ""
    expected_checksum: str = ""
    expected_model_version: str = ""
    expected_feature_schema_version: str = "1.0.0"

    # Allowed root directory for model artifacts (path traversal guard)
    allowed_models_root: str = ""

    @classmethod
    def from_env(cls) -> "InferenceConfig":
        default_models_root = str(
            Path(__file__).resolve().parent.parent.parent / "models"
        )
        return cls(
            api_token=os.environ.get("FRAUD_INFERENCE_API_TOKEN", "").strip(),
            max_request_bytes=int(os.environ.get("FRAUD_INFERENCE_MAX_BYTES", "65536")),
            rate_limit_per_minute=int(os.environ.get("FRAUD_INFERENCE_RATE_LIMIT", "300")),
            model_enabled=os.environ.get("FRAUD_INFERENCE_MODEL_ENABLED", "false").lower() == "true",
            model_artifact_dir=os.environ.get("FRAUD_INFERENCE_MODEL_DIR", "").strip(),
            scaler_path=os.environ.get("FRAUD_INFERENCE_SCALER_PATH", "").strip(),
            expected_checksum=os.environ.get("FRAUD_INFERENCE_MODEL_CHECKSUM", "").strip(),
            expected_model_version=os.environ.get("FRAUD_INFERENCE_MODEL_VERSION", "").strip(),
            expected_feature_schema_version=os.environ.get("FRAUD_INFERENCE_SCHEMA_VERSION", "1.0.0").strip(),
            allowed_models_root=os.environ.get("FRAUD_INFERENCE_ALLOWED_ROOT", default_models_root).strip(),
        )
