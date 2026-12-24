"""
SHOPIVO Sprint 8 — Rule-Engine vs ML Comparative Evaluator.
Evaluates the authoritative Rule Engine (rule_risk_score >= 50) and all available
ML candidate models on the exact same held-out test split, with strict leakage
prevention, bounded stability checks, threshold sensitivity, calibration,
benchmarking, and privacy-safe error analysis.
"""

import uuid
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional

import joblib
import numpy as np
import pandas as pd

from src.data.feature_manifest import ALLOWED_FEATURES, EXCLUDED_COLUMNS, MANIFEST_VERSION, SCHEMA_VERSION
from src.experiments.benchmark import benchmark_model_inference
from src.experiments.experiment_runner import (
    _check_optional_algo,
    _reproducible_split,
    run_experiment,
)
from src.research.dataset_eligibility import evaluate_dataset_eligibility
from src.research.error_analysis import analyze_prediction_errors
from src.shadow_eval.calibration_analyzer import analyze_calibration
from src.shadow_eval.metrics_calculator import compute_classification_metrics
from src.shadow_eval.report_manager import RULE_ALERT_THRESHOLD
from src.shadow_eval.threshold_analyzer import analyze_thresholds

CANDIDATE_ALGORITHMS = [
    "logistic_regression",
    "decision_tree",
    "random_forest",
    "gradient_boosting",
    "lightgbm",
    "xgboost",
]
MAX_STABILITY_SEEDS = 3


