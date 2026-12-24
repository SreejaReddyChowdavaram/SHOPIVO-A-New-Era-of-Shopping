"""
SHOPIVO Sprint 12 — Synthetic Unit Tests for Statistical Confidence, Dataset Sufficiency,
Robustness, Operating Points, Workload Estimation, Paired Rule-vs-ML & Decision Reports.
All fixtures are strictly SYNTHETIC.
"""

from datetime import datetime, timedelta, timezone

import numpy as np
import pandas as pd
import pytest

from src.validation.dataset_sufficiency import SufficiencyConfig, analyze_dataset_sufficiency
from src.validation.operational_decision import (
    analyze_operating_points,
    analyze_robustness_stability,
    compare_rule_vs_ml_paired,
    estimate_investigation_burden,
    generate_research_decision_report,
)
from src.validation.statistical_confidence import bootstrap_metric_confidence_intervals


def _synthetic_validation_df(n: int = 80, pos_mod: int = 4) -> pd.DataFrame:
    base = datetime(2026, 5, 1, 9, 0, tzinfo=timezone.utc)
    rows = []
    for i in range(n):
        rows.append({
            "transaction_ref": f"SYN-V12-{i:03d}",
            "customer_hash": f"syn_c_{i % 10:02d}",
            "merchant_hash": f"syn_m_{i % 4:02d}",
            "transaction_created_at": (base + timedelta(hours=i * 6)).isoformat(),
            "is_fraud_label": 1 if (i % pos_mod == 0) else 0,
        })
    return pd.DataFrame(rows)


def test_bootstrap_ci_reproducibility_empty_and_small_samples():
    empty_res = bootstrap_metric_confidence_intervals(np.array([]), np.array([]))
    assert empty_res["status"] == "NO_DATA"
    assert empty_res["metrics"] == {}

    small_res = bootstrap_metric_confidence_intervals(np.array([0, 1, 0, 1]), np.array([0.1, 0.9, 0.2, 0.8]))
    assert small_res["status"] == "INSUFFICIENT_DATA"

    rng = np.random.default_rng(42)
    y = np.array([1] * 20 + [0] * 60)
    p = np.where(y == 1, rng.uniform(0.55, 0.95, size=80), rng.uniform(0.05, 0.45, size=80))

    r1 = bootstrap_metric_confidence_intervals(y, p, n_bootstrap=100, seed=42)
    r2 = bootstrap_metric_confidence_intervals(y, p, n_bootstrap=100, seed=42)
    assert r1["status"] == "COMPUTED"
    assert r1["valid_iterations"] == 100
    assert r1["metrics"]["roc_auc"] == r2["metrics"]["roc_auc"]
    assert r1["metrics"]["f1"]["lower_bound"] <= r1["metrics"]["f1"]["point_estimate"] <= r1["metrics"]["f1"]["upper_bound"]


def test_dataset_sufficiency_statuses():
    assert analyze_dataset_sufficiency(pd.DataFrame())["status"] == "NO_DATA"

    df = _synthetic_validation_df(80)
    res = analyze_dataset_sufficiency(df, SufficiencyConfig(min_total_samples=50, min_positive_samples=10, min_negative_samples=20))
    assert res["status"] == "READY_FOR_RESEARCH"

    # Inject duplicate -> DATA_QUALITY_ISSUES even though n > 50
    dup_df = pd.concat([df, df.iloc[[0]]], ignore_index=True)
    assert analyze_dataset_sufficiency(dup_df)["status"] == "DATA_QUALITY_ISSUES"

    # Single-class -> INSUFFICIENT_POSITIVE_SAMPLES
    neg_only = df.copy()
    neg_only["is_fraud_label"] = 0
    assert analyze_dataset_sufficiency(neg_only)["status"] == "INSUFFICIENT_POSITIVE_SAMPLES"


def test_robustness_operating_points_workload_and_paired_comparison():
    stab_insuff = analyze_robustness_stability([{"f1": 0.8}])
    assert stab_insuff["status"] == "INSUFFICIENT_RUNS"
    assert stab_insuff["stability_score"] is None

    stab = analyze_robustness_stability([
        {"f1": 0.80, "precision": 0.82, "recall": 0.78, "pr_auc": 0.85},
        {"f1": 0.82, "precision": 0.81, "recall": 0.83, "pr_auc": 0.86},
        {"f1": 0.79, "precision": 0.80, "recall": 0.78, "pr_auc": 0.84},
    ])
    assert stab["status"] == "COMPUTED"
    assert stab["stability_score"] > 90.0

    y_val = np.array([1] * 15 + [0] * 45)
    p_val = np.concatenate([np.linspace(0.6, 0.95, 15), np.linspace(0.05, 0.45, 45)])
    y_test = np.array([1] * 10 + [0] * 30)
    p_test = np.concatenate([np.linspace(0.55, 0.9, 10), np.linspace(0.1, 0.4, 30)])

    op = analyze_operating_points(y_val, p_val, y_test, p_test, min_precision=0.80, min_recall=0.80)
    assert op["optimization_partition"] == "VALIDATION_ONLY"
    assert op["satisfies_constraints"] is True
    assert op["heldout_test_evaluation"] is not None

    impossible = analyze_operating_points(y_val, p_val, min_precision=0.99, max_flagged_per_1k=1.0)
    assert impossible["satisfies_constraints"] is False

    workload = estimate_investigation_burden(flagged_rate=0.05, precision=0.60, daily_tx_volume=10000)
    assert workload["is_hypothetical"] is True
    assert workload["projected_daily_alerts"] == 500.0

    y_rule = np.array([1] * 7 + [0] * 3 + [0] * 30)
    paired = compare_rule_vs_ml_paired(y_test, y_rule, p_test, ml_threshold=0.5, n_bootstrap=50)
    assert paired["status"] == "COMPARED"
    assert "mcnemar_test" in paired

    report = generate_research_decision_report(
        "syn-ds", "chk", "exp-1", "random_forest",
        {"status": "READY_FOR_ADVANCED_VALIDATION"},
        {"status": "COMPUTED"},
        stab, op, workload, paired, leakage_passed=True,
    )
    assert report["overall_research_status"] == "READY_FOR_SHADOW_REVIEW"
    assert report["authorizes_shadow_mode"] is False
    assert report["live_ml_active"] is False
