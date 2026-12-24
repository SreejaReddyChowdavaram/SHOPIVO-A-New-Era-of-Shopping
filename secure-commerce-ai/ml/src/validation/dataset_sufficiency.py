"""
SHOPIVO Sprint 12 — Research Dataset Sufficiency & Statistical Readiness Analyzer.

Produces evidence-driven readiness statuses without labeling a dataset READY
solely because total row count exceeds a threshold.
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import Any, Dict, List, Optional

import pandas as pd


@dataclass
class SufficiencyConfig:
    min_total_samples: int = 50
    min_positive_samples: int = 10
    min_negative_samples: int = 20
    min_label_coverage_pct: float = 70.0
    min_temporal_span_days: float = 7.0
    min_distinct_customers: int = 5
    advanced_min_samples: int = 200
    advanced_min_positives: int = 30


def analyze_dataset_sufficiency(
    df: Optional[pd.DataFrame],
    config: Optional[SufficiencyConfig] = None,
) -> Dict[str, Any]:
    cfg = config or SufficiencyConfig()
    if df is None or len(df) == 0:
        return {
            "status": "NO_DATA",
            "total_samples": 0,
            "positive_samples": 0,
            "negative_samples": 0,
            "label_coverage_pct": 0.0,
            "reasons": ["Dataset is empty (0 rows)."],
            "thresholds": cfg.__dict__,
        }

    n = len(df)
    reasons: List[str] = []

    has_target = "is_fraud_label" in df.columns
    labeled = df[df["is_fraud_label"].isin([0, 1])] if has_target else pd.DataFrame()
    labeled_n = len(labeled)
    pos_n = int((labeled["is_fraud_label"] == 1).sum()) if labeled_n > 0 else 0
    neg_n = int((labeled["is_fraud_label"] == 0).sum()) if labeled_n > 0 else 0
    coverage_pct = round(labeled_n * 100.0 / n, 2) if n > 0 else 0.0

    dup_count = int(df["transaction_ref"].duplicated().sum()) if "transaction_ref" in df.columns else 0
    distinct_customers = int(df["customer_hash"].nunique()) if "customer_hash" in df.columns else 0
    distinct_merchants = int(df["merchant_hash"].nunique()) if "merchant_hash" in df.columns else 0

    temporal_span_days = 0.0
    if "transaction_created_at" in df.columns:
        ts = pd.to_datetime(df["transaction_created_at"], utc=True, errors="coerce").dropna()
        if len(ts) >= 2:
            temporal_span_days = round((ts.max() - ts.min()).total_seconds() / 86400.0, 2)

    group_leakage_risk = ("customer_hash" not in df.columns) or (distinct_customers < cfg.min_distinct_customers)

    # Priority-ordered evidence-driven status determination
    if dup_count > 0:
        status = "DATA_QUALITY_ISSUES"
        reasons.append(f"Detected {dup_count} duplicate transaction_ref records.")
    elif coverage_pct < cfg.min_label_coverage_pct:
        status = "INSUFFICIENT_LABELS"
        reasons.append(f"Label coverage {coverage_pct}% < {cfg.min_label_coverage_pct}%.")
    elif labeled_n < cfg.min_total_samples:
        status = "INSUFFICIENT_DATA"
        reasons.append(f"Labeled sample count {labeled_n} < {cfg.min_total_samples}.")
    elif pos_n < cfg.min_positive_samples:
        status = "INSUFFICIENT_POSITIVE_SAMPLES"
        reasons.append(f"Positive fraud samples {pos_n} < {cfg.min_positive_samples}.")
    elif neg_n < cfg.min_negative_samples:
        status = "INSUFFICIENT_NEGATIVE_SAMPLES"
        reasons.append(f"Negative legitimate samples {neg_n} < {cfg.min_negative_samples}.")
    elif temporal_span_days < cfg.min_temporal_span_days:
        status = "TEMPORAL_COVERAGE_INSUFFICIENT"
        reasons.append(f"Temporal span {temporal_span_days} days < {cfg.min_temporal_span_days} days.")
    elif group_leakage_risk:
        status = "GROUP_LEAKAGE_RISK"
        reasons.append(f"Distinct customers {distinct_customers} < {cfg.min_distinct_customers} for group-safe splitting.")
    elif labeled_n >= cfg.advanced_min_samples and pos_n >= cfg.advanced_min_positives:
        status = "READY_FOR_ADVANCED_VALIDATION"
    else:
        status = "READY_FOR_RESEARCH"

    return {
        "status": status,
        "total_samples": n,
        "labeled_samples": labeled_n,
        "positive_samples": pos_n,
        "negative_samples": neg_n,
        "label_coverage_pct": coverage_pct,
        "duplicate_samples": dup_count,
        "distinct_customers": distinct_customers,
        "distinct_merchants": distinct_merchants,
        "temporal_span_days": temporal_span_days,
        "group_leakage_risk": group_leakage_risk,
        "split_adequacy": {
            "train_est": int(labeled_n * 0.70),
            "val_est": int(labeled_n * 0.15),
            "test_est": int(labeled_n * 0.15),
        },
        "reasons": reasons,
        "thresholds": cfg.__dict__,
    }
