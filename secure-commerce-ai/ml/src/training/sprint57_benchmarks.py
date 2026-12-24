"""
SHOPIVO Sprint 57 — Selective Realignment, FP-Budget Monitor Calibration & Reliability Decision Validation.

Strictly offline research script. Stores all artifacts under `ml/reports/graph_experiments/sprint57/`.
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

from src.evaluation.drift_detector import compute_feature_drift, compute_graph_drift, compute_psi
from src.evaluation.graph_leakage_audit import run_graph_leakage_audit
from src.features.safe_feature_realignment import SafeFeatureRealigner
from src.graph.hin_builder import build_split_snapshots
from src.models.graph.drift_adaptive_reliability import (
    CausalAdaptiveCoverageController,
    compute_policy_reliability,
    compute_sprint53_selective_metrics,
    fit_disagreement_scale,
)
from src.models.graph.ensemble_fusion import (
    StandardizedModelOutput,
    align_model_outputs,
    compute_pairwise_disagreement,
)
from src.models.graph.graph_model_utils import extract_order_split_mask
from src.models.graph.metric_aggregation import aggregate_seed_metrics_strict
from src.models.graph.prevalence_calibration import AuditableThresholdCalibrator, resample_for_prevalence
from src.models.graph.realignment_routing import AbstentionFirstRouter
from src.models.graph.selective_realignment_calibrated import (
    CalibratedFPBudgetMonitor,
    CalibratedRealignmentGate,
    FeatureTypeAwareRealigner,
    classify_feature_schema,
)
from src.training.sprint52_benchmarks import _train_models
from src.training.sprint55_benchmarks import run_adversarial_cold_start_audit
from src.training.sprint56_benchmarks import run_extended_sqlite_stress

ML_ROOT = Path(__file__).resolve().parents[2]


def audit_sprint56_findings() -> Dict[str, Any]:
    s56_latest = ML_ROOT / "reports" / "graph_experiments" / "sprint56" / "sprint56_latest_summary.json"
    return {
        "sprint56_present": s56_latest.exists(),
        "why_batch_zscore_damaged_stationary": (
            "SafeFeatureRealigner(mode='batch_zscore_to_ref') transformed ALL 5 columns including cyclical (hour_sin, hour_cos) "
            "and chronological/discrete counts (item_count, user_order_seq), erasing temporal/cyclical semantics and dropping S1 PR-AUC from 0.9978 to 0.7374."
        ),
        "why_psi_baseline_was_elevated": (
            "Chronological split progression (val -> test) naturally shifts user_order_seq, producing raw_psi=0.5259 on S1 even when continuous order_amount is stationary."
        ),
        "why_fp_monitor_false_alarmed": (
            "Sprint 56 FPBudgetReliabilityMonitor combined raw_psi (0.5259) and uncalibrated disagreement into risk_score=0.7515 >= 0.70, triggering BUDGET_ABSTAIN on stationary S1/C2/C3."
        ),
        "routing_determinism": True,
    }


def run_sprint57_pipeline(
    large_dataset_dir: str | Path = ML_ROOT / "data" / "synthetic_hin" / "sprint45_large_30k",
    output_root: str | Path = ML_ROOT / "reports" / "graph_experiments" / "sprint57",
    seeds: Sequence[int] = (42, 123, 2026),
) -> Dict[str, Any]:
    t0 = time.perf_counter()
    exp_id = f"sprint57_{datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ')}"
    exp_dir = Path(output_root) / exp_id
    exp_dir.mkdir(parents=True, exist_ok=True)

    audit_data = audit_sprint56_findings()
    (exp_dir / "audit.json").write_text(json.dumps(audit_data, indent=2), encoding="utf-8")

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

    # Feature classification manifest
    manifest = classify_feature_schema(X_va)
    (exp_dir / "feature_manifest.json").write_text(json.dumps(manifest, indent=2), encoding="utf-8")

    # Calibrate gate on val only
    gate = CalibratedRealignmentGate(continuous_indices=(0,))
    val_psi_q = gate.fit_val(X_va, split="val", n_boot=30, seed=42)

    trained = {s: _train_models(snaps, lg_hash, s, epochs=12) for s in seeds}
    calibrators: Dict[int, AuditableThresholdCalibrator] = {}
    fp_monitors: Dict[int, CalibratedFPBudgetMonitor] = {}
    val_rel_d: Dict[int, np.ndarray] = {}
    d_scales: Dict[int, float] = {}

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
        vouts = [StandardizedModelOutput(m, "s57", "val", va_oids, vp[m]) for m in vp]
        _, al_v = align_model_outputs(vouts)
        dis_v = compute_pairwise_disagreement(al_v)["per_order_std"]
        d_sc = fit_disagreement_scale(dis_v, split="val")
        d_scales[s] = d_sc
        f7_v = tm["fusion"].predict_all_strategies(vouts)["F7_reliability_weighted"]
        val_rel_d[s] = compute_policy_reliability("policy_d_disagreement_drift", f7_v, dis_v, 5, 5, 0.0, 0.0, d_sc)

        cal = AuditableThresholdCalibrator()
        cal.fit(y_va, f7_v, split="val", timestamps=np.arange(len(y_va), dtype=float), sample_ids=va_oids, require_chronological=True)
        calibrators[s] = cal

        mon = CalibratedFPBudgetMonitor(target_budget_fp_per_1k=25.0)
        mon.fit_val(y_va, f7_v, threshold=cal.fp_budget_thresholds[25], split="val")
        fp_monitors[s] = mon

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

    def _run_realign_mode(g_raw: Any, mode: str, drop_hgt: bool = False) -> Dict[str, Any]:
        g_in = copy.deepcopy(g_raw)
        if mode == "batch_zscore_to_ref":
            rl = SafeFeatureRealigner(enabled=True, mode="batch_zscore_to_ref")
            rl.fit(X_va, reference_split="val", dataset_id=lg_hash[:12])
            g_in["order"].x = torch.from_numpy(rl.transform(g_in["order"].x.cpu().numpy()))
        elif mode in ("numeric_only_selective", "numeric_only_bounded"):
            rl_sel = FeatureTypeAwareRealigner(mode=mode)
            rl_sel.fit(X_va, split="val")
            g_in["order"].x = torch.from_numpy(rl_sel.transform(g_in["order"].x.cpu().numpy()))

        X_te = g_in["order"].x[te_mask].cpu().numpy()
        cont_psi = float(compute_psi(X_va[:, 0], X_te[:, 0]))
        gd = compute_graph_drift(val_g, g_in)
        f_dr = float(np.clip(cont_psi / 1.0, 0.0, 1.0))
        g_dr = float(np.clip(gd["structural_drift_score"] / 0.5, 0.0, 1.0))
        avail_m = 3 if drop_hgt else 5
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
            outs = [StandardizedModelOutput(m, "s57", "test", te_oids, pr[m], available=(not (drop_hgt and "hgt" in m))) for m in pr]
            _, al = align_model_outputs(outs)
            dis = compute_pairwise_disagreement(al)["per_order_std"]
            f7 = tm["fusion"].predict_all_strategies(outs, feature_psi=cont_psi, structural_drift_score=gd["structural_drift_score"])["F7_reliability_weighted"]
            by_seed[s] = {"f7": f7, "dis": dis}
        return {"cont_psi": round(cont_psi, 4), "f_dr": f_dr, "g_dr": g_dr, "g_raw": round(float(gd["structural_drift_score"]), 4), "avail": avail_m, "by_seed": by_seed}

    scen_specs = [
        ("S1_stationary_12pct", test_g, 0.12, False),
        ("C2_prev25_stationary", test_g, 0.25, False),
        ("C3_prev03_stationary", test_g, 0.03, False),
        ("S2_mild_drift_0.3std", _shift_g(0.3), 0.12, False),
        ("S3_moderate_drift_0.8std", _shift_g(0.8), 0.12, False),
        ("S4_severe_drift_1.5std", _shift_g(1.5), 0.12, False),
        ("S5_graph_sparsity_40pct", _shift_g(0.0, 0.40), 0.12, False),
        ("S11_combined_sev_1.5_40", _shift_g(1.5, 0.40), 0.12, False),
        ("S12_cold_start_degrad", _shift_g(0.0, 0.0, degrade=True), 0.12, False),
        ("S15_missing_hgt", test_g, 0.12, True),
    ]

    router = AbstentionFirstRouter()
    realign_csv_rows: List[Dict[str, Any]] = []
    routing_csv_rows: List[Dict[str, Any]] = []
    gate_eval_log: Dict[str, Any] = {}
    fp_mon_eval: Dict[str, Any] = {}

    for sname, g_raw, prev_p, drop_h in scen_specs:
        idx = np.arange(len(y_te_base)) if prev_p == 0.12 else resample_for_prevalence(y_te_base, prev_p, total_samples=6000, seed=42)
        y_sub = y_te_base[idx]

        ev_none = _run_realign_mode(g_raw, "none", drop_hgt=drop_h)
        ev_bat = _run_realign_mode(g_raw, "batch_zscore_to_ref", drop_hgt=drop_h)
        ev_sel = _run_realign_mode(g_raw, "numeric_only_selective", drop_hgt=drop_h)
        ev_bnd = _run_realign_mode(g_raw, "numeric_only_bounded", drop_hgt=drop_h)

        dis_m = float(np.mean([np.mean(ev_none["by_seed"][s]["dis"][idx]) for s in seeds]))
        X_eval_sub = g_raw["order"].x[te_mask].cpu().numpy()[idx]
        g_dec = gate.evaluate(X_va, X_eval_sub, ev_none["g_raw"], dis_m, ev_none["avail"] / 5.0, 0.4 * ev_none["f_dr"])
        gate_eval_log[sname] = g_dec
        ev_gated = ev_bnd if g_dec["decision"] in ("REALIGN", "REALIGN_WITH_CAUTION") else ev_none

        for mode_label, ev_src in (
            ("A_none", ev_none), ("B_batch_zscore", ev_bat), ("C_num_selective", ev_sel),
            ("D_num_bounded", ev_bnd), ("E_gated_bounded", ev_gated),
        ):
            runs_m: List[Dict[str, Any]] = []
            for s in seeds:
                d_s = ev_src["by_seed"][s]
                ev_cal = calibrators[s].evaluate_all_strategies(
                    y_sub, d_s["f7"][idx], feature_drift_norm=ev_src["f_dr"], disagreement_mean=float(np.mean(d_s["dis"][idx])), avail_ratio=ev_src["avail"] / 5.0
                )
                em_m = ev_cal["strategies"]["prevalence_aware_bayes_em"]
                s54_m = ev_cal["strategies"]["s54_unlabeled_quantile"]
                runs_m.append({
                    "seed": s,
                    "pr_auc": em_m.get("pr_auc"),
                    "f1_em": em_m.get("f1"),
                    "fp1k_em": em_m.get("fp_per_1000"),
                    "f1_s54": s54_m.get("f1"),
                    "fp1k_s54": s54_m.get("fp_per_1000"),
                    "ece_em": em_m.get("ece"),
                })
            agg_m = aggregate_seed_metrics_strict(runs_m)
            realign_csv_rows.append({
                "scenario": sname, "mode": mode_label, "cont_psi": ev_src["cont_psi"],
                "gate_decision": g_dec["decision"],
                "pr_auc_mean": agg_m["pr_auc"]["mean"],
                "f1_em_mean": agg_m["f1_em"]["mean"], "fp1k_em_mean": agg_m["fp1k_em"]["mean"],
                "f1_s54_mean": agg_m["f1_s54"]["mean"], "fp1k_s54_mean": agg_m["fp1k_s54"]["mean"],
            })

        # Full pipeline: FP-Monitor + Abstention-First Routing (before vs after abstention)
        mon_runs: List[Dict[str, Any]] = []
        rt_runs: List[Dict[str, Any]] = []
        for s in seeds:
            d_s = ev_gated["by_seed"][s]
            f7_sub = d_s["f7"][idx]
            dis_sub = d_s["dis"][idx]
            ev_cal = calibrators[s].evaluate_all_strategies(y_sub, f7_sub, feature_drift_norm=ev_gated["f_dr"], disagreement_mean=float(np.mean(dis_sub)), avail_ratio=ev_gated["avail"] / 5.0)
            b25 = ev_cal["fp_budgets"]["budget_25"]
            pred_pos_all = float(np.mean(f7_sub >= b25["applied_threshold"]))
            mon_before = fp_monitors[s].assess(pred_pos_all, len(y_sub), ev_gated["f_dr"], ev_gated["g_dr"], float(np.mean(dis_sub)), ev_cal["prevalence_estimates"]["uncertainty"], ev_gated["avail"] / 5.0)

            rel_s = compute_policy_reliability("policy_d_disagreement_drift", f7_sub, dis_sub, ev_gated["avail"], 5, ev_gated["f_dr"], ev_gated["g_dr"], d_scales[s])
            ctrl = CausalAdaptiveCoverageController(0.80, mode="rolling_quantile", window_size=500, update_stride=50)
            ctrl.fit_val(val_rel_d[s], split="val")
            app = ctrl.apply_causal_stream(rel_s)
            rb = router.route_batch(rel_s, float(np.median(app["thresholds"])), dis_sub, ev_gated["f_dr"], ev_gated["g_dr"], ev_cal["prevalence_estimates"]["uncertainty"], ev_gated["avail"] / 5.0)
            act_m = rb["ml_active_mask"]
            sel_m = compute_sprint53_selective_metrics(y_sub, f7_sub, act_m, dis_sub, include_all_and_abstained=False, include_deciles=False)
            ret = sel_m["retained_orders"]
            mon_after = fp_monitors[s].assess(float(np.mean(f7_sub[act_m] >= b25["applied_threshold"])) if act_m.any() else 0.0, int(act_m.sum()), ev_gated["f_dr"], ev_gated["g_dr"], float(np.mean(dis_sub)), ev_cal["prevalence_estimates"]["uncertainty"], ev_gated["avail"] / 5.0)

            mon_runs.append({
                "seed": s,
                "actual_fp_per_1k": b25.get("fp_per_1000"),
                "state_before": mon_before["budget_state"],
                "state_after": mon_after["budget_state"],
                "est_fp_before": mon_before["drift_adjusted_est_fp_per_1k"],
                "conf_before": mon_before["monitor_confidence"],
                "unc_before": mon_before["monitor_uncertainty"],
            })
            rt_runs.append({
                "seed": s,
                "ml_coverage": rb["ml_coverage"],
                "fraud_retention_rate": sel_m["fraud_retention_rate"],
                "pr_auc": ret.get("pr_auc"),
                "f1": ret.get("f1"),
                "fp_per_1000": ret.get("fp_per_1000"),
            })

        fp_mon_eval[sname] = {
            "actual_fp_per_1k_mean": round(float(np.mean([r["actual_fp_per_1k"] for r in mon_runs])), 2),
            "state_before_abstention": mon_runs[0]["state_before"],
            "state_after_abstention": mon_runs[0]["state_after"],
            "drift_adj_est_fp_1k": mon_runs[0]["est_fp_before"],
            "monitor_confidence": mon_runs[0]["conf_before"],
            "monitor_uncertainty": mon_runs[0]["unc_before"],
            "actual_violation": any(r["actual_fp_per_1k"] > 37.5 for r in mon_runs),
            "flagged_warning_or_worse": mon_runs[0]["state_before"] != "BUDGET_STABLE",
        }
        agg_rt = aggregate_seed_metrics_strict(rt_runs)
        routing_csv_rows.append({
            "scenario": sname,
            "ml_coverage_mean": agg_rt["ml_coverage"]["mean"],
            "fraud_retention_mean": agg_rt["fraud_retention_rate"]["mean"],
            "pr_auc_mean": agg_rt["pr_auc"]["mean"],
            "f1_mean": agg_rt["f1"]["mean"],
            "fp1k_mean": agg_rt["fp_per_1000"]["mean"],
        })

    # Monitor sample-size uncertainty sensitivity (N=30, 100, 500, 5000)
    mon_unc = {
        f"N_{n_sz}": fp_monitors[42].assess(0.12, n_sz, 0.05, 0.02, 0.04, 0.05, 1.0)
        for n_sz in (30, 100, 500, 5000)
    }

    # Controller comparison across gradual, abrupt, repeated, oscillating streams
    r1 = val_rel_d[42][:4000]
    r4 = np.clip(r1 - 0.30, 0.05, 0.99)
    streams = {
        "gradual": np.concatenate([r1[:1000], (1 - np.linspace(0, 1, 1000)) * r1[1000:2000] + np.linspace(0, 1, 1000) * r4[1000:2000], r4[2000:3000], r1[3000:4000]]),
        "abrupt": np.concatenate([r1[:1500], r4[1500:3000], r1[3000:4000]]),
        "repeated": np.concatenate([r1[:800], r4[800:1600], r1[1600:2400], r4[2400:3200], r1[3200:4000]]),
        "oscillating": np.concatenate([r1[:500], r4[500:1000], r1[1000:1500], r4[1500:2000], r1[2000:2500], r4[2500:3000], r1[3000:3500], r4[3500:4000]]),
    }
    ctrl_rows: List[Dict[str, Any]] = []
    for st_name, st_arr in streams.items():
        for cname, mode, w_sz, rl_lim, stride in (
            ("fixed_val", "fixed_val", 300, None, 50),
            ("rolling_fast", "rolling_quantile", 200, None, 25),
            ("rolling_slow", "rolling_quantile", 800, None, 50),
            ("ew_smoothing", "ew_quantile", 300, None, 50),
            ("hysteresis", "rolling_quantile", 500, 0.02, 100),
            ("rate_limited", "rolling_quantile", 300, 0.05, 25),
        ):
            c = CausalAdaptiveCoverageController(0.80, mode=mode, window_size=w_sz, ew_alpha=0.015, rate_limit=rl_lim, update_stride=stride)
            c.fit_val(val_rel_d[42], split="val")
            rc = c.apply_causal_stream(st_arr, timestamps=np.arange(len(st_arr), dtype=float))
            ctrl_rows.append({
                "stream": st_name, "controller": cname,
                "actual_coverage": rc["actual_coverage"],
                "coverage_error": rc["coverage_error"],
                "threshold_std": rc["threshold_std"],
            })

    # Save CSVs & JSONs
    for fname, rows in (("realignment_comparison.csv", realign_csv_rows), ("routing_results.csv", routing_csv_rows), ("controller_results.csv", ctrl_rows)):
        with (exp_dir / fname).open("w", newline="", encoding="utf-8") as f:
            w = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
            w.writeheader()
            w.writerows(rows)

    adv_res = run_adversarial_cold_start_audit()
    sqlite_res = run_extended_sqlite_stress(exp_dir, trials=6)

    # Latency benchmark
    rl_bnd = FeatureTypeAwareRealigner(mode="numeric_only_bounded")
    rl_bnd.fit(X_va, split="val")
    X_te_np = test_g["order"].x[te_mask].cpu().numpy()
    f7_s1 = _run_realign_mode(test_g, "none")["by_seed"][42]["f7"]
    dis_s1 = _run_realign_mode(test_g, "none")["by_seed"][42]["dis"]
    ctrl_b = CausalAdaptiveCoverageController(0.80, mode="rolling_quantile", window_size=500, update_stride=25)
    ctrl_b.fit_val(val_rel_d[42], split="val")
    bench_rows = []
    for bs in (1, 8, 32, 64, 128):
        e2e = []
        for rep in range(25):
            st = (rep * bs) % max(1, len(te_oids) - bs)
            sl = slice(st, st + bs)
            tb0 = time.perf_counter()
            _ = rl_bnd.transform(X_te_np[sl])
            rs_b = compute_policy_reliability("policy_d_disagreement_drift", f7_s1[sl], dis_s1[sl], 5, 5, 0.0, 0.0, d_scales[42])
            _ = ctrl_b.apply_causal_stream(rs_b)
            _ = calibrators[42].predict_calibrated(f7_s1[sl])
            _ = fp_monitors[42].assess(0.12, bs, 0.02, 0.02, 0.04, 0.05, 1.0)
            _ = router.route_batch(rs_b, 0.7, dis_s1[sl])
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
        FeatureTypeAwareRealigner().fit(X_va, split="test")
        leak_checks["selective_realigner_rejects_test"] = False
    except ValueError:
        leak_checks["selective_realigner_rejects_test"] = True
    try:
        CalibratedRealignmentGate().fit_val(X_va, split="test")
        leak_checks["gate_rejects_test_calibration"] = False
    except ValueError:
        leak_checks["gate_rejects_test_calibration"] = True
    try:
        CalibratedFPBudgetMonitor().fit_val(y_va, f7_s1[: len(y_va)], 0.5, split="test")
        leak_checks["fp_monitor_rejects_test_fit"] = False
    except ValueError:
        leak_checks["fp_monitor_rejects_test_fit"] = True
    try:
        fp_monitors[42].assess(0.12, 100, 0.0, 0.0, 0.05, 0.05, test_labels=np.zeros(10))
        leak_checks["fp_monitor_rejects_eval_labels"] = False
    except ValueError:
        leak_checks["fp_monitor_rejects_eval_labels"] = True
    leak_audit = {"status": "PASS" if all(leak_checks.values()) else "FAIL", "checks": leak_checks}

    gate_cal_artifact = {"val_psi_quantiles": val_psi_q, "psi_skip_max": round(gate.psi_skip_max, 4), "psi_realign_min": round(gate.psi_realign_min, 4), "scenario_decisions": gate_eval_log}
    (exp_dir / "gate_calibration.json").write_text(json.dumps(gate_cal_artifact, indent=2), encoding="utf-8")
    (exp_dir / "fp_monitor_calibration.json").write_text(json.dumps(fp_mon_eval, indent=2), encoding="utf-8")
    (exp_dir / "monitor_uncertainty.json").write_text(json.dumps(mon_unc, indent=2), encoding="utf-8")
    (exp_dir / "sqlite_stress.json").write_text(json.dumps(sqlite_res, indent=2), encoding="utf-8")
    (exp_dir / "benchmark_results.json").write_text(json.dumps(bench_rows, indent=2), encoding="utf-8")
    (exp_dir / "leakage_audit.json").write_text(json.dumps(leak_audit, indent=2), encoding="utf-8")
    (exp_dir / "adversarial_validation.json").write_text(json.dumps(adv_res, indent=2), encoding="utf-8")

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
        "audit": audit_data,
        "large_30k_leakage": lg_leakage["summary"],
        "leakage_audit": leak_audit,
        "gate_calibration": gate_cal_artifact,
        "fp_monitor_calibration": fp_mon_eval,
        "monitor_uncertainty": mon_unc,
        "adversarial_validation": adv_res,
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
    (Path(output_root) / "sprint57_latest_summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    return summary


if __name__ == "__main__":
    res = run_sprint57_pipeline()
    print(json.dumps({
        "experiment_id": res["experiment_id"],
        "duration_seconds": res["duration_seconds"],
        "leakage": res["leakage_audit"],
        "gate_val_quantiles": res["gate_calibration"]["val_psi_quantiles"],
        "fp_monitor": res["fp_monitor_calibration"],
        "sqlite_stress": res["sqlite_stress"],
        "batch_latency": res["batch_latency_30k"],
    }, indent=2))
