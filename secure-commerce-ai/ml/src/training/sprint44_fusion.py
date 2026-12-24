"""
SHOPIVO Sprint 44 — Stabilized GNN Training, Embedding Fusion & SHAP Attribution.

Provides:
- `train_stabilized_graph_model`: gradient clipping, CosineAnnealingLR, configurable
  pos_weight scaling, and validation/test logit capture for calibration.
- `run_embedding_fusion`: split-safe tabular + graph embedding LightGBM fusion.
- `run_calibrated_blend`: Experiment F combining Platt-calibrated LightGBM & GNN probs.
- `compute_fusion_shap_breakdown`: TreeSHAP attribution split between tabular vs graph dims.
"""

from __future__ import annotations

import copy
import time
import tracemalloc
from typing import Any, Dict, List, Optional, Tuple

import lightgbm as lgb
import numpy as np
import shap
import torch
import torch.nn as nn
from sklearn.linear_model import LogisticRegression

from src.evaluation.graph_calibration import _sigmoid, evaluate_calibration_suite, fit_platt_scaler
from src.models.graph.graph_model_utils import extract_order_split_mask, set_graph_seed
from src.training.graph_training import _evaluate_predictions, _select_validation_threshold


def train_stabilized_graph_model(
    model: nn.Module,
    snapshots: Dict[str, Tuple[Any, Dict[str, Dict[str, int]]]],
    epochs: int = 30,
    lr: float = 0.005,
    weight_decay: float = 1e-4,
    patience: int = 8,
    grad_clip: float = 1.0,
    pos_weight_power: float = 1.0,
    use_cosine_lr: bool = True,
    seed: int = 42,
) -> Dict[str, Any]:
    """Train a PyG HeteroData model with gradient clipping and optional CosineAnnealingLR."""
    set_graph_seed(seed)
    tracemalloc.start()
    t0 = time.perf_counter()

    train_graph, _ = snapshots["train"]
    val_graph, _ = snapshots["val"]
    test_graph, _ = snapshots["test"]

    train_mask = extract_order_split_mask(train_graph, "train")
    val_mask = extract_order_split_mask(val_graph, "val")
    test_mask = extract_order_split_mask(test_graph, "test")

    y_train = train_graph["order"].y[train_mask].float()
    pos = float((y_train == 1).sum().item())
    neg = float((y_train == 0).sum().item())
    raw_pw = max(1.0, neg / max(1.0, pos))
    pos_weight = torch.tensor([raw_pw ** pos_weight_power], dtype=torch.float32)

    criterion = nn.BCEWithLogitsLoss(pos_weight=pos_weight)
    optimizer = torch.optim.AdamW(model.parameters(), lr=lr, weight_decay=weight_decay)
    scheduler = (
        torch.optim.lr_scheduler.CosineAnnealingLR(optimizer, T_max=max(1, epochs))
        if use_cosine_lr
        else None
    )

    with torch.no_grad():
        _ = model(train_graph.x_dict, train_graph.edge_index_dict)

    best_val_pr = -1.0
    best_epoch = 0
    best_state = copy.deepcopy(model.state_dict())
    no_improve = 0
    history: List[Dict[str, float]] = []

    for epoch in range(1, epochs + 1):
        model.train()
        optimizer.zero_grad()
        logits_tr = model(train_graph.x_dict, train_graph.edge_index_dict)[train_mask]
        loss_tr = criterion(logits_tr, y_train)
        loss_tr.backward()
        if grad_clip > 0:
            torch.nn.utils.clip_grad_norm_(model.parameters(), max_norm=grad_clip)
        optimizer.step()
        if scheduler is not None:
            scheduler.step()

        model.eval()
        with torch.no_grad():
            val_logits = model(val_graph.x_dict, val_graph.edge_index_dict)[val_mask]
            y_val_t = val_graph["order"].y[val_mask].float()
            loss_val = float(criterion(val_logits, y_val_t).item())
            val_prob = torch.sigmoid(val_logits).cpu().numpy()
            val_m = _evaluate_predictions(y_val_t.cpu().numpy(), val_prob, threshold=0.5)
            val_pr = float(val_m.get("pr_auc") or 0.0)

        history.append({
            "epoch": epoch,
            "train_loss": round(float(loss_tr.item()), 4),
            "val_loss": round(loss_val, 4),
            "val_pr_auc": round(val_pr, 4),
        })

        if val_pr > best_val_pr + 1e-4:
            best_val_pr = val_pr
            best_epoch = epoch
            best_state = copy.deepcopy(model.state_dict())
            no_improve = 0
        else:
            no_improve += 1
            if no_improve >= patience:
                break

    train_ms = round((time.perf_counter() - t0) * 1000.0, 2)
    _, peak_bytes = tracemalloc.get_traced_memory()
    tracemalloc.stop()

    model.load_state_dict(best_state)
    model.eval()
    with torch.no_grad():
        val_logits_np = model(val_graph.x_dict, val_graph.edge_index_dict)[val_mask].cpu().numpy()
        val_prob_np = _sigmoid(val_logits_np)
        y_val_np = val_graph["order"].y[val_mask].cpu().numpy()
        th = _select_validation_threshold(y_val_np, val_prob_np)

        t_inf = time.perf_counter()
        test_logits_np = model(test_graph.x_dict, test_graph.edge_index_dict)[test_mask].cpu().numpy()
        inf_ms = round((time.perf_counter() - t_inf) * 1000.0, 2)
        test_prob_np = _sigmoid(test_logits_np)
        y_test_np = test_graph["order"].y[test_mask].cpu().numpy()

    return {
        "best_epoch": best_epoch,
        "best_val_pr_auc": round(best_val_pr, 4),
        "selected_threshold": th,
        "training_duration_ms": train_ms,
        "test_inference_duration_ms": inf_ms,
        "peak_memory_mb": round(peak_bytes / (1024 * 1024), 2),
        "history": history,
        "val_metrics": _evaluate_predictions(y_val_np, val_prob_np, th),
        "test_metrics": _evaluate_predictions(y_test_np, test_prob_np, th),
        "val_logits": val_logits_np,
        "test_logits": test_logits_np,
        "y_val": y_val_np,
        "y_test": y_test_np,
        "best_state_dict": best_state,
    }


