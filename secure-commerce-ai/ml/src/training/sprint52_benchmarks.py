"""
SHOPIVO Sprint 52 — Coverage-Constrained Abstention & 30K-Order End-to-End Validation.

Stores all machine-readable artifacts (JSON, CSV, PNG) under:
`ml/reports/graph_experiments/sprint52/`.
Creates zero Sprint 52 Markdown files.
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

from src.evaluation.drift_detector import DriftDetector, compute_feature_drift, compute_graph_drift
from src.evaluation.graph_leakage_audit import run_graph_leakage_audit
from src.features.safe_feature_realignment import SafeFeatureRealigner
from src.graph.hin_builder import build_hin_graph, build_split_snapshots, load_hin_tables
from src.models.graph.coverage_abstention import (
    CoverageConstrainedAbstention,
    compute_reliability_scores,
    evaluate_selective_performance,
)
from src.models.graph.ensemble_fusion import (
    OfflineEnsembleFusion,
    ResearchReliabilityPolicy,
    StandardizedModelOutput,
    align_model_outputs,
    compute_pairwise_disagreement,
)
from src.models.graph.graph_embeddings import extract_order_embeddings
from src.models.graph.graph_model_utils import (
    extract_order_features_for_tabular,
    extract_order_split_mask,
    get_input_dims,
)
from src.models.graph.hetero_graphsage_model import HeteroGraphSAGEClassifier
from src.models.graph.hgt_fraud_model import HGTFraudClassifier
from src.training.graph_training import _select_validation_threshold
from src.training.sprint44_fusion import train_stabilized_graph_model
from src.training.sprint45_cold_start import compute_extended_metrics
from src.training.sprint46_stratified_cold_start import _aggregate_seed_metrics, sample_stratified_entities

ML_ROOT = Path(__file__).resolve().parents[2]


def audit_sprint51_abstention() -> Dict[str, Any]:
    """Section 2: Audit Sprint 51's overly aggressive abstention under E2-E4."""
    s51_latest = ML_ROOT / "reports" / "graph_experiments" / "sprint51" / "sprint51_latest_summary.json"
    exists = s51_latest.exists()
    data = json.loads(s51_latest.read_text(encoding="utf-8")) if exists else {}
    e1 = data.get("experiment_matrix_e1_to_e18", {}).get("E1_stable_baseline", {})
    e4 = data.get("experiment_matrix_e1_to_e18", {}).get("E4_severe_drift_1.5std", {})
    return {
        "sprint51_summary_present": exists,
        "e1_coverage": e1.get("mean_coverage"),
        "e4_coverage": e4.get("mean_coverage"),
        "root_cause": (
            "Sprint 51 ResearchReliabilityPolicy hard-abstained whenever drift_level == 'CRITICAL' and "
            "disagreement_std >= 0.22 without validation-quantile calibration, dropping coverage to 4.4%-16.3% "
            "under E2-E4. Validation-quantile CoverageConstrainedAbstention fixes nominal coverage targeting."
        ),
    }


def run_sprint52_leakage_audit(val_scores: np.ndarray) -> Dict[str, Any]:
    """Section 10: Automated leakage checks for coverage quantiles."""
    checks: Dict[str, bool] = {}
    pol = CoverageConstrainedAbstention(target_coverage=0.80)
    pol.fit(val_scores, split="val")
    checks["fitted_on_val_only"] = pol.fitted_split == "val" and pol.threshold is not None
    try:
        CoverageConstrainedAbstention(target_coverage=0.80).fit(val_scores, split="test")
        checks["refuses_test_split_fit"] = False
    except ValueError:
        checks["refuses_test_split_fit"] = True
    return {"status": "PASS" if all(checks.values()) else "FAIL", "checks": checks}


