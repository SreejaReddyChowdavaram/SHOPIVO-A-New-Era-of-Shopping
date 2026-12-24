"""
SHOPIVO Sprint 11 — Modular Point-in-Time Fraud Feature Engineering & Ablation Framework.

Strictly enforces:
- Point-in-time correctness (all aggregates computed strictly from history < t_i)
- Label availability constraints (merchant fraud rate uses ONLY labels with label_available_at <= t_i)
- Group separation & zero demographic/PII leakage
- Configurable feature groups for offline ablation experiments
"""

from __future__ import annotations

import hashlib
import json
import time
from dataclasses import dataclass
from typing import Any, Dict, List, Optional, Sequence, Tuple

import numpy as np
import pandas as pd
from sklearn.ensemble import (
    ExtraTreesClassifier,
    GradientBoostingClassifier,
    HistGradientBoostingClassifier,
    IsolationForest,
    RandomForestClassifier,
)
from sklearn.impute import SimpleImputer
from sklearn.linear_model import LogisticRegression
from sklearn.pipeline import Pipeline
from sklearn.preprocessing import StandardScaler
from sklearn.tree import DecisionTreeClassifier

from src.evaluation.advanced_research_eval import compute_advanced_metrics


FEATURE_FRAMEWORK_VERSION = "2.0.0"

FEATURE_GROUP_DEFINITIONS: Dict[str, Dict[str, Any]] = {
    "core_transaction": {
        "description": "Point-in-time transaction amount, item count, and historical z-score.",
        "features": ["order_amount", "total_item_count", "amount_z_score_historical"],
        "availability": "PRE_EVALUATION",
    },
    "customer_behavioral": {
        "description": "Historical customer baseline spend, deviation ratio, inter-transaction gap, and repeated amounts.",
        "features": [
            "customer_tx_count_historical",
            "customer_avg_amount_historical",
            "amount_deviation_from_baseline",
            "time_since_prev_tx_hours",
            "repeated_amount_pattern_count",
        ],
        "availability": "PRE_EVALUATION",
    },
    "velocity": {
        "description": "Rolling pre-transaction velocity counts (10m, 1h, 24h) and acceleration ratio.",
        "features": ["tx_count_10m", "tx_count_1h", "tx_count_24h", "velocity_acceleration_ratio"],
        "availability": "PRE_EVALUATION",
    },
    "temporal": {
        "description": "Cyclical hour-of-day, day-of-week, and unusual-hour anomaly indicator from prior history.",
        "features": ["tx_hour_sin", "tx_hour_cos", "tx_day_of_week", "is_unusual_hour_for_customer"],
        "availability": "PRE_EVALUATION",
    },
    "merchant_aggregates": {
        "description": "Merchant historical volume, average amount, and point-in-time label-available fraud rate.",
        "features": [
            "merchant_tx_count_historical",
            "merchant_avg_amount_historical",
            "merchant_fraud_rate_historical",
        ],
        "availability": "PRE_EVALUATION_WITH_LABEL_CUTOFF",
    },
}

SUPERVISED_ALGORITHMS = frozenset({
    "logistic_regression",
    "decision_tree",
    "random_forest",
    "extra_trees",
    "gradient_boosting",
    "hist_gradient_boosting",
    "lightgbm",
    "xgboost",
})

UNSUPERVISED_ALGORITHMS = frozenset({
    "isolation_forest",
})


def compute_feature_checksum(df: pd.DataFrame, feature_cols: Sequence[str]) -> str:
    cols = sorted(feature_cols)
    payload = df[cols].to_csv(index=False).encode("utf-8")
    return hashlib.sha256(payload).hexdigest()


def get_feature_manifest(selected_groups: Optional[Sequence[str]] = None) -> Dict[str, Any]:
    groups = list(selected_groups) if selected_groups else list(FEATURE_GROUP_DEFINITIONS.keys())
    unknown = [g for g in groups if g not in FEATURE_GROUP_DEFINITIONS]
    if unknown:
        raise ValueError(f"Unknown feature groups: {unknown}")
    features: List[str] = []
    for g in groups:
        features.extend(FEATURE_GROUP_DEFINITIONS[g]["features"])
    manifest_bytes = json.dumps({"version": FEATURE_FRAMEWORK_VERSION, "groups": groups, "features": features}, sort_keys=True).encode("utf-8")
    return {
        "framework_version": FEATURE_FRAMEWORK_VERSION,
        "selected_groups": groups,
        "features": features,
        "manifest_checksum": hashlib.sha256(manifest_bytes).hexdigest(),
        "pii_excluded": True,
        "demographic_features_excluded": True,
    }


