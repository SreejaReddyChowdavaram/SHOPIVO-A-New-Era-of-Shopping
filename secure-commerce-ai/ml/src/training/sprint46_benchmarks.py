"""
SHOPIVO Sprint 46 — Embedding Cache, Incremental Graph Inference & Stratified Cold-Start Runner.

Stores all machine-readable outputs (JSON, CSV) under `ml/reports/graph_experiments/sprint46/`.
Creates zero Sprint 46 Markdown files.
"""

from __future__ import annotations

import csv
import json
import os
import platform
import time
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Sequence

import lightgbm as lgb
import numpy as np
import psutil
import torch
import torch_geometric

from src.graph.hin_builder import build_hin_graph, load_hin_tables
from src.models.graph.embedding_cache import (
    EmbeddingCache,
    incremental_recompute_and_compare,
)
from src.models.graph.graph_embeddings import _model_state_hash
from src.models.graph.graph_model_utils import extract_order_split_mask, get_input_dims
from src.models.graph.hgt_fraud_model import HGTFraudClassifier
from src.training.sprint43_experiments import sample_hetero_subgraph
from src.training.sprint46_stratified_cold_start import (
    audit_sprint45_sorted_id_artifact,
    run_stratified_cold_start_suite,
)

ML_ROOT = Path(__file__).resolve().parents[2]


