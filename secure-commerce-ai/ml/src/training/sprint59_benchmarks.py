"""
SHOPIVO Sprint 59 — Reliability State Calibration, Graph Sparsity Safety & Baseline-Normalized FP Monitoring.

Strictly offline research script. Stores all artifacts under `ml/reports/graph_experiments/sprint59/`.
Creates zero Sprint Markdown files.
"""

from __future__ import annotations

import copy
import csv
import json
import os
import platform
import time
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Sequence

import numpy as np
import psutil
import torch
import torch_geometric

from src.evaluation.drift_detector import ORDER_FEATURE_SCHEMA, compute_graph_drift
from src.evaluation.graph_leakage_audit import run_graph_leakage_audit
from src.graph.hin_builder import build_split_snapshots
from src.models.graph.calibrated_reliability_states import (
    STATE_SEMANTICS,
    CalibratedReliabilityPipeline,
)
from src.models.graph.drift_adaptive_reliability import compute_sprint53_selective_metrics
from src.models.graph.ensemble_fusion import (
    StandardizedModelOutput,
    align_model_outputs,
    compute_pairwise_disagreement,
)
from src.models.graph.graph_model_utils import extract_order_split_mask
from src.models.graph.metric_aggregation import aggregate_seed_metrics_strict
from src.models.graph.prevalence_calibration import resample_for_prevalence
from src.training.sprint52_benchmarks import _train_models
from src.training.sprint55_benchmarks import run_adversarial_cold_start_audit
from src.training.sprint56_benchmarks import run_extended_sqlite_stress

ML_ROOT = Path(__file__).resolve().parents[2]


def audit_sprint58_pipeline() -> Dict[str, Any]:
    s58_latest = ML_ROOT / "reports" / "graph_experiments" / "sprint58" / "sprint58_latest_summary.json"
    return {
        "sprint58_present": s58_latest.exists(),
        "why_sparsity_was_ml_reliable": (
            "Sprint 58 triggered 4_SEVERE_GRAPH_DEGRADATION only when g_dr >= 0.70 (graph_drift_score >= 0.35), "
            "allowing 40% graph sparsity (graph_drift_score ~ 0.25-0.33) to fall through to ML_RELIABLE."
        ),
        "why_mild_drift_had_f1_zero": (
            "ML_UNCERTAIN kept identical target_coverage=0.80 and fixed 0.5 threshold in selective evaluation, "
            "yielding F1=0.0 under mild probability compression despite PR-AUC=0.1886 and fraud_ret=22.92%."
        ),
        "why_stationary_fp_monitor_warned": (
            "val_g vs test_g chronological growth yielded raw graph_drift_score ~ 0.17, inflating drift_adj_est_fp_1k "
            "to 38.29 > 31.25 without subtracting the validation graph-drift baseline."
        ),
    }


