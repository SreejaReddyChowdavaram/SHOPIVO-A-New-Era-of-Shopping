"""
SHOPIVO Sprint 6 — Reproducible ML Experiment Runner.
Supports:
- Strict feature manifest & dataset validation before training
- Reproducible splitting (stratified, chronological, group, group_chronological)
- Training-only preprocessing (SimpleImputer + StandardScaler) & class balancing
- Algorithms: logistic_regression, decision_tree, random_forest, gradient_boosting, xgboost (optional), lightgbm (optional)
- Bounded hyperparameter grid/random search on validation set (never test set)
- Comprehensive classification, probability, calibration, operational & explainability metrics
- Immutable versioned experiment reports & SHA-256 artifact checksums
"""

import hashlib
import json
import platform
import sys
import time
import uuid
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

import joblib
import numpy as np
import pandas as pd
import sklearn
from imblearn.over_sampling import SMOTE, RandomOverSampler
from imblearn.under_sampling import RandomUnderSampler
from sklearn.ensemble import GradientBoostingClassifier, RandomForestClassifier
from sklearn.impute import SimpleImputer
from sklearn.linear_model import LogisticRegression
from sklearn.model_selection import GroupShuffleSplit, ParameterGrid, ParameterSampler, train_test_split
from sklearn.pipeline import Pipeline
from sklearn.preprocessing import StandardScaler
from sklearn.tree import DecisionTreeClassifier

from src.data.feature_manifest import ALLOWED_FEATURES, MANIFEST_VERSION, SCHEMA_VERSION, validate_feature_columns
from src.shadow_eval.calibration_analyzer import analyze_calibration
from src.shadow_eval.metrics_calculator import compute_classification_metrics

ALLOWED_ALGORITHMS = {
    "logistic_regression",
    "decision_tree",
    "random_forest",
    "gradient_boosting",
    "xgboost",
    "lightgbm",
}
ALLOWED_SPLIT_STRATEGIES = {"stratified", "chronological", "group", "group_chronological"}
ALLOWED_IMBALANCE_STRATEGIES = {"class_weight", "smote", "random_undersample", "random_oversample", "none"}

MAX_SEARCH_COMBINATIONS = 12
MAX_TRAINING_DURATION_SEC = 120.0
MAX_EXPERIMENTS_PER_RUN = 6


def _sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def _sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(8192), b""):
            h.update(chunk)
    return h.hexdigest()


def _check_optional_algo(algo: str) -> Tuple[bool, Optional[str]]:
    if algo == "xgboost":
        try:
            import xgboost  # noqa: F401
            return True, None
        except ImportError:
            return False, "Optional dependency 'xgboost' is not installed in this environment."
    if algo == "lightgbm":
        try:
            import lightgbm  # noqa: F401
            return True, None
        except ImportError:
            return False, "Optional dependency 'lightgbm' is not installed in this environment."
    return True, None


def _build_estimator(algo: str, params: Dict[str, Any], seed: int, use_class_weight: bool):
    cw = "balanced" if use_class_weight else None
    if algo == "logistic_regression":
        return LogisticRegression(
            C=float(params.get("C", 1.0)),
            max_iter=int(params.get("max_iter", 500)),
            class_weight=cw,
            random_state=seed,
        )
    if algo == "decision_tree":
        return DecisionTreeClassifier(
            max_depth=params.get("max_depth", 6),
            min_samples_split=int(params.get("min_samples_split", 4)),
            class_weight=cw,
            random_state=seed,
        )
    if algo == "random_forest":
        return RandomForestClassifier(
            n_estimators=int(params.get("n_estimators", 100)),
            max_depth=params.get("max_depth", 8),
            min_samples_split=int(params.get("min_samples_split", 4)),
            class_weight=cw,
            random_state=seed,
            n_jobs=1,
        )
    if algo == "gradient_boosting":
        return GradientBoostingClassifier(
            n_estimators=int(params.get("n_estimators", 100)),
            max_depth=int(params.get("max_depth", 4)),
            learning_rate=float(params.get("learning_rate", 0.1)),
            random_state=seed,
        )
    if algo == "xgboost":
        import xgboost as xgb
        return xgb.XGBClassifier(
            n_estimators=int(params.get("n_estimators", 100)),
            max_depth=int(params.get("max_depth", 5)),
            learning_rate=float(params.get("learning_rate", 0.1)),
            eval_metric="logloss",
            random_state=seed,
        )
    if algo == "lightgbm":
        import lightgbm as lgb
        return lgb.LGBMClassifier(
            n_estimators=int(params.get("n_estimators", 100)),
            max_depth=int(params.get("max_depth", 6)),
            learning_rate=float(params.get("learning_rate", 0.1)),
            is_unbalance=use_class_weight,
            random_state=seed,
            verbose=-1,
        )
    raise ValueError(f"Unsupported algorithm: {algo}")


