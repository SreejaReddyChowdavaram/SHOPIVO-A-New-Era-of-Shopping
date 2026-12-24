"""
SHOPIVO Sprint 5 — Immutable Dataset Versioning & Leakage-Free Group Splitting.
"""

import hashlib
import json
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, Tuple

import pandas as pd
from sklearn.model_selection import GroupShuffleSplit


def compute_dataframe_checksum(df: pd.DataFrame) -> str:
    csv_bytes = df.to_csv(index=False).encode("utf-8")
    return hashlib.sha256(csv_bytes).hexdigest()


def create_immutable_dataset_version(
    df: pd.DataFrame,
    version_tag: str,
    output_dir: str,
    schema_version: str = "1.0.0",
    manifest_version: str = "1.0.0",
) -> Dict[str, Any]:
    out_path = Path(output_dir) / version_tag
    if out_path.exists():
        raise FileExistsError(f"Dataset version '{version_tag}' already exists (immutable).")
    out_path.mkdir(parents=True, exist_ok=False)

    checksum = compute_dataframe_checksum(df)
    csv_path = out_path / "dataset.csv"
    df.to_csv(csv_path, index=False)

    fraud_n = int((df["is_fraud_label"] == 1).sum()) if "is_fraud_label" in df.columns else 0
    legit_n = int((df["is_fraud_label"] == 0).sum()) if "is_fraud_label" in df.columns else 0

    meta = {
        "dataset_version": version_tag,
        "schema_version": schema_version,
        "feature_manifest_version": manifest_version,
        "created_at": datetime.now(timezone.utc).isoformat(),
        "row_count": len(df),
        "fraud_count": fraud_n,
        "legitimate_count": legit_n,
        "checksum_sha256": checksum,
    }
    (out_path / "dataset_metadata.json").write_text(json.dumps(meta, indent=2), encoding="utf-8")
    return meta


def group_split_leakage_free(
    df: pd.DataFrame,
    group_col: str = "customer_hash",
    test_size: float = 0.2,
    random_state: int = 42,
) -> Tuple[pd.DataFrame, pd.DataFrame]:
    """Split dataset ensuring no customer_hash appears in both train and test."""
    splitter = GroupShuffleSplit(n_splits=1, test_size=test_size, random_state=random_state)
    train_idx, test_idx = next(splitter.split(df, groups=df[group_col]))
    train_df = df.iloc[train_idx].reset_index(drop=True)
    test_df = df.iloc[test_idx].reset_index(drop=True)
    overlap = set(train_df[group_col]).intersection(set(test_df[group_col]))
    if overlap:
        raise RuntimeError(f"Group leakage detected: {len(overlap)} overlapping groups")
    return train_df, test_df
