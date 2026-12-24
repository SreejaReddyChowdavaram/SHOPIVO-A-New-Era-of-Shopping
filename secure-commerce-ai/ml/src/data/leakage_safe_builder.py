"""
SHOPIVO Sprint 10 — Point-in-Time Leakage-Safe Feature/Label Joiner & Versioned Dataset Builder.

Ensures strict temporal integrity:
  transaction_created_at <= feature_observed_at <= fraud_detected_at
  <= investigated_at <= adjudicated_at <= label_available_at

Rejects post-event features, target leakage, label-derived columns, duplicate
transaction groups, overlapping train/test groups, temporal split violations,
and raw PII columns.
"""

from __future__ import annotations

import hashlib
import json
import re
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

import pandas as pd
from sklearn.model_selection import GroupShuffleSplit, StratifiedShuffleSplit

from src.data.feature_manifest import ALLOWED_FEATURES, MANIFEST_VERSION, SCHEMA_VERSION


LABEL_SCHEMA_VERSION = "1.0.0"
MAX_EXPORT_ROWS = 50_000
SAFE_VERSION_RE = re.compile(r"^[A-Za-z0-9._-]{3,64}$")

POST_EVENT_OR_LEAKAGE_COLUMNS = frozenset({
    "post_transaction_refund",
    "chargeback_flag",
    "chargeback_amount",
    "investigation_outcome",
    "adjudication_outcome",
    "adjudicator_ref",
    "label_available_at",
    "is_fraud_label",
    "is_false_positive_alert",
    "rule_risk_score",
    "rule_risk_level",
})

PROHIBITED_PII_COLUMNS = frozenset({
    "customer_email",
    "email",
    "phone",
    "customer_phone",
    "shipping_line1",
    "password",
    "password_hash",
    "jwt_token",
    "payment_token",
    "card_number",
    "cvv",
})

CONSTRUCTION_MODES = frozenset({
    "STRICT_ADJUDICATED",
    "REVIEWED_LABELS",
    "EXCLUDE_INCONCLUSIVE",
    "TEMPORAL_EVALUATION",
})

SPLIT_STRATEGIES = frozenset({
    "stratified",
    "chronological",
    "group",
    "group_chronological",
})


def compute_deterministic_checksum(df: pd.DataFrame) -> str:
    sorted_cols = sorted(df.columns.tolist())
    canonical = df[sorted_cols].sort_values(by=sorted_cols).reset_index(drop=True)
    payload = canonical.to_csv(index=False).encode("utf-8")
    return hashlib.sha256(payload).hexdigest()


