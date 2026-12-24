"""
SHOPIVO Sprint 3D — Evaluation Dataset Eligibility Validator.
Filters shadow evaluation + adjudicated records, detects duplicates,
missing predictions/labels, schema mismatches, invalid probabilities/scores,
temporal leakage, and training-set contamination.
"""

import math
from dataclasses import dataclass, field
from typing import Any, Dict, List, Optional, Set, Tuple

import pandas as pd

from src.shadow_eval.label_mapper import map_adjudication_outcome


@dataclass
class EligibilitySummary:
    total_shadow_evaluations: int = 0
    completed_shadow_evaluations: int = 0
    adjudicated_records: int = 0
    eligible_records: int = 0
    excluded_records: int = 0
    fraud_count: int = 0
    legitimate_count: int = 0
    fraud_percentage: float = 0.0
    legitimate_percentage: float = 0.0
    missing_ml_prediction_count: int = 0
    missing_rule_score_count: int = 0
    duplicate_records_count: int = 0
    label_coverage_percentage: float = 0.0
    exclusion_reasons: Dict[str, int] = field(default_factory=dict)

    def to_dict(self) -> Dict[str, Any]:
        return {
            "total_shadow_evaluations": self.total_shadow_evaluations,
            "completed_shadow_evaluations": self.completed_shadow_evaluations,
            "adjudicated_records": self.adjudicated_records,
            "eligible_records": self.eligible_records,
            "excluded_records": self.excluded_records,
            "fraud_count": self.fraud_count,
            "legitimate_count": self.legitimate_count,
            "fraud_percentage": self.fraud_percentage,
            "legitimate_percentage": self.legitimate_percentage,
            "missing_ml_prediction_count": self.missing_ml_prediction_count,
            "missing_rule_score_count": self.missing_rule_score_count,
            "duplicate_records_count": self.duplicate_records_count,
            "label_coverage_percentage": self.label_coverage_percentage,
            "exclusion_reasons": self.exclusion_reasons,
        }


def validate_and_filter_eligible(
    df: pd.DataFrame,
    expected_schema_version: str = "1.0.0",
    training_order_ids: Optional[Set[Any]] = None,
) -> Tuple[pd.DataFrame, EligibilitySummary]:
    """
    Validate raw shadow evaluation records joined with adjudication outcomes.
    Returns (eligible_df, EligibilitySummary).
    """
    summary = EligibilitySummary()
    if df is None or len(df) == 0:
        return pd.DataFrame(), summary

    summary.total_shadow_evaluations = len(df)
    seen_orders: Set[Any] = set()
    eligible_rows: List[Dict[str, Any]] = []

    def _exclude(reason: str):
        summary.excluded_records += 1
        summary.exclusion_reasons[reason] = summary.exclusion_reasons.get(reason, 0) + 1

    for _, row in df.iterrows():
        status = str(row.get("evaluation_status", "COMPLETED")).strip().upper()
        if status == "COMPLETED":
            summary.completed_shadow_evaluations += 1
        else:
            _exclude(f"non_completed_status:{status}")
            continue

        order_id = row.get("order_id")
        if pd.isna(order_id):
            _exclude("missing_order_id")
            continue

        if order_id in seen_orders:
            summary.duplicate_records_count += 1
            _exclude("duplicate_order_id")
            continue
        seen_orders.add(order_id)

        # Training contamination check
        if training_order_ids and order_id in training_order_ids:
            _exclude("training_set_contamination")
            continue

        # Schema version check
        schema_ver = row.get("feature_schema_version")
        if pd.notna(schema_ver) and str(schema_ver).strip() != expected_schema_version:
            _exclude("schema_mismatch")
            continue

        # ML probability check
        prob = row.get("ml_probability")
        if pd.isna(prob):
            summary.missing_ml_prediction_count += 1
            _exclude("missing_ml_probability")
            continue
        try:
            prob_f = float(prob)
            if not math.isfinite(prob_f) or prob_f < 0.0 or prob_f > 1.0:
                _exclude("invalid_ml_probability")
                continue
        except (TypeError, ValueError):
            _exclude("invalid_ml_probability")
            continue

        # Rule score check
        rule_score = row.get("rule_risk_score")
        if pd.isna(rule_score):
            summary.missing_rule_score_count += 1
            _exclude("missing_rule_score")
            continue
        try:
            rule_score_i = int(rule_score)
            if rule_score_i < 0 or rule_score_i > 100:
                _exclude("invalid_rule_score")
                continue
        except (TypeError, ValueError):
            _exclude("invalid_rule_score")
            continue

        # Temporal leakage check (if timestamps provided)
        eval_at = row.get("evaluated_at")
        order_at = row.get("order_created_at")
        if pd.notna(eval_at) and pd.notna(order_at):
            try:
                if pd.to_datetime(eval_at) < pd.to_datetime(order_at):
                    _exclude("temporal_leakage")
                    continue
            except Exception:
                pass

        # Adjudication label mapping
        outcome = row.get("adjudication_outcome")
        label = map_adjudication_outcome(None if pd.isna(outcome) else str(outcome))
        if label is None:
            _exclude("unverified_or_missing_adjudication")
            continue

        summary.adjudicated_records += 1
        rec = row.to_dict()
        rec["y_true"] = label
        rec["ml_probability"] = prob_f
        rec["rule_risk_score"] = rule_score_i
        eligible_rows.append(rec)

    eligible_df = pd.DataFrame(eligible_rows)
    summary.eligible_records = len(eligible_df)
    if summary.eligible_records > 0:
        summary.fraud_count = int((eligible_df["y_true"] == 1).sum())
        summary.legitimate_count = int((eligible_df["y_true"] == 0).sum())
        summary.fraud_percentage = round(summary.fraud_count / summary.eligible_records * 100.0, 2)
        summary.legitimate_percentage = round(summary.legitimate_count / summary.eligible_records * 100.0, 2)

    if summary.total_shadow_evaluations > 0:
        summary.label_coverage_percentage = round(
            summary.eligible_records / summary.total_shadow_evaluations * 100.0, 2
        )

    return eligible_df, summary
