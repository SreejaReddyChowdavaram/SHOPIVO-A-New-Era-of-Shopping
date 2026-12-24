"""
SHOPIVO Sprint 48 — Research-Only Adaptive Graph Recomputation & Policy Selector.

Evaluates fixed, order-ratio, edge-ratio, burst-aware, cache-aware, cost-estimated,
hybrid, and oracle policies across thresholds [5%..75%] and computes decision regret.
"""

from __future__ import annotations

import time
from typing import Any, Dict, List, Sequence, Set, Tuple

import numpy as np
import torch
import torch.nn as nn
from torch_geometric.data import HeteroData

from src.graph.streaming_graph_simulator import (
    StreamingGraphSimulator,
    apply_events_to_graph,
    expand_impacted_orders,
)
from src.models.graph.embedding_cache import EmbeddingCache
from src.training.sprint43_experiments import sample_hetero_subgraph


class AdaptiveRecomputeSelector:
    """Explainable offline strategy selector: incremental vs batched vs full vs safe_rebuild."""

    def __init__(
        self,
        policy_name: str = "Policy_7_hybrid_adaptive",
        threshold: float = 0.25,
        burst_threshold: int = 100,
        per_order_inc_ms: float = 0.08,
        inc_overhead_ms: float = 25.0,
        full_graph_ms: float = 120.0,
    ) -> None:
        self.policy_name = policy_name
        self.threshold = float(threshold)
        self.burst_threshold = int(burst_threshold)
        self.per_order_inc_ms = float(per_order_inc_ms)
        self.inc_overhead_ms = float(inc_overhead_ms)
        self.full_graph_ms = float(full_graph_ms)

    def select(self, features: Dict[str, Any]) -> Dict[str, Any]:
        """Select recomputation strategy with explicit rationale and estimated cost."""
        if not features.get("cache_valid", True):
            return {
                "selected_strategy": "safe_rebuild",
                "estimated_cost_ms": self.full_graph_ms,
                "reason": "cache_invalid_or_corrupt",
                "decision_features": features,
            }

        node_r = float(features.get("impacted_node_ratio", 0.0))
        order_r = float(features.get("impacted_order_ratio", 0.0))
        edge_r = float(features.get("impacted_edge_ratio", 0.0))
        burst = int(features.get("burst_size", 0))
        inv_rate = float(features.get("invalidation_rate", 0.0))
        n_imp_orders = int(features.get("impacted_orders", 0))
        est_inc = self.inc_overhead_ms + self.per_order_inc_ms * n_imp_orders

        p = self.policy_name
        if p == "Policy_1_fixed_node_threshold":
            strategy = "full_recompute" if node_r >= self.threshold else "incremental"
        elif p == "Policy_2_impacted_order_threshold":
            strategy = "full_recompute" if order_r >= self.threshold else "incremental"
        elif p == "Policy_3_impacted_edge_threshold":
            strategy = "full_recompute" if edge_r >= self.threshold else "incremental"
        elif p == "Policy_4_burst_aware":
            strategy = "full_recompute" if burst >= self.burst_threshold else ("batched_incremental" if burst >= 20 else "incremental")
        elif p == "Policy_5_cache_aware":
            strategy = "full_recompute" if (inv_rate >= self.threshold or features.get("cache_hit_rate", 1.0) < 0.5) else "incremental"
        elif p == "Policy_6_cost_estimated":
            strategy = "full_recompute" if est_inc >= self.full_graph_ms else "incremental"
        else:  # Policy_7_hybrid_adaptive
            if order_r >= self.threshold or est_inc >= self.full_graph_ms:
                strategy = "full_recompute"
            elif burst >= 25 or n_imp_orders >= 64:
                strategy = "batched_incremental"
            else:
                strategy = "incremental"

        est_cost = self.full_graph_ms if strategy == "full_recompute" else est_inc
        return {
            "selected_strategy": strategy,
            "estimated_cost_ms": round(est_cost, 3),
            "reason": f"{p} (order_r={order_r:.3f}, burst={burst}, est_inc={est_inc:.1f}ms)",
            "decision_features": features,
        }


