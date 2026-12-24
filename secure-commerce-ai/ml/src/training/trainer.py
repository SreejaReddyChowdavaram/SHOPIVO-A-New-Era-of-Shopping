"""
SHOPIVO ML Pipeline — Model Trainer
Trains baseline fraud detection models: Logistic Regression, Random Forest,
XGBoost, LightGBM.
Handles class imbalance via SMOTE (training partition only) and class weighting.
"""

import numpy as np
import pandas as pd
from typing import Dict, List, Optional, Any
from pathlib import Path

from sklearn.linear_model import LogisticRegression
from sklearn.ensemble import RandomForestClassifier, GradientBoostingClassifier
try:
    import xgboost as xgb
    HAS_XGBOOST = True
except ImportError:
    xgb = None
    HAS_XGBOOST = False
import lightgbm as lgb
from imblearn.over_sampling import SMOTE

from src.utils.config_loader import load_config
from src.utils.logging_utils import setup_logging

logger = setup_logging("shopivo_ml.training")


class ModelTrainer:
    """
    Trains multiple fraud detection model candidates.

    Models:
    - Logistic Regression (linear baseline)
    - Random Forest (ensemble baseline)
    - XGBoost (gradient boosting)
    - LightGBM (gradient boosting)

    Class imbalance handling:
    - SMOTE oversampling applied ONLY to training partition
    - class_weight="balanced" for sklearn models
    - scale_pos_weight for XGBoost
    - is_unbalance for LightGBM
    """

    def __init__(self, config: dict = None):
        if config is None:
            config = load_config()
        self.config = config

        train_cfg = config.get("training", {})
        self.random_seed = train_cfg.get("random_seed", 42)
        self.use_smote = train_cfg.get("use_smote", True)
        self.smote_k = train_cfg.get("smote_k_neighbors", 3)
        self.model_configs = train_cfg.get("models", {})

        self.trained_models: Dict[str, Any] = {}
        self.training_metadata: Dict[str, Dict] = {}

    def train_all(
        self,
        X_train: pd.DataFrame,
        y_train: pd.Series,
        feature_names: List[str] = None,
    ) -> Dict[str, Any]:
        """
        Train all configured models.

        Args:
            X_train: Training feature matrix.
            y_train: Training labels.
            feature_names: Optional feature name list.

        Returns:
            Dictionary mapping model_name -> trained model object.
        """
        if feature_names is None:
            feature_names = list(X_train.columns)

        logger.info(
            "Training %d models on %d samples (%d features)",
            4, len(X_train), len(feature_names),
        )

        # Apply SMOTE to training data only
        X_resampled, y_resampled = self._apply_smote(X_train, y_train)

        # Train each model
        self._train_logistic_regression(X_resampled, y_resampled)
        self._train_random_forest(X_resampled, y_resampled)
        self._train_xgboost(X_train, y_train)        # XGBoost uses scale_pos_weight, not SMOTE
        self._train_lightgbm(X_train, y_train)        # LightGBM uses is_unbalance, not SMOTE

        logger.info("All %d models trained successfully", len(self.trained_models))
        return self.trained_models

    def _apply_smote(
        self, X: pd.DataFrame, y: pd.Series
    ) -> tuple:
        """Apply SMOTE oversampling to training data only."""
        if not self.use_smote:
            logger.info("SMOTE disabled — using original training data")
            return X, y

        n_minority = y.value_counts().min()
        if n_minority < 2:
            logger.warning(
                "Cannot apply SMOTE — minority class has only %d sample(s). Using original data.",
                n_minority,
            )
            return X, y

        k = min(self.smote_k, n_minority - 1)
        if k < 1:
            logger.warning("SMOTE k_neighbors would be 0 — skipping SMOTE")
            return X, y

        logger.info(
            "Applying SMOTE (k=%d) — before: %s",
            k, dict(y.value_counts()),
        )

        smote = SMOTE(k_neighbors=k, random_state=self.random_seed)
        X_res, y_res = smote.fit_resample(X, y)

        logger.info(
            "After SMOTE: %s (added %d synthetic samples)",
            dict(pd.Series(y_res).value_counts()),
            len(y_res) - len(y),
        )
        return pd.DataFrame(X_res, columns=X.columns), pd.Series(y_res)

    def _train_logistic_regression(self, X: pd.DataFrame, y: pd.Series):
        """Train Logistic Regression model."""
        cfg = self.model_configs.get("logistic_regression", {})
        model = LogisticRegression(
            max_iter=cfg.get("max_iter", 1000),
            class_weight=cfg.get("class_weight", "balanced"),
            solver=cfg.get("solver", "lbfgs"),
            C=cfg.get("C", 1.0),
            random_state=self.random_seed,
        )
        model.fit(X, y)
        self.trained_models["logistic_regression"] = model
        self.training_metadata["logistic_regression"] = {
            "model_type": "LogisticRegression",
            "hyperparameters": {
                "max_iter": model.max_iter,
                "C": model.C,
                "solver": model.solver,
                "class_weight": str(model.class_weight),
            },
            "training_samples": len(y),
        }
        logger.info("✓ Logistic Regression trained")

    def _train_random_forest(self, X: pd.DataFrame, y: pd.Series):
        """Train Random Forest model."""
        cfg = self.model_configs.get("random_forest", {})
        model = RandomForestClassifier(
            n_estimators=cfg.get("n_estimators", 200),
            max_depth=cfg.get("max_depth", 10),
            min_samples_split=cfg.get("min_samples_split", 5),
            min_samples_leaf=cfg.get("min_samples_leaf", 2),
            class_weight=cfg.get("class_weight", "balanced"),
            random_state=self.random_seed,
            n_jobs=-1,
        )
        model.fit(X, y)
        self.trained_models["random_forest"] = model
        self.training_metadata["random_forest"] = {
            "model_type": "RandomForestClassifier",
            "hyperparameters": {
                "n_estimators": model.n_estimators,
                "max_depth": model.max_depth,
                "min_samples_split": model.min_samples_split,
                "min_samples_leaf": model.min_samples_leaf,
                "class_weight": str(model.class_weight),
            },
            "training_samples": len(y),
        }
        logger.info("✓ Random Forest trained (%d trees)", model.n_estimators)

    def _train_xgboost(self, X: pd.DataFrame, y: pd.Series):
        """Train XGBoost model with scale_pos_weight for imbalance (falls back to sklearn GradientBoosting if xgboost unavailable)."""
        cfg = self.model_configs.get("xgboost", {})

        # Compute scale_pos_weight from class ratio
        n_neg = (y == 0).sum()
        n_pos = max((y == 1).sum(), 1)
        scale_pos_weight = n_neg / n_pos

        if not HAS_XGBOOST:
            logger.warning("xgboost not installed — using sklearn GradientBoostingClassifier as fallback")
            model = GradientBoostingClassifier(
                n_estimators=cfg.get("n_estimators", 200),
                max_depth=cfg.get("max_depth", 6),
                learning_rate=cfg.get("learning_rate", 0.1),
                subsample=cfg.get("subsample", 0.8),
                random_state=self.random_seed,
            )
            model.fit(X, y)
            self.trained_models["xgboost"] = model
            self.training_metadata["xgboost"] = {
                "model_type": "GradientBoostingClassifier (XGBoost fallback)",
                "hyperparameters": {
                    "n_estimators": model.n_estimators,
                    "max_depth": model.max_depth,
                    "learning_rate": model.learning_rate,
                },
                "training_samples": len(y),
            }
            logger.info("✓ GradientBoosting (XGBoost fallback) trained")
            return

        model = xgb.XGBClassifier(
            n_estimators=cfg.get("n_estimators", 200),
            max_depth=cfg.get("max_depth", 6),
            learning_rate=cfg.get("learning_rate", 0.1),
            subsample=cfg.get("subsample", 0.8),
            colsample_bytree=cfg.get("colsample_bytree", 0.8),
            eval_metric=cfg.get("eval_metric", "logloss"),
            scale_pos_weight=scale_pos_weight,
            random_state=self.random_seed,
            use_label_encoder=False,
        )
        model.fit(X, y, verbose=False)
        self.trained_models["xgboost"] = model
        self.training_metadata["xgboost"] = {
            "model_type": "XGBClassifier",
            "hyperparameters": {
                "n_estimators": model.n_estimators,
                "max_depth": model.max_depth,
                "learning_rate": model.learning_rate,
                "subsample": model.subsample,
                "colsample_bytree": model.colsample_bytree,
                "scale_pos_weight": round(scale_pos_weight, 2),
            },
            "training_samples": len(y),
        }
        logger.info("✓ XGBoost trained (scale_pos_weight=%.2f)", scale_pos_weight)

    def _train_lightgbm(self, X: pd.DataFrame, y: pd.Series):
        """Train LightGBM model with is_unbalance for imbalance."""
        cfg = self.model_configs.get("lightgbm", {})
        model = lgb.LGBMClassifier(
            n_estimators=cfg.get("n_estimators", 200),
            max_depth=cfg.get("max_depth", 8),
            learning_rate=cfg.get("learning_rate", 0.1),
            num_leaves=cfg.get("num_leaves", 31),
            subsample=cfg.get("subsample", 0.8),
            colsample_bytree=cfg.get("colsample_bytree", 0.8),
            is_unbalance=True,
            random_state=self.random_seed,
            verbose=-1,
        )
        model.fit(X, y)
        self.trained_models["lightgbm"] = model
        self.training_metadata["lightgbm"] = {
            "model_type": "LGBMClassifier",
            "hyperparameters": {
                "n_estimators": model.n_estimators,
                "max_depth": model.max_depth,
                "learning_rate": model.learning_rate,
                "num_leaves": model.num_leaves,
                "is_unbalance": True,
            },
            "training_samples": len(y),
        }
        logger.info("✓ LightGBM trained")
