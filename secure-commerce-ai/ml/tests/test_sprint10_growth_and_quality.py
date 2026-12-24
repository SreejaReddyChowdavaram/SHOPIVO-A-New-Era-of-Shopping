"""
SHOPIVO Sprint 10 — Dataset Growth, Milestones & Label Quality Tests.
"""

import sys
from pathlib import Path

import pandas as pd

ML_ROOT = Path(__file__).resolve().parent.parent
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from run_sprint8_evaluation import build_simulated_benchmark_dataset
from src.research.dataset_growth import compute_dataset_milestones


def test_milestones_empty_dataset():
    res = compute_dataset_milestones(pd.DataFrame(), data_origin="REAL")
    assert res["advisory_only"] is True
    assert res["not_deployment_permission"] is True
    assert res["eligibility_status"] == "NOT_ELIGIBLE"
    assert all(m["met"] is False for m in res["milestones"])
    assert res["milestones"][0]["records_progress_pct"] == 0.0
    assert res["milestones"][0]["remaining_records"] == 30


def test_milestones_distinguish_simulated_from_real_and_class_requirements():
    df = build_simulated_benchmark_dataset(n=120, seed=42)
    df["adjudication_outcome"] = df["is_fraud_label"].map({1: "CONFIRMED_FRAUD", 0: "LEGITIMATE_TRANSACTION"})
    df["evidence_reference"] = "EV-1"

    sim_res = compute_dataset_milestones(df, data_origin="SIMULATED")
    assert sim_res["data_origin"] == "SIMULATED"
    assert all(m["met"] is False for m in sim_res["milestones"])  # Simulated never counts as real milestone met

    real_res = compute_dataset_milestones(df, data_origin="REAL")
    assert real_res["milestones"][0]["met"] is True
    assert real_res["milestones"][1]["met"] is True
    assert real_res["milestones"][2]["met"] is False
    assert real_res["milestones"][2]["remaining_records"] == 180

    # Independent class requirement: 40 legit rows with 0 fraud rows must NOT meet Milestone 1
    no_fraud = df[df["is_fraud_label"] == 0].head(40).copy()
    no_fraud_res = compute_dataset_milestones(no_fraud, data_origin="REAL")
    assert no_fraud_res["milestones"][0]["met"] is False
    assert no_fraud_res["milestones"][0]["fraud_progress_pct"] == 0.0
