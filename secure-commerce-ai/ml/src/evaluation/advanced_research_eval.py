"""
SHOPIVO Sprint 11 — Advanced Fraud Evaluation & Explainability Research.

Provides:
- Imbalance-aware metrics (PR-AUC, ROC-AUC, Recall@Precision, Precision@Recall,
  Specificity, FPR, FNR, Brier, Log Loss, Balanced Accuracy, Confusion Matrix)
- Configurable hypothetical cost-sensitive evaluation (distinct from empirical metrics)
- Explainability suite (SHAP where supported, native importance, permutation importance,
  feature-group aggregation, consistency check via Spearman correlation, non-causal limitations)
"""

from __future__ import annotations

import hashlib
from datetime import datetime, timezone
from typing import Any, Dict, List, Optional, Sequence

import numpy as np
import pandas as pd
from scipy.stats import spearmanr
from sklearn.inspection import permutation_importance
from sklearn.metrics import (
    average_precision_score,
    balanced_accuracy_score,
    brier_score_loss,
    confusion_matrix,
    f1_score,
    log_loss,
    precision_recall_curve,
    precision_score,
    recall_score,
    roc_auc_score,
)


def compute_advanced_metrics(
    y_true: np.ndarray,
    y_prob: np.ndarray,
    threshold: float = 0.5,
    min_precision_target: float = 0.80,
    min_recall_target: float = 0.80,
    cost_fp: float = 10.0,
    cost_fn: float = 200.0,
) -> Dict[str, Any]:
    y_t = np.asarray(y_true, dtype=int)
    y_p = np.clip(np.asarray(y_prob, dtype=float), 1e-7, 1.0 - 1e-7)
    y_pred = (y_p >= threshold).astype(int)

    if len(np.unique(y_t)) < 2:
        return {
            "status": "INSUFFICIENT_CLASS_DIVERSITY",
            "sample_count": int(len(y_t)),
            "roc_auc": None,
            "pr_auc": None,
        }

    tn, fp, fn, tp = confusion_matrix(y_t, y_pred, labels=[0, 1]).ravel()
    specificity = float(tn / (tn + fp)) if (tn + fp) > 0 else 0.0
    fpr = float(fp / (fp + tn)) if (fp + tn) > 0 else 0.0
    fnr = float(fn / (fn + tp)) if (fn + tp) > 0 else 0.0

    precisions, recalls, _ = precision_recall_curve(y_t, y_p)
    recall_at_p = max(
        (float(r) for p, r in zip(precisions, recalls) if p >= min_precision_target),
        default=0.0,
    )
    precision_at_r = max(
        (float(p) for p, r in zip(precisions, recalls) if r >= min_recall_target),
        default=0.0,
    )

    total = max(1, len(y_t))
    fp_burden_per_1k = round(fp * 1000.0 / total, 2)
    hypothetical_cost = round(float(fp * cost_fp + fn * cost_fn), 2)

    return {
        "status": "COMPUTED",
        "sample_count": int(len(y_t)),
        "threshold": float(threshold),
        "roc_auc": round(float(roc_auc_score(y_t, y_p)), 4),
        "pr_auc": round(float(average_precision_score(y_t, y_p)), 4),
        "precision": round(float(precision_score(y_t, y_pred, zero_division=0)), 4),
        "recall": round(float(recall_score(y_t, y_pred, zero_division=0)), 4),
        "f1": round(float(f1_score(y_t, y_pred, zero_division=0)), 4),
        "specificity": round(specificity, 4),
        "fpr": round(fpr, 4),
        "fnr": round(fnr, 4),
        "balanced_accuracy": round(float(balanced_accuracy_score(y_t, y_pred)), 4),
        "brier_score": round(float(brier_score_loss(y_t, y_p)), 4),
        "log_loss": round(float(log_loss(y_t, y_p)), 4),
        "recall_at_precision_target": round(recall_at_p, 4),
        "precision_at_recall_target": round(precision_at_r, 4),
        "false_positive_burden_per_1k": fp_burden_per_1k,
        "confusion_matrix": {"tn": int(tn), "fp": int(fp), "fn": int(fn), "tp": int(tp)},
        "hypothetical_cost_scenario": {
            "is_hypothetical": True,
            "cost_fp": float(cost_fp),
            "cost_fn": float(cost_fn),
            "total_expected_cost": hypothetical_cost,
        },
    }


def compute_precision_recall_at_k(
    y_true: np.ndarray | Sequence[int],
    y_score: np.ndarray | Sequence[float],
    k: int,
) -> Dict[str, Any]:
    """
    Compute top-K Precision@K and Recall@K with deterministic tie handling.

    Handles empty inputs, invalid k <= 0, NaN/Inf scores, tied scores, and zero positives.
    """
    if not isinstance(k, (int, np.integer)) or isinstance(k, bool) or k <= 0:
        raise ValueError(f"k must be a positive integer, got {k!r}")

    y_t = np.asarray(y_true, dtype=int)
    y_s = np.asarray(y_score, dtype=float)

    if y_t.shape[0] != y_s.shape[0]:
        raise ValueError("y_true and y_score must have identical length.")
    if y_t.shape[0] == 0:
        return {
            "status": "EMPTY_INPUT",
            "k_requested": int(k),
            "k_effective": 0,
            "precision_at_k": 0.0,
            "recall_at_k": 0.0,
            "total_positives": 0,
        }
    if not np.all(np.isfinite(y_s)):
        raise ValueError("y_score contains NaN or non-finite values.")

    n = int(y_t.shape[0])
    k_eff = min(int(k), n)
    # Deterministic stable sort descending by score (ties preserve original order)
    order = np.argsort(-y_s, kind="mergesort")
    top_k_idx = order[:k_eff]
    tp_at_k = int(np.sum(y_t[top_k_idx] == 1))
    total_pos = int(np.sum(y_t == 1))

    precision_k = float(tp_at_k / k_eff) if k_eff > 0 else 0.0
    recall_k = float(tp_at_k / total_pos) if total_pos > 0 else 0.0

    return {
        "status": "COMPUTED" if total_pos > 0 else "NO_POSITIVES",
        "k_requested": int(k),
        "k_effective": k_eff,
        "tp_at_k": tp_at_k,
        "total_positives": total_pos,
        "precision_at_k": round(precision_k, 4),
        "recall_at_k": round(recall_k, 4),
    }


