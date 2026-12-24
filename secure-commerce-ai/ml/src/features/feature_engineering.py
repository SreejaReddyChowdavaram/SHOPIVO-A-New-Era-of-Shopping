"""
SHOPIVO ML Pipeline — Feature Engineering
Transforms raw dataset into ML-ready feature matrices.
Handles missing values, encoding, scaling, and leakage prevention.
"""

import pandas as pd
import numpy as np
from typing import Dict, List, Optional, Tuple

from sklearn.preprocessing import StandardScaler
import joblib
from pathlib import Path

from src.utils.config_loader import load_config
from src.utils.logging_utils import setup_logging

logger = setup_logging("shopivo_ml.features")


class FeatureEngineer:
    """
    Transforms raw SHOPIVO fraud dataset into model-ready features.

    Responsibilities:
    - Exclude non-feature columns (PII, labels, leakage columns)
    - Encode boolean columns as 0/1
    - Handle missing values with safe defaults
    - Scale numeric features (optional)
    - Track and version the feature schema
    """

    def __init__(self, config: dict = None):
        if config is None:
            config = load_config()
        self.config = config

        feat_config = config.get("features", {})
        self.exclude_columns = set(feat_config.get("exclude_columns", []))
        self.boolean_columns = feat_config.get("boolean_columns", [])
        self.target_column = feat_config.get("target_column", "is_fraud_label")

        self.scaler: Optional[StandardScaler] = None
        self.feature_names: List[str] = []
        self.fitted = False

    def prepare_features(
        self, df: pd.DataFrame, fit: bool = True
    ) -> Tuple[pd.DataFrame, pd.Series]:
        """
        Transform raw DataFrame into (X, y) feature matrix and target.

        Args:
            df: Raw dataset with all columns.
            fit: If True, fit the scaler; if False, transform only (for val/test).

        Returns:
            (X, y) tuple where X is the feature DataFrame and y is the target Series.
        """
        logger.info("Preparing features (fit=%s) from %d rows", fit, len(df))

        # 1. Filter to labeled rows only (is_fraud_label in {0, 1})
        labeled = df[df[self.target_column].isin([0, 1])].copy()
        if len(labeled) < len(df):
            dropped = len(df) - len(labeled)
            logger.info("Excluded %d unlabeled/invalid rows", dropped)

        # 2. Extract target
        y = labeled[self.target_column].astype(int)

        # 3. Drop excluded columns
        feature_cols = [
            c for c in labeled.columns if c not in self.exclude_columns
        ]
        X = labeled[feature_cols].copy()

        # 4. Encode boolean columns
        for col in self.boolean_columns:
            if col in X.columns:
                X[col] = X[col].map(
                    {True: 1, False: 0, "true": 1, "false": 0, 1: 1, 0: 0}
                ).fillna(0).astype(int)

        # 5. Convert all feature columns to numeric, coercing errors
        for col in X.columns:
            X[col] = pd.to_numeric(X[col], errors="coerce")

        # 6. Handle missing values with column-specific safe defaults
        missing_defaults = self._get_missing_defaults()
        for col in X.columns:
            if X[col].isna().any():
                default_val = missing_defaults.get(col, 0)
                n_missing = X[col].isna().sum()
                logger.info(
                    "Imputing %d missing values in '%s' with %s",
                    n_missing, col, default_val,
                )
                X[col] = X[col].fillna(default_val)

        # 7. Ensure no infinite values
        X.replace([np.inf, -np.inf], np.nan, inplace=True)
        X.fillna(0, inplace=True)

        # 8. Fit / transform scaler
        if fit:
            self.feature_names = list(X.columns)
            self.scaler = StandardScaler()
            X_scaled = pd.DataFrame(
                self.scaler.fit_transform(X),
                columns=self.feature_names,
                index=X.index,
            )
            self.fitted = True
            logger.info("Fitted scaler on %d features: %s", len(self.feature_names), self.feature_names)
        else:
            if not self.fitted:
                raise RuntimeError("FeatureEngineer has not been fitted. Call prepare_features(fit=True) first.")
            X_scaled = pd.DataFrame(
                self.scaler.transform(X[self.feature_names]),
                columns=self.feature_names,
                index=X.index,
            )

        return X_scaled, y

    def save_scaler(self, path: str):
        """Save the fitted scaler to disk."""
        if self.scaler is None:
            raise RuntimeError("No scaler to save. Fit first.")
        Path(path).parent.mkdir(parents=True, exist_ok=True)
        joblib.dump(
            {"scaler": self.scaler, "feature_names": self.feature_names},
            path,
        )
        logger.info("Scaler saved to %s", path)

    def load_scaler(self, path: str):
        """Load a previously saved scaler."""
        data = joblib.load(path)
        self.scaler = data["scaler"]
        self.feature_names = data["feature_names"]
        self.fitted = True
        logger.info("Scaler loaded from %s (%d features)", path, len(self.feature_names))

    def get_feature_metadata(self) -> Dict:
        """Return metadata about the engineered features."""
        return {
            "feature_schema_version": self.config["project"]["feature_schema_version"],
            "feature_count": len(self.feature_names),
            "feature_names": self.feature_names,
            "excluded_columns": list(self.exclude_columns),
            "boolean_encoded": self.boolean_columns,
            "scaling": "StandardScaler",
            "fitted": self.fitted,
        }

    @staticmethod
    def _get_missing_defaults() -> Dict[str, float]:
        """Column-specific default values for missing data."""
        return {
            "order_amount": 0.0,
            "total_item_count": 1,
            "account_age_hours": 0,
            "total_orders_count": 0,
            "historical_total_spend": 0.0,
            "average_order_value": 0.0,
            "amount_deviation_ratio": 1.0,
            "amount_z_score": 0.0,
            "orders_in_last_10_minutes": 0,
            "orders_in_last_60_minutes": 0,
            "orders_in_last_24_hours": 0,
            "distinct_ips_last_30_days": 1,
            "failed_logins_last_24_hours": 0,
            "payment_failures_last_24_hours": 0,
            "payment_failure_rate": 0.0,
            "has_impossible_travel": 0,
        }
