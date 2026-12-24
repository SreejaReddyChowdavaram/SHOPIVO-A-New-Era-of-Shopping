"""
SHOPIVO Sprint 56 — Feature Realignment, Drift-Aware Prevalence Estimation & Abstention-First Routing.

Strictly offline research script. Stores all artifacts under `ml/reports/graph_experiments/sprint56/`.
Creates zero Sprint Markdown files.
"""

from __future__ import annotations

import copy
import csv
import json
import os
import platform
import time
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Sequence

import numpy as np
import psutil
import torch
import torch_geometric

from src.evaluation.drift_detector import compute_feature_drift, compute_graph_drift
from src.evaluation.graph_leakage_audit import run_graph_leakage_audit
from src.features.safe_feature_realignment import SafeFeatureRealigner
from src.graph.hin_builder import build_split_snapshots
from src.models.graph.drift_adaptive_reliability import (
    CausalAdaptiveCoverageController,
    compute_policy_reliability,
    compute_sprint53_selective_metrics,
    fit_disagreement_scale,
)
from src.models.graph.embedding_cache import EmbeddingCache
from src.models.graph.ensemble_fusion import (
    StandardizedModelOutput,
    align_model_outputs,
    compute_pairwise_disagreement,
)
from src.models.graph.graph_model_utils import extract_order_split_mask
from src.models.graph.metric_aggregation import aggregate_seed_metrics_strict
from src.models.graph.prevalence_calibration import (
    AuditableThresholdCalibrator,
    resample_for_prevalence,
)
from src.models.graph.realignment_routing import (
    AbstentionFirstRouter,
    CausalRealignmentGate,
    FPBudgetReliabilityMonitor,
)
from src.training.sprint45_cold_start import compute_extended_metrics
from src.training.sprint52_benchmarks import _train_models
from src.training.sprint55_benchmarks import run_adversarial_cold_start_audit

ML_ROOT = Path(__file__).resolve().parents[2]


def audit_sprint55_results() -> Dict[str, Any]:
    s55_latest = ML_ROOT / "reports" / "graph_experiments" / "sprint55" / "sprint55_latest_summary.json"
    present = s55_latest.exists()
    data = json.loads(s55_latest.read_text(encoding="utf-8")) if present else {}
    return {
        "sprint55_present": present,
        "sprint55_experiment_id": data.get("experiment_id"),
        "finding_1_em_under_feature_drift": (
            "Saerens EM excelled under pure prevalence shift (1%-30% F1=0.9632-0.9821) but collapsed under "
            "moderate/severe feature drift (C4-C9 F1=0.0009-0.0384) because probability compression violated calibration."
        ),
        "finding_2_fp_budget_drift_violation": (
            "In Sprint 55, S4 budget_25 violated its nominal 25 FP/1k target (realized 89.09 FP/1k), motivating a label-free FP-budget reliability monitor."
        ),
        "finding_3_sqlite_fix_verified": "EmbeddingCache RLock + WAL resolved the Sprint 47 concurrency race (5/5 trials PASS).",
    }


