"""
SHOPIVO Sprint 3D — Rule-vs-ML Comparative Evaluator & Versioned Report Generator.
Evaluates Rule Engine (rule_risk_score >= 50) and ML Model on the exact same
adjudicated sample, generates JSON/CSV/PNG reports, and never modifies thresholds
or model registry state.
"""

import json
import uuid
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, Optional, Set

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np
import pandas as pd

from src.shadow_eval.calibration_analyzer import analyze_calibration
from src.shadow_eval.eligibility import EligibilitySummary, validate_and_filter_eligible
from src.shadow_eval.label_mapper import LABEL_MAP
from src.shadow_eval.metrics_calculator import compute_classification_metrics
from src.shadow_eval.threshold_analyzer import analyze_thresholds

RULE_ALERT_THRESHOLD = 50  # HIGH (>=50) or CRITICAL (>=75) in FraudDetectionServiceImpl


def compare_rule_and_ml(
    eligible_df: pd.DataFrame,
    registered_threshold: float = 0.5,
    min_reliable_samples: int = 30,
) -> Dict[str, Any]:
    """Compare Rule Engine and ML Model on the exact same eligible dataset."""
    if len(eligible_df) == 0:
        return {
            "status": "UNAVAILABLE",
            "reason": "No eligible adjudicated shadow evaluations available.",
            "sufficient_sample": False,
        }

    y_true = eligible_df["y_true"].to_numpy(dtype=int)
    y_prob = eligible_df["ml_probability"].to_numpy(dtype=float)
    rule_scores = eligible_df["rule_risk_score"].to_numpy(dtype=int)

    # Authoritative rule classification adapter (score >= 50 => flagged high-risk)
    y_rule = (rule_scores >= RULE_ALERT_THRESHOLD).astype(int)
    y_ml = (y_prob >= registered_threshold).astype(int)

    rule_metrics = compute_classification_metrics(y_true, y_rule)
    ml_metrics = compute_classification_metrics(y_true, y_ml, y_prob=y_prob)

    rule_cm = rule_metrics["confusion_matrix"]
    ml_cm = ml_metrics["confusion_matrix"]

    agree_count = int((y_rule == y_ml).sum())
    disagree_count = int((y_rule != y_ml).sum())
    rule_high_ml_low = int(((y_rule == 1) & (y_ml == 0)).sum())
    rule_low_ml_high = int(((y_rule == 0) & (y_ml == 1)).sum())
    n = len(y_true)

    fraud_n = int((y_true == 1).sum())
    sufficient = n >= min_reliable_samples and fraud_n >= 5 and (n - fraud_n) >= 5

    prec_delta = round(ml_metrics["precision"] - rule_metrics["precision"], 4)
    rec_delta = round(ml_metrics["recall"] - rule_metrics["recall"], 4)
    f1_delta = round(ml_metrics["f1"] - rule_metrics["f1"], 4)
    fp_delta = ml_cm["fp"] - rule_cm["fp"]
    fn_delta = ml_cm["fn"] - rule_cm["fn"]

    return {
        "status": "AVAILABLE",
        "sufficient_sample": sufficient,
        "rule_classification_mapping": f"rule_risk_score >= {RULE_ALERT_THRESHOLD} (HIGH/CRITICAL => 1, LOW/MEDIUM => 0)",
        "ml_threshold_used": registered_threshold,
        "rule_metrics": rule_metrics,
        "ml_metrics": ml_metrics,
        "metric_deltas": {
            "precision_delta": prec_delta,
            "recall_delta": rec_delta,
            "f1_delta": f1_delta,
            "false_positive_delta": fp_delta,
            "false_negative_delta": fn_delta,
        },
        "agreement": {
            "agreement_count": agree_count,
            "disagreement_count": disagree_count,
            "agreement_rate": round(agree_count / n * 100.0, 2),
            "disagreement_rate": round(disagree_count / n * 100.0, 2),
            "rule_high_ml_low": rule_high_ml_low,
            "rule_low_ml_high": rule_low_ml_high,
        },
        "observations": {
            "ml_improved_precision": prec_delta > 0 if sufficient else None,
            "ml_improved_recall": rec_delta > 0 if sufficient else None,
            "ml_improved_f1": f1_delta > 0 if sufficient else None,
            "ml_reduced_false_positives": fp_delta < 0 if sufficient else None,
            "ml_reduced_false_negatives": fn_delta < 0 if sufficient else None,
            "note": (
                "Comparative metrics computed on sufficient sample."
                if sufficient
                else "Insufficient sample size or minority class count for definitive rule-vs-ML conclusions."
            ),
        },
    }


