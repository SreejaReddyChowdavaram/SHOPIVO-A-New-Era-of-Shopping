"""
SHOPIVO — Offline Fraud Detection ML Training Pipeline (Sprint 3A)

Orchestrates the end-to-end offline training workflow:
1. Load dataset (from local CSV or SHOPIVO backend API)
2. Validate dataset schema, quality, and labels
3. Run Exploratory Data Analysis (EDA) & generate figures
4. Feature engineering & leakage prevention
5. Split data (train / val / test)
6. Train 4 candidate models (Logistic Regression, Random Forest, XGBoost, LightGBM)
7. Evaluate models on validation & test sets (metrics, thresholds, ROC/PR/CM)
8. Compute feature importance & SHAP explainability
9. Save versioned model artifacts with SHA-256 checksums
10. Optionally register models in Spring Boot FraudModelMetadata registry (as INACTIVE)

Usage:
    python train.py --csv data/shopivo_fraud_dataset.csv
    python train.py --from-api --register
"""

import argparse
import json
import sys
from pathlib import Path
from datetime import datetime, timezone

# Ensure ml/ is on sys.path
ML_ROOT = Path(__file__).resolve().parent
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.utils.config_loader import load_config
from src.utils.logging_utils import setup_logging
from src.data.dataset_loader import download_dataset, load_dataset, parse_schema_version
from src.data.dataset_validator import validate_dataset, get_class_distribution
from src.preprocessing.eda import run_eda
from src.features.feature_engineering import FeatureEngineer
from src.preprocessing.data_splitter import DataSplitter
from src.training.trainer import ModelTrainer
from src.evaluation.evaluator import ModelEvaluator
from src.evaluation.explainability import compute_feature_importance
from src.registry.artifact_manager import ArtifactManager
from src.registry.spring_registry import SpringRegistryClient


