"""
SHOPIVO ML Inference Service — Feature Processor.
Applies identical preprocessing to Sprint 3A training pipeline:
- Exact feature ordering
- Missing-value imputation with Sprint 3A defaults
- Boolean encoding (0/1)
- StandardScaler transformation
"""

from typing import Dict, List
import numpy as np
import pandas as pd

from app.schemas.fraud import FraudFeaturePayload

# Exact 16 features produced by Sprint 3A FeatureEngineer (schema v1.0.0)
CANONICAL_FEATURE_ORDER: List[str] = [
    "order_amount",
    "total_item_count",
    "account_age_hours",
    "total_orders_count",
    "historical_total_spend",
    "average_order_value",
    "amount_deviation_ratio",
    "amount_z_score",
    "orders_in_last_10_minutes",
    "orders_in_last_60_minutes",
    "orders_in_last_24_hours",
    "distinct_ips_last_30_days",
    "failed_logins_last_24_hours",
    "payment_failures_last_24_hours",
    "payment_failure_rate",
    "has_impossible_travel",
]

MISSING_DEFAULTS: Dict[str, float] = {
    "order_amount": 0.0,
    "total_item_count": 1,
    "account_age_hours": 0,
    "total_orders_count": 0,
    "historical_total_spend": 0.0,
    "average_order_value": 0.0,
    "amount_deviation_ratio": 1.0,
    "amount_z_score": 0.0,
    "orders_in_last_10_minutes": 0,
    "orders_in_last_60_minutes": 0,
    "orders_in_last_24_hours": 0,
    "distinct_ips_last_30_days": 1,
    "failed_logins_last_24_hours": 0,
    "payment_failures_last_24_hours": 0,
    "payment_failure_rate": 0.0,
    "has_impossible_travel": 0,
}


class FeatureProcessor:
    """Transforms validated FraudFeaturePayload into scaled DataFrame matching training."""

    def __init__(self, scaler, feature_names: List[str]):
        self.scaler = scaler
        self.feature_names = feature_names

    def transform(self, payload: FraudFeaturePayload) -> pd.DataFrame:
        raw = payload.model_dump()

        # Boolean encoding identical to Sprint 3A
        raw["has_impossible_travel"] = 1 if raw.get("has_impossible_travel") else 0

        # Missing-value handling identical to Sprint 3A
        row = {}
        for col in self.feature_names:
            val = raw.get(col)
            if val is None or (isinstance(val, float) and not np.isfinite(val)):
                val = MISSING_DEFAULTS.get(col, 0.0)
            row[col] = float(val)

        df = pd.DataFrame([row], columns=self.feature_names)
        scaled = self.scaler.transform(df[self.feature_names])
        return pd.DataFrame(scaled, columns=self.feature_names)
