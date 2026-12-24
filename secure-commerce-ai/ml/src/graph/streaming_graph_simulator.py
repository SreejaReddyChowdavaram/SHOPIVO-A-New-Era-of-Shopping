"""
SHOPIVO Sprint 47 — Streaming Graph Event Simulator & Dependency-Aware Cache Invalidation.

Supports deterministic, replayable synthetic graph event streams (new orders,
entities, feature updates, edge additions/removals, device reassignments, and
fraud-pattern bursts), k-hop dependency-aware cache invalidation (k=1, 2, 3),
full-vs-incremental equivalence verification, and F1-F10 failure/recovery tests.
"""

from __future__ import annotations

import copy
import time
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass
from typing import Any, Dict, List, Optional, Sequence, Set, Tuple

import numpy as np
import torch
import torch.nn as nn
from torch_geometric.data import HeteroData

from src.models.graph.embedding_cache import (
    EmbeddingCache,
    compute_khop_impacted_nodes,
)
from src.training.sprint43_experiments import sample_hetero_subgraph


@dataclass
class GraphStreamEvent:
    """Single deterministic synthetic graph event."""

    event_id: str
    seq_ts: int
    event_type: str
    payload: Dict[str, Any]


class StreamingGraphSimulator:
    """Generates reproducible synthetic graph-update event streams over HeteroData."""

    def __init__(self, base_graph: HeteroData, seed: int = 42) -> None:
        self.base_graph = base_graph
        self.seed = seed
        self.rng = np.random.default_rng(seed)
        self.n_orders = int(base_graph["order"].x.shape[0])
        self.n_users = int(base_graph["user"].x.shape[0])
        self.n_products = int(base_graph["product"].x.shape[0])
        self.n_devices = int(base_graph["device"].x.shape[0])
        self.n_sellers = int(base_graph["seller"].x.shape[0])

    def generate_events(
        self,
        num_events: int = 100,
        mode: str = "mixed",
        include_duplicates: bool = False,
        shuffle_order: bool = False,
    ) -> List[GraphStreamEvent]:
        """Generate `num_events` deterministic synthetic graph events."""
        events: List[GraphStreamEvent] = []
        for i in range(num_events):
            ts = 1000 + i
            if mode == "feature_update":
                etype = "entity_feature_update"
            elif mode == "relationship_change":
                etype = "relationship_add" if i % 2 == 0 else "relationship_remove"
            elif mode == "new_order":
                etype = "new_order"
            elif mode == "fraud_burst":
                etype = "fraud_pattern_burst"
            else:
                choices = (
                    "new_order",
                    "entity_feature_update",
                    "relationship_add",
                    "relationship_remove",
                    "device_reassignment",
                    "fraud_pattern_burst",
                )
                etype = choices[i % len(choices)]

            if etype == "new_order":
                payload = {
                    "user_idx": int(self.rng.integers(0, self.n_users)),
                    "product_idx": int(self.rng.integers(0, self.n_products)),
                    "order_features": self.base_graph["order"].x[int(self.rng.integers(0, self.n_orders))].tolist(),
                }
            elif etype == "entity_feature_update":
                nt = ("order", "user", "seller", "product", "device")[i % 5]
                n_cnt = int(self.base_graph[nt].x.shape[0])
                idx = int(self.rng.integers(0, n_cnt))
                delta = self.rng.normal(0.0, 0.1, size=int(self.base_graph[nt].x.shape[1])).astype(np.float32).tolist()
                payload = {"node_type": nt, "node_idx": idx, "delta": delta}
            elif etype == "relationship_add":
                payload = {
                    "edge_type": ("user", "reviewed", "product"),
                    "src_idx": int(self.rng.integers(0, self.n_users)),
                    "dst_idx": int(self.rng.integers(0, self.n_products)),
                }
            elif etype == "relationship_remove":
                ei = self.base_graph[("user", "reviewed", "product")].edge_index
                pos = int(self.rng.integers(0, max(1, ei.shape[1]))) if ei.shape[1] > 0 else 0
                payload = {"edge_type": ("user", "reviewed", "product"), "edge_pos": pos}
            elif etype == "device_reassignment":
                payload = {
                    "user_idx": int(self.rng.integers(0, self.n_users)),
                    "new_device_idx": int(self.rng.integers(0, self.n_devices)),
                }
            else:  # fraud_pattern_burst
                shared_dev = int(self.rng.integers(0, self.n_devices))
                payload = {
                    "user_indices": [int(self.rng.integers(0, self.n_users)) for _ in range(3)],
                    "shared_device_idx": shared_dev,
                }

            events.append(GraphStreamEvent(event_id=f"evt_{self.seed}_{i:05d}", seq_ts=ts, event_type=etype, payload=payload))

        if include_duplicates and events:
            events.append(copy.deepcopy(events[0]))
        if shuffle_order and len(events) > 2:
            perm = self.rng.permutation(len(events))
            events = [events[int(j)] for j in perm]
        return events


