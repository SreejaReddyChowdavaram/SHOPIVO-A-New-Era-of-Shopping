"""
SHOPIVO Sprint 49 — Drift Detection, Temporal Robustness & Adaptive Reliability Runner.

Stores all machine-readable artifacts (JSON, CSV, PNG) under:
`ml/reports/graph_experiments/sprint49/`.
Creates zero Sprint 49 Markdown files.
"""

from __future__ import annotations

import csv
import json
import os
import platform
import time
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, Sequence

import psutil
import torch
import torch_geometric

from src.evaluation.drift_detector import evaluate_drift_detector_sequences
from src.graph.hin_builder import build_split_snapshots
from src.models.graph.graph_model_utils import extract_order_split_mask
from src.training.sprint49_adaptive_reliability import run_temporal_shift_and_reliability_suite

ML_ROOT = Path(__file__).resolve().parents[2]


def audit_sprint48_implementation() -> Dict[str, Any]:
    """Phase A: Audit Sprint 48 adaptive recomputation, robustness, and ring generalization artifacts."""
    s48_latest = ML_ROOT / "reports" / "graph_experiments" / "sprint48" / "sprint48_latest_summary.json"
    exists = s48_latest.exists()
    data = json.loads(s48_latest.read_text(encoding="utf-8")) if exists else {}
    g4 = data.get("robustness_12_scenarios", {}).get("G4_temporal_feature_shift", {})
    return {
        "status": "VERIFIED" if exists else "PARTIAL",
        "sprint48_summary_present": exists,
        "best_th_30k": data.get("adaptive_recompute_large_30k", {}).get("best_empirical_threshold"),
        "g4_temporal_shift_pr_auc": {
            m: (v.get("overall", {}).get("pr_auc") or {}).get("mean") for m, v in g4.items()
        } if g4 else {},
        "ring_validation_status": data.get("fraud_ring_generalization", {}).get("split_validation", {}).get("status"),
    }


