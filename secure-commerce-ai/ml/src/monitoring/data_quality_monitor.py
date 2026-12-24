"""
SHOPIVO Sprint 9 — Data Quality Monitoring Layer.
Monitors missing values, null rates, invalid/non-finite values, duplicates,
schema mismatches, feature range violations, freshness, and class distribution.
"""

import hashlib
from datetime import datetime, timezone
from typing import Any, Dict, List, Optional

import numpy as np
import pandas as pd

from src.data.feature_manifest import ALLOWED_FEATURES, SCHEMA_VERSION


def monitor_data_quality(
    df: pd.DataFrame,
    dataset_version: str = "ds-v1",
    data_origin: str = "REAL_PERSISTED",
    expected_schema_version: str = SCHEMA_VERSION,
    actual_schema_version: str = SCHEMA_VERSION,
    max_missing_pct: float = 10.0,
    max_staleness_hours: float = 48.0,
    reference_time: Optional[datetime] = None,
) -> Dict[str, Any]:
    now = reference_time or datetime.now(timezone.utc)
    if df is None or len(df) == 0:
        return {
            "status": "NO_DATA",
            "data_quality_score": 0.0,
            "data_origin": data_origin,
            "dataset_version": dataset_version,
            "dataset_checksum": None,
            "total_rows": 0,
            "schema_compatible": actual_schema_version == expected_schema_version,
            "alerts": ["DATA_QUALITY: Dataset is empty (0 rows)."],
            "warnings": [],
            "feature_null_rates": {},
        }

    n = len(df)
    warnings: List[str] = []
    criticals: List[str] = []

    schema_ok = str(actual_schema_version) == str(expected_schema_version)
    if not schema_ok:
        criticals.append(f"SCHEMA_MISMATCH: expected={expected_schema_version}, actual={actual_schema_version}")

    allowed_names = [str(f["name"]) for f in ALLOWED_FEATURES]
    missing_cols = [c for c in allowed_names if c not in df.columns]
    if missing_cols:
        criticals.append(f"MISSING_COLUMNS: {missing_cols}")

    dup_orders = int(df["order_id"].duplicated().sum()) if "order_id" in df.columns else 0
    if dup_orders > 0:
        warnings.append(f"DUPLICATE_RECORDS: {dup_orders} duplicate order_id rows.")

    null_rates: Dict[str, float] = {}
    invalid_values = 0
    range_violations = 0
    for col in allowed_names:
        if col not in df.columns:
            null_rates[col] = 100.0
            continue
        series = df[col]
        if col == "has_impossible_travel":
            null_cnt = int(series.isna().sum())
            valid_bool = series.dropna().isin([True, False, 0, 1, "true", "false", "True", "False"])
            invalid_values += int((~valid_bool).sum())
        else:
            num = pd.to_numeric(series, errors="coerce")
            null_cnt = int(series.isna().sum())
            coerced_nan = int(num.isna().sum()) - null_cnt
            inf_cnt = int(np.isinf(num.dropna()).sum())
            invalid_values += max(0, coerced_nan) + inf_cnt
            if col in ("order_amount", "total_item_count", "account_age_hours", "total_orders_count"):
                range_violations += int((num.dropna() < 0).sum())
            if col == "payment_failure_rate":
                vals = num.dropna()
                range_violations += int(((vals < 0.0) | (vals > 1.0)).sum())

        pct = round(null_cnt / n * 100.0, 2)
        null_rates[col] = pct
        if pct > max_missing_pct:
            warnings.append(f"HIGH_NULL_RATE: {col} null rate {pct}% > {max_missing_pct}%")

    if invalid_values > 0:
        warnings.append(f"INVALID_VALUES: {invalid_values} non-numeric or infinite values detected.")
    if range_violations > 0:
        warnings.append(f"RANGE_VIOLATIONS: {range_violations} out-of-range values detected.")

    # Freshness check
    staleness_hours: Optional[float] = None
    if "evaluated_at" in df.columns:
        ts = pd.to_datetime(df["evaluated_at"], errors="coerce", utc=True).dropna()
        if len(ts) > 0:
            latest = ts.max().to_pydatetime()
            staleness_hours = round(max(0.0, (now - latest).total_seconds() / 3600.0), 2)
            if staleness_hours > max_staleness_hours:
                warnings.append(f"DATA_FRESHNESS: latest record is {staleness_hours}h old (> {max_staleness_hours}h).")

    # Class distribution if labels exist
    class_dist: Dict[str, int] = {}
    if "is_fraud_label" in df.columns:
        labeled = df[df["is_fraud_label"].isin([0, 1])]
        class_dist = {
            "labeled": int(len(labeled)),
            "fraud": int((labeled["is_fraud_label"] == 1).sum()),
            "legitimate": int((labeled["is_fraud_label"] == 0).sum()),
            "unlabeled": int(n - len(labeled)),
        }

    # Score calculation (100 minus bounded penalties)
    score = 100.0
    if not schema_ok or missing_cols:
        score -= 40.0
    avg_null = sum(null_rates.values()) / max(1, len(null_rates))
    score -= min(30.0, avg_null * 1.5)
    score -= min(15.0, (dup_orders / n) * 100.0)
    score -= min(15.0, ((invalid_values + range_violations) / n) * 50.0)
    if staleness_hours is not None and staleness_hours > max_staleness_hours:
        score -= 10.0
    score = round(max(0.0, score), 2)

    status = "CRITICAL" if criticals or score < 60.0 else ("WARNING" if warnings or score < 85.0 else "HEALTHY")
    checksum = hashlib.sha256(df.to_csv(index=False).encode("utf-8")).hexdigest()

    return {
        "status": status,
        "data_quality_score": score,
        "data_origin": data_origin,
        "dataset_version": dataset_version,
        "dataset_checksum": checksum,
        "schema_compatible": schema_ok,
        "total_rows": n,
        "duplicate_orders": dup_orders,
        "invalid_values": invalid_values,
        "range_violations": range_violations,
        "staleness_hours": staleness_hours,
        "class_distribution": class_dist,
        "feature_null_rates": null_rates,
        "criticals": criticals,
        "warnings": warnings,
        "checked_at": now.isoformat(),
    }
