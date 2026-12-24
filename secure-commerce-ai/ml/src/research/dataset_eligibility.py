"""
SHOPIVO Sprint 8 — Dataset Quality & Evaluation Eligibility Gate.
Reuses Sprint 7 readiness_analyzer and enforces explicit Sprint 8 eligibility statuses:
- NOT_ELIGIBLE
- TECHNICALLY_ELIGIBLE
- STATISTICALLY_LIMITED
- EVALUATION_READY
Explicitly distinguishes REAL vs SYNTHETIC vs SIMULATED data origins.
"""

from typing import Any, Dict, List

import pandas as pd

from src.data.feature_manifest import ALLOWED_FEATURES, EXCLUDED_COLUMNS, SCHEMA_VERSION
from src.experiments.readiness_analyzer import analyze_dataset_readiness

VALID_ORIGINS = {"REAL", "REAL_PERSISTED", "SYNTHETIC", "SIMULATED", "TEST", "MIXED"}


def evaluate_dataset_eligibility(
    df: pd.DataFrame,
    dataset_version: str = "ds-v1",
    data_origin: str = "REAL_PERSISTED",
    expected_schema_version: str = SCHEMA_VERSION,
) -> Dict[str, Any]:
    origin_raw = str(data_origin or "REAL_PERSISTED").strip().upper()
    if origin_raw not in VALID_ORIGINS:
        raise ValueError(f"Invalid data_origin '{data_origin}'. Must be one of {sorted(VALID_ORIGINS)}.")
    origin = "REAL_PERSISTED" if origin_raw == "REAL" else origin_raw

    readiness = analyze_dataset_readiness(
        df=df,
        dataset_version=dataset_version,
        expected_schema_version=expected_schema_version,
    )
    stats = readiness.get("stats", {})
    total_rows = int(stats.get("total_rows", 0))
    eligible_rows = int(stats.get("eligible_rows", 0))
    fraud_count = int(stats.get("fraud_count", 0))
    legit_count = int(stats.get("legitimate_count", 0))
    label_coverage = float(stats.get("label_coverage_pct", 0.0))

    tech_ready = readiness.get("technical_readiness") == "READY"
    stat_ready = readiness.get("statistical_readiness") == "READY"
    op_ready = readiness.get("operational_readiness") == "READY"

    limitations: List[str] = list(readiness.get("warnings", []))
    if origin != "REAL_PERSISTED":
        limitations.append(
            f"Data origin is {origin}, not real adjudicated production transactions; results are exploratory only."
        )

    # Check invalid labels if target exists
    invalid_labels = 0
    if df is not None and "is_fraud_label" in df.columns and len(df) > 0:
        valid_mask = df["is_fraud_label"].isna() | df["is_fraud_label"].isin([0, 1])
        invalid_labels = int((~valid_mask).sum())
        if invalid_labels > 0:
            limitations.append(f"Detected {invalid_labels} rows with invalid is_fraud_label values.")

    # Explicit Sprint 8 eligibility status (never relax thresholds; never treat technical validity as statistical proof)
    if not tech_ready or eligible_rows < 10 or fraud_count == 0 or legit_count == 0 or invalid_labels > 0:
        eligibility_status = "NOT_ELIGIBLE"
    elif not stat_ready or not op_ready:
        eligibility_status = "STATISTICALLY_LIMITED" if eligible_rows >= 10 else "TECHNICALLY_ELIGIBLE"
    elif origin != "REAL_PERSISTED":
        # Even if technically & statistically sized, synthetic/simulated/test/mixed data cannot be declared real-world EVALUATION_READY
        eligibility_status = "STATISTICALLY_LIMITED"
    else:
        eligibility_status = "EVALUATION_READY"

    if eligible_rows < 10 or fraud_count == 0 or legit_count == 0:
        readiness_status = "INSUFFICIENT_DATA"
    elif invalid_labels > 0 or not tech_ready:
        readiness_status = "DATA_QUALITY_WARNING"
    elif origin != "REAL_PERSISTED" or not stat_ready or not op_ready:
        readiness_status = "READY_FOR_EXPLORATORY_EVALUATION" if eligible_rows >= 30 else "STATISTICALLY_LIMITED"
    else:
        readiness_status = "READY_FOR_HISTORICAL_VALIDATION"

    time_coverage_hours = 0.0
    if df is not None and "evaluated_at" in df.columns and len(df) > 1:
        ts = pd.to_datetime(df["evaluated_at"], errors="coerce").dropna()
        if len(ts) > 1:
            time_coverage_hours = round(float((ts.max() - ts.min()).total_seconds() / 3600.0), 2)

    imbalance_ratio = round(legit_count / fraud_count, 2) if fraud_count > 0 else None

    return {
        "dataset_version": dataset_version,
        "data_origin": origin,
        "schema_version": expected_schema_version,
        "dataset_checksum": readiness.get("dataset_checksum"),
        "eligibility_status": eligibility_status,
        "readiness_status": readiness_status,
        "technical_readiness": readiness.get("technical_readiness"),
        "statistical_readiness": readiness.get("statistical_readiness"),
        "operational_readiness": readiness.get("operational_readiness"),
        "can_train_and_compare_offline": eligibility_status in {"STATISTICALLY_LIMITED", "EVALUATION_READY"},
        "is_real_world_conclusive": eligibility_status == "EVALUATION_READY",
        "stats": {
            **stats,
            "invalid_labels": invalid_labels,
            "time_coverage_hours": time_coverage_hours,
            "imbalance_ratio_legit_per_fraud": imbalance_ratio,
            "allowed_feature_count": len(ALLOWED_FEATURES),
            "excluded_leakage_columns": sorted(EXCLUDED_COLUMNS.keys()),
        },
        "limitations": limitations,
    }
