"""
SHOPIVO ML Inference Service — Pydantic Request & Response Schemas.
Reuses exact Sprint 3A transaction-time feature definitions (schema v1.0.0).
Rejects unknown/extra fields (e.g., PII, rule scores, labels) via extra='forbid'.
"""

from datetime import datetime, timezone
from typing import Dict, Optional
from pydantic import BaseModel, ConfigDict, Field, field_validator


EXPECTED_FEATURE_SCHEMA_VERSION = "1.0.0"


class FraudFeaturePayload(BaseModel):
    """
    Strictly transaction-time features matching Sprint 3A schema v1.0.0.
    Excludes PII (customer_email, customer_hash), post-order labels, and rule scores.
    """

    model_config = ConfigDict(extra="forbid")

    order_amount: float = Field(..., ge=0.0, le=100_000_000.0)
    total_item_count: int = Field(..., ge=0, le=100_000)
    account_age_hours: int = Field(..., ge=0, le=10_000_000)
    total_orders_count: int = Field(..., ge=0, le=1_000_000)
    historical_total_spend: float = Field(..., ge=0.0, le=1_000_000_000.0)
    average_order_value: float = Field(..., ge=0.0, le=100_000_000.0)
    amount_deviation_ratio: float = Field(..., ge=0.0, le=100_000.0)
    amount_z_score: Optional[float] = Field(default=None, ge=-1000.0, le=1000.0)
    orders_in_last_10_minutes: int = Field(..., ge=0, le=100_000)
    orders_in_last_60_minutes: int = Field(..., ge=0, le=100_000)
    orders_in_last_24_hours: int = Field(..., ge=0, le=1_000_000)
    distinct_ips_last_30_days: int = Field(..., ge=0, le=100_000)
    failed_logins_last_24_hours: int = Field(..., ge=0, le=100_000)
    payment_failures_last_24_hours: int = Field(..., ge=0, le=100_000)
    payment_failure_rate: float = Field(..., ge=0.0, le=1.0)
    has_impossible_travel: bool = Field(...)

    @field_validator("order_amount", "historical_total_spend", "average_order_value", "amount_deviation_ratio", "payment_failure_rate")
    @classmethod
    def check_finite_float(cls, v: float) -> float:
        import math
        if not math.isfinite(v):
            raise ValueError("Feature value must be finite")
        return v

    @field_validator("amount_z_score")
    @classmethod
    def check_optional_finite(cls, v: Optional[float]) -> Optional[float]:
        import math
        if v is not None and not math.isfinite(v):
            raise ValueError("amount_z_score must be finite when provided")
        return v


class FraudPredictRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    feature_schema_version: str = Field(..., min_length=1, max_length=32)
    order_reference: Optional[str] = Field(default=None, max_length=64)
    features: FraudFeaturePayload


class FraudPredictResponse(BaseModel):
    status: str  # SUCCESS | DISABLED | ERROR
    model_name: str
    model_version: str
    feature_schema_version: str
    fraud_probability: Optional[float] = None
    threshold: Optional[float] = None
    prediction: str  # HIGHER_RISK | LOWER_RISK | DISABLED
    latency_ms: float
    evaluated_at: str

    @classmethod
    def disabled(cls, schema_version: str, latency_ms: float = 0.0) -> "FraudPredictResponse":
        return cls(
            status="DISABLED",
            model_name="NONE",
            model_version="0.0.0",
            feature_schema_version=schema_version,
            fraud_probability=None,
            threshold=None,
            prediction="DISABLED",
            latency_ms=round(latency_ms, 2),
            evaluated_at=datetime.now(timezone.utc).isoformat(),
        )


class HealthResponse(BaseModel):
    status: str
    service: str
    version: str


class ReadinessResponse(BaseModel):
    status: str
    model_status: str
    model_loaded: bool
    feature_schema_version: str


class ModelHealthResponse(BaseModel):
    service_status: str
    python_version: str
    model_status: str
    model_loaded: bool
    model_name: str
    loaded_model_version: str
    feature_schema_version: str
    checksum_verified: bool
    load_error: Optional[str] = None
    metrics: Dict[str, float]
