"""
SHOPIVO Sprint 44 — GNN Stabilization, Calibration, Failure Analysis, Embeddings & Fusion Pipeline.

Executes all Sprint 44 research phases and writes isolated artifacts under:
`ml/reports/graph_experiments/sprint44/`.
"""

from __future__ import annotations

import json
import os
import platform
import time
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional, Sequence, Tuple

import lightgbm as lgb
import numpy as np
import pandas as pd
import torch
import torch.nn as nn
import torch_geometric

from src.data.hin_dataset_generator import generate_synthetic_hin_dataset
from src.evaluation.graph_calibration import evaluate_calibration_suite
from src.evaluation.graph_leakage_audit import run_graph_leakage_audit
from src.evaluation.graph_robustness import run_robustness_suite
from src.graph.hin_builder import build_hin_graph, build_split_snapshots, load_hin_tables
from src.models.graph.graph_embeddings import analyze_embedding_quality, extract_order_embeddings
from src.models.graph.graph_model_utils import (
    extract_order_features_for_tabular,
    extract_order_split_mask,
    get_input_dims,
    set_graph_seed,
)
from src.models.graph.hetero_graphsage_model import HeteroGraphSAGEClassifier
from src.models.graph.hgt_fraud_model import HGTFraudClassifier
from src.training.graph_training import _evaluate_predictions, _select_validation_threshold
from src.training.sprint44_fusion import (
    run_calibrated_blend,
    run_embedding_fusion,
    train_stabilized_graph_model,
)


class LayerNormHeteroGraphSAGE(nn.Module):
    """Diagnostic GraphSAGE variant adding per-node-type LayerNorm for failure analysis."""

    def __init__(
        self,
        metadata: Tuple[List[str], List[Tuple[str, str, str]]],
        in_channels_dict: Dict[str, int],
        hidden_channels: int = 48,
        num_layers: int = 2,
        dropout: float = 0.25,
    ) -> None:
        super().__init__()
        from torch_geometric.nn import HeteroConv, SAGEConv

        self.node_types = metadata[0]
        self.edge_types = metadata[1]
        self.input_proj = nn.ModuleDict({
            nt: nn.Linear(in_channels_dict[nt], hidden_channels) for nt in self.node_types
        })
        self.convs = nn.ModuleList([
            HeteroConv({et: SAGEConv((-1, -1), hidden_channels) for et in self.edge_types}, aggr="mean")
            for _ in range(num_layers)
        ])
        self.norms = nn.ModuleList([
            nn.ModuleDict({nt: nn.LayerNorm(hidden_channels) for nt in self.node_types})
            for _ in range(num_layers)
        ])
        self.act = nn.ReLU()
        self.dropout = nn.Dropout(dropout)
        self.classifier = nn.Linear(hidden_channels, 1)

    def encode_order_embeddings(self, x_dict, edge_index_dict) -> torch.Tensor:
        h_dict = {nt: self.act(self.input_proj[nt](x)) for nt, x in x_dict.items() if nt in self.input_proj}
        for conv, norm_dict in zip(self.convs, self.norms):
            active = {et: ei for et, ei in edge_index_dict.items() if ei.shape[1] > 0}
            out = conv(h_dict, active)
            next_h = {}
            for nt, h_prev in h_dict.items():
                h_msg = out.get(nt)
                h_next = h_prev if h_msg is None else norm_dict[nt](h_msg + h_prev)
                next_h[nt] = self.dropout(self.act(h_next))
            h_dict = next_h
        return h_dict["order"]

    def forward(self, x_dict, edge_index_dict) -> torch.Tensor:
        return self.classifier(self.encode_order_embeddings(x_dict, edge_index_dict)).squeeze(-1)


def _aggregate_metrics(runs: List[Dict[str, Any]]) -> Dict[str, Dict[str, float]]:
    keys = ["roc_auc", "pr_auc", "f1", "precision", "recall", "brier_score", "log_loss", "recall_at_20"]
    agg: Dict[str, Dict[str, float]] = {}
    for k in keys:
        vals = [float(r[k]) for r in runs if r.get(k) is not None]
        if vals:
            arr = np.array(vals, dtype=float)
            agg[k] = {
                "mean": round(float(arr.mean()), 4),
                "std": round(float(arr.std(ddof=0)), 4),
                "min": round(float(arr.min()), 4),
                "max": round(float(arr.max()), 4),
            }
    return agg


