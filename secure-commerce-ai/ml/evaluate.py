"""
SHOPIVO — Standalone Model Evaluation & Comparison Script

Loads saved model artifacts and evaluates/compares them against a test CSV.
"""

import argparse
import json
import sys
from pathlib import Path
import joblib

ML_ROOT = Path(__file__).resolve().parent
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.utils.config_loader import load_config
from src.utils.logging_utils import setup_logging
from src.data.dataset_loader import load_dataset
from src.features.feature_engineering import FeatureEngineer
from src.evaluation.evaluator import ModelEvaluator
from src.registry.artifact_manager import ArtifactManager


def evaluate_saved_models(csv_path: str = None):
    config = load_config()
    logger = setup_logging("shopivo_ml.evaluate")

    artifact_mgr = ArtifactManager(config=config)
    artifacts = artifact_mgr.list_artifacts()

    if not artifacts:
        logger.error("No saved model artifacts found in %s", config["paths"]["models_dir"])
        sys.exit(1)

    scaler_path = Path(config["paths"]["models_dir"]) / "feature_scaler.joblib"
    if not scaler_path.exists():
        logger.error("Feature scaler not found at %s", scaler_path)
        sys.exit(1)

    fe = FeatureEngineer(config=config)
    fe.load_scaler(str(scaler_path))

    df = load_dataset(file_path=csv_path, config=config)
    X, y = fe.prepare_features(df, fit=False)

    models = {}
    for art in artifacts:
        name = art["model_name"]
        model_file = art["artifact"]["file"]
        if Path(model_file).exists():
            models[name] = joblib.load(model_file)
            logger.info("Loaded %s from %s", name, model_file)

    evaluator = ModelEvaluator(config=config)
    results = evaluator.evaluate_all(models, X, y, X, y)

    print("\n═══ Model Comparison Summary ═══")
    print(f"{'Model':<22} {'Acc':>7} {'Prec':>7} {'Rec':>7} {'F1':>7} {'ROC-AUC':>8} {'PR-AUC':>8}")
    print("-" * 72)
    for name, res in results.items():
        print(
            f"{name:<22} {res['accuracy']:>7.4f} {res['precision']:>7.4f} "
            f"{res['recall']:>7.4f} {res['f1']:>7.4f} {res['roc_auc']:>8.4f} {res['pr_auc']:>8.4f}"
        )

    return results


def main():
    parser = argparse.ArgumentParser(description="Evaluate saved SHOPIVO fraud ML models")
    parser.add_argument("--csv", type=str, default=None, help="Path to evaluation CSV")
    args = parser.parse_args()
    evaluate_saved_models(csv_path=args.csv)


if __name__ == "__main__":
    main()
