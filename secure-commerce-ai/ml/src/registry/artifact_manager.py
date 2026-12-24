"""
SHOPIVO ML Pipeline — Model Artifact Manager
Saves trained models with metadata, checksums, and dependency versions.
"""

import hashlib
import json
import platform
import sys
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional

import joblib
import numpy as np
import pandas as pd
import sklearn

from src.utils.config_loader import load_config
from src.utils.logging_utils import setup_logging

logger = setup_logging("shopivo_ml.registry.artifact")


class ArtifactManager:
    """
    Manages trained model artifacts:
    - Serializes models with joblib
    - Records metadata (hyperparams, metrics, schema version)
    - Computes SHA-256 checksums
    - Tracks dependency versions
    """

    def __init__(self, config: dict = None):
        if config is None:
            config = load_config()
        self.config = config
        self.models_dir = Path(config["paths"]["models_dir"])
        self.models_dir.mkdir(parents=True, exist_ok=True)

    def save_model(
        self,
        model: Any,
        model_name: str,
        model_version: str,
        feature_names: List[str],
        training_metadata: Dict,
        evaluation_metrics: Dict,
        dataset_version: str = "v1",
    ) -> Dict:
        """
        Save a trained model artifact with full metadata.

        Args:
            model: Trained sklearn/xgb/lgb model object.
            model_name: Identifier (e.g., "logistic_regression").
            model_version: Semantic version (e.g., "1.0.0").
            feature_names: Ordered list of feature names.
            training_metadata: Hyperparameters and training info.
            evaluation_metrics: Test set metrics.
            dataset_version: Version of the training dataset.

        Returns:
            Artifact metadata dictionary.
        """
        timestamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
        safe_name = model_name.replace(" ", "_").lower()
        artifact_dir = self.models_dir / f"{safe_name}_v{model_version}_{timestamp}"
        artifact_dir.mkdir(parents=True, exist_ok=True)

        # 1. Save model binary
        model_path = artifact_dir / "model.joblib"
        joblib.dump(model, model_path)
        logger.info("Model saved: %s", model_path)

        # 2. Compute checksum
        checksum = self._compute_sha256(model_path)

        # 3. Build metadata
        metadata = {
            "model_id": f"ml-{safe_name}-v{model_version}",
            "model_name": model_name,
            "model_version": model_version,
            "model_type": training_metadata.get("model_type", "unknown"),
            "feature_schema_version": self.config["project"]["feature_schema_version"],
            "training_dataset_version": dataset_version,
            "feature_names": feature_names,
            "feature_count": len(feature_names),
            "training": training_metadata,
            "evaluation": self._clean_metrics(evaluation_metrics),
            "artifact": {
                "file": str(model_path),
                "sha256": checksum,
                "saved_at": timestamp,
                "format": "joblib",
            },
            "dependencies": self._get_dependency_versions(),
            "environment": {
                "python": sys.version,
                "platform": platform.platform(),
            },
        }

        # 4. Save metadata JSON
        meta_path = artifact_dir / "metadata.json"
        with open(meta_path, "w", encoding="utf-8") as f:
            json.dump(metadata, f, indent=2, default=str)
        logger.info("Metadata saved: %s", meta_path)

        return metadata

    def list_artifacts(self) -> List[Dict]:
        """List all saved model artifacts."""
        artifacts = []
        for entry in sorted(self.models_dir.iterdir()):
            if entry.is_dir():
                meta_path = entry / "metadata.json"
                if meta_path.exists():
                    with open(meta_path, "r", encoding="utf-8") as f:
                        artifacts.append(json.load(f))
        return artifacts

    @staticmethod
    def _compute_sha256(path: Path) -> str:
        """Compute SHA-256 checksum of a file."""
        sha256 = hashlib.sha256()
        with open(path, "rb") as f:
            for chunk in iter(lambda: f.read(8192), b""):
                sha256.update(chunk)
        return sha256.hexdigest()

    @staticmethod
    def _clean_metrics(metrics: Dict) -> Dict:
        """Remove non-serializable items from metrics."""
        clean = {}
        for k, v in metrics.items():
            if k in ("test_proba", "test_true"):
                continue
            if isinstance(v, (int, float, str, bool, list, dict, type(None))):
                clean[k] = v
            elif isinstance(v, np.ndarray):
                clean[k] = v.tolist()
            elif isinstance(v, (np.integer, np.floating)):
                clean[k] = v.item()
            else:
                clean[k] = str(v)
        return clean

    @staticmethod
    def _get_dependency_versions() -> Dict[str, str]:
        """Record versions of key dependencies."""
        deps = {
            "python": sys.version.split()[0],
            "scikit-learn": sklearn.__version__,
            "numpy": np.__version__,
            "pandas": pd.__version__,
            "joblib": joblib.__version__,
        }
        try:
            import xgboost
            deps["xgboost"] = xgboost.__version__
        except ImportError:
            pass
        try:
            import lightgbm
            deps["lightgbm"] = lightgbm.__version__
        except ImportError:
            pass
        try:
            import shap
            deps["shap"] = shap.__version__
        except ImportError:
            pass
        return deps