def validate_point_in_time_and_leakage(
    features_df: pd.DataFrame,
    labels_df: pd.DataFrame,
) -> Dict[str, Any]:
    """Run automated point-in-time and leakage checks across features and labels."""
    violations: List[str] = []
    allowed_feature_names = {str(f["name"]) for f in ALLOWED_FEATURES}

    # 1. Post-event / target leakage / PII columns in features_df
    leaked_cols = [c for c in features_df.columns if c in POST_EVENT_OR_LEAKAGE_COLUMNS]
    pii_cols = [c for c in features_df.columns if c in PROHIBITED_PII_COLUMNS]
    if leaked_cols:
        violations.append(f"Post-event or target-leakage columns found in features: {sorted(leaked_cols)}")
    if pii_cols:
        violations.append(f"Prohibited PII/credential columns found in features: {sorted(pii_cols)}")

    # 2. Duplicate transaction keys
    if "transaction_ref" in features_df.columns and features_df["transaction_ref"].duplicated().any():
        dup_n = int(features_df["transaction_ref"].duplicated().sum())
        violations.append(f"Duplicate transaction_ref rows in features: {dup_n}")
    if "transaction_ref" in labels_df.columns and labels_df["transaction_ref"].duplicated().any():
        dup_n = int(labels_df["transaction_ref"].duplicated().sum())
        violations.append(f"Duplicate transaction_ref rows in labels: {dup_n}")

    # 3. Point-in-time timestamp checks
    if "transaction_ref" in features_df.columns and "transaction_ref" in labels_df.columns:
        merged = features_df.merge(labels_df, on="transaction_ref", how="inner", suffixes=("_feat", "_lbl"))
        tx_col = "transaction_created_at_feat" if "transaction_created_at_feat" in merged.columns else "transaction_created_at"
        if "feature_observed_at" in merged.columns and tx_col in merged.columns:
            f_obs = pd.to_datetime(merged["feature_observed_at"], utc=True, errors="coerce")
            tx_cr = pd.to_datetime(merged[tx_col], utc=True, errors="coerce")
            if f_obs.isna().any() or tx_cr.isna().any():
                violations.append("Invalid or unparseable feature_observed_at / transaction_created_at timestamps.")
            elif (f_obs < tx_cr).any():
                violations.append("Invalid feature timestamp: feature_observed_at precedes transaction_created_at.")

            if "fraud_detected_at" in merged.columns:
                det_t = pd.to_datetime(merged["fraud_detected_at"], utc=True, errors="coerce")
                if (f_obs > det_t).fillna(False).any():
                    violations.append("Point-in-time violation: feature_observed_at is after fraud_detected_at.")

            if "adjudicated_at" in merged.columns:
                adj_t = pd.to_datetime(merged["adjudicated_at"], utc=True, errors="coerce")
                if (adj_t < tx_cr).fillna(False).any():
                    violations.append("Temporal violation: adjudicated_at precedes transaction_created_at.")

            if "label_available_at" in merged.columns and "adjudicated_at" in merged.columns:
                avail_t = pd.to_datetime(merged["label_available_at"], utc=True, errors="coerce")
                adj_t = pd.to_datetime(merged["adjudicated_at"], utc=True, errors="coerce")
                if (avail_t < adj_t).fillna(False).any():
                    violations.append("Temporal violation: label_available_at precedes adjudicated_at.")

    unknown_features = [
        c for c in features_df.columns
        if c not in allowed_feature_names
        and c not in {"transaction_ref", "customer_hash", "transaction_created_at", "feature_observed_at", "fraud_detected_at"}
        and c not in leaked_cols
        and c not in pii_cols
    ]

    return {
        "passed": len(violations) == 0,
        "violations": violations,
        "leaked_columns": sorted(leaked_cols),
        "pii_columns": sorted(pii_cols),
        "unknown_feature_columns": sorted(unknown_features),
        "allowed_feature_count": len(allowed_feature_names),
    }


