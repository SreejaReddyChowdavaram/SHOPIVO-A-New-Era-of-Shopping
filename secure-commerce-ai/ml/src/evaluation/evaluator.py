"""
SHOPIVO ML Pipeline — Model Evaluator
Computes comprehensive evaluation metrics: Accuracy, Precision, Recall, F1,
ROC-AUC, PR-AUC, confusion matrices, and classification reports.
Performs threshold optimization on the validation set.
"""

import json
import numpy as np
import pandas as pd
import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
from typing import Any, Dict, List, Optional, Tuple
from pathlib import Path

from sklearn.metrics import (
    accuracy_score,
    precision_score,
    recall_score,
    f1_score,
    roc_auc_score,
    average_precision_score,
    confusion_matrix,
    classification_report,
    roc_curve,
    precision_recall_curve,
)

from src.utils.config_loader import load_config
from src.utils.logging_utils import setup_logging

logger = setup_logging("shopivo_ml.evaluation")


class ModelEvaluator:
    """
    Evaluates trained fraud detection models with comprehensive metrics.

    Responsibilities:
    - Compute all standard classification metrics
    - Optimize decision threshold on validation set
    - Generate ROC and PR curves
    - Generate confusion matrices
    - Produce comparison tables
    """

    def __init__(self, config: dict = None):
        if config is None:
            config = load_config()
        self.config = config
        self.fig_dir = Path(config["paths"]["figures_dir"])
        self.fig_dir.mkdir(parents=True, exist_ok=True)
        self.reports_dir = Path(config["paths"]["reports_dir"])
        self.reports_dir.mkdir(parents=True, exist_ok=True)

        eval_cfg = config.get("evaluation", {})
        self.threshold_strategy = eval_cfg.get("threshold_strategy", "f1_optimal")
        self.fixed_threshold = eval_cfg.get("fixed_threshold", 0.5)

        self.results: Dict[str, Dict] = {}

    def evaluate_all(
        self,
        models: Dict[str, Any],
        X_val: pd.DataFrame,
        y_val: pd.Series,
        X_test: pd.DataFrame,
        y_test: pd.Series,
    ) -> Dict[str, Dict]:
        """
        Evaluate all models on validation and test sets.

        Steps:
        1. Find optimal threshold on validation set
        2. Evaluate on test set with that threshold
        3. Generate all visualizations

        Returns:
            Dictionary mapping model_name -> evaluation results dict.
        """
        logger.info("Evaluating %d models", len(models))

        for name, model in models.items():
            logger.info("── Evaluating %s ──", name)
            result = self._evaluate_single(name, model, X_val, y_val, X_test, y_test)
            self.results[name] = result

        # Generate comparison visualizations
        self._plot_roc_comparison(models, X_test, y_test)
        self._plot_pr_comparison(models, X_test, y_test)
        self._save_comparison_table()

        return self.results

    def _evaluate_single(
        self,
        name: str,
        model: Any,
        X_val: pd.DataFrame,
        y_val: pd.Series,
        X_test: pd.DataFrame,
        y_test: pd.Series,
    ) -> Dict:
        """Evaluate a single model."""
        result = {"model_name": name}

        # Get probability predictions
        if hasattr(model, "predict_proba"):
            val_proba = model.predict_proba(X_val)[:, 1] if len(X_val) > 0 else np.array([])
            test_proba = model.predict_proba(X_test)[:, 1] if len(X_test) > 0 else np.array([])
        else:
            val_proba = model.predict(X_val).astype(float) if len(X_val) > 0 else np.array([])
            test_proba = model.predict(X_test).astype(float) if len(X_test) > 0 else np.array([])

        # 1. Optimize threshold on validation set
        threshold = self._find_optimal_threshold(val_proba, y_val)
        result["threshold"] = threshold

        # 2. Apply threshold to test predictions
        if len(X_test) > 0 and len(y_test) > 0:
            y_pred = (test_proba >= threshold).astype(int)

            # Compute metrics
            result["accuracy"] = round(accuracy_score(y_test, y_pred), 4)
            result["precision"] = round(precision_score(y_test, y_pred, zero_division=0), 4)
            result["recall"] = round(recall_score(y_test, y_pred, zero_division=0), 4)
            result["f1"] = round(f1_score(y_test, y_pred, zero_division=0), 4)

            try:
                result["roc_auc"] = round(roc_auc_score(y_test, test_proba), 4)
            except ValueError:
                result["roc_auc"] = 0.0
                logger.warning("ROC-AUC undefined for %s (single class in test)", name)

            try:
                result["pr_auc"] = round(average_precision_score(y_test, test_proba), 4)
            except ValueError:
                result["pr_auc"] = 0.0

            cm = confusion_matrix(y_test, y_pred)
            result["confusion_matrix"] = cm.tolist()
            result["classification_report"] = classification_report(
                y_test, y_pred, target_names=["Legitimate", "Fraud"], output_dict=True, zero_division=0
            )

            # Test set probabilities for curve plots
            result["test_proba"] = test_proba.tolist()
            result["test_true"] = y_test.tolist()

            logger.info(
                "  %s: Acc=%.4f, Prec=%.4f, Rec=%.4f, F1=%.4f, ROC=%.4f, PR=%.4f (thr=%.3f)",
                name, result["accuracy"], result["precision"], result["recall"],
                result["f1"], result["roc_auc"], result["pr_auc"], threshold,
            )

            # Plot individual confusion matrix
            self._plot_confusion_matrix(name, cm)
        else:
            result.update({
                "accuracy": 0.0, "precision": 0.0, "recall": 0.0,
                "f1": 0.0, "roc_auc": 0.0, "pr_auc": 0.0,
                "confusion_matrix": [], "classification_report": {},
                "note": "Test set too small for evaluation",
            })

        # Validation metrics
        if len(X_val) > 0 and len(y_val) > 0:
            val_pred = (val_proba >= threshold).astype(int)
            result["val_accuracy"] = round(accuracy_score(y_val, val_pred), 4)
            result["val_f1"] = round(f1_score(y_val, val_pred, zero_division=0), 4)

        return result

    def _find_optimal_threshold(
        self, proba: np.ndarray, y_true: pd.Series
    ) -> float:
        """Find the optimal classification threshold."""
        if len(proba) == 0 or len(y_true) == 0:
            return self.fixed_threshold

        if self.threshold_strategy == "fixed":
            return self.fixed_threshold

        # F1-optimal threshold
        thresholds = np.arange(0.1, 0.9, 0.01)
        best_f1 = 0.0
        best_thr = 0.5

        for thr in thresholds:
            preds = (proba >= thr).astype(int)
            f = f1_score(y_true, preds, zero_division=0)
            if f > best_f1:
                best_f1 = f
                best_thr = thr

        logger.info("  Optimal threshold: %.3f (val F1=%.4f)", best_thr, best_f1)
        return round(best_thr, 3)

    def _plot_confusion_matrix(self, name: str, cm: np.ndarray):
        """Plot and save confusion matrix."""
        fig, ax = plt.subplots(figsize=(5, 4))
        im = ax.imshow(cm, interpolation="nearest", cmap="Blues")
        ax.figure.colorbar(im, ax=ax)
        classes = ["Legitimate", "Fraud"]
        ax.set(
            xticks=[0, 1], yticks=[0, 1],
            xticklabels=classes, yticklabels=classes,
            ylabel="True label", xlabel="Predicted label",
            title=f"Confusion Matrix — {name}",
        )
        for i in range(2):
            for j in range(2):
                ax.text(j, i, str(cm[i, j]), ha="center", va="center",
                        color="white" if cm[i, j] > cm.max() / 2 else "black",
                        fontsize=14, fontweight="bold")
        fig.tight_layout()
        path = self.fig_dir / f"confusion_matrix_{name}.png"
        fig.savefig(path, dpi=150)
        plt.close(fig)

    def _plot_roc_comparison(self, models, X_test, y_test):
        """Plot ROC curves for all models."""
        if len(X_test) == 0 or len(y_test) == 0:
            return
        if len(np.unique(y_test)) < 2:
            return

        fig, ax = plt.subplots(figsize=(8, 6))
        colors = ["#3b82f6", "#22c55e", "#f59e0b", "#ef4444"]

        for i, (name, model) in enumerate(models.items()):
            if hasattr(model, "predict_proba"):
                proba = model.predict_proba(X_test)[:, 1]
            else:
                proba = model.predict(X_test).astype(float)
            fpr, tpr, _ = roc_curve(y_test, proba)
            auc_val = roc_auc_score(y_test, proba)
            ax.plot(fpr, tpr, color=colors[i % len(colors)],
                    label=f"{name} (AUC={auc_val:.4f})", linewidth=2)

        ax.plot([0, 1], [0, 1], "k--", alpha=0.3, label="Random")
        ax.set_xlabel("False Positive Rate")
        ax.set_ylabel("True Positive Rate")
        ax.set_title("ROC Curve Comparison", fontweight="bold")
        ax.legend(loc="lower right")
        ax.grid(alpha=0.3)
        fig.tight_layout()
        path = self.fig_dir / "roc_comparison.png"
        fig.savefig(path, dpi=150)
        plt.close(fig)
        logger.info("ROC comparison saved to %s", path)

    def _plot_pr_comparison(self, models, X_test, y_test):
        """Plot Precision-Recall curves for all models."""
        if len(X_test) == 0 or len(y_test) == 0:
            return

        fig, ax = plt.subplots(figsize=(8, 6))
        colors = ["#3b82f6", "#22c55e", "#f59e0b", "#ef4444"]

        for i, (name, model) in enumerate(models.items()):
            if hasattr(model, "predict_proba"):
                proba = model.predict_proba(X_test)[:, 1]
            else:
                proba = model.predict(X_test).astype(float)
            prec, rec, _ = precision_recall_curve(y_test, proba)
            ap = average_precision_score(y_test, proba)
            ax.plot(rec, prec, color=colors[i % len(colors)],
                    label=f"{name} (AP={ap:.4f})", linewidth=2)

        ax.set_xlabel("Recall")
        ax.set_ylabel("Precision")
        ax.set_title("Precision-Recall Curve Comparison", fontweight="bold")
        ax.legend(loc="lower left")
        ax.grid(alpha=0.3)
        fig.tight_layout()
        path = self.fig_dir / "pr_comparison.png"
        fig.savefig(path, dpi=150)
        plt.close(fig)
        logger.info("PR comparison saved to %s", path)

    def _save_comparison_table(self):
        """Save model comparison table as JSON and CSV."""
        if not self.results:
            return

        rows = []
        for name, res in self.results.items():
            rows.append({
                "model": name,
                "accuracy": res.get("accuracy", 0),
                "precision": res.get("precision", 0),
                "recall": res.get("recall", 0),
                "f1": res.get("f1", 0),
                "roc_auc": res.get("roc_auc", 0),
                "pr_auc": res.get("pr_auc", 0),
                "threshold": res.get("threshold", 0.5),
            })

        df = pd.DataFrame(rows)
        csv_path = self.reports_dir / "model_comparison.csv"
        df.to_csv(csv_path, index=False)

        json_path = self.reports_dir / "model_comparison.json"
        with open(json_path, "w", encoding="utf-8") as f:
            # Serialize without test_proba/test_true (too large)
            clean_results = {}
            for name, res in self.results.items():
                clean = {k: v for k, v in res.items() if k not in ("test_proba", "test_true")}
                clean_results[name] = clean
            json.dump(clean_results, f, indent=2, default=str)

        logger.info("Comparison table saved to %s and %s", csv_path, json_path)
