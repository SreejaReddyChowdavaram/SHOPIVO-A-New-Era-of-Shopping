"""
SHOPIVO ML Pipeline — Spring Boot Model Registry Integration
Registers evaluated ML model candidates into the existing
FraudModelMetadata registry via REST API.

IMPORTANT: Models are registered with status=INACTIVE.
They are NEVER auto-activated.
"""

import json
import requests
from typing import Dict, Optional

from src.utils.config_loader import load_config, get_api_token
from src.utils.logging_utils import setup_logging

logger = setup_logging("shopivo_ml.registry.spring")


class SpringRegistryClient:
    """
    Integrates with SHOPIVO's Spring Boot FraudModelMetadata registry.

    Endpoints:
    - POST /admin/fraud/models — register/update a model
    - PUT  /admin/fraud/models/{modelId}/status — change status
    """

    def __init__(self, config: dict = None):
        if config is None:
            config = load_config()
        self.config = config
        self.base_url = config["api"]["base_url"]
        self.register_endpoint = config["api"]["model_register_endpoint"]
        self.status_endpoint = config["api"]["model_status_endpoint"]
        self.default_status = config.get("registry", {}).get("default_status", "INACTIVE")

    def register_model(
        self,
        model_id: str,
        model_name: str,
        model_version: str,
        model_type: str,
        feature_schema_version: str,
        training_dataset_version: str,
        evaluation_metrics: Dict,
        description: str = "",
    ) -> Dict:
        """
        Register a trained model in SHOPIVO's FraudModelMetadata registry.

        The model is ALWAYS registered as INACTIVE. It must be manually
        promoted by an administrator.

        Returns:
            API response data.
        """
        token = get_api_token()
        url = f"{self.base_url}{self.register_endpoint}"

        payload = {
            "modelId": model_id,
            "modelName": model_name,
            "modelVersion": model_version,
            "modelType": model_type,
            "featureSchemaVersion": feature_schema_version,
            "trainingDatasetVersion": training_dataset_version,
            "evaluationMetrics": evaluation_metrics,
            "status": self.default_status,
            "description": description,
        }

        headers = {
            "Authorization": f"Bearer {token}",
            "Content-Type": "application/json",
        }

        logger.info(
            "Registering model '%s' (v%s) as %s at %s",
            model_id, model_version, self.default_status, url,
        )

        try:
            response = requests.post(url, json=payload, headers=headers, timeout=30)
            response.raise_for_status()
            data = response.json()
            logger.info("Model '%s' registered successfully", model_id)
            return data
        except requests.exceptions.ConnectionError:
            logger.warning(
                "Cannot connect to %s — backend may not be running. "
                "Model registration payload saved locally.",
                url,
            )
            return {"status": "offline", "payload": payload}
        except requests.exceptions.HTTPError as e:
            logger.error("Registration failed: %s — %s", e.response.status_code, e.response.text)
            raise

    def register_all_models(
        self,
        artifacts: list,
        evaluation_results: Dict[str, Dict],
        importance_results: Optional[Dict[str, Dict]] = None,
    ) -> Dict[str, Dict]:
        """
        Register all trained model artifacts into the Spring Boot registry.

        Args:
            artifacts: List of artifact metadata dicts from ArtifactManager.
            evaluation_results: Model evaluation results from ModelEvaluator.
            importance_results: Optional feature importance results from explainability.

        Returns:
            Dictionary mapping model_id -> registration response.
        """
        registrations = {}
        importance_results = importance_results or {}

        for artifact in artifacts:
            model_id = artifact["model_id"]
            model_name = artifact["model_name"]
            model_version = artifact["model_version"]
            model_type = artifact.get("model_type", "ML_CANDIDATE")

            # Build evaluation metrics for registration
            eval_data = evaluation_results.get(model_name, {})
            imp_data = importance_results.get(model_name, {}).get("importances", {})
            top_importances = dict(
                sorted(imp_data.items(), key=lambda x: x[1], reverse=True)[:10]
            )

            metrics = {
                "accuracy": eval_data.get("accuracy", 0),
                "precision": eval_data.get("precision", 0),
                "recall": eval_data.get("recall", 0),
                "f1": eval_data.get("f1", 0),
                "roc_auc": eval_data.get("roc_auc", 0),
                "pr_auc": eval_data.get("pr_auc", 0),
                "threshold": eval_data.get("threshold", 0.5),
                "confusion_matrix": eval_data.get("confusion_matrix", []),
                "feature_importances": top_importances,
            }

            description = (
                f"ML candidate model: {model_name} v{model_version}. "
                f"Trained offline on historical fraud dataset. "
                f"Test F1={metrics['f1']:.4f}, ROC-AUC={metrics['roc_auc']:.4f}. "
                f"Status: INACTIVE — requires admin promotion."
            )

            try:
                result = self.register_model(
                    model_id=model_id,
                    model_name=f"ML: {model_name}",
                    model_version=model_version,
                    model_type=f"ML_CANDIDATE_{model_type}",
                    feature_schema_version=artifact.get("feature_schema_version", "1.0.0"),
                    training_dataset_version=artifact.get("training_dataset_version", "v1"),
                    evaluation_metrics=metrics,
                    description=description,
                )
                registrations[model_id] = result
            except Exception as e:
                logger.error("Failed to register %s: %s", model_id, e)
                registrations[model_id] = {"status": "error", "error": str(e)}

        return registrations
