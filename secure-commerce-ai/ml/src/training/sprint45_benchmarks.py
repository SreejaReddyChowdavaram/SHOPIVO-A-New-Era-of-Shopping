"""
SHOPIVO Sprint 45 — 30,000-Order Dataset, Scalability & Inference Latency Benchmark.

Implements:
- Objective E: 30,000-order dataset (`sprint45_large_30k`) generation & leakage audit.
- Objective F: Large-scale benchmark (LightGBM, HGT, LayerNorm GraphSAGE, HGT+LGB, SAGE+LGB).
- Objective G: Batch & end-to-end inference latency benchmark (`batch_sizes=[1, 8, 32, 64, 128]`).
- Objective H: CPU vs CUDA GPU forward-pass timing comparison.
- Objective I: Standardized experiment manifest under `ml/reports/graph_experiments/sprint45/`.
"""

from __future__ import annotations

import json
import os
import platform
import time
import tracemalloc
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional, Sequence

import lightgbm as lgb
import numpy as np
import psutil
import torch
import torch_geometric

from src.data.hin_dataset_generator import generate_synthetic_hin_dataset
from src.evaluation.graph_leakage_audit import run_graph_leakage_audit
from src.graph.hin_builder import build_hin_graph, build_split_snapshots, load_hin_tables
from src.models.graph.graph_embeddings import extract_order_embeddings
from src.models.graph.graph_model_utils import (
    extract_order_features_for_tabular,
    extract_order_split_mask,
    get_input_dims,
)
from src.models.graph.hetero_graphsage_model import HeteroGraphSAGEClassifier
from src.models.graph.hgt_fraud_model import HGTFraudClassifier
from src.training.graph_training import _evaluate_predictions, _select_validation_threshold
from src.training.sprint43_experiments import sample_hetero_subgraph
from src.training.sprint44_fusion import run_embedding_fusion, train_stabilized_graph_model
from src.training.sprint45_cold_start import (
    audit_entity_independent_features,
    evaluate_cold_start_fallbacks,
    run_cold_start_matrix,
    run_graphsage_stabilization_ablation,
    train_with_inductive_regularization,
)

ML_ROOT = Path(__file__).resolve().parents[2]


def _rss_mb() -> float:
    return round(psutil.Process(os.getpid()).memory_info().rss / (1024 * 1024), 2)