def engineer_point_in_time_features(
    df: pd.DataFrame,
    selected_groups: Optional[Sequence[str]] = None,
) -> Tuple[pd.DataFrame, Dict[str, Any]]:
    """
    Compute point-in-time-correct research features from transaction records.
    Required columns: transaction_ref, customer_hash, transaction_created_at, order_amount, total_item_count.
    Optional columns: merchant_hash, is_fraud_label, label_available_at.
    """
    required = {"transaction_ref", "customer_hash", "transaction_created_at", "order_amount", "total_item_count"}
    missing = required - set(df.columns)
    if missing:
        raise ValueError(f"Missing required columns for feature engineering: {sorted(missing)}")

    manifest = get_feature_manifest(selected_groups)
    work = df.copy()
    work["_tx_ts"] = pd.to_datetime(work["transaction_created_at"], utc=True, errors="raise")
    work = work.sort_values(["_tx_ts", "transaction_ref"]).reset_index(drop=True)

    has_avail = "label_available_at" in work.columns and "is_fraud_label" in work.columns
    if has_avail:
        work["_lbl_avail_ts"] = pd.to_datetime(work["label_available_at"], utc=True, errors="coerce")

    n = len(work)
    amounts = work["order_amount"].astype(float).to_numpy()
    items = work["total_item_count"].astype(float).to_numpy()
    ts_sec = np.array([int(t.timestamp()) for t in work["_tx_ts"]], dtype=np.int64)
    customers = work["customer_hash"].astype(str).tolist()
    merchants = work["merchant_hash"].astype(str).tolist() if "merchant_hash" in work.columns else ["m_default"] * n

    # Pre-allocate feature arrays
    feat_arrays: Dict[str, np.ndarray] = {
        "order_amount": amounts,
        "total_item_count": items,
        "amount_z_score_historical": np.zeros(n, dtype=float),
        "customer_tx_count_historical": np.zeros(n, dtype=float),
        "customer_avg_amount_historical": np.zeros(n, dtype=float),
        "amount_deviation_from_baseline": np.ones(n, dtype=float),
        "time_since_prev_tx_hours": np.full(n, -1.0, dtype=float),
        "repeated_amount_pattern_count": np.zeros(n, dtype=float),
        "tx_count_10m": np.zeros(n, dtype=float),
        "tx_count_1h": np.zeros(n, dtype=float),
        "tx_count_24h": np.zeros(n, dtype=float),
        "velocity_acceleration_ratio": np.zeros(n, dtype=float),
        "tx_hour_sin": np.sin(2 * np.pi * work["_tx_ts"].dt.hour.to_numpy() / 24.0),
        "tx_hour_cos": np.cos(2 * np.pi * work["_tx_ts"].dt.hour.to_numpy() / 24.0),
        "tx_day_of_week": work["_tx_ts"].dt.dayofweek.to_numpy(dtype=float),
        "is_unusual_hour_for_customer": np.zeros(n, dtype=float),
        "merchant_tx_count_historical": np.zeros(n, dtype=float),
        "merchant_avg_amount_historical": np.zeros(n, dtype=float),
        "merchant_fraud_rate_historical": np.zeros(n, dtype=float),
    }

    cust_history: Dict[str, List[Tuple[int, float, int]]] = {}
    merch_history: Dict[str, List[Tuple[int, float, Optional[int], Optional[int]]]] = {}
    running_amounts: List[float] = []

    for i in range(n):
        t_i = int(ts_sec[i])
        amt_i = float(amounts[i])
        hr_i = int(work["_tx_ts"].iloc[i].hour)
        c_i = customers[i]
        m_i = merchants[i]

        # Global historical z-score strictly from prior transactions (< i)
        if len(running_amounts) >= 2:
            mean_g = float(np.mean(running_amounts))
            std_g = float(np.std(running_amounts))
            feat_arrays["amount_z_score_historical"][i] = (amt_i - mean_g) / std_g if std_g > 1e-9 else 0.0
        running_amounts.append(amt_i)

        # Customer point-in-time history
        ch = cust_history.get(c_i, [])
        if ch:
            prev_ts = [x[0] for x in ch]
            prev_amts = [x[1] for x in ch]
            prev_hrs = [x[2] for x in ch]
            avg_c = float(np.mean(prev_amts))
            feat_arrays["customer_tx_count_historical"][i] = float(len(ch))
            feat_arrays["customer_avg_amount_historical"][i] = avg_c
            feat_arrays["amount_deviation_from_baseline"][i] = amt_i / avg_c if avg_c > 1e-9 else 1.0
            feat_arrays["time_since_prev_tx_hours"][i] = round((t_i - prev_ts[-1]) / 3600.0, 4)
            feat_arrays["repeated_amount_pattern_count"][i] = float(sum(1 for a in prev_amts if abs(a - amt_i) < 1e-6))

            c10 = sum(1 for pt in prev_ts if t_i - pt <= 600)
            c1h = sum(1 for pt in prev_ts if t_i - pt <= 3600)
            c24 = sum(1 for pt in prev_ts if t_i - pt <= 86400)
            feat_arrays["tx_count_10m"][i] = float(c10)
            feat_arrays["tx_count_1h"][i] = float(c1h)
            feat_arrays["tx_count_24h"][i] = float(c24)
            feat_arrays["velocity_acceleration_ratio"][i] = round(c1h / max(1.0, c24 / 24.0), 4)
            feat_arrays["is_unusual_hour_for_customer"][i] = 1.0 if (len(prev_hrs) >= 3 and hr_i not in prev_hrs) else 0.0

        cust_history.setdefault(c_i, []).append((t_i, amt_i, hr_i))

        # Merchant point-in-time history (labels gated by label_available_at <= t_i)
        mh = merch_history.get(m_i, [])
        if mh:
            feat_arrays["merchant_tx_count_historical"][i] = float(len(mh))
            feat_arrays["merchant_avg_amount_historical"][i] = float(np.mean([x[1] for x in mh]))
            avail_labels = [
                x[2] for x in mh
                if x[2] is not None and x[3] is not None and x[3] <= t_i
            ]
            if avail_labels:
                feat_arrays["merchant_fraud_rate_historical"][i] = float(np.mean(avail_labels))

        lbl_val = int(work["is_fraud_label"].iloc[i]) if has_avail and pd.notna(work["is_fraud_label"].iloc[i]) else None
        lbl_av_sec = int(work["_lbl_avail_ts"].iloc[i].timestamp()) if has_avail and pd.notna(work["_lbl_avail_ts"].iloc[i]) else None
        merch_history.setdefault(m_i, []).append((t_i, amt_i, lbl_val, lbl_av_sec))

    selected_cols = manifest["features"]
    out_df = pd.DataFrame({col: feat_arrays[col] for col in selected_cols})
    manifest["feature_checksum"] = compute_feature_checksum(out_df, selected_cols)
    manifest["row_count"] = n
    return out_df, manifest