def run_cache_and_incremental_benchmark(
    dataset_dir: str | Path,
    cache_db_path: str | Path = ":memory:",
    batch_sizes: Sequence[int] = (1, 8, 32, 64, 128),
    repeats: int = 25,
    seed: int = 42,
) -> Dict[str, Any]:
    """Objective G & H: Benchmark no_cache, cached, cache+fusion, incremental, and full recompute."""
    tables = load_hin_tables(dataset_dir)
    test_g, test_maps = build_hin_graph(tables, cutoff_ts=None)
    in_dims = get_input_dims(test_g)

    hgt = HGTFraudClassifier(test_g.metadata(), in_dims, hidden_channels=48, num_heads=2, num_layers=2, dropout=0.25).eval()
    with torch.no_grad():
        _ = hgt(test_g.x_dict, test_g.edge_index_dict)
    m_hash = _model_state_hash(hgt)

    test_mask = extract_order_split_mask(test_g, "test")
    test_idx = torch.where(test_mask)[0]
    inv_order = {v: k for k, v in test_maps["order"].items()}
    test_oids = [inv_order[int(i)] for i in test_idx.tolist()]

    X_tab = test_g["order"].x[test_mask].cpu().numpy()
    y_tab = test_g["order"].y[test_mask].cpu().numpy()
    n_fit = min(200, len(X_tab))
    clf_fus = lgb.LGBMClassifier(n_estimators=100, learning_rate=0.05, num_leaves=15, random_state=seed, verbose=-1)
    clf_fus.fit(np.hstack([X_tab[:n_fit], np.zeros((n_fit, 48), dtype=np.float32)]), y_tab[:n_fit])

    # Prepopulate cache with all test order embeddings
    with torch.no_grad():
        all_emb = hgt.encode_order_embeddings(test_g.x_dict, test_g.edge_index_dict).cpu().numpy()
    cache = EmbeddingCache(db_path=cache_db_path, model_version="hgt-1.0", model_hash=m_hash, embedding_dim=48)
    cache.put_batch("order", test_oids, all_emb[test_idx.tolist()])

    # Incremental correctness comparison (k=1 vs k=2 vs full recompute) on 8 changed orders
    changed_sample = test_idx[:8].tolist()
    inc_k1 = incremental_recompute_and_compare(hgt, test_g, test_maps["order"], changed_sample, num_hops=1, fanout=(500, 500))
    inc_k2 = incremental_recompute_and_compare(hgt, test_g, test_maps["order"], changed_sample, num_hops=2, fanout=(500, 500))

    rows: List[Dict[str, Any]] = []
    for bs in batch_sizes:
        t_nocache, t_cache_only, t_cache_fus, t_inc = [], [], [], []
        for rep in range(repeats):
            start = (rep * bs) % max(1, len(test_idx) - bs)
            b_idx = test_idx[start : start + bs]
            b_oids = [inv_order[int(i)] for i in b_idx.tolist()]
            b_tab = test_g["order"].x[b_idx].cpu().numpy()

            # 1. No cache (subgraph sample + HGT + LGB)
            t0 = time.perf_counter()
            sub, loc = sample_hetero_subgraph(test_g, b_idx, num_hops=2, fanout=(15, 10), seed=seed + rep)
            with torch.no_grad():
                emb_nc = hgt.encode_order_embeddings(sub.x_dict, sub.edge_index_dict)[loc].cpu().numpy()
            _ = clf_fus.predict_proba(np.hstack([b_tab, emb_nc]))[:, 1]
            t_nocache.append((time.perf_counter() - t0) * 1000.0)

            # 2. Cached embeddings lookup only
            t1 = time.perf_counter()
            found, _ = cache.get_batch("order", b_oids)
            emb_c = np.vstack([found[o] for o in b_oids])
            t_cache_only.append((time.perf_counter() - t1) * 1000.0)

            # 3. Cache lookup + fusion
            t2 = time.perf_counter()
            found2, _ = cache.get_batch("order", b_oids)
            emb_c2 = np.vstack([found2[o] for o in b_oids])
            _ = clf_fus.predict_proba(np.hstack([b_tab, emb_c2]))[:, 1]
            t_cache_fus.append((time.perf_counter() - t2) * 1000.0)

            # 4. Incremental 2-hop recompute + cache update + fusion
            t3 = time.perf_counter()
            sub_i, loc_i = sample_hetero_subgraph(test_g, b_idx, num_hops=2, fanout=(15, 10), seed=seed + rep)
            with torch.no_grad():
                emb_i = hgt.encode_order_embeddings(sub_i.x_dict, sub_i.edge_index_dict)[loc_i].cpu().numpy()
            cache.put_batch("order", b_oids, emb_i)
            _ = clf_fus.predict_proba(np.hstack([b_tab, emb_i]))[:, 1]
            t_inc.append((time.perf_counter() - t3) * 1000.0)

        def _stats(arr: List[float], mode: str) -> Dict[str, Any]:
            med = float(np.median(arr))
            return {
                "batch_size": bs,
                "mode": mode,
                "repeats": repeats,
                "median_ms": round(med, 3),
                "p95_ms": round(float(np.percentile(arr, 95)), 3),
                "p99_ms": round(float(np.percentile(arr, 99)), 3),
                "throughput_orders_per_sec": round(bs / max(1e-6, med / 1000.0), 1),
            }

        rows.extend([
            _stats(t_nocache, "no_cache"),
            _stats(t_cache_only, "cached_embeddings"),
            _stats(t_cache_fus, "cache_lookup_plus_fusion"),
            _stats(t_inc, "incremental_recompute_and_update"),
        ])

    # 5. Full recompute baseline (single pass over entire graph + cache write)
    t_full0 = time.perf_counter()
    with torch.no_grad():
        emb_full = hgt.encode_order_embeddings(test_g.x_dict, test_g.edge_index_dict).cpu().numpy()
    cache.put_batch("order", test_oids, emb_full[test_idx.tolist()])
    _ = clf_fus.predict_proba(np.hstack([X_tab, emb_full[test_idx.tolist()]]))[:, 1]
    full_ms = round((time.perf_counter() - t_full0) * 1000.0, 2)

    cache_stats = cache.stats()
    cache.close()

    return {
        "incremental_correctness": {"k1_1hop": inc_k1, "k2_2hop": inc_k2},
        "full_recompute_all_test_ms": full_ms,
        "cache_stats": cache_stats,
        "batch_benchmarks": rows,
        "rss_memory_mb": round(psutil.Process(os.getpid()).memory_info().rss / (1024 * 1024), 2),
    }


