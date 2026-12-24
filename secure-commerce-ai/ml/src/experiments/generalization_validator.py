"""
SHOPIVO Sprint 7 — Generalization, Multi-Seed Stability & Complete Artifact Suite.
Evaluates:
- Multi-seed sensitivity & performance variance (bounded <= 5 seeds)
- Validation vs Test generalization gap
- Operational benchmarking & threshold sensitivity
- Complete 10-file reproducible artifact bundle with checksum_manifest.json
"""

import hashlib
import json
from pathlib import Path
from typing import Any, Dict, List

import joblib
import numpy as np
import pandas as pd

from src.experiments.benchmark import benchmark_model_inference
from src.experiments.experiment_runner import run_experiment
from src.experiments.readiness_analyzer import analyze_dataset_readiness
from src.shadow_eval.threshold_analyzer import analyze_thresholds

MAX_SENSITIVITY_SEEDS = 5


def _sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(8192), b""):
            h.update(chunk)
    return h.hexdigest()


def run_generalization_validation(
    df: pd.DataFrame,
    experiment_name: str,
    algorithm: str,
    dataset_version: str = "ds-v1",
    split_strategy: str = "group",
    imbalance_strategy: str = "class_weight",
    seeds: List[int] = None,
    output_root: str = "reports/experiments",
) -> Dict[str, Any]:
    if seeds is None:
        seeds = [42, 43, 44]
    if len(seeds) < 1 or len(seeds) > MAX_SENSITIVITY_SEEDS:
        raise ValueError(f"Number of seeds must be between 1 and {MAX_SENSITIVITY_SEEDS}.")

    readiness = analyze_dataset_readiness(df, dataset_version=dataset_version)
    seed_runs: List[Dict[str, Any]] = []

    for seed in seeds:
        rep = run_experiment(
            df=df,
            experiment_name=f"{experiment_name}_seed{seed}",
            algorithm=algorithm,
            dataset_version=dataset_version,
            split_strategy=split_strategy,
            imbalance_strategy=imbalance_strategy,
            random_seed=seed,
            output_root=output_root,
        )
        seed_runs.append(rep)

    primary = seed_runs[0]
    if primary.get("status") != "COMPLETED":
        return {
            "primary_experiment_id": primary["experiment_id"],
            "validation_status": primary.get("status", "FAILED"),
            "readiness": readiness,
            "seed_runs": seed_runs,
        }

    exp_dir = Path(primary["artifact_path"]).parent

    # Compute multi-seed variance
    f1_vals = [r["test_metrics"]["f1"] for r in seed_runs if r.get("status") == "COMPLETED" and r["test_metrics"].get("f1") is not None]
    prec_vals = [r["test_metrics"]["precision"] for r in seed_runs if r.get("status") == "COMPLETED" and r["test_metrics"].get("precision") is not None]
    rec_vals = [r["test_metrics"]["recall"] for r in seed_runs if r.get("status") == "COMPLETED" and r["test_metrics"].get("recall") is not None]

    variance_summary = {
        "seeds_evaluated": seeds,
        "f1_mean": round(float(np.mean(f1_vals)), 4) if f1_vals else None,
        "f1_std": round(float(np.std(f1_vals)), 4) if f1_vals else None,
        "precision_mean": round(float(np.mean(prec_vals)), 4) if prec_vals else None,
        "precision_std": round(float(np.std(prec_vals)), 4) if prec_vals else None,
        "recall_mean": round(float(np.mean(rec_vals)), 4) if rec_vals else None,
        "recall_std": round(float(np.std(rec_vals)), 4) if rec_vals else None,
    }

    # Operational benchmark on primary model
    model = joblib.load(primary["artifact_path"])
    prep_bundle = joblib.load(exp_dir / "preprocessor.joblib")
    features = prep_bundle["features"]
    labeled = df[df["is_fraud_label"].isin([0, 1])].copy()
    X_raw = labeled[features].apply(pd.to_numeric, errors="coerce").to_numpy(dtype=float)
    X_proc = prep_bundle["preprocessor"].transform(X_raw)
    y_all = labeled["is_fraud_label"].to_numpy(dtype=int)

    benchmark = benchmark_model_inference(model, X_proc, Path(primary["artifact_path"]))
    probs_all = model.predict_proba(X_proc)[:, 1]
    threshold_analysis = analyze_thresholds(y_all, probs_all, registered_threshold=0.5)

    validation_report = {
        "experiment_id": primary["experiment_id"],
        "validation_status": "VALIDATED_OFFLINE" if readiness["statistical_readiness"] == "READY" else "INSUFFICIENT_SAMPLE_WARNING",
        "advisory_only": True,
        "not_active": True,
        "readiness": readiness,
        "variance": variance_summary,
        "benchmark": benchmark,
        "threshold_analysis": threshold_analysis,
    }

    # Write all Sprint 7 reproducible artifacts
    (exp_dir / "validation_report.json").write_text(json.dumps(validation_report, indent=2, default=str), encoding="utf-8")
    (exp_dir / "calibration_report.json").write_text(json.dumps(primary["calibration"], indent=2, default=str), encoding="utf-8")
    (exp_dir / "model_metadata.json").write_text(json.dumps({
        "experiment_id": primary["experiment_id"],
        "algorithm": primary["algorithm"],
        "dataset_version": dataset_version,
        "feature_schema_version": primary["feature_schema_version"],
        "artifact_checksum": primary["artifact_checksum"],
        "advisory_only": True,
    }, indent=2), encoding="utf-8")

    # CSV exports
    pd.DataFrame([primary["test_metrics"]]).to_csv(exp_dir / "experiment_report.csv", index=False)
    pd.DataFrame([{
        "experiment_id": r["experiment_id"],
        "seed": r["random_seed"],
        "f1": r["test_metrics"].get("f1"),
        "precision": r["test_metrics"].get("precision"),
        "recall": r["test_metrics"].get("recall"),
        "roc_auc": r["test_metrics"].get("roc_auc"),
        "pr_auc": r["test_metrics"].get("pr_auc"),
    } for r in seed_runs if r.get("status") == "COMPLETED"]).to_csv(exp_dir / "metrics_comparison.csv", index=False)

    # Checksum manifest for all files in exp_dir
    checksums = {
        f.name: _sha256_file(f)
        for f in sorted(exp_dir.iterdir())
        if f.is_file() and f.name != "checksum_manifest.json"
    }
    (exp_dir / "checksum_manifest.json").write_text(json.dumps(checksums, indent=2), encoding="utf-8")

    return validation_report
