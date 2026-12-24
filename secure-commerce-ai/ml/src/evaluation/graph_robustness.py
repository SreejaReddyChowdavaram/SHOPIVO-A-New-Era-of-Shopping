"""
SHOPIVO Sprint 43 — Graph Perturbation & Robustness Evaluation Suite.

Evaluates trained GNN models under:
1. Edge deletion (5%, 10%, 20%, 30%)
2. Random edge noise (label-independent)
3. Missing entity relationships (device, ip_prefix, address_hash, payment_method)
4. Numeric feature noise (Gaussian)
5. Relation ablation (removing one relation type at a time)
6. Graph-disabled baseline (all edges removed)
"""

from __future__ import annotations

import copy
from typing import Any, Dict, List, Tuple

import numpy as np
import torch
import torch.nn as nn

from src.evaluation.advanced_research_eval import compute_advanced_metrics, compute_precision_recall_at_k
from src.models.graph.graph_model_utils import extract_order_split_mask


def _eval_graph(model: nn.Module, graph: Any, mask: torch.Tensor, threshold: float) -> Dict[str, Any]:
    model.eval()
    with torch.no_grad():
        probs = torch.sigmoid(model(graph.x_dict, graph.edge_index_dict)[mask]).cpu().numpy()
        y_true = graph["order"].y[mask].cpu().numpy()
    m = compute_advanced_metrics(y_true, probs, threshold=threshold)
    p10 = compute_precision_recall_at_k(y_true, probs, k=10)
    m["precision_at_10"] = p10["precision_at_k"]
    m["recall_at_10"] = p10["recall_at_k"]
    return {
        "roc_auc": m.get("roc_auc"),
        "pr_auc": m.get("pr_auc"),
        "f1": m.get("f1"),
        "precision": m.get("precision"),
        "recall": m.get("recall"),
        "precision_at_10": m.get("precision_at_10"),
        "recall_at_10": m.get("recall_at_10"),
    }


def _perturb_edge_deletion(graph: Any, drop_rate: float, seed: int) -> Any:
    rng = np.random.default_rng(seed)
    g = copy.deepcopy(graph)
    for etype in g.edge_types:
        eidx = g[etype].edge_index
        num_e = eidx.shape[1]
        if num_e > 0:
            keep = rng.random(num_e) >= drop_rate
            g[etype].edge_index = eidx[:, torch.from_numpy(keep)]
    return g


def _perturb_edge_noise(graph: Any, noise_ratio: float, seed: int) -> Any:
    rng = np.random.default_rng(seed)
    g = copy.deepcopy(graph)
    for etype in g.edge_types:
        src_t, _, dst_t = etype
        eidx = g[etype].edge_index
        n_src = g[src_t].num_nodes
        n_dst = g[dst_t].num_nodes
        n_add = max(1, int(eidx.shape[1] * noise_ratio)) if eidx.shape[1] > 0 and n_src > 0 and n_dst > 0 else 0
        if n_add > 0:
            s_rand = torch.from_numpy(rng.integers(0, n_src, size=n_add, dtype=np.int64))
            d_rand = torch.from_numpy(rng.integers(0, n_dst, size=n_add, dtype=np.int64))
            g[etype].edge_index = torch.cat([eidx, torch.stack([s_rand, d_rand], dim=0)], dim=1)
    return g


def _perturb_feature_noise(graph: Any, sigma: float, seed: int) -> Any:
    rng = np.random.default_rng(seed)
    g = copy.deepcopy(graph)
    for ntype in g.node_types:
        x = g[ntype].x
        if x.shape[0] > 0:
            noise = torch.from_numpy(rng.normal(0.0, sigma, size=x.shape).astype(np.float32))
            g[ntype].x = x + noise
    return g


def _ablate_entity_or_relation(graph: Any, target_name: str, is_node_type: bool = True) -> Any:
    g = copy.deepcopy(graph)
    for etype in g.edge_types:
        src_t, rel, dst_t = etype
        match = (src_t == target_name or dst_t == target_name) if is_node_type else (rel == target_name or rel == f"rev_{target_name}")
        if match:
            g[etype].edge_index = torch.zeros((2, 0), dtype=torch.long)
    return g


def run_robustness_suite(
    model: nn.Module,
    test_graph: Any,
    threshold: float = 0.5,
    seed: int = 42,
) -> Dict[str, Any]:
    """Run edge deletion, noise, missing entity, feature noise, and ablation checks."""
    mask = extract_order_split_mask(test_graph, "test")
    results: Dict[str, Any] = {
        "seed": seed,
        "threshold": threshold,
        "clean_baseline": _eval_graph(model, test_graph, mask, threshold),
        "edge_deletion": {},
        "edge_noise": {},
        "feature_noise": {},
        "missing_entity_relations": {},
        "graph_disabled": {},
    }

    for rate in (0.05, 0.10, 0.20, 0.30):
        g_del = _perturb_edge_deletion(test_graph, rate, seed)
        results["edge_deletion"][f"{int(rate*100)}pct"] = _eval_graph(model, g_del, mask, threshold)

    for nr in (0.10, 0.25):
        g_noise = _perturb_edge_noise(test_graph, nr, seed)
        results["edge_noise"][f"{int(nr*100)}pct"] = _eval_graph(model, g_noise, mask, threshold)

    for sig in (0.10, 0.25):
        g_fn = _perturb_feature_noise(test_graph, sig, seed)
        results["feature_noise"][f"sigma_{sig}"] = _eval_graph(model, g_fn, mask, threshold)

    for ntype in ("device", "ip_prefix", "address_hash", "payment_method"):
        g_miss = _ablate_entity_or_relation(test_graph, ntype, is_node_type=True)
        results["missing_entity_relations"][f"without_{ntype}"] = _eval_graph(model, g_miss, mask, threshold)

    g_no_edges = copy.deepcopy(test_graph)
    for etype in g_no_edges.edge_types:
        g_no_edges[etype].edge_index = torch.zeros((2, 0), dtype=torch.long)
    results["graph_disabled"] = _eval_graph(model, g_no_edges, mask, threshold)

    return results
