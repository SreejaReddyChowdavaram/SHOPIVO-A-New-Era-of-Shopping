"""
SHOPIVO ML Pipeline — Dataset Validator
Validates schema, data quality, label consistency, and class distribution.
"""

import pandas as pd
import numpy as np
from typing import Dict, List, Tuple

from src.utils.config_loader import load_config
from src.utils.logging_utils import setup_logging

logger = setup_logging("shopivo_ml.data.validator")

# Expected CSV columns from SHOPIVO backend export (schema 1.0.0)
EXPECTED_COLUMNS = [
    "order_id",
    "customer_hash",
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
    "rule_risk_score",
    "rule_risk_level",
    "adjudication_outcome",
    "is_fraud_label",
    "is_false_positive_alert",
    "evaluated_at",
]


class ValidationReport:
    """Container for dataset validation results."""

    def __init__(self):
        self.checks: List[Dict] = []
        self.warnings: List[str] = []
        self.errors: List[str] = []
        self.passed = True

    def add_check(self, name: str, status: str, detail: str):
        self.checks.append({"name": name, "status": status, "detail": detail})
        if status == "FAIL":
            self.passed = False
            self.errors.append(f"{name}: {detail}")
        elif status == "WARN":
            self.warnings.append(f"{name}: {detail}")

    def summary(self) -> str:
        lines = ["═══ Dataset Validation Report ═══"]
        for check in self.checks:
            icon = "✓" if check["status"] == "PASS" else ("⚠" if check["status"] == "WARN" else "✗")
            lines.append(f"  {icon} {check['name']}: {check['detail']}")
        lines.append(f"\nOverall: {'PASSED' if self.passed else 'FAILED'}")
        if self.warnings:
            lines.append(f"Warnings: {len(self.warnings)}")
        if self.errors:
            lines.append(f"Errors: {len(self.errors)}")
        return "\n".join(lines)


