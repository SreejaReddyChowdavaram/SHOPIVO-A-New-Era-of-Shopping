"""
SHOPIVO Sprint 42 — Research-Only GNN Training & Offline Benchmark Pipeline.

Trains HGT and HeteroGraphSAGE on chronological point-in-time HIN snapshots,
selects thresholds strictly on validation data, evaluates against a LightGBM
tabular baseline, and saves isolated artifacts under `ml/reports/graph_experiments/`.
"""

from __future__ import annotations

import copy
import json
import platform
import time
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

import lightgbm as lgb
import numpy as np
import torch
import torch.nn as nn
import torch_geometric

from src.evaluation.advanced_research_eval import compute_advanced_metrics, compute_precision_recall_at_k
from src.graph.hin_builder import build_split_snapshots
from src.models.graph.graph_model_utils import (
    extract_order_features_for_tabular,
    extract_order_split_mask,
    get_input_dims,
    set_graph_seed,
)
from src.models.graph.hetero_graphsage_model import HeteroGraphSAGEClassifier
from src.models.graph.hgt_fraud_model import HGTFraudClassifier


def _select_validation_threshold(y_val: np.ndarray, prob_val: np.ndarray) -> float:
    """Select classification threshold strictly on validation set maximizing F1."""
    if len(np.unique(y_val)) < 2:
        return 0.5
    best_th = 0.5
    best_f1 = -1.0
    for th in np.linspace(0.1, 0.9, 17):
        metrics = compute_advanced_metrics(y_val, prob_val, threshold=float(th))
        f1 = float(metrics.get("f1") or 0.0)
        if f1 > best_f1:
            best_f1 = f1
            best_th = float(th)
    return round(best_th, 4)


def _evaluate_predictions(y_true: np.ndarray, y_prob: np.ndarray, threshold: float) -> Dict[str, Any]:
    adv = compute_advanced_metrics(y_true, y_prob, threshold=threshold)
    p_at_10 = compute_precision_recall_at_k(y_true, y_prob, k=10)
    p_at_20 = compute_precision_recall_at_k(y_true, y_prob, k=20)
    adv["precision_at_10"] = p_at_10["precision_at_k"]
    adv["recall_at_10"] = p_at_10["recall_at_k"]
    adv["precision_at_20"] = p_at_20["precision_at_k"]
    adv["recall_at_20"] = p_at_20["recall_at_k"]
    return adv


def train_graph_model(
    model: nn.Module,
    snapshots: Dict[str, Tuple[Any, Dict[str, Dict[str, int]]]],
    epochs: int = 40,
    lr: float = 0.01,
    weight_decay: float = 1e-4,
    patience: int = 10,
    seed: int = 42,
) -> Dict[str, Any]:
    """Train a PyG HeteroData model on train snapshot with validation early stopping."""
    set_graph_seed(seed)
    device = torch.device("cpu")
    model = model.to(device)

    train_graph, _ = snapshots["train"]
    val_graph, _ = snapshots["val"]
    test_graph, _ = snapshots["test"]

    train_mask = extract_order_split_mask(train_graph, "train")
    val_mask = extract_order_split_mask(val_graph, "val")
    test_mask = extract_order_split_mask(test_graph, "test")

    y_train = train_graph["order"].y[train_mask].float()
    pos = float((y_train == 1).sum().item())
    neg = float((y_train == 0).sum().item())
    pos_weight = torch.tensor([max(1.0, neg / max(1.0, pos))], dtype=torch.float32, device=device)

    criterion = nn.BCEWithLogitsLoss(pos_weight=pos_weight)
    optimizer = torch.optim.Adam(model.parameters(), lr=lr, weight_decay=weight_decay)

    best_val_pr_auc = -1.0
    best_state = copy.deepcopy(model.state_dict())
    best_epoch = 0
    no_improve = 0
    history: List[Dict[str, Any]] = []

    t_start = time.perf_counter()
    for epoch in range(1, epochs + 1):
        model.train()
        optimizer.zero_grad()
        logits = model(train_graph.x_dict, train_graph.edge_index_dict)
        loss = criterion(logits[train_mask], y_train)
        loss.backward()
        optimizer.step()

        model.eval()
        with torch.no_grad():
            val_prob = torch.sigmoid(model(val_graph.x_dict, val_graph.edge_index_dict)[val_mask]).cpu().numpy()
            y_val_np = val_graph["order"].y[val_mask].cpu().numpy()
            val_metrics = compute_advanced_metrics(y_val_np, val_prob, threshold=0.5)
            val_pr_auc = float(val_metrics.get("pr_auc") or 0.0)

        history.append({
            "epoch": epoch,
            "train_loss": round(float(loss.item()), 6),
            "val_pr_auc": round(val_pr_auc, 4),
        })

        if val_pr_auc > best_val_pr_auc:
            best_val_pr_auc = val_pr_auc
            best_state = copy.deepcopy(model.state_dict())
            best_epoch = epoch
            no_improve = 0
        else:
            no_improve += 1
            if no_improve >= patience:
                break

    train_duration_ms = round((time.perf_counter() - t_start) * 1000.0, 2)
    model.load_state_dict(best_state)
    model.eval()

    with torch.no_grad():
        val_prob_final = torch.sigmoid(model(val_graph.x_dict, val_graph.edge_index_dict)[val_mask]).cpu().numpy()
        y_val_np = val_graph["order"].y[val_mask].cpu().numpy()
        chosen_th = _select_validation_threshold(y_val_np, val_prob_final)

        t_inf = time.perf_counter()
        test_prob = torch.sigmoid(model(test_graph.x_dict, test_graph.edge_index_dict)[test_mask]).cpu().numpy()
        inf_duration_ms = round((time.perf_counter() - t_inf) * 1000.0, 2)
        y_test_np = test_graph["order"].y[test_mask].cpu().numpy()

    return {
        "best_epoch": best_epoch,
        "best_val_pr_auc": round(best_val_pr_auc, 4),
        "selected_threshold": chosen_th,
        "training_duration_ms": train_duration_ms,
        "test_inference_duration_ms": inf_duration_ms,
        "history": history,
        "val_metrics": _evaluate_predictions(y_val_np, val_prob_final, chosen_th),
        "test_metrics": _evaluate_predictions(y_test_np, test_prob, chosen_th),
        "best_state_dict": best_state,
    }