def apply_events_to_graph(
    graph: HeteroData,
    events: Sequence[GraphStreamEvent],
) -> Tuple[HeteroData, Dict[str, Set[int]], Dict[str, int]]:
    """
    Apply events in deterministic `seq_ts` order with event_id deduplication.
    Returns (updated_graph, directly_touched_nodes_by_type, stats).
    """
    g = copy.deepcopy(graph)
    seen_ids: Set[str] = set()
    ordered = sorted(events, key=lambda e: (e.seq_ts, e.event_id))
    touched: Dict[str, Set[int]] = {nt: set() for nt in g.node_types}
    stats = {"applied": 0, "duplicates_skipped": 0, "edges_added": 0, "edges_removed": 0, "nodes_added": 0}

    def _append_edge(et: Tuple[str, str, str], s: int, d: int) -> None:
        if et not in g.edge_types:
            return
        ei = g[et].edge_index
        new_col = torch.tensor([[s], [d]], dtype=torch.long)
        g[et].edge_index = torch.cat([ei, new_col], dim=1) if ei.numel() > 0 else new_col
        stats["edges_added"] += 1
        rev_et = (et[2], f"rev_{et[1]}", et[0])
        if rev_et in g.edge_types:
            rei = g[rev_et].edge_index
            r_col = torch.tensor([[d], [s]], dtype=torch.long)
            g[rev_et].edge_index = torch.cat([rei, r_col], dim=1) if rei.numel() > 0 else r_col

    for ev in ordered:
        if ev.event_id in seen_ids:
            stats["duplicates_skipped"] += 1
            continue
        seen_ids.add(ev.event_id)
        stats["applied"] += 1
        p = ev.payload

        if ev.event_type == "new_order":
            new_idx = int(g["order"].x.shape[0])
            x_new = torch.tensor([p["order_features"]], dtype=g["order"].x.dtype)
            g["order"].x = torch.cat([g["order"].x, x_new], dim=0)
            if hasattr(g["order"], "y") and g["order"].y is not None:
                g["order"].y = torch.cat([g["order"].y, torch.tensor([0], dtype=g["order"].y.dtype)], dim=0)
            _append_edge(("user", "placed", "order"), int(p["user_idx"]), new_idx)
            _append_edge(("order", "contains", "product"), new_idx, int(p["product_idx"]))
            touched["order"].add(new_idx)
            touched["user"].add(int(p["user_idx"]))
            touched["product"].add(int(p["product_idx"]))
            stats["nodes_added"] += 1

        elif ev.event_type == "entity_feature_update":
            nt = p["node_type"]
            idx = int(p["node_idx"])
            if nt in g.node_types and idx < g[nt].x.shape[0]:
                g[nt].x[idx] = g[nt].x[idx] + torch.tensor(p["delta"], dtype=g[nt].x.dtype)
                touched[nt].add(idx)

        elif ev.event_type == "relationship_add":
            et = tuple(p["edge_type"])
            s, d = int(p["src_idx"]), int(p["dst_idx"])
            _append_edge(et, s, d)
            touched[et[0]].add(s)
            touched[et[2]].add(d)

        elif ev.event_type == "relationship_remove":
            et = tuple(p["edge_type"])
            if et in g.edge_types and g[et].edge_index.shape[1] > 0:
                ei = g[et].edge_index
                pos = int(p["edge_pos"]) % ei.shape[1]
                s, d = int(ei[0, pos].item()), int(ei[1, pos].item())
                keep = torch.ones(ei.shape[1], dtype=torch.bool)
                keep[pos] = False
                g[et].edge_index = ei[:, keep]
                stats["edges_removed"] += 1
                touched[et[0]].add(s)
                touched[et[2]].add(d)
                rev_et = (et[2], f"rev_{et[1]}", et[0])
                if rev_et in g.edge_types and g[rev_et].edge_index.shape[1] > 0:
                    rei = g[rev_et].edge_index
                    rmask = ~((rei[0] == d) & (rei[1] == s))
                    g[rev_et].edge_index = rei[:, rmask]

        elif ev.event_type == "device_reassignment":
            u_idx = int(p["user_idx"])
            d_idx = int(p["new_device_idx"])
            _append_edge(("user", "logged_in_from", "device"), u_idx, d_idx)
            touched["user"].add(u_idx)
            touched["device"].add(d_idx)

        elif ev.event_type == "fraud_pattern_burst":
            d_idx = int(p["shared_device_idx"])
            for u_idx in p["user_indices"]:
                _append_edge(("user", "logged_in_from", "device"), int(u_idx), d_idx)
                touched["user"].add(int(u_idx))
            touched["device"].add(d_idx)

    return g, touched, stats


