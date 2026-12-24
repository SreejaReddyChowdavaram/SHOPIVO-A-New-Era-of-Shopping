"""
SHOPIVO Sprint 49 — Temporal Shift Investigation & Adaptive Offline Model Reliability Selector.

Investigates Sprint 48's G4 temporal shift collapse, implements a label-free
research-only model selector across LightGBM, HGT, LayerNorm GraphSAGE, HGT+LGB,
and SAGE+LGB, and evaluates reliability across 3 seeds and 7 drift regimes.
"""

from __future__ import annotations

import copy
from pathlib import Path
from typing import Any, Dict, List, Sequence, Tuple

import lightgbm as lgb
import numpy as np
import torch

from src.evaluation.drift_detector import (
    DriftDetector,
    compute_calibration_drift,
    compute_embedding_drift,
    compute_feature_drift,
    compute_graph_drift,
    compute_prediction_drift_and_disagreement,
)
from src.evaluation.graph_calibration import _sigmoid
from src.graph.hin_builder import build_split_snapshots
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
from src.training.sprint46_stratified_cold_start import _aggregate_seed_metrics


class AdaptiveModelSelector:
    """
    Research-only offline model selector using observable drift & topology signals
    (zero test-label leakage).
    """

    def select_model(
        self,
        drift_alert: Dict[str, Any],
        graph_drift: Dict[str, Any],
        disagreement: Dict[str, Any],
    ) -> Dict[str, Any]:
        snap = drift_alert["metrics_snapshot"]
        max_psi = float(snap["max_psi"])
        edge_delta = float(graph_drift.get("edge_ratio_delta", 0.0))
        level = drift_alert["alert_level"]

        if edge_delta >= 0.30:
            chosen = "lightgbm"
            reason = f"severe_graph_sparsity(edge_delta={edge_delta:.3f}) -> tabular fallback"
        elif max_psi >= 0.50 or level in {"HIGH", "CRITICAL"}:
            chosen = "graphsage_emb_lightgbm"
            reason = f"high_feature_drift(psi={max_psi:.3f},level={level}) -> LayerNorm GraphSAGE fusion"
        else:
            chosen = "hgt_emb_lightgbm"
            reason = f"normal_or_mild_regime(psi={max_psi:.3f},edge_delta={edge_delta:.3f}) -> HGT fusion"

        return {"selected_model": chosen, "reason": reason, "alert_level": level}


def _train_base_models(snaps: Dict[str, Any], dataset_hash: str, seed: int) -> Dict[str, Any]:
    tr_g, _ = snaps["train"]
    va_g, va_maps = snaps["val"]
    in_dims = get_input_dims(tr_g)

    tab = extract_order_features_for_tabular(snaps)
    X_tr, y_tr = tab["train"]
    X_va, y_va = tab["val"]

    clf_tab = lgb.LGBMClassifier(n_estimators=100, learning_rate=0.05, num_leaves=15, class_weight="balanced", random_state=seed, verbose=-1)
    clf_tab.fit(X_tr, y_tr)
    th_tab = _select_validation_threshold(y_va, clf_tab.predict_proba(X_va)[:, 1])

    hgt = HGTFraudClassifier(tr_g.metadata(), in_dims, hidden_channels=48, num_heads=2, num_layers=2, dropout=0.25)
    hgt_r = train_stabilized_graph_model(hgt, snaps, epochs=18, lr=0.006, grad_clip=1.0, seed=seed)

    sage = HeteroGraphSAGEClassifier(tr_g.metadata(), in_dims, hidden_channels=48, num_layers=2, dropout=0.25, use_layer_norm=True)
    sage_r = train_stabilized_graph_model(sage, snaps, epochs=18, lr=0.005, grad_clip=1.0, seed=seed)

    def _fit_fusion(gnn: torch.nn.Module, name: str):
        emb = extract_order_embeddings(gnn, snaps, name, dataset_hash, seed)
        def _xy(sp: str):
            g, nm = snaps[sp]
            oids = emb["splits"][sp]["order_ids"]
            gi = [nm["order"][o] for o in oids]
            return np.hstack([g["order"].x.cpu().numpy()[gi], emb["splits"][sp]["embeddings"]]), g["order"].y.cpu().numpy()[gi]
        Xf_tr, yf_tr = _xy("train")
        Xf_va, yf_va = _xy("val")
        cf = lgb.LGBMClassifier(n_estimators=100, learning_rate=0.05, num_leaves=15, class_weight="balanced", random_state=seed, verbose=-1)
        cf.fit(Xf_tr, yf_tr)
        th_f = _select_validation_threshold(yf_va, cf.predict_proba(Xf_va)[:, 1])
        return cf, th_f

    cf_hgt, th_hf = _fit_fusion(hgt, "hgt_s49")
    cf_sage, th_sf = _fit_fusion(sage, "sage_s49")

    return {
        "clf_tab": clf_tab, "th_tab": th_tab,
        "hgt": hgt, "th_hgt": hgt_r["selected_threshold"],
        "sage": sage, "th_sage": sage_r["selected_threshold"],
        "cf_hgt": cf_hgt, "th_hf": th_hf,
        "cf_sage": cf_sage, "th_sf": th_sf,
    }