def _apply_imbalance_training_only(
    X_train: np.ndarray,
    y_train: np.ndarray,
    strategy: str,
    seed: int,
) -> Tuple[np.ndarray, np.ndarray, Dict[str, Any]]:
    orig_dist = {int(k): int(v) for k, v in zip(*np.unique(y_train, return_counts=True))}
    if strategy in ("none", "class_weight"):
        return X_train, y_train, {"strategy": strategy, "original": orig_dist, "balanced": orig_dist}

    minority_count = min(orig_dist.values()) if orig_dist else 0
    if len(orig_dist) < 2 or minority_count < 2:
        return X_train, y_train, {
            "strategy": f"{strategy}_skipped_insufficient_minority",
            "original": orig_dist,
            "balanced": orig_dist,
        }

    if strategy == "smote":
        k = min(3, minority_count - 1)
        sampler = SMOTE(k_neighbors=k, random_state=seed)
    elif strategy == "random_oversample":
        sampler = RandomOverSampler(random_state=seed)
    elif strategy == "random_undersample":
        sampler = RandomUnderSampler(random_state=seed)
    else:
        raise ValueError(f"Unsupported imbalance strategy: {strategy}")

    X_res, y_res = sampler.fit_resample(X_train, y_train)
    bal_dist = {int(k): int(v) for k, v in zip(*np.unique(y_res, return_counts=True))}
    return X_res, y_res, {"strategy": strategy, "original": orig_dist, "balanced": bal_dist}


def _reproducible_split(
    df: pd.DataFrame,
    strategy: str,
    seed: int,
) -> Tuple[pd.DataFrame, pd.DataFrame, pd.DataFrame, Dict[str, Any]]:
    if strategy not in ALLOWED_SPLIT_STRATEGIES:
        raise ValueError(f"Invalid split strategy: {strategy}")

    n = len(df)
    if n < 10:
        raise ValueError(f"Dataset too small ({n} rows) for train/val/test splitting (minimum 10).")

    if strategy == "chronological":
        sort_col = "evaluated_at" if "evaluated_at" in df.columns else df.index
        ordered = df.sort_values(by="evaluated_at").reset_index(drop=True) if "evaluated_at" in df.columns else df.reset_index(drop=True)
        t_end = max(1, int(n * 0.70))
        v_end = max(t_end + 1, int(n * 0.85))
        train_df, val_df, test_df = ordered.iloc[:t_end], ordered.iloc[t_end:v_end], ordered.iloc[v_end:]
    elif strategy in ("group", "group_chronological"):
        group_col = "customer_hash" if "customer_hash" in df.columns else None
        if group_col is None or df[group_col].nunique() < 3:
            raise ValueError("Group split requires 'customer_hash' with at least 3 distinct groups.")
        work = df.sort_values(by="evaluated_at").reset_index(drop=True) if (strategy == "group_chronological" and "evaluated_at" in df.columns) else df.reset_index(drop=True)
        gss1 = GroupShuffleSplit(n_splits=1, test_size=0.30, random_state=seed)
        tr_idx, tmp_idx = next(gss1.split(work, groups=work[group_col]))
        train_df = work.iloc[tr_idx].reset_index(drop=True)
        tmp_df = work.iloc[tmp_idx].reset_index(drop=True)
        gss2 = GroupShuffleSplit(n_splits=1, test_size=0.50, random_state=seed)
        v_idx, te_idx = next(gss2.split(tmp_df, groups=tmp_df[group_col]))
        val_df = tmp_df.iloc[v_idx].reset_index(drop=True)
        test_df = tmp_df.iloc[te_idx].reset_index(drop=True)
    else:
        y = df["is_fraud_label"].astype(int)
        strat = y if y.value_counts().min() >= 2 else None
        train_df, tmp_df = train_test_split(df, test_size=0.30, random_state=seed, stratify=strat)
        y_tmp = tmp_df["is_fraud_label"].astype(int)
        strat2 = y_tmp if strat is not None and y_tmp.value_counts().min() >= 2 else None
        val_df, test_df = train_test_split(tmp_df, test_size=0.50, random_state=seed, stratify=strat2)

    meta = {
        "strategy": strategy,
        "random_seed": seed,
        "train_count": len(train_df),
        "val_count": len(val_df),
        "test_count": len(test_df),
        "train_fraud": int((train_df["is_fraud_label"] == 1).sum()),
        "val_fraud": int((val_df["is_fraud_label"] == 1).sum()),
        "test_fraud": int((test_df["is_fraud_label"] == 1).sum()),
    }
    return train_df.reset_index(drop=True), val_df.reset_index(drop=True), test_df.reset_index(drop=True), meta


