"""
SHOPIVO Sprint 8 — Evidence-Driven Evaluation, Eligibility, Error Analysis, Privacy, Leakage & Artifact Tests.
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

from run_sprint8_evaluation import build_simulated_benchmark_dataset
from src.data.feature_manifest import ALLOWED_FEATURES
from src.research.dataset_eligibility import evaluate_dataset_eligibility
from src.research.error_analysis import analyze_prediction_errors
from src.research.report_generator import write_sprint8_artifacts
from src.research.rule_vs_ml_evaluator import run_sprint8_evaluation


def test_dataset_eligibility_gates_and_origin_separation():
    # Empty -> NOT_ELIGIBLE
    empty_res = evaluate_dataset_eligibility(pd.DataFrame(), data_origin="REAL")
    assert empty_res["eligibility_status"] == "NOT_ELIGIBLE"
    assert empty_res["is_real_world_conclusive"] is False

    # Small real dataset -> STATISTICALLY_LIMITED
    small_df = build_simulated_benchmark_dataset(n=16, seed=42)
    small_res = evaluate_dataset_eligibility(small_df, data_origin="REAL")
    assert small_res["eligibility_status"] == "STATISTICALLY_LIMITED"
    assert small_res["is_real_world_conclusive"] is False

    # Large SIMULATED dataset -> STATISTICALLY_LIMITED (never EVALUATION_READY)
    sim_df = build_simulated_benchmark_dataset(n=80, seed=42)
    sim_res = evaluate_dataset_eligibility(sim_df, data_origin="SIMULATED")
    assert sim_res["eligibility_status"] == "STATISTICALLY_LIMITED"
    assert sim_res["is_real_world_conclusive"] is False

    # Large REAL dataset -> EVALUATION_READY
    real_res = evaluate_dataset_eligibility(sim_df, data_origin="REAL")
    assert real_res["eligibility_status"] == "EVALUATION_READY"
    assert real_res["is_real_world_conclusive"] is True


def test_error_analysis_excludes_pii():
    df = build_simulated_benchmark_dataset(n=40, seed=7)
    df["customer_email"] = [f"secret{i}@shopivo.test" for i in range(len(df))]
    df["phone_number"] = ["9999999999"] * len(df)
    y_true = df["is_fraud_label"].to_numpy(dtype=int)
    y_rule = (df["rule_risk_score"] >= 50).to_numpy(dtype=int)
    y_ml = y_true.copy()
    y_ml[0] = 1 - y_ml[0]

    err = analyze_prediction_errors(df, y_true, y_rule, y_ml)
    assert err["privacy_safe"] is True
    serialized = json.dumps(err)
    assert "secret0@shopivo.test" not in serialized
    assert "9999999999" not in serialized
    assert "customer_email" not in err["ml_outcome_feature_patterns"]["tp"]["feature_aggregates"]


def test_rule_vs_ml_evaluation_and_12_artifacts(tmp_path):
    df = build_simulated_benchmark_dataset(n=100, seed=42)
    report = run_sprint8_evaluation(
        df=df,
        dataset_version="ds-test-s8",
        data_origin="SIMULATED",
        split_strategy="group",
        random_seed=42,
        stability_seeds=[42, 43],
        output_root=str(tmp_path / "sprint8"),
        experiments_root=str(tmp_path / "experiments"),
    )

    assert report["advisory_only"] is True
    assert report["not_active"] is True
    assert report["conclusion"]["answer"] == "INCONCLUSIVE — insufficient evidence"
    assert report["rule_engine_metrics"]["status"] == "AVAILABLE"
    assert "rule_risk_score" in report["methodology"]["excluded_leakage_columns"]

    algos = {m["algorithm"]: m for m in report["model_comparisons"]}
    assert algos["logistic_regression"]["status"] == "EVALUATED"
    assert algos["random_forest"]["status"] == "EVALUATED"
    # Verify uninstalled optional algo is never fabricated
    if algos["xgboost"]["status"] != "EVALUATED":
        assert algos["xgboost"]["status"] == "NOT_AVAILABLE"
        assert algos["xgboost"]["metrics"] is None

    out_dir = write_sprint8_artifacts(report, output_root=str(tmp_path / "sprint8"))
    expected_12 = [
        "fraud_evaluation_report.json",
        "fraud_evaluation_report.md",
        "fraud_evaluation_report.csv",
        "model_comparison.csv",
        "rule_engine_comparison.csv",
        "error_analysis.json",
        "threshold_analysis.csv",
        "calibration_report.json",
        "dataset_quality_report.json",
        "validation_report.json",
        "experiment_metadata.json",
        "checksum_manifest.json",
    ]
    for fname in expected_12:
        assert (out_dir / fname).exists(), f"Missing Sprint 8 artifact: {fname}"

    # Immutability: writing to the same run_id directory must raise FileExistsError
    with pytest.raises(FileExistsError):
        write_sprint8_artifacts(report, output_root=str(tmp_path / "sprint8"))