def run_sprint8_evaluation(
    df: pd.DataFrame,
    dataset_version: str = "ds-v1",
    data_origin: str = "REAL",
    split_strategy: str = "group",
    imbalance_strategy: str = "class_weight",
    random_seed: int = 42,
    stability_seeds: Optional[List[int]] = None,
    output_root: str = "reports/sprint8",
    experiments_root: str = "reports/experiments",
    ml_threshold: float = 0.50,
) -> Dict[str, Any]:
    run_id = f"s8_{uuid.uuid4().hex[:12]}"
    created_at = datetime.now(timezone.utc).isoformat()
    eligibility = evaluate_dataset_eligibility(
        df=df,
        dataset_version=dataset_version,
        data_origin=data_origin,
        expected_schema_version=SCHEMA_VERSION,
    )

    if not eligibility["can_train_and_compare_offline"]:
        return {
            "run_id": run_id,
            "created_at": created_at,
            "evaluation_status": "BLOCKED_NOT_ELIGIBLE",
            "advisory_only": True,
            "not_active": True,
            "eligibility": eligibility,
            "rule_engine_metrics": {"status": "UNAVAILABLE", "reason": "Dataset not eligible."},
            "model_comparisons": [],
            "conclusion": {
                "answer": "INCONCLUSIVE — insufficient evidence",
                "rationale": "Dataset failed evaluation eligibility gate.",
            },
        }

    labeled_df = df[df["is_fraud_label"].isin([0, 1])].copy().reset_index(drop=True)
    _, _, test_df, split_meta = _reproducible_split(labeled_df, split_strategy, random_seed)
    y_test = test_df["is_fraud_label"].to_numpy(dtype=int)
    pos_test = int((y_test == 1).sum())
    neg_test = int((y_test == 0).sum())
    test_class_sufficient = pos_test > 0 and neg_test > 0
    test_class_warning = (
        None
        if test_class_sufficient
        else f"Test split has {pos_test} fraud and {neg_test} legitimate samples; ROC-AUC, PR-AUC, and fraud recall cannot be reliably interpreted."
    )

    # Evaluate authoritative Rule Engine on the exact same held-out test set
    has_rule_scores = "rule_risk_score" in test_df.columns and test_df["rule_risk_score"].notna().all()
    if has_rule_scores:
        rule_scores = pd.to_numeric(test_df["rule_risk_score"], errors="coerce").fillna(0).to_numpy(dtype=int)
        y_rule = (rule_scores >= RULE_ALERT_THRESHOLD).astype(int)
        rule_metrics = compute_classification_metrics(y_test, y_rule)
        rule_metrics["prediction_coverage"] = 1.0
        rule_metrics["threshold_rule"] = f"rule_risk_score >= {RULE_ALERT_THRESHOLD}"
    else:
        y_rule = np.zeros(len(y_test), dtype=int)
        rule_metrics = {
            "status": "UNAVAILABLE",
            "reason": "rule_risk_score column missing or incomplete in evaluation dataset.",
            "prediction_coverage": 0.0,
        }

    # Train & evaluate each candidate algorithm strictly without comparator/target leakage
    model_comparisons: List[Dict[str, Any]] = []
    best_model_entry: Optional[Dict[str, Any]] = None
    best_model_probs: Optional[np.ndarray] = None
    best_model_preds: Optional[np.ndarray] = None
    best_calibration: Dict[str, Any] = {}
    best_thresholds: Dict[str, Any] = {}

    for algo in CANDIDATE_ALGORITHMS:
        avail, avail_reason = _check_optional_algo(algo)
        if not avail:
            model_comparisons.append({
                "algorithm": algo,
                "status": "NOT_AVAILABLE",
                "reason": avail_reason,
                "metrics": None,
            })
            continue

        exp_rep = run_experiment(
            df=labeled_df,
            experiment_name=f"{run_id}_{algo}",
            algorithm=algo,
            dataset_version=dataset_version,
            split_strategy=split_strategy,
            imbalance_strategy=imbalance_strategy,
            random_seed=random_seed,
            max_combinations=1,
            output_root=experiments_root,
        )
        if exp_rep.get("status") != "COMPLETED":
            model_comparisons.append({
                "algorithm": algo,
                "status": "FAILED",
                "reason": exp_rep.get("failure_reason", "Experiment failed"),
                "metrics": None,
            })
            continue

        exp_dir = Path(exp_rep["artifact_path"]).parent
        model = joblib.load(exp_rep["artifact_path"])
        prep = joblib.load(exp_dir / "preprocessor.joblib")
        features = prep["features"]

        X_raw = test_df[features].apply(pd.to_numeric, errors="coerce").to_numpy(dtype=float)
        X_proc = prep["preprocessor"].transform(X_raw)
        y_prob = model.predict_proba(X_proc)[:, 1]
        y_pred = (y_prob >= ml_threshold).astype(int)

        m_metrics = compute_classification_metrics(y_test, y_pred, y_prob=y_prob)
        m_metrics["prediction_coverage"] = 1.0
        bench = benchmark_model_inference(model, X_proc, Path(exp_rep["artifact_path"]), single_iterations=30)

        entry = {
            "algorithm": algo,
            "status": "EVALUATED",
            "experiment_id": exp_rep["experiment_id"],
            "artifact_checksum": exp_rep["artifact_checksum"],
            "metrics": m_metrics,
            "calibration": exp_rep.get("calibration", {}),
            "explainability": exp_rep.get("explainability", {}),
            "benchmark": bench,
            "training_duration_ms": exp_rep.get("training_duration_ms"),
        }
        model_comparisons.append(entry)

        if best_model_entry is None or (m_metrics.get("f1", 0.0) > best_model_entry["metrics"].get("f1", 0.0)):
            best_model_entry = entry
            best_model_probs = y_prob
            best_model_preds = y_pred
            best_calibration = analyze_calibration(y_test, y_prob)
            best_thresholds = analyze_thresholds(y_test, y_prob, registered_threshold=ml_threshold)

    # Offline combined advisory analysis (strictly offline & non-authoritative)
    offline_combined: Dict[str, Any] = {"status": "UNAVAILABLE", "advisory_only": True}
    error_analysis: Dict[str, Any] = {"status": "UNAVAILABLE"}
    if best_model_preds is not None and has_rule_scores:
        y_or = ((y_rule == 1) | (best_model_preds == 1)).astype(int)
        y_and = ((y_rule == 1) & (best_model_preds == 1)).astype(int)
        offline_combined = {
            "status": "AVAILABLE",
            "advisory_only": True,
            "not_active": True,
            "best_ml_algorithm": best_model_entry["algorithm"],
            "rule_or_ml_metrics": compute_classification_metrics(y_test, y_or),
            "rule_and_ml_metrics": compute_classification_metrics(y_test, y_and),
        }
        error_analysis = analyze_prediction_errors(
            test_df=test_df,
            y_true=y_test,
            y_rule=y_rule,
            y_ml=best_model_preds,
            feature_names=[str(f["name"]) for f in ALLOWED_FEATURES],
        )

    # Bounded stability check across seeds & split strategies
    seeds_to_run = (stability_seeds or [42, 43, 44])[:MAX_STABILITY_SEEDS]
    stability_algo = best_model_entry["algorithm"] if best_model_entry else "logistic_regression"
    seed_runs: List[Dict[str, Any]] = []
    for s in seeds_to_run:
        r = run_experiment(
            df=labeled_df,
            experiment_name=f"{run_id}_stab_s{s}",
            algorithm=stability_algo,
            dataset_version=dataset_version,
            split_strategy=split_strategy,
            imbalance_strategy=imbalance_strategy,
            random_seed=s,
            max_combinations=1,
            output_root=experiments_root,
        )
        if r.get("status") == "COMPLETED":
            seed_runs.append({
                "seed": s,
                "split_strategy": split_strategy,
                "f1": r["test_metrics"].get("f1"),
                "precision": r["test_metrics"].get("precision"),
                "recall": r["test_metrics"].get("recall"),
                "roc_auc": r["test_metrics"].get("roc_auc"),
                "pr_auc": r["test_metrics"].get("pr_auc"),
            })

    alt_split = "chronological" if split_strategy != "chronological" else "stratified"
    split_comparison: List[Dict[str, Any]] = []
    for sp in [split_strategy, alt_split]:
        try:
            rs = run_experiment(
                df=labeled_df,
                experiment_name=f"{run_id}_split_{sp}",
                algorithm=stability_algo,
                dataset_version=dataset_version,
                split_strategy=sp,
                imbalance_strategy=imbalance_strategy,
                random_seed=random_seed,
                max_combinations=1,
                output_root=experiments_root,
            )
            if rs.get("status") == "COMPLETED":
                split_comparison.append({
                    "split_strategy": sp,
                    "f1": rs["test_metrics"].get("f1"),
                    "precision": rs["test_metrics"].get("precision"),
                    "recall": rs["test_metrics"].get("recall"),
                    "pr_auc": rs["test_metrics"].get("pr_auc"),
                })
        except Exception as exc:
            split_comparison.append({"split_strategy": sp, "status": "SKIPPED", "reason": str(exc)})

    f1_list = [x["f1"] for x in seed_runs if x.get("f1") is not None]
    stability = {
        "algorithm_tested": stability_algo,
        "exploratory_only": not eligibility["is_real_world_conclusive"],
        "seeds_evaluated": seeds_to_run,
        "seed_runs": seed_runs,
        "f1_mean": round(float(np.mean(f1_list)), 4) if f1_list else None,
        "f1_std": round(float(np.std(f1_list)), 4) if f1_list else None,
        "split_comparison": split_comparison,
    }

    # Honest Research Conclusion
    if not eligibility["is_real_world_conclusive"]:
        conclusion = {
            "answer": "INCONCLUSIVE — insufficient evidence",
            "rationale": (
                f"Eligibility status is '{eligibility['eligibility_status']}' with data_origin='{data_origin}'. "
                "Real adjudicated production fraud data is required before claiming predictive improvement over the rule engine."
            ),
        }
    elif best_model_entry and has_rule_scores and best_model_entry["metrics"].get("f1", 0.0) > rule_metrics.get("f1", 0.0):
        conclusion = {
            "answer": "YES — preliminary evidence",
            "rationale": (
                f"{best_model_entry['algorithm']} achieved F1={best_model_entry['metrics']['f1']} vs Rule Engine "
                f"F1={rule_metrics['f1']} on held-out real adjudicated test records (n={len(y_test)})."
            ),
        }
    else:
        conclusion = {
            "answer": "NO — no demonstrated improvement",
            "rationale": "Evaluated ML models did not outperform the authoritative rule engine on the held-out real test split.",
        }

    return {
        "run_id": run_id,
        "created_at": created_at,
        "evaluation_status": "COMPLETED_EXPLORATORY" if not eligibility["is_real_world_conclusive"] else "COMPLETED",
        "advisory_only": True,
        "not_active": True,
        "methodology": {
            "feature_schema_version": SCHEMA_VERSION,
            "manifest_version": MANIFEST_VERSION,
            "split_strategy": split_strategy,
            "imbalance_strategy": imbalance_strategy,
            "random_seed": random_seed,
            "ml_threshold": ml_threshold,
            "split_metadata": split_meta,
            "test_positive_count": pos_test,
            "test_negative_count": neg_test,
            "test_class_representation_sufficient": test_class_sufficient,
            "test_class_warning": test_class_warning,
            "excluded_leakage_columns": sorted(EXCLUDED_COLUMNS.keys()),
        },
        "eligibility": eligibility,
        "rule_engine_metrics": rule_metrics,
        "model_comparisons": model_comparisons,
        "best_model_summary": {
            "algorithm": best_model_entry["algorithm"],
            "experiment_id": best_model_entry["experiment_id"],
            "metrics": best_model_entry["metrics"],
            "explainability": best_model_entry["explainability"],
            "benchmark": best_model_entry["benchmark"],
        } if best_model_entry else None,
        "offline_combined_advisory": offline_combined,
        "threshold_analysis": best_thresholds,
        "calibration_report": best_calibration,
        "error_analysis": error_analysis,
        "stability": stability,
        "conclusion": conclusion,
    }