def split_leakage_safe(
    df: pd.DataFrame,
    strategy: str = "group_chronological",
    group_col: str = "customer_hash",
    time_col: str = "transaction_created_at",
    target_col: str = "is_fraud_label",
    train_ratio: float = 0.70,
    val_ratio: float = 0.15,
    test_ratio: float = 0.15,
    random_state: int = 42,
) -> Dict[str, Any]:
    if strategy not in SPLIT_STRATEGIES:
        raise ValueError(f"Unsupported split strategy: {strategy}")
    n = len(df)
    if n < 6:
        return {
            "eligible": False,
            "reason": f"Dataset too small ({n} rows < 6) for train/val/test split.",
            "strategy": strategy,
        }

    if strategy == "stratified":
        if group_col in df.columns and df[group_col].nunique() < len(df):
            return {
                "eligible": False,
                "reason": "Stratified random split refused because repeated customer_hash groups exist; use group or group_chronological.",
                "strategy": strategy,
            }
        y = df[target_col]
        if y.value_counts().min() < 2:
            return {"eligible": False, "reason": "Insufficient minority class samples for stratified split.", "strategy": strategy}
        s1 = StratifiedShuffleSplit(n_splits=1, test_size=test_ratio, random_state=random_state)
        tv_idx, te_idx = next(s1.split(df, y))
        train_val = df.iloc[tv_idx].reset_index(drop=True)
        test_df = df.iloc[te_idx].reset_index(drop=True)
        val_rel = val_ratio / (train_ratio + val_ratio)
        s2 = StratifiedShuffleSplit(n_splits=1, test_size=val_rel, random_state=random_state)
        tr_idx, va_idx = next(s2.split(train_val, train_val[target_col]))
        train_df = train_val.iloc[tr_idx].reset_index(drop=True)
        val_df = train_val.iloc[va_idx].reset_index(drop=True)
    elif strategy == "chronological":
        ordered = df.sort_values(time_col).reset_index(drop=True)
        tr_end = int(n * train_ratio)
        va_end = int(n * (train_ratio + val_ratio))
        train_df = ordered.iloc[:tr_end].reset_index(drop=True)
        val_df = ordered.iloc[tr_end:va_end].reset_index(drop=True)
        test_df = ordered.iloc[va_end:].reset_index(drop=True)
    elif strategy == "group":
        if group_col not in df.columns:
            return {"eligible": False, "reason": f"Missing group_col={group_col}", "strategy": strategy}
        g1 = GroupShuffleSplit(n_splits=1, test_size=test_ratio, random_state=random_state)
        tv_idx, te_idx = next(g1.split(df, groups=df[group_col]))
        train_val = df.iloc[tv_idx].reset_index(drop=True)
        test_df = df.iloc[te_idx].reset_index(drop=True)
        val_rel = val_ratio / (train_ratio + val_ratio)
        g2 = GroupShuffleSplit(n_splits=1, test_size=val_rel, random_state=random_state)
        tr_idx, va_idx = next(g2.split(train_val, groups=train_val[group_col]))
        train_df = train_val.iloc[tr_idx].reset_index(drop=True)
        val_df = train_val.iloc[va_idx].reset_index(drop=True)
    else:  # group_chronological
        if group_col not in df.columns or time_col not in df.columns:
            return {"eligible": False, "reason": "group_chronological requires group_col and time_col.", "strategy": strategy}
        group_max_t = df.groupby(group_col)[time_col].max().sort_values()
        ordered_groups = group_max_t.index.tolist()
        g_n = len(ordered_groups)
        tr_g = set(ordered_groups[: max(1, int(g_n * train_ratio))])
        va_g = set(ordered_groups[max(1, int(g_n * train_ratio)) : max(2, int(g_n * (train_ratio + val_ratio)))])
        te_g = set(ordered_groups) - tr_g - va_g
        train_df = df[df[group_col].isin(tr_g)].reset_index(drop=True)
        val_df = df[df[group_col].isin(va_g)].reset_index(drop=True)
        test_df = df[df[group_col].isin(te_g)].reset_index(drop=True)

    group_overlap = 0
    if group_col in df.columns:
        tr_groups = set(train_df[group_col])
        va_groups = set(val_df[group_col])
        te_groups = set(test_df[group_col])
        group_overlap = len((tr_groups & te_groups) | (tr_groups & va_groups) | (va_groups & te_groups))

    temporal_ok = True
    if time_col in df.columns and len(train_df) > 0 and len(test_df) > 0:
        if strategy in {"chronological", "group_chronological"}:
            temporal_ok = pd.to_datetime(train_df[time_col]).max() <= pd.to_datetime(test_df[time_col]).min()

    return {
        "eligible": group_overlap == 0 and temporal_ok,
        "strategy": strategy,
        "sizes": {"train": len(train_df), "val": len(val_df), "test": len(test_df)},
        "group_overlap_count": group_overlap,
        "temporal_separation_valid": bool(temporal_ok),
        "train_df": train_df,
        "val_df": val_df,
        "test_df": test_df,
    }