def _build_research_estimator(algorithm: str, seed: int) -> Tuple[Any, bool, Optional[str]]:
    if algorithm == "xgboost":
        try:
            import xgboost as xgb
            return xgb.XGBClassifier(n_estimators=80, max_depth=4, random_state=seed, eval_metric="logloss"), True, None
        except ImportError:
            return None, False, "Optional dependency 'xgboost' is not installed."
    if algorithm == "lightgbm":
        try:
            import lightgbm as lgb
            return lgb.LGBMClassifier(n_estimators=80, max_depth=4, random_state=seed, verbose=-1), True, None
        except ImportError:
            return None, False, "Optional dependency 'lightgbm' is not installed."
    if algorithm == "logistic_regression":
        return LogisticRegression(max_iter=500, class_weight="balanced", random_state=seed), True, None
    if algorithm == "decision_tree":
        return DecisionTreeClassifier(max_depth=6, class_weight="balanced", random_state=seed), True, None
    if algorithm == "random_forest":
        return RandomForestClassifier(n_estimators=80, max_depth=8, class_weight="balanced", random_state=seed, n_jobs=1), True, None
    if algorithm == "extra_trees":
        return ExtraTreesClassifier(n_estimators=80, max_depth=8, class_weight="balanced", random_state=seed, n_jobs=1), True, None
    if algorithm == "gradient_boosting":
        return GradientBoostingClassifier(n_estimators=80, max_depth=3, random_state=seed), True, None
    if algorithm == "hist_gradient_boosting":
        return HistGradientBoostingClassifier(max_iter=80, max_depth=4, random_state=seed), True, None
    if algorithm == "isolation_forest":
        return IsolationForest(n_estimators=80, contamination="auto", random_state=seed), True, None
    raise ValueError(f"Unsupported algorithm: {algorithm}")


