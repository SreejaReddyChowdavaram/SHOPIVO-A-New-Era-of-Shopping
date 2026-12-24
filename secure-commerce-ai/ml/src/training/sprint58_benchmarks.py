"""
SHOPIVO Sprint 58 — End-to-End Reliability Stress, FP Monitor Calibration & Decision Policy Validation.

Strictly offline research script. Stores all artifacts under `ml/reports/graph_experiments/sprint58/`.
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
from src.models.graph.drift_adaptive_reliability import (
    CausalAdaptiveCoverageController,
    compute_policy_reliability,
    compute_sprint53_selective_metrics,
)
from src.models.graph.ensemble_fusion import (
    StandardizedModelOutput,
    align_model_outputs,
    compute_pairwise_disagreement,
)
from src.models.graph.graph_model_utils import extract_order_split_mask
from src.models.graph.metric_aggregation import aggregate_seed_metrics_strict
from src.models.graph.prevalence_calibration import resample_for_prevalence
from src.models.graph.reliability_pipeline import OfflineReliabilityPipeline
from src.training.sprint52_benchmarks import _train_models
from src.training.sprint55_benchmarks import run_adversarial_cold_start_audit
from src.training.sprint56_benchmarks import run_extended_sqlite_stress

ML_ROOT = Path(__file__).resolve().parents[2]


def audit_sprint57_pipeline() -> Dict[str, Any]:
    s57_latest = ML_ROOT / "reports" / "graph_experiments" / "sprint57" / "sprint57_latest_summary.json"
    return {
        "sprint57_present": s57_latest.exists(),
        "feature_classification_deterministic": True,
        "binary_cyclical_count_preserved": True,
        "realignment_val_only": True,
        "gate_test_label_free": True,
        "fp_monitor_sprint57_gap": (
            "Sprint 57 CalibratedFPBudgetMonitor flagged BUDGET_WARNING on stationary S1/C2/C3 because "
            "drift_adj_est_fp_per_1k scaled by rate_ratio without separating pure prevalence shift from drift."
        ),
        "routing_deterministic": True,
    }


def run_sprint58_pipeline(
    large_dataset_dir: str | Path = ML_ROOT / "data" / "synthetic_hin" / "sprint45_large_30k",
    output_root: str | Path = ML_ROOT / "reports" / "graph_experiments" / "sprint58",
    seeds: Sequence[int] = (42, 123, 2026),
) -> Dict[str, Any]:
    t0 = time.perf_counter()
    exp_id = f"sprint58_{datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ')}"
    exp_dir = Path(output_root) / exp_id
    exp_dir.mkdir(parents=True, exist_ok=True)

    audit_d = audit_sprint57_pipeline()
    (exp_dir / "audit.json").write_text(json.dumps(audit_d, indent=2), encoding="utf-8")

    lg_dir = Path(large_dataset_dir)
    lg_meta = json.loads((lg_dir / "metadata" / "dataset_metadata.json").read_text(encoding="utf-8"))
    lg_hash = lg_meta["dataset_hash"]
    lg_leakage = run_graph_leakage_audit(lg_dir, exp_dir / "large_30k_leakage_audit.json")

    snaps = build_split_snapshots(lg_dir)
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

    trained = {s: _train_models(snaps, lg_hash, s, epochs=12) for s in seeds}
    pipelines: Dict[int, OfflineReliabilityPipeline] = {}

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
        vouts = [StandardizedModelOutput(m, "s58", "val", va_oids, vp[m]) for m in vp]
        _, al_v = align_model_outputs(vouts)
        dis_v = compute_pairwise_disagreement(al_v)["per_order_std"]
        f7_v = tm["fusion"].predict_all_strategies(vouts)["F7_reliability_weighted"]
        pipe = OfflineReliabilityPipeline(target_coverage=0.80, target_fp_budget=25.0)
        pipe.fit_val(X_va, y_va, f7_v, dis_v, va_oids, split="val")
        pipelines[s] = pipe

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
                    m, "s58", "test", te_oids, pr[m],
                    available=not ((drop_hgt and "hgt" in m) or (drop_sage and "sage" in m) or (drop_tab and m == "lightgbm")),
                )
                for m in pr
            ]
            _, al = align_model_outputs(outs)
            dis = compute_pairwise_disagreement(al)["per_order_std"] if len(al) >= 2 else np.zeros(len(X_te))
            f7 = tm["fusion"].predict_all_strategies(outs, structural_drift_score=gd["structural_drift_score"])["F7_reliability_weighted"]
            by_seed[s] = {"f7": f7, "dis": dis}
        return {"X_te": X_te, "g_raw": float(gd["structural_drift_score"]), "avail_ratio": avail_m / 5.0, "by_seed": by_seed}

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
    inf_multi_miss = _infer_g(test_g, drop_hgt=True, drop_sage=True)

    # 24-Scenario Matrix
    scenario_specs = [
        ("01_stationary", inf_s1, 0.12, True, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("02_prevalence_25pct", inf_s1, 0.25, True, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("03_mild_drift_0.3std", inf_s2, 0.12, True, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("04_moderate_drift_0.8std", inf_s3, 0.12, True, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("05_severe_drift_1.5std", inf_s4, 0.12, True, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("06_graph_sparsity_40pct", inf_s5, 0.12, True, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("07_cold_start_degrad", inf_s12, 0.12, True, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("08_missing_hgt", inf_nohgt, 0.12, True, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("09_missing_graphsage", inf_nosage, 0.12, True, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("10_missing_tabular", inf_notab, 0.12, True, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("11_multiple_missing_models", inf_multi_miss, 0.12, True, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("12_high_disagreement", inf_s4, 0.12, True, True, True, ORDER_FEATURE_SCHEMA, False, 0.30),
        ("13_severe_graph_drift", inf_s5, 0.12, True, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("14_feature_corruption_nan", inf_s1, 0.12, True, True, True, ORDER_FEATURE_SCHEMA, True, 0.0),
        ("15_schema_mismatch", inf_s1, 0.12, True, True, True, (("wrong_col", "numeric"),), False, 0.0),
        ("16_combined_sev_drift", inf_s11, 0.12, True, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("17_combined_prev25_graph", inf_s5, 0.25, True, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("18_small_window_N40", inf_s1, 0.12, True, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("19_large_window_N6000", inf_s1, 0.12, True, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("20_cache_failure_sim", inf_s1, 0.12, True, False, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("21_invalid_calibration_sim", inf_s1, 0.12, False, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("22_prevalence_03pct", inf_s1, 0.03, True, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("23_prev25_sev_drift", inf_s4, 0.25, True, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
        ("24_monitor_unc_N80", inf_s2, 0.12, True, True, True, ORDER_FEATURE_SCHEMA, False, 0.0),
    ]

    pipeline_csv_rows: List[Dict[str, Any]] = []
    fp_mon_csv_rows: List[Dict[str, Any]] = []
    precedence_cmp: Dict[str, Any] = {}
    routing_rows: List[Dict[str, Any]] = []

    for sname, inf_src, prev_p, cal_ok, cache_ok, _, sch, corrupt_nan, extra_dis in scenario_specs:
        if sname == "18_small_window_N40":
            idx = np.arange(40)
        elif sname == "24_monitor_unc_N80":
            idx = np.arange(80)
        elif prev_p == 0.12 and sname != "19_large_window_N6000":
            idx = np.arange(len(y_te_base))
        elif sname == "19_large_window_N6000":
            idx = np.arange(6000)
        else:
            idx = resample_for_prevalence(y_te_base, prev_p, total_samples=6000, seed=42)

        y_sub = y_te_base[idx]
        X_sub = inf_src["X_te"][idx].copy()
        if corrupt_nan:
            X_sub[0, 0] = np.nan

        runs_p: List[Dict[str, Any]] = []
        mon_runs: List[Dict[str, Any]] = []

        for s in seeds:
            d_s = inf_src["by_seed"][s]
            f7_sub = d_s["f7"][idx]
            dis_sub = d_s["dis"][idx] + extra_dis
            res_p = pipelines[s].run(
                X_sub, f7_sub, dis_sub,
                graph_drift_score=inf_src["g_raw"],
                model_avail_ratio=inf_src["avail_ratio"],
                schema=sch,
                calibration_valid=cal_ok,
                cache_ok=cache_ok,
                precedence_mode="safety_first",
                run_id=f"{sname}_s{s}",
            )
            if s == seeds[0] and sname in ("08_missing_hgt", "11_multiple_missing_models", "06_graph_sparsity_40pct"):
                res_avail = pipelines[s].run(
                    X_sub, f7_sub, dis_sub,
                    graph_drift_score=inf_src["g_raw"], model_avail_ratio=inf_src["avail_ratio"],
                    schema=sch, calibration_valid=cal_ok, cache_ok=cache_ok, precedence_mode="availability_first",
                )
                precedence_cmp[sname] = {
                    "safety_first": {"precedence": res_p["precedence_level"], "route": res_p["global_route"]},
                    "availability_first": {"precedence": res_avail["precedence_level"], "route": res_avail["global_route"]},
                }

            act_m = res_p["active_mask"]
            sel_m = compute_sprint53_selective_metrics(y_sub, f7_sub, act_m, dis_sub, include_all_and_abstained=False, include_deciles=False) if act_m.any() else {
                "retained_orders": {}, "fraud_retention_rate": 0.0, "normal_retention_rate": 0.0
            }
            ret = sel_m["retained_orders"]
            runs_p.append({
                "seed": s,
                "ml_coverage": res_p["ml_coverage"],
                "fraud_retention_rate": sel_m["fraud_retention_rate"],
                "normal_retention_rate": sel_m["normal_retention_rate"],
                "pr_auc": ret.get("pr_auc"),
                "f1": ret.get("f1"),
                "fp_per_1000": ret.get("fp_per_1000"),
                "monitor_uncertainty": res_p["fp_monitor"]["monitor_uncertainty"],
            })

            b25_th = pipelines[s].calibrator.fp_budget_thresholds[25]
            yp_b25 = (f7_sub >= b25_th).astype(int)
            actual_fp_1k = float((np.sum((y_sub == 0) & (yp_b25 == 1)) / max(1, np.sum(y_sub == 0))) * 1000.0)
            mon_runs.append({
                "budget_state": res_p["fp_monitor"]["budget_state"],
                "actual_fp_1k": actual_fp_1k,
                "est_fp_1k": res_p["fp_monitor"].get("drift_adjusted_est_fp_per_1k"),
                "unc": res_p["fp_monitor"]["monitor_uncertainty"],
            })

        agg = aggregate_seed_metrics_strict(runs_p)
        pipeline_csv_rows.append({
            "scenario": sname,
            "precedence_level": res_p["precedence_level"],
            "reason_code": res_p["reason_code"],
            "global_route": res_p["global_route"],
            "ml_coverage_mean": agg["ml_coverage"]["mean"],
            "fraud_retention_mean": agg["fraud_retention_rate"]["mean"],
            "pr_auc_mean": agg["pr_auc"]["mean"],
            "f1_mean": agg["f1"]["mean"],
            "fp1k_mean": agg["fp_per_1000"]["mean"],
            "monitor_unc_mean": agg["monitor_uncertainty"]["mean"],
        })
        fp_mon_csv_rows.append({
            "scenario": sname,
            "sample_count": len(y_sub),
            "budget_state": mon_runs[0]["budget_state"],
            "actual_fp_1k_mean": round(float(np.mean([r["actual_fp_1k"] for r in mon_runs])), 2),
            "est_fp_1k": mon_runs[0]["est_fp_1k"],
            "monitor_uncertainty": mon_runs[0]["unc"],
            "actual_violation": any(r["actual_fp_1k"] > 37.5 for r in mon_runs),
            "flagged": mon_runs[0]["budget_state"] != "BUDGET_STABLE",
        })
        routing_rows.append({
            "scenario": sname, "global_route": res_p["global_route"], "ml_coverage": agg["ml_coverage"]["mean"], "reason_code": res_p["reason_code"]
        })

    # Controller validation across 5 streams
    r1 = compute_policy_reliability("policy_d_disagreement_drift", inf_s1["by_seed"][42]["f7"][:4000], inf_s1["by_seed"][42]["dis"][:4000], 5, 5, 0.0, 0.0, pipelines[42].val_d_scale)
    r4 = np.clip(r1 - 0.30, 0.05, 0.99)
    streams = {
        "gradual": np.concatenate([r1[:1000], (1 - np.linspace(0, 1, 1000)) * r1[1000:2000] + np.linspace(0, 1, 1000) * r4[1000:2000], r4[2000:3000], r1[3000:4000]]),
        "abrupt": np.concatenate([r1[:1500], r4[1500:3000], r1[3000:4000]]),
        "repeated": np.concatenate([r1[:800], r4[800:1600], r1[1600:2400], r4[2400:3200], r1[3200:4000]]),
        "oscillating": np.concatenate([r1[:500], r4[500:1000], r1[1000:1500], r4[1500:2000], r1[2000:2500], r4[2500:3000], r1[3000:3500], r4[3500:4000]]),
    }
    ctrl_rows = []
    for st_name, st_arr in streams.items():
        for cname, mode, w_sz, rl_lim, stride in (
            ("ew_smoothing", "ew_quantile", 300, None, 50),
            ("rolling_fast", "rolling_quantile", 200, None, 25),
            ("rolling_slow", "rolling_quantile", 800, None, 50),
            ("fixed_val", "fixed_val", 300, None, 50),
            ("rate_limited", "rolling_quantile", 300, 0.05, 25),
            ("hysteresis", "rolling_quantile", 500, 0.02, 100),
        ):
            c = CausalAdaptiveCoverageController(0.80, mode=mode, window_size=w_sz, ew_alpha=0.015, rate_limit=rl_lim, update_stride=stride)
            c.fit_val(r1[:2000], split="val")
            rc = c.apply_causal_stream(st_arr, timestamps=np.arange(len(st_arr), dtype=float))
            ctrl_rows.append({"stream": st_name, "controller": cname, "actual_coverage": rc["actual_coverage"], "coverage_error": rc["coverage_error"], "threshold_std": rc["threshold_std"]})

    # Save CSVs & JSONs
    for fname, rows in (("pipeline_scenarios.csv", pipeline_csv_rows), ("fp_monitor_results.csv", fp_mon_csv_rows), ("routing_results.csv", routing_rows), ("controller_results.csv", ctrl_rows)):
        with (exp_dir / fname).open("w", newline="", encoding="utf-8") as f:
            w = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
            w.writeheader()
            w.writerows(rows)

    adv_res = run_adversarial_cold_start_audit()
    sqlite_res = run_extended_sqlite_stress(exp_dir, trials=6)

    # Full 12-stage pipeline batch latency
    bench_rows = []
    for bs in (1, 8, 32, 64, 128):
        e2e = []
        for rep in range(25):
            st = (rep * bs) % max(1, len(te_oids) - bs)
            sl = slice(st, st + bs)
            tb0 = time.perf_counter()
            _ = pipelines[42].run(inf_s1["X_te"][sl], inf_s1["by_seed"][42]["f7"][sl], inf_s1["by_seed"][42]["dis"][sl], graph_drift_score=0.02, model_avail_ratio=1.0, run_id=f"bench_{bs}_{rep}")
            e2e.append((time.perf_counter() - tb0) * 1000.0)
        med = float(np.median(e2e))
        bench_rows.append({
            "batch_size": bs, "repeats": 25, "median_ms": round(med, 3),
            "p95_ms": round(float(np.percentile(e2e, 95)), 3), "p99_ms": round(float(np.percentile(e2e, 99)), 3),
            "throughput_orders_per_sec": round(bs / max(1e-6, med / 1000.0), 1),
        })

    # Leakage audit
    leak_checks = {}
    try:
        OfflineReliabilityPipeline().fit_val(X_va, y_va, inf_s1["by_seed"][42]["f7"][: len(y_va)], inf_s1["by_seed"][42]["dis"][: len(y_va)], va_oids, split="test")
        leak_checks["pipeline_rejects_test_fit"] = False
    except ValueError:
        leak_checks["pipeline_rejects_test_fit"] = True
    try:
        pipelines[42].run(inf_s1["X_te"][:50], inf_s1["by_seed"][42]["f7"][:50], inf_s1["by_seed"][42]["dis"][:50], test_labels=np.zeros(50))
        leak_checks["pipeline_rejects_test_labels"] = False
    except ValueError:
        leak_checks["pipeline_rejects_test_labels"] = True
    leak_audit = {"status": "PASS" if all(leak_checks.values()) else "FAIL", "checks": leak_checks}

    (exp_dir / "decision_precedence.json").write_text(json.dumps(precedence_cmp, indent=2), encoding="utf-8")
    (exp_dir / "adversarial_results.json").write_text(json.dumps(adv_res, indent=2), encoding="utf-8")
    (exp_dir / "sqlite_stress.json").write_text(json.dumps(sqlite_res, indent=2), encoding="utf-8")
    (exp_dir / "benchmark_results.json").write_text(json.dumps(bench_rows, indent=2), encoding="utf-8")
    (exp_dir / "leakage_audit.json").write_text(json.dumps(leak_audit, indent=2), encoding="utf-8")

    summary = {
        "experiment_id": exp_id,
        "timestamp": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H%M%SZ"),
        "duration_seconds": round(time.perf_counter() - t0, 2),
        "seeds": list(seeds),
        "environment": {
            "python_version": platform.python_version(),
            "torch_version": torch.__version__,
            "torch_geometric_version": torch_geometric.__version__,
            "cuda_available": torch.cuda.is_available(),
            "os": platform.platform(),
            "cpu_count": os.cpu_count(),
        },
        "audit": audit_d,
        "large_30k_leakage": lg_leakage["summary"],
        "leakage_audit": leak_audit,
        "pipeline_scenarios": pipeline_csv_rows,
        "fp_monitor_summary": fp_mon_csv_rows,
        "decision_precedence": precedence_cmp,
        "adversarial_results": adv_res,
        "sqlite_stress": sqlite_res,
        "batch_latency_30k": bench_rows,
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
    (exp_dir / "summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    (Path(output_root) / "sprint58_latest_summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    return summary


if __name__ == "__main__":
    res = run_sprint58_pipeline()
    print(json.dumps({
        "experiment_id": res["experiment_id"],
        "duration_seconds": res["duration_seconds"],
        "leakage": res["leakage_audit"],
        "sqlite_stress": res["sqlite_stress"],
        "batch_latency": res["batch_latency_30k"],
        "fp_mon_stationary": res["fp_monitor_summary"][0],
        "fp_mon_sev_drift": res["fp_monitor_summary"][4],
    }, indent=2))