def generate_shadow_evaluation_report(
    df: pd.DataFrame,
    model_id: str,
    model_name: str,
    model_version: str,
    model_checksum: str = "",
    feature_schema_version: str = "1.0.0",
    dataset_version: str = "shadow-v1",
    registered_threshold: float = 0.5,
    output_root: str = "reports/shadow_evaluations",
    training_order_ids: Optional[Set[Any]] = None,
) -> Dict[str, Any]:
    """
    Run the complete Sprint 3D shadow evaluation, threshold sensitivity,
    and calibration pipeline and save versioned non-overwriting artifacts.
    """
    now = datetime.now(timezone.utc)
    eval_id = f"eval_{now.strftime('%Y%m%dT%H%M%SZ')}_{uuid.uuid4().hex[:8]}"
    out_dir = Path(output_root) / eval_id
    out_dir.mkdir(parents=True, exist_ok=True)

    eligible_df, eligibility = validate_and_filter_eligible(
        df,
        expected_schema_version=feature_schema_version,
        training_order_ids=training_order_ids,
    )

    comparison = compare_rule_and_ml(eligible_df, registered_threshold=registered_threshold)

    if len(eligible_df) > 0:
        y_true = eligible_df["y_true"].to_numpy(dtype=int)
        y_prob = eligible_df["ml_probability"].to_numpy(dtype=float)
    else:
        y_true = np.array([], dtype=int)
        y_prob = np.array([], dtype=float)

    thresholds = analyze_thresholds(y_true, y_prob, registered_threshold=registered_threshold)
    calibration = analyze_calibration(y_true, y_prob)

    limitations = []
    if eligibility.eligible_records < 30:
        limitations.append(f"Small sample size: {eligibility.eligible_records} eligible records (minimum 30 recommended).")
    if eligibility.fraud_count < 5:
        limitations.append(f"Low confirmed fraud count: {eligibility.fraud_count} fraud records.")
    if eligibility.label_coverage_percentage < 50.0:
        limitations.append(f"Low label coverage: {eligibility.label_coverage_percentage}% of shadow evaluations are adjudicated.")
    if not limitations:
        limitations.append("Observational shadow evaluation only; no automated threshold or model activation applied.")

    report = {
        "evaluation_id": eval_id,
        "evaluation_version": "1.0.0",
        "evaluated_at": now.isoformat(),
        "model_id": model_id,
        "model_name": model_name,
        "model_version": model_version,
        "model_checksum": model_checksum,
        "feature_schema_version": feature_schema_version,
        "dataset_version": dataset_version,
        "label_mapping": LABEL_MAP,
        "dataset_quality": eligibility.to_dict(),
        "comparison": comparison,
        "thresholds": thresholds,
        "calibration": calibration,
        "limitations": limitations,
    }

    # Save versioned JSON report (no PII)
    (out_dir / "evaluation_report.json").write_text(
        json.dumps(report, indent=2, default=str), encoding="utf-8"
    )

    # Save threshold sweep CSV if available
    if thresholds.get("sweep"):
        pd.DataFrame(thresholds["sweep"]).to_csv(out_dir / "threshold_sweep.csv", index=False)

    # Save plots only when sufficient data exists (no misleading graphs)
    if len(y_true) >= 2 and len(np.unique(y_true)) >= 2:
        _save_threshold_plot(thresholds["sweep"], out_dir / "threshold_curves.png")
        _save_reliability_plot(calibration["bins"], out_dir / "reliability_diagram.png")

    return report


def _save_threshold_plot(sweep: list, path: Path):
    df = pd.DataFrame(sweep)
    fig, ax = plt.subplots(figsize=(8, 5))
    ax.plot(df["threshold"], df["precision"], label="Precision", linewidth=2)
    ax.plot(df["threshold"], df["recall"], label="Recall", linewidth=2)
    ax.plot(df["threshold"], df["f1"], label="F1", linewidth=2)
    ax.plot(df["threshold"], df["false_positive_rate"], label="FPR", linestyle="--", linewidth=2)
    ax.set_xlabel("Threshold")
    ax.set_ylabel("Score")
    ax.set_title("Threshold Sensitivity Analysis", fontweight="bold")
    ax.legend()
    ax.grid(alpha=0.3)
    fig.tight_layout()
    fig.savefig(path, dpi=150)
    plt.close(fig)


def _save_reliability_plot(bins: list, path: Path):
    valid = [b for b in bins if not b["is_empty"]]
    if not valid:
        return
    preds = [b["mean_predicted_prob"] for b in valid]
    obs = [b["observed_fraud_rate"] for b in valid]
    fig, ax = plt.subplots(figsize=(6, 6))
    ax.plot([0, 1], [0, 1], "k--", alpha=0.5, label="Perfect Calibration")
    ax.plot(preds, obs, "o-", linewidth=2, label="ML Model")
    ax.set_xlabel("Mean Predicted Probability")
    ax.set_ylabel("Observed Fraud Rate")
    ax.set_title("Reliability Diagram", fontweight="bold")
    ax.legend()
    ax.grid(alpha=0.3)
    fig.tight_layout()
    fig.savefig(path, dpi=150)
    plt.close(fig)
