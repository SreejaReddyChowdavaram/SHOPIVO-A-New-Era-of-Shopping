"""
SHOPIVO Sprint 10 — Synthetic Unit & Integration Tests for Trusted Labeling & Leakage-Safe Dataset Engineering.
All fixtures below are strictly SYNTHETIC and never mixed with production dataset inventories.
"""

from datetime import datetime, timedelta, timezone

import pandas as pd
import pytest

from src.data.leakage_safe_builder import (
    LeakageSafeDatasetBuilder,
    compute_deterministic_checksum,
    split_leakage_safe,
    validate_point_in_time_and_leakage,
)
from src.research.trusted_label_manager import (
    LabelQualityConfig,
    LabelQualityEngine,
    TrustedLabelManager,
)


def _synthetic_base_data(n: int = 40):
    base_time = datetime(2026, 1, 1, 12, 0, tzinfo=timezone.utc)
    feat_rows = []
    lbl_rows = []
    for i in range(n):
        tx_t = base_time + timedelta(hours=i)
        feat_rows.append({
            "transaction_ref": f"SYN-TX-{i:03d}",
            "customer_hash": f"cust_{i // 2:03d}",
            "transaction_created_at": tx_t.isoformat(),
            "feature_observed_at": tx_t.isoformat(),
            "fraud_detected_at": (tx_t + timedelta(seconds=5)).isoformat(),
            "order_amount": 100.0 + i * 10.0,
            "total_item_count": 1 + (i % 4),
        })
        outcome = "CONFIRMED_FRAUD" if i % 5 == 0 else "CONFIRMED_LEGITIMATE"
        lbl_rows.append({
            "transaction_ref": f"SYN-TX-{i:03d}",
            "transaction_created_at": tx_t.isoformat(),
            "adjudication_outcome": outcome,
            "review_status": "APPROVED",
            "adjudicator_ref": "syn_admin_1",
            "adjudicated_at": (tx_t + timedelta(hours=2)).isoformat(),
            "label_available_at": (tx_t + timedelta(hours=3)).isoformat(),
            "evidence_reference": f"SYN-EV-{i:03d}",
            "label_version": 1,
            "dispute_flag": False,
        })
    return pd.DataFrame(feat_rows), pd.DataFrame(lbl_rows)


def test_trusted_label_schema_duplicate_prevention_correction_and_dispute():
    mgr = TrustedLabelManager()
    now = datetime(2026, 2, 1, 10, 0, tzinfo=timezone.utc)

    with pytest.raises(ValueError):
        mgr.create_label("SYN-1", "INVALID_OUTCOME", "admin_a", now)

    rec = mgr.create_label("SYN-1", "CONFIRMED_FRAUD", "admin_a", now, evidence_reference="EV-1", confidence_score=0.9)
    assert rec.label_version == 1

    with pytest.raises(ValueError, match="Duplicate label"):
        mgr.create_label("SYN-1", "CONFIRMED_LEGITIMATE", "admin_b", now)

    with pytest.raises(ValueError, match="mandatory"):
        mgr.correct_label("SYN-1", "CONFIRMED_LEGITIMATE", "admin_a", "   ")

    corrected = mgr.correct_label("SYN-1", "CONFIRMED_LEGITIMATE", "admin_b", "Chargeback reversed")
    assert corrected.label_version == 2
    assert corrected.adjudication_outcome == "CONFIRMED_LEGITIMATE"
    assert len(mgr.get_history("SYN-1")) == 2

    disputed = mgr.add_independent_review("SYN-1", "admin_c", "CONFIRMED_FRAUD")
    assert disputed.dispute_flag is True
    assert disputed.review_status == "DISPUTED"


def test_label_quality_empty_insufficient_conflicts_delays_and_imbalance():
    engine = LabelQualityEngine(LabelQualityConfig(min_sample_size=10, max_imbalance_ratio=5.0))

    empty_res = engine.evaluate(pd.DataFrame())
    assert empty_res["readiness_status"] == "NO_DATA"
    assert empty_res["label_quality_score"] is None

    _, lbl_df = _synthetic_base_data(30)
    lbl_df["is_fraud_label"] = (lbl_df["adjudication_outcome"] == "CONFIRMED_FRAUD").astype(int)
    lbl_df.loc[0, "is_fraud_label"] = 0  # inject conflict
    res = engine.evaluate(lbl_df)
    assert res["readiness_status"] == "REQUIRES_REVIEW"
    assert res["conflict_count"] == 1
    assert res["delayed_label_stats"]["median_hours"] == 3.0
    assert res["class_imbalance_ratio"] == 4.0


def test_point_in_time_and_post_event_target_leakage_rejection():
    feat_df, lbl_df = _synthetic_base_data(10)

    # Inject post-event feature and PII
    bad_feat = feat_df.copy()
    bad_feat["post_transaction_refund"] = 1
    bad_feat["customer_email"] = "leak@example.com"
    rep = validate_point_in_time_and_leakage(bad_feat, lbl_df)
    assert rep["passed"] is False
    assert "post_transaction_refund" in rep["leaked_columns"]
    assert "customer_email" in rep["pii_columns"]

    # Inject invalid feature timestamp (observed before transaction creation)
    bad_ts = feat_df.copy()
    bad_ts.loc[0, "feature_observed_at"] = "2025-12-01T00:00:00+00:00"
    rep_ts = validate_point_in_time_and_leakage(bad_ts, lbl_df)
    assert rep_ts["passed"] is False


def test_group_chronological_splitting_and_deterministic_dataset_builder(tmp_path):
    feat_df, lbl_df = _synthetic_base_data(40)
    builder = LeakageSafeDatasetBuilder()

    m1 = builder.build_versioned_dataset(
        feat_df, lbl_df, "syn-ds-v1", str(tmp_path),
        construction_mode="STRICT_ADJUDICATED",
        split_strategy="group_chronological",
    )
    assert m1["row_count"] == 40
    assert m1["leakage_report"]["passed"] is True
    assert m1["split_summary"]["eligible"] is True
    assert m1["split_summary"]["group_overlap_count"] == 0
    assert m1["split_summary"]["temporal_separation_valid"] is True

    # Reproducibility & deterministic checksum
    df1 = pd.read_csv(tmp_path / "syn-ds-v1" / "dataset.csv")
    assert compute_deterministic_checksum(df1) == m1["dataset_checksum_sha256"]

    # Immutability & path traversal protection
    with pytest.raises(FileExistsError):
        builder.build_versioned_dataset(feat_df, lbl_df, "syn-ds-v1", str(tmp_path))
    with pytest.raises(ValueError):
        builder.build_versioned_dataset(feat_df, lbl_df, "../escape", str(tmp_path))

    # Stratified split refused when repeated customer_hash groups exist
    df1["is_fraud_label"] = (df1["adjudication_outcome"] == "CONFIRMED_FRAUD").astype(int)
    refused = split_leakage_safe(df1, strategy="stratified")
    assert refused["eligible"] is False