def train_and_evaluate_lightgbm_baseline(
    snapshots: Dict[str, Tuple[Any, Dict[str, Dict[str, int]]]],
    seed: int = 42,
) -> Dict[str, Any]:
    """Train tabular LightGBM baseline on identical point-in-time order features."""
    tab = extract_order_features_for_tabular(snapshots)
    X_train, y_train = tab["train"]
    X_val, y_val = tab["val"]
    X_test, y_test = tab["test"]

    t_start = time.perf_counter()
    clf = lgb.LGBMClassifier(
        n_estimators=100,
        learning_rate=0.05,
        num_leaves=15,
        class_weight="balanced",
        random_state=seed,
        verbose=-1,
    )
    clf.fit(X_train, y_train)
    train_duration_ms = round((time.perf_counter() - t_start) * 1000.0, 2)

    val_prob = clf.predict_proba(X_val)[:, 1]
    chosen_th = _select_validation_threshold(y_val, val_prob)

    t_inf = time.perf_counter()
    test_prob = clf.predict_proba(X_test)[:, 1]
    inf_duration_ms = round((time.perf_counter() - t_inf) * 1000.0, 2)

    return {
        "selected_threshold": chosen_th,
        "training_duration_ms": train_duration_ms,
        "test_inference_duration_ms": inf_duration_ms,
        "val_metrics": _evaluate_predictions(y_val, val_prob, chosen_th),
        "test_metrics": _evaluate_predictions(y_test, test_prob, chosen_th),
    }


def run_graph_benchmark_experiment(
    dataset_dir: str | Path = Path("ml/data/synthetic_hin"),
    output_root: str | Path = Path("ml/reports/graph_experiments"),
    seed: int = 42,
    epochs: int = 40,
    hidden_channels: int = 32,
) -> Dict[str, Any]:
    """Run HGT vs HeteroGraphSAGE vs LightGBM offline benchmark and save research artifacts."""
    snapshots = build_split_snapshots(dataset_dir, include_reverse_edges=True)
    train_graph, _ = snapshots["train"]
    metadata = train_graph.metadata()
    in_dims = get_input_dims(train_graph)

    hgt = HGTFraudClassifier(
        metadata=metadata,
        in_channels_dict=in_dims,
        hidden_channels=hidden_channels,
        num_heads=2,
        num_layers=2,
        dropout=0.2,
    )
    hgt_res = train_graph_model(hgt, snapshots, epochs=epochs, lr=0.01, seed=seed)

    sage = HeteroGraphSAGEClassifier(
        metadata=metadata,
        in_channels_dict=in_dims,
        hidden_channels=hidden_channels,
        num_layers=2,
        dropout=0.2,
    )
    sage_res = train_graph_model(sage, snapshots, epochs=epochs, lr=0.01, seed=seed)

    lgb_res = train_and_evaluate_lightgbm_baseline(snapshots, seed=seed)

    run_id = f"gexp_{datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ')}_s{seed}"
    run_dir = Path(output_root) / run_id
    (run_dir / "checkpoints").mkdir(parents=True, exist_ok=True)

    torch.save(hgt_res.pop("best_state_dict"), run_dir / "checkpoints/hgt_best.pt")
    torch.save(sage_res.pop("best_state_dict"), run_dir / "checkpoints/graphsage_best.pt")

    comparison = {
        "run_id": run_id,
        "dataset_dir": str(dataset_dir),
        "synthetic_only": True,
        "research_only": True,
        "reproducibility": {
            "python_version": platform.python_version(),
            "torch_version": torch.__version__,
            "torch_geometric_version": torch_geometric.__version__,
            "model_seed": seed,
            "epochs": epochs,
            "hidden_channels": hidden_channels,
            "timestamp": datetime.now(timezone.utc).isoformat(),
        },
        "models": {
            "HGT": hgt_res,
            "HeteroGraphSAGE": sage_res,
            "LightGBM": lgb_res,
        },
    }
    (run_dir / "benchmark_comparison.json").write_text(json.dumps(comparison, indent=2), encoding="utf-8")
    return comparison
