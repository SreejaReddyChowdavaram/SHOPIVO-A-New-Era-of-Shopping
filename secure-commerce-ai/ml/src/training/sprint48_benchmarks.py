"""
SHOPIVO Sprint 48 — Adaptive Recomputation, Cache Strategy & Robustness Benchmark Runner.

Stores all machine-readable artifacts (JSON, CSV, SQLite) under:
`ml/reports/graph_experiments/sprint48/`.
Creates zero Sprint 48 Markdown files.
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

from src.evaluation.graph_robustness_sprint48 import (
    run_12_robustness_scenarios,
    run_fraud_ring_generalization,
)
from src.graph.hin_builder import build_hin_graph, load_hin_tables
from src.graph.streaming_graph_simulator import StreamingGraphSimulator, apply_events_to_graph, expand_impacted_orders
from src.models.graph.adaptive_recompute import (
    AdaptiveRecomputeSelector,
    evaluate_thresholds_and_policies,
    measure_workload_strategies,
)
from src.models.graph.embedding_cache import EmbeddingCache
from src.models.graph.graph_embeddings import _model_state_hash
from src.models.graph.graph_model_utils import extract_order_split_mask, get_input_dims
from src.models.graph.hgt_fraud_model import HGTFraudClassifier
from src.training.sprint43_experiments import sample_hetero_subgraph

ML_ROOT = Path(__file__).resolve().parents[2]


def audit_sprint47_implementation() -> Dict[str, Any]:
    """Phase A: Audit Sprint 47 streaming, cache invalidation, and inductive cold-start artifacts."""
    s47_latest = ML_ROOT / "reports" / "graph_experiments" / "sprint47" / "sprint47_latest_summary.json"
    exists = s47_latest.exists()
    data = json.loads(s47_latest.read_text(encoding="utf-8")) if exists else {}
    seq = data.get("streaming_equivalence", {})
    return {
        "status": "VERIFIED" if exists and data.get("cache_failure_recovery", {}).get("all_passed") else "PARTIAL",
        "sprint47_summary_present": exists,
        "k1_max_abs_error": seq.get("burst_10_k1", {}).get("max_abs_error"),
        "k2_max_abs_error": seq.get("burst_10_k2", {}).get("max_abs_error"),
        "k3_max_abs_error": seq.get("burst_10_k3", {}).get("max_abs_error"),
        "f1_f10_all_passed": data.get("cache_failure_recovery", {}).get("all_passed"),
        "merchant_status": data.get("inductive_cold_start", {}).get("merchant_cold_start", {}).get("status"),
        "product_status": data.get("inductive_cold_start", {}).get("product_cold_start", {}).get("status"),
        "combined_status": data.get("inductive_cold_start", {}).get("combined_cold_start", {}).get("status"),
    }


def run_adaptive_cache_performance_benchmark(
    model: HGTFraudClassifier,
    base_graph: Any,
    order_id_map: Dict[str, int],
    cache_db_path: Path,
    batch_sizes: Sequence[int] = (1, 8, 32, 64, 128),
    repeats: int = 20,
    seed: int = 42,
) -> List[Dict[str, Any]]:
    """Phase K: Benchmark batch latencies across 8 cache/graph regimes with adaptive selector."""
    test_mask = extract_order_split_mask(base_graph, "test")
    test_idx = torch.where(test_mask)[0]
    inv_order = {v: k for k, v in order_id_map.items()}
    test_oids = [inv_order[int(i)] for i in test_idx.tolist()]

    X_tab = base_graph["order"].x[test_mask].cpu().numpy()
    y_tab = base_graph["order"].y[test_mask].cpu().numpy()
    n_fit = min(200, len(X_tab))
    clf_fus = lgb.LGBMClassifier(n_estimators=100, learning_rate=0.05, num_leaves=15, random_state=seed, verbose=-1)
    clf_fus.fit(np.hstack([X_tab[:n_fit], np.zeros((n_fit, 48), dtype=np.float32)]), y_tab[:n_fit])

    m_hash = _model_state_hash(model)
    with torch.no_grad():
        all_emb = model.encode_order_embeddings(base_graph.x_dict, base_graph.edge_index_dict).cpu().numpy()

    if cache_db_path.exists():
        cache_db_path.unlink()
    cache = EmbeddingCache(db_path=cache_db_path, model_version="hgt-1.0", model_hash=m_hash, embedding_dim=48)
    cache.put_batch("order", test_oids, all_emb[test_idx.tolist()])

    regimes = [
        ("stable_graph", 0.0, False),
        ("low_invalidation_5pct", 0.05, False),
        ("medium_invalidation_20pct", 0.20, False),
        ("high_invalidation_50pct", 0.50, False),
        ("cache_miss_100pct", 1.00, False),
        ("cache_recovery", 1.00, True),
    ]
    rows: List[Dict[str, Any]] = []
    for rname, inv_r, do_rebuild in regimes:
        for bs in batch_sizes:
            e2e_list = []
            hits, reqs = 0, 0
            for rep in range(repeats):
                start = (rep * bs) % max(1, len(test_idx) - bs)
                b_idx = test_idx[start : start + bs]
                b_oids = [inv_order[int(i)] for i in b_idx.tolist()]
                b_tab = base_graph["order"].x[b_idx].cpu().numpy()

                t0 = time.perf_counter()
                n_inv = int(round(bs * inv_r))
                if n_inv > 0:
                    cache.invalidate_entities("order", b_oids[:n_inv])
                found, missing = cache.get_batch("order", b_oids)
                hits += len(found)
                reqs += len(b_oids)

                if missing:
                    if do_rebuild:
                        with torch.no_grad():
                            re_emb = model.encode_order_embeddings(base_graph.x_dict, base_graph.edge_index_dict)[b_idx].cpu().numpy()
                        cache.put_batch("order", b_oids, re_emb)
                        for o, v in zip(b_oids, re_emb):
                            found[o] = v
                    else:
                        m_idx = torch.tensor([order_id_map[o] for o in missing], dtype=torch.long)
                        sub, loc = sample_hetero_subgraph(base_graph, m_idx, num_hops=2, fanout=(15, 10), seed=seed + rep)
                        with torch.no_grad():
                            new_emb = model.encode_order_embeddings(sub.x_dict, sub.edge_index_dict)[loc].cpu().numpy()
                        cache.put_batch("order", missing, new_emb)
                        for o, v in zip(missing, new_emb):
                            found[o] = v

                emb_m = np.vstack([found[o] for o in b_oids])
                _ = clf_fus.predict_proba(np.hstack([b_tab, emb_m]))[:, 1]
                e2e_list.append((time.perf_counter() - t0) * 1000.0)

            med = float(np.median(e2e_list))
            rows.append({
                "regime": rname,
                "batch_size": bs,
                "repeats": repeats,
                "hit_rate": round(hits / max(1, reqs), 4),
                "e2e_median_ms": round(med, 3),
                "e2e_p95_ms": round(float(np.percentile(e2e_list, 95)), 3),
                "e2e_p99_ms": round(float(np.percentile(e2e_list, 99)), 3),
                "throughput_orders_per_sec": round(bs / max(1e-6, med / 1000.0), 1),
            })
    cache.close()
    return rows


def run_sprint48_pipeline(
    small_dataset_dir: str | Path = ML_ROOT / "data" / "synthetic_hin" / "sprint43_small",
    large_dataset_dir: str | Path = ML_ROOT / "data" / "synthetic_hin" / "sprint45_large_30k",
    output_root: str | Path = ML_ROOT / "reports" / "graph_experiments" / "sprint48",
    seeds: Sequence[int] = (42, 123, 2026),
) -> Dict[str, Any]:
    """Execute full Sprint 48 adaptive recompute, robustness, ring generalization & cache suite."""
    exp_id = f"sprint48_{datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ')}"
    out_root = Path(output_root)
    exp_dir = out_root / exp_id
    exp_dir.mkdir(parents=True, exist_ok=True)

    # Phase A: Audit Sprint 47
    s47_audit = audit_sprint47_implementation()
    (exp_dir / "sprint47_audit.json").write_text(json.dumps(s47_audit, indent=2), encoding="utf-8")

    small_dir = Path(small_dataset_dir)
    small_meta = json.loads((small_dir / "metadata" / "dataset_metadata.json").read_text(encoding="utf-8"))
    small_hash = small_meta["dataset_hash"]

    tables_sm = load_hin_tables(small_dir)
    g_sm, maps_sm = build_hin_graph(tables_sm, cutoff_ts=None)
    hgt_sm = HGTFraudClassifier(g_sm.metadata(), get_input_dims(g_sm), hidden_channels=48, num_heads=2, num_layers=2).eval()
    with torch.no_grad():
        _ = hgt_sm(g_sm.x_dict, g_sm.edge_index_dict)

    # Phases B, C, D, E, J: Adaptive Recomputation Thresholds & 8 Policies (on small & 30k graphs)
    workloads_sm = measure_workload_strategies(hgt_sm, g_sm, burst_sizes=(2, 10, 25, 50, 100, 250, 500), seed=42)
    adaptive_sm = evaluate_thresholds_and_policies(workloads_sm)

    tables_lg = load_hin_tables(large_dataset_dir)
    g_lg, maps_lg = build_hin_graph(tables_lg, cutoff_ts=None)
    hgt_lg = HGTFraudClassifier(g_lg.metadata(), get_input_dims(g_lg), hidden_channels=48, num_heads=2, num_layers=2).eval()
    with torch.no_grad():
        _ = hgt_lg(g_lg.x_dict, g_lg.edge_index_dict)

    workloads_lg = measure_workload_strategies(hgt_lg, g_lg, burst_sizes=(2, 10, 25, 50, 100, 250, 500), seed=42)
    adaptive_lg = evaluate_thresholds_and_policies(workloads_lg)

    with (exp_dir / "threshold_sweep_30k.csv").open("w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=list(adaptive_lg["threshold_sweep"][0].keys()))
        w.writeheader()
        w.writerows(adaptive_lg["threshold_sweep"])

    with (exp_dir / "policy_comparison_30k.csv").open("w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=list(adaptive_lg["policy_comparison"][0].keys()))
        w.writeheader()
        w.writerows(adaptive_lg["policy_comparison"])

    # Phases F & G: 12-Scenario Graph Robustness (G1-G12)
    robustness_12 = run_12_robustness_scenarios(small_dir, small_hash, seed=seeds[0])

    # Phases H & I: 3-Seed Fraud-Ring Structural Generalization
    ring_gen = run_fraud_ring_generalization(small_dir, small_hash, seeds=seeds)

    # Phase K: Adaptive Cache Performance Benchmark on 30k
    perf_rows = run_adaptive_cache_performance_benchmark(
        hgt_lg, g_lg, maps_lg["order"], exp_dir / "sprint48_cache.sqlite",
        batch_sizes=(1, 8, 32, 64, 128), repeats=20, seed=42,
    )
    with (exp_dir / "adaptive_cache_latency.csv").open("w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=list(perf_rows[0].keys()))
        w.writeheader()
        w.writerows(perf_rows)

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
        "small_dataset_hash": small_hash,
        "sprint47_audit": s47_audit,
        "adaptive_recompute_small_3k": {"workloads": workloads_sm, **adaptive_sm},
        "adaptive_recompute_large_30k": {"workloads": workloads_lg, **adaptive_lg},
        "robustness_12_scenarios": robustness_12,
        "fraud_ring_generalization": ring_gen,
        "cache_performance_benchmark": perf_rows,
        "rss_memory_mb": round(psutil.Process(os.getpid()).memory_info().rss / (1024 * 1024), 2),
        "safety_state": {
            "ml_scoring_enabled": False,
            "shadow_scoring_enabled": False,
            "canary_scoring_enabled": False,
            "hybrid_production_scoring_enabled": False,
            "rule_based_engine_authoritative": True,
            "live_payments_enabled": False,
        },
    }

    (exp_dir / "sprint48_summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    (out_root / "sprint48_latest_summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    return summary


if __name__ == "__main__":
    res = run_sprint48_pipeline()
    print(json.dumps({
        "experiment_id": res["experiment_id"],
        "s47_audit": res["sprint47_audit"]["status"],
        "best_th_3k": res["adaptive_recompute_small_3k"]["best_empirical_threshold"],
        "best_th_30k": res["adaptive_recompute_large_30k"]["best_empirical_threshold"],
        "ring_std_pr_hgt_lgb": res["fraud_ring_generalization"]["unseen_rings_standard"]["hgt_emb_lightgbm"]["overall"]["pr_auc"],
    }, indent=2))