def run_pipeline(
    csv_path: str = None,
    from_api: bool = False,
    register: bool = False,
    model_version: str = "1.0.0",
    dataset_version: str = "v1",
    skip_eda: bool = False,
):
    config = load_config()
    log_path = Path(config["paths"]["reports_dir"]) / "training_pipeline.log"
    logger = setup_logging("shopivo_ml", log_file=str(log_path))

    logger.info("═══════════════════════════════════════════════════════════")
    logger.info("  SHOPIVO Offline Fraud Detection ML Training Pipeline")
    logger.info("  Mode: OFFLINE TRAINING ONLY (No live transaction impact)")
    logger.info("═══════════════════════════════════════════════════════════")

    # 1. Acquire Dataset
    target_csv = csv_path or config["paths"]["raw_dataset"]
    if from_api:
        target_csv = download_dataset(config=config, output_path=target_csv)

    schema_version = parse_schema_version(target_csv)
    df = load_dataset(file_path=target_csv, config=config)

    # 2. Validate Dataset
    val_report = validate_dataset(df, schema_version=schema_version, config=config)
    class_dist = get_class_distribution(df)

    reports_dir = Path(config["paths"]["reports_dir"])
    reports_dir.mkdir(parents=True, exist_ok=True)
    with open(reports_dir / "validation_report.txt", "w", encoding="utf-8") as f:
        f.write(val_report.summary())

    if not val_report.passed:
        logger.error("Dataset validation FAILED. Aborting training.")
        for err in val_report.errors:
            logger.error("  ERROR: %s", err)
        sys.exit(1)

    # Check minimum labeled sample count for training
    if class_dist.get("total_labeled", 0) < 10 or class_dist.get("fraud", 0) < 2 or class_dist.get("legitimate", 0) < 2:
        logger.error(
            "Insufficient labeled samples for supervised training: %s. "
            "Need at least 10 labeled samples with >=2 fraud and >=2 legitimate.",
            class_dist,
        )
        sys.exit(1)

    # 3. EDA
    eda_summary = {}
    if not skip_eda:
        eda_summary = run_eda(df, config=config)

    # 4. Feature Engineering & Data Splitting
    # Split BEFORE fitting scaler to prevent data leakage!
    labeled_df = df[df[config["features"]["target_column"]].isin([0, 1])].copy()
    evaluated_at = labeled_df["evaluated_at"] if "evaluated_at" in labeled_df.columns else None

    splitter = DataSplitter(config=config)
    raw_train, y_train, raw_val, y_val, raw_test, y_test = splitter.split(
        labeled_df,
        labeled_df[config["features"]["target_column"]].astype(int),
        evaluated_at=evaluated_at,
    )

    fe = FeatureEngineer(config=config)
    X_train, y_train = fe.prepare_features(raw_train, fit=True)
    X_val, y_val = fe.prepare_features(raw_val, fit=False) if len(raw_val) > 0 else (raw_val, y_val)
    X_test, y_test = fe.prepare_features(raw_test, fit=False) if len(raw_test) > 0 else (raw_test, y_test)

    scaler_path = Path(config["paths"]["models_dir"]) / "feature_scaler.joblib"
    fe.save_scaler(str(scaler_path))

    # 5. Train Models
    trainer = ModelTrainer(config=config)
    trained_models = trainer.train_all(X_train, y_train, feature_names=fe.feature_names)

    # 6. Evaluate Models
    evaluator = ModelEvaluator(config=config)
    eval_results = evaluator.evaluate_all(trained_models, X_val, y_val, X_test, y_test)

    # 7. Explainability (Feature Importance & SHAP)
    importance_results = compute_feature_importance(
        trained_models, X_test, fe.feature_names, config=config
    )

    # 8. Save Artifacts
    artifact_mgr = ArtifactManager(config=config)
    saved_artifacts = []
    for name, model in trained_models.items():
        meta = artifact_mgr.save_model(
            model=model,
            model_name=name,
            model_version=model_version,
            feature_names=fe.feature_names,
            training_metadata=trainer.training_metadata.get(name, {}),
            evaluation_metrics=eval_results.get(name, {}),
            dataset_version=dataset_version,
        )
        saved_artifacts.append(meta)

    # 9. Register in Spring Boot Registry (Optional, always INACTIVE)
    registrations = {}
    if register:
        registry_client = SpringRegistryClient(config=config)
        registrations = registry_client.register_all_models(
            saved_artifacts, eval_results, importance_results
        )

    # 10. Save Full Pipeline Summary
    summary = {
        "run_at": datetime.now(timezone.utc).isoformat(),
        "dataset": {
            "path": str(target_csv),
            "schema_version": schema_version,
            "class_distribution": class_dist,
        },
        "splitting": splitter.split_metadata,
        "features": fe.get_feature_metadata(),
        "models_trained": list(trained_models.keys()),
        "evaluation": {
            name: {k: v for k, v in res.items() if k not in ("test_proba", "test_true")}
            for name, res in eval_results.items()
        },
        "feature_importance": importance_results,
        "artifacts": [a["artifact"] for a in saved_artifacts],
        "registrations": registrations,
    }

    summary_path = reports_dir / "pipeline_summary.json"
    with open(summary_path, "w", encoding="utf-8") as f:
        json.dump(summary, f, indent=2, default=str)

    logger.info("Pipeline complete! Summary saved to %s", summary_path)
    return summary


def main():
    parser = argparse.ArgumentParser(description="SHOPIVO Offline Fraud ML Training Pipeline")
    parser.add_argument("--csv", type=str, default=None, help="Path to local fraud dataset CSV")
    parser.add_argument("--from-api", action="store_true", help="Download dataset from SHOPIVO admin API")
    parser.add_argument("--register", action="store_true", help="Register trained models in Spring Boot registry (as INACTIVE)")
    parser.add_argument("--model-version", type=str, default="1.0.0", help="Semantic version for trained models")
    parser.add_argument("--dataset-version", type=str, default="v1", help="Dataset version tag")
    parser.add_argument("--skip-eda", action="store_true", help="Skip EDA figure generation")
    args = parser.parse_args()

    run_pipeline(
        csv_path=args.csv,
        from_api=args.from_api,
        register=args.register,
        model_version=args.model_version,
        dataset_version=args.dataset_version,
        skip_eda=args.skip_eda,
    )


if __name__ == "__main__":
    main()
