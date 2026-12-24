"""
SHOPIVO Sprint 5 — Feature Manifest, Immutable Dataset Versioning & Group Split Tests.
"""

import sys
from pathlib import Path

import pandas as pd
import pytest

ML_ROOT = Path(__file__).resolve().parent.parent
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.data.feature_manifest import ALLOWED_FEATURES, validate_feature_columns
from src.data.dataset_versioning import create_immutable_dataset_version, group_split_leakage_free


def test_feature_manifest_rejects_leakage_and_unknown_columns():
    allowed_names = [f["name"] for f in ALLOWED_FEATURES]
    assert validate_feature_columns(allowed_names)["valid"] is True

    with_leak = allowed_names + ["rule_risk_score", "adjudication_outcome", "customer_email"]
    res = validate_feature_columns(with_leak)
    assert res["valid"] is False
    assert set(res["leaked_columns"]) == {"rule_risk_score", "adjudication_outcome", "customer_email"}


def test_immutable_dataset_versioning_and_checksum(tmp_path):
    df = pd.DataFrame({
        "order_amount": [100.0, 200.0, 300.0],
        "is_fraud_label": [0, 1, 0],
    })
    meta = create_immutable_dataset_version(df, "ds-v1", str(tmp_path))
    assert len(meta["checksum_sha256"]) == 64
    assert meta["fraud_count"] == 1
    assert meta["legitimate_count"] == 2

    with pytest.raises(FileExistsError):
        create_immutable_dataset_version(df, "ds-v1", str(tmp_path))


def test_group_split_prevents_customer_contamination():
    df = pd.DataFrame({
        "customer_hash": ["u1", "u1", "u2", "u2", "u3", "u3", "u4", "u4", "u5", "u5"],
        "order_amount": [10, 20, 30, 40, 50, 60, 70, 80, 90, 100],
        "is_fraud_label": [0, 0, 1, 1, 0, 0, 0, 0, 1, 1],
    })
    train_df, test_df = group_split_leakage_free(df, group_col="customer_hash", test_size=0.2, random_state=42)
    assert set(train_df["customer_hash"]).isdisjoint(set(test_df["customer_hash"]))