def run_experiment(
    df: pd.DataFrame,
    experiment_name: str,
    algorithm: str,
    dataset_version: str = "ds-v1",
    split_strategy: str = "stratified",
    imbalance_strategy: str = "class_weight",
    random_seed: int = 42,
    param_grid: Optional[Dict[str, List[Any]]] = None,
    search_mode: str = "manual",
    max_combinations: int = 4,
    output_root: str = "reports/experiments",
    created_by: str = "admin",
) -> Dict[str, Any]:
    """Execute a single reproducible, bounded offline ML experiment."""
    if algorithm not in ALLOWED_ALGORITHMS:
        raise ValueError(f"Algorithm '{algorithm}' not in allowed list: {sorted(ALLOWED_ALGORITHMS)}")
    if imbalance_strategy not in ALLOWED_IMBALANCE_STRATEGIES:
        raise ValueError(f"Imbalance strategy '{imbalance_strategy}' not allowed.")
    if max_combinations > MAX_SEARCH_COMBINATIONS or max_combinations < 1:
        raise ValueError(f"max_combinations must be between 1 and {MAX_SEARCH_COMBINATIONS}.")

    now = datetime.now(timezone.utc)
    exp_id = f"exp_{now.strftime('%Y%m%dT%H%M%SZ')}_{uuid.uuid4().hex[:8]}"
    exp_dir = Path(output_root) / exp_id
    exp_dir.mkdir(parents=True, exist_ok=False)

    # Check optional dependency availability without silent substitution
    avail, unavail_reason = _check_optional_algo(algorithm)
    if not avail:
        failed_rec = {
            "experiment_id": exp_id,
            "experiment_name": experiment_name,
            "algorithm": algorithm,
            "dataset_version": dataset_version,
            "status": "SKIPPED_UNAVAILABLE",
            "failure_reason": unavail_reason,
            "created_at": now.isoformat(),
        }
        (exp_dir / "experiment_report.json").write_text(json.dumps(failed_rec, indent=2), encoding="utf-8")
        return failed_rec

    # Validate dataset & manifest
    if "is_fraud_label" not in df.columns:
        raise ValueError("Dataset missing target column 'is_fraud_label'.")

    labeled = df[df["is_fraud_label"].isin([0, 1])].copy()
    if len(labeled) < 10 or labeled["is_fraud_label"].nunique() < 2:
        raise ValueError("Dataset lacks sufficient labeled fraud & legitimate records for supervised training.")

    allowed_names = [str(f["name"]) for f in ALLOWED_FEATURES]
    missing_feats = [c for c in allowed_names if c not in labeled.columns]
    if missing_feats:
        raise ValueError(f"Dataset missing manifest features: {missing_feats}")

    manifest_check = validate_feature_columns(allowed_names)
    if not manifest_check["valid"]:
        raise ValueError(f"Feature manifest validation failed: {manifest_check}")

    dataset_checksum = _sha256_bytes(labeled.to_csv(index=False).encode("utf-8"))
    manifest_checksum = _sha256_bytes(json.dumps(ALLOWED_FEATURES, sort_keys=True).encode("utf-8"))

    # Reproducible split BEFORE fitting any preprocessor
    train_df, val_df, test_df, split_meta = _reproducible_split(labeled, split_strategy, random_seed)

    def _extract_xy(part: pd.DataFrame) -> Tuple[np.ndarray, np.ndarray]:
        X_df = part[allowed_names].copy()
        if "has_impossible_travel" in X_df.columns:
            X_df["has_impossible_travel"] = X_df["has_impossible_travel"].map(
                {True: 1, False: 0, "true": 1, "false": 0, 1: 1, 0: 0}
            ).fillna(0).astype(float)
        for c in allowed_names:
            X_df[c] = pd.to_numeric(X_df[c], errors="coerce")
        return X_df.to_numpy(dtype=float), part["is_fraud_label"].to_numpy(dtype=int)

    X_train_raw, y_train = _extract_xy(train_df)
    X_val_raw, y_val = _extract_xy(val_df)
    X_test_raw, y_test = _extract_xy(test_df)

    # Fit preprocessing strictly on training data
    preprocessor = Pipeline([
        ("imputer", SimpleImputer(strategy="median")),
        ("scaler", StandardScaler()),
    ])
    X_train_proc = preprocessor.fit_transform(X_train_raw)
    X_val_proc = preprocessor.transform(X_val_raw)
    X_test_proc = preprocessor.transform(X_test_raw)

    # Class balancing strictly on training partition
    X_train_bal, y_train_bal, balance_meta = _apply_imbalance_training_only(
        X_train_proc, y_train, imbalance_strategy, random_seed
    )

    # Bounded hyperparameter search on validation set
    if not param_grid:
        candidates = [{}]
    elif search_mode == "random":
        candidates = list(ParameterSampler(param_grid, n_iter=min(max_combinations, 12), random_state=random_seed))
    else:
        candidates = list(ParameterGrid(param_grid))[:max_combinations]

    t_start = time.perf_counter()
    best_model = None
    best_params: Dict[str, Any] = {}
    best_val_f1 = -1.0

    for params in candidates:
        if (time.perf_counter() - t_start) > MAX_TRAINING_DURATION_SEC:
            break
        est = _build_estimator(algorithm, params, random_seed, imbalance_strategy == "class_weight")
        est.fit(X_train_bal, y_train_bal)
        val_prob = est.predict_proba(X_val_proc)[:, 1]
        val_pred = (val_prob >= 0.5).astype(int)
        val_m = compute_classification_metrics(y_val, val_pred, val_prob)
        score = val_m.get("f1", 0.0) if val_m.get("status") == "AVAILABLE" else 0.0
        if best_model is None or score > best_val_f1:
            best_val_f1 = score
            best_model = est
            best_params = dict(params)

    training_duration_ms = round((time.perf_counter() - t_start) * 1000.0, 2)

    # Final evaluation on held-out test set + latency measurement
    latencies: List[float] = []
    for i in range(len(X_test_proc)):
        t0 = time.perf_counter()
        _ = best_model.predict_proba(X_test_proc[i : i + 1])
        latencies.append((time.perf_counter() - t0) * 1000.0)
    avg_lat = round(float(np.mean(latencies)), 4) if latencies else 0.0
    p95_lat = round(float(np.percentile(latencies, 95)), 4) if latencies else 0.0

    test_prob = best_model.predict_proba(X_test_proc)[:, 1]
    test_pred = (test_prob >= 0.5).astype(int)
    test_metrics = compute_classification_metrics(y_test, test_pred, test_prob)
    calibration = analyze_calibration(y_test, test_prob)

    # Feature importance / explainability
    explainability: Dict[str, Any] = {"method": "unavailable", "importances": {}}
    if hasattr(best_model, "feature_importances_"):
        explainability = {
            "method": "feature_importances_",
            "importances": {allowed_names[i]: round(float(best_model.feature_importances_[i]), 6) for i in range(len(allowed_names))},
        }
    elif hasattr(best_model, "coef_"):
        coefs = np.abs(best_model.coef_[0])
        explainability = {
            "method": "coefficient_magnitude",
            "importances": {allowed_names[i]: round(float(coefs[i]), 6) for i in range(len(allowed_names))},
        }

    # Save versioned artifacts
    model_path = exp_dir / "model.joblib"
    prep_path = exp_dir / "preprocessor.joblib"
    joblib.dump(best_model, model_path)
    joblib.dump({"preprocessor": preprocessor, "features": allowed_names}, prep_path)
    artifact_checksum = _sha256_file(model_path)
    artifact_size = model_path.stat().st_size

    report = {
        "experiment_id": exp_id,
        "experiment_name": experiment_name,
        "algorithm": algorithm,
        "dataset_version": dataset_version,
        "feature_schema_version": SCHEMA_VERSION,
        "label_schema_version": "1.0.0",
        "feature_manifest_version": MANIFEST_VERSION,
        "status": "COMPLETED",
        "created_by": created_by,
        "created_at": now.isoformat(),
        "random_seed": random_seed,
        "split": split_meta,
        "imbalance": balance_meta,
        "hyperparameters": best_params,
        "search_candidates_evaluated": len(candidates),
        "dataset_checksum": dataset_checksum,
        "manifest_checksum": manifest_checksum,
        "artifact_checksum": artifact_checksum,
        "artifact_size_bytes": artifact_size,
        "artifact_path": str(model_path),
        "training_duration_ms": training_duration_ms,
        "avg_inference_latency_ms": avg_lat,
        "p95_inference_latency_ms": p95_lat,
        "test_metrics": test_metrics,
        "calibration": calibration,
        "explainability": explainability,
        "environment": {
            "python": sys.version.split()[0],
            "platform": platform.platform(),
            "scikit_learn": sklearn.__version__,
        },
        "advisory_only": True,
    }

    (exp_dir / "experiment_report.json").write_text(json.dumps(report, indent=2, default=str), encoding="utf-8")
    (exp_dir / "split_metadata.json").write_text(json.dumps(split_meta, indent=2), encoding="utf-8")
    (exp_dir / "feature_manifest.json").write_text(json.dumps(ALLOWED_FEATURES, indent=2), encoding="utf-8")
    return report


