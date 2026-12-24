"""
SHOPIVO Sprint 60 — Baseline-Normalized Disagreement Calibration,
Graph-Health Calibration & Reliability-State Stability.

Strictly offline research script. Stores all artifacts under `ml/reports/graph_experiments/sprint60/`.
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

from src.evaluation.drift_detector import compute_graph_drift, compute_psi
from src.evaluation.graph_leakage_audit import run_graph_leakage_audit
from src.graph.hin_builder import build_split_snapshots
from src.models.graph.calibrated_reliability_states import (
    STATE_SEMANTICS,
    BaselineNormalizedFPMonitor,
)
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
from src.models.graph.sprint60_calibration import (
    DISAGREEMENT_POLICIES,
    DisagreementCalibrator,
    GraphHealthCalibrator,
    StateTransitionStabilizer,
)
from src.training.sprint52_benchmarks import _train_models

ML_ROOT = Path(__file__).resolve().parents[2]


def run_sprint60_pipeline(
    large_dataset_dir: str | Path = ML_ROOT / "data" / "synthetic_hin" / "sprint45_large_30k",
    output_root: str | Path = ML_ROOT / "reports" / "graph_experiments" / "sprint60",
    seeds: Sequence[int] = (42, 123, 2026, 777, 999),
) -> Dict[str, Any]:
    t0 = time.perf_counter()
    exp_id = f"sprint60_{datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ')}"
    exp_dir = Path(output_root) / exp_id
    exp_dir.mkdir(parents=True, exist_ok=True)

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

    gd_tr_va = float(compute_graph_drift(tr_g, val_g)["structural_drift_score"])
    val_gd_samples = [gd_tr_va * f for f in (0.70, 0.85, 0.95, 1.00, 1.05)]

    t_tr0 = time.perf_counter()
    trained = {s: _train_models(snaps, lg_hash, s, epochs=12) for s in seeds}
    print(f"[Sprint60] 5-seed 30K training done in {time.perf_counter() - t_tr0:.1f}s", flush=True)

    dis_cals: Dict[int, DisagreementCalibrator] = {}
    gh_cals: Dict[int, GraphHealthCalibrator] = {}
    fp_mons: Dict[int, BaselineNormalizedFPMonitor] = {}
    cals: Dict[int, AuditableThresholdCalibrator] = {}
    val_rels: Dict[int, np.ndarray] = {}
    val_d_scales: Dict[int, float] = {}
    seed_dis_baselines: List[Dict[str, Any]] = []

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
        vouts = [StandardizedModelOutput(m, "s60", "val", va_oids, vp[m]) for m in vp]
        _, al_v = align_model_outputs(vouts)
        dis_v = compute_pairwise_disagreement(al_v)["per_order_std"]

        dc = DisagreementCalibrator()
        dc_info = dc.fit_val(dis_v, model_probs_val=vp, split="val")
        dis_cals[s] = dc
        seed_dis_baselines.append({"seed": s, **dc_info["baseline_stats"]})

        ghc = GraphHealthCalibrator()
        ghc.fit_val(val_raw_gd_samples=val_gd_samples, val_edge_density=1.0, split="val")
        gh_cals[s] = ghc

        f7_v = tm["fusion"].predict_all_strategies(vouts)["F7_reliability_weighted"]
        cal = AuditableThresholdCalibrator()
        cal.fit(y_va, f7_v, split="val", timestamps=np.arange(len(y_va), dtype=float), sample_ids=va_oids, require_chronological=True)
        cals[s] = cal

        mon = BaselineNormalizedFPMonitor(target_budget_fp_per_1k=25.0)
        mon.fit_val(y_va, f7_v, threshold=cal.fp_budget_thresholds[25], val_graph_drift_samples=val_gd_samples, val_cont_psi_baseline=0.04, split="val")
        fp_mons[s] = mon

        d_sc = fit_disagreement_scale(dis_v, split="val")
        val_d_scales[s] = d_sc
        val_rels[s] = compute_policy_reliability("policy_d_disagreement_drift", f7_v, dis_v, 5, 5, 0.0, 0.0, d_sc)

    dis_base_agg = aggregate_seed_metrics_strict(seed_dis_baselines)
    dis_artifact = {"per_seed": seed_dis_baselines, "aggregate": dis_base_agg, "pair_means_seed42": dis_cals[seeds[0]].pair_means}
    (exp_dir / "disagreement_baselines.json").write_text(json.dumps(dis_artifact, indent=2), encoding="utf-8")

    def _shift_g(mult: float = 0.0, drop_e: float = 0.0, degrade: bool = False, rel_only: str | None = None):
        gc = copy.deepcopy(test_g)
        if mult != 0.0:
            gc["order"].x = gc["order"].x + mult * test_g["order"].x.std(dim=0, keepdim=True)
        if degrade:
            gc["order"].x[:, 1:] = 0.0
        if drop_e > 0.0:
            rng = np.random.default_rng(42)
            for et in gc.edge_types:
                if rel_only is not None and et[1] != rel_only:
                    continue
                ei = gc[et].edge_index
                if ei.shape[1] > 0:
                    keep = rng.random(ei.shape[1]) >= drop_e
                    gc[et].edge_index = ei[:, torch.from_numpy(keep)]
        return gc

    def _infer_g(g_in: Any, drop_hgt: bool = False, drop_sage: bool = False, drop_tab: bool = False) -> Dict[str, Any]:
        X_te = g_in["order"].x[te_mask].cpu().numpy()
        gd = compute_graph_drift(val_g, g_in)
        tot_edges_ref = sum(int(test_g[et].edge_index.shape[1]) for et in test_g.edge_types)
        tot_edges_cur = sum(int(g_in[et].edge_index.shape[1]) for et in g_in.edge_types)
        edge_ret = float(tot_edges_cur / max(1, tot_edges_ref))
        # Isolated order ratio (orders with 0 incident edges in user_order)
        uo_ei = g_in[("user", "places", "order")].edge_index if ("user", "places", "order") in g_in.edge_types else None
        if uo_ei is not None and uo_ei.numel() > 0:
            conn_orders = torch.unique(uo_ei[1])
            iso_ratio = float(1.0 - (len(conn_orders) / max(1, g_in["order"].num_nodes)))
        else:
            iso_ratio = 1.0 if tot_edges_cur == 0 else 0.0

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
                    m, "s60", "test", te_oids, pr[m],
                    available=not ((drop_hgt and "hgt" in m) or (drop_sage and "sage" in m) or (drop_tab and m == "lightgbm")),
                )
                for m in pr
            ]
            _, al = align_model_outputs(outs)
            dis = compute_pairwise_disagreement(al)["per_order_std"] if len(al) >= 2 else np.zeros(len(X_te))
            f7 = tm["fusion"].predict_all_strategies(outs, structural_drift_score=gd["structural_drift_score"])["F7_reliability_weighted"]
            by_seed[s] = {"f7": f7, "dis": dis}

        return {
            "X_te": X_te,
            "raw_gd": float(gd["structural_drift_score"]),
            "degree_drift": float(gd.get("degree_drift", gd["structural_drift_score"])),
            "edge_ret": edge_ret,
            "iso_ratio": float(np.clip(iso_ratio, 0.0, 1.0)),
            "avail_ratio": avail_m / 5.0,
            "by_seed": by_seed,
        }

    inf_s1 = _infer_g(test_g)
    inf_s2 = _infer_g(_shift_g(0.3))
    inf_s3 = _infer_g(_shift_g(0.8))
    inf_s4 = _infer_g(_shift_g(1.5))
    inf_s12 = _infer_g(_shift_g(0.0, 0.0, degrade=True))
    inf_nohgt = _infer_g(test_g, drop_hgt=True)
    inf_nosage = _infer_g(test_g, drop_sage=True)
    inf_notab = _infer_g(test_g, drop_tab=True)
    inf_multi = _infer_g(test_g, drop_hgt=True, drop_sage=True)

    # 1. Graph-Health Sweep (10% to 80% + relation-specific + combined)
    gh_rows: List[Dict[str, Any]] = []
    gh_specs = [
        ("sparsity_10pct", _shift_g(0.0, 0.10)),
        ("sparsity_20pct", _shift_g(0.0, 0.20)),
        ("sparsity_30pct", _shift_g(0.0, 0.30)),
        ("sparsity_40pct", _shift_g(0.0, 0.40)),
        ("sparsity_50pct", _shift_g(0.0, 0.50)),
        ("sparsity_60pct", _shift_g(0.0, 0.60)),
        ("sparsity_70pct", _shift_g(0.0, 0.70)),
        ("sparsity_80pct", _shift_g(0.0, 0.80)),
        ("user_order_loss_50pct", _shift_g(0.0, 0.50, rel_only="places")),
        ("combined_sev_feat_40sp", _shift_g(1.5, 0.40)),
    ]
    gh_inf_map: Dict[str, Any] = {}
    for gname, g_obj in gh_specs:
        inf_g = _infer_g(g_obj)
        gh_inf_map[gname] = inf_g
        gh_assess = gh_cals[seeds[0]].assess(inf_g["raw_gd"], inf_g["edge_ret"], inf_g["iso_ratio"], inf_g["degree_drift"])
        runs_g = []
        for s in seeds:
            d_s = inf_g["by_seed"][s]
            st_g = gh_assess["graph_health_state"]
            tcov = 0.0 if st_g == "GRAPH_SEVERE" else (0.65 if st_g == "GRAPH_DEGRADED" else 0.85)
            if tcov > 0.0:
                ctrl = CausalAdaptiveCoverageController(tcov, mode="ew_quantile", window_size=300, ew_alpha=0.015, update_stride=50)
                ctrl.fit_val(val_rels[s], split="val")
                rel_s = compute_policy_reliability("policy_d_disagreement_drift", d_s["f7"], d_s["dis"], 5, 5, 0.0, gh_assess["graph_health_risk"], val_d_scales[s])
                app = ctrl.apply_causal_stream(rel_s)
                sel = compute_sprint53_selective_metrics(y_te_base, d_s["f7"], app["covered_mask"], d_s["dis"], include_all_and_abstained=False, include_deciles=False)
                ret = sel["retained_orders"]
                runs_g.append({"seed": s, "ml_coverage": app["actual_coverage"], "fraud_retention_rate": sel["fraud_retention_rate"], "pr_auc": ret.get("pr_auc"), "f1": ret.get("f1")})
            else:
                runs_g.append({"seed": s, "ml_coverage": 0.0, "fraud_retention_rate": 0.0, "pr_auc": None, "f1": None})
        agg_g = aggregate_seed_metrics_strict(runs_g)
        gh_rows.append({
            "scenario": gname,
            "graph_health_state": gh_assess["graph_health_state"],
            "raw_gd": gh_assess["raw_graph_drift"],
            "adj_gd": gh_assess["adjusted_graph_drift"],
            "relation_loss": gh_assess["relation_loss"],
            "iso_ratio": gh_assess["isolated_node_ratio"],
            "health_risk": gh_assess["graph_health_risk"],
            "ml_coverage_mean": agg_g["ml_coverage"]["mean"],
            "fraud_ret_mean": agg_g["fraud_retention_rate"]["mean"],
            "pr_auc_mean": agg_g["pr_auc"]["mean"],
        })

    # 2. Disagreement Policy Comparison + Reliability State Matrix + FP Monitor Validation (5 seeds)
    scen_list = [
        ("01_stationary", inf_s1, 0.12),
        ("02_prevalence_25pct", inf_s1, 0.25),
        ("03_mild_drift_0.3std", inf_s2, 0.12),
        ("04_moderate_drift_0.8std", inf_s3, 0.12),
        ("05_severe_drift_1.5std", inf_s4, 0.12),
        ("06_sparsity_40pct", gh_inf_map["sparsity_40pct"], 0.12),
        ("07_sparsity_70pct", gh_inf_map["sparsity_70pct"], 0.12),
        ("08_cold_start_degrad", inf_s12, 0.12),
        ("09_missing_hgt", inf_nohgt, 0.12),
        ("10_missing_graphsage", inf_nosage, 0.12),
        ("11_missing_tabular", inf_notab, 0.12),
        ("12_multi_outage", inf_multi, 0.12),
        ("13_combined_sev_40sp", gh_inf_map["combined_sev_feat_40sp"], 0.12),
    ]

    dis_pol_rows: List[Dict[str, Any]] = []
    rel_matrix_rows: List[Dict[str, Any]] = []
    fp_val_rows: List[Dict[str, Any]] = []

    for sname, inf_src, prev_p in scen_list:
        idx = np.arange(len(y_te_base)) if prev_p == 0.12 else resample_for_prevalence(y_te_base, prev_p, total_samples=6000, seed=42)
        y_sub = y_te_base[idx]
        X_sub = inf_src["X_te"][idx]
        obs_psi = float(compute_psi(X_va[:, 0], X_sub[:, 0]))
        gh_a = gh_cals[seeds[0]].assess(inf_src["raw_gd"], inf_src["edge_ret"], inf_src["iso_ratio"], inf_src["degree_drift"])

        # Evaluate 7 disagreement policies across 5 seeds
        for pol in DISAGREEMENT_POLICIES:
            pol_runs = []
            for s in seeds:
                d_s = inf_src["by_seed"][s]
                res_p = dis_cals[s].evaluate_policy(pol, d_s["dis"][idx], d_s["f7"][idx], inf_src["avail_ratio"], gh_a["graph_health_risk"])
                pol_runs.append(res_p)
            dis_pol_rows.append({
                "scenario": sname, "policy": pol,
                "obs_dis_mean": round(float(np.mean([r["observed_mean"] for r in pol_runs])), 4),
                "policy_score_mean": round(float(np.mean([r["policy_score"] for r in pol_runs])), 4),
                "flag_uncertain_rate": round(float(np.mean([r["flag_uncertain"] for r in pol_runs])), 4),
                "flag_severe_rate": round(float(np.mean([r["flag_severe"] for r in pol_runs])), 4),
            })

        # Full Sprint 60 Calibrated Reliability State Matrix (using baseline_subtracted disagreement + GraphHealthCalibrator + BaselineNormalizedFPMonitor)
        state_runs: List[Dict[str, Any]] = []
        mon_runs: List[Dict[str, Any]] = []
        for s in seeds:
            d_s = inf_src["by_seed"][s]
            f7_sub = d_s["f7"][idx]
            dis_sub = d_s["dis"][idx]
            dis_res = dis_cals[s].evaluate_policy("baseline_subtracted", dis_sub, f7_sub, inf_src["avail_ratio"], gh_a["graph_health_risk"])
            cal_out = cals[s].predict_calibrated(f7_sub, min(1.0, obs_psi), float(np.mean(dis_sub)), inf_src["avail_ratio"])
            pred_pos_r = float(np.mean(f7_sub >= cals[s].fp_budget_thresholds[25]))
            mon_out = fp_mons[s].assess(pred_pos_r, len(y_sub), obs_psi, inf_src["raw_gd"], float(np.mean(dis_sub)), cal_out["prevalence_estimates"]["uncertainty"], inf_src["avail_ratio"], use_baseline_normalization=True)

            # Sprint 60 calibrated state decision
            if inf_src["avail_ratio"] < 0.60 or gh_a["graph_health_state"] == "GRAPH_SEVERE":
                g_state = "RESEARCH_RULE_BASELINE_FALLBACK"
            elif dis_res["flag_severe"] or mon_out["monitor_uncertainty"] >= 0.55:
                g_state = "ML_ABSTAIN"
            elif dis_res["flag_uncertain"] or mon_out["adjusted_cont_psi"] >= 0.25:
                g_state = "ML_UNCERTAIN"
            elif gh_a["graph_health_state"] == "GRAPH_DEGRADED" or inf_src["avail_ratio"] < 0.90:
                g_state = "ML_DEGRADED"
            else:
                g_state = "ML_RELIABLE"

            tcov = float(STATE_SEMANTICS[g_state]["coverage_target"])
            if tcov > 0.0:
                ctrl = CausalAdaptiveCoverageController(tcov, mode="ew_quantile", window_size=300, ew_alpha=0.015, update_stride=50)
                ctrl.fit_val(val_rels[s], split="val")
                rel_s = compute_policy_reliability("policy_d_disagreement_drift", f7_sub, dis_sub, max(1, int(round(inf_src["avail_ratio"] * 5))), 5, min(1.0, mon_out["adjusted_cont_psi"]), gh_a["graph_health_risk"], val_d_scales[s])
                app = ctrl.apply_causal_stream(rel_s)
                if g_state == "ML_UNCERTAIN":
                    d_p, d_th = cal_out["p_cal"], cal_out["dynamic_thresholds"]["s54_unlabeled_quantile"]
                else:
                    d_p, d_th = cal_out["post_cons"], cal_out["dynamic_thresholds"]["prevalence_aware_bayes_em"]
                sel_m = compute_sprint53_selective_metrics(y_sub, d_p, app["covered_mask"], dis_sub, threshold=d_th, include_all_and_abstained=False, include_deciles=False)
                ret = sel_m["retained_orders"]
                state_runs.append({"seed": s, "state": g_state, "ml_coverage": app["actual_coverage"], "fraud_retention_rate": sel_m["fraud_retention_rate"], "pr_auc": ret.get("pr_auc"), "f1": ret.get("f1"), "precision": ret.get("precision"), "recall": ret.get("recall"), "fp_per_1000": ret.get("fp_per_1000")})
            else:
                state_runs.append({"seed": s, "state": g_state, "ml_coverage": 0.0, "fraud_retention_rate": 0.0, "pr_auc": None, "f1": None, "precision": None, "recall": None, "fp_per_1000": None})

            b25_th = cals[s].fp_budget_thresholds[25]
            yp_b25 = (f7_sub >= b25_th).astype(int)
            act_fp_1k = float((np.sum((y_sub == 0) & (yp_b25 == 1)) / max(1, np.sum(y_sub == 0))) * 1000.0)
            mon_runs.append({"actual_fp_1k": act_fp_1k, "est_fp_1k": mon_out["drift_adjusted_est_fp_per_1k"], "budget_state": mon_out["budget_state"], "uncertainty": mon_out["monitor_uncertainty"]})

        agg_st = aggregate_seed_metrics_strict(state_runs)
        rel_matrix_rows.append({
            "scenario": sname,
            "state": state_runs[0]["state"],
            "graph_health": gh_a["graph_health_state"],
            "ml_cov_mean": agg_st["ml_coverage"]["mean"],
            "fraud_ret_mean": agg_st["fraud_retention_rate"]["mean"],
            "pr_auc_mean": agg_st["pr_auc"]["mean"],
            "f1_mean": agg_st["f1"]["mean"],
            "fp1k_mean": agg_st["fp_per_1000"]["mean"],
        })
        fp_val_rows.append({
            "scenario": sname,
            "budget_state": mon_runs[0]["budget_state"],
            "actual_fp_1k_mean": round(float(np.mean([r["actual_fp_1k"] for r in mon_runs])), 2),
            "est_fp_1k_mean": round(float(np.mean([r["est_fp_1k"] for r in mon_runs])), 2),
            "uncertainty_mean": round(float(np.mean([r["uncertainty"] for r in mon_runs])), 4),
            "actual_violation": any(r["actual_fp_1k"] > 37.5 for r in mon_runs),
            "flagged": mon_runs[0]["budget_state"] != "BUDGET_STABLE",
        })

    # 3. State Transition Stability (raw vs hysteresis vs min_dwell vs ewma)
    osc_risk = np.array([0.1, 0.15, 0.55, 0.2, 0.6, 0.15, 0.8, 0.35, 0.85, 0.2, 0.1, 0.5, 0.55, 0.6, 0.25, 0.1, 0.1])
    trans_rows = []
    for m_tr in ("raw", "hysteresis", "min_dwell", "ewma"):
        tr_res = StateTransitionStabilizer(mode=m_tr, min_dwell=2, ewma_alpha=0.4).simulate(osc_risk)
        trans_rows.append({"mode": m_tr, "steps": tr_res["steps"], "transitions": tr_res["transitions"], "oscillation_rate": tr_res["oscillation_rate"]})

    # 4. Availability Thresholds (0.40..0.80)
    avail_rows = []
    for th in (0.40, 0.50, 0.60, 0.70, 0.80):
        for o_name, inf_o in (("missing_hgt_0.60", inf_nohgt), ("missing_tab_0.80", inf_notab), ("multi_outage_0.20", inf_multi)):
            fallback = inf_o["avail_ratio"] < th
            avail_rows.append({"threshold": th, "outage": o_name, "avail_ratio": inf_o["avail_ratio"], "routes_to_fallback": fallback})

    for fname, rows in (
        ("graph_health_results.csv", gh_rows),
        ("disagreement_policy_results.csv", dis_pol_rows),
        ("reliability_state_matrix.csv", rel_matrix_rows),
        ("fp_monitor_validation.csv", fp_val_rows),
        ("state_transition_results.csv", trans_rows),
        ("availability_results.csv", avail_rows),
    ):
        with (exp_dir / fname).open("w", newline="", encoding="utf-8") as f:
            w = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
            w.writeheader()
            w.writerows(rows)

    # 5. Benchmarks (bs=1..128)
    bench_rows = []
    for bs in (1, 8, 32, 64, 128):
        e2e = []
        for rep in range(25):
            st = (rep * bs) % max(1, len(te_oids) - bs)
            sl = slice(st, st + bs)
            d_b = inf_s1["by_seed"][42]["dis"][sl]
            f_b = inf_s1["by_seed"][42]["f7"][sl]
            tb0 = time.perf_counter()
            _ = dis_cals[42].evaluate_policy("baseline_subtracted", d_b, f_b, 1.0, 0.0)
            _ = gh_cals[42].assess(inf_s1["raw_gd"], inf_s1["edge_ret"], inf_s1["iso_ratio"], inf_s1["degree_drift"])
            _ = fp_mons[42].assess(0.12, bs, 0.02, inf_s1["raw_gd"], float(np.mean(d_b)), 0.05, 1.0)
            e2e.append((time.perf_counter() - tb0) * 1000.0)
        med = float(np.median(e2e))
        bench_rows.append({"batch_size": bs, "repeats": 25, "median_ms": round(med, 3), "p95_ms": round(float(np.percentile(e2e, 95)), 3), "p99_ms": round(float(np.percentile(e2e, 99)), 3), "throughput_orders_per_sec": round(bs / max(1e-6, med / 1000.0), 1)})

    leak_checks = {}
    try:
        DisagreementCalibrator().fit_val(np.array([0.1, 0.2]), split="test")
        leak_checks["disagreement_cal_rejects_test"] = False
    except ValueError:
        leak_checks["disagreement_cal_rejects_test"] = True
    try:
        GraphHealthCalibrator().fit_val(split="test")
        leak_checks["graph_health_cal_rejects_test"] = False
    except ValueError:
        leak_checks["graph_health_cal_rejects_test"] = True
    leak_audit = {"status": "PASS" if all(leak_checks.values()) else "FAIL", "checks": leak_checks}

    (exp_dir / "benchmark_results.json").write_text(json.dumps(bench_rows, indent=2), encoding="utf-8")
    (exp_dir / "leakage_audit.json").write_text(json.dumps(leak_audit, indent=2), encoding="utf-8")

    summary = {
        "experiment_id": exp_id,
        "timestamp": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H%M%SZ"),
        "duration_seconds": round(time.perf_counter() - t0, 2),
        "seeds": list(seeds),
        "environment": {"python_version": platform.python_version(), "torch_version": torch.__version__, "torch_geometric_version": torch_geometric.__version__, "cuda_available": torch.cuda.is_available(), "os": platform.platform(), "cpu_count": os.cpu_count()},
        "large_30k_leakage": lg_leakage["summary"],
        "leakage_audit": leak_audit,
        "disagreement_baselines": dis_artifact["aggregate"],
        "graph_health_summary": gh_rows,
        "reliability_state_matrix": rel_matrix_rows,
        "fp_monitor_validation": fp_val_rows,
        "state_transitions": trans_rows,
        "batch_latency_30k": bench_rows,
        "rss_memory_mb": round(psutil.Process(os.getpid()).memory_info().rss / (1024 * 1024), 2),
        "safety_state": {"ml_scoring_enabled": False, "shadow_scoring_enabled": False, "canary_scoring_enabled": False, "hybrid_production_scoring_enabled": False, "rule_based_engine_authoritative": True, "live_payments_enabled": False},
    }
    (exp_dir / "sprint60_summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    (Path(output_root) / "sprint60_latest_summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    return summary


if __name__ == "__main__":
    res = run_sprint60_pipeline()
    print(json.dumps({
        "experiment_id": res["experiment_id"],
        "duration_seconds": res["duration_seconds"],
        "leakage": res["leakage_audit"],
        "disagreement_baselines": res["disagreement_baselines"],
        "reliability_state_matrix": res["reliability_state_matrix"],
        "fp_monitor_validation": res["fp_monitor_validation"],
        "state_transitions": res["state_transitions"],
        "batch_latency": res["batch_latency_30k"],
    }, indent=2))
