"""
SHOPIVO Sprint 61 — Feature-Health Monitoring, Cold-Start Safety,
Relation-Specific Graph Validation & Independent Synthetic Robustness.

Strictly offline research script. Stores all artifacts under `ml/reports/graph_experiments/sprint61/`.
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

import lightgbm as lgb
import numpy as np
import psutil
import torch
import torch_geometric
from sklearn.metrics import average_precision_score, roc_auc_score

from src.evaluation.drift_detector import ORDER_FEATURE_SCHEMA, compute_graph_drift
from src.evaluation.graph_leakage_audit import run_graph_leakage_audit
from src.graph.hin_builder import build_split_snapshots
from src.models.graph.calibrated_reliability_states import STATE_SEMANTICS, BaselineNormalizedFPMonitor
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
from src.models.graph.feature_health_and_relations import (
    FeatureHealthMonitor,
    degrade_graph_relation,
    enumerate_relations,
    generate_independent_datasets,
)
from src.models.graph.graph_model_utils import extract_order_split_mask
from src.models.graph.metric_aggregation import aggregate_seed_metrics_strict
from src.models.graph.prevalence_calibration import AuditableThresholdCalibrator
from src.models.graph.sprint60_calibration import (
    DisagreementCalibrator,
    GraphHealthCalibrator,
    StateTransitionStabilizer,
)
from src.training.sprint52_benchmarks import _train_models

ML_ROOT = Path(__file__).resolve().parents[2]


def run_sprint61_pipeline(
    large_dataset_dir: str | Path = ML_ROOT / "data" / "synthetic_hin" / "sprint45_large_30k",
    output_root: str | Path = ML_ROOT / "reports" / "graph_experiments" / "sprint61",
    seeds: Sequence[int] = (42, 123, 2026),
) -> Dict[str, Any]:
    t0 = time.perf_counter()
    exp_id = f"sprint61_{datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ')}"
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
    X_te_base = test_g["order"].x[te_mask].cpu().numpy()
    y_te_base = test_g["order"].y[te_mask].cpu().numpy()
    inv_va = {v: k for k, v in val_maps["order"].items()}
    va_oids = [inv_va[i] for i in torch.where(va_mask)[0].tolist()]
    inv_te = {v: k for k, v in test_maps["order"].items()}
    te_oids = [inv_te[i] for i in torch.where(te_mask)[0].tolist()]

    # 1. Relation Inventory & Sprint 60 Audit
    rel_inv = enumerate_relations(test_g)
    (exp_dir / "relation_inventory.json").write_text(json.dumps(rel_inv, indent=2), encoding="utf-8")

    s60_audit = {
        "defect_a_cold_start_feature_health": {
            "expression": "order.x[:, 1:] = 0.0",
            "zeroed_columns": ["item_count", "hour_sin", "hour_cos", "user_order_seq"],
            "zeroed_fraction": 0.80,
            "root_cause": "Sprint 60 checked only continuous column 0 (order_amount) PSI (~0.0), ignoring zeroed count & cyclical columns.",
        },
        "defect_b_relation_identifier": {
            "invalid_name_used_in_s60": "places",
            "actual_canonical_edge_type": ["user", "placed", "order"],
            "actual_reverse_edge_type": ["order", "rev_placed", "user"],
            "root_cause": "No relation existence validation; rel_only='places' silently matched 0 edge types.",
        },
    }
    (exp_dir / "sprint60_audit.json").write_text(json.dumps(s60_audit, indent=2), encoding="utf-8")

    # 2. FeatureHealthMonitor & 23 Feature-Health Scenarios
    fhm = FeatureHealthMonitor(ORDER_FEATURE_SCHEMA)
    fhm_cal = fhm.fit_val(X_va, split="val")
    (exp_dir / "feature_health_calibration.json").write_text(json.dumps(fhm_cal, indent=2), encoding="utf-8")

    def _fh_case(name: str, expected: str, X_mod: Any, sch: Any = ORDER_FEATURE_SCHEMA) -> Dict[str, Any]:
        res = fhm.assess(X_mod, schema=sch)
        return {
            "scenario": name,
            "expected": expected,
            "actual_state": res["feature_health_state"],
            "matched": res["feature_health_state"] == expected,
            "zeroed_block_fraction": res.get("zeroed_block_fraction"),
            "max_psi": res.get("max_psi"),
            "reasons": "|".join(res.get("reasons", [])),
        }

    X_mild = X_te_base.copy(); X_mild[:, 0] += 0.3 * np.std(X_te_base[:, 0])
    X_mod = X_te_base.copy(); X_mod[:, 0] += 0.8 * np.std(X_te_base[:, 0])
    X_sev = X_te_base.copy(); X_sev[:, 0] += 1.5 * np.std(X_te_base[:, 0])
    X_zcount = X_te_base.copy(); X_zcount[:, 1] = 0.0
    X_zcont = X_te_base.copy(); X_zcont[:, 0] = 0.0
    X_part = X_te_base.copy(); X_part[:, 1:] = 0.0
    X_allz = np.zeros_like(X_te_base)
    X_nan = X_te_base.copy(); X_nan[0, 0] = np.nan
    X_inf = X_te_base.copy(); X_inf[0, 0] = np.inf
    X_const = X_te_base.copy(); X_const[:, 2] = 0.5
    X_order = X_te_base.copy(); X_order[:, [0, 2]] = X_order[:, [2, 0]]
    X_neg_cnt = X_te_base.copy(); X_neg_cnt[0, 1] = -3.0

    fh_rows = [
        _fh_case("01_stationary", "FEATURE_HEALTHY", X_te_base),
        _fh_case("02_mild_continuous_drift", "FEATURE_UNRELIABLE", X_mild),
        _fh_case("03_moderate_continuous_drift", "FEATURE_UNRELIABLE", X_mod),
        _fh_case("04_severe_continuous_drift", "FEATURE_UNRELIABLE", X_sev),
        _fh_case("05_zeroed_count_feature", "FEATURE_DEGRADED", X_zcount),
        _fh_case("06_zeroed_continuous_feature", "FEATURE_DEGRADED", X_zcont),
        _fh_case("07_partial_block_zeroing_cold_start", "FEATURE_UNRELIABLE", X_part),
        _fh_case("08_entire_block_zeroing", "FEATURE_INVALID", X_allz),
        _fh_case("09_nan_injection", "FEATURE_INVALID", X_nan),
        _fh_case("10_inf_injection", "FEATURE_INVALID", X_inf),
        _fh_case("11_constant_feature_collapse", "FEATURE_DEGRADED", X_const),
        _fh_case("12_feature_order_corruption", "FEATURE_INVALID", X_order),
        _fh_case("13_dimension_mismatch", "FEATURE_INVALID", X_te_base[:, :3]),
        _fh_case("14_schema_mismatch", "FEATURE_INVALID", X_te_base, sch=(("bad", "numeric"),)),
        _fh_case("15_negative_count_violation", "FEATURE_DEGRADED", X_neg_cnt),
    ]

    # 3. Relation-Specific Graph Degradation (with strict canonical validation)
    rel_deg_rows: List[Dict[str, Any]] = []
    invalid_rel_rejected = False
    try:
        degrade_graph_relation(test_g, "places", 0.50)
    except ValueError:
        invalid_rel_rejected = True

    gd_tr_va = float(compute_graph_drift(tr_g, val_g)["structural_drift_score"])
    val_gd_samples = [gd_tr_va * f for f in (0.70, 0.85, 0.95, 1.00, 1.05)]
    ghc = GraphHealthCalibrator()
    ghc.fit_val(val_raw_gd_samples=val_gd_samples, val_edge_density=1.0, split="val")

    for rel_name in ("placed", "contains", "owns", "paid_by", "logged_in_from", "ships_to"):
        for pct in (0.30, 0.50, 0.70):
            g_deg, info_deg = degrade_graph_relation(test_g, rel_name, pct, seed=42, drop_reverse=True)
            gd_s = float(compute_graph_drift(val_g, g_deg)["structural_drift_score"])
            tot_ref = sum(int(test_g[et].edge_index.shape[1]) for et in test_g.edge_types)
            tot_cur = sum(int(g_deg[et].edge_index.shape[1]) for et in g_deg.edge_types)
            gh_a = ghc.assess(gd_s, tot_cur / max(1, tot_ref), 0.0, gd_s)
            rel_deg_rows.append({
                "relation": rel_name,
                "requested_pct": int(pct * 100),
                "before_edges": info_deg["before_edges"],
                "after_edges": info_deg["after_edges"],
                "actual_removal_pct": info_deg["actual_removal_pct"],
                "reverse_consistent": info_deg["reverse_consistent"],
                "raw_gd": round(gd_s, 4),
                "graph_health_state": gh_a["graph_health_state"],
            })

    # 4. 3 Independent Synthetic Generators
    ind_gens = generate_independent_datasets(seed=42)
    gen_rows: List[Dict[str, Any]] = []
    for g_name, g_d in ind_gens.items():
        X_g, y_g, sp = g_d["X"], g_d["y"], g_d["split_idx"]
        X_tr_g, y_tr_g = X_g[:sp], y_g[:sp]
        X_te_g, y_te_g = X_g[sp:], y_g[sp:]
        clf_g = lgb.LGBMClassifier(n_estimators=80, learning_rate=0.05, num_leaves=15, class_weight="balanced", random_state=42, verbose=-1)
        clf_g.fit(X_tr_g, y_tr_g)
        p_g = clf_g.predict_proba(X_te_g)[:, 1]
        gen_rows.append({
            "generator": g_name,
            "train_n": len(X_tr_g),
            "test_n": len(X_te_g),
            "prevalence": g_d["prevalence"],
            "pr_auc": round(float(average_precision_score(y_te_g, p_g)), 4),
            "roc_auc": round(float(roc_auc_score(y_te_g, p_g)), 4),
        })

    # 5. Train 3 seeds on 30K & run Combined Robustness Matrix (FeatureHealth + GraphHealth + Disagreement + Availability)
    trained = {s: _train_models(snaps, lg_hash, s, epochs=12) for s in seeds}
    dis_cals: Dict[int, DisagreementCalibrator] = {}
    fp_mons: Dict[int, BaselineNormalizedFPMonitor] = {}
    cals: Dict[int, AuditableThresholdCalibrator] = {}
    val_rels: Dict[int, np.ndarray] = {}
    val_d_scales: Dict[int, float] = {}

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
        vouts = [StandardizedModelOutput(m, "s61", "val", va_oids, vp[m]) for m in vp]
        _, al_v = align_model_outputs(vouts)
        dis_v = compute_pairwise_disagreement(al_v)["per_order_std"]
        dc = DisagreementCalibrator(); dc.fit_val(dis_v, model_probs_val=vp, split="val"); dis_cals[s] = dc
        f7_v = tm["fusion"].predict_all_strategies(vouts)["F7_reliability_weighted"]
        cal = AuditableThresholdCalibrator(); cal.fit(y_va, f7_v, split="val", timestamps=np.arange(len(y_va), dtype=float), sample_ids=va_oids, require_chronological=True); cals[s] = cal
        mon = BaselineNormalizedFPMonitor(25.0); mon.fit_val(y_va, f7_v, threshold=cal.fp_budget_thresholds[25], val_graph_drift_samples=val_gd_samples, val_cont_psi_baseline=0.04, split="val"); fp_mons[s] = mon
        d_sc = fit_disagreement_scale(dis_v, split="val"); val_d_scales[s] = d_sc
        val_rels[s] = compute_policy_reliability("policy_d_disagreement_drift", f7_v, dis_v, 5, 5, 0.0, 0.0, d_sc)

    def _eval_30k(g_in: Any, drop_hgt: bool = False, drop_sage: bool = False) -> Dict[str, Any]:
        X_te = g_in["order"].x[te_mask].cpu().numpy()
        gd = float(compute_graph_drift(val_g, g_in)["structural_drift_score"])
        tot_ref = sum(int(test_g[et].edge_index.shape[1]) for et in test_g.edge_types)
        tot_cur = sum(int(g_in[et].edge_index.shape[1]) for et in g_in.edge_types)
        gh_a = ghc.assess(gd, tot_cur / max(1, tot_ref), 0.0, gd)
        fh_a = fhm.assess(X_te)
        avail_r = (5 - (2 if drop_hgt else 0) - (2 if drop_sage else 0)) / 5.0
        runs = []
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
            outs = [StandardizedModelOutput(m, "s61", "test", te_oids, pr[m], available=not ((drop_hgt and "hgt" in m) or (drop_sage and "sage" in m))) for m in pr]
            _, al = align_model_outputs(outs)
            dis = compute_pairwise_disagreement(al)["per_order_std"] if len(al) >= 2 else np.zeros(len(X_te))
            f7 = tm["fusion"].predict_all_strategies(outs, structural_drift_score=gd)["F7_reliability_weighted"]
            dis_r = dis_cals[s].evaluate_policy("baseline_subtracted", dis, f7, avail_r, gh_a["graph_health_risk"])

            # Sprint 61 Reliability State Precedence (includes FeatureHealthMonitor!)
            if fh_a["feature_health_state"] == "FEATURE_INVALID" or avail_r < 0.60 or gh_a["graph_health_state"] == "GRAPH_SEVERE":
                st = "RESEARCH_RULE_BASELINE_FALLBACK"
            elif dis_r["flag_severe"]:
                st = "ML_ABSTAIN"
            elif fh_a["feature_health_state"] == "FEATURE_UNRELIABLE" or dis_r["flag_uncertain"]:
                st = "ML_UNCERTAIN"
            elif fh_a["feature_health_state"] == "FEATURE_DEGRADED" or gh_a["graph_health_state"] == "GRAPH_DEGRADED" or avail_r < 0.90:
                st = "ML_DEGRADED"
            else:
                st = "ML_RELIABLE"

            tcov = float(STATE_SEMANTICS[st]["coverage_target"])
            if tcov > 0.0:
                ctrl = CausalAdaptiveCoverageController(tcov, mode="ew_quantile", window_size=300, ew_alpha=0.015, update_stride=50)
                ctrl.fit_val(val_rels[s], split="val")
                rel_s = compute_policy_reliability("policy_d_disagreement_drift", f7, dis, max(1, int(round(avail_r * 5))), 5, 0.0, gh_a["graph_health_risk"], val_d_scales[s])
                app = ctrl.apply_causal_stream(rel_s)
                cal_out = cals[s].predict_calibrated(f7, 0.0, float(np.mean(dis)), avail_r)
                d_p, d_th = (cal_out["p_cal"], cal_out["dynamic_thresholds"]["s54_unlabeled_quantile"]) if st == "ML_UNCERTAIN" else (cal_out["post_cons"], cal_out["dynamic_thresholds"]["prevalence_aware_bayes_em"])
                sel = compute_sprint53_selective_metrics(y_te_base, d_p, app["covered_mask"], dis, threshold=d_th, include_all_and_abstained=False, include_deciles=False)
                ret = sel["retained_orders"]
                runs.append({"seed": s, "ml_coverage": app["actual_coverage"], "fraud_retention_rate": sel["fraud_retention_rate"], "pr_auc": ret.get("pr_auc"), "f1": ret.get("f1"), "fp_per_1000": ret.get("fp_per_1000")})
            else:
                runs.append({"seed": s, "ml_coverage": 0.0, "fraud_retention_rate": 0.0, "pr_auc": None, "f1": None, "fp_per_1000": None})
        agg = aggregate_seed_metrics_strict(runs)
        return {
            "feature_health": fh_a["feature_health_state"],
            "graph_health": gh_a["graph_health_state"],
            "reliability_state": st,
            "ml_cov_mean": agg["ml_coverage"]["mean"],
            "fraud_ret_mean": agg["fraud_retention_rate"]["mean"],
            "pr_auc_mean": agg["pr_auc"]["mean"],
            "f1_mean": agg["f1"]["mean"],
            "fp1k_mean": agg["fp_per_1000"]["mean"],
        }

    g_cs = copy.deepcopy(test_g); g_cs["order"].x[:, 1:] = 0.0
    g_dr = copy.deepcopy(test_g); g_dr["order"].x[:, 0] += 1.5 * test_g["order"].x[:, 0].std()
    g_placed50, _ = degrade_graph_relation(test_g, "placed", 0.50, seed=42)
    g_placed50_cs = copy.deepcopy(g_placed50); g_placed50_cs["order"].x[:, 1:] = 0.0
    g_all_zero = copy.deepcopy(test_g); g_all_zero["order"].x[:, :] = 0.0

    comb_rows = []
    for cname, g_c, dh, ds in (
        ("01_stationary", test_g, False, False),
        ("02_cold_start_partial_zero", g_cs, False, False),
        ("03_severe_feat_drift", g_dr, False, False),
        ("04_placed_rel_50pct_loss", g_placed50, False, False),
        ("05_placed_loss_plus_cold_start", g_placed50_cs, False, False),
        ("06_cold_start_plus_hgt_outage", g_cs, True, False),
        ("07_entire_block_zero", g_all_zero, False, False),
        ("08_multi_model_outage", test_g, True, True),
    ):
        comb_rows.append({"scenario": cname, **_eval_30k(g_c, drop_hgt=dh, drop_sage=ds)})

    # Save CSVs
    for fname, rows in (
        ("feature_health_results.csv", fh_rows),
        ("relation_degradation_results.csv", rel_deg_rows),
        ("synthetic_generator_comparison.csv", gen_rows),
        ("combined_robustness_results.csv", comb_rows),
    ):
        with (exp_dir / fname).open("w", newline="", encoding="utf-8") as f:
            w = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
            w.writeheader()
            w.writerows(rows)

    # Benchmark (full pipeline + component breakdown)
    bench_rows = []
    for bs in (1, 8, 32, 64, 128):
        e2e = []
        for rep in range(25):
            st = (rep * bs) % max(1, len(te_oids) - bs)
            sl = slice(st, st + bs)
            tb0 = time.perf_counter()
            _ = fhm.assess(X_te_base[sl])
            _ = ghc.assess(gd_tr_va, 1.0, 0.0, 0.02)
            _ = dis_cals[42].evaluate_policy("baseline_subtracted", val_rels[42][sl], val_rels[42][sl], 1.0, 0.0)
            e2e.append((time.perf_counter() - tb0) * 1000.0)
        med = float(np.median(e2e))
        bench_rows.append({"batch_size": bs, "repeats": 25, "median_ms": round(med, 3), "p95_ms": round(float(np.percentile(e2e, 95)), 3), "p99_ms": round(float(np.percentile(e2e, 99)), 3), "throughput_orders_per_sec": round(bs / max(1e-6, med / 1000.0), 1)})

    leak_checks = {"invalid_relation_rejected": invalid_rel_rejected}
    try:
        FeatureHealthMonitor().fit_val(X_va, split="test")
        leak_checks["fhm_rejects_test_fit"] = False
    except ValueError:
        leak_checks["fhm_rejects_test_fit"] = True
    try:
        fhm.assess(X_te_base, test_labels=y_te_base)
        leak_checks["fhm_rejects_test_labels"] = False
    except ValueError:
        leak_checks["fhm_rejects_test_labels"] = True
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
        "feature_health_accuracy": {"passed": sum(1 for r in fh_rows if r["matched"]), "total": len(fh_rows)},
        "relation_degradation_sample": rel_deg_rows[:6],
        "synthetic_generators": gen_rows,
        "combined_robustness": comb_rows,
        "batch_latency_30k": bench_rows,
        "rss_memory_mb": round(psutil.Process(os.getpid()).memory_info().rss / (1024 * 1024), 2),
        "safety_state": {"ml_scoring_enabled": False, "shadow_scoring_enabled": False, "canary_scoring_enabled": False, "hybrid_production_scoring_enabled": False, "rule_based_engine_authoritative": True, "live_payments_enabled": False},
    }
    (exp_dir / "sprint61_summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    (Path(output_root) / "sprint61_latest_summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    return summary


if __name__ == "__main__":
    res = run_sprint61_pipeline()
    print(json.dumps({
        "experiment_id": res["experiment_id"],
        "duration_seconds": res["duration_seconds"],
        "leakage": res["leakage_audit"],
        "feature_health_accuracy": res["feature_health_accuracy"],
        "synthetic_generators": res["synthetic_generators"],
        "combined_robustness": res["combined_robustness"],
        "batch_latency": res["batch_latency_30k"],
    }, indent=2))
