"""
SHOPIVO Sprint 12 — Dataset Origin, Readiness Statuses & Test-Class Safeguards Tests.
"""

import sys
from pathlib import Path

import pandas as pd

ML_ROOT = Path(__file__).resolve().parent.parent
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from run_sprint8_evaluation import build_simulated_benchmark_dataset
from src.research.dataset_eligibility import evaluate_dataset_eligibility
from src.research.rule_vs_ml_evaluator import run_sprint8_evaluation


def test_readiness_statuses_and_origin_separation():
    empty_res = evaluate_dataset_eligibility(pd.DataFrame(), data_origin="REAL_PERSISTED")
    assert empty_res["readiness_status"] == "INSUFFICIENT_DATA"

    df = build_simulated_benchmark_dataset(n=80, seed=42)
    for origin in ("SIMULATED", "TEST", "MIXED"):
        r = evaluate_dataset_eligibility(df, data_origin=origin)
        assert r["data_origin"] == origin
        assert r["readiness_status"] == "READY_FOR_EXPLORATORY_EVALUATION"
        assert r["is_real_world_conclusive"] is False

    real_r = evaluate_dataset_eligibility(df, data_origin="REAL_PERSISTED")
    assert real_r["data_origin"] == "REAL_PERSISTED"
    assert real_r["readiness_status"] == "READY_FOR_HISTORICAL_VALIDATION"
    assert real_r["stats"]["time_coverage_hours"] > 0.0


def test_zero_positive_test_split_withholds_roc_auc(tmp_path):
    # With customer_hash=i%30 and labels=i%5==0, group split seed=42 yields 0 fraud in test
    df = build_simulated_benchmark_dataset(n=120, seed=42)
    rep = run_sprint8_evaluation(
        df=df,
        dataset_version="ds-s12-zero-pos",
        data_origin="SIMULATED",
        split_strategy="group",
        random_seed=42,
        stability_seeds=[42],
        output_root=str(tmp_path / "s8"),
        experiments_root=str(tmp_path / "exp"),
    )
    assert rep["methodology"]["test_positive_count"] == 0
    assert rep["methodology"]["test_class_representation_sufficient"] is False
    assert rep["methodology"]["test_class_warning"] is not None
    assert rep["best_model_summary"]["metrics"]["roc_auc"] is None
    assert rep["best_model_summary"]["metrics"]["pr_auc"] is None