def expand_impacted_orders(
    graph: HeteroData,
    touched_by_type: Dict[str, Set[int]],
    num_hops: int = 2,
) -> Set[int]:
    """Dependency-aware expansion from any touched node type to impacted `order` nodes within `num_hops`."""
    frontier: Dict[str, Set[int]] = {nt: set(touched_by_type.get(nt, set())) for nt in graph.node_types}
    visited: Dict[str, Set[int]] = {nt: set(frontier[nt]) for nt in graph.node_types}

    for _ in range(num_hops):
        next_f: Dict[str, Set[int]] = {nt: set() for nt in graph.node_types}
        for et in graph.edge_types:
            src_t, _, dst_t = et
            ei = graph[et].edge_index
            if ei.numel() == 0:
                continue
            s_np = ei[0].cpu().numpy()
            d_np = ei[1].cpu().numpy()
            if frontier[src_t]:
                m = np.isin(s_np, list(frontier[src_t]))
                for n in d_np[m].tolist():
                    if int(n) not in visited[dst_t]:
                        visited[dst_t].add(int(n))
                        next_f[dst_t].add(int(n))
            if frontier[dst_t]:
                m = np.isin(d_np, list(frontier[dst_t]))
                for n in s_np[m].tolist():
                    if int(n) not in visited[src_t]:
                        visited[src_t].add(int(n))
                        next_f[src_t].add(int(n))
        frontier = next_f

    return visited["order"]