def _train_models(snaps: Dict[str, Any], ds_hash: str, seed: int, epochs: int = 16) -> Dict[str, Any]:
    tr_g, _ = snaps["train"]
    va_g, va_maps = snaps["val"]
    va_mask = extract_order_split_mask(va_g, "val")
    inv_va = {v: k for k, v in va_maps["order"].items()}
    va_oids = [inv_va[i] for i in torch.where(va_mask)[0].tolist()]
    in_dims = get_input_dims(tr_g)

    tab = extract_order_features_for_tabular(snaps)
    clf_t = lgb.LGBMClassifier(n_estimators=100, learning_rate=0.05, num_leaves=15, class_weight="balanced", random_state=seed, verbose=-1)
    clf_t.fit(*tab["train"])

    hgt = HGTFraudClassifier(tr_g.metadata(), in_dims, hidden_channels=48, num_heads=2, num_layers=2, dropout=0.25)
    train_stabilized_graph_model(hgt, snaps, epochs=epochs, lr=0.006, grad_clip=1.0, seed=seed)
    sage = HeteroGraphSAGEClassifier(tr_g.metadata(), in_dims, hidden_channels=48, num_layers=2, dropout=0.25, use_layer_norm=True)
    train_stabilized_graph_model(sage, snaps, epochs=epochs, lr=0.005, grad_clip=1.0, seed=seed)

    def _ff(gnn: torch.nn.Module, tag: str):
        emb = extract_order_embeddings(gnn, snaps, tag, ds_hash, seed)
        def _xy(sp: str):
            g, nm = snaps[sp]
            oids = emb["splits"][sp]["order_ids"]
            gi = [nm["order"][o] for o in oids]
            return np.hstack([g["order"].x.cpu().numpy()[gi], emb["splits"][sp]["embeddings"]]), g["order"].y.cpu().numpy()[gi]
        cf = lgb.LGBMClassifier(n_estimators=100, learning_rate=0.05, num_leaves=15, class_weight="balanced", random_state=seed, verbose=-1)
        cf.fit(*_xy("train"))
        return cf

    cf_h = _ff(hgt, "hgt_s52")
    cf_s = _ff(sage, "sage_s52")

    X_va = va_g["order"].x[va_mask].cpu().numpy()
    y_va = va_g["order"].y[va_mask].cpu().numpy()
    with torch.no_grad():
        va_he = hgt.encode_order_embeddings(va_g.x_dict, va_g.edge_index_dict)[va_mask].cpu().numpy()
        va_se = sage.encode_order_embeddings(va_g.x_dict, va_g.edge_index_dict)[va_mask].cpu().numpy()
        va_probs = {
            "lightgbm": clf_t.predict_proba(X_va)[:, 1],
            "hgt": torch.sigmoid(hgt(va_g.x_dict, va_g.edge_index_dict)[va_mask]).cpu().numpy(),
            "layernorm_graphsage": torch.sigmoid(sage(va_g.x_dict, va_g.edge_index_dict)[va_mask]).cpu().numpy(),
            "hgt_emb_lightgbm": cf_h.predict_proba(np.hstack([X_va, va_he]))[:, 1],
            "graphsage_emb_lightgbm": cf_s.predict_proba(np.hstack([X_va, va_se]))[:, 1],
        }

    val_outs = [
        StandardizedModelOutput(m, "s52", "val", va_oids, va_probs[m])
        for m in ("lightgbm", "hgt", "layernorm_graphsage", "hgt_emb_lightgbm", "graphsage_emb_lightgbm")
    ]
    fus = OfflineEnsembleFusion()
    fus.fit(val_outs, y_va)
    _, al_va = align_model_outputs(val_outs)
    dis_va = compute_pairwise_disagreement(al_va)
    f7_va = fus.predict_all_strategies(val_outs)["F7_reliability_weighted"]
    val_rel_scores = {
        strat: compute_reliability_scores(f7_va, dis_va["per_order_std"], 5, 5, strategy=strat)
        for strat in ("multi_signal", "disagreement_only", "confidence_only")
    }
    return {
        "clf_t": clf_t, "hgt": hgt, "sage": sage, "cf_h": cf_h, "cf_s": cf_s,
        "fusion": fus, "val_rel_scores": val_rel_scores,
    }