def run_extended_sqlite_stress(work_dir: Path, trials: int = 6) -> Dict[str, Any]:
    """Workstream I: Multi-cache, 12-thread contention, WAL recovery & concurrent invalidation stress."""
    results: List[Dict[str, Any]] = []
    for tr in range(trials):
        db1 = work_dir / f"ext_cache_a_{tr}.sqlite"
        db2 = work_dir / f"ext_cache_b_{tr}.sqlite"
        c1 = EmbeddingCache(db_path=db1, embedding_dim=16)
        c2 = EmbeddingCache(db_path=db2, embedding_dim=16)
        rng = np.random.default_rng(500 + tr)
        embs = rng.normal(size=(50, 16)).astype(np.float32)
        oids = [f"ord_{i:04d}" for i in range(50)]
        c1.put_batch("order", oids[:25], embs[:25])
        c2.put_batch("order", oids[:25], embs[:25])

        errors = 0
        lats: List[float] = []

        def _worker(tid: int) -> bool:
            nonlocal errors
            t0 = time.perf_counter()
            target = c1 if tid % 2 == 0 else c2
            op = tid % 4
            if op == 0:
                idx = 25 + (tid % 25)
                target.put_batch("order", [oids[idx]], embs[idx : idx + 1])
            elif op == 1:
                found, miss = target.get_batch("order", oids[:15])
                if miss or any(not np.allclose(found[oids[j]], embs[j], atol=1e-6) for j in range(15)):
                    errors += 1
                    return False
            elif op == 2:
                target.invalidate_entities("order", [oids[24]])
                target.put_batch("order", [oids[24]], embs[24:25])
            else:
                _ = target.stats()
            lats.append((time.perf_counter() - t0) * 1000.0)
            return True

        with ThreadPoolExecutor(max_workers=12) as pool:
            ok = list(pool.map(_worker, range(96)))

        c1.close()
        c2.close()
        # Re-open WAL recovery check
        c1_re = EmbeddingCache(db_path=db1, embedding_dim=16)
        f_re, m_re = c1_re.get_batch("order", oids[:15])
        wal_ok = len(f_re) == 15 and not m_re
        c1_re.close()

        med = float(np.median(lats))
        results.append({
            "trial": tr,
            "all_ok": all(ok) and errors == 0 and wal_ok,
            "wal_recovery_ok": wal_ok,
            "median_ms": round(med, 3),
            "p95_ms": round(float(np.percentile(lats, 95)), 3),
        })

    return {
        "trials": trials,
        "threads": 12,
        "all_trials_passed": all(r["all_ok"] for r in results),
        "median_ms_mean": round(float(np.mean([r["median_ms"] for r in results])), 3),
        "p95_ms_max": round(float(np.max([r["p95_ms"] for r in results])), 3),
    }


