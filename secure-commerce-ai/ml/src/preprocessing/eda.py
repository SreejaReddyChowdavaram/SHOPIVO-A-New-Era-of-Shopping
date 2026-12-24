"""
SHOPIVO ML Pipeline — Exploratory Data Analysis
Generates comprehensive EDA report with visualizations.
"""

import pandas as pd
import numpy as np
import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import seaborn as sns
from pathlib import Path
from typing import Dict

from src.utils.config_loader import load_config
from src.utils.logging_utils import setup_logging

logger = setup_logging("shopivo_ml.preprocessing.eda")


def run_eda(df: pd.DataFrame, config: dict = None) -> Dict:
    """
    Run exploratory data analysis on the fraud dataset and save visualizations.

    Args:
        df: Raw dataset DataFrame.
        config: Pipeline configuration.

    Returns:
        Dictionary summarizing EDA findings.
    """
    if config is None:
        config = load_config()

    fig_dir = Path(config["paths"]["figures_dir"])
    fig_dir.mkdir(parents=True, exist_ok=True)

    report = {
        "total_rows": len(df),
        "total_columns": len(df.columns),
        "columns": list(df.columns),
        "dtypes": {col: str(dtype) for col, dtype in df.dtypes.items()},
        "missing_values": {col: int(df[col].isna().sum()) for col in df.columns if df[col].isna().sum() > 0},
        "figures": [],
    }

    # Descriptive statistics for numeric columns
    numeric_cols = df.select_dtypes(include=[np.number]).columns.tolist()
    if numeric_cols:
        report["numeric_summary"] = df[numeric_cols].describe().to_dict()

    # --- Visualizations ---
    sns.set_theme(style="darkgrid", palette="muted")

    # 1. Class distribution
    if "is_fraud_label" in df.columns:
        labeled = df[df["is_fraud_label"].isin([0, 1])]
        fig, ax = plt.subplots(figsize=(6, 4))
        counts = labeled["is_fraud_label"].value_counts().sort_index()
        labels_map = {0: "Legitimate (0)", 1: "Fraud (1)"}
        bars = ax.bar(
            [labels_map.get(k, str(k)) for k in counts.index],
            counts.values,
            color=["#22c55e", "#ef4444"],
        )
        for bar, val in zip(bars, counts.values):
            ax.text(bar.get_x() + bar.get_width() / 2, bar.get_height() + 0.5,
                    str(val), ha="center", va="bottom", fontweight="bold")
        ax.set_title("Class Distribution (Labeled Data)", fontweight="bold")
        ax.set_ylabel("Count")
        path = fig_dir / "class_distribution.png"
        fig.tight_layout()
        fig.savefig(path, dpi=150)
        plt.close(fig)
        report["figures"].append(str(path))
        report["class_distribution"] = {
            "fraud": int(counts.get(1, 0)),
            "legitimate": int(counts.get(0, 0)),
            "imbalance_ratio": round(counts.get(0, 1) / max(counts.get(1, 1), 1), 2),
        }

    # 2. Risk level distribution
    if "rule_risk_level" in df.columns:
        fig, ax = plt.subplots(figsize=(6, 4))
        level_counts = df["rule_risk_level"].value_counts()
        level_colors = {"LOW": "#22c55e", "MEDIUM": "#f59e0b", "HIGH": "#f97316", "CRITICAL": "#ef4444"}
        colors = [level_colors.get(lvl, "#6b7280") for lvl in level_counts.index]
        ax.bar(level_counts.index, level_counts.values, color=colors)
        ax.set_title("Risk Level Distribution", fontweight="bold")
        ax.set_ylabel("Count")
        path = fig_dir / "risk_level_distribution.png"
        fig.tight_layout()
        fig.savefig(path, dpi=150)
        plt.close(fig)
        report["figures"].append(str(path))

    # 3. Feature correlation heatmap
    exclude = set(config.get("features", {}).get("exclude_columns", []))
    feat_cols = [c for c in numeric_cols if c not in exclude]
    if len(feat_cols) >= 2 and len(df) >= 3:
        fig, ax = plt.subplots(figsize=(12, 10))
        corr = df[feat_cols].corr()
        sns.heatmap(corr, annot=len(feat_cols) <= 12, fmt=".2f", cmap="RdYlGn",
                    center=0, linewidths=0.5, ax=ax,
                    xticklabels=True, yticklabels=True)
        ax.set_title("Feature Correlation Matrix", fontweight="bold")
        path = fig_dir / "feature_correlation.png"
        fig.tight_layout()
        fig.savefig(path, dpi=150)
        plt.close(fig)
        report["figures"].append(str(path))

    # 4. Order amount distribution
    if "order_amount" in df.columns:
        fig, axes = plt.subplots(1, 2, figsize=(12, 4))
        df["order_amount"].hist(bins=30, ax=axes[0], color="#3b82f6", edgecolor="white")
        axes[0].set_title("Order Amount Distribution", fontweight="bold")
        axes[0].set_xlabel("Amount (₹)")
        axes[0].set_ylabel("Frequency")

        if "is_fraud_label" in df.columns:
            labeled = df[df["is_fraud_label"].isin([0, 1])]
            for label, color, name in [(0, "#22c55e", "Legitimate"), (1, "#ef4444", "Fraud")]:
                subset = labeled[labeled["is_fraud_label"] == label]["order_amount"]
                if len(subset) > 0:
                    subset.hist(bins=20, ax=axes[1], color=color, alpha=0.6, label=name, edgecolor="white")
            axes[1].set_title("Amount by Class", fontweight="bold")
            axes[1].legend()
        path = fig_dir / "order_amount_distribution.png"
        fig.tight_layout()
        fig.savefig(path, dpi=150)
        plt.close(fig)
        report["figures"].append(str(path))

    # 5. Velocity features boxplot
    velocity_cols = [c for c in [
        "orders_in_last_10_minutes", "orders_in_last_60_minutes",
        "orders_in_last_24_hours"
    ] if c in df.columns]
    if velocity_cols and len(df) >= 3:
        fig, ax = plt.subplots(figsize=(8, 4))
        df[velocity_cols].boxplot(ax=ax)
        ax.set_title("Order Velocity Features", fontweight="bold")
        path = fig_dir / "velocity_features.png"
        fig.tight_layout()
        fig.savefig(path, dpi=150)
        plt.close(fig)
        report["figures"].append(str(path))

    # 6. Account age vs fraud
    if "account_age_hours" in df.columns and "is_fraud_label" in df.columns:
        labeled = df[df["is_fraud_label"].isin([0, 1])]
        if len(labeled) >= 3:
            fig, ax = plt.subplots(figsize=(8, 4))
            for label, color, name in [(0, "#22c55e", "Legitimate"), (1, "#ef4444", "Fraud")]:
                subset = labeled[labeled["is_fraud_label"] == label]
                ax.scatter(subset["account_age_hours"], subset.get("order_amount", range(len(subset))),
                           c=color, alpha=0.6, label=name, s=30)
            ax.set_xlabel("Account Age (hours)")
            ax.set_ylabel("Order Amount")
            ax.set_title("Account Age vs Order Amount by Class", fontweight="bold")
            ax.legend()
            path = fig_dir / "account_age_vs_amount.png"
            fig.tight_layout()
            fig.savefig(path, dpi=150)
            plt.close(fig)
            report["figures"].append(str(path))

    logger.info("EDA complete: %d figures saved to %s", len(report["figures"]), fig_dir)
    return report