def _aligned_tabular_by_order_id(
    snapshots: Dict[str, Tuple[Any, Dict[str, Dict[str, int]]]],
    emb_splits: Dict[str, Dict[str, Any]],
) -> Dict[str, Tuple[np.ndarray, np.ndarray, np.ndarray]]:
    """Align point-in-time tabular order features and labels to exact sorted order_ids."""
    aligned: Dict[str, Tuple[np.ndarray, np.ndarray, np.ndarray]] = {}
    for split_name in ("train", "val", "test"):
        graph, node_maps = snapshots[split_name]
        order_ids = emb_splits[split_name]["order_ids"]
        idx_list = [node_maps["order"][oid] for oid in order_ids]
        X_tab = graph["order"].x.detach().cpu().numpy()[idx_list]
        y = graph["order"].y.detach().cpu().numpy()[idx_list]
        X_emb = emb_splits[split_name]["embeddings"]
        aligned[split_name] = (X_tab, X_emb, y)
    return aligned


def run_embedding_fusion(
    snapshots: Dict[str, Tuple[Any, Dict[str, Dict[str, int]]]],
    emb_result: Dict[str, Any],
    seed: int = 42,
    compute_shap: bool = False,
) -> Dict[str, Any]:
    """
    Train LightGBM on [tabular_features, graph_embeddings] using train,
    select threshold strictly on val, and evaluate once on test.
    """
    aligned = _aligned_tabular_by_order_id(snapshots, emb_result["splits"])
    X_tr_tab, X_tr_emb, y_tr = aligned["train"]
    X_va_tab, X_va_emb, y_va = aligned["val"]
    X_te_tab, X_te_emb, y_te = aligned["test"]

    X_train = np.hstack([X_tr_tab, X_tr_emb])
    X_val = np.hstack([X_va_tab, X_va_emb])
    X_test = np.hstack([X_te_tab, X_te_emb])

    t0 = time.perf_counter()
    clf = lgb.LGBMClassifier(
        n_estimators=100,
        learning_rate=0.05,
        num_leaves=15,
        class_weight="balanced",
        random_state=seed,
        verbose=-1,
    )
    clf.fit(X_train, y_tr)
    train_ms = round((time.perf_counter() - t0) * 1000.0, 2)

    val_prob = clf.predict_proba(X_val)[:, 1]
    th = _select_validation_threshold(y_va, val_prob)

    t_inf = time.perf_counter()
    test_prob = clf.predict_proba(X_test)[:, 1]
    inf_ms = round((time.perf_counter() - t_inf) * 1000.0, 2)

    out: Dict[str, Any] = {
        "selected_threshold": th,
        "training_duration_ms": train_ms,
        "test_inference_duration_ms": inf_ms,
        "tabular_dim": int(X_tr_tab.shape[1]),
        "embedding_dim": int(X_tr_emb.shape[1]),
        "val_metrics": _evaluate_predictions(y_va, val_prob, th),
        "test_metrics": _evaluate_predictions(y_te, test_prob, th),
    }

    if compute_shap:
        out["shap_breakdown"] = compute_fusion_shap_breakdown(
            clf, X_val, tabular_dim=int(X_tr_tab.shape[1]), embedding_dim=int(X_tr_emb.shape[1])
        )

    return out