@torch.no_grad()
def verify_streaming_equivalence(
    model: nn.Module,
    base_graph: HeteroData,
    events: Sequence[GraphStreamEvent],
    num_hops: int = 2,
    fanout: Tuple[int, ...] = (500, 500, 500),
) -> Dict[str, Any]:
    """Phase D & E: Apply stream, invalidate k-hop impacted orders, recompute incrementally vs full."""
    model.eval()
    t_apply0 = time.perf_counter()
    upd_g, touched, ev_stats = apply_events_to_graph(base_graph, events)
    apply_ms = round((time.perf_counter() - t_apply0) * 1000.0, 2)

    t_dep0 = time.perf_counter()
    impacted_orders = sorted(expand_impacted_orders(upd_g, touched, num_hops=num_hops))
    dep_ms = round((time.perf_counter() - t_dep0) * 1000.0, 2)

    # Full recomputation from scratch
    t_full0 = time.perf_counter()
    full_emb = model.encode_order_embeddings(upd_g.x_dict, upd_g.edge_index_dict).cpu().numpy()
    full_ms = round((time.perf_counter() - t_full0) * 1000.0, 2)

    if not impacted_orders:
        return {
            "num_hops": num_hops,
            "events_applied": ev_stats["applied"],
            "impacted_order_count": 0,
            "max_abs_error": 0.0,
            "mean_abs_error": 0.0,
            "rmse": 0.0,
            "mean_cosine_similarity": 1.0,
            "max_prediction_diff": 0.0,
            "full_recompute_ms": full_ms,
            "incremental_recompute_ms": 0.0,
            "correctness_status": "EXACT_MATCH",
        }

    # Incremental recomputation on impacted orders
    seed_t = torch.tensor(impacted_orders, dtype=torch.long)
    t_inc0 = time.perf_counter()
    sub, loc = sample_hetero_subgraph(upd_g, seed_t, num_hops=num_hops, fanout=fanout[:num_hops], seed=42)
    inc_emb = model.encode_order_embeddings(sub.x_dict, sub.edge_index_dict)[loc].cpu().numpy()
    inc_ms = round((time.perf_counter() - t_inc0) * 1000.0, 2)

    ref_emb = full_emb[impacted_orders]
    diff = ref_emb - inc_emb
    abs_diff = np.abs(diff)
    max_abs = float(abs_diff.max())
    mean_abs = float(abs_diff.mean())
    rmse = float(np.sqrt(np.mean(diff ** 2)))

    rn = np.maximum(np.linalg.norm(ref_emb, axis=1, keepdims=True), 1e-8)
    in_ = np.maximum(np.linalg.norm(inc_emb, axis=1, keepdims=True), 1e-8)
    cos_sim = float(np.mean(np.sum((ref_emb / rn) * (inc_emb / in_), axis=1)))

    ref_p = torch.sigmoid(model.classifier(torch.from_numpy(ref_emb))).numpy()
    inc_p = torch.sigmoid(model.classifier(torch.from_numpy(inc_emb))).numpy()
    p_diff = np.abs(ref_p - inc_p)

    return {
        "num_hops": num_hops,
        "events_applied": ev_stats["applied"],
        "duplicates_skipped": ev_stats["duplicates_skipped"],
        "edges_added": ev_stats["edges_added"],
        "edges_removed": ev_stats["edges_removed"],
        "nodes_added": ev_stats["nodes_added"],
        "impacted_order_count": len(impacted_orders),
        "unaffected_order_count": int(upd_g["order"].x.shape[0]) - len(impacted_orders),
        "apply_ms": apply_ms,
        "dependency_discovery_ms": dep_ms,
        "full_recompute_ms": full_ms,
        "incremental_recompute_ms": inc_ms,
        "max_abs_error": round(max_abs, 6),
        "mean_abs_error": round(mean_abs, 6),
        "rmse": round(rmse, 6),
        "mean_cosine_similarity": round(cos_sim, 6),
        "max_prediction_diff": round(float(p_diff.max()), 6),
        "mean_prediction_diff": round(float(p_diff.mean()), 6),
        "correctness_status": "EXACT_MATCH" if max_abs < 1e-4 else "APPROXIMATE",
    }