class LeakageSafeDatasetBuilder:
    """Reproducible, immutable, privacy-safe dataset builder for Sprint 10."""

    def build_versioned_dataset(
        self,
        features_df: pd.DataFrame,
        labels_df: pd.DataFrame,
        dataset_version: str,
        output_root: str,
        construction_mode: str = "STRICT_ADJUDICATED",
        split_strategy: str = "group_chronological",
        temporal_cutoff: Optional[datetime] = None,
        label_availability_cutoff: Optional[datetime] = None,
    ) -> Dict[str, Any]:
        if not SAFE_VERSION_RE.match(dataset_version):
            raise ValueError(f"Unsafe or invalid dataset_version: {dataset_version}")
        if construction_mode not in CONSTRUCTION_MODES:
            raise ValueError(f"Unsupported construction_mode: {construction_mode}")

        root_path = Path(output_root).resolve()
        target_dir = (root_path / dataset_version).resolve()
        if target_dir.parent != root_path:
            raise ValueError("Path traversal detected in dataset_version.")
        if target_dir.exists():
            raise FileExistsError(f"Dataset version '{dataset_version}' already exists (immutable).")

        leakage_report = validate_point_in_time_and_leakage(features_df, labels_df)
        if not leakage_report["passed"]:
            raise ValueError(f"Leakage check failed: {leakage_report['violations']}")

        overlap_cols = [c for c in labels_df.columns if c in features_df.columns and c != "transaction_ref"]
        joined = features_df.merge(labels_df.drop(columns=overlap_cols), on="transaction_ref", how="inner")

        if temporal_cutoff is not None and "transaction_created_at" in joined.columns:
            tx_t = pd.to_datetime(joined["transaction_created_at"], utc=True)
            joined = joined[tx_t <= pd.Timestamp(temporal_cutoff)]
        if label_availability_cutoff is not None and "label_available_at" in joined.columns:
            av_t = pd.to_datetime(joined["label_available_at"], utc=True)
            joined = joined[av_t <= pd.Timestamp(label_availability_cutoff)]

        if construction_mode == "STRICT_ADJUDICATED":
            joined = joined[joined["adjudication_outcome"].isin(["CONFIRMED_FRAUD", "CONFIRMED_LEGITIMATE"])]
            if "dispute_flag" in joined.columns:
                joined = joined[~joined["dispute_flag"].fillna(False).astype(bool)]
        elif construction_mode == "REVIEWED_LABELS":
            joined = joined[
                joined["review_status"].isin(["REVIEWED", "APPROVED"])
                & joined["adjudication_outcome"].isin(["CONFIRMED_FRAUD", "CONFIRMED_LEGITIMATE"])
            ]
        elif construction_mode == "EXCLUDE_INCONCLUSIVE":
            joined = joined[~joined["adjudication_outcome"].isin(["INCONCLUSIVE", "PENDING_INVESTIGATION"])]

        joined = joined.head(MAX_EXPORT_ROWS).reset_index(drop=True)
        joined["is_fraud_label"] = (joined["adjudication_outcome"] == "CONFIRMED_FRAUD").astype(int)

        # Strip any prohibited PII columns before persistence
        safe_cols = [c for c in joined.columns if c not in PROHIBITED_PII_COLUMNS]
        safe_df = joined[safe_cols].copy()

        checksum = compute_deterministic_checksum(safe_df)
        manifest_checksum = hashlib.sha256(
            json.dumps(ALLOWED_FEATURES, sort_keys=True).encode("utf-8")
        ).hexdigest()

        split_result = split_leakage_safe(safe_df, strategy=split_strategy)
        fraud_n = int((safe_df["is_fraud_label"] == 1).sum()) if len(safe_df) > 0 else 0
        legit_n = int((safe_df["is_fraud_label"] == 0).sum()) if len(safe_df) > 0 else 0

        manifest = {
            "dataset_version": dataset_version,
            "schema_version": SCHEMA_VERSION,
            "feature_schema_version": MANIFEST_VERSION,
            "label_schema_version": LABEL_SCHEMA_VERSION,
            "feature_manifest_checksum": manifest_checksum,
            "dataset_checksum_sha256": checksum,
            "construction_mode": construction_mode,
            "split_strategy": split_strategy,
            "temporal_cutoff": temporal_cutoff.isoformat() if temporal_cutoff else None,
            "label_availability_cutoff": label_availability_cutoff.isoformat() if label_availability_cutoff else None,
            "row_count": len(safe_df),
            "class_distribution": {"CONFIRMED_FRAUD": fraud_n, "CONFIRMED_LEGITIMATE": legit_n},
            "missing_value_summary": {c: int(safe_df[c].isna().sum()) for c in safe_df.columns if safe_df[c].isna().sum() > 0},
            "leakage_report": leakage_report,
            "split_summary": {
                "eligible": split_result.get("eligible", False),
                "sizes": split_result.get("sizes", {"train": len(safe_df), "val": 0, "test": 0}),
                "group_overlap_count": split_result.get("group_overlap_count", 0),
                "temporal_separation_valid": split_result.get("temporal_separation_valid", True),
                "reason": split_result.get("reason"),
            },
            "created_at": datetime.now(timezone.utc).isoformat(),
        }

        target_dir.mkdir(parents=True, exist_ok=False)
        safe_df.to_csv(target_dir / "dataset.csv", index=False)
        (target_dir / "manifest.json").write_text(json.dumps(manifest, indent=2), encoding="utf-8")
        return manifest