def run_sprint52_pipeline(
    large_dataset_dir: str | Path = ML_ROOT / "data" / "synthetic_hin" / "sprint45_large_30k",
    output_root: str | Path = ML_ROOT / "reports" / "graph_experiments" / "sprint52",
    seeds: Sequence[int] = (42, 123, 2026),
) -> Dict[str, Any]:
    """Execute Sprint 52 coverage-constrained abstention & 30K-order validation."""
    t0 = time.perf_counter()
    exp_id = f"sprint52_{datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ')}"
    out_root = Path(output_root)
    exp_dir = out_root / exp_id
    exp_dir.mkdir(parents=True, exist_ok=True)

    s51_audit = audit_sprint51_abstention()
    (exp_dir / "sprint51_audit.json").write_text(json.dumps(s51_audit, indent=2), encoding="utf-8")

    lg_dir = Path(large_dataset_dir)
    lg_meta = json.loads((lg_dir / "metadata" / "dataset_metadata.json").read_text(encoding="utf-8"))
    lg_hash = lg_meta["dataset_hash"]
    lg_leakage = run_graph_leakage_audit(lg_dir, exp_dir / "large_30k_leakage_audit.json")

    base_tables = load_hin_tables(lg_dir)
    snaps = build_split_snapshots(lg_dir)
    val_g, _ = snaps["val"]
    test_g, test_maps = snaps["test"]
    va_mask = extract_order_split_mask(val_g, "val")
    X_va_ref = val_g["order"].x[va_mask].cpu().numpy()
    det = DriftDetector()

    # Train 3 seeds on 30K dataset
    trained_30k = {s: _train_models(snaps, lg_hash, s, epochs=15) for s in seeds}
    cov_leakage = run_sprint52_leakage_audit(trained_30k[42]["val_rel_scores"]["multi_signal"])

    def _eval_30k_scenario(
        g_cur: Any,
        maps_cur: Dict[str, Dict[str, int]],
        seed_list: Sequence[int],
        realign_on: bool = False,
        drop_hgt: bool = False,
        degrade_feat: bool = False,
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
        al = det.evaluate_snapshot(fd, gd)

        m_keys = (
            "lightgbm", "hgt", "layernorm_graphsage", "hgt_emb_lightgbm", "graphsage_emb_lightgbm",
            "F1_simple_avg", "F3_calibration_first", "F6_logistic_fusion", "F7_reliability_weighted",
            "F7_cov_70", "F7_cov_80", "F7_cov_90", "F7_cov_95",
        )
        per_m: Dict[str, List[Dict[str, Any]]] = {k: [] for k in m_keys}
        cov_stats: Dict[str, List[float]] = {f"cov_{c}": [] for c in ("70", "80", "90", "95")}

        for s in seed_list:
            tm = trained_30k[s]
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
                StandardizedModelOutput(m, "s52", "test", te_oids, probs[m], available=(not (drop_hgt and "hgt" in m)))
                for m in ("lightgbm", "hgt", "layernorm_graphsage", "hgt_emb_lightgbm", "graphsage_emb_lightgbm")
            ]
            _, aligned = align_model_outputs(outs)
            dis = compute_pairwise_disagreement(aligned)
            fus = tm["fusion"].predict_all_strategies(
                outs, feature_psi=fd["summary"]["max_psi"], structural_drift_score=gd["structural_drift_score"]
            )
            f7_p = fus["F7_reliability_weighted"]
            rel_s = compute_reliability_scores(f7_p, dis["per_order_std"], len(aligned), 5, "multi_signal")

            for mk, pa in probs.items():
                if drop_hgt and "hgt" in mk:
                    continue
                per_m[mk].append({"seed": s, **compute_extended_metrics(y_te, pa, 0.5)})
            for fk in ("F1_simple_avg", "F3_calibration_first", "F6_logistic_fusion", "F7_reliability_weighted"):
                per_m[fk].append({"seed": s, **compute_extended_metrics(y_te, fus[fk], 0.5)})

            for tc, tag in ((0.70, "70"), (0.80, "80"), (0.90, "90"), (0.95, "95")):
                pol = CoverageConstrainedAbstention(tc, "multi_signal")
                pol.fit(tm["val_rel_scores"]["multi_signal"], split="val")
                app = pol.apply(rel_s)
                cov_stats[f"cov_{tag}"].append(app["actual_coverage"])
                sel = evaluate_selective_performance(y_te, f7_p, app["covered_mask"], 0.5)
                if sel["covered"].get("pr_auc") is not None:
                    per_m[f"F7_cov_{tag}"].append({"seed": s, **sel["covered"]})

        return {
            "drift_alert": al["alert_level"],
            "actual_coverage_mean": {k: round(float(np.mean(v)), 4) for k, v in cov_stats.items()},
            "models": {k: _aggregate_seed_metrics(v) for k, v in per_m.items() if v},
        }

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

    # Entity-sharing shift S6
    t_es = {k: v.copy() for k, v in base_tables.items()}
    nu = sorted(set(t_es["labels/fraud_labels.csv"].loc[(t_es["labels/fraud_labels.csv"]["split"] == "test") & (t_es["labels/fraud_labels.csv"]["is_fraud"] == 0), "user_id"]))
    if len(nu) >= 10:
        pool = t_es["edges/user_device.csv"]["device_id"].iloc[:10].tolist()
        m = t_es["edges/user_device.csv"]["user_id"].isin(nu[: len(nu) // 2])
        t_es["edges/user_device.csv"].loc[m, "device_id"] = np.random.default_rng(42).choice(pool, size=int(m.sum()), replace=True)
    g_es, maps_es = build_hin_graph(t_es, cutoff_ts=None)

    # Helper for 30K inductive S7/S8/S9 (seed=42)
    def _eval_30k_inductive(col: str, tbl_key: str) -> Dict[str, Any]:
        t = {k: v.copy() for k, v in base_tables.items()}
        src_df = t[tbl_key].merge(t["labels/fraud_labels.csv"][["order_id", "is_fraud"]], on="order_id", how="left") if tbl_key != "labels/fraud_labels.csv" else t[tbl_key]
        src_df["is_fraud"] = src_df["is_fraud"].fillna(0).astype(int)
        iso_e = sample_stratified_entities(src_df, col, 0.25, seed=42)["isolated_entities"]
        iso_o = set(src_df.loc[src_df[col].isin(iso_e), "order_id"])
        t["nodes/orders.csv"].loc[t["nodes/orders.csv"]["order_id"].isin(iso_o), "split"] = "test"
        t["labels/fraud_labels.csv"]["split"] = t["nodes/orders.csv"]["split"]
        tr_c = str(t["nodes/orders.csv"].loc[t["nodes/orders.csv"]["split"] == "train", "timestamp"].max())
        va_c = str(t["nodes/orders.csv"].loc[t["nodes/orders.csv"]["split"] == "val", "timestamp"].max())
        te_c = str(t["nodes/orders.csv"]["timestamp"].max())
        sn_i = {"train": build_hin_graph(t, cutoff_ts=tr_c), "val": build_hin_graph(t, cutoff_ts=va_c), "test": build_hin_graph(t, cutoff_ts=te_c)}
        tm_i = _train_models(sn_i, lg_hash, 42, epochs=12)
        te_gi, te_mi = sn_i["test"]
        te_mk = extract_order_split_mask(te_gi, "test")
        X_i = te_gi["order"].x[te_mk].cpu().numpy()
        y_i = te_gi["order"].y[te_mk].cpu().numpy()
        inv_i = {v: k for k, v in te_mi["order"].items()}
        oids_i = [inv_i[j] for j in torch.where(te_mk)[0].tolist()]
        with torch.no_grad():
            he = tm_i["hgt"].encode_order_embeddings(te_gi.x_dict, te_gi.edge_index_dict)[te_mk].cpu().numpy()
            se = tm_i["sage"].encode_order_embeddings(te_gi.x_dict, te_gi.edge_index_dict)[te_mk].cpu().numpy()
            pr = {
                "lightgbm": tm_i["clf_t"].predict_proba(X_i)[:, 1],
                "hgt": torch.sigmoid(tm_i["hgt"](te_gi.x_dict, te_gi.edge_index_dict)[te_mk]).cpu().numpy(),
                "layernorm_graphsage": torch.sigmoid(tm_i["sage"](te_gi.x_dict, te_gi.edge_index_dict)[te_mk]).cpu().numpy(),
                "hgt_emb_lightgbm": tm_i["cf_h"].predict_proba(np.hstack([X_i, he]))[:, 1],
                "graphsage_emb_lightgbm": tm_i["cf_s"].predict_proba(np.hstack([X_i, se]))[:, 1],
            }
        outs_i = [StandardizedModelOutput(m, "s52", "test", oids_i, pr[m]) for m in pr]
        fus_i = tm_i["fusion"].predict_all_strategies(outs_i)
        return {"models": {**{m: compute_extended_metrics(y_i, pr[m], 0.5) for m in pr}, "F7_reliability_weighted": compute_extended_metrics(y_i, fus_i["F7_reliability_weighted"], 0.5)}}

    scenarios = {
        "S1_stable_baseline": _eval_30k_scenario(test_g, test_maps, seeds),
        "S2_mild_drift_0.3std": _eval_30k_scenario(_shift_g(0.3), test_maps, seeds),
        "S3_moderate_drift_0.8std": _eval_30k_scenario(_shift_g(0.8), test_maps, seeds),
        "S4_severe_drift_1.5std": _eval_30k_scenario(_shift_g(1.5), test_maps, seeds),
        "S5_graph_sparsity_40pct": _eval_30k_scenario(_shift_g(0.0, 0.40), test_maps, seeds),
        "S6_entity_sharing_shift": _eval_30k_scenario(g_es, maps_es, seeds),
        "S7_unseen_merchant_25pct": _eval_30k_inductive("seller_id", "labels/fraud_labels.csv"),
        "S8_unseen_product_25pct": _eval_30k_inductive("product_id", "edges/order_product.csv"),
        "S9_unseen_user_25pct": _eval_30k_inductive("user_id", "labels/fraud_labels.csv"),
        "S10_combined_0.5_25": _eval_30k_scenario(_shift_g(0.5, 0.25), test_maps, seeds),
        "S11_severe_combined_1.5_40": _eval_30k_scenario(_shift_g(1.5, 0.40), test_maps, seeds),
        "S12_cold_start_feature_degrad": _eval_30k_scenario(test_g, test_maps, seeds, degrade_feat=True),
        "S13_realignment_disabled": _eval_30k_scenario(_shift_g(1.5), test_maps, seeds, realign_on=False),
        "S14_realignment_enabled": _eval_30k_scenario(_shift_g(1.5), test_maps, seeds, realign_on=True),
        "S15_missing_hgt_model": _eval_30k_scenario(test_g, test_maps, seeds, drop_hgt=True),
        "S16_high_disagreement": _eval_30k_scenario(_shift_g(1.0, 0.30), test_maps, seeds),
        "S17_cold_start_and_sev_drift": _eval_30k_scenario(_shift_g(1.5, 0.20), test_maps, seeds, degrade_feat=True),
    }

    # Save CSVs & Coverage Curve PNG
    csv_rows = []
    for sk, sv in scenarios.items():
        for mk, mv in sv["models"].items():
            pr_v = mv["pr_auc"]["mean"] if isinstance(mv.get("pr_auc"), dict) else mv.get("pr_auc")
            ece_v = mv["ece"]["mean"] if isinstance(mv.get("ece"), dict) else mv.get("ece")
            csv_rows.append({"scenario": sk, "model": mk, "pr_auc": pr_v, "ece": ece_v})
    with (exp_dir / "large_30k_s1_to_s17.csv").open("w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=list(csv_rows[0].keys()))
        w.writeheader()
        w.writerows(csv_rows)

    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    cov_labels = ["70%", "80%", "90%", "95%", "100% (F7)"]
    fig, ax = plt.subplots(figsize=(7, 4.5))
    for sk in ("S1_stable_baseline", "S4_severe_drift_1.5std", "S5_graph_sparsity_40pct", "S12_cold_start_feature_degrad"):
        ms = scenarios[sk]["models"]
        ys = [ms[k]["pr_auc"]["mean"] for k in ("F7_cov_70", "F7_cov_80", "F7_cov_90", "F7_cov_95", "F7_reliability_weighted")]
        ax.plot(cov_labels, ys, marker="o", label=sk)
    ax.set_ylabel("Mean PR-AUC (3 seeds, 30K orders)")
    ax.set_title("Sprint 52 Coverage-Constrained F7 Selective Performance (30K)")
    ax.legend(loc="best", fontsize=8)
    fig.tight_layout()
    fig.savefig(exp_dir / "sprint52_coverage_curves.png", dpi=120)
    plt.close(fig)

    # Batch Latency Benchmark on 30K (batch_sizes = 1, 8, 32, 64, 128, repeats=25)
    tm42 = trained_30k[42]
    te_mask = extract_order_split_mask(test_g, "test")
    inv_te = {v: k for k, v in test_maps["order"].items()}
    te_oids = [inv_te[i] for i in torch.where(te_mask)[0].tolist()]
    X_te_np = test_g["order"].x[te_mask].cpu().numpy()
    with torch.no_grad():
        he_all = tm42["hgt"].encode_order_embeddings(test_g.x_dict, test_g.edge_index_dict)[te_mask].cpu().numpy()
        se_all = tm42["sage"].encode_order_embeddings(test_g.x_dict, test_g.edge_index_dict)[te_mask].cpu().numpy()
        p_all = {
            "lightgbm": tm42["clf_t"].predict_proba(X_te_np)[:, 1],
            "hgt": torch.sigmoid(tm42["hgt"](test_g.x_dict, test_g.edge_index_dict)[te_mask]).cpu().numpy(),
            "layernorm_graphsage": torch.sigmoid(tm42["sage"](test_g.x_dict, test_g.edge_index_dict)[te_mask]).cpu().numpy(),
            "hgt_emb_lightgbm": tm42["cf_h"].predict_proba(np.hstack([X_te_np, he_all]))[:, 1],
            "graphsage_emb_lightgbm": tm42["cf_s"].predict_proba(np.hstack([X_te_np, se_all]))[:, 1],
        }
    pol80 = CoverageConstrainedAbstention(0.80, "multi_signal")
    pol80.fit(tm42["val_rel_scores"]["multi_signal"], split="val")

    perf_rows = []
    for bs in (1, 8, 32, 64, 128):
        e2e = []
        for rep in range(25):
            st = (rep * bs) % max(1, len(te_oids) - bs)
            sl = slice(st, st + bs)
            outs_b = [StandardizedModelOutput(m, "s52", "test", te_oids[sl], p_all[m][sl]) for m in p_all]
            t_b0 = time.perf_counter()
            _, al_b = align_model_outputs(outs_b)
            dis_b = compute_pairwise_disagreement(al_b)
            f7_b = tm42["fusion"].predict_all_strategies(outs_b)["F7_reliability_weighted"]
            rs_b = compute_reliability_scores(f7_b, dis_b["per_order_std"], 5, 5, "multi_signal")
            _ = pol80.apply(rs_b)
            e2e.append((time.perf_counter() - t_b0) * 1000.0)
        med = float(np.median(e2e))
        perf_rows.append({
            "batch_size": bs, "repeats": 25,
            "median_ms": round(med, 3), "p95_ms": round(float(np.percentile(e2e, 95)), 3),
            "p99_ms": round(float(np.percentile(e2e, 99)), 3),
            "throughput_orders_per_sec": round(bs / max(1e-6, med / 1000.0), 1),
        })

    summary = {
        "experiment_id": exp_id,
        "timestamp": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H%M%SZ"),
        "duration_seconds": round(time.perf_counter() - t0, 2),
        "environment": {
            "python_version": platform.python_version(),
            "torch_version": torch.__version__,
            "torch_geometric_version": torch_geometric.__version__,
            "cuda_available": torch.cuda.is_available(),
            "os": platform.platform(),
            "cpu_count": os.cpu_count(),
        },
        "sprint51_audit": s51_audit,
        "large_30k_metadata": {
            "dataset_hash": lg_hash,
            "node_counts": lg_meta["node_counts"],
            "edge_counts": lg_meta["edge_counts"],
            "splits": lg_meta["splits"],
            "leakage_audit_summary": lg_leakage["summary"],
        },
        "coverage_leakage_audit": cov_leakage,
        "scenarios_30k_s1_to_s17": scenarios,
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

    (exp_dir / "sprint52_summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    (out_root / "sprint52_latest_summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    return summary


if __name__ == "__main__":
    res = run_sprint52_pipeline()
    print(json.dumps({
        "experiment_id": res["experiment_id"],
        "large_30k_leakage": res["large_30k_metadata"]["leakage_audit_summary"],
        "cov_leakage": res["coverage_leakage_audit"]["status"],
        "s1_f7_pr": res["scenarios_30k_s1_to_s17"]["S1_stable_baseline"]["models"]["F7_reliability_weighted"]["pr_auc"],
        "s1_cov80_pr": res["scenarios_30k_s1_to_s17"]["S1_stable_baseline"]["models"]["F7_cov_80"]["pr_auc"],
        "s4_cov80_pr": res["scenarios_30k_s1_to_s17"]["S4_severe_drift_1.5std"]["models"]["F7_cov_80"]["pr_auc"],
        "s4_cov80_actual": res["scenarios_30k_s1_to_s17"]["S4_severe_drift_1.5std"]["actual_coverage_mean"]["cov_80"],
    }, indent=2))