def run_inference_latency_benchmark(
    dataset_dir: str | Path,
    batch_sizes: Sequence[int] = (1, 8, 32, 64, 128),
    seed: int = 42,
) -> Dict[str, Any]:
    """
    Objective G: Measure graph construction, GNN forward pass, embedding extraction,
    LightGBM inference, and end-to-end bounded subgraph + fusion latency across batch sizes.

    Note: Measures offline research batch/subgraph inference on synthetic data; not a
    production SLA claim.
    """
    t_load0 = time.perf_counter()
    tables = load_hin_tables(dataset_dir)
    load_ms = round((time.perf_counter() - t_load0) * 1000.0, 2)

    t_build0 = time.perf_counter()
    test_g, _ = build_hin_graph(tables, cutoff_ts=None)
    build_ms = round((time.perf_counter() - t_build0) * 1000.0, 2)

    in_dims = get_input_dims(test_g)
    hgt = HGTFraudClassifier(test_g.metadata(), in_dims, hidden_channels=48, num_heads=2, num_layers=2, dropout=0.25).eval()
    sage = HeteroGraphSAGEClassifier(test_g.metadata(), in_dims, hidden_channels=48, num_layers=2, dropout=0.25, use_layer_norm=True).eval()

    with torch.no_grad():
        _ = hgt(test_g.x_dict, test_g.edge_index_dict)
        _ = sage(test_g.x_dict, test_g.edge_index_dict)

    test_mask = extract_order_split_mask(test_g, "test")
    test_idx = torch.where(test_mask)[0]
    X_tab = test_g["order"].x[test_mask].cpu().numpy()
    y_tab = test_g["order"].y[test_mask].cpu().numpy()

    n_fit = min(200, len(X_tab))
    clf_tab = lgb.LGBMClassifier(n_estimators=100, learning_rate=0.05, num_leaves=15, random_state=seed, verbose=-1)
    clf_tab.fit(X_tab[:n_fit], y_tab[:n_fit])

    X_fus_fit = np.hstack([X_tab[:n_fit], np.zeros((n_fit, 48), dtype=np.float32)])
    clf_fus = lgb.LGBMClassifier(n_estimators=100, learning_rate=0.05, num_leaves=15, random_state=seed, verbose=-1)
    clf_fus.fit(X_fus_fit, y_tab[:n_fit])

    # Full-graph forward pass timing (CPU vs CUDA if available)
    device_timings: Dict[str, Any] = {}
    for dev_name in (["cpu", "cuda"] if torch.cuda.is_available() else ["cpu"]):
        dev = torch.device(dev_name)
        hgt_d = hgt.to(dev)
        sage_d = sage.to(dev)
        x_d = {k: v.to(dev) for k, v in test_g.x_dict.items()}
        e_d = {k: v.to(dev) for k, v in test_g.edge_index_dict.items()}
        with torch.no_grad():
            t0 = time.perf_counter()
            _ = hgt_d.encode_order_embeddings(x_d, e_d)
            if dev_name == "cuda":
                torch.cuda.synchronize()
            hgt_ms = round((time.perf_counter() - t0) * 1000.0, 2)

            t1 = time.perf_counter()
            _ = sage_d.encode_order_embeddings(x_d, e_d)
            if dev_name == "cuda":
                torch.cuda.synchronize()
            sage_ms = round((time.perf_counter() - t1) * 1000.0, 2)
        device_timings[dev_name] = {"hgt_full_graph_ms": hgt_ms, "sage_full_graph_ms": sage_ms}
    hgt.to("cpu")
    sage.to("cpu")

    batch_results: List[Dict[str, Any]] = []
    n_repeats = 10
    for bs in batch_sizes:
        sample_times_ms: List[float] = []
        hgt_times_ms: List[float] = []
        lgb_fus_times_ms: List[float] = []
        e2e_times_ms: List[float] = []
        for rep in range(n_repeats):
            start = (rep * bs) % max(1, len(test_idx) - bs)
            seeds_t = test_idx[start : start + bs]

            t_e0 = time.perf_counter()
            t_s0 = time.perf_counter()
            sub, local_idx = sample_hetero_subgraph(test_g, seeds_t, num_hops=2, fanout=(15, 10), seed=seed + rep)
            sample_times_ms.append((time.perf_counter() - t_s0) * 1000.0)

            with torch.no_grad():
                t_g0 = time.perf_counter()
                emb = hgt.encode_order_embeddings(sub.x_dict, sub.edge_index_dict)[local_idx].cpu().numpy()
                hgt_times_ms.append((time.perf_counter() - t_g0) * 1000.0)

            t_l0 = time.perf_counter()
            x_b = np.hstack([sub["order"].x[local_idx].cpu().numpy(), emb])
            _ = clf_fus.predict_proba(x_b)[:, 1]
            lgb_fus_times_ms.append((time.perf_counter() - t_l0) * 1000.0)
            e2e_times_ms.append((time.perf_counter() - t_e0) * 1000.0)

        med_e2e = float(np.median(e2e_times_ms))
        p95_e2e = float(np.percentile(e2e_times_ms, 95))
        p99_e2e = float(np.percentile(e2e_times_ms, 99))
        batch_results.append({
            "batch_size": bs,
            "repeats": n_repeats,
            "subgraph_sample_median_ms": round(float(np.median(sample_times_ms)), 2),
            "hgt_emb_median_ms": round(float(np.median(hgt_times_ms)), 2),
            "lgb_fusion_median_ms": round(float(np.median(lgb_fus_times_ms)), 2),
            "e2e_median_ms": round(med_e2e, 2),
            "e2e_p95_ms": round(p95_e2e, 2),
            "e2e_p99_ms": round(p99_e2e, 2),
            "throughput_orders_per_sec": round(bs / max(1e-6, med_e2e / 1000.0), 1),
        })

    return {
        "measurement_scope": "Offline bounded 2-hop subgraph + HGT embedding + LightGBM fusion batch inference (not production SLA).",
        "csv_load_ms": load_ms,
        "graph_build_ms": build_ms,
        "full_graph_device_timings": device_timings,
        "batch_latencies": batch_results,
    }


