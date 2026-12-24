"""
SHOPIVO Sprint 54 — Adaptive Reliability Optimization, Metric Integrity & Drift-Aware Decision Calibration.

Strictly offline research script. Stores all artifacts under `ml/reports/graph_experiments/sprint54/`.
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

from src.evaluation.drift_detector import compute_feature_drift, compute_graph_drift
from src.evaluation.graph_leakage_audit import run_graph_leakage_audit
from src.features.safe_feature_realignment import SafeFeatureRealigner
from src.graph.hin_builder import build_hin_graph, build_split_snapshots, load_hin_tables
from src.models.graph.drift_adaptive_reliability import (
    CausalAdaptiveCoverageController,
    _ew_quantile,
    compute_policy_reliability,
    compute_sprint53_selective_metrics,
    fit_disagreement_scale,
)
from src.models.graph.drift_decision_calibration import (
    THRESHOLD_STRATEGIES,
    ValidationDecisionThresholdSuite,
    summarize_probability_distribution,
)
from src.models.graph.ensemble_fusion import (
    StandardizedModelOutput,
    align_model_outputs,
    compute_pairwise_disagreement,
)
from src.models.graph.graph_model_utils import extract_order_split_mask
from src.models.graph.metric_aggregation import aggregate_seed_metrics_strict
from src.training.sprint45_cold_start import compute_extended_metrics
from src.training.sprint46_stratified_cold_start import sample_stratified_entities
from src.training.sprint52_benchmarks import _train_models

ML_ROOT = Path(__file__).resolve().parents[2]


def audit_sprint53_implementation() -> Dict[str, Any]:
    """Section 2: Audit Sprint 53 latency, aggregation gaps, and F1=0.0 under severe drift."""
    s53_latest = ML_ROOT / "reports" / "graph_experiments" / "sprint53" / "sprint53_latest_summary.json"
    present = s53_latest.exists()
    data = json.loads(s53_latest.read_text(encoding="utf-8")) if present else {}
    s4 = data.get("scenarios_30k_s1_to_s17", {}).get("S4_severe_drift_1.5std", {})
    s4_pb = s4.get("selective_policies", {}).get("policy_b_disagreement_only__rolling_quantile__cov80", {})
    return {
        "sprint53_summary_present": present,
        "sprint53_experiment_id": data.get("experiment_id"),
        "sprint53_duration_seconds": data.get("duration_seconds"),
        "cause_1_controller_latency": (
            "CausalAdaptiveCoverageController.apply_causal_stream recomputed np.quantile / np.argsort over up to "
            "W=500..1000 history per stride step in Python, and fixed_val ran inside the per-step Python loop."
        ),
        "cause_2_batch32_64_spikes": (
            "Batch latency benchmark re-ran StandardizedModelOutput + align_model_outputs + full apply_causal_stream "
            "per batch; at bs=64 (>= warmup_min_samples=50), quantile updates triggered inside the timed loop."
        ),
        "cause_3_missing_coverage_and_retention_agg": (
            "_aggregate_seed_metrics in sprint46_stratified_cold_start.py hardcoded only classification keys, silently "
            "dropping actual_coverage, coverage_error, fraud_retention_rate, normal_retention_rate, and sample counts."
        ),
        "cause_4_severe_drift_f1_zero": (
            f"Under S4 1.5-std feature drift, predicted probabilities compressed below 0.50 (S4 Policy B cov80 PR-AUC="
            f"{s4_pb.get('pr_auc', {}).get('mean')}, F1={s4_pb.get('f1', {}).get('mean')}), causing fixed 0.5 thresholding to predict 0 positives."
        ),
    }


def _naive_rolling_stream_baseline(scores: np.ndarray, val_th: float, q: float, w: int, delay: int, warmup: int, stride: int) -> np.ndarray:
    """Sprint 53 unoptimized reference for exact before/after latency comparison."""
    n = len(scores)
    cur_th = val_th
    cov = np.empty(n, dtype=bool)
    for t in range(n):
        end_obs = t - delay + 1
        if end_obs >= warmup and (t % stride == 0):
            start_obs = max(0, end_obs - w)
            cur_th = float(np.quantile(scores[start_obs:end_obs], q))
        cov[t] = bool(scores[t] >= cur_th)
    return cov


def benchmark_quantile_optimization() -> Dict[str, Any]:
    """Section 7: Before vs after quantile controller latency across windows, modes, and batch sizes."""
    rng = np.random.default_rng(42)
    val_s = rng.uniform(0.5, 0.95, 2000)
    stream_s = rng.uniform(0.4, 0.95, 5000)
    rows: List[Dict[str, Any]] = []

    for w in (200, 500, 1000):
        # Before (naive np.quantile loop, stride=25)
        t_before = []
        val_th = float(np.quantile(val_s, 0.20))
        for _ in range(5):
            t0 = time.perf_counter()
            _ = _naive_rolling_stream_baseline(stream_s, val_th, 0.20, w, 1, 50, 25)
            t_before.append((time.perf_counter() - t0) * 1000.0)

        # After (SortedWindowQuantile O(log W), stride=25)
        ctrl_rol = CausalAdaptiveCoverageController(0.80, mode="rolling_quantile", window_size=w, update_stride=25)
        ctrl_rol.fit_val(val_s, split="val")
        t_after_rol = []
        for _ in range(5):
            t0 = time.perf_counter()
            _ = ctrl_rol.apply_causal_stream(stream_s)
            t_after_rol.append((time.perf_counter() - t0) * 1000.0)

        # Fixed vectorized
        ctrl_fix = CausalAdaptiveCoverageController(0.80, mode="fixed_val")
        ctrl_fix.fit_val(val_s, split="val")
        t_fix = []
        for _ in range(10):
            t0 = time.perf_counter()
            _ = ctrl_fix.apply_causal_stream(stream_s)
            t_fix.append((time.perf_counter() - t0) * 1000.0)

        med_b = float(np.median(t_before))
        med_a = float(np.median(t_after_rol))
        rows.append({
            "window_size": w,
            "stream_len": 5000,
            "before_naive_median_ms": round(med_b, 3),
            "before_naive_p95_ms": round(float(np.percentile(t_before, 95)), 3),
            "after_sorted_window_median_ms": round(med_a, 3),
            "after_sorted_window_p95_ms": round(float(np.percentile(t_after_rol, 95)), 3),
            "speedup_x": round(med_b / max(1e-6, med_a), 2),
            "fixed_vectorized_median_ms": round(float(np.median(t_fix)), 3),
        })
    return {"stream_5000_comparison": rows}


def run_sprint54_leakage_audit(val_scores: np.ndarray, y_val: np.ndarray, p_val: np.ndarray) -> Dict[str, Any]:
    """Section 16: Comprehensive leakage & causality audit."""
    checks: Dict[str, bool] = {}
    tsuite = ValidationDecisionThresholdSuite()
    tsuite.fit(y_val, p_val, split="val")
    checks["decision_threshold_val_fit_only"] = tsuite.fitted_split == "val"
    try:
        ValidationDecisionThresholdSuite().fit(y_val, p_val, split="test")
        checks["decision_threshold_rejects_test_split"] = False
    except ValueError:
        checks["decision_threshold_rejects_test_split"] = True
    try:
        ValidationDecisionThresholdSuite().fit(y_val, p_val, split="val", fraud_ring_id=np.zeros(len(y_val)))
        checks["decision_threshold_rejects_fraud_ring"] = False
    except ValueError:
        checks["decision_threshold_rejects_fraud_ring"] = True

    ctrl = CausalAdaptiveCoverageController(0.80, mode="rolling_quantile")
    ctrl.fit_val(val_scores, split="val")
    try:
        ctrl.apply_causal_stream(val_scores[:50], timestamps=np.arange(50, 0, -1, dtype=float))
        checks["rejects_non_chronological"] = False
    except ValueError:
        checks["rejects_non_chronological"] = True
    try:
        ctrl.apply_causal_stream(val_scores[:50], test_labels=np.zeros(50))
        checks["rejects_test_labels"] = False
    except ValueError:
        checks["rejects_test_labels"] = True

    res = ctrl.apply_causal_stream(val_scores[:200], timestamps=np.arange(200, dtype=float))
    checks["causal_delay_respected"] = res["max_causal_obs_idx"] <= 200 - ctrl.adaptation_delay
    return {"status": "PASS" if all(checks.values()) else "FAIL", "checks": checks}


def run_sprint54_pipeline(
    large_dataset_dir: str | Path = ML_ROOT / "data" / "synthetic_hin" / "sprint45_large_30k",
    output_root: str | Path = ML_ROOT / "reports" / "graph_experiments" / "sprint54",
    seeds: Sequence[int] = (42, 123, 2026, 777, 999),
) -> Dict[str, Any]:
    t0 = time.perf_counter()
    exp_id = f"sprint54_{datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ')}"
    out_root = Path(output_root)
    exp_dir = out_root / exp_id
    exp_dir.mkdir(parents=True, exist_ok=True)

    s53_audit = audit_sprint53_implementation()
    (exp_dir / "sprint53_audit.json").write_text(json.dumps(s53_audit, indent=2), encoding="utf-8")

    q_opt_bench = benchmark_quantile_optimization()

    lg_dir = Path(large_dataset_dir)
    lg_meta = json.loads((lg_dir / "metadata" / "dataset_metadata.json").read_text(encoding="utf-8"))
    lg_hash = lg_meta["dataset_hash"]
    lg_leakage = run_graph_leakage_audit(lg_dir, exp_dir / "large_30k_leakage_audit.json")

    base_tables = load_hin_tables(lg_dir)
    snaps = build_split_snapshots(lg_dir)
    val_g, val_maps = snaps["val"]
    test_g, test_maps = snaps["test"]
    va_mask = extract_order_split_mask(val_g, "val")
    X_va_ref = val_g["order"].x[va_mask].cpu().numpy()
    y_va = val_g["order"].y[va_mask].cpu().numpy()
    inv_va = {v: k for k, v in val_maps["order"].items()}
    va_oids = [inv_va[i] for i in torch.where(va_mask)[0].tolist()]

    # Train 5 seeds on 30K
    t_tr0 = time.perf_counter()
    trained_30k = {s: _train_models(snaps, lg_hash, s, epochs=12) for s in seeds}
    print(f"[Sprint54] 5-seed 30K training done in {time.perf_counter() - t_tr0:.1f}s", flush=True)

    val_rel_by_seed: Dict[int, Dict[str, np.ndarray]] = {}
    val_d_scale_by_seed: Dict[int, float] = {}
    val_th_suite_by_seed: Dict[int, ValidationDecisionThresholdSuite] = {}
    val_f7_by_seed: Dict[int, np.ndarray] = {}

    for s in seeds:
        tm = trained_30k[s]
        with torch.no_grad():
            va_he = tm["hgt"].encode_order_embeddings(val_g.x_dict, val_g.edge_index_dict)[va_mask].cpu().numpy()
            va_se = tm["sage"].encode_order_embeddings(val_g.x_dict, val_g.edge_index_dict)[va_mask].cpu().numpy()
            vp = {
                "lightgbm": tm["clf_t"].predict_proba(X_va_ref)[:, 1],
                "hgt": torch.sigmoid(tm["hgt"](val_g.x_dict, val_g.edge_index_dict)[va_mask]).cpu().numpy(),
                "layernorm_graphsage": torch.sigmoid(tm["sage"](val_g.x_dict, val_g.edge_index_dict)[va_mask]).cpu().numpy(),
                "hgt_emb_lightgbm": tm["cf_h"].predict_proba(np.hstack([X_va_ref, va_he]))[:, 1],
                "graphsage_emb_lightgbm": tm["cf_s"].predict_proba(np.hstack([X_va_ref, va_se]))[:, 1],
            }
        vouts = [StandardizedModelOutput(m, "s54", "val", va_oids, vp[m]) for m in vp]
        _, al_v = align_model_outputs(vouts)
        dis_v = compute_pairwise_disagreement(al_v)["per_order_std"]
        d_scale = fit_disagreement_scale(dis_v, split="val")
        val_d_scale_by_seed[s] = d_scale
        f7_v = tm["fusion"].predict_all_strategies(vouts)["F7_reliability_weighted"]
        val_f7_by_seed[s] = f7_v
        val_rel_by_seed[s] = {
            pol: compute_policy_reliability(pol, f7_v, dis_v, 5, 5, 0.0, 0.0, d_scale, 1.0, 4)
            for pol in (
                "policy_a_multi_signal",
                "policy_b_disagreement_only",
                "policy_d_disagreement_drift",
                "policy_e_availability_aware",
            )
        }
        tsuite = ValidationDecisionThresholdSuite()
        tsuite.fit(y_va, f7_v, split="val")
        val_th_suite_by_seed[s] = tsuite

    s54_leakage = run_sprint54_leakage_audit(
        val_rel_by_seed[seeds[0]]["policy_b_disagreement_only"], y_va, val_f7_by_seed[seeds[0]]
    )
    (exp_dir / "sprint54_leakage_audit.json").write_text(json.dumps(s54_leakage, indent=2), encoding="utf-8")

    def _eval_snapshot(
        g_cur: Any,
        maps_cur: Dict[str, Dict[str, int]],
        seed_list: Sequence[int],
        trained_map: Dict[int, Any],
        val_rel_map: Dict[int, Dict[str, np.ndarray]],
        d_scale_map: Dict[int, float],
        th_suite_map: Dict[int, ValidationDecisionThresholdSuite],
        realign_on: bool = False,
        drop_hgt: bool = False,
        degrade_feat: bool = False,
        edge_density_ratio: float = 1.0,
        eval_decision_thresholds: bool = False,
    ) -> Dict[str, Any]:
        te_mask = extract_order_split_mask(g_cur, "test")
        inv_te = {v: k for k, v in maps_cur["order"].items()}
        te_oids = [inv_te[i] for i in torch.where(te_mask)[0].tolist()]
        y_te = g_cur["order"].y[te_mask].cpu().numpy()

        g_in = copy.deepcopy(g_cur)
        if degrade_feat:
            g_in["order"].x[:, 1:] = 0.0
        if realign_on:
            rl = SafeFeatureRealigner(enabled=True, mode="batch_zscore_to_ref")
            rl.fit(X_va_ref, reference_split="val", dataset_id=lg_hash[:12])
            g_in["order"].x = torch.from_numpy(rl.transform(g_in["order"].x.cpu().numpy()))

        X_te = g_in["order"].x[te_mask].cpu().numpy()
        fd = compute_feature_drift(X_va_ref, X_te)
        gd = compute_graph_drift(val_g, g_in)
        f_drift_norm = float(np.clip(fd["summary"]["max_psi"] / 1.0, 0.0, 1.0))
        g_drift_norm = float(np.clip(gd["structural_drift_score"] / 0.5, 0.0, 1.0))
        avail_models = 5 - (2 if drop_hgt else 0)
        graph_avail = avail_models - 1

        base_runs: Dict[str, List[Dict[str, Any]]] = {
            k: [] for k in ("lightgbm", "hgt_emb_lightgbm", "graphsage_emb_lightgbm", "F7_reliability_weighted")
        }
        policy_runs: Dict[str, List[Dict[str, Any]]] = {}
        dec_th_runs: Dict[str, List[Dict[str, Any]]] = {t: [] for t in THRESHOLD_STRATEGIES}
        prob_dists: List[Dict[str, float]] = []

        policy_mode_combos = (
            ("policy_a_multi_signal", "fixed_val"),
            ("policy_b_disagreement_only", "fixed_val"),
            ("policy_b_disagreement_only", "rolling_quantile"),
            ("policy_b_disagreement_only", "ew_quantile"),
            ("policy_d_disagreement_drift", "rolling_quantile"),
            ("policy_e_availability_aware", "rolling_quantile"),
        )

        for s in seed_list:
            tm = trained_map[s]
            with torch.no_grad():
                he = tm["hgt"].encode_order_embeddings(g_in.x_dict, g_in.edge_index_dict)[te_mask].cpu().numpy()
                se = tm["sage"].encode_order_embeddings(g_in.x_dict, g_in.edge_index_dict)[te_mask].cpu().numpy()
                probs = {
                    "lightgbm": tm["clf_t"].predict_proba(X_te)[:, 1],
                    "hgt": torch.sigmoid(tm["hgt"](g_in.x_dict, g_in.edge_index_dict)[te_mask]).cpu().numpy(),
                    "layernorm_graphsage": torch.sigmoid(tm["sage"](g_in.x_dict, g_in.edge_index_dict)[te_mask]).cpu().numpy(),
                    "hgt_emb_lightgbm": tm["cf_h"].predict_proba(np.hstack([X_te, he]))[:, 1],
                    "graphsage_emb_lightgbm": tm["cf_s"].predict_proba(np.hstack([X_te, se]))[:, 1],
                }
            outs = [
                StandardizedModelOutput(m, "s54", "test", te_oids, probs[m], available=(not (drop_hgt and "hgt" in m)))
                for m in probs
            ]
            _, aligned = align_model_outputs(outs)
            dis = compute_pairwise_disagreement(aligned)["per_order_std"]
            fus = tm["fusion"].predict_all_strategies(
                outs, feature_psi=fd["summary"]["max_psi"], structural_drift_score=gd["structural_drift_score"]
            )
            f7_p = fus["F7_reliability_weighted"]

            for mk in ("lightgbm", "hgt_emb_lightgbm", "graphsage_emb_lightgbm"):
                if drop_hgt and "hgt" in mk:
                    continue
                base_runs[mk].append({"seed": s, **compute_extended_metrics(y_te, probs[mk], 0.5)})
            base_runs["F7_reliability_weighted"].append({"seed": s, **compute_extended_metrics(y_te, f7_p, 0.5)})

            if eval_decision_thresholds:
                th_eval = th_suite_map[s].evaluate_all(y_te, f7_p)
                prob_dists.append(th_eval["prob_distribution"])
                for tname in THRESHOLD_STRATEGIES:
                    dec_th_runs[tname].append({"seed": s, **th_eval[tname]})

            for pol, mode in policy_mode_combos:
                rel_s = compute_policy_reliability(
                    pol, f7_p, dis, avail_models, 5, f_drift_norm, g_drift_norm,
                    d_scale_map[s], edge_density_ratio, graph_avail,
                )
                ctrl = CausalAdaptiveCoverageController(0.80, mode=mode, window_size=500, ew_alpha=0.01, update_stride=50)
                ctrl.fit_val(val_rel_map[s][pol], split="val")
                app = ctrl.apply_causal_stream(rel_s)
                sel = compute_sprint53_selective_metrics(
                    y_te, f7_p, app["covered_mask"], dis, 0.5,
                    include_all_and_abstained=True, include_deciles=False,
                )
                ret = sel["retained_orders"]
                row = {
                    "seed": s,
                    "target_coverage": 0.80,
                    "actual_coverage": app["actual_coverage"],
                    "coverage_error": app["coverage_error"],
                    "abstention_rate": app["abstention_rate"],
                    "covered_count": app["covered_count"],
                    "abstained_count": app["abstained_count"],
                    "fraud_retention_rate": sel["fraud_retention_rate"],
                    "normal_retention_rate": sel["normal_retention_rate"],
                    "fraud_abstention_rate": sel["fraud_abstention_rate"],
                    "normal_abstention_rate": sel["normal_abstention_rate"],
                    "retained_fraud_prevalence": ret.get("fraud_prevalence"),
                    "abstained_fraud_prevalence": sel["abstained_orders"].get("fraud_prevalence"),
                    "pr_auc": ret.get("pr_auc"),
                    "roc_auc": ret.get("roc_auc"),
                    "f1": ret.get("f1"),
                    "recall": ret.get("recall"),
                    "precision": ret.get("precision"),
                    "balanced_accuracy": ret.get("balanced_accuracy"),
                    "ece": ret.get("ece"),
                    "brier_score": ret.get("brier_score"),
                    "log_loss": ret.get("log_loss"),
                    "fp_per_1000": ret.get("fp_per_1000"),
                    "threshold_std": app["threshold_std"],
                }
                policy_runs.setdefault(f"{pol}__{mode}__cov80", []).append(row)

        out: Dict[str, Any] = {
            "drift_psi": round(float(fd["summary"]["max_psi"]), 4),
            "structural_drift": round(float(gd["structural_drift_score"]), 4),
            "baselines": {
                k: aggregate_seed_metrics_strict(v) for k, v in base_runs.items() if v
            },
            "selective_policies": {
                k: aggregate_seed_metrics_strict(v, expected_sample_count=len(y_te))
                for k, v in policy_runs.items()
            },
        }
        if eval_decision_thresholds:
            out["prob_distribution_mean"] = {
                k: round(float(np.mean([p[k] for p in prob_dists])), 4) for k in prob_dists[0]
            }
            out["decision_thresholds"] = {
                t: aggregate_seed_metrics_strict(v) for t, v in dec_th_runs.items()
            }
        return out

    def _shift_g(mult: float = 0.0, drop_e: float = 0.0):
        gc = copy.deepcopy(test_g)
        if mult != 0.0:
            gc["order"].x = gc["order"].x + mult * test_g["order"].x.std(dim=0, keepdim=True)
        if drop_e > 0.0:
            rng = np.random.default_rng(42)
            for et in gc.edge_types:
                ei = gc[et].edge_index
                if ei.shape[1] > 0:
                    keep = rng.random(ei.shape[1]) >= drop_e
                    gc[et].edge_index = ei[:, torch.from_numpy(keep)]
        return gc

    t_es = {k: v.copy() for k, v in base_tables.items()}
    nu = sorted(set(t_es["labels/fraud_labels.csv"].loc[(t_es["labels/fraud_labels.csv"]["split"] == "test") & (t_es["labels/fraud_labels.csv"]["is_fraud"] == 0), "user_id"]))
    if len(nu) >= 10:
        pool = t_es["edges/user_device.csv"]["device_id"].iloc[:10].tolist()
        m = t_es["edges/user_device.csv"]["user_id"].isin(nu[: len(nu) // 2])
        t_es["edges/user_device.csv"].loc[m, "device_id"] = np.random.default_rng(42).choice(pool, size=int(m.sum()), replace=True)
    g_es, maps_es = build_hin_graph(t_es, cutoff_ts=None)

    def _eval_inductive_multiseed(col: str, tbl_key: str, cs_seeds: Sequence[int] = (42, 123, 2026)) -> Dict[str, Any]:
        # Evaluate across 3 seeds for cold-start stability
        seed_runs: Dict[str, List[Dict[str, Any]]] = {}
        f7_runs: List[Dict[str, Any]] = []
        for cs_s in cs_seeds:
            t = {k: v.copy() for k, v in base_tables.items()}
            src_df = t[tbl_key].merge(t["labels/fraud_labels.csv"][["order_id", "is_fraud"]], on="order_id", how="left") if tbl_key != "labels/fraud_labels.csv" else t[tbl_key]
            src_df["is_fraud"] = src_df["is_fraud"].fillna(0).astype(int)
            iso_e = sample_stratified_entities(src_df, col, 0.25, seed=cs_s)["isolated_entities"]
            iso_o = set(src_df.loc[src_df[col].isin(iso_e), "order_id"])
            t["nodes/orders.csv"].loc[t["nodes/orders.csv"]["order_id"].isin(iso_o), "split"] = "test"
            t["labels/fraud_labels.csv"]["split"] = t["nodes/orders.csv"]["split"]
            tr_c = str(t["nodes/orders.csv"].loc[t["nodes/orders.csv"]["split"] == "train", "timestamp"].max())
            va_c = str(t["nodes/orders.csv"].loc[t["nodes/orders.csv"]["split"] == "val", "timestamp"].max())
            te_c = str(t["nodes/orders.csv"]["timestamp"].max())
            sn_i = {"train": build_hin_graph(t, cutoff_ts=tr_c), "val": build_hin_graph(t, cutoff_ts=va_c), "test": build_hin_graph(t, cutoff_ts=te_c)}
            tm_i = _train_models(sn_i, lg_hash, cs_s, epochs=12)
            va_gi, va_mi = sn_i["val"]
            va_mki = extract_order_split_mask(va_gi, "val")
            X_vai = va_gi["order"].x[va_mki].cpu().numpy()
            inv_vi = {v: k for k, v in va_mi["order"].items()}
            oids_vi = [inv_vi[j] for j in torch.where(va_mki)[0].tolist()]
            with torch.no_grad():
                hev = tm_i["hgt"].encode_order_embeddings(va_gi.x_dict, va_gi.edge_index_dict)[va_mki].cpu().numpy()
                sev = tm_i["sage"].encode_order_embeddings(va_gi.x_dict, va_gi.edge_index_dict)[va_mki].cpu().numpy()
                vp_i = {
                    "lightgbm": tm_i["clf_t"].predict_proba(X_vai)[:, 1],
                    "hgt": torch.sigmoid(tm_i["hgt"](va_gi.x_dict, va_gi.edge_index_dict)[va_mki]).cpu().numpy(),
                    "layernorm_graphsage": torch.sigmoid(tm_i["sage"](va_gi.x_dict, va_gi.edge_index_dict)[va_mki]).cpu().numpy(),
                    "hgt_emb_lightgbm": tm_i["cf_h"].predict_proba(np.hstack([X_vai, hev]))[:, 1],
                    "graphsage_emb_lightgbm": tm_i["cf_s"].predict_proba(np.hstack([X_vai, sev]))[:, 1],
                }
            vouts_i = [StandardizedModelOutput(m, "s54", "val", oids_vi, vp_i[m]) for m in vp_i]
            _, al_vi = align_model_outputs(vouts_i)
            dis_vi = compute_pairwise_disagreement(al_vi)["per_order_std"]
            d_sc_i = fit_disagreement_scale(dis_vi, split="val")
            f7_vi = tm_i["fusion"].predict_all_strategies(vouts_i)["F7_reliability_weighted"]
            vrel_i = {
                pol: compute_policy_reliability(pol, f7_vi, dis_vi, 5, 5, 0.0, 0.0, d_sc_i, 1.0, 4)
                for pol in ("policy_a_multi_signal", "policy_b_disagreement_only", "policy_d_disagreement_drift", "policy_e_availability_aware")
            }
            ts_i = ValidationDecisionThresholdSuite()
            ts_i.fit(va_gi["order"].y[va_mki].cpu().numpy(), f7_vi, split="val")
            te_gi, te_mi = sn_i["test"]
            sub = _eval_snapshot(te_gi, te_mi, [cs_s], {cs_s: tm_i}, {cs_s: vrel_i}, {cs_s: d_sc_i}, {cs_s: ts_i})
            f7_runs.append({"seed": cs_s, **{k: v["mean"] for k, v in sub["baselines"]["F7_reliability_weighted"].items() if isinstance(v, dict) and v.get("mean") is not None}})
            for pk, pv in sub["selective_policies"].items():
                seed_runs.setdefault(pk, []).append({"seed": cs_s, **{k: v["mean"] for k, v in pv.items() if isinstance(v, dict) and v.get("mean") is not None}})
        return {
            "baselines": {"F7_reliability_weighted": aggregate_seed_metrics_strict(f7_runs)},
            "selective_policies": {pk: aggregate_seed_metrics_strict(v) for pk, v in seed_runs.items()},
        }

    scenarios = {}
    scenario_specs = [
        ("S1_stable_baseline", lambda: _eval_snapshot(test_g, test_maps, seeds, trained_30k, val_rel_by_seed, val_d_scale_by_seed, val_th_suite_by_seed, eval_decision_thresholds=True)),
        ("S2_mild_drift_0.3std", lambda: _eval_snapshot(_shift_g(0.3), test_maps, seeds, trained_30k, val_rel_by_seed, val_d_scale_by_seed, val_th_suite_by_seed, eval_decision_thresholds=True)),
        ("S3_moderate_drift_0.8std", lambda: _eval_snapshot(_shift_g(0.8), test_maps, seeds, trained_30k, val_rel_by_seed, val_d_scale_by_seed, val_th_suite_by_seed, eval_decision_thresholds=True)),
        ("S4_severe_drift_1.5std", lambda: _eval_snapshot(_shift_g(1.5), test_maps, seeds, trained_30k, val_rel_by_seed, val_d_scale_by_seed, val_th_suite_by_seed, eval_decision_thresholds=True)),
        ("S5_graph_sparsity_40pct", lambda: _eval_snapshot(_shift_g(0.0, 0.40), test_maps, seeds, trained_30k, val_rel_by_seed, val_d_scale_by_seed, val_th_suite_by_seed, edge_density_ratio=0.60, eval_decision_thresholds=True)),
        ("S6_entity_sharing_shift", lambda: _eval_snapshot(g_es, maps_es, seeds, trained_30k, val_rel_by_seed, val_d_scale_by_seed, val_th_suite_by_seed)),
        ("S7_unseen_merchant_25pct", lambda: _eval_inductive_multiseed("seller_id", "labels/fraud_labels.csv")),
        ("S8_unseen_product_25pct", lambda: _eval_inductive_multiseed("product_id", "edges/order_product.csv")),
        ("S9_unseen_user_25pct", lambda: _eval_inductive_multiseed("user_id", "labels/fraud_labels.csv")),
        ("S10_combined_0.5_25", lambda: _eval_snapshot(_shift_g(0.5, 0.25), test_maps, seeds, trained_30k, val_rel_by_seed, val_d_scale_by_seed, val_th_suite_by_seed, edge_density_ratio=0.75)),
        ("S11_severe_combined_1.5_40", lambda: _eval_snapshot(_shift_g(1.5, 0.40), test_maps, seeds, trained_30k, val_rel_by_seed, val_d_scale_by_seed, val_th_suite_by_seed, edge_density_ratio=0.60)),
        ("S12_cold_start_feature_degrad", lambda: _eval_snapshot(test_g, test_maps, seeds, trained_30k, val_rel_by_seed, val_d_scale_by_seed, val_th_suite_by_seed, degrade_feat=True)),
        ("S13_realignment_disabled", lambda: _eval_snapshot(_shift_g(1.5), test_maps, seeds, trained_30k, val_rel_by_seed, val_d_scale_by_seed, val_th_suite_by_seed, realign_on=False)),
        ("S14_realignment_enabled", lambda: _eval_snapshot(_shift_g(1.5), test_maps, seeds, trained_30k, val_rel_by_seed, val_d_scale_by_seed, val_th_suite_by_seed, realign_on=True, eval_decision_thresholds=True)),
        ("S15_missing_hgt_model", lambda: _eval_snapshot(test_g, test_maps, seeds, trained_30k, val_rel_by_seed, val_d_scale_by_seed, val_th_suite_by_seed, drop_hgt=True)),
        ("S16_high_disagreement", lambda: _eval_snapshot(_shift_g(1.0, 0.30), test_maps, seeds, trained_30k, val_rel_by_seed, val_d_scale_by_seed, val_th_suite_by_seed, edge_density_ratio=0.70)),
        ("S17_cold_start_and_sev_drift", lambda: _eval_snapshot(_shift_g(1.5, 0.20), test_maps, seeds, trained_30k, val_rel_by_seed, val_d_scale_by_seed, val_th_suite_by_seed, degrade_feat=True, edge_density_ratio=0.80, eval_decision_thresholds=True)),
    ]
    for s_name, s_fn in scenario_specs:
        ts_0 = time.perf_counter()
        scenarios[s_name] = s_fn()
        print(f"[Sprint54] {s_name} done in {time.perf_counter() - ts_0:.1f}s", flush=True)

    # Controlled Drift Streams: Gradual, Abrupt, Repeated, Partial Recovery (seed 42)
    tm42 = trained_30k[42]
    te_mask = extract_order_split_mask(test_g, "test")
    inv_te = {v: k for k, v in test_maps["order"].items()}
    te_oids = [inv_te[i] for i in torch.where(te_mask)[0].tolist()]

    def _rel_b_for_graph(g_in: Any) -> np.ndarray:
        X_i = g_in["order"].x[te_mask].cpu().numpy()
        with torch.no_grad():
            he = tm42["hgt"].encode_order_embeddings(g_in.x_dict, g_in.edge_index_dict)[te_mask].cpu().numpy()
            se = tm42["sage"].encode_order_embeddings(g_in.x_dict, g_in.edge_index_dict)[te_mask].cpu().numpy()
            pr = {
                "lightgbm": tm42["clf_t"].predict_proba(X_i)[:, 1],
                "hgt": torch.sigmoid(tm42["hgt"](g_in.x_dict, g_in.edge_index_dict)[te_mask]).cpu().numpy(),
                "layernorm_graphsage": torch.sigmoid(tm42["sage"](g_in.x_dict, g_in.edge_index_dict)[te_mask]).cpu().numpy(),
                "hgt_emb_lightgbm": tm42["cf_h"].predict_proba(np.hstack([X_i, he]))[:, 1],
                "graphsage_emb_lightgbm": tm42["cf_s"].predict_proba(np.hstack([X_i, se]))[:, 1],
            }
        outs = [StandardizedModelOutput(m, "s54", "test", te_oids, pr[m]) for m in pr]
        _, al = align_model_outputs(outs)
        dis = compute_pairwise_disagreement(al)["per_order_std"]
        f7 = tm42["fusion"].predict_all_strategies(outs)["F7_reliability_weighted"]
        return compute_policy_reliability("policy_b_disagreement_only", f7, dis, 5, 5)

    r_s1 = _rel_b_for_graph(test_g)
    r_s4 = _rel_b_for_graph(_shift_g(1.5))
    r_s2 = _rel_b_for_graph(_shift_g(0.3))
    alpha_grad = np.linspace(0.0, 1.0, 1000)
    stream_gradual = np.concatenate([r_s1[:1000], (1 - alpha_grad) * r_s1[1000:2000] + alpha_grad * r_s4[1000:2000], r_s4[2000:3000], r_s1[3000:4000]])
    stream_repeated = np.concatenate([r_s1[:800], r_s4[800:1600], r_s1[1600:2400], r_s4[2400:3200], r_s2[3200:4000]])

    drift_streams_summary: Dict[str, Any] = {}
    for st_name, st_arr in (("gradual_drift", stream_gradual), ("repeated_drift_and_partial_recovery", stream_repeated)):
        drift_streams_summary[st_name] = {}
        for mode in ("fixed_val", "rolling_quantile", "ew_quantile"):
            c = CausalAdaptiveCoverageController(0.80, mode=mode, window_size=300, ew_alpha=0.015, update_stride=50)
            c.fit_val(val_rel_by_seed[42]["policy_b_disagreement_only"], split="val")
            res = c.apply_causal_stream(st_arr, timestamps=np.arange(len(st_arr), dtype=float))
            cm = res["covered_mask"]
            drift_streams_summary[st_name][mode] = {
                "overall_cov": res["actual_coverage"],
                "coverage_error": res["coverage_error"],
                "threshold_std": res["threshold_std"],
                "p1_cov": round(float(cm[:1000].mean()), 4),
                "p2_cov": round(float(cm[1000:2000].mean()), 4),
                "p3_cov": round(float(cm[2000:3000].mean()), 4),
                "p4_cov": round(float(cm[3000:4000].mean()), 4),
            }

    # Export CSVs
    with (exp_dir / "s1_to_s17_strict_agg.csv").open("w", newline="", encoding="utf-8") as f:
        cols = [
            "scenario", "policy_key", "actual_coverage_mean", "coverage_error_mean",
            "fraud_retention_mean", "normal_retention_mean", "covered_count_mean", "abstained_count_mean",
            "pr_auc_mean", "pr_auc_std", "roc_auc_mean", "f1_mean", "recall_mean", "precision_mean", "ece_mean", "fp_per_1000_mean",
        ]
        w = csv.DictWriter(f, fieldnames=cols)
        w.writeheader()
        for sk, sv in scenarios.items():
            for pk, pv in sv["selective_policies"].items():
                w.writerow({
                    "scenario": sk, "policy_key": pk,
                    "actual_coverage_mean": pv.get("actual_coverage", {}).get("mean"),
                    "coverage_error_mean": pv.get("coverage_error", {}).get("mean"),
                    "fraud_retention_mean": pv.get("fraud_retention_rate", {}).get("mean"),
                    "normal_retention_mean": pv.get("normal_retention_rate", {}).get("mean"),
                    "covered_count_mean": pv.get("covered_count", {}).get("mean"),
                    "abstained_count_mean": pv.get("abstained_count", {}).get("mean"),
                    "pr_auc_mean": pv.get("pr_auc", {}).get("mean"),
                    "pr_auc_std": pv.get("pr_auc", {}).get("std"),
                    "roc_auc_mean": pv.get("roc_auc", {}).get("mean"),
                    "f1_mean": pv.get("f1", {}).get("mean"),
                    "recall_mean": pv.get("recall", {}).get("mean"),
                    "precision_mean": pv.get("precision", {}).get("mean"),
                    "ece_mean": pv.get("ece", {}).get("mean"),
                    "fp_per_1000_mean": pv.get("fp_per_1000", {}).get("mean"),
                })

    # Batch latency benchmark (optimized controller)
    X_s1 = test_g["order"].x[te_mask].cpu().numpy()
    with torch.no_grad():
        he1 = tm42["hgt"].encode_order_embeddings(test_g.x_dict, test_g.edge_index_dict)[te_mask].cpu().numpy()
        se1 = tm42["sage"].encode_order_embeddings(test_g.x_dict, test_g.edge_index_dict)[te_mask].cpu().numpy()
        p_s1 = {
            "lightgbm": tm42["clf_t"].predict_proba(X_s1)[:, 1],
            "hgt": torch.sigmoid(tm42["hgt"](test_g.x_dict, test_g.edge_index_dict)[te_mask]).cpu().numpy(),
            "layernorm_graphsage": torch.sigmoid(tm42["sage"](test_g.x_dict, test_g.edge_index_dict)[te_mask]).cpu().numpy(),
            "hgt_emb_lightgbm": tm42["cf_h"].predict_proba(np.hstack([X_s1, he1]))[:, 1],
            "graphsage_emb_lightgbm": tm42["cf_s"].predict_proba(np.hstack([X_s1, se1]))[:, 1],
        }
    ctrl80 = CausalAdaptiveCoverageController(0.80, mode="rolling_quantile", window_size=500, update_stride=25)
    ctrl80.fit_val(val_rel_by_seed[42]["policy_b_disagreement_only"], split="val")
    perf_rows = []
    for bs in (1, 8, 32, 64, 128):
        e2e = []
        for rep in range(25):
            st = (rep * bs) % max(1, len(te_oids) - bs)
            sl = slice(st, st + bs)
            outs_b = [StandardizedModelOutput(m, "s54", "test", te_oids[sl], p_s1[m][sl]) for m in p_s1]
            tb0 = time.perf_counter()
            _, al_b = align_model_outputs(outs_b)
            dis_b = compute_pairwise_disagreement(al_b)["per_order_std"]
            f7_b = tm42["fusion"].predict_all_strategies(outs_b)["F7_reliability_weighted"]
            rs_b = compute_policy_reliability("policy_b_disagreement_only", f7_b, dis_b, 5, 5)
            _ = ctrl80.apply_causal_stream(rs_b)
            e2e.append((time.perf_counter() - tb0) * 1000.0)
        med = float(np.median(e2e))
        perf_rows.append({
            "batch_size": bs, "repeats": 25,
            "median_ms": round(med, 3), "p95_ms": round(float(np.percentile(e2e, 95)), 3),
            "p99_ms": round(float(np.percentile(e2e, 99)), 3),
            "throughput_orders_per_sec": round(bs / max(1e-6, med / 1000.0), 1),
        })

    # Plots
    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    # 1. Quantile Optimization Speedup Plot
    fig, ax = plt.subplots(figsize=(7, 4))
    ws = [str(r["window_size"]) for r in q_opt_bench["stream_5000_comparison"]]
    bef = [r["before_naive_median_ms"] for r in q_opt_bench["stream_5000_comparison"]]
    aft = [r["after_sorted_window_median_ms"] for r in q_opt_bench["stream_5000_comparison"]]
    x = np.arange(len(ws))
    ax.bar(x - 0.18, bef, width=0.35, label="Before (np.quantile)")
    ax.bar(x + 0.18, aft, width=0.35, label="After (SortedWindowQuantile)")
    ax.set_xticks(x)
    ax.set_xticklabels([f"W={w}" for w in ws])
    ax.set_ylabel("Median Latency (ms / 5000 orders)")
    ax.set_title("Sprint 54 Quantile Controller Optimization")
    ax.legend()
    fig.tight_layout()
    fig.savefig(exp_dir / "quantile_optimization_latency.png", dpi=120)
    plt.close(fig)

    # 2. Decision Threshold F1 under Drift Plot
    fig, ax = plt.subplots(figsize=(8, 4.5))
    drift_scens = ["S1_stable_baseline", "S2_mild_drift_0.3std", "S3_moderate_drift_0.8std", "S4_severe_drift_1.5std", "S14_realignment_enabled"]
    for tname in ("fixed_0.5", "val_max_f1", "cost_sensitive", "calibration_assisted_unlabeled_quantile"):
        f1s = [scenarios[sk]["decision_thresholds"][tname]["f1"]["mean"] for sk in drift_scens]
        ax.plot(["S1", "S2", "S3", "S4", "S14"], f1s, marker="o", label=tname)
    ax.set_ylabel("Mean F1 (5 seeds)")
    ax.set_title("Sprint 54 Decision Threshold Strategies Under Feature Drift")
    ax.legend(fontsize=8)
    fig.tight_layout()
    fig.savefig(exp_dir / "decision_threshold_f1_recovery.png", dpi=120)
    plt.close(fig)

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
        "sprint53_audit": s53_audit,
        "quantile_optimization_benchmark": q_opt_bench,
        "large_30k_metadata": {
            "dataset_hash": lg_hash,
            "leakage_audit_summary": lg_leakage["summary"],
        },
        "sprint54_leakage_audit": s54_leakage,
        "scenarios_30k_s1_to_s17": scenarios,
        "drift_streams": drift_streams_summary,
        "batch_latency_30k": perf_rows,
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
    (exp_dir / "sprint54_summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    (out_root / "sprint54_latest_summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    return summary


if __name__ == "__main__":
    res = run_sprint54_pipeline()
    print(json.dumps({
        "experiment_id": res["experiment_id"],
        "duration_seconds": res["duration_seconds"],
        "quantile_opt": res["quantile_optimization_benchmark"],
        "leakage": res["sprint54_leakage_audit"]["status"],
        "s4_decision_thresholds": res["scenarios_30k_s1_to_s17"]["S4_severe_drift_1.5std"]["decision_thresholds"],
        "s4_pol_b_rolling": res["scenarios_30k_s1_to_s17"]["S4_severe_drift_1.5std"]["selective_policies"]["policy_b_disagreement_only__rolling_quantile__cov80"],
    }, indent=2))