def _eval_on_shifted_test(
    trained: Dict[str, Any],
    val_g: Any,
    test_g: Any,
    zscore_norm: bool = False,
    val_mean: np.ndarray | None = None,
    val_std: np.ndarray | None = None,
) -> Dict[str, Any]:
    va_mask = extract_order_split_mask(val_g, "val")
    te_mask = extract_order_split_mask(test_g, "test")

    g_eval = copy.deepcopy(test_g)
    if zscore_norm and val_mean is not None and val_std is not None:
        # Re-center shifted test order features to validation scale
        cur_x = g_eval["order"].x.cpu().numpy()
        cur_mu = cur_x[te_mask.numpy()].mean(axis=0, keepdims=True)
        cur_sd = np.maximum(1e-6, cur_x[te_mask.numpy()].std(axis=0, keepdims=True))
        aligned = ((cur_x - cur_mu) / cur_sd) * val_std + val_mean
        g_eval["order"].x = torch.from_numpy(aligned.astype(np.float32))

    X_va = val_g["order"].x[va_mask].cpu().numpy()
    X_te = g_eval["order"].x[te_mask].cpu().numpy()
    y_te = g_eval["order"].y[te_mask].cpu().numpy()

    with torch.no_grad():
        va_hgt_emb = trained["hgt"].encode_order_embeddings(val_g.x_dict, val_g.edge_index_dict)[va_mask].cpu().numpy()
        te_hgt_emb = trained["hgt"].encode_order_embeddings(g_eval.x_dict, g_eval.edge_index_dict)[te_mask].cpu().numpy()
        va_sage_emb = trained["sage"].encode_order_embeddings(val_g.x_dict, val_g.edge_index_dict)[va_mask].cpu().numpy()
        te_sage_emb = trained["sage"].encode_order_embeddings(g_eval.x_dict, g_eval.edge_index_dict)[te_mask].cpu().numpy()

        p_va = {
            "lightgbm": trained["clf_tab"].predict_proba(X_va)[:, 1],
            "hgt": torch.sigmoid(trained["hgt"](val_g.x_dict, val_g.edge_index_dict)[va_mask]).cpu().numpy(),
            "layernorm_graphsage": torch.sigmoid(trained["sage"](val_g.x_dict, val_g.edge_index_dict)[va_mask]).cpu().numpy(),
            "hgt_emb_lightgbm": trained["cf_hgt"].predict_proba(np.hstack([X_va, va_hgt_emb]))[:, 1],
            "graphsage_emb_lightgbm": trained["cf_sage"].predict_proba(np.hstack([X_va, va_sage_emb]))[:, 1],
        }
        p_te = {
            "lightgbm": trained["clf_tab"].predict_proba(X_te)[:, 1],
            "hgt": torch.sigmoid(trained["hgt"](g_eval.x_dict, g_eval.edge_index_dict)[te_mask]).cpu().numpy(),
            "layernorm_graphsage": torch.sigmoid(trained["sage"](g_eval.x_dict, g_eval.edge_index_dict)[te_mask]).cpu().numpy(),
            "hgt_emb_lightgbm": trained["cf_hgt"].predict_proba(np.hstack([X_te, te_hgt_emb]))[:, 1],
            "graphsage_emb_lightgbm": trained["cf_sage"].predict_proba(np.hstack([X_te, te_sage_emb]))[:, 1],
        }

    ths = {
        "lightgbm": trained["th_tab"],
        "hgt": trained["th_hgt"],
        "layernorm_graphsage": trained["th_sage"],
        "hgt_emb_lightgbm": trained["th_hf"],
        "graphsage_emb_lightgbm": trained["th_sf"],
    }

    feat_drift = compute_feature_drift(X_va, X_te)
    graph_drift = compute_graph_drift(val_g, g_eval)
    emb_drift_hgt = compute_embedding_drift(va_hgt_emb, te_hgt_emb)
    emb_drift_sage = compute_embedding_drift(va_sage_emb, te_sage_emb)
    pred_dis = compute_prediction_drift_and_disagreement(p_va, p_te)

    det = DriftDetector()
    alert = det.evaluate_snapshot(feat_drift, graph_drift, emb_drift_hgt, pred_dis)
    sel = AdaptiveModelSelector().select_model(alert, graph_drift, pred_dis["model_disagreement"])

    metrics: Dict[str, Any] = {}
    cal_drift: Dict[str, Any] = {}
    for m in p_te:
        metrics[m] = compute_extended_metrics(y_te, p_te[m], ths[m])
        cal_drift[m] = compute_calibration_drift(y_te, p_te[m], ths[m])

    metrics["adaptive_selector"] = metrics[sel["selected_model"]]

    return {
        "selector_decision": sel,
        "drift_alert": alert,
        "feature_drift_summary": feat_drift["summary"],
        "graph_drift": graph_drift,
        "hgt_embedding_drift": emb_drift_hgt,
        "sage_embedding_drift": emb_drift_sage,
        "prediction_disagreement": pred_dis["model_disagreement"],
        "calibration_drift": cal_drift,
        "model_metrics": metrics,
    }


