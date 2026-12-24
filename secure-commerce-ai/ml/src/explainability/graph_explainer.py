"""
SHOPIVO Sprint 43 — Privacy-Safe Graph Explainability via Relation Ablation & Local Subgraph Summary.

Explains why a synthetic order received a fraud-risk score without exposing PII,
real device IDs, or real IP addresses.
"""

from __future__ import annotations

import copy
from typing import Any, Dict, List

import numpy as np
import torch
import torch.nn as nn


RELATION_DESCRIPTIONS = {
    "placed": "Customer account order history and multi-order burst pattern",
    "contains": "Product catalog link and price/category association",
    "owns": "Seller ownership and catalog risk propagation",
    "paid_by": "Payment method sharing across orders",
    "reviewed": "Coordinated product review activity",
    "logged_in_from": "Shared synthetic device relationship across accounts",
    "logged_in_ip": "Shared synthetic IP-prefix neighborhood",
    "ships_to": "Shared synthetic shipping address hash",
}


def explain_order_prediction(
    model: nn.Module,
    graph: Any,
    order_idx: int,
    order_id: str,
    model_name: str = "HeteroGraphSAGE",
) -> Dict[str, Any]:
    """
    Compute relation-ablation contributions and sanitized 1-hop neighbor counts
    for a target synthetic order node.
    """
    model.eval()
    with torch.no_grad():
        base_prob = float(torch.sigmoid(model(graph.x_dict, graph.edge_index_dict)[order_idx]).item())

    rel_contribs: List[Dict[str, Any]] = []
    # Measure impact of masking each logical relation family (forward + reverse)
    base_rels = sorted({rel for (_, rel, _) in graph.edge_types if not rel.startswith("rev_")})
    for rel in base_rels:
        g_abl = copy.deepcopy(graph)
        for etype in g_abl.edge_types:
            if etype[1] in (rel, f"rev_{rel}"):
                g_abl[etype].edge_index = torch.zeros((2, 0), dtype=torch.long)
        with torch.no_grad():
            abl_prob = float(torch.sigmoid(model(g_abl.x_dict, g_abl.edge_index_dict)[order_idx]).item())
        delta = round(base_prob - abl_prob, 4)
        rel_contribs.append({
            "type": rel,
            "score_delta": delta,
            "abs_importance": round(abs(delta), 4),
            "description": RELATION_DESCRIPTIONS.get(rel, f"Relationship '{rel}' structural contribution"),
        })

    rel_contribs.sort(key=lambda x: x["abs_importance"], reverse=True)

    # Compact sanitized 1-hop incident neighbor counts
    incident_counts: Dict[str, int] = {}
    for etype in graph.edge_types:
        src_t, rel, dst_t = etype
        eidx = graph[etype].edge_index
        if eidx.shape[1] == 0:
            continue
        if src_t == "order":
            incident_counts[f"{rel}->{dst_t}"] = int((eidx[0] == order_idx).sum().item())
        elif dst_t == "order":
            incident_counts[f"{src_t}->{rel}"] = int((eidx[1] == order_idx).sum().item())

    return {
        "order_id": str(order_id),
        "model": model_name,
        "risk_score": round(base_prob, 4),
        "top_relationships": rel_contribs[:4],
        "local_subgraph_summary": incident_counts,
        "explanation_type": "graph_ablation_and_local_subgraph",
        "limitations": [
            "Synthetic research explanation only; no real PII or production identifiers.",
            "Ablation deltas reflect associative structural sensitivity, not causal fraud proof.",
        ],
    }


def check_explanation_consistency(
    model: nn.Module,
    graph: Any,
    order_idx: int,
    order_id: str,
    model_name: str = "HeteroGraphSAGE",
    seed: int = 42,
) -> Dict[str, Any]:
    """Check whether top explanation relationship remains stable under 5% random edge drop."""
    e1 = explain_order_prediction(model, graph, order_idx, order_id, model_name)
    rng = np.random.default_rng(seed)
    g_p = copy.deepcopy(graph)
    for etype in g_p.edge_types:
        eidx = g_p[etype].edge_index
        if eidx.shape[1] > 0:
            keep = rng.random(eidx.shape[1]) >= 0.05
            g_p[etype].edge_index = eidx[:, torch.from_numpy(keep)]
    e2 = explain_order_prediction(model, g_p, order_idx, order_id, model_name)

    top1_a = e1["top_relationships"][0]["type"] if e1["top_relationships"] else None
    top1_b = e2["top_relationships"][0]["type"] if e2["top_relationships"] else None
    return {
        "order_id": order_id,
        "baseline_top_relation": top1_a,
        "perturbed_top_relation": top1_b,
        "top1_consistent": top1_a == top1_b,
        "score_shift": round(abs(e1["risk_score"] - e2["risk_score"]), 4),
    }