def compare_experiments(reports: List[Dict[str, Any]]) -> Dict[str, Any]:
    """Compare completed experiments, marking non-equivalent methodologies."""
    completed = [r for r in reports if r.get("status") == "COMPLETED"]
    if not completed:
        return {"compatible": False, "rows": [], "advisory_recommendation": None}

    ds_versions = {r.get("dataset_version") for r in completed}
    schemas = {r.get("feature_schema_version") for r in completed}
    equivalent = len(ds_versions) == 1 and len(schemas) == 1

    rows = []
    for r in completed:
        tm = r.get("test_metrics", {})
        cal = r.get("calibration", {})
        rows.append({
            "experiment_id": r["experiment_id"],
            "algorithm": r["algorithm"],
            "dataset_version": r["dataset_version"],
            "feature_schema_version": r["feature_schema_version"],
            "precision": tm.get("precision"),
            "recall": tm.get("recall"),
            "f1": tm.get("f1"),
            "fpr": tm.get("false_positive_rate"),
            "fnr": tm.get("false_negative_rate"),
            "roc_auc": tm.get("roc_auc"),
            "pr_auc": tm.get("pr_auc"),
            "brier_score": cal.get("brier_score"),
            "ece": cal.get("expected_calibration_error"),
            "avg_latency_ms": r.get("avg_inference_latency_ms"),
            "artifact_size_bytes": r.get("artifact_size_bytes"),
        })

    sufficient = all(r.get("split", {}).get("test_count", 0) >= 10 for r in completed)
    best = max(rows, key=lambda x: (x.get("f1") or 0.0, x.get("pr_auc") or 0.0)) if (equivalent and sufficient) else None

    return {
        "equivalent_methodology": equivalent,
        "rows": rows,
        "advisory_recommendation": {
            "advisory_only": True,
            "recommended_experiment_id": best["experiment_id"],
            "algorithm": best["algorithm"],
            "criteria": "Highest test F1 with PR-AUC tiebreaker on equivalent dataset & schema",
        } if best else None,
    }
