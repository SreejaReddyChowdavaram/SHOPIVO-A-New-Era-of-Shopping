"""
SHOPIVO Sprint 13 — End-to-End Offline Research Pipeline Validation (SIMULATED Data).
Verifies the full Python pipeline: eligibility -> label quality -> milestones ->
Rule-vs-ML evaluation -> 12 artifacts -> checksum & reproducibility verification.
"""

import sys
from pathlib import Path

import numpy as np
import pandas as pd

ML_ROOT = Path(__file__).resolve().parent.parent
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from run_sprint8_evaluation import build_simulated_benchmark_dataset
from src.research.dataset_eligibility import evaluate_dataset_eligibility
from src.research.dataset_growth import compute_dataset_milestones
from src.research.integrity_verifier import verify_artifact_bundle
from src.research.label_quality import analyze_label_quality
from src.research.report_generator import write_sprint8_artifacts
from src.research.rule_vs_ml_evaluator import run_sprint8_evaluation


def test_end_to_end_research_workflow_on_simulated_data(tmp_path):
    df = build_simulated_benchmark_dataset(n=120, seed=42)
    # Use coprime customer grouping (23) so both classes appear in held-out group split
    df["customer_hash"] = [f"sim_cust_{i % 23:04d}" for i in range(len(df))]
    df["adjudication_outcome"] = np.where(df["is_fraud_label"] == 1, "CONFIRMED_FRAUD", "LEGITIMATE_TRANSACTION")
    df["label_maturity"] = "FINALIZED"
    df["evidence_reference"] = "SIM-EV-1"

    elig = evaluate_dataset_eligibility(df, dataset_version="ds-s13-sim", data_origin="SIMULATED")
    assert elig["data_origin"] == "SIMULATED"
    assert elig["readiness_status"] == "READY_FOR_EXPLORATORY_EVALUATION"
    assert elig["is_real_world_conclusive"] is False

    lq = analyze_label_quality(df)
    assert lq["status"] == "ANALYZED"
    assert lq["label_conflicts"] == 0
    assert lq["evidence_completeness_pct"] == 100.0

    ms = compute_dataset_milestones(df, dataset_version="ds-s13-sim", data_origin="SIMULATED")
    assert all(m["met"] is False for m in ms["milestones"])

    rep = run_sprint8_evaluation(
        df=df,
        dataset_version="ds-s13-sim",
        data_origin="SIMULATED",
        split_strategy="group",
        random_seed=42,
        stability_seeds=[42, 43],
        output_root=str(tmp_path / "s8"),
        experiments_root=str(tmp_path / "exp"),
    )
    assert rep["advisory_only"] is True
    assert rep["not_active"] is True
    assert rep["conclusion"]["answer"] == "INCONCLUSIVE — insufficient evidence"
    assert rep["methodology"]["test_positive_count"] > 0
    assert rep["methodology"]["test_class_representation_sufficient"] is True

    out_dir = write_sprint8_artifacts(rep, output_root=str(tmp_path / "s8"))
    ver = verify_artifact_bundle(out_dir)
    assert ver["integrity_status"] == "VERIFIED"
    assert ver["verified_files"] >= 11