def run_feature_ablation_suite(
    raw_df: pd.DataFrame,
    dataset_version: str,
    dataset_readiness_status: str,
    leakage_passed: bool,
    ablation_configs: Optional[List[List[str]]] = None,
    algorithm: str = "random_forest",
    seed: int = 42,
    cost_fp: float = 10.0,
    cost_fn: float = 200.0,
) -> Dict[str, Any]:
    """Run offline feature-ablation experiments across feature-group subsets."""
    if not leakage_passed:
        raise ValueError("Ablation refused: dataset failed leakage validation.")
    if dataset_readiness_status != "READY":
        raise ValueError(f"Ablation refused: dataset readiness is '{dataset_readiness_status}', must be 'READY'.")
    if "is_fraud_label" not in raw_df.columns:
        raise ValueError("Ablation requires 'is_fraud_label' column.")

    configs = ablation_configs or [
        list(FEATURE_GROUP_DEFINITIONS.keys()),
        ["core_transaction"],
        ["core_transaction", "customer_behavioral"],
        ["core_transaction", "velocity"],
        ["core_transaction", "temporal"],
        ["core_transaction", "merchant_aggregates"],
    ]

    # Chronological group-safe split (70/30)
    ordered = raw_df.sort_values("transaction_created_at").reset_index(drop=True)
    split_idx = int(len(ordered) * 0.7)
    train_raw = ordered.iloc[:split_idx].reset_index(drop=True)
    test_raw = ordered.iloc[split_idx:].reset_index(drop=True)

    y_train = train_raw["is_fraud_label"].astype(int).to_numpy()
    y_test = test_raw["is_fraud_label"].astype(int).to_numpy()

    runs: List[Dict[str, Any]] = []
    for groups in configs:
        X_full, manifest = engineer_point_in_time_features(ordered, selected_groups=groups)
        X_train = X_full.iloc[:split_idx].reset_index(drop=True)
        X_test = X_full.iloc[split_idx:].reset_index(drop=True)

        estimator, available, unavail_reason = _build_research_estimator(algorithm, seed)
        if not available:
            runs.append({
                "dataset_version": dataset_version,
                "feature_groups": groups,
                "algorithm": algorithm,
                "status": "SKIPPED_UNAVAILABLE",
                "reason": unavail_reason,
            })
            continue

        pipe = Pipeline([
            ("imputer", SimpleImputer(strategy="median")),
            ("scaler", StandardScaler()),
            ("model", estimator),
        ])

        t0 = time.perf_counter()
        if algorithm in UNSUPERVISED_ALGORITHMS:
            pipe.fit(X_train)
            train_ms = (time.perf_counter() - t0) * 1000.0
            t1 = time.perf_counter()
            raw_scores = -pipe.named_steps["model"].score_samples(
                pipe.named_steps["scaler"].transform(pipe.named_steps["imputer"].transform(X_test))
            )
            infer_ms = (time.perf_counter() - t1) * 1000.0
            runs.append({
                "dataset_version": dataset_version,
                "paradigm": "UNSUPERVISED_ANOMALY",
                "feature_groups": groups,
                "feature_manifest_checksum": manifest["manifest_checksum"],
                "feature_checksum": manifest["feature_checksum"],
                "algorithm": algorithm,
                "seed": seed,
                "status": "COMPLETED",
                "training_duration_ms": round(train_ms, 2),
                "inference_latency_ms": round(infer_ms, 2),
                "anomaly_score_mean": round(float(np.mean(raw_scores)), 4),
            })
        else:
            pipe.fit(X_train, y_train)
            train_ms = (time.perf_counter() - t0) * 1000.0
            t1 = time.perf_counter()
            probs = pipe.predict_proba(X_test)[:, 1]
            infer_ms = (time.perf_counter() - t1) * 1000.0
            metrics = compute_advanced_metrics(y_test, probs, cost_fp=cost_fp, cost_fn=cost_fn)
            runs.append({
                "dataset_version": dataset_version,
                "paradigm": "SUPERVISED",
                "feature_groups": groups,
                "feature_count": len(manifest["features"]),
                "feature_manifest_checksum": manifest["manifest_checksum"],
                "feature_checksum": manifest["feature_checksum"],
                "algorithm": algorithm,
                "seed": seed,
                "status": "COMPLETED",
                "training_duration_ms": round(train_ms, 2),
                "inference_latency_ms": round(infer_ms, 2),
                "metrics": metrics,
            })

    return {
        "framework_version": FEATURE_FRAMEWORK_VERSION,
        "dataset_version": dataset_version,
        "advisory_only": True,
        "runs": runs,
    }
