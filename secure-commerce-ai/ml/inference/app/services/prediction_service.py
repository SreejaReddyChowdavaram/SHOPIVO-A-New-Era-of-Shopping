"""
SHOPIVO ML Inference Service — Prediction Service.
Executes validated model inference with latency tracking and safe DISABLED handling.
"""

import time
from datetime import datetime, timezone

from app.schemas.fraud import FraudPredictRequest, FraudPredictResponse
from app.services.metrics_tracker import MetricsTracker
from app.services.model_loader import LoadedModelBundle
from app.utils.logging_utils import get_logger

logger = get_logger("shopivo_inference.prediction")


class PredictionService:
    def __init__(self, bundle: LoadedModelBundle, metrics: MetricsTracker):
        self.bundle = bundle
        self.metrics = metrics

    def predict(self, request: FraudPredictRequest) -> FraudPredictResponse:
        start = time.perf_counter()

        # Schema compatibility check
        if request.feature_schema_version != self.bundle.feature_schema_version:
            elapsed = (time.perf_counter() - start) * 1000.0
            self.metrics.record_failure(elapsed)
            raise ValueError(
                f"Incompatible feature_schema_version '{request.feature_schema_version}'. "
                f"Expected '{self.bundle.feature_schema_version}'."
            )

        # Safe disabled behavior — never fabricate predictions
        if self.bundle.status != "READY" or self.bundle.model is None or self.bundle.feature_processor is None:
            elapsed = (time.perf_counter() - start) * 1000.0
            self.metrics.record_disabled(elapsed)
            logger.info(
                "Prediction requested while model DISABLED",
                extra={"extra_fields": {"order_reference": request.order_reference}},
            )
            return FraudPredictResponse.disabled(
                schema_version=self.bundle.feature_schema_version,
                latency_ms=elapsed,
            )

        try:
            X = self.bundle.feature_processor.transform(request.features)
            proba = float(self.bundle.model.predict_proba(X)[0, 1])
            proba = max(0.0, min(1.0, proba))
            label = "HIGHER_RISK" if proba >= self.bundle.threshold else "LOWER_RISK"
            elapsed = round((time.perf_counter() - start) * 1000.0, 2)

            self.metrics.record_success(elapsed)
            logger.info(
                "Inference completed",
                extra={
                    "extra_fields": {
                        "order_reference": request.order_reference,
                        "model_name": self.bundle.model_name,
                        "model_version": self.bundle.model_version,
                        "prediction": label,
                        "latency_ms": elapsed,
                    }
                },
            )

            return FraudPredictResponse(
                status="SUCCESS",
                model_name=self.bundle.model_name,
                model_version=self.bundle.model_version,
                feature_schema_version=self.bundle.feature_schema_version,
                fraud_probability=round(proba, 6),
                threshold=self.bundle.threshold,
                prediction=label,
                latency_ms=elapsed,
                evaluated_at=datetime.now(timezone.utc).isoformat(),
            )
        except Exception as exc:
            elapsed = (time.perf_counter() - start) * 1000.0
            self.metrics.record_failure(elapsed)
            logger.error("Inference execution error: %s", type(exc).__name__)
            raise RuntimeError("Inference execution failed") from exc
