"""
SHOPIVO Sprint 46 — Research-Only Precomputed Embedding Cache & Incremental Graph Updater.

Implements:
- `EmbeddingCache`: SQLite-backed (or `:memory:`) research cache with deterministic
  non-target cache keys, SHA-256 payload integrity verification, version/schema
  mismatch detection, corruption rejection, and explicit invalidation.
- `compute_khop_impacted_nodes`: Exact forward + reverse k-hop dependency radius
  expansion for changed entities/edges.
- `incremental_recompute_affected`: Recomputes only affected neighborhoods and
  compares numerical equivalence against full-graph recomputation.
"""

from __future__ import annotations

import hashlib
import json
import sqlite3
import threading
import time
from pathlib import Path
from typing import Any, Dict, Iterable, List, Optional, Sequence, Set, Tuple

import numpy as np
import torch
import torch.nn as nn
from torch_geometric.data import HeteroData

from src.training.sprint43_experiments import sample_hetero_subgraph


def build_cache_key(
    entity_type: str,
    entity_id: str,
    model_version: str,
    model_hash: str,
    graph_snapshot_version: str,
    feature_schema_version: str,
    embedding_dim: int,
    cutoff_ts: str,
) -> str:
    """Construct deterministic cache key with zero target/fraud-label fields."""
    raw = json.dumps(
        {
            "entity_type": entity_type,
            "entity_id": entity_id,
            "model_version": model_version,
            "model_hash": model_hash,
            "graph_snapshot_version": graph_snapshot_version,
            "feature_schema_version": feature_schema_version,
            "embedding_dim": int(embedding_dim),
            "cutoff_ts": cutoff_ts,
        },
        sort_keys=True,
    )
    return hashlib.sha256(raw.encode("utf-8")).hexdigest()


def _payload_hash(cache_key: str, vec_bytes: bytes) -> str:
    h = hashlib.sha256()
    h.update(cache_key.encode("utf-8"))
    h.update(vec_bytes)
    return h.hexdigest()


