"""
SHOPIVO ML Inference Service — Secure Model Loader.
Enforces:
- Explicit configuration only (never auto-discovers directory)
- Path traversal guard against allowed_models_root
- Metadata validation (name, version, schema version, feature names, threshold)
- SHA-256 checksum verification before loading joblib artifact
- Preprocessing scaler validation
- Safe DISABLED fallback if unconfigured or validation fails
"""

import hashlib
import json
from dataclasses import dataclass
from pathlib import Path
from typing import Any, List, Optional

import joblib

from app.config import InferenceConfig
from app.services.feature_processor import CANONICAL_FEATURE_ORDER, FeatureProcessor
from app.services.metrics_tracker import MetricsTracker
from app.utils.logging_utils import get_logger

logger = get_logger("shopivo_inference.model_loader")


@dataclass
class LoadedModelBundle:
    status: str  # READY | DISABLED | FAILED
    model: Optional[Any] = None
    feature_processor: Optional[FeatureProcessor] = None
    model_name: str = "NONE"
    model_version: str = "0.0.0"
    feature_schema_version: str = "1.0.0"
    threshold: float = 0.5
    checksum: str = ""
    checksum_verified: bool = False
    feature_names: Optional[List[str]] = None
    load_error: Optional[str] = None


class SecureModelLoader:
    """Loads and validates a single explicitly configured ML model artifact."""

    def __init__(self, config: InferenceConfig, metrics: MetricsTracker):
        self.config = config
        self.metrics = metrics

    def load(self) -> LoadedModelBundle:
        if not self.config.model_enabled:
            logger.info("ML inference model loading is DISABLED by configuration.")
            return LoadedModelBundle(
                status="DISABLED",
                feature_schema_version=self.config.expected_feature_schema_version,
            )

        if not self.config.model_artifact_dir or not self.config.scaler_path:
            return self._fail("Model enabled but artifact directory or scaler path is not configured.")

        try:
            artifact_dir = Path(self.config.model_artifact_dir).resolve()
            scaler_file = Path(self.config.scaler_path).resolve()
            allowed_root = Path(self.config.allowed_models_root).resolve()

            # 1. Path traversal guard: only load from allowed root
            if not self._is_within(artifact_dir, allowed_root) or not self._is_within(scaler_file, allowed_root):
                return self._fail("Artifact or scaler path is outside the allowed models root directory.")

            meta_file = artifact_dir / "metadata.json"
            model_file = artifact_dir / "model.joblib"

            if not meta_file.is_file() or not model_file.is_file() or not scaler_file.is_file():
                return self._fail("Required model.joblib, metadata.json, or scaler file is missing.")

            # 2. Parse & validate metadata
            with open(meta_file, "r", encoding="utf-8") as f:
                metadata = json.load(f)

            model_name = str(metadata.get("model_name", "")).strip()
            model_version = str(metadata.get("model_version", "")).strip()
            schema_version = str(metadata.get("feature_schema_version", "")).strip()
            feature_names = metadata.get("feature_names", [])
            recorded_checksum = str(metadata.get("artifact", {}).get("sha256", "")).strip()
            threshold = float(metadata.get("evaluation", {}).get("threshold", 0.5))

            if not model_name or not model_version:
                return self._fail("Metadata missing model_name or model_version.")

            if self.config.expected_model_version and model_version != self.config.expected_model_version:
                return self._fail(
                    f"Model version mismatch: expected {self.config.expected_model_version}, got {model_version}"
                )

            if schema_version != self.config.expected_feature_schema_version:
                return self._fail(
                    f"Feature schema mismatch: expected {self.config.expected_feature_schema_version}, got {schema_version}"
                )

            if list(feature_names) != CANONICAL_FEATURE_ORDER:
                return self._fail("Artifact feature_names do not match canonical Sprint 3A feature schema.")

            if not (0.0 < threshold < 1.0):
                return self._fail(f"Invalid model threshold in metadata: {threshold}")

            # 3. Verify SHA-256 checksum BEFORE loading joblib binary
            actual_checksum = self._compute_sha256(model_file)
            expected_checksum = self.config.expected_checksum or recorded_checksum
            if not expected_checksum:
                return self._fail("No expected SHA-256 checksum available for artifact verification.")
            if actual_checksum.lower() != expected_checksum.lower():
                return self._fail("Artifact SHA-256 checksum verification failed.")

            # 4. Load & validate preprocessing scaler
            scaler_bundle = joblib.load(scaler_file)
            if not isinstance(scaler_bundle, dict) or "scaler" not in scaler_bundle or "feature_names" not in scaler_bundle:
                return self._fail("Invalid scaler bundle format.")
            if list(scaler_bundle["feature_names"]) != CANONICAL_FEATURE_ORDER:
                return self._fail("Scaler feature_names do not match canonical Sprint 3A feature schema.")

            # 5. Load & validate model object
            model = joblib.load(model_file)
            if not hasattr(model, "predict_proba"):
                return self._fail("Loaded model does not support predict_proba().")

            processor = FeatureProcessor(scaler=scaler_bundle["scaler"], feature_names=list(feature_names))

            logger.info(
                "ML model loaded and verified",
                extra={
                    "extra_fields": {
                        "model_name": model_name,
                        "model_version": model_version,
                        "schema_version": schema_version,
                        "threshold": threshold,
                    }
                },
            )
            return LoadedModelBundle(
                status="READY",
                model=model,
                feature_processor=processor,
                model_name=model_name,
                model_version=model_version,
                feature_schema_version=schema_version,
                threshold=threshold,
                checksum=actual_checksum,
                checksum_verified=True,
                feature_names=list(feature_names),
            )
        except Exception as exc:
            return self._fail(f"Unexpected model load failure: {type(exc).__name__}")

    def _fail(self, reason: str) -> LoadedModelBundle:
        self.metrics.record_model_load_failure()
        logger.error("Secure model loading failed: %s", reason)
        return LoadedModelBundle(
            status="DISABLED",
            feature_schema_version=self.config.expected_feature_schema_version,
            checksum_verified=False,
            load_error=reason,
        )

    @staticmethod
    def _is_within(path: Path, root: Path) -> bool:
        try:
            path.relative_to(root)
            return True
        except ValueError:
            return False

    @staticmethod
    def _compute_sha256(path: Path) -> str:
        sha256 = hashlib.sha256()
        with open(path, "rb") as f:
            for chunk in iter(lambda: f.read(8192), b""):
                sha256.update(chunk)
        return sha256.hexdigest()