def _run_lgb_with_probs(snapshots: Dict[str, Any], seed: int = 42) -> Dict[str, Any]:
    tab = extract_order_features_for_tabular(snapshots)
    X_tr, y_tr = tab["train"]
    X_va, y_va = tab["val"]
    X_te, y_te = tab["test"]

    t0 = time.perf_counter()
    clf = lgb.LGBMClassifier(
        n_estimators=100,
        learning_rate=0.05,
        num_leaves=15,
        class_weight="balanced",
        random_state=seed,
        verbose=-1,
    )
    clf.fit(X_tr, y_tr)
    train_ms = round((time.perf_counter() - t0) * 1000.0, 2)
    va_p = clf.predict_proba(X_va)[:, 1]
    th = _select_validation_threshold(y_va, va_p)
    t_inf = time.perf_counter()
    te_p = clf.predict_proba(X_te)[:, 1]
    inf_ms = round((time.perf_counter() - t_inf) * 1000.0, 2)
    return {
        "selected_threshold": th,
        "training_duration_ms": train_ms,
        "test_inference_duration_ms": inf_ms,
        "val_prob": va_p,
        "test_prob": te_p,
        "y_val": y_va,
        "y_test": y_te,
        "val_metrics": _evaluate_predictions(y_va, va_p, th),
        "test_metrics": _evaluate_predictions(y_te, te_p, th),
    }


def run_hgt_stability_experiment(
    snapshots: Dict[str, Any],
    seeds: Sequence[int] = (42, 123, 2026),
) -> Dict[str, Any]:
    """Phase 2: Bounded stability study across lr, grad_clip, cosine LR, and pos_weight scaling."""
    train_g, _ = snapshots["train"]
    in_dims = get_input_dims(train_g)

    configs = [
        {"name": "baseline_unclipped_s43", "hidden": 48, "heads": 2, "layers": 2, "dropout": 0.25, "lr": 0.008, "grad_clip": 0.0, "pw_power": 1.0, "cosine": False},
        {"name": "clipped_cosine_lr005", "hidden": 48, "heads": 2, "layers": 2, "dropout": 0.25, "lr": 0.005, "grad_clip": 1.0, "pw_power": 1.0, "cosine": True},
        {"name": "clipped_cosine_sqrt_pw", "hidden": 48, "heads": 2, "layers": 2, "dropout": 0.25, "lr": 0.005, "grad_clip": 1.0, "pw_power": 0.5, "cosine": True},
        {"name": "clipped_cosine_h64_d03", "hidden": 64, "heads": 4, "layers": 2, "dropout": 0.30, "lr": 0.004, "grad_clip": 1.0, "pw_power": 0.75, "cosine": True},
    ]

    results: List[Dict[str, Any]] = []
    best_cfg = configs[1]
    best_score = -1.0

    for cfg in configs:
        seed_runs = []
        for s in seeds:
            model = HGTFraudClassifier(
                metadata=train_g.metadata(),
                in_channels_dict=in_dims,
                hidden_channels=cfg["hidden"],
                num_heads=cfg["heads"],
                num_layers=cfg["layers"],
                dropout=cfg["dropout"],
            )
            res = train_stabilized_graph_model(
                model,
                snapshots,
                epochs=28,
                lr=cfg["lr"],
                patience=8,
                grad_clip=cfg["grad_clip"],
                pos_weight_power=cfg["pw_power"],
                use_cosine_lr=cfg["cosine"],
                seed=s,
            )
            seed_runs.append({
                "seed": s,
                "best_epoch": res["best_epoch"],
                "val_pr_auc": res["best_val_pr_auc"],
                "training_duration_ms": res["training_duration_ms"],
                **res["test_metrics"],
            })
        agg = _aggregate_metrics(seed_runs)
        val_mean = float(np.mean([r["val_pr_auc"] for r in seed_runs]))
        val_std = float(np.std([r["val_pr_auc"] for r in seed_runs]))
        # Select strictly on validation stability-adjusted score (mean - 0.5*std)
        sel_score = val_mean - 0.5 * val_std
        if sel_score > best_score:
            best_score = sel_score
            best_cfg = cfg
        results.append({
            "config_name": cfg["name"],
            "config": cfg,
            "val_pr_auc_mean": round(val_mean, 4),
            "val_pr_auc_std": round(val_std, 4),
            "per_seed": seed_runs,
            "test_aggregate": agg,
        })

    return {
        "selection_criterion": "val_pr_auc_mean - 0.5 * val_pr_auc_std",
        "best_config": best_cfg,
        "configs": results,
    }


