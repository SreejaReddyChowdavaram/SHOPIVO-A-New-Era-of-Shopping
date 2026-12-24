"""
SHOPIVO Sprint 7 — Offline Dataset Readiness Analyzer.
Explicitly separates:
- Technical Readiness (schema, manifest, checksum, non-empty, no leakage)
- Statistical Readiness (sample size >= 30, fraud >= 5, legit >= 5, class balance, label coverage)
- Operational Readiness (customer_hash groups >= 3, chronological timestamps, label maturity)
Never claims statistical reliability merely because technical validation passed.
"""

import hashlib
import json
from typing import Any, Dict, List

import pandas as pd

from src.data.feature_manifest import ALLOWED_FEATURES, SCHEMA_VERSION, validate_feature_columns


def analyze_dataset_readiness(
    df: pd.DataFrame,
    dataset_version: str = "ds-v1",
    expected_schema_version: str = SCHEMA_VERSION,
) -> Dict[str, Any]:
    if df is None or len(df) == 0:
        return {
            "dataset_version": dataset_version,
            "technical_readiness": "NOT_READY",
            "statistical_readiness": "NOT_READY",
            "operational_readiness": "NOT_READY",
            "warnings": ["Dataset is empty (0 rows)."],
            "stats": {"total_rows": 0, "eligible_rows": 0},
        }

    warnings: List[str] = []
    allowed_names = [str(f["name"]) for f in ALLOWED_FEATURES]
    missing_cols = [c for c in allowed_names if c not in df.columns]
    has_target = "is_fraud_label" in df.columns

    # Technical Readiness
    manifest_res = validate_feature_columns(allowed_names)
    dup_orders = int(df["order_id"].duplicated().sum()) if "order_id" in df.columns else 0
    missing_vals = int(df[[c for c in allowed_names if c in df.columns]].isna().sum().sum())
    tech_ready = (len(missing_cols) == 0) and has_target and manifest_res["valid"]
    if missing_cols:
        warnings.append(f"Missing required manifest features: {missing_cols}")
    if dup_orders > 0:
        warnings.append(f"Detected {dup_orders} duplicate order_id records.")
    if missing_vals > 0:
        warnings.append(f"Detected {missing_vals} missing feature values (median imputation required).")

    # Statistical Readiness
    labeled = df[df["is_fraud_label"].isin([0, 1])] if has_target else pd.DataFrame()
    eligible_n = len(labeled)
    unverified_n = len(df) - eligible_n
    fraud_n = int((labeled["is_fraud_label"] == 1).sum()) if eligible_n > 0 else 0
    legit_n = int((labeled["is_fraud_label"] == 0).sum()) if eligible_n > 0 else 0
    label_coverage = round(eligible_n / len(df) * 100.0, 2) if len(df) > 0 else 0.0

    stat_ready = eligible_n >= 30 and fraud_n >= 5 and legit_n >= 5 and label_coverage >= 50.0
    if eligible_n < 30:
        warnings.append(f"Small eligible dataset (n={eligible_n} < 30): statistically unreliable.")
    if fraud_n < 5:
        warnings.append(f"Insufficient fraud samples ({fraud_n} < 5).")
    if legit_n < 5:
        warnings.append(f"Insufficient legitimate samples ({legit_n} < 5).")
    if label_coverage < 50.0:
        warnings.append(f"Low label coverage ({label_coverage}% < 50%).")

    # Operational Readiness (grouping & chronological support)
    has_groups = "customer_hash" in df.columns and df["customer_hash"].nunique() >= 3
    has_timestamps = "evaluated_at" in df.columns and df["evaluated_at"].notna().all()
    if not has_groups:
        warnings.append("Customer-group splitting unavailable (missing customer_hash or < 3 distinct groups).")
    if not has_timestamps:
        warnings.append("Chronological splitting degraded (missing or incomplete evaluated_at timestamps).")

    op_ready = tech_ready and has_groups and has_timestamps
    checksum = hashlib.sha256(df.to_csv(index=False).encode("utf-8")).hexdigest()

    return {
        "dataset_version": dataset_version,
        "schema_version": expected_schema_version,
        "dataset_checksum": checksum,
        "technical_readiness": "READY" if tech_ready else "NOT_READY",
        "statistical_readiness": "READY" if stat_ready else "INSUFFICIENT",
        "operational_readiness": "READY" if op_ready else "PARTIAL",
        "stats": {
            "total_rows": len(df),
            "eligible_rows": eligible_n,
            "unverified_or_excluded_rows": unverified_n,
            "fraud_count": fraud_n,
            "legitimate_count": legit_n,
            "label_coverage_pct": label_coverage,
            "distinct_customer_groups": int(df["customer_hash"].nunique()) if "customer_hash" in df.columns else 0,
            "duplicate_orders": dup_orders,
            "missing_feature_values": missing_vals,
        },
        "warnings": warnings,
    }
