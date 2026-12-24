"""
SHOPIVO ML Pipeline — Data Splitter
Splits labeled dataset into train/validation/test partitions.
Supports stratified and chronological splitting strategies.
"""

import pandas as pd
import numpy as np
from typing import Dict, Tuple

from sklearn.model_selection import train_test_split

from src.utils.config_loader import load_config
from src.utils.logging_utils import setup_logging

logger = setup_logging("shopivo_ml.preprocessing.splitter")


class DataSplitter:
    """
    Splits dataset into train, validation, and test sets.

    Strategies:
    - stratified: sklearn stratified split preserving class ratios
    - chronological: time-ordered split using evaluated_at
    """

    def __init__(self, config: dict = None):
        if config is None:
            config = load_config()
        self.config = config

        split_cfg = config.get("splitting", {})
        self.train_ratio = split_cfg.get("train_ratio", 0.70)
        self.val_ratio = split_cfg.get("val_ratio", 0.15)
        self.test_ratio = split_cfg.get("test_ratio", 0.15)
        self.strategy = split_cfg.get("strategy", "stratified")
        self.random_seed = split_cfg.get("random_seed", 42)

        self.split_metadata: Dict = {}

    def split(
        self,
        X: pd.DataFrame,
        y: pd.Series,
        evaluated_at: pd.Series = None,
    ) -> Tuple[
        pd.DataFrame, pd.Series,
        pd.DataFrame, pd.Series,
        pd.DataFrame, pd.Series,
    ]:
        """
        Split features and targets into train/val/test.

        Args:
            X: Feature matrix.
            y: Target labels.
            evaluated_at: Optional timestamp series for chronological split.

        Returns:
            (X_train, y_train, X_val, y_val, X_test, y_test)
        """
        n = len(X)
        logger.info(
            "Splitting %d samples (strategy=%s, seed=%d)",
            n, self.strategy, self.random_seed,
        )

        # Minimum sample guard
        if n < 6:
            logger.warning(
                "Dataset has only %d samples — too small for meaningful splitting. "
                "Returning entire dataset as train set.",
                n,
            )
            self.split_metadata = {
                "strategy": "no_split_too_small",
                "total": n,
                "train": n, "val": 0, "test": 0,
            }
            empty_X = pd.DataFrame(columns=X.columns)
            empty_y = pd.Series(dtype=y.dtype)
            return X, y, empty_X, empty_y, empty_X, empty_y

        if self.strategy == "chronological" and evaluated_at is not None:
            return self._chronological_split(X, y, evaluated_at)
        else:
            return self._stratified_split(X, y)

    def _stratified_split(
        self, X: pd.DataFrame, y: pd.Series
    ) -> Tuple[pd.DataFrame, pd.Series, pd.DataFrame, pd.Series, pd.DataFrame, pd.Series]:
        """Stratified random split preserving class ratios."""
        # Check if stratification is feasible
        class_counts = y.value_counts()
        min_class = class_counts.min()

        # Need at least 2 per class for stratified split
        stratify_target = y if min_class >= 2 else None
        if stratify_target is None:
            logger.warning(
                "Cannot stratify — minority class has only %d sample(s). Using random split.",
                min_class,
            )

        # First split: train+val vs test
        test_size = self.test_ratio
        val_size_of_remaining = self.val_ratio / (self.train_ratio + self.val_ratio)

        X_trainval, X_test, y_trainval, y_test = train_test_split(
            X, y,
            test_size=test_size,
            random_state=self.random_seed,
            stratify=stratify_target,
        )

        # Second split: train vs val
        stratify_trainval = y_trainval if stratify_target is not None and y_trainval.value_counts().min() >= 2 else None
        X_train, X_val, y_train, y_val = train_test_split(
            X_trainval, y_trainval,
            test_size=val_size_of_remaining,
            random_state=self.random_seed,
            stratify=stratify_trainval,
        )

        self.split_metadata = {
            "strategy": "stratified",
            "random_seed": self.random_seed,
            "total": len(X),
            "train": len(X_train),
            "val": len(X_val),
            "test": len(X_test),
            "train_fraud_pct": round(y_train.mean() * 100, 1) if len(y_train) > 0 else 0,
            "val_fraud_pct": round(y_val.mean() * 100, 1) if len(y_val) > 0 else 0,
            "test_fraud_pct": round(y_test.mean() * 100, 1) if len(y_test) > 0 else 0,
        }

        logger.info(
            "Split: train=%d, val=%d, test=%d (fraud%%: %.1f/%.1f/%.1f)",
            len(X_train), len(X_val), len(X_test),
            self.split_metadata["train_fraud_pct"],
            self.split_metadata["val_fraud_pct"],
            self.split_metadata["test_fraud_pct"],
        )
        return X_train, y_train, X_val, y_val, X_test, y_test

    def _chronological_split(
        self, X: pd.DataFrame, y: pd.Series, evaluated_at: pd.Series
    ) -> Tuple[pd.DataFrame, pd.Series, pd.DataFrame, pd.Series, pd.DataFrame, pd.Series]:
        """Time-ordered split."""
        # Sort by evaluation timestamp
        sort_idx = evaluated_at.sort_values().index
        X_sorted = X.loc[sort_idx].reset_index(drop=True)
        y_sorted = y.loc[sort_idx].reset_index(drop=True)

        n = len(X_sorted)
        train_end = int(n * self.train_ratio)
        val_end = int(n * (self.train_ratio + self.val_ratio))

        X_train = X_sorted.iloc[:train_end]
        y_train = y_sorted.iloc[:train_end]
        X_val = X_sorted.iloc[train_end:val_end]
        y_val = y_sorted.iloc[train_end:val_end]
        X_test = X_sorted.iloc[val_end:]
        y_test = y_sorted.iloc[val_end:]

        self.split_metadata = {
            "strategy": "chronological",
            "total": n,
            "train": len(X_train),
            "val": len(X_val),
            "test": len(X_test),
            "train_fraud_pct": round(y_train.mean() * 100, 1) if len(y_train) > 0 else 0,
            "val_fraud_pct": round(y_val.mean() * 100, 1) if len(y_val) > 0 else 0,
            "test_fraud_pct": round(y_test.mean() * 100, 1) if len(y_test) > 0 else 0,
        }

        logger.info(
            "Chronological split: train=%d, val=%d, test=%d",
            len(X_train), len(X_val), len(X_test),
        )
        return X_train, y_train, X_val, y_val, X_test, y_test
