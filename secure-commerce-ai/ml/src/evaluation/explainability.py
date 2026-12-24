"""
SHOPIVO ML Pipeline — Model Explainability
SHAP-based feature importance and global/local explanations.
"""

import numpy as np
import pandas as pd
import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
from typing import Any, Dict, List, Optional
from pathlib import Path

from src.utils.config_loader import load_config
from src.utils.logging_utils import setup_logging

logger = setup_logging("shopivo_ml.evaluation.explainability")


def compute_feature_importance(
    models: Dict[str, Any],
    X_test: pd.DataFrame,
    feature_names: List[str],
    config: dict = None,
) -> Dict[str, Dict]:
    """
    Compute and visualize feature importance for all models.

    Uses:
    - Built-in feature_importances_ for tree models
    - Coefficient magnitudes for logistic regression
    - SHAP values when possible (tree-based models)

    Returns:
        Dictionary mapping model_name -> importance info.
    """
    if config is None:
        config = load_config()

    fig_dir = Path(config["paths"]["figures_dir"])
    fig_dir.mkdir(parents=True, exist_ok=True)

    results = {}

    for name, model in models.items():
        logger.info("Computing feature importance for %s", name)
        importance = _get_importance(name, model, X_test, feature_names)
        results[name] = importance

        # Plot
        if importance.get("importances"):
            _plot_importance(name, importance["importances"], feature_names, fig_dir)

    # SHAP analysis for tree models
    _run_shap_analysis(models, X_test, feature_names, fig_dir)

    return results


def _get_importance(
    name: str, model: Any, X_test: pd.DataFrame, feature_names: List[str]
) -> Dict:
    """Extract feature importance from a model."""
    result = {"model": name, "method": "unknown", "importances": {}}

    if hasattr(model, "feature_importances_"):
        # Tree-based models
        importances = model.feature_importances_
        result["method"] = "feature_importances_"
        result["importances"] = {
            feature_names[i]: round(float(importances[i]), 6)
            for i in range(len(feature_names))
        }
    elif hasattr(model, "coef_"):
        # Linear models
        coefs = np.abs(model.coef_[0])
        result["method"] = "coefficient_magnitude"
        result["importances"] = {
            feature_names[i]: round(float(coefs[i]), 6)
            for i in range(len(feature_names))
        }
    else:
        logger.warning("No feature importance method available for %s", name)

    return result


def _plot_importance(
    name: str,
    importances: Dict[str, float],
    feature_names: List[str],
    fig_dir: Path,
):
    """Plot feature importance bar chart."""
    sorted_items = sorted(importances.items(), key=lambda x: x[1], reverse=True)
    names = [item[0] for item in sorted_items[:15]]  # Top 15
    values = [item[1] for item in sorted_items[:15]]

    fig, ax = plt.subplots(figsize=(10, 6))
    bars = ax.barh(range(len(names)), values, color="#3b82f6")
    ax.set_yticks(range(len(names)))
    ax.set_yticklabels(names)
    ax.invert_yaxis()
    ax.set_xlabel("Importance")
    ax.set_title(f"Feature Importance — {name}", fontweight="bold")
    ax.grid(axis="x", alpha=0.3)

    fig.tight_layout()
    path = fig_dir / f"feature_importance_{name}.png"
    fig.savefig(path, dpi=150)
    plt.close(fig)
    logger.info("Feature importance plot saved: %s", path)


def _run_shap_analysis(
    models: Dict[str, Any],
    X_test: pd.DataFrame,
    feature_names: List[str],
    fig_dir: Path,
):
    """
    Run SHAP analysis for tree-based models.
    Gracefully handles import failures and small datasets.
    """
    if len(X_test) == 0:
        logger.warning("Test set is empty — skipping SHAP analysis")
        return

    try:
        import shap
    except ImportError:
        logger.warning("SHAP not installed — skipping SHAP analysis")
        return

    tree_models = {
        name: model
        for name, model in models.items()
        if name in ("random_forest", "xgboost", "lightgbm")
    }

    for name, model in tree_models.items():
        try:
            logger.info("Computing SHAP values for %s", name)

            # Use a sample of test data for performance
            sample_size = min(100, len(X_test))
            X_sample = X_test.iloc[:sample_size]

            explainer = shap.TreeExplainer(model)
            shap_values = explainer.shap_values(X_sample)

            # Handle multi-output (Random Forest returns list)
            if isinstance(shap_values, list):
                shap_values = shap_values[1]  # Fraud class

            # Summary plot
            fig, ax = plt.subplots(figsize=(10, 6))
            shap.summary_plot(
                shap_values, X_sample,
                feature_names=feature_names,
                show=False, plot_size=(10, 6),
            )
            path = fig_dir / f"shap_summary_{name}.png"
            plt.tight_layout()
            plt.savefig(path, dpi=150, bbox_inches="tight")
            plt.close("all")
            logger.info("SHAP summary plot saved: %s", path)

            # Bar plot (mean absolute SHAP)
            fig, ax = plt.subplots(figsize=(10, 6))
            shap.summary_plot(
                shap_values, X_sample,
                feature_names=feature_names,
                plot_type="bar", show=False, plot_size=(10, 6),
            )
            path = fig_dir / f"shap_bar_{name}.png"
            plt.tight_layout()
            plt.savefig(path, dpi=150, bbox_inches="tight")
            plt.close("all")
            logger.info("SHAP bar plot saved: %s", path)

        except Exception as e:
            logger.warning("SHAP analysis failed for %s: %s", name, str(e))