def generate_research_explainability_report(
    model: Any,
    X_test: pd.DataFrame,
    y_test: np.ndarray,
    feature_groups: Dict[str, List[str]],
    dataset_checksum: str,
    model_checksum: str,
    feature_manifest_version: str = "2.0.0",
    local_sample_index: int = 0,
    seed: int = 42,
) -> Dict[str, Any]:
    """
    Generate global, permutation, feature-group, and local explanations with
    consistency checks and explicit non-causal limitations.
    """
    feature_names = list(X_test.columns)
    if len(X_test) == 0 or len(feature_names) == 0:
        return {
            "status": "NO_DATA",
            "limitations": ["Empty evaluation data; no explanations generated."],
        }

    # 1. Native or SHAP global importance
    native_imp: Optional[Dict[str, float]] = None
    method_used = "unavailable"

    core_model = model.named_steps["model"] if hasattr(model, "named_steps") and "model" in model.named_steps else model
    if hasattr(core_model, "feature_importances_"):
        vals = np.asarray(core_model.feature_importances_, dtype=float)
        native_imp = {f: round(float(v), 6) for f, v in zip(feature_names, vals)}
        method_used = "tree_feature_importances"
    elif hasattr(core_model, "coef_"):
        vals = np.abs(np.asarray(core_model.coef_[0], dtype=float))
        native_imp = {f: round(float(v), 6) for f, v in zip(feature_names, vals)}
        method_used = "linear_coef_magnitude"

    if native_imp is None:
        return {
            "status": "UNSUPPORTED_MODEL",
            "method": method_used,
            "limitations": [
                "Estimator does not expose feature_importances_ or coef_; no fabricated explanation produced.",
                "Explanations are associative, not causal evidence.",
            ],
        }

    # 2. Permutation importance
    perm = permutation_importance(model, X_test, y_test, n_repeats=5, random_state=seed, n_jobs=1)
    perm_imp = {f: round(float(v), 6) for f, v in zip(feature_names, perm.importances_mean)}

    # 3. Consistency check (Spearman rank correlation)
    native_vec = [native_imp[f] for f in feature_names]
    perm_vec = [perm_imp[f] for f in feature_names]
    corr, _ = spearmanr(native_vec, perm_vec)
    consistency_rho = round(float(corr), 4) if np.isfinite(corr) else 0.0

    # 4. Feature-group aggregated importance
    group_importance: Dict[str, float] = {}
    for g_name, g_cols in feature_groups.items():
        g_sum = sum(native_imp.get(c, 0.0) for c in g_cols if c in native_imp)
        group_importance[g_name] = round(float(g_sum), 6)

    # 5. Local explanation (optional SHAP TreeExplainer or linear contribution, no PII)
    local_explanation: Optional[Dict[str, Any]] = None
    idx = max(0, min(local_sample_index, len(X_test) - 1))
    try:
        import shap  # noqa: F401
        if hasattr(core_model, "feature_importances_") and not hasattr(core_model, "estimators_"):
            pass
        if hasattr(core_model, "tree_") or hasattr(core_model, "estimators_"):
            X_row = X_test.iloc[[idx]]
            if hasattr(model, "named_steps"):
                X_trans = model[:-1].transform(X_row)
            else:
                X_trans = X_row.to_numpy()
            explainer = shap.TreeExplainer(core_model)
            sv = explainer.shap_values(X_trans)
            arr = sv[1][0] if isinstance(sv, list) else (sv[0, :, 1] if np.ndim(sv) == 3 else sv[0])
            contribs = sorted(
                [{"feature": f, "contribution": round(float(v), 6)} for f, v in zip(feature_names, arr)],
                key=lambda x: abs(x["contribution"]),
                reverse=True,
            )[:5]
            local_explanation = {
                "sample_index": idx,
                "method": "SHAP_TreeExplainer",
                "top_contributions": contribs,
            }
    except Exception:
        local_explanation = None

    return {
        "status": "GENERATED",
        "explanation_version": "1.0.0",
        "method": method_used,
        "feature_manifest_version": feature_manifest_version,
        "dataset_checksum": dataset_checksum,
        "model_checksum": model_checksum,
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "global_importance": native_imp,
        "permutation_importance": perm_imp,
        "feature_group_importance": group_importance,
        "consistency_check": {
            "metric": "spearman_rank_correlation",
            "rho": consistency_rho,
            "consistent": consistency_rho >= 0.3,
        },
        "local_explanation": local_explanation,
        "limitations": [
            "Feature attributions reflect statistical associations in historical data, NOT causal fraud proof.",
            "Correlated features can split attribution weight across group members.",
        ],
    }