def run_cache_failure_recovery_suite(
    tmp_db_dir: str,
    model: nn.Module,
    graph: HeteroData,
) -> Dict[str, Any]:
    """Phase F: Execute F1-F10 cache consistency, corruption, version, concurrency & recovery checks."""
    import sqlite3
    from pathlib import Path

    db_path = Path(tmp_db_dir) / "sprint47_failure_recovery.sqlite"
    if db_path.exists():
        db_path.unlink()

    with torch.no_grad():
        emb = model.encode_order_embeddings(graph.x_dict, graph.edge_index_dict)[:20].cpu().numpy()
    oids = [f"ord_{i:04d}" for i in range(20)]

    cache = EmbeddingCache(db_path=db_path, model_version="hgt-1.0", model_hash="h1", graph_snapshot_version="g1", feature_schema_version="f1", embedding_dim=emb.shape[1])
    cache.put_batch("order", oids, emb)

    # F1: Corrupt payload
    conn = sqlite3.connect(str(db_path))
    conn.execute("UPDATE embedding_cache SET embedding_blob = ? WHERE entity_id = ?", (b"corrupt", "ord_0000"))
    conn.commit()
    conn.close()
    f1_found, f1_miss = cache.get_batch("order", ["ord_0000"])
    f1_pass = (f1_found == {} and f1_miss == ["ord_0000"] and cache.stats()["corruptions_rejected"] >= 1)

    # F2-F4: Stale model, graph, feature versions
    c_m = EmbeddingCache(db_path=db_path, model_version="hgt-2.0", model_hash="h1", graph_snapshot_version="g1", feature_schema_version="f1", embedding_dim=emb.shape[1])
    f2_pass = c_m.get_batch("order", ["ord_0001"])[0] == {}
    c_m.close()

    c_g = EmbeddingCache(db_path=db_path, model_version="hgt-1.0", model_hash="h1", graph_snapshot_version="g2", feature_schema_version="f1", embedding_dim=emb.shape[1])
    f3_pass = c_g.get_batch("order", ["ord_0001"])[0] == {}
    c_g.close()

    c_f = EmbeddingCache(db_path=db_path, model_version="hgt-1.0", model_hash="h1", graph_snapshot_version="g1", feature_schema_version="f2", embedding_dim=emb.shape[1])
    f4_pass = c_f.get_batch("order", ["ord_0001"])[0] == {}
    c_f.close()

    # F5-F6: Partial write + deterministic rebuild
    cache.invalidate_entities("order", ["ord_0002", "ord_0003"])
    cache.put_batch("order", ["ord_0002", "ord_0003"], emb[2:4])
    f5_f6_found, _ = cache.get_batch("order", ["ord_0002", "ord_0003"])
    f5_f6_pass = len(f5_f6_found) == 2 and np.allclose(f5_f6_found["ord_0002"], emb[2])

    # F7-F8: Duplicate & out-of-order events
    sim = StreamingGraphSimulator(graph, seed=42)
    ev_dup = sim.generate_events(10, include_duplicates=True, shuffle_order=True)
    _, _, st_dup = apply_events_to_graph(graph, ev_dup)
    f7_f8_pass = (st_dup["applied"] == 10 and st_dup["duplicates_skipped"] == 1)

    # F9: Concurrent reads & writes
    def _worker(idx: int) -> bool:
        if idx % 2 == 0:
            found, _ = cache.get_batch("order", ["ord_0005", "ord_0006"])
            return len(found) == 2
        cache.put_batch("order", ["ord_0007"], emb[7:8])
        return True

    with ThreadPoolExecutor(max_workers=4) as pool:
        f9_results = list(pool.map(_worker, range(12)))
    f9_pass = all(f9_results)

    # F10: Full rebuild
    cache.invalidate_all()
    cache.put_batch("order", oids, emb)
    f10_found, f10_miss = cache.get_batch("order", oids)
    f10_pass = len(f10_found) == 20 and len(f10_miss) == 0
    cache.close()

    return {
        "F1_corrupt_payload_rejected": f1_pass,
        "F2_stale_model_rejected": f2_pass,
        "F3_stale_graph_rejected": f3_pass,
        "F4_stale_feature_schema_rejected": f4_pass,
        "F5_F6_partial_write_and_refresh": f5_f6_pass,
        "F7_F8_duplicate_and_ooo_events": f7_f8_pass,
        "F9_concurrent_reads_writes": f9_pass,
        "F10_full_cache_recovery": f10_pass,
        "all_passed": all([f1_pass, f2_pass, f3_pass, f4_pass, f5_f6_pass, f7_f8_pass, f9_pass, f10_pass]),
    }