def run_large_30k_benchmark(
    large_dataset_dir: str | Path,
    output_dir: str | Path,
    seed: int = 42,
) -> Dict[str, Any]:
    """Objectives E & F: Generate 30,000-order dataset, audit leakage, and benchmark all 5 models."""
    ldir = Path(large_dataset_dir)
    out_dir = Path(output_dir)
    t_gen0 = time.perf_counter()
    if not (ldir / "metadata" / "dataset_metadata.json").exists():
        meta = generate_synthetic_hin_dataset(
            output_dir=ldir, seed=seed, config_name="large", realistic_ambiguity=True, overwrite=False
        )
        gen_sec = round(time.perf_counter() - t_gen0, 2)
    else:
        meta = json.loads((ldir / "metadata" / "dataset_metadata.json").read_text(encoding="utf-8"))
        gen_sec = 0.0

    leakage = run_graph_leakage_audit(ldir, out_dir / "large_30k_leakage_audit.json")
    t_snap0 = time.perf_counter()
    snaps = build_split_snapshots(ldir)
    snap_sec = round(time.perf_counter() - t_snap0, 2)

    tr_g, _ = snaps["train"]
    in_dims = get_input_dims(tr_g)

    # 1. LightGBM
    tab = extract_order_features_for_tabular(snaps)
    X_tr, y_tr = tab["train"]
    X_va, y_va = tab["val"]
    X_te, y_te = tab["test"]
    t0 = time.perf_counter()
    clf = lgb.LGBMClassifier(n_estimators=100, learning_rate=0.05, num_leaves=15, class_weight="balanced", random_state=seed, verbose=-1)
    clf.fit(X_tr, y_tr)
    lgb_tr_ms = round((time.perf_counter() - t0) * 1000.0, 2)
    th_lgb = _select_validation_threshold(y_va, clf.predict_proba(X_va)[:, 1])
    t_inf = time.perf_counter()
    p_lgb = clf.predict_proba(X_te)[:, 1]
    lgb_inf_ms = round((time.perf_counter() - t_inf) * 1000.0, 2)
    lgb_metrics = {"training_duration_ms": lgb_tr_ms, "inference_ms": lgb_inf_ms, **_evaluate_predictions(y_te, p_lgb, th_lgb)}

    # 2. HGT
    hgt = HGTFraudClassifier(tr_g.metadata(), in_dims, hidden_channels=48, num_heads=2, num_layers=2, dropout=0.25)
    hgt_r = train_stabilized_graph_model(hgt, snaps, epochs=18, lr=0.006, grad_clip=1.0, seed=seed)
    t_e0 = time.perf_counter()
    hgt_emb = extract_order_embeddings(hgt, snaps, "hgt_30k", meta["dataset_hash"], seed)
    hgt_emb_ms = round((time.perf_counter() - t_e0) * 1000.0, 2)
    hgt_fus = run_embedding_fusion(snaps, hgt_emb, seed=seed)

    # 3. LayerNorm GraphSAGE
    sage = HeteroGraphSAGEClassifier(
        tr_g.metadata(), in_dims, hidden_channels=48, num_layers=2, dropout=0.25, use_layer_norm=True, norm_position="post_residual"
    )
    sage_r = train_stabilized_graph_model(sage, snaps, epochs=18, lr=0.005, grad_clip=1.0, seed=seed)
    t_e1 = time.perf_counter()
    sage_emb = extract_order_embeddings(sage, snaps, "sage_30k", meta["dataset_hash"], seed)
    sage_emb_ms = round((time.perf_counter() - t_e1) * 1000.0, 2)
    sage_fus = run_embedding_fusion(snaps, sage_emb, seed=seed)

    return {
        "dataset_dir": str(ldir),
        "schema_version": meta["schema_version"],
        "dataset_hash": meta["dataset_hash"],
        "generation_seconds": gen_sec,
        "snapshot_build_seconds": snap_sec,
        "rss_memory_mb": _rss_mb(),
        "node_counts": meta["node_counts"],
        "edge_counts": meta["edge_counts"],
        "splits": meta["splits"],
        "leakage_audit_summary": leakage["summary"],
        "models": {
            "lightgbm": lgb_metrics,
            "hgt": {
                "training_duration_ms": hgt_r["training_duration_ms"],
                "test_inference_duration_ms": hgt_r["test_inference_duration_ms"],
                "peak_memory_mb": hgt_r["peak_memory_mb"],
                **hgt_r["test_metrics"],
            },
            "layernorm_graphsage": {
                "training_duration_ms": sage_r["training_duration_ms"],
                "test_inference_duration_ms": sage_r["test_inference_duration_ms"],
                "peak_memory_mb": sage_r["peak_memory_mb"],
                **sage_r["test_metrics"],
            },
            "hgt_emb_lightgbm": {
                "embedding_extraction_ms": hgt_emb_ms,
                "fusion_train_ms": hgt_fus["training_duration_ms"],
                "fusion_inference_ms": hgt_fus["test_inference_duration_ms"],
                **hgt_fus["test_metrics"],
            },
            "graphsage_emb_lightgbm": {
                "embedding_extraction_ms": sage_emb_ms,
                "fusion_train_ms": sage_fus["training_duration_ms"],
                "fusion_inference_ms": sage_fus["test_inference_duration_ms"],
                **sage_fus["test_metrics"],
            },
        },
    }