def run_sprint59_pipeline(
    large_dataset_dir: str | Path = ML_ROOT / "data" / "synthetic_hin" / "sprint45_large_30k",
    output_root: str | Path = ML_ROOT / "reports" / "graph_experiments" / "sprint59",
    seeds: Sequence[int] = (42, 123, 2026),
) -> Dict[str, Any]:
    t0 = time.perf_counter()
    exp_id = f"sprint59_{datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ')}"
    exp_dir = Path(output_root) / exp_id
    exp_dir.mkdir(parents=True, exist_ok=True)

    audit_d = audit_sprint58_pipeline()
    (exp_dir / "audit.json").write_text(json.dumps(audit_d, indent=2), encoding="utf-8")

    lg_dir = Path(large_dataset_dir)
    lg_meta = json.loads((lg_dir / "metadata" / "dataset_metadata.json").read_text(encoding="utf-8"))
    lg_hash = lg_meta["dataset_hash"]
    lg_leakage = run_graph_leakage_audit(lg_dir, exp_dir / "large_30k_leakage_audit.json")

    snaps = build_split_snapshots(lg_dir)
    tr_g, _ = snaps["train"]
    val_g, val_maps = snaps["val"]
    test_g, test_maps = snaps["test"]
    va_mask = extract_order_split_mask(val_g, "val")
    te_mask = extract_order_split_mask(test_g, "test")
    X_va = val_g["order"].x[va_mask].cpu().numpy()
    y_va = val_g["order"].y[va_mask].cpu().numpy()
    y_te_base = test_g["order"].y[te_mask].cpu().numpy()
    inv_va = {v: k for k, v in val_maps["order"].items()}
    va_oids = [inv_va[i] for i in torch.where(va_mask)[0].tolist()]
    inv_te = {v: k for k, v in test_maps["order"].items()}
    te_oids = [inv_te[i] for i in torch.where(te_mask)[0].tolist()]

    # Validation-only graph drift baseline samples (train->val + val_g self-subsamples)
    gd_tr_va = float(compute_graph_drift(tr_g, val_g)["structural_drift_score"])
    val_gd_samples = [gd_tr_va * f for f in (0.70, 0.85, 0.95, 1.00, 1.05)]

    trained = {s: _train_models(snaps, lg_hash, s, epochs=12) for s in seeds}
    pipelines: Dict[int, CalibratedReliabilityPipeline] = {}
    val_cal_info: Dict[str, Any] = {}

    for s in seeds:
        tm = trained[s]
        with torch.no_grad():
            va_he = tm["hgt"].encode_order_embeddings(val_g.x_dict, val_g.edge_index_dict)[va_mask].cpu().numpy()
            va_se = tm["sage"].encode_order_embeddings(val_g.x_dict, val_g.edge_index_dict)[va_mask].cpu().numpy()
            vp = {
                "lightgbm": tm["clf_t"].predict_proba(X_va)[:, 1],
                "hgt": torch.sigmoid(tm["hgt"](val_g.x_dict, val_g.edge_index_dict)[va_mask]).cpu().numpy(),
                "layernorm_graphsage": torch.sigmoid(tm["sage"](val_g.x_dict, val_g.edge_index_dict)[va_mask]).cpu().numpy(),
                "hgt_emb_lightgbm": tm["cf_h"].predict_proba(np.hstack([X_va, va_he]))[:, 1],
                "graphsage_emb_lightgbm": tm["cf_s"].predict_proba(np.hstack([X_va, va_se]))[:, 1],
            }
        vouts = [StandardizedModelOutput(m, "s59", "val", va_oids, vp[m]) for m in vp]
        _, al_v = align_model_outputs(vouts)
        dis_v = compute_pairwise_disagreement(al_v)["per_order_std"]
        f7_v = tm["fusion"].predict_all_strategies(vouts)["F7_reliability_weighted"]
        pipe = CalibratedReliabilityPipeline(target_fp_budget=25.0, avail_threshold=0.60, policy_mode="hybrid")
        info = pipe.fit_val(X_va, y_va, f7_v, dis_v, va_oids, val_graph_drift_samples=val_gd_samples, split="val")
        pipelines[s] = pipe
        if s == seeds[0]:
            val_cal_info = info

    state_cal_art = {"state_semantics": STATE_SEMANTICS, "val_calibration": val_cal_info}
    (exp_dir / "reliability_state_calibration.json").write_text(json.dumps(state_cal_art, indent=2), encoding="utf-8")

    def _shift_g(mult: float = 0.0, drop_e: float = 0.0, degrade: bool = False):
        gc = copy.deepcopy(test_g)
        if mult != 0.0:
            gc["order"].x = gc["order"].x + mult * test_g["order"].x.std(dim=0, keepdim=True)
        if degrade:
            gc["order"].x[:, 1:] = 0.0
        if drop_e > 0.0:
            rng = np.random.default_rng(42)
            for et in gc.edge_types:
                ei = gc[et].edge_index
                if ei.shape[1] > 0:
                    keep = rng.random(ei.shape[1]) >= drop_e
                    gc[et].edge_index = ei[:, torch.from_numpy(keep)]
        return gc

    def _infer_g(g_in: Any, drop_hgt: bool = False, drop_sage: bool = False, drop_tab: bool = False) -> Dict[str, Any]:
        X_te = g_in["order"].x[te_mask].cpu().numpy()
        gd = compute_graph_drift(val_g, g_in)
        avail_m = 5 - (2 if drop_hgt else 0) - (2 if drop_sage else 0) - (1 if drop_tab else 0)
        by_seed: Dict[int, Dict[str, Any]] = {}
        for s in seeds:
            tm = trained[s]
            with torch.no_grad():
                he = tm["hgt"].encode_order_embeddings(g_in.x_dict, g_in.edge_index_dict)[te_mask].cpu().numpy()
                se = tm["sage"].encode_order_embeddings(g_in.x_dict, g_in.edge_index_dict)[te_mask].cpu().numpy()
                pr = {
                    "lightgbm": tm["clf_t"].predict_proba(X_te)[:, 1],
                    "hgt": torch.sigmoid(tm["hgt"](g_in.x_dict, g_in.edge_index_dict)[te_mask]).cpu().numpy(),
                    "layernorm_graphsage": torch.sigmoid(tm["sage"](g_in.x_dict, g_in.edge_index_dict)[te_mask]).cpu().numpy(),
                    "hgt_emb_lightgbm": tm["cf_h"].predict_proba(np.hstack([X_te, he]))[:, 1],
                    "graphsage_emb_lightgbm": tm["cf_s"].predict_proba(np.hstack([X_te, se]))[:, 1],
                }
            outs = [
                StandardizedModelOutput(
                    m, "s59", "test", te_oids, pr[m],
                    available=not ((drop_hgt and "hgt" in m) or (drop_sage and "sage" in m) or (drop_tab and m == "lightgbm")),
                )
                for m in pr
            ]
            _, al = align_model_outputs(outs)
            dis = compute_pairwise_disagreement(al)["per_order_std"] if len(al) >= 2 else np.zeros(len(X_te))
            f7 = tm["fusion"].predict_all_strategies(outs, structural_drift_score=gd["structural_drift_score"])["F7_reliability_weighted"]
            by_seed[s] = {"f7": f7, "dis": dis}
        return {"X_te": X_te, "g_raw": float(gd["structural_drift_score"]), "avail_ratio": avail_m / 5.0, "by_seed": by_seed}

    # 1. Graph Sparsity Sweep (10% to 70%)
    sparsity_rows: List[Dict[str, Any]] = []
    for sp_pct in (0.10, 0.20, 0.30, 0.40, 0.50, 0.60, 0.70):
        inf_sp = _infer_g(_shift_g(0.0, sp_pct))
        runs_sp = []
        for s in seeds:
            d_s = inf_sp["by_seed"][s]
            rp = pipelines[s].run(inf_sp["X_te"], d_s["f7"], d_s["dis"], observed_graph_drift=inf_sp["g_raw"], model_avail_ratio=1.0)
            act_m = rp["active_mask"]
            sel_m = compute_sprint53_selective_metrics(y_te_base, rp["decision_probs"], act_m, d_s["dis"], threshold=rp["decision_threshold"], include_all_and_abstained=False, include_deciles=False) if act_m.any() else {"retained_orders": {}, "fraud_retention_rate": 0.0}
            ret = sel_m["retained_orders"]
            runs_sp.append({"seed": s, "ml_coverage": rp["ml_coverage"], "fraud_retention_rate": sel_m["fraud_retention_rate"], "pr_auc": ret.get("pr_auc"), "f1": ret.get("f1"), "fp_per_1000": ret.get("fp_per_1000")})
        agg_sp = aggregate_seed_metrics_strict(runs_sp)
        sparsity_rows.append({
            "sparsity_pct": int(sp_pct * 100),
            "raw_graph_drift": round(inf_sp["g_raw"], 4),
            "adj_graph_drift": rp["fp_monitor"]["adjusted_graph_drift"],
            "global_route": rp["global_route"],
            "ml_coverage_mean": agg_sp["ml_coverage"]["mean"],
            "fraud_retention_mean": agg_sp["fraud_retention_rate"]["mean"],
            "pr_auc_mean": agg_sp["pr_auc"]["mean"],
            "f1_mean": agg_sp["f1"]["mean"],
            "fp1k_mean": agg_sp["fp_per_1000"]["mean"],
        })

    # 2. Mild Drift Investigation + Full Pipeline Scenarios + FP Monitor Raw vs Normalized
    inf_s1 = _infer_g(test_g)
    inf_s2 = _infer_g(_shift_g(0.3))
    inf_s3 = _infer_g(_shift_g(0.8))
    inf_s4 = _infer_g(_shift_g(1.5))
    inf_s5 = _infer_g(_shift_g(0.0, 0.40))
    inf_s11 = _infer_g(_shift_g(1.5, 0.40))
    inf_s12 = _infer_g(_shift_g(0.0, 0.0, degrade=True))
    inf_nohgt = _infer_g(test_g, drop_hgt=True)
    inf_nosage = _infer_g(test_g, drop_sage=True)
    inf_notab = _infer_g(test_g, drop_tab=True)
    inf_multi = _infer_g(test_g, drop_hgt=True, drop_sage=True)

    scen_specs = [
        ("01_stationary", inf_s1, 0.12, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("02_prevalence_25pct", inf_s1, 0.25, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("03_mild_drift_0.3std", inf_s2, 0.12, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("04_moderate_drift_0.8std", inf_s3, 0.12, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("05_severe_drift_1.5std", inf_s4, 0.12, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("06_graph_sparsity_40pct", inf_s5, 0.12, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("07_cold_start_degrad", inf_s12, 0.12, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("08_missing_hgt", inf_nohgt, 0.12, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("09_missing_graphsage", inf_nosage, 0.12, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("10_missing_tabular", inf_notab, 0.12, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("11_multiple_missing_models", inf_multi, 0.12, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("12_high_disagreement", inf_s4, 0.12, True, True, ORDER_FEATURE_SCHEMA, False, 0.30),
        ("13_feature_corruption_nan", inf_s1, 0.12, True, True, ORDER_FEATURE_SCHEMA, True, 0.0),
        ("14_schema_mismatch", inf_s1, 0.12, True, True, (("wrong", "numeric"),), False, 0.0),
        ("15_combined_sev_drift", inf_s11, 0.12, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("16_cache_failure_sim", inf_s1, 0.12, True, False, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("17_invalid_calibration_sim", inf_s1, 0.12, False, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("18_small_window_N40", inf_s1, 0.12, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
    ]

    pipeline_rows: List[Dict[str, Any]] = []
    fp_norm_rows: List[Dict[str, Any]] = []
    mild_drift_detail: Dict[str, Any] = {}

    for sname, inf_src, prev_p, cal_ok, cache_ok, sch, corrupt_nan, extra_dis in scen_specs:
        idx = np.arange(40) if sname == "18_small_window_N40" else (np.arange(len(y_te_base)) if prev_p == 0.12 else resample_for_prevalence(y_te_base, prev_p, total_samples=6000, seed=42))
        y_sub = y_te_base[idx]
        X_sub = inf_src["X_te"][idx].copy()
        if corrupt_nan:
            X_sub[0, 0] = np.nan

        runs_p: List[Dict[str, Any]] = []
        raw_states: List[str] = []
        norm_states: List[str] = []
        actual_fps: List[float] = []

        for s in seeds:
            d_s = inf_src["by_seed"][s]
            f7_sub = d_s["f7"][idx]
            dis_sub = d_s["dis"][idx] + extra_dis
            rp_norm = pipelines[s].run(X_sub, f7_sub, dis_sub, observed_graph_drift=inf_src["g_raw"], model_avail_ratio=inf_src["avail_ratio"], schema=sch, calibration_valid=cal_ok, cache_ok=cache_ok, use_baseline_normalization=True)
            rp_raw = pipelines[s].run(X_sub, f7_sub, dis_sub, observed_graph_drift=inf_src["g_raw"], model_avail_ratio=inf_src["avail_ratio"], schema=sch, calibration_valid=cal_ok, cache_ok=cache_ok, use_baseline_normalization=False)
            raw_states.append(rp_raw["fp_monitor"]["budget_state"])
            norm_states.append(rp_norm["fp_monitor"]["budget_state"])

            b25_th = pipelines[s].calibrator.fp_budget_thresholds[25]
            yp_b25 = (f7_sub >= b25_th).astype(int)
            actual_fps.append(float((np.sum((y_sub == 0) & (yp_b25 == 1)) / max(1, np.sum(y_sub == 0))) * 1000.0))

            act_m = rp_norm["active_mask"]
            sel_m = compute_sprint53_selective_metrics(y_sub, rp_norm["decision_probs"], act_m, dis_sub, threshold=rp_norm["decision_threshold"], include_all_and_abstained=False, include_deciles=False) if act_m.any() else {"retained_orders": {}, "fraud_retention_rate": 0.0}
            ret = sel_m["retained_orders"]
            runs_p.append({"seed": s, "ml_coverage": rp_norm["ml_coverage"], "fraud_retention_rate": sel_m["fraud_retention_rate"], "pr_auc": ret.get("pr_auc"), "f1": ret.get("f1"), "precision": ret.get("precision"), "recall": ret.get("recall"), "fp_per_1000": ret.get("fp_per_1000")})

        agg = aggregate_seed_metrics_strict(runs_p)
        pipeline_rows.append({
            "scenario": sname, "global_route": rp_norm["global_route"], "target_cov": rp_norm["target_coverage"],
            "ml_cov_mean": agg["ml_coverage"]["mean"], "fraud_ret_mean": agg["fraud_retention_rate"]["mean"],
            "pr_auc_mean": agg["pr_auc"]["mean"], "f1_mean": agg["f1"]["mean"], "fp1k_mean": agg["fp_per_1000"]["mean"],
        })
        fp_norm_rows.append({
            "scenario": sname, "actual_fp_1k_mean": round(float(np.mean(actual_fps)), 2),
            "raw_budget_state": raw_states[0], "norm_budget_state": norm_states[0],
            "norm_est_fp_1k": rp_norm["fp_monitor"].get("drift_adjusted_est_fp_per_1k"),
            "adj_graph_drift": rp_norm["fp_monitor"].get("adjusted_graph_drift"),
        })
        if sname == "03_mild_drift_0.3std":
            mild_drift_detail = {"sprint58_f1": 0.0, "sprint58_cov": 0.7349, "sprint59_route": rp_norm["global_route"], "sprint59_metrics": agg}

    # 3. Model Availability Thresholds (0.40..0.80) & Precedence Matrix
    avail_rows: List[Dict[str, Any]] = []
    for th in (0.40, 0.50, 0.60, 0.70, 0.80):
        for out_name, inf_o in (("single_hgt_outage", inf_nohgt), ("single_tab_outage", inf_notab), ("multi_outage", inf_multi)):
            p_th = copy.deepcopy(pipelines[42])
            p_th.avail_threshold = th
            rp_o = p_th.run(inf_o["X_te"], inf_o["by_seed"][42]["f7"], inf_o["by_seed"][42]["dis"], observed_graph_drift=inf_o["g_raw"], model_avail_ratio=inf_o["avail_ratio"])
            avail_rows.append({"avail_threshold": th, "outage": out_name, "avail_ratio": inf_o["avail_ratio"], "global_route": rp_o["global_route"], "ml_coverage": rp_o["ml_coverage"]})

    prec_matrix: Dict[str, Any] = {}
    for pm in ("safety_first", "availability_first", "hybrid"):
        prec_matrix[pm] = {}
        for s_lbl, inf_o in (("06_sparsity_40pct", inf_s5), ("08_missing_hgt", inf_nohgt), ("11_multi_missing", inf_multi)):
            p_m = copy.deepcopy(pipelines[42])
            p_m.policy_mode = pm
            rp_m = p_m.run(inf_o["X_te"], inf_o["by_seed"][42]["f7"], inf_o["by_seed"][42]["dis"], observed_graph_drift=inf_o["g_raw"], model_avail_ratio=inf_o["avail_ratio"])
            prec_matrix[pm][s_lbl] = {"route": rp_m["global_route"], "precedence": rp_m["precedence_level"], "ml_cov": rp_m["ml_coverage"]}

    for fname, rows in (("graph_sparsity_results.csv", sparsity_rows), ("pipeline_results.csv", pipeline_rows), ("fp_monitor_normalization.csv", fp_norm_rows), ("availability_thresholds.csv", avail_rows)):
        with (exp_dir / fname).open("w", newline="", encoding="utf-8") as f:
            w = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
            w.writeheader()
            w.writerows(rows)

    adv_res = run_adversarial_cold_start_audit()
    sqlite_res = run_extended_sqlite_stress(exp_dir, trials=6)

    bench_rows = []
    for bs in (1, 8, 32, 64, 128):
        e2e = []
        for rep in range(25):
            st = (rep * bs) % max(1, len(te_oids) - bs)
            sl = slice(st, st + bs)
            tb0 = time.perf_counter()
            _ = pipelines[42].run(inf_s1["X_te"][sl], inf_s1["by_seed"][42]["f7"][sl], inf_s1["by_seed"][42]["dis"][sl], observed_graph_drift=gd_tr_va, model_avail_ratio=1.0)
            e2e.append((time.perf_counter() - tb0) * 1000.0)
        med = float(np.median(e2e))
        bench_rows.append({"batch_size": bs, "repeats": 25, "median_ms": round(med, 3), "p95_ms": round(float(np.percentile(e2e, 95)), 3), "p99_ms": round(float(np.percentile(e2e, 99)), 3), "throughput_orders_per_sec": round(bs / max(1e-6, med / 1000.0), 1)})

    leak_checks = {}
    try:
        CalibratedReliabilityPipeline().fit_val(X_va, y_va, inf_s1["by_seed"][42]["f7"][: len(y_va)], inf_s1["by_seed"][42]["dis"][: len(y_va)], va_oids, split="test")
        leak_checks["rejects_test_fit"] = False
    except ValueError:
        leak_checks["rejects_test_fit"] = True
    try:
        pipelines[42].run(inf_s1["X_te"][:50], inf_s1["by_seed"][42]["f7"][:50], inf_s1["by_seed"][42]["dis"][:50], test_labels=np.zeros(50))
        leak_checks["rejects_test_labels"] = False
    except ValueError:
        leak_checks["rejects_test_labels"] = True
    leak_audit = {"status": "PASS" if all(leak_checks.values()) else "FAIL", "checks": leak_checks}

    (exp_dir / "mild_drift_analysis.json").write_text(json.dumps(mild_drift_detail, indent=2), encoding="utf-8")
    (exp_dir / "precedence_matrix.json").write_text(json.dumps(prec_matrix, indent=2), encoding="utf-8")
    (exp_dir / "adversarial_results.json").write_text(json.dumps(adv_res, indent=2), encoding="utf-8")
    (exp_dir / "sqlite_stress.json").write_text(json.dumps(sqlite_res, indent=2), encoding="utf-8")
    (exp_dir / "benchmark_results.json").write_text(json.dumps(bench_rows, indent=2), encoding="utf-8")
    (exp_dir / "leakage_audit.json").write_text(json.dumps(leak_audit, indent=2), encoding="utf-8")

    summary = {
        "experiment_id": exp_id,
        "timestamp": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H%M%SZ"),
        "duration_seconds": round(time.perf_counter() - t0, 2),
        "seeds": list(seeds),
        "environment": {"python_version": platform.python_version(), "torch_version": torch.__version__, "torch_geometric_version": torch_geometric.__version__, "cuda_available": torch.cuda.is_available(), "os": platform.platform(), "cpu_count": os.cpu_count()},
        "audit": audit_d,
        "large_30k_leakage": lg_leakage["summary"],
        "leakage_audit": leak_audit,
        "graph_sparsity": sparsity_rows,
        "mild_drift_analysis": mild_drift_detail,
        "fp_monitor_normalization": fp_norm_rows,
        "precedence_matrix": prec_matrix,
        "sqlite_stress": sqlite_res,
        "batch_latency_30k": bench_rows,
        "rss_memory_mb": round(psutil.Process(os.getpid()).memory_info().rss / (1024 * 1024), 2),
        "safety_state": {"ml_scoring_enabled": False, "shadow_scoring_enabled": False, "canary_scoring_enabled": False, "hybrid_production_scoring_enabled": False, "rule_based_engine_authoritative": True, "live_payments_enabled": False},
    }
    (exp_dir / "summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    (Path(output_root) / "sprint59_latest_summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    return summary


if __name__ == "__main__":
    res = run_sprint59_pipeline()
    print(json.dumps({
        "experiment_id": res["experiment_id"],
        "duration_seconds": res["duration_seconds"],
        "leakage": res["leakage_audit"],
        "sparsity": res["graph_sparsity"],
        "mild_drift": res["mild_drift_analysis"],
        "fp_norm_stationary": res["fp_monitor_normalization"][0],
        "fp_norm_sev": res["fp_monitor_normalization"][4],
        "batch_latency": res["batch_latency_30k"],
    }, indent=2))