@torch.no_grad()
def measure_workload_strategies(
    model: nn.Module,
    base_graph: HeteroData,
    burst_sizes: Sequence[int] = (2, 10, 25, 50, 100, 250, 500),
    seed: int = 42,
) -> List[Dict[str, Any]]:
    """Measure actual incremental, batched_incremental, and full_recompute costs per burst."""
    model.eval()
    sim = StreamingGraphSimulator(base_graph, seed=seed)
    total_orders = int(base_graph["order"].x.shape[0])
    total_nodes = sum(int(base_graph[nt].x.shape[0]) for nt in base_graph.node_types)
    total_edges = sum(int(base_graph[et].edge_index.shape[1]) for et in base_graph.edge_types)

    workloads: List[Dict[str, Any]] = []
    for bs in burst_sizes:
        evs = sim.generate_events(bs, mode="mixed")
        upd_g, touched, ev_stats = apply_events_to_graph(base_graph, evs)
        impacted_orders = sorted(expand_impacted_orders(upd_g, touched, num_hops=2))
        n_imp = len(impacted_orders)
        n_touched_nodes = sum(len(v) for v in touched.values())

        # 1. Full recomputation
        t_f0 = time.perf_counter()
        _ = model.encode_order_embeddings(upd_g.x_dict, upd_g.edge_index_dict)
        full_ms = round((time.perf_counter() - t_f0) * 1000.0, 3)

        # 2. Single-subgraph incremental recomputation
        if n_imp > 0:
            seed_t = torch.tensor(impacted_orders, dtype=torch.long)
            t_i0 = time.perf_counter()
            sub, loc = sample_hetero_subgraph(upd_g, seed_t, num_hops=2, fanout=(15, 10), seed=seed)
            _ = model.encode_order_embeddings(sub.x_dict, sub.edge_index_dict)[loc]
            inc_ms = round((time.perf_counter() - t_i0) * 1000.0, 3)
        else:
            inc_ms = 0.0

        # 3. Batched incremental (chunked 64 orders per mini-batch)
        if n_imp > 0:
            t_b0 = time.perf_counter()
            for st in range(0, n_imp, 64):
                chunk = torch.tensor(impacted_orders[st : st + 64], dtype=torch.long)
                sub_b, loc_b = sample_hetero_subgraph(upd_g, chunk, num_hops=2, fanout=(15, 10), seed=seed + st)
                _ = model.encode_order_embeddings(sub_b.x_dict, sub_b.edge_index_dict)[loc_b]
            batched_ms = round((time.perf_counter() - t_b0) * 1000.0, 3)
        else:
            batched_ms = 0.0

        costs = {"incremental": inc_ms, "batched_incremental": batched_ms, "full_recompute": full_ms}
        oracle_best = min(costs, key=costs.get)  # type: ignore[arg-type]

        workloads.append({
            "burst_size": bs,
            "features": {
                "cache_valid": True,
                "impacted_orders": n_imp,
                "impacted_node_ratio": round(max(n_imp, n_touched_nodes) / max(1, total_nodes), 4),
                "impacted_order_ratio": round(n_imp / max(1, total_orders), 4),
                "impacted_edge_ratio": round((ev_stats["edges_added"] + ev_stats["edges_removed"]) / max(1, total_edges), 4),
                "burst_size": bs,
                "invalidation_rate": round(n_imp / max(1, total_orders), 4),
                "cache_hit_rate": round(1.0 - (n_imp / max(1, total_orders)), 4),
            },
            "costs_ms": costs,
            "oracle_strategy": oracle_best,
            "oracle_cost_ms": costs[oracle_best],
        })
    return workloads


def evaluate_thresholds_and_policies(
    workloads: List[Dict[str, Any]],
    thresholds: Sequence[float] = (0.05, 0.10, 0.15, 0.20, 0.25, 0.30, 0.35, 0.40, 0.50, 0.60, 0.75),
) -> Dict[str, Any]:
    """Phase C, D, E: Sweep thresholds and compare all 8 policies with decision regret."""
    full_ref = float(np.median([w["costs_ms"]["full_recompute"] for w in workloads]))
    sweep_rows: List[Dict[str, Any]] = []
    for th in thresholds:
        sel = AdaptiveRecomputeSelector("Policy_2_impacted_order_threshold", threshold=th, full_graph_ms=full_ref)
        regrets, total_ms, acc = [], 0.0, 0
        for w in workloads:
            dec = sel.select(w["features"])
            actual = w["costs_ms"][dec["selected_strategy"]]
            reg = max(0.0, actual - w["oracle_cost_ms"])
            regrets.append(reg)
            total_ms += actual
            if dec["selected_strategy"] == w["oracle_strategy"]:
                acc += 1
        sweep_rows.append({
            "threshold": th,
            "total_cost_ms": round(total_ms, 2),
            "mean_regret_ms": round(float(np.mean(regrets)), 2),
            "max_regret_ms": round(float(np.max(regrets)), 2),
            "oracle_match_rate": round(acc / max(1, len(workloads)), 4),
        })

    best_th = min(sweep_rows, key=lambda r: (r["mean_regret_ms"], r["total_cost_ms"]))["threshold"]

    policies = (
        "Policy_1_fixed_node_threshold",
        "Policy_2_impacted_order_threshold",
        "Policy_3_impacted_edge_threshold",
        "Policy_4_burst_aware",
        "Policy_5_cache_aware",
        "Policy_6_cost_estimated",
        "Policy_7_hybrid_adaptive",
    )
    policy_rows: List[Dict[str, Any]] = []
    for pname in policies:
        sel = AdaptiveRecomputeSelector(pname, threshold=best_th, full_graph_ms=full_ref)
        regrets, total_ms, acc = [], 0.0, 0
        for w in workloads:
            dec = sel.select(w["features"])
            actual = w["costs_ms"][dec["selected_strategy"]]
            regrets.append(max(0.0, actual - w["oracle_cost_ms"]))
            total_ms += actual
            if dec["selected_strategy"] == w["oracle_strategy"]:
                acc += 1
        policy_rows.append({
            "policy": pname,
            "threshold_used": best_th,
            "total_cost_ms": round(total_ms, 2),
            "mean_regret_ms": round(float(np.mean(regrets)), 2),
            "median_regret_ms": round(float(np.median(regrets)), 2),
            "p95_regret_ms": round(float(np.percentile(regrets, 95)), 2),
            "max_regret_ms": round(float(np.max(regrets)), 2),
            "oracle_match_rate": round(acc / max(1, len(workloads)), 4),
        })

    oracle_total = sum(w["oracle_cost_ms"] for w in workloads)
    policy_rows.append({
        "policy": "Policy_8_oracle",
        "threshold_used": None,
        "total_cost_ms": round(oracle_total, 2),
        "mean_regret_ms": 0.0,
        "median_regret_ms": 0.0,
        "p95_regret_ms": 0.0,
        "max_regret_ms": 0.0,
        "oracle_match_rate": 1.0,
    })

    return {
        "best_empirical_threshold": best_th,
        "threshold_sweep": sweep_rows,
        "policy_comparison": policy_rows,
    }
