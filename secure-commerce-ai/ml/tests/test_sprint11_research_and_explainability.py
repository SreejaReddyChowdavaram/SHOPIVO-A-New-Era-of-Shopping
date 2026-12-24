"""
SHOPIVO Sprint 11 — Synthetic Unit Tests for Point-in-Time Feature Engineering,
Feature Ablation, Advanced Evaluation & Explainability Research.
All fixtures are strictly SYNTHETIC.
"""

from datetime import datetime, timedelta, timezone

import numpy as np
import pandas as pd
import pytest
from sklearn.ensemble import RandomForestClassifier
from sklearn.impute import SimpleImputer
from sklearn.pipeline import Pipeline
from sklearn.preprocessing import StandardScaler

from src.evaluation.advanced_research_eval import (
    compute_advanced_metrics,
    generate_research_explainability_report,
)
from src.features.advanced_research_features import (
    FEATURE_GROUP_DEFINITIONS,
    compute_feature_checksum,
    engineer_point_in_time_features,
    get_feature_manifest,
    run_feature_ablation_suite,
)


def _synthetic_research_df(n: int = 80) -> pd.DataFrame:
    base = datetime(2026, 3, 1, 8, 0, tzinfo=timezone.utc)
    rows = []
    for i in range(n):
        tx_t = base + timedelta(minutes=15 * i)
        is_fraud = 1 if (i % 5 == 0) else 0
        amt = 950.0 + (i % 7) * 50.0 if is_fraud else 120.0 + (i % 5) * 20.0
        rows.append({
            "transaction_ref": f"SYN-R11-{i:03d}",
            "customer_hash": f"syn_cust_{i % 12:02d}",
            "merchant_hash": f"syn_merch_{i % 4:02d}",
            "transaction_created_at": tx_t.isoformat(),
            "order_amount": amt,
            "total_item_count": 4 if is_fraud else 1,
            "is_fraud_label": is_fraud,
            # Label becomes available 4 hours after transaction
            "label_available_at": (tx_t + timedelta(hours=4)).isoformat(),
        })
    return pd.DataFrame(rows)


def test_point_in_time_rolling_velocity_and_label_cutoff():
    base = datetime(2026, 4, 1, 10, 0, tzinfo=timezone.utc)
    df = pd.DataFrame([
        {
            "transaction_ref": "SYN-T1",
            "customer_hash": "c1",
            "merchant_hash": "m1",
            "transaction_created_at": base.isoformat(),
            "order_amount": 100.0,
            "total_item_count": 1,
            "is_fraud_label": 1,
            # Label not available until +5 hours!
            "label_available_at": (base + timedelta(hours=5)).isoformat(),
        },
        {
            "transaction_ref": "SYN-T2",
            "customer_hash": "c1",
            "merchant_hash": "m1",
            "transaction_created_at": (base + timedelta(minutes=5)).isoformat(),
            "order_amount": 200.0,
            "total_item_count": 2,
            "is_fraud_label": 0,
            "label_available_at": (base + timedelta(hours=6)).isoformat(),
        },
        {
            "transaction_ref": "SYN-T3",
            "customer_hash": "c1",
            "merchant_hash": "m1",
            "transaction_created_at": (base + timedelta(hours=6)).isoformat(),
            "order_amount": 300.0,
            "total_item_count": 3,
            "is_fraud_label": 0,
            "label_available_at": (base + timedelta(hours=8)).isoformat(),
        },
    ])

    feats, manifest = engineer_point_in_time_features(df)
    assert manifest["pii_excluded"] is True
    assert manifest["demographic_features_excluded"] is True
    assert compute_feature_checksum(feats, manifest["features"]) == manifest["feature_checksum"]

    # T2 (at +5m): T1's label is NOT available yet (+5h), so merchant_fraud_rate_historical must be 0.0
    assert feats.loc[1, "tx_count_10m"] == 1.0
    assert feats.loc[1, "customer_tx_count_historical"] == 1.0
    assert feats.loc[1, "merchant_fraud_rate_historical"] == 0.0

    # T3 (at +6h): T1's label (+5h) IS available and T2's (+6h) IS available -> 1/2 = 0.5
    assert feats.loc[2, "merchant_fraud_rate_historical"] == pytest.approx(0.5)
    assert feats.loc[2, "tx_count_10m"] == 0.0
    assert feats.loc[2, "tx_count_24h"] == 2.0


def test_ablation_enforces_readiness_and_leakage_gates():
    df = _synthetic_research_df(60)
    with pytest.raises(ValueError, match="leakage"):
        run_feature_ablation_suite(df, "syn-ds", "READY", leakage_passed=False)

    with pytest.raises(ValueError, match="readiness"):
        run_feature_ablation_suite(df, "syn-ds", "NOT_READY", leakage_passed=True)


def test_ablation_supervised_and_unsupervised_separation_and_reproducibility():
    df = _synthetic_research_df(80)
    res1 = run_feature_ablation_suite(
        df, "syn-ds-v1", "READY", leakage_passed=True,
        ablation_configs=[["core_transaction"], ["core_transaction", "velocity"]],
        algorithm="random_forest", seed=42,
    )
    res2 = run_feature_ablation_suite(
        df, "syn-ds-v1", "READY", leakage_passed=True,
        ablation_configs=[["core_transaction"], ["core_transaction", "velocity"]],
        algorithm="random_forest", seed=42,
    )
    assert len(res1["runs"]) == 2
    assert res1["runs"][0]["paradigm"] == "SUPERVISED"
    assert res1["runs"][0]["metrics"]["pr_auc"] == res2["runs"][0]["metrics"]["pr_auc"]
    assert res1["runs"][0]["feature_checksum"] == res2["runs"][0]["feature_checksum"]

    unsup = run_feature_ablation_suite(
        df, "syn-ds-v1", "READY", leakage_passed=True,
        ablation_configs=[["core_transaction"]],
        algorithm="isolation_forest", seed=42,
    )
    assert unsup["runs"][0]["paradigm"] == "UNSUPERVISED_ANOMALY"
    assert "metrics" not in unsup["runs"][0]


def test_advanced_metrics_cost_scenario_and_explainability_consistency():
    df = _synthetic_research_df(80)
    X, manifest = engineer_point_in_time_features(df)
    y = df["is_fraud_label"].to_numpy()
    split = 56
    pipe = Pipeline([
        ("imputer", SimpleImputer(strategy="median")),
        ("scaler", StandardScaler()),
        ("model", RandomForestClassifier(n_estimators=40, max_depth=5, random_state=42, n_jobs=1)),
    ])
    pipe.fit(X.iloc[:split], y[:split])
    probs = pipe.predict_proba(X.iloc[split:])[:, 1]

    metrics = compute_advanced_metrics(y[split:], probs, cost_fp=15.0, cost_fn=250.0)
    assert metrics["status"] == "COMPUTED"
    assert metrics["hypothetical_cost_scenario"]["is_hypothetical"] is True
    assert "pr_auc" in metrics and "brier_score" in metrics

    group_map = {g: meta["features"] for g, meta in FEATURE_GROUP_DEFINITIONS.items()}
    exp = generate_research_explainability_report(
        pipe, X.iloc[split:].reset_index(drop=True), y[split:],
        feature_groups=group_map,
        dataset_checksum="syn_ds_chk",
        model_checksum="syn_mdl_chk",
        feature_manifest_version=manifest["framework_version"],
    )
    assert exp["status"] == "GENERATED"
    assert "consistency_check" in exp
    assert len(exp["feature_group_importance"]) == 5
    assert any("NOT causal" in lim for lim in exp["limitations"])