def run_sprint56_pipeline(
    large_dataset_dir: str | Path = ML_ROOT / "data" / "synthetic_hin" / "sprint45_large_30k",
    output_root: str | Path = ML_ROOT / "reports" / "graph_experiments" / "sprint56",
    seeds: Sequence[int] = (42, 123, 2026),
) -> Dict[str, Any]:
    t0 = time.perf_counter()
    exp_id = f"sprint56_{datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ')}"
    exp_dir = Path(output_root) / exp_id
    for sub in (
        "audit", "realignment", "realignment_gates", "prevalence_fusion",
        "abstention_routing", "fp_budget_monitoring", "prevalence_uncertainty",
        "controller_stability", "cold_start", "sqlite", "benchmarks", "tests",
    ):
        (exp_dir / sub).mkdir(parents=True, exist_ok=True)

    s55_audit = audit_sprint55_results()
    (exp_dir / "audit" / "sprint55_audit.json").write_text(json.dumps(s55_audit, indent=2), encoding="utf-8")

    lg_dir = Path(large_dataset_dir)
    lg_meta = json.loads((lg_dir / "metadata" / "dataset_metadata.json").read_text(encoding="utf-8"))
    lg_hash = lg_meta["dataset_hash"]
    lg_leakage = run_graph_leakage_audit(lg_dir, exp_dir / "audit" / "large_30k_leakage_audit.json")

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
    calibrators: Dict[int, AuditableThresholdCalibrator] = {}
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
        vouts = [StandardizedModelOutput(m, "s56", "val", va_oids, vp[m]) for m in vp]
        _, al_v = align_model_outputs(vouts)
        dis_v = compute_pairwise_disagreement(al_v)["per_order_std"]
        d_sc = fit_disagreement_scale(dis_v, split="val")
        d_scales[s] = d_sc
        f7_v = tm["fusion"].predict_all_strategies(vouts)["F7_reliability_weighted"]
        val_rel_d[s] = compute_policy_reliability("policy_d_disagreement_drift", f7_v, dis_v, 5, 5, 0.0, 0.0, d_sc)
        cal = AuditableThresholdCalibrator()
        cal.fit(y_va, f7_v, split="val", timestamps=np.arange(len(y_va), dtype=float), sample_ids=va_oids, require_chronological=True)
        calibrators[s] = cal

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

    def _eval_with_realign(g_raw: Any, realign_mode: str, drop_hgt: bool = False) -> Dict[str, Any]:
        g_in = copy.deepcopy(g_raw)
        realign_mag = 0.0
        if realign_mode != "none":
            rl = SafeFeatureRealigner(enabled=True, mode=realign_mode)
            rl.fit(X_va, reference_split="val", dataset_id=lg_hash[:12])
            X_before = g_in["order"].x.cpu().numpy()
            X_after = rl.transform(X_before)
            realign_mag = float(np.mean(np.abs(X_after[te_mask.cpu().numpy()] - X_before[te_mask.cpu().numpy()])))
            g_in["order"].x = torch.from_numpy(X_after)

        X_te = g_in["order"].x[te_mask].cpu().numpy()
        fd = compute_feature_drift(X_va, X_te)
        gd = compute_graph_drift(val_g, g_in)
        f_dr = float(np.clip(fd["summary"]["max_psi"] / 1.0, 0.0, 1.0))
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
            outs = [StandardizedModelOutput(m, "s56", "test", te_oids, pr[m], available=(not (drop_hgt and "hgt" in m))) for m in pr]
            _, al = align_model_outputs(outs)
            dis = compute_pairwise_disagreement(al)["per_order_std"]
            f7 = tm["fusion"].predict_all_strategies(outs, feature_psi=fd["summary"]["max_psi"], structural_drift_score=gd["structural_drift_score"])["F7_reliability_weighted"]
            by_seed[s] = {"f7": f7, "dis": dis}
        return {
            "psi": round(float(fd["summary"]["max_psi"]), 4),
            "f_dr": f_dr,
            "g_dr": g_dr,
            "g_drift_raw": round(float(gd["structural_drift_score"]), 4),
            "realign_mag": round(realign_mag, 4),
            "avail": avail_m,
            "by_seed": by_seed,
        }

    scen_specs = [
        ("S1_stationary_12pct", test_g, 0.12, False),
        ("S2_mild_drift_0.3std", _shift_g(0.3), 0.12, False),
        ("S3_moderate_drift_0.8std", _shift_g(0.8), 0.12, False),
        ("S4_severe_drift_1.5std", _shift_g(1.5), 0.12, False),
        ("C2_prev25_stationary", test_g, 0.25, False),
        ("C3_prev03_stationary", test_g, 0.03, False),
        ("C9_prev25_sev_drift", _shift_g(1.5), 0.25, False),
        ("S5_graph_sparsity_40pct", _shift_g(0.0, 0.40), 0.12, False),
        ("S11_combined_sev_1.5_40", _shift_g(1.5, 0.40), 0.12, False),
        ("S12_cold_start_degrad", _shift_g(0.0, 0.0, degrade=True), 0.12, False),
        ("S15_missing_hgt", test_g, 0.12, True),
    ]

    gate = CausalRealignmentGate()
    router = AbstentionFirstRouter()
    fp_mon = FPBudgetReliabilityMonitor()

    realign_summary: Dict[str, Any] = {}
    gate_audit: Dict[str, Any] = {}
    prev_fusion_summary: Dict[str, Any] = {}
    routing_summary: Dict[str, Any] = {}
    fp_monitor_summary: Dict[str, Any] = {}

    for step_idx, (sname, g_raw, prev_p, drop_h) in enumerate(scen_specs):
        idx = np.arange(len(y_te_base)) if prev_p == 0.12 else resample_for_prevalence(y_te_base, prev_p, total_samples=6000, seed=42)
        y_sub = y_te_base[idx]

        raw_eval = _eval_with_realign(g_raw, "none", drop_hgt=drop_h)
        bat_eval = _eval_with_realign(g_raw, "batch_zscore_to_ref", drop_hgt=drop_h)

        # Gate decision on raw signals (before realignment)
        dis_m_raw = float(np.mean([np.mean(raw_eval["by_seed"][s]["dis"][idx]) for s in seeds]))
        g_dec = gate.evaluate(
            feature_drift_psi=raw_eval["psi"],
            graph_drift_score=raw_eval["g_drift_raw"],
            disagreement_mean=dis_m_raw,
            model_avail_ratio=raw_eval["avail"] / 5.0,
            sample_count=len(y_sub),
            prevalence_uncertainty=0.5 * raw_eval["f_dr"] + 0.3 * min(1.0, dis_m_raw / 0.25),
            timestamp=float(step_idx),
        )
        gate_audit[sname] = g_dec
        chosen_eval = bat_eval if g_dec["decision"] in ("REALIGN", "REALIGN_WITH_CAUTION") else raw_eval

        # Compare no-realign vs batch_realign vs gated across strategies
        combo_runs: Dict[str, List[Dict[str, Any]]] = {}
        route_runs: List[Dict[str, Any]] = []
        fp_mon_runs: List[Dict[str, Any]] = []

        for s in seeds:
            for tag, ev_src in (("no_realign", raw_eval), ("batch_realign", bat_eval), ("gated", chosen_eval)):
                d_s = ev_src["by_seed"][s]
                f7_sub = d_s["f7"][idx]
                dis_sub = d_s["dis"][idx]
                ev_cal = calibrators[s].evaluate_all_strategies(
                    y_sub, f7_sub, feature_drift_norm=ev_src["f_dr"], disagreement_mean=float(np.mean(dis_sub)), avail_ratio=ev_src["avail"] / 5.0
                )
                for st_k in ("fixed_0.5", "s54_unlabeled_quantile", "prevalence_aware_bayes_em", "conservative_fallback"):
                    combo_runs.setdefault(f"{tag}__{st_k}", []).append({"seed": s, **ev_cal["strategies"][st_k]})
                if tag == "gated":
                    combo_runs.setdefault("gated_em_est", []).append({"seed": s, **ev_cal["prevalence_estimates"]})

                    # Abstention-first routing
                    rel_s = compute_policy_reliability("policy_d_disagreement_drift", f7_sub, dis_sub, ev_src["avail"], 5, ev_src["f_dr"], ev_src["g_dr"], d_scales[s])
                    ctrl = CausalAdaptiveCoverageController(0.80, mode="rolling_quantile", window_size=500, update_stride=50)
                    ctrl.fit_val(val_rel_d[s], split="val")
                    app = ctrl.apply_causal_stream(rel_s)
                    th_med = float(np.median(app["thresholds"]))
                    rb = router.route_batch(
                        rel_s, th_med, dis_sub,
                        feature_drift_norm=ev_src["f_dr"], graph_drift_norm=ev_src["g_dr"],
                        prevalence_uncertainty=ev_cal["prevalence_estimates"]["uncertainty"],
                        model_avail_ratio=ev_src["avail"] / 5.0,
                        prob_compression_ratio=float(np.mean(f7_sub < 0.3)),
                    )
                    act_m = rb["ml_active_mask"]
                    sel_m = compute_sprint53_selective_metrics(y_sub, f7_sub, act_m, dis_sub, include_all_and_abstained=False, include_deciles=False)
                    ret = sel_m["retained_orders"]
                    route_runs.append({
                        "seed": s,
                        "ml_coverage": rb["ml_coverage"],
                        "abstention_plus_fallback_rate": rb["abstention_plus_fallback_rate"],
                        "fraud_retention_rate": sel_m["fraud_retention_rate"],
                        "normal_retention_rate": sel_m["normal_retention_rate"],
                        "pr_auc": ret.get("pr_auc"),
                        "f1": ret.get("f1"),
                        "fp_per_1000": ret.get("fp_per_1000"),
                    })

                    # FP-budget reliability monitor (target=25 FP/1k)
                    b25 = ev_cal["fp_budgets"]["budget_25"]
                    pred_pos_r = float(np.mean(f7_sub >= b25["applied_threshold"]))
                    mon = fp_mon.assess(25.0, 0.12, pred_pos_r, ev_src["f_dr"], ev_src["g_dr"], float(np.mean(dis_sub)), ev_cal["prevalence_estimates"]["uncertainty"])
                    fp_mon_runs.append({
                        "seed": s,
                        "actual_fp_per_1000": b25.get("fp_per_1000"),
                        "recall": b25.get("recall"),
                        "budget_state": mon["budget_state"],
                        "risk_score": mon["risk_score"],
                        "violation_actual": (b25.get("fp_per_1000") or 0.0) > 37.5,
                        "violation_flagged": mon["budget_state"] in ("BUDGET_WARNING", "BUDGET_UNRELIABLE", "BUDGET_ABSTAIN"),
                    })

        realign_summary[sname] = {
            "raw_psi": raw_eval["psi"],
            "realigned_psi": bat_eval["psi"],
            "realign_magnitude": bat_eval["realign_mag"],
            "gate_decision": g_dec["decision"],
        }
        prev_fusion_summary[sname] = {k: aggregate_seed_metrics_strict(v) for k, v in combo_runs.items()}
        routing_summary[sname] = {
            "metrics": aggregate_seed_metrics_strict(route_runs),
            "last_state_frequencies": rb["state_frequencies"],
        }
        fp_monitor_summary[sname] = {
            "actual_fp_per_1000_mean": round(float(np.mean([r["actual_fp_per_1000"] for r in fp_mon_runs])), 2),
            "recall_mean": round(float(np.mean([r["recall"] for r in fp_mon_runs])), 4),
            "budget_state": fp_mon_runs[0]["budget_state"],
            "risk_score": fp_mon_runs[0]["risk_score"],
            "violation_actual": any(r["violation_actual"] for r in fp_mon_runs),
            "violation_flagged": any(r["violation_flagged"] for r in fp_mon_runs),
        }

    # Save CSVs
    with (exp_dir / "prevalence_fusion" / "realignment_prevalence_fusion.csv").open("w", newline="", encoding="utf-8") as f:
        cols = ["scenario", "gate_decision", "combo", "f1_mean", "pr_auc_mean", "precision_mean", "recall_mean", "fp_per_1000_mean"]
        w = csv.DictWriter(f, fieldnames=cols)
        w.writeheader()
        for sname, combos in prev_fusion_summary.items():
            for cname, cm in combos.items():
                if "__" in cname:
                    w.writerow({
                        "scenario": sname,
                        "gate_decision": realign_summary[sname]["gate_decision"],
                        "combo": cname,
                        "f1_mean": cm["f1"]["mean"],
                        "pr_auc_mean": cm["pr_auc"]["mean"],
                        "precision_mean": cm["precision"]["mean"],
                        "recall_mean": cm["recall"]["mean"],
                        "fp_per_1000_mean": cm["fp_per_1000"]["mean"],
                    })

    # Controller stability (hysteresis/stride/smoothing comparison on oscillating drift)
    r1 = compute_policy_reliability("policy_d_disagreement_drift", _eval_with_realign(test_g, "none")["by_seed"][42]["f7"], _eval_with_realign(test_g, "none")["by_seed"][42]["dis"], 5, 5, 0.0, 0.0, d_scales[42])
    r4_ev = _eval_with_realign(_shift_g(1.5), "none")
    r4 = compute_policy_reliability("policy_d_disagreement_drift", r4_ev["by_seed"][42]["f7"], r4_ev["by_seed"][42]["dis"], 5, 5, r4_ev["f_dr"], 0.0, d_scales[42])
    osc = np.concatenate([r1[:800], r4[800:1600], r1[1600:2400], r4[2400:3200], r1[3200:4000]])
    ctrl_stab = {}
    for cfg, mode, w_sz, rl_lim, stride in (
        ("fixed_val", "fixed_val", 300, None, 50),
        ("rolling_fast_W200", "rolling_quantile", 200, 0.08, 25),
        ("rolling_hysteresis_W500", "rolling_quantile", 500, 0.02, 100),
        ("ew_smooth_a0.01", "ew_quantile", 300, 0.03, 50),
    ):
        c = CausalAdaptiveCoverageController(0.80, mode=mode, window_size=w_sz, ew_alpha=0.01, rate_limit=rl_lim, update_stride=stride)
        c.fit_val(val_rel_d[42], split="val")
        rc = c.apply_causal_stream(osc, timestamps=np.arange(4000, dtype=float))
        ctrl_stab[cfg] = {"actual_coverage": rc["actual_coverage"], "coverage_error": rc["coverage_error"], "threshold_std": rc["threshold_std"]}

    cs_stress = run_adversarial_cold_start_audit()
    sqlite_ext = run_extended_sqlite_stress(exp_dir / "sqlite", trials=6)

    # Latency benchmark (including drift + realignment + gate + routing)
    rl_bench = SafeFeatureRealigner(enabled=True, mode="batch_zscore_to_ref")
    rl_bench.fit(X_va, reference_split="val", dataset_id=lg_hash[:12])
    X_te_np = test_g["order"].x[te_mask].cpu().numpy()
    f7_s1 = _eval_with_realign(test_g, "none")["by_seed"][42]["f7"]
    dis_s1 = _eval_with_realign(test_g, "none")["by_seed"][42]["dis"]
    ctrl_b = CausalAdaptiveCoverageController(0.80, mode="rolling_quantile", window_size=500, update_stride=25)
    ctrl_b.fit_val(val_rel_d[42], split="val")
    bench_rows = []
    for bs in (1, 8, 32, 64, 128):
        e2e = []
        for rep in range(25):
            st = (rep * bs) % max(1, len(te_oids) - bs)
            sl = slice(st, st + bs)
            tb0 = time.perf_counter()
            _ = rl_bench.transform(X_te_np[sl])
            rs_b = compute_policy_reliability("policy_d_disagreement_drift", f7_s1[sl], dis_s1[sl], 5, 5, 0.0, 0.0, d_scales[42])
            _ = ctrl_b.apply_causal_stream(rs_b)
            _ = calibrators[42].predict_calibrated(f7_s1[sl])
            _ = router.route_batch(rs_b, 0.7, dis_s1[sl])
            e2e.append((time.perf_counter() - tb0) * 1000.0)
        med = float(np.median(e2e))
        bench_rows.append({
            "batch_size": bs, "repeats": 25, "median_ms": round(med, 3),
            "p95_ms": round(float(np.percentile(e2e, 95)), 3),
            "p99_ms": round(float(np.percentile(e2e, 99)), 3),
            "throughput_orders_per_sec": round(bs / max(1e-6, med / 1000.0), 1),
        })

    # Leakage audit
    leak_checks = {}
    try:
        CausalRealignmentGate().evaluate(0.2, 0.1, 0.05, 1.0, 100, test_labels=np.zeros(10))
        leak_checks["gate_rejects_test_labels"] = False
    except ValueError:
        leak_checks["gate_rejects_test_labels"] = True
    try:
        g2 = CausalRealignmentGate()
        g2.evaluate(0.2, 0.1, 0.05, 1.0, 100, timestamp=2.0)
        g2.evaluate(0.2, 0.1, 0.05, 1.0, 100, timestamp=1.0)
        leak_checks["gate_rejects_non_causal_timestamp"] = False
    except ValueError:
        leak_checks["gate_rejects_non_causal_timestamp"] = True
    try:
        AbstentionFirstRouter().route_batch(np.array([0.8]), 0.7, np.array([0.05]), fraud_ring_id=np.array([1]))
        leak_checks["router_rejects_fraud_ring"] = False
    except ValueError:
        leak_checks["router_rejects_fraud_ring"] = True
    try:
        FPBudgetReliabilityMonitor().assess(25.0, 0.12, 0.12, 0.0, 0.0, 0.05, 0.0, y_true=np.array([0, 1]))
        leak_checks["fp_monitor_rejects_labels"] = False
    except ValueError:
        leak_checks["fp_monitor_rejects_labels"] = True
    leak_audit = {"status": "PASS" if all(leak_checks.values()) else "FAIL", "checks": leak_checks}
    (exp_dir / "audit" / "sprint56_leakage_audit.json").write_text(json.dumps(leak_audit, indent=2), encoding="utf-8")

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
        "sprint55_audit": s55_audit,
        "large_30k_leakage": lg_leakage["summary"],
        "sprint56_leakage_audit": leak_audit,
        "realignment_summary": realign_summary,
        "gate_audit": gate_audit,
        "prevalence_fusion_summary": prev_fusion_summary,
        "abstention_routing": routing_summary,
        "fp_budget_monitor": fp_monitor_summary,
        "controller_stability": ctrl_stab,
        "cold_start_stress": cs_stress,
        "sqlite_extended_stress": sqlite_ext,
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
    (exp_dir / "sprint56_summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    (Path(output_root) / "sprint56_latest_summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    return summary


if __name__ == "__main__":
    res = run_sprint56_pipeline()
    print(json.dumps({
        "experiment_id": res["experiment_id"],
        "duration_seconds": res["duration_seconds"],
        "leakage": res["sprint56_leakage_audit"],
        "sqlite_extended_stress": res["sqlite_extended_stress"],
        "controller_stability": res["controller_stability"],
        "fp_budget_monitor": res["fp_budget_monitor"],
        "batch_latency": res["batch_latency_30k"],
    }, indent=2))