class EmbeddingCache:
    """Isolated SQLite research embedding cache with SHA-256 integrity checks."""

    def __init__(
        self,
        db_path: str | Path = ":memory:",
        model_version: str = "hgt-1.0",
        model_hash: str = "unknown",
        graph_snapshot_version: str = "hin-1.1.0",
        feature_schema_version: str = "order-feat-v1",
        embedding_dim: int = 48,
        cutoff_ts: str = "none",
    ) -> None:
        self.db_path = str(db_path)
        if self.db_path != ":memory:":
            Path(self.db_path).parent.mkdir(parents=True, exist_ok=True)
        self._lock = threading.RLock()
        self.conn = sqlite3.connect(self.db_path, check_same_thread=False, timeout=30.0)
        if self.db_path != ":memory:":
            self.conn.execute("PRAGMA journal_mode=WAL")
        self.model_version = model_version
        self.model_hash = model_hash
        self.graph_snapshot_version = graph_snapshot_version
        self.feature_schema_version = feature_schema_version
        self.embedding_dim = int(embedding_dim)
        self.cutoff_ts = cutoff_ts

        self.hits = 0
        self.misses = 0
        self.invalidations = 0
        self.corruptions = 0

        self.conn.execute(
            """
            CREATE TABLE IF NOT EXISTS embedding_cache (
                cache_key TEXT PRIMARY KEY,
                entity_type TEXT NOT NULL,
                entity_id TEXT NOT NULL,
                model_version TEXT NOT NULL,
                model_hash TEXT NOT NULL,
                graph_snapshot_version TEXT NOT NULL,
                feature_schema_version TEXT NOT NULL,
                embedding_dim INTEGER NOT NULL,
                cutoff_ts TEXT NOT NULL,
                embedding_blob BLOB NOT NULL,
                payload_sha256 TEXT NOT NULL,
                updated_at REAL NOT NULL
            )
            """
        )
        self.conn.commit()

    def _make_key(self, entity_type: str, entity_id: str) -> str:
        return build_cache_key(
            entity_type=entity_type,
            entity_id=entity_id,
            model_version=self.model_version,
            model_hash=self.model_hash,
            graph_snapshot_version=self.graph_snapshot_version,
            feature_schema_version=self.feature_schema_version,
            embedding_dim=self.embedding_dim,
            cutoff_ts=self.cutoff_ts,
        )

    def put_batch(
        self,
        entity_type: str,
        entity_ids: Sequence[str],
        embeddings: np.ndarray,
    ) -> int:
        """Upsert a batch of entity embeddings with SHA-256 payload hashes."""
        emb_arr = np.asarray(embeddings, dtype=np.float32)
        if len(entity_ids) != len(emb_arr):
            raise ValueError("entity_ids and embeddings length mismatch.")
        now = time.time()
        rows = []
        for eid, vec in zip(entity_ids, emb_arr):
            ck = self._make_key(entity_type, str(eid))
            blob = vec.tobytes()
            ph = _payload_hash(ck, blob)
            rows.append((
                ck, entity_type, str(eid), self.model_version, self.model_hash,
                self.graph_snapshot_version, self.feature_schema_version,
                self.embedding_dim, self.cutoff_ts, blob, ph, now,
            ))
        with self._lock:
            with self.conn:
                self.conn.executemany(
                    """
                    INSERT OR REPLACE INTO embedding_cache (
                        cache_key, entity_type, entity_id, model_version, model_hash,
                        graph_snapshot_version, feature_schema_version, embedding_dim,
                        cutoff_ts, embedding_blob, payload_sha256, updated_at
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    rows,
                )
        return len(rows)

    def get_batch(
        self,
        entity_type: str,
        entity_ids: Sequence[str],
    ) -> Tuple[Dict[str, np.ndarray], List[str]]:
        """Retrieve cached embeddings, validating version/hash and rejecting corrupted rows."""
        found: Dict[str, np.ndarray] = {}
        missing: List[str] = []
        keys = [self._make_key(entity_type, str(eid)) for eid in entity_ids]
        if not keys:
            return found, missing

        with self._lock:
            placeholders = ",".join("?" for _ in keys)
            cur = self.conn.execute(
                f"""
                SELECT cache_key, entity_id, model_version, model_hash,
                       graph_snapshot_version, feature_schema_version,
                       embedding_dim, embedding_blob, payload_sha256
                FROM embedding_cache
                WHERE cache_key IN ({placeholders})
                """,
                keys,
            )
            by_key = {row[0]: row for row in cur.fetchall()}

            for eid, ck in zip(entity_ids, keys):
                eid_s = str(eid)
                row = by_key.get(ck)
                if row is None:
                    self.misses += 1
                    missing.append(eid_s)
                    continue
                _, _, mv, mh, gv, fv, dim, blob, expected_sha = row
                if (
                    mv != self.model_version
                    or mh != self.model_hash
                    or gv != self.graph_snapshot_version
                    or fv != self.feature_schema_version
                    or int(dim) != self.embedding_dim
                ):
                    self.invalidations += 1
                    missing.append(eid_s)
                    continue
                if _payload_hash(ck, blob) != expected_sha or len(blob) != self.embedding_dim * 4:
                    self.corruptions += 1
                    with self.conn:
                        self.conn.execute("DELETE FROM embedding_cache WHERE cache_key = ?", (ck,))
                    missing.append(eid_s)
                    continue
                vec = np.frombuffer(blob, dtype=np.float32).copy()
                if not np.isfinite(vec).all():
                    self.corruptions += 1
                    missing.append(eid_s)
                    continue
                self.hits += 1
                found[eid_s] = vec

        return found, missing

    def invalidate_entities(self, entity_type: str, entity_ids: Iterable[str]) -> int:
        keys = [(self._make_key(entity_type, str(eid)),) for eid in entity_ids]
        if not keys:
            return 0
        with self._lock:
            with self.conn:
                self.conn.executemany("DELETE FROM embedding_cache WHERE cache_key = ?", keys)
            self.invalidations += len(keys)
        return len(keys)

    def invalidate_all(self) -> None:
        with self._lock:
            cur = self.conn.execute("SELECT COUNT(*) FROM embedding_cache")
            cnt = int(cur.fetchone()[0])
            with self.conn:
                self.conn.execute("DELETE FROM embedding_cache")
            self.invalidations += cnt

    def stats(self) -> Dict[str, Any]:
        with self._lock:
            total = self.hits + self.misses
            return {
                "hits": self.hits,
                "misses": self.misses,
                "hit_rate": round(self.hits / max(1, total), 4),
                "miss_rate": round(self.misses / max(1, total), 4),
                "invalidations": self.invalidations,
                "corruptions_rejected": self.corruptions,
            }

    def close(self) -> None:
        with self._lock:
            self.conn.close()


def compute_khop_impacted_nodes(
    graph: HeteroData,
    changed_order_indices: Sequence[int],
    num_hops: int = 2,
) -> Set[int]:
    """
    Identify all `order` node indices within `num_hops` (traversing forward & reverse
    edges) of `changed_order_indices`.
    """
    frontier: Dict[str, Set[int]] = {nt: set() for nt in graph.node_types}
    frontier["order"].update(int(i) for i in changed_order_indices)
    visited: Dict[str, Set[int]] = {nt: set(frontier[nt]) for nt in graph.node_types}

    for _ in range(num_hops):
        next_frontier: Dict[str, Set[int]] = {nt: set() for nt in graph.node_types}
        for et in graph.edge_types:
            src_t, _, dst_t = et
            ei = graph[et].edge_index
            if ei.numel() == 0:
                continue
            src_np = ei[0].cpu().numpy()
            dst_np = ei[1].cpu().numpy()
            if frontier[src_t]:
                mask = np.isin(src_np, list(frontier[src_t]))
                for n in dst_np[mask].tolist():
                    if int(n) not in visited[dst_t]:
                        visited[dst_t].add(int(n))
                        next_frontier[dst_t].add(int(n))
            if frontier[dst_t]:
                mask = np.isin(dst_np, list(frontier[dst_t]))
                for n in src_np[mask].tolist():
                    if int(n) not in visited[src_t]:
                        visited[src_t].add(int(n))
                        next_frontier[src_t].add(int(n))
        frontier = next_frontier

    return visited["order"]


@torch.no_grad()
def incremental_recompute_and_compare(
    model: nn.Module,
    graph: HeteroData,
    order_id_map: Dict[str, int],
    changed_order_indices: Sequence[int],
    num_hops: int = 2,
    fanout: Tuple[int, ...] = (500, 500),
) -> Dict[str, Any]:
    """
    Recompute embeddings for `changed_order_indices` using a `num_hops` subgraph
    and compare against full-graph recomputation on the exact same graph state.
    """
    model.eval()
    t_full0 = time.perf_counter()
    full_emb = model.encode_order_embeddings(graph.x_dict, graph.edge_index_dict).cpu().numpy()
    full_ms = round((time.perf_counter() - t_full0) * 1000.0, 2)

    seed_t = torch.tensor(list(changed_order_indices), dtype=torch.long)
    t_inc0 = time.perf_counter()
    sub, local_idx = sample_hetero_subgraph(graph, seed_t, num_hops=num_hops, fanout=fanout, seed=42)
    inc_emb = model.encode_order_embeddings(sub.x_dict, sub.edge_index_dict)[local_idx].cpu().numpy()
    inc_ms = round((time.perf_counter() - t_inc0) * 1000.0, 2)

    ref_emb = full_emb[list(changed_order_indices)]
    abs_diff = np.abs(ref_emb - inc_emb)
    max_abs = float(abs_diff.max()) if abs_diff.size else 0.0
    mean_abs = float(abs_diff.mean()) if abs_diff.size else 0.0
    rel_err = float(np.linalg.norm(ref_emb - inc_emb) / max(1e-8, np.linalg.norm(ref_emb)))

    # Cosine similarity per row
    r_n = np.maximum(np.linalg.norm(ref_emb, axis=1, keepdims=True), 1e-8)
    i_n = np.maximum(np.linalg.norm(inc_emb, axis=1, keepdims=True), 1e-8)
    cos_sim = float(np.mean(np.sum((ref_emb / r_n) * (inc_emb / i_n), axis=1)))

    # Prediction difference
    ref_prob = torch.sigmoid(model.classifier(torch.from_numpy(ref_emb))).numpy()
    inc_prob = torch.sigmoid(model.classifier(torch.from_numpy(inc_emb))).numpy()
    max_pred_diff = float(np.abs(ref_prob - inc_prob).max()) if ref_prob.size else 0.0

    impacted_orders = compute_khop_impacted_nodes(graph, changed_order_indices, num_hops=num_hops)

    return {
        "num_hops": num_hops,
        "changed_count": len(changed_order_indices),
        "impacted_order_count": len(impacted_orders),
        "subgraph_order_count": int(sub["order"].x.shape[0]),
        "full_recompute_ms": full_ms,
        "incremental_recompute_ms": inc_ms,
        "max_abs_error": round(max_abs, 6),
        "mean_abs_error": round(mean_abs, 6),
        "relative_error": round(rel_err, 6),
        "mean_cosine_similarity": round(cos_sim, 6),
        "max_prediction_diff": round(max_pred_diff, 6),
    }