def run_graphsage_failure_analysis(snapshots: Dict[str, Any], seed: int = 42) -> Dict[str, Any]:
    """Phase 4: Compare original GraphSAGE vs LayerNorm GraphSAGE vs graph-disabled."""
    train_g, _ = snapshots["train"]
    test_g, _ = snapshots["test"]
    in_dims = get_input_dims(train_g)

    orig = HeteroGraphSAGEClassifier(train_g.metadata(), in_dims, hidden_channels=48, num_layers=2, dropout=0.25)
    orig_res = train_stabilized_graph_model(orig, snapshots, epochs=28, lr=0.005, grad_clip=1.0, seed=seed)

    ln_sage = LayerNormHeteroGraphSAGE(train_g.metadata(), in_dims, hidden_channels=48, num_layers=2, dropout=0.25)
    ln_res = train_stabilized_graph_model(ln_sage, snapshots, epochs=28, lr=0.005, grad_clip=1.0, seed=seed)

    rob_orig = run_robustness_suite(orig, test_g, threshold=orig_res["selected_threshold"], seed=seed)

    return {
        "original_graphsage_clipped": {
            "best_epoch": orig_res["best_epoch"],
            "val_pr_auc": orig_res["best_val_pr_auc"],
            "test_metrics": orig_res["test_metrics"],
            "final_train_loss": orig_res["history"][-1]["train_loss"],
            "final_val_loss": orig_res["history"][-1]["val_loss"],
        },
        "layernorm_graphsage_clipped": {
            "best_epoch": ln_res["best_epoch"],
            "val_pr_auc": ln_res["best_val_pr_auc"],
            "test_metrics": ln_res["test_metrics"],
            "final_train_loss": ln_res["history"][-1]["train_loss"],
            "final_val_loss": ln_res["history"][-1]["val_loss"],
        },
        "original_graph_disabled": rob_orig["graph_disabled"],
        "original_without_payment_method": rob_orig["missing_entity_relations"]["without_payment_method"],
        "original_without_address_hash": rob_orig["missing_entity_relations"]["without_address_hash"],
    }


def _evaluate_fusion_split(
    tables: Dict[str, pd.DataFrame],
    hgt_cfg: Dict[str, Any],
    dataset_hash: str,
    seed: int = 42,
) -> Dict[str, Any]:
    orders = tables["nodes/orders.csv"]
    labels = tables["labels/fraud_labels.csv"]
    labels["split"] = orders["split"]
    tr_cut = str(orders.loc[orders["split"] == "train", "timestamp"].max())
    va_cut = str(orders.loc[orders["split"] == "val", "timestamp"].max())
    te_cut = str(orders["timestamp"].max())

    snaps = {
        "train": build_hin_graph(tables, cutoff_ts=tr_cut),
        "val": build_hin_graph(tables, cutoff_ts=va_cut),
        "test": build_hin_graph(tables, cutoff_ts=te_cut),
    }
    tr_g, _ = snaps["train"]
    in_dims = get_input_dims(tr_g)

    lgb_res = _run_lgb_with_probs(snaps, seed=seed)

    hgt = HGTFraudClassifier(
        tr_g.metadata(), in_dims, hgt_cfg["hidden"], hgt_cfg["heads"], hgt_cfg["layers"], hgt_cfg["dropout"]
    )
    hgt_res = train_stabilized_graph_model(
        hgt, snaps, epochs=25, lr=hgt_cfg["lr"], grad_clip=hgt_cfg["grad_clip"],
        pos_weight_power=hgt_cfg["pw_power"], use_cosine_lr=hgt_cfg["cosine"], seed=seed
    )
    hgt_emb = extract_order_embeddings(hgt, snaps, "hgt", dataset_hash, seed)
    hgt_fus = run_embedding_fusion(snaps, hgt_emb, seed=seed)

    sage = LayerNormHeteroGraphSAGE(tr_g.metadata(), in_dims, hidden_channels=48, num_layers=2, dropout=0.25)
    sage_res = train_stabilized_graph_model(sage, snaps, epochs=25, lr=0.005, grad_clip=1.0, seed=seed)
    sage_emb = extract_order_embeddings(sage, snaps, "ln_graphsage", dataset_hash, seed)
    sage_fus = run_embedding_fusion(snaps, sage_emb, seed=seed)

    return {
        "lightgbm": lgb_res["test_metrics"],
        "hgt": hgt_res["test_metrics"],
        "graphsage": sage_res["test_metrics"],
        "hgt_emb_lightgbm": hgt_fus["test_metrics"],
        "graphsage_emb_lightgbm": sage_fus["test_metrics"],
    }