def run_sprint45_pipeline(
    small_dataset_dir: str | Path = ML_ROOT / "data" / "synthetic_hin" / "sprint43_small",
    large_dataset_dir: str | Path = ML_ROOT / "data" / "synthetic_hin" / "sprint45_large_30k",
    output_dir: str | Path = ML_ROOT / "reports" / "graph_experiments" / "sprint45",
    seeds: Sequence[int] = (42, 123, 2026),
) -> Dict[str, Any]:
    """Run all Sprint 45 objectives and save standardized experiment manifest."""
    out_dir = Path(output_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    small_dir = Path(small_dataset_dir)
    small_meta = json.loads((small_dir / "metadata" / "dataset_metadata.json").read_text(encoding="utf-8"))
    small_hash = small_meta["dataset_hash"]
    snaps_small = build_split_snapshots(small_dir)

    # Objective A: GraphSAGE stabilization 3-seed ablation
    sage_ablation = run_graphsage_stabilization_ablation(snaps_small, small_hash, seeds=seeds)

    # Objective B: Feature audit, inductive dropout/edge-drop strategies, cold-start fallbacks
    feature_audit = audit_entity_independent_features(small_dir)
    tr_g, _ = snaps_small["train"]
    in_dims = get_input_dims(tr_g)
    inductive_strategies: Dict[str, Any] = {}
    for fdrop, edrop in ((0.0, 0.0), (0.15, 0.0), (0.30, 0.0), (0.15, 0.20)):
        m = HeteroGraphSAGEClassifier(
            tr_g.metadata(), in_dims, hidden_channels=48, num_layers=2, dropout=0.25,
            use_layer_norm=True, feature_dropout=fdrop,
        )
        r = train_with_inductive_regularization(m, snaps_small, edge_dropout=edrop, epochs=22, lr=0.005, seed=seeds[0])
        inductive_strategies[f"fdrop_{fdrop}_edrop_{edrop}"] = r["test_metrics"]

    hgt_base = HGTFraudClassifier(tr_g.metadata(), in_dims, hidden_channels=48, num_heads=2, num_layers=2, dropout=0.25)
    train_stabilized_graph_model(hgt_base, snaps_small, epochs=22, lr=0.006, grad_clip=1.0, seed=seeds[0])
    hgt_emb_s = extract_order_embeddings(hgt_base, snaps_small, "hgt_fb", small_hash, seeds[0])
    fallbacks = evaluate_cold_start_fallbacks(snaps_small, hgt_emb_s, seed=seeds[0])

    # Objectives C & D: 8-Scenario Cold-Start Matrix
    cold_start_matrix = run_cold_start_matrix(small_dir, small_hash, seed=seeds[0])

    # Objectives E & F: 30,000-Order Dataset & Benchmark
    large_30k = run_large_30k_benchmark(large_dataset_dir, out_dir, seed=seeds[0])

    # Objectives G & H: Inference Latency Benchmark (on 30k dataset)
    latency_bench = run_inference_latency_benchmark(large_dataset_dir, batch_sizes=(1, 8, 32, 64, 128), seed=seeds[0])

    summary = {
        "experiment_id": f"sprint45_{datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ')}",
        "environment": {
            "python_version": platform.python_version(),
            "torch_version": torch.__version__,
            "torch_geometric_version": torch_geometric.__version__,
            "cuda_available": torch.cuda.is_available(),
            "pyg_lib_available": False,
            "torch_sparse_available": False,
            "os": platform.platform(),
            "cpu_count": os.cpu_count(),
        },
        "graphsage_stabilization_ablation": sage_ablation,
        "entity_independent_feature_audit": feature_audit,
        "inductive_regularization_strategies": inductive_strategies,
        "cold_start_fallbacks": fallbacks,
        "cold_start_matrix_8_scenarios": cold_start_matrix,
        "large_30k_benchmark": large_30k,
        "inference_latency_benchmark": latency_bench,
        "safety_state": {
            "ml_scoring_enabled": False,
            "shadow_scoring_enabled": False,
            "canary_scoring_enabled": False,
            "hybrid_production_scoring_enabled": False,
            "rule_based_engine_authoritative": True,
            "live_payments_enabled": False,
        },
    }

    (out_dir / "sprint45_summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    return summary


if __name__ == "__main__":
    res = run_sprint45_pipeline()
    print(json.dumps({
        "experiment_id": res["experiment_id"],
        "sage_ablation_pr_auc": {
            v["variant"]: v["aggregate"].get("pr_auc")
            for v in res["graphsage_stabilization_ablation"]["variants"]
        },
        "large_30k_orders": res["large_30k_benchmark"]["node_counts"]["orders"],
        "large_30k_leakage": res["large_30k_benchmark"]["leakage_audit_summary"],
        "large_30k_pr_auc": {
            k: v.get("pr_auc") for k, v in res["large_30k_benchmark"]["models"].items()
        },
    }, indent=2))