def run_calibrated_blend(
    lgb_val_prob: np.ndarray,
    lgb_test_prob: np.ndarray,
    gnn_val_logits: np.ndarray,
    gnn_test_logits: np.ndarray,
    y_val: np.ndarray,
    y_test: np.ndarray,
) -> Dict[str, Any]:
    """
    Experiment F: Fit Platt calibrator on GNN validation logits, learn logistic stacker
    on [lgb_val_prob, gnn_val_cal_prob] on validation set, and evaluate once on test.
    """
    platt = fit_platt_scaler(gnn_val_logits, y_val)
    if platt is not None:
        gnn_val_p = platt.predict_proba(gnn_val_logits.reshape(-1, 1))[:, 1]
        gnn_test_p = platt.predict_proba(gnn_test_logits.reshape(-1, 1))[:, 1]
    else:
        gnn_val_p = _sigmoid(gnn_val_logits)
        gnn_test_p = _sigmoid(gnn_test_logits)

    X_meta_val = np.column_stack([lgb_val_prob, gnn_val_p])
    X_meta_test = np.column_stack([lgb_test_prob, gnn_test_p])

    meta = LogisticRegression(C=1.0, solver="lbfgs", max_iter=500)
    meta.fit(X_meta_val, y_val)
    blend_val = meta.predict_proba(X_meta_val)[:, 1]
    blend_test = meta.predict_proba(X_meta_test)[:, 1]
    th = _select_validation_threshold(y_val, blend_val)

    return {
        "selected_threshold": th,
        "meta_weights": {
            "lightgbm_coef": round(float(meta.coef_[0][0]), 4),
            "gnn_coef": round(float(meta.coef_[0][1]), 4),
            "intercept": round(float(meta.intercept_[0]), 4),
        },
        "val_metrics": _evaluate_predictions(y_val, blend_val, th),
        "test_metrics": _evaluate_predictions(y_test, blend_test, th),
    }


def compute_fusion_shap_breakdown(
    clf: lgb.LGBMClassifier,
    X_sample: np.ndarray,
    tabular_dim: int,
    embedding_dim: int,
) -> Dict[str, Any]:
    """Compute mean |SHAP| contribution share for tabular features vs graph embedding dims."""
    explainer = shap.TreeExplainer(clf)
    sv = explainer.shap_values(X_sample)
    if isinstance(sv, list):
        sv_pos = np.asarray(sv[1], dtype=float)
    else:
        sv_pos = np.asarray(sv, dtype=float)

    mean_abs = np.abs(sv_pos).mean(axis=0)
    tab_sum = float(mean_abs[:tabular_dim].sum())
    emb_sum = float(mean_abs[tabular_dim : tabular_dim + embedding_dim].sum())
    total = max(1e-9, tab_sum + emb_sum)

    return {
        "sample_count": int(len(X_sample)),
        "tabular_mean_abs_shap_sum": round(tab_sum, 4),
        "graph_embedding_mean_abs_shap_sum": round(emb_sum, 4),
        "tabular_share_pct": round(100.0 * tab_sum / total, 2),
        "graph_embedding_share_pct": round(100.0 * emb_sum / total, 2),
        "note": (
            "TreeSHAP reflects associative feature attribution in the fusion classifier, "
            "not causal proof; individual graph embedding dimensions are not semantically interpretable."
        ),
    }