ML_ROOT = Path(__file__).resolve().parents[2]


def run_sprint44_pipeline(
    small_dataset_dir: str | Path = ML_ROOT / "data" / "synthetic_hin" / "sprint43_small",
    medium_dataset_dir: str | Path = ML_ROOT / "data" / "synthetic_hin" / "sprint44_medium",
    output_dir: str | Path = ML_ROOT / "reports" / "graph_experiments" / "sprint44",
    seeds: Sequence[int] = (42, 123, 2026),
) -> Dict[str, Any]:
    """Execute full Sprint 44 pipeline and write standardized manifests."""
    out_dir = Path(output_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    plots_dir = out_dir / "plots"
    emb_dir = out_dir / "embeddings"

    small_dir = Path(small_dataset_dir)
    small_meta = json.loads((small_dir / "metadata" / "dataset_metadata.json").read_text(encoding="utf-8"))
    small_hash = small_meta["dataset_hash"]
    snapshots = build_split_snapshots(small_dir)
    train_g, _ = snapshots["train"]
    in_dims = get_input_dims(train_g)

    # Phase 2: HGT Stability
    stability = run_hgt_stability_experiment(snapshots, seeds=seeds)
    best_hgt_cfg = stability["best_config"]

    # Phase 4: GraphSAGE Failure Analysis
    sage_diag = run_graphsage_failure_analysis(snapshots, seed=seeds[0])

    # Phase 3, 5, 6, 7, 11, 12, 13: Multi-seed Comparison + Calibration + Embeddings + Fusion + SHAP
    multi_runs: Dict[str, List[Dict[str, Any]]] = {
        "lightgbm": [], "hgt": [], "graphsage": [], "hgt_emb_lgb": [], "sage_emb_lgb": [], "calibrated_blend": []
    }
    calibration_report: Dict[str, Any] = {}
    emb_quality_report: Dict[str, Any] = {}
    fusion_shap: Dict[str, Any] = {}

    for s in seeds:
        lgb_r = _run_lgb_with_probs(snapshots, seed=s)
        multi_runs["lightgbm"].append({"seed": s, "training_duration_ms": lgb_r["training_duration_ms"], **lgb_r["test_metrics"]})

        hgt = HGTFraudClassifier(
            train_g.metadata(), in_dims, best_hgt_cfg["hidden"], best_hgt_cfg["heads"], best_hgt_cfg["layers"], best_hgt_cfg["dropout"]
        )
        hgt_r = train_stabilized_graph_model(
            hgt, snapshots, epochs=28, lr=best_hgt_cfg["lr"], grad_clip=best_hgt_cfg["grad_clip"],
            pos_weight_power=best_hgt_cfg["pw_power"], use_cosine_lr=best_hgt_cfg["cosine"], seed=s
        )
        multi_runs["hgt"].append({"seed": s, "training_duration_ms": hgt_r["training_duration_ms"], **hgt_r["test_metrics"]})

        sage = HeteroGraphSAGEClassifier(train_g.metadata(), in_dims, hidden_channels=48, num_layers=2, dropout=0.25)
        sage_r = train_stabilized_graph_model(sage, snapshots, epochs=28, lr=0.005, grad_clip=1.0, seed=s)
        multi_runs["graphsage"].append({"seed": s, "training_duration_ms": sage_r["training_duration_ms"], **sage_r["test_metrics"]})

        t_emb0 = time.perf_counter()
        hgt_emb = extract_order_embeddings(
            hgt, snapshots, "hgt", small_hash, s, model_config=best_hgt_cfg, output_dir=emb_dir if s == seeds[0] else None
        )
        hgt_emb_ms = round((time.perf_counter() - t_emb0) * 1000.0, 2)
        hgt_fus = run_embedding_fusion(snapshots, hgt_emb, seed=s, compute_shap=(s == seeds[0]))
        multi_runs["hgt_emb_lgb"].append({
            "seed": s,
            "training_duration_ms": round(hgt_r["training_duration_ms"] + hgt_emb_ms + hgt_fus["training_duration_ms"], 2),
            **hgt_fus["test_metrics"],
        })

        sage_emb = extract_order_embeddings(
            sage, snapshots, "graphsage", small_hash, s, output_dir=emb_dir if s == seeds[0] else None
        )
        sage_fus = run_embedding_fusion(snapshots, sage_emb, seed=s, compute_shap=False)
        multi_runs["sage_emb_lgb"].append({"seed": s, **sage_fus["test_metrics"]})

        blend = run_calibrated_blend(
            lgb_r["val_prob"], lgb_r["test_prob"], hgt_r["val_logits"], hgt_r["test_logits"], hgt_r["y_val"], hgt_r["y_test"]
        )
        multi_runs["calibrated_blend"].append({"seed": s, **blend["test_metrics"]})

        if s == seeds[0]:
            fusion_shap = hgt_fus.get("shap_breakdown", {})
            calibration_report["hgt"] = evaluate_calibration_suite(
                hgt_r["val_logits"], hgt_r["y_val"], hgt_r["test_logits"], hgt_r["y_test"],
                threshold=hgt_r["selected_threshold"], save_plot_path=plots_dir / "hgt_calibration_curve.png",
            )
            calibration_report["graphsage"] = evaluate_calibration_suite(
                sage_r["val_logits"], sage_r["y_val"], sage_r["test_logits"], sage_r["y_test"],
                threshold=sage_r["selected_threshold"], save_plot_path=plots_dir / "graphsage_calibration_curve.png",
            )
            val_y = snapshots["val"][0]["order"].y[extract_order_split_mask(snapshots["val"][0], "val")].cpu().numpy()
            # Align val_y with sorted order_ids
            val_g, val_maps = snapshots["val"]
            val_idx = [val_maps["order"][oid] for oid in hgt_emb["splits"]["val"]["order_ids"]]
            val_y_aligned = val_g["order"].y.cpu().numpy()[val_idx]
            emb_quality_report["hgt_val"] = analyze_embedding_quality(
                hgt_emb["splits"]["val"]["embeddings"], val_y_aligned, "val", plots_dir / "hgt_val_pca.png"
            )
            emb_quality_report["graphsage_val"] = analyze_embedding_quality(
                sage_emb["splits"]["val"]["embeddings"], val_y_aligned, "val", plots_dir / "graphsage_val_pca.png"
            )

    # Phase 9: Generalization A-D
    base_tables = load_hin_tables(small_dir)
    gen_a = _evaluate_fusion_split({k: v.copy() for k, v in base_tables.items()}, best_hgt_cfg, small_hash, seed=seeds[0])

    t_b = {k: v.copy() for k, v in base_tables.items()}
    rings = sorted([str(r) for r in t_b["labels/fraud_labels.csv"]["fraud_ring_id"].dropna().unique() if str(r).strip()])
    held_rings = set(rings[len(rings) // 2 :])
    held_ids_b = set(t_b["labels/fraud_labels.csv"].loc[t_b["labels/fraud_labels.csv"]["fraud_ring_id"].isin(held_rings), "order_id"])
    t_b["nodes/orders.csv"].loc[t_b["nodes/orders.csv"]["order_id"].isin(held_ids_b), "split"] = "test"
    gen_b = _evaluate_fusion_split(t_b, best_hgt_cfg, small_hash, seed=seeds[0])

    t_c = {k: v.copy() for k, v in base_tables.items()}
    held_pat = {"synthetic_refund_abuse", "seller_customer_collusion"}
    held_ids_c = set(t_c["labels/fraud_labels.csv"].loc[t_c["labels/fraud_labels.csv"]["scenario"].isin(held_pat), "order_id"])
    t_c["nodes/orders.csv"].loc[t_c["nodes/orders.csv"]["order_id"].isin(held_ids_c), "split"] = "test"
    gen_c = _evaluate_fusion_split(t_c, best_hgt_cfg, small_hash, seed=seeds[0])

    t_d = {k: v.copy() for k, v in base_tables.items()}
    users_all = sorted(t_d["labels/fraud_labels.csv"]["user_id"].unique().tolist())
    held_users = set(users_all[int(len(users_all) * 0.75) :])
    held_ids_d = set(t_d["labels/fraud_labels.csv"].loc[t_d["labels/fraud_labels.csv"]["user_id"].isin(held_users), "order_id"])
    t_d["nodes/orders.csv"].loc[t_d["nodes/orders.csv"]["order_id"].isin(held_ids_d), "split"] = "test"
    gen_d = _evaluate_fusion_split(t_d, best_hgt_cfg, small_hash, seed=seeds[0])

    # Phase 10: Medium Dataset (~15,000 orders)
    med_dir = Path(medium_dataset_dir)
    if not (med_dir / "metadata" / "dataset_metadata.json").exists():
        med_meta = generate_synthetic_hin_dataset(
            output_dir=med_dir, seed=42, config_name="medium", realistic_ambiguity=True, overwrite=False
        )
    else:
        med_meta = json.loads((med_dir / "metadata" / "dataset_metadata.json").read_text(encoding="utf-8"))
    med_leakage = run_graph_leakage_audit(med_dir, out_dir / "medium_leakage_audit.json")
    med_snaps = build_split_snapshots(med_dir)
    med_lgb = _run_lgb_with_probs(med_snaps, seed=42)
    med_tr_g, _ = med_snaps["train"]
    med_in = get_input_dims(med_tr_g)
    med_hgt = HGTFraudClassifier(
        med_tr_g.metadata(), med_in, best_hgt_cfg["hidden"], best_hgt_cfg["heads"], best_hgt_cfg["layers"], best_hgt_cfg["dropout"]
    )
    med_hgt_r = train_stabilized_graph_model(
        med_hgt, med_snaps, epochs=20, lr=best_hgt_cfg["lr"], grad_clip=best_hgt_cfg["grad_clip"],
        pos_weight_power=best_hgt_cfg["pw_power"], use_cosine_lr=best_hgt_cfg["cosine"], seed=42
    )
    med_emb = extract_order_embeddings(med_hgt, med_snaps, "hgt_medium", med_meta["dataset_hash"], 42)
    med_fus = run_embedding_fusion(med_snaps, med_emb, seed=42)

    summary = {
        "experiment_id": f"sprint44_{datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ')}",
        "environment": {
            "python_version": platform.python_version(),
            "torch_version": torch.__version__,
            "torch_geometric_version": torch_geometric.__version__,
            "os": platform.platform(),
            "cpu_count": os.cpu_count(),
        },
        "small_dataset_hash": small_hash,
        "hgt_stability": stability,
        "graphsage_failure_analysis": sage_diag,
        "calibration": calibration_report,
        "embedding_quality": emb_quality_report,
        "multi_seed_fusion": {
            k: {"per_seed": v, "aggregate": _aggregate_metrics(v)} for k, v in multi_runs.items()
        },
        "fusion_shap_breakdown": fusion_shap,
        "generalization_fusion": {
            "A_chronological_temporally_inductive": gen_a,
            "B_unseen_ring_isolation": gen_b,
            "C_unseen_pattern_held_out": gen_c,
            "D_unseen_entity_isolation": gen_d,
        },
        "medium_dataset_benchmark": {
            "dataset_dir": str(med_dir),
            "dataset_hash": med_meta["dataset_hash"],
            "node_counts": med_meta["node_counts"],
            "edge_counts": med_meta["edge_counts"],
            "splits": med_meta["splits"],
            "leakage_audit_summary": med_leakage["summary"],
            "lightgbm": med_lgb["test_metrics"],
            "hgt": {"training_duration_ms": med_hgt_r["training_duration_ms"], "peak_memory_mb": med_hgt_r["peak_memory_mb"], **med_hgt_r["test_metrics"]},
            "hgt_emb_lightgbm": med_fus["test_metrics"],
        },
        "safety_state": {
            "ml_scoring_enabled": False,
            "shadow_scoring_enabled": False,
            "canary_scoring_enabled": False,
            "hybrid_production_scoring_enabled": False,
            "rule_based_engine_authoritative": True,
            "live_payments_enabled": False,
        },
    }

    (out_dir / "sprint44_summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    return summary


if __name__ == "__main__":
    res = run_sprint44_pipeline()
    print(json.dumps({
        "experiment_id": res["experiment_id"],
        "best_hgt_cfg": res["hgt_stability"]["best_config"]["name"],
        "multi_seed_pr_auc": {
            k: v["aggregate"].get("pr_auc") for k, v in res["multi_seed_fusion"].items()
        },
        "medium_orders": res["medium_dataset_benchmark"]["node_counts"]["orders"],
        "medium_leakage": res["medium_dataset_benchmark"]["leakage_audit_summary"],
    }, indent=2))