def run_sprint49_pipeline(
    small_dataset_dir: str | Path = ML_ROOT / "data" / "synthetic_hin" / "sprint43_small",
    output_root: str | Path = ML_ROOT / "reports" / "graph_experiments" / "sprint49",
    seeds: Sequence[int] = (42, 123, 2026),
) -> Dict[str, Any]:
    """Execute full Sprint 49 temporal shift, drift detection, and adaptive reliability suite."""
    t0 = time.perf_counter()
    exp_id = f"sprint49_{datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ')}"
    out_root = Path(output_root)
    exp_dir = out_root / exp_id
    exp_dir.mkdir(parents=True, exist_ok=True)

    s48_audit = audit_sprint48_implementation()
    (exp_dir / "sprint48_audit.json").write_text(json.dumps(s48_audit, indent=2), encoding="utf-8")

    small_dir = Path(small_dataset_dir)
    small_meta = json.loads((small_dir / "metadata" / "dataset_metadata.json").read_text(encoding="utf-8"))
    small_hash = small_meta["dataset_hash"]

    snaps = build_split_snapshots(small_dir)
    val_g, _ = snaps["val"]
    va_mask = extract_order_split_mask(val_g, "val")
    X_val = val_g["order"].x[va_mask].cpu().numpy()

    # Phase I: Drift Detector Sequence Evaluation (3 seeds)
    detector_eval = evaluate_drift_detector_sequences(X_val, val_g, seeds=seeds)

    # Phases B-L: Temporal Shift Investigation + 3-seed Reliability Comparison
    rel_res = run_temporal_shift_and_reliability_suite(small_dir, small_hash, seeds=seeds)

    # Save CSVs
    inv_rows = []
    for name, payload in rel_res["temporal_shift_investigation"].items():
        row = {
            "experiment": name,
            "alert_level": payload["drift_alert"]["alert_level"],
            "max_psi": payload["feature_drift_summary"]["max_psi"],
            "max_norm_wasserstein": payload["feature_drift_summary"]["max_norm_wasserstein"],
            "selected_model": payload["selector_decision"]["selected_model"],
        }
        for m, mm in payload["model_metrics"].items():
            row[f"{m}_pr_auc"] = mm.get("pr_auc")
            row[f"{m}_f1"] = mm.get("f1")
        inv_rows.append(row)

    with (exp_dir / "temporal_shift_investigation.csv").open("w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=list(inv_rows[0].keys()))
        w.writeheader()
        w.writerows(inv_rows)

    rel_rows = []
    for rname, rdata in rel_res["reliability_comparison_3seeds"].items():
        for mname, mstats in rdata["models"].items():
            rel_rows.append({
                "regime": rname,
                "model": mname,
                "pr_auc_mean": (mstats.get("pr_auc") or {}).get("mean"),
                "pr_auc_std": (mstats.get("pr_auc") or {}).get("std"),
                "roc_auc_mean": (mstats.get("roc_auc") or {}).get("mean"),
                "f1_mean": (mstats.get("f1") or {}).get("mean"),
                "ece_mean": (mstats.get("ece") or {}).get("mean"),
            })
    with (exp_dir / "reliability_comparison_3seeds.csv").open("w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=list(rel_rows[0].keys()))
        w.writeheader()
        w.writerows(rel_rows)

    # Plot PR-AUC across drift regimes
    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    regimes = list(rel_res["reliability_comparison_3seeds"].keys())
    fig, ax = plt.subplots(figsize=(8, 4.5))
    for m in ("lightgbm", "hgt_emb_lightgbm", "graphsage_emb_lightgbm", "layernorm_graphsage", "adaptive_selector"):
        ys = [rel_res["reliability_comparison_3seeds"][r]["models"][m]["pr_auc"]["mean"] for r in regimes]
        ax.plot(range(len(regimes)), ys, marker="o", label=m)
    ax.set_xticks(range(len(regimes)))
    ax.set_xticklabels([r.split("_", 1)[1] for r in regimes], rotation=20, ha="right", fontsize=8)
    ax.set_ylabel("Mean PR-AUC (3 seeds)")
    ax.set_title("Sprint 49 Model Reliability Across Drift Regimes")
    ax.legend(loc="best", fontsize=8)
    fig.tight_layout()
    fig.savefig(exp_dir / "sprint49_drift_and_reliability.png", dpi=120)
    plt.close(fig)

    summary = {
        "experiment_id": exp_id,
        "timestamp": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "duration_seconds": round(time.perf_counter() - t0, 2),
        "environment": {
            "python_version": platform.python_version(),
            "torch_version": torch.__version__,
            "torch_geometric_version": torch_geometric.__version__,
            "cuda_available": torch.cuda.is_available(),
            "os": platform.platform(),
            "cpu_count": os.cpu_count(),
        },
        "dataset_hash": small_hash,
        "sprint48_audit": s48_audit,
        "drift_detector_evaluation": detector_eval,
        "temporal_shift_investigation": rel_res["temporal_shift_investigation"],
        "reliability_comparison_3seeds": rel_res["reliability_comparison_3seeds"],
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

    (exp_dir / "sprint49_summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    (out_root / "sprint49_latest_summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    return summary


if __name__ == "__main__":
    res = run_sprint49_pipeline()
    print(json.dumps({
        "experiment_id": res["experiment_id"],
        "s48_audit": res["sprint48_audit"]["status"],
        "detector_fpr": res["drift_detector_evaluation"]["false_positive_rate"],
        "detector_recall": res["drift_detector_evaluation"]["recall"],
        "b4_g4_adaptive_pr": res["temporal_shift_investigation"]["B4_scale_shift_1.5std_G4"]["model_metrics"]["adaptive_selector"]["pr_auc"],
        "b6_zscore_hgt_lgb_pr": res["temporal_shift_investigation"]["B6_G4_recovered_via_zscore_realign"]["model_metrics"]["hgt_emb_lightgbm"]["pr_auc"],
    }, indent=2))