def validate_dataset(
    df: pd.DataFrame,
    schema_version: str = "unknown",
    config: dict = None,
) -> ValidationReport:
    """
    Run all validation checks on the dataset.

    Args:
        df: Raw dataset DataFrame.
        schema_version: Schema version parsed from CSV header.
        config: Pipeline configuration.

    Returns:
        ValidationReport with all check results.
    """
    if config is None:
        config = load_config()

    report = ValidationReport()

    # 1. Schema version check
    expected = config["dataset"].get("expected_schema_version", "1.0.0")
    if schema_version == expected:
        report.add_check("Schema Version", "PASS", f"v{schema_version}")
    elif schema_version == "unknown":
        report.add_check("Schema Version", "WARN", "Could not parse schema version from CSV header")
    else:
        report.add_check("Schema Version", "FAIL", f"Expected v{expected}, got v{schema_version}")

    # 2. Column presence
    missing_cols = [c for c in EXPECTED_COLUMNS if c not in df.columns]
    extra_cols = [c for c in df.columns if c not in EXPECTED_COLUMNS]
    if not missing_cols:
        report.add_check("Column Schema", "PASS", f"All {len(EXPECTED_COLUMNS)} expected columns present")
    else:
        report.add_check("Column Schema", "FAIL", f"Missing columns: {missing_cols}")
    if extra_cols:
        report.add_check("Extra Columns", "WARN", f"Unexpected columns: {extra_cols}")

    # 3. Row count
    min_samples = config["dataset"].get("min_training_samples", 30)
    n = len(df)
    if n >= min_samples:
        report.add_check("Row Count", "PASS", f"{n} records (minimum {min_samples})")
    elif n > 0:
        report.add_check("Row Count", "WARN", f"Only {n} records — below recommended minimum of {min_samples}")
    else:
        report.add_check("Row Count", "FAIL", "Dataset is empty (0 records)")

    # 4. Duplicate order_ids
    if "order_id" in df.columns:
        dup_count = df["order_id"].duplicated().sum()
        if dup_count == 0:
            report.add_check("Duplicate Orders", "PASS", "No duplicate order_ids")
        else:
            report.add_check("Duplicate Orders", "WARN", f"{dup_count} duplicate order_id(s) found")

    # 5. Target variable validation
    if "is_fraud_label" in df.columns:
        valid_labels = {0, 1, -1}
        actual_labels = set(df["is_fraud_label"].dropna().unique())
        invalid = actual_labels - valid_labels
        if not invalid:
            report.add_check("Target Labels", "PASS", f"Labels: {sorted(actual_labels)}")
        else:
            report.add_check("Target Labels", "FAIL", f"Invalid label values: {invalid}")

        # Exclude unlabeled (-1) for class distribution
        labeled = df[df["is_fraud_label"].isin([0, 1])]
        n_fraud = (labeled["is_fraud_label"] == 1).sum()
        n_legit = (labeled["is_fraud_label"] == 0).sum()
        total_labeled = len(labeled)
        min_pos = config["dataset"].get("min_positive_samples", 5)

        if total_labeled == 0:
            report.add_check("Class Distribution", "FAIL", "No labeled records (all unlabeled)")
        else:
            fraud_pct = n_fraud / total_labeled * 100
            report.add_check(
                "Class Distribution",
                "PASS" if n_fraud >= min_pos else "WARN",
                f"Fraud={n_fraud} ({fraud_pct:.1f}%), Legitimate={n_legit} ({100 - fraud_pct:.1f}%), "
                f"Total labeled={total_labeled}",
            )

        unlabeled = (df["is_fraud_label"] == -1).sum()
        if unlabeled > 0:
            report.add_check("Unlabeled Records", "WARN", f"{unlabeled} unlabeled records (is_fraud_label=-1)")
    else:
        report.add_check("Target Variable", "FAIL", "Column 'is_fraud_label' not found")

    # 6. Missing values in features
    exclude = set(config.get("features", {}).get("exclude_columns", []))
    feature_cols = [c for c in df.columns if c not in exclude]
    missing_summary = {}
    for col in feature_cols:
        n_missing = df[col].isna().sum()
        if n_missing > 0:
            missing_summary[col] = n_missing

    if not missing_summary:
        report.add_check("Missing Values", "PASS", "No missing values in feature columns")
    else:
        total_missing = sum(missing_summary.values())
        report.add_check(
            "Missing Values",
            "WARN",
            f"{total_missing} missing values across {len(missing_summary)} columns: {missing_summary}",
        )

    # 7. Numeric range validation
    if "order_amount" in df.columns:
        neg_amounts = (df["order_amount"] < 0).sum()
        if neg_amounts > 0:
            report.add_check("Negative Amounts", "WARN", f"{neg_amounts} orders with negative amount")
        else:
            report.add_check("Amount Validation", "PASS", "All order_amount values ≥ 0")

    # 8. Label-outcome consistency
    if "adjudication_outcome" in df.columns and "is_fraud_label" in df.columns:
        inconsistent = 0
        for _, row in df.iterrows():
            outcome = row.get("adjudication_outcome", "")
            label = row.get("is_fraud_label", None)
            if outcome == "CONFIRMED_FRAUD" and label != 1:
                inconsistent += 1
            elif outcome in ("LEGITIMATE_TRANSACTION", "FALSE_POSITIVE_ALERT") and label != 0:
                inconsistent += 1
            elif outcome in ("UNVERIFIED", "INSUFFICIENT_EVIDENCE") and label != -1:
                inconsistent += 1
        if inconsistent == 0:
            report.add_check("Label Consistency", "PASS", "All labels match adjudication outcomes")
        else:
            report.add_check("Label Consistency", "FAIL", f"{inconsistent} label-outcome mismatches")

    # 9. PII leakage guard
    if "customer_hash" in df.columns:
        # Verify it looks hashed, not raw email
        sample = df["customer_hash"].dropna().head(10)
        looks_hashed = all(str(v).startswith("usr_") for v in sample)
        if looks_hashed:
            report.add_check("PII Guard", "PASS", "customer_hash values are hashed (usr_*)")
        else:
            report.add_check("PII Guard", "WARN", "customer_hash may contain unhashed PII")

    logger.info("\n%s", report.summary())
    return report


def get_class_distribution(df: pd.DataFrame) -> Dict[str, int]:
    """Return class distribution for the labeled portion of the dataset."""
    if "is_fraud_label" not in df.columns:
        return {}

    labeled = df[df["is_fraud_label"].isin([0, 1])]
    return {
        "total_labeled": len(labeled),
        "fraud": int((labeled["is_fraud_label"] == 1).sum()),
        "legitimate": int((labeled["is_fraud_label"] == 0).sum()),
        "unlabeled": int((df["is_fraud_label"] == -1).sum()),
        "total": len(df),
    }