def run_temporal_shift_and_reliability_suite(
    dataset_dir: str | Path,
    dataset_hash: str,
    seeds: Sequence[int] = (42, 123, 2026),
) -> Dict[str, Any]:
    """Run Phase B temporal shift investigation + Phase K 3-seed model reliability comparison."""
    snaps = build_split_snapshots(dataset_dir)
    val_g, _ = snaps["val"]
    test_g, _ = snaps["test"]
    va_mask = extract_order_split_mask(val_g, "val")
    X_va_np = val_g["order"].x[va_mask].cpu().numpy()
    va_mean = X_va_np.mean(axis=0, keepdims=True)
    va_std = np.maximum(1e-6, X_va_np.std(axis=0, keepdims=True))

    # Phase B: Temporal Shift Causal-Style Matrix (seed=42)
    trained_42 = _train_base_models(snaps, dataset_hash, seed=42)
    te_std = test_g["order"].x.std(dim=0, keepdim=True)

    def _shifted_graph(mult: float, cols: slice = slice(None), drop_edges: float = 0.0) -> Any:
        g = copy.deepcopy(test_g)
        if mult != 0.0:
            g["order"].x[:, cols] = g["order"].x[:, cols] + mult * te_std[:, cols]
        if drop_edges > 0.0:
            rng = np.random.default_rng(42)
            for et in g.edge_types:
                ei = g[et].edge_index
                if ei.shape[1] > 0:
                    keep = rng.random(ei.shape[1]) >= drop_edges
                    g[et].edge_index = ei[:, torch.from_numpy(keep)]
        return g

    phase_b_investigation = {
        "B1_clean_baseline": _eval_on_shifted_test(trained_42, val_g, test_g),
        "B2_scale_shift_0.5std": _eval_on_shifted_test(trained_42, val_g, _shifted_graph(0.5)),
        "B3_scale_shift_1.0std": _eval_on_shifted_test(trained_42, val_g, _shifted_graph(1.0)),
        "B4_scale_shift_1.5std_G4": _eval_on_shifted_test(trained_42, val_g, _shifted_graph(1.5)),
        "B5_amount_only_shift_1.5std": _eval_on_shifted_test(trained_42, val_g, _shifted_graph(1.5, cols=slice(0, 1))),
        "B6_G4_recovered_via_zscore_realign": _eval_on_shifted_test(
            trained_42, val_g, _shifted_graph(1.5), zscore_norm=True, val_mean=va_mean, val_std=va_std
        ),
    }

    # Phase K: 3-seed reliability comparison across 6 regimes
    regime_defs = [
        ("R1_stable", 0.0, 0.0),
        ("R2_mild_drift_0.3std", 0.3, 0.0),
        ("R3_moderate_drift_0.8std", 0.8, 0.0),
        ("R4_severe_drift_1.5std", 1.5, 0.0),
        ("R5_graph_sparsity_40pct", 0.0, 0.40),
        ("R6_combined_shift", 1.0, 0.35),
    ]
    models_all = ("lightgbm", "hgt", "layernorm_graphsage", "hgt_emb_lightgbm", "graphsage_emb_lightgbm", "adaptive_selector")
    reliability: Dict[str, Dict[str, Any]] = {
        rname: {m: [] for m in models_all} for rname, _, _ in regime_defs
    }
    selector_choices: Dict[str, List[str]] = {rname: [] for rname, _, _ in regime_defs}

    for s in seeds:
        tr_m = trained_42 if s == 42 else _train_base_models(snaps, dataset_hash, seed=s)
        for rname, mult, edrop in regime_defs:
            ev = _eval_on_shifted_test(tr_m, val_g, _shifted_graph(mult, drop_edges=edrop))
            selector_choices[rname].append(ev["selector_decision"]["selected_model"])
            for m in models_all:
                reliability[rname][m].append({"seed": s, **ev["model_metrics"][m]})

    agg_reliability: Dict[str, Any] = {}
    for rname, _, _ in regime_defs:
        agg_reliability[rname] = {
            "selector_choices": selector_choices[rname],
            "models": {m: _aggregate_seed_metrics(reliability[rname][m]) for m in models_all},
        }

    return {
        "temporal_shift_investigation": phase_b_investigation,
        "reliability_comparison_3seeds": agg_reliability,
    }
