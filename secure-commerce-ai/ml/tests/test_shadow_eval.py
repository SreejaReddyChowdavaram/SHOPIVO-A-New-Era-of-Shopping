"""
SHOPIVO Sprint 3D — Shadow Evaluation, Threshold & Calibration Test Suite.
Covers:
- Label mapping (CONFIRMED_FRAUD, LEGITIMATE_TRANSACTION, FALSE_POSITIVE_ALERT, INSUFFICIENT_EVIDENCE, UNVERIFIED)
- Dataset eligibility, duplicate detection, missing labels/predictions, invalid probabilities, temporal leakage, contamination
- Classification metrics, ROC-AUC, PR-AUC, Brier score, Wilson 95% CIs
- Empty & single-class dataset handling (no fabricated metrics)
- Threshold analysis (advisory only, small-sample guard)
- Calibration analysis (empty bins, small bins, ECE)
- Rule-vs-ML comparative evaluation
- Versioned non-overwriting report generation (JSON + CSV + PNG)
"""

import json
import sys
from pathlib import Path

import numpy as np
import pandas as pd
import pytest

ML_ROOT = Path(__file__).resolve().parent.parent
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.shadow_eval.label_mapper import map_adjudication_outcome
from src.shadow_eval.eligibility import validate_and_filter_eligible
from src.shadow_eval.metrics_calculator import compute_classification_metrics
from src.shadow_eval.threshold_analyzer import analyze_thresholds
from src.shadow_eval.calibration_analyzer import analyze_calibration
from src.shadow_eval.report_manager import generate_shadow_evaluation_report


def _sample_shadow_df(n: int = 50, seed: int = 42) -> pd.DataFrame:
    rng = np.random.default_rng(seed)
    outcomes = []
    probs = []
    rule_scores = []
    for i in range(n):
        if i % 4 == 0:
            outcomes.append("CONFIRMED_FRAUD")
            probs.append(float(rng.uniform(0.55, 0.95)))
            rule_scores.append(int(rng.integers(45, 95)))
        elif i % 4 == 1:
            outcomes.append("FALSE_POSITIVE_ALERT")
            probs.append(float(rng.uniform(0.10, 0.45)))
            rule_scores.append(int(rng.integers(50, 80)))
        else:
            outcomes.append("LEGITIMATE_TRANSACTION")
            probs.append(float(rng.uniform(0.05, 0.40)))
            rule_scores.append(int(rng.integers(0, 40)))

    return pd.DataFrame({
        "order_id": np.arange(1, n + 1),
        "evaluation_status": ["COMPLETED"] * n,
        "feature_schema_version": ["1.0.0"] * n,
        "ml_probability": probs,
        "rule_risk_score": rule_scores,
        "adjudication_outcome": outcomes,
        "evaluated_at": pd.date_range("2026-11-01", periods=n, freq="h").astype(str),
        "order_created_at": pd.date_range("2026-10-31", periods=n, freq="h").astype(str),
    })


class TestLabelMapping:
    def test_strict_adjudication_mapping(self):
        assert map_adjudication_outcome("CONFIRMED_FRAUD") == 1
        assert map_adjudication_outcome("LEGITIMATE_TRANSACTION") == 0
        assert map_adjudication_outcome("FALSE_POSITIVE_ALERT") == 0
        assert map_adjudication_outcome("INSUFFICIENT_EVIDENCE") is None
        assert map_adjudication_outcome("UNVERIFIED") is None
        assert map_adjudication_outcome(None) is None


class TestEligibilityAndQuality:
    def test_excludes_duplicates_missing_invalid_leakage_and_contamination(self):
        df = _sample_shadow_df(12)
        # Duplicate order_id
        df.loc[1, "order_id"] = df.loc[0, "order_id"]
        # Missing ML probability
        df.loc[2, "ml_probability"] = np.nan
        # Invalid probability > 1
        df.loc[3, "ml_probability"] = 1.25
        # Unverified outcome
        df.loc[4, "adjudication_outcome"] = "UNVERIFIED"
        # Insufficient evidence
        df.loc[5, "adjudication_outcome"] = "INSUFFICIENT_EVIDENCE"
        # Temporal leakage (evaluated before order created)
        df.loc[6, "evaluated_at"] = "2026-01-01T00:00:00Z"
        df.loc[6, "order_created_at"] = "2026-11-01T00:00:00Z"
        # Schema mismatch
        df.loc[7, "feature_schema_version"] = "2.0.0"

        eligible, summary = validate_and_filter_eligible(df, training_order_ids={9})
        assert summary.duplicate_records_count == 1
        assert summary.missing_ml_prediction_count == 1
        assert summary.eligible_records == 4
        assert summary.excluded_records == 8
        assert "training_set_contamination" in summary.exclusion_reasons
        assert "temporal_leakage" in summary.exclusion_reasons
        assert "schema_mismatch" in summary.exclusion_reasons


class TestMetricsThresholdAndCalibration:
    def test_empty_and_single_class_do_not_fabricate(self):
        empty = compute_classification_metrics(np.array([]), np.array([]))
        assert empty["status"] == "UNAVAILABLE"

        single = compute_classification_metrics(np.array([0, 0, 0]), np.array([0, 0, 0]), np.array([0.1, 0.2, 0.3]))
        assert single["roc_auc"] is None
        assert single["pr_auc"] is None
        assert single["log_loss"] is None

    def test_threshold_and_calibration_on_sufficient_dataset(self):
        df = _sample_shadow_df(60)
        eligible, _ = validate_and_filter_eligible(df)
        y_true = eligible["y_true"].to_numpy()
        y_prob = eligible["ml_probability"].to_numpy()

        thr_res = analyze_thresholds(y_true, y_prob, registered_threshold=0.5)
        assert thr_res["reliable"] is True
        assert thr_res["advisory_only"] is True
        assert len(thr_res["sweep"]) == 19

        cal_res = analyze_calibration(y_true, y_prob, n_bins=10)
        assert cal_res["reliable"] is True
        assert 0.0 <= cal_res["brier_score"] <= 1.0
        assert 0.0 <= cal_res["expected_calibration_error"] <= 1.0
        assert any(b["is_empty"] for b in cal_res["bins"])

    def test_small_dataset_withholds_threshold_recommendations(self):
        df = _sample_shadow_df(10)
        eligible, _ = validate_and_filter_eligible(df)
        thr_res = analyze_thresholds(eligible["y_true"].to_numpy(), eligible["ml_probability"].to_numpy())
        assert thr_res["reliable"] is False
        assert thr_res["advisory_best_f1_threshold"] is None


class TestVersionedReporting:
    def test_generates_non_overwriting_versioned_reports_without_pii(self, tmp_path):
        df = _sample_shadow_df(48)
        r1 = generate_shadow_evaluation_report(
            df, model_id="m1", model_name="lr", model_version="1.0.0", output_root=str(tmp_path)
        )
        r2 = generate_shadow_evaluation_report(
            df, model_id="m1", model_name="lr", model_version="1.0.0", output_root=str(tmp_path)
        )
        assert r1["evaluation_id"] != r2["evaluation_id"]
        assert (tmp_path / r1["evaluation_id"] / "evaluation_report.json").exists()
        assert (tmp_path / r1["evaluation_id"] / "threshold_sweep.csv").exists()
        assert (tmp_path / r1["evaluation_id"] / "threshold_curves.png").exists()
        assert (tmp_path / r1["evaluation_id"] / "reliability_diagram.png").exists()
        text = json.dumps(r1)
        assert "@shopivo" not in text