def run_sprint46_pipeline(
    small_dataset_dir: str | Path = ML_ROOT / "data" / "synthetic_hin" / "sprint43_small",
    large_dataset_dir: str | Path = ML_ROOT / "data" / "synthetic_hin" / "sprint45_large_30k",
    output_root: str | Path = ML_ROOT / "reports" / "graph_experiments" / "sprint46",
    seeds: Sequence[int] = (42, 123, 2026),
) -> Dict[str, Any]:
    """Execute Sprint 46 pipeline and write JSON/CSV artifacts under unique experiment dir."""
    exp_id = f"sprint46_{datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ')}"
    out_root = Path(output_root)
    exp_dir = out_root / exp_id
    exp_dir.mkdir(parents=True, exist_ok=True)

    small_dir = Path(small_dataset_dir)
    small_meta = json.loads((small_dir / "metadata" / "dataset_metadata.json").read_text(encoding="utf-8"))
    small_hash = small_meta["dataset_hash"]

    # Objective A: Audit Sprint 45 sorted-ID artifact
    s45_audit = audit_sprint45_sorted_id_artifact(small_dir)

    # Objective B, C, D, E: Stratified Cold-Start Matrix (S1-S8, 3 seeds) + 6 Fallbacks
    cold_start_suite = run_stratified_cold_start_suite(small_dir, small_hash, seeds=seeds)

    # Objective F, G, H: Embedding Cache & Incremental Graph Performance on 30k dataset
    cache_bench = run_cache_and_incremental_benchmark(
        large_dataset_dir,
        cache_db_path=exp_dir / "sprint46_embedding_cache.sqlite",
        batch_sizes=(1, 8, 32, 64, 128),
        repeats=25,
        seed=seeds[0],
    )

    # Save batch latency CSV
    csv_path = exp_dir / "cache_latency_benchmark.csv"
    with csv_path.open("w", newline="", encoding="utf-8") as f:
        writer = csv.DictWriter(f, fieldnames=list(cache_bench["batch_benchmarks"][0].keys()))
        writer.writeheader()
        writer.writerows(cache_bench["batch_benchmarks"])

    summary = {
        "experiment_id": exp_id,
        "timestamp": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "environment": {
            "python_version": platform.python_version(),
            "torch_version": torch.__version__,
            "torch_geometric_version": torch_geometric.__version__,
            "cuda_available": torch.cuda.is_available(),
            "os": platform.platform(),
            "cpu_count": os.cpu_count(),
        },
        "sprint45_sorted_id_audit": s45_audit,
        "stratified_cold_start": cold_start_suite,
        "cache_and_incremental_benchmark": cache_bench,
        "limitations": [
            "Stratified cold-start evaluation ran on sprint43_small (3,000 orders); cache/latency benchmark ran on sprint45_large_30k (30,000 orders).",
            "A 2-layer HGT/GraphSAGE requires a 2-hop dependency radius for exact incremental equivalence; 1-hop updates exhibit boundary approximation error.",
            "All datasets are synthetic; ml_scoring_enabled=false and rule-based engine remains authoritative.",
        ],
        "next_sprint_recommendations": [
            "Evaluate incremental cache invalidation under streaming edge arrival on medium/large graphs.",
            "Investigate inductive cold-start feature encoders (e.g. merchant/product-only subgraphs) for 50% unseen-user isolation.",
        ],
        "safety_state": {
            "ml_scoring_enabled": False,
            "shadow_scoring_enabled": False,
            "canary_scoring_enabled": False,
            "hybrid_production_scoring_enabled": False,
            "rule_based_engine_authoritative": True,
            "live_payments_enabled": False,
        },
    }

    (exp_dir / "sprint46_summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    (out_root / "sprint46_latest_summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    return summary


if __name__ == "__main__":
    res = run_sprint46_pipeline()
    print(json.dumps({
        "experiment_id": res["experiment_id"],
        "s45_tail25_fraud_share": res["sprint45_sorted_id_audit"]["sorted_tail_25pct_fraud_share"],
        "s3_user_25pct_status": res["stratified_cold_start"]["scenarios"]["S3_user_25pct"]["status"],
        "inc_k1_max_err": res["cache_and_incremental_benchmark"]["incremental_correctness"]["k1_1hop"]["max_abs_error"],
        "inc_k2_max_err": res["cache_and_incremental_benchmark"]["incremental_correctness"]["k2_2hop"]["max_abs_error"],
        "cache_hit_rate": res["cache_and_incremental_benchmark"]["cache_stats"]["hit_rate"],
    }, indent=2))
