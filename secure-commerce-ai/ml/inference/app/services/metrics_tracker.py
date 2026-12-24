"""
SHOPIVO ML Inference Service — Thread-Safe Observability Metrics Tracker.
Tracks request counts, successes, failures, latency, and model load failures.
"""

import threading
from typing import Dict


class MetricsTracker:
    def __init__(self):
        self._lock = threading.Lock()
        self.prediction_requests: int = 0
        self.successful_predictions: int = 0
        self.failed_predictions: int = 0
        self.disabled_predictions: int = 0
        self.model_load_failures: int = 0
        self.total_latency_ms: float = 0.0

    def record_success(self, latency_ms: float):
        with self._lock:
            self.prediction_requests += 1
            self.successful_predictions += 1
            self.total_latency_ms += latency_ms

    def record_disabled(self, latency_ms: float):
        with self._lock:
            self.prediction_requests += 1
            self.disabled_predictions += 1
            self.total_latency_ms += latency_ms

    def record_failure(self, latency_ms: float = 0.0):
        with self._lock:
            self.prediction_requests += 1
            self.failed_predictions += 1
            self.total_latency_ms += latency_ms

    def record_model_load_failure(self):
        with self._lock:
            self.model_load_failures += 1

    def snapshot(self) -> Dict[str, float]:
        with self._lock:
            avg_latency = (
                round(self.total_latency_ms / self.prediction_requests, 2)
                if self.prediction_requests > 0
                else 0.0
            )
            return {
                "prediction_requests": float(self.prediction_requests),
                "successful_predictions": float(self.successful_predictions),
                "failed_predictions": float(self.failed_predictions),
                "disabled_predictions": float(self.disabled_predictions),
                "model_load_failures": float(self.model_load_failures),
                "avg_latency_ms": avg_latency,
            }
