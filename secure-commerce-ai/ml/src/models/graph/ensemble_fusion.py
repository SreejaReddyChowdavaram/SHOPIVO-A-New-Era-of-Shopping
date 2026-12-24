"""
SHOPIVO Sprint 51 — Standardized Model Outputs, Offline Calibrated Ensemble Fusion & Abstention.

Research-only prediction fusion (F1-F10) and explainable reliability/abstention
policy (RELIABLE, DEGRADED, UNCERTAIN, ABSTAIN). Zero test-label leakage.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from datetime import datetime, timezone
from typing import Any, Dict, List, Optional, Sequence, Tuple

import numpy as np
from scipy.stats import rankdata
from sklearn.isotonic import IsotonicRegression
from sklearn.linear_model import LogisticRegression

from src.evaluation.advanced_research_eval import compute_advanced_metrics
from src.evaluation.graph_calibration import expected_calibration_error


@dataclass
class StandardizedModelOutput:
    """Standardized offline prediction contract with explicit order_id alignment."""

    model_name: str
    model_version: str
    split: str
    order_ids: List[str]
    probabilities: np.ndarray
    available: bool = True
    feature_available: bool = True
    graph_available: bool = True
    calibration_status: str = "raw"
    cold_start_status: str = "none"
    drift_state: str = "NORMAL"
    timestamp: str = field(default_factory=lambda: datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"))
    metadata: Dict[str, Any] = field(default_factory=dict)

    @property
    def confidence(self) -> np.ndarray:
        return np.abs(self.probabilities - 0.5) * 2.0


def align_model_outputs(outputs: Sequence[StandardizedModelOutput]) -> Tuple[List[str], Dict[str, StandardizedModelOutput]]:
    """Validate and align model outputs strictly by `order_id`."""
    avail = [o for o in outputs if o.available]
    if not avail:
        raise ValueError("No available model outputs to align.")

    ref_ids = avail[0].order_ids
    if not ref_ids:
        raise ValueError("Empty order_ids in model output.")
    if len(set(ref_ids)) != len(ref_ids):
        raise ValueError(f"Duplicate order_ids detected in {avail[0].model_name}.")

    aligned: Dict[str, StandardizedModelOutput] = {}
    for o in avail:
        if len(o.order_ids) != len(o.probabilities):
            raise ValueError(f"Length mismatch between order_ids and probabilities in {o.model_name}.")
        if len(set(o.order_ids)) != len(o.order_ids):
            raise ValueError(f"Duplicate order_ids detected in {o.model_name}.")
        if not np.isfinite(o.probabilities).all() or np.any(o.probabilities < 0.0) or np.any(o.probabilities > 1.0):
            raise ValueError(f"Invalid probabilities in {o.model_name} (must be finite in [0, 1]).")
        if o.order_ids != ref_ids:
            if set(o.order_ids) != set(ref_ids):
                raise ValueError(f"Order ID mismatch between {avail[0].model_name} and {o.model_name}.")
            idx_map = {oid: i for i, oid in enumerate(o.order_ids)}
            reordered = np.array([o.probabilities[idx_map[oid]] for oid in ref_ids], dtype=float)
            o = StandardizedModelOutput(
                model_name=o.model_name,
                model_version=o.model_version,
                split=o.split,
                order_ids=list(ref_ids),
                probabilities=reordered,
                available=o.available,
                feature_available=o.feature_available,
                graph_available=o.graph_available,
                calibration_status=o.calibration_status,
                cold_start_status=o.cold_start_status,
                drift_state=o.drift_state,
                timestamp=o.timestamp,
                metadata=o.metadata,
            )
        aligned[o.model_name] = o

    return list(ref_ids), aligned


def compute_pairwise_disagreement(aligned: Dict[str, StandardizedModelOutput]) -> Dict[str, Any]:
    """Compute pairwise probability, binary, and rank disagreement across available models."""
    names = sorted(aligned.keys())
    if len(names) < 2:
        return {"mean_pairwise_abs_diff": 0.0, "per_order_std": np.zeros(len(next(iter(aligned.values())).order_ids)), "pairs": {}}

    mat = np.vstack([aligned[n].probabilities for n in names])
    per_order_std = np.std(mat, axis=0)
    pairs: Dict[str, Dict[str, float]] = {}
    abs_diffs = []
    for i in range(len(names)):
        for j in range(i + 1, len(names)):
            a, b = names[i], names[j]
            pa, pb = aligned[a].probabilities, aligned[b].probabilities
            mad = float(np.mean(np.abs(pa - pb)))
            abs_diffs.append(mad)
            pairs[f"{a}_vs_{b}"] = {
                "mean_abs_diff": round(mad, 4),
                "max_abs_diff": round(float(np.max(np.abs(pa - pb))), 4),
                "binary_flip_rate": round(float(np.mean((pa >= 0.5) != (pb >= 0.5))), 4),
                "rank_corr_spearman": round(float(np.corrcoef(rankdata(pa), rankdata(pb))[0, 1]), 4),
            }
    return {
        "mean_pairwise_abs_diff": round(float(np.mean(abs_diffs)), 4),
        "per_order_std": per_order_std,
        "pairs": pairs,
    }


class OfflineEnsembleFusion:
    """Offline research-only prediction fusion fitted strictly on validation data."""

    def __init__(self) -> None:
        self.fitted = False
        self.val_pr_weights: Dict[str, float] = {}
        self.val_selected_weights: Dict[str, float] = {}
        self.platt_calibrators: Dict[str, LogisticRegression] = {}
        self.isotonic_calibrators: Dict[str, IsotonicRegression] = {}
        self.logistic_meta: Optional[LogisticRegression] = None
        self.meta_order: List[str] = []

    def fit(self, val_outputs: Sequence[StandardizedModelOutput], y_val: np.ndarray) -> Dict[str, Any]:
        """Fit calibrators, validation weights, and logistic meta-learner strictly on `val`."""
        for o in val_outputs:
            if o.split == "test":
                raise ValueError("Refusing to fit fusion or calibrators on 'test' split.")

        _, aligned = align_model_outputs(val_outputs)
        y = np.asarray(y_val, dtype=int)
        if len(np.unique(y)) < 2:
            raise ValueError("Validation labels must contain both classes.")

        names = sorted(aligned.keys())
        self.meta_order = names

        # 1. Per-model Platt & Isotonic calibrators + val PR-AUC weights
        raw_prs: Dict[str, float] = {}
        cal_probs_val: List[np.ndarray] = []
        for n in names:
            p = np.clip(aligned[n].probabilities, 1e-6, 1.0 - 1e-6)
            logits = np.log(p / (1.0 - p)).reshape(-1, 1)
            lr = LogisticRegression(C=1.0, solver="lbfgs", max_iter=500)
            lr.fit(logits, y)
            self.platt_calibrators[n] = lr
            cal_probs_val.append(lr.predict_proba(logits)[:, 1])

            iso = IsotonicRegression(out_of_bounds="clip")
            iso.fit(p, y.astype(float))
            self.isotonic_calibrators[n] = iso

            m = compute_advanced_metrics(y, p, threshold=0.5)
            raw_prs[n] = max(0.01, float(m.get("pr_auc") or 0.01))

        total_pr = sum(raw_prs.values())
        self.val_pr_weights = {n: round(raw_prs[n] / total_pr, 4) for n in names}

        # 2. Validation-selected weights (focusing on top fusion/tabular models)
        best_w = dict(self.val_pr_weights)
        best_pr = -1.0
        for focus in names:
            w_try = {n: (0.7 if n == focus else 0.3 / max(1, len(names) - 1)) for n in names}
            if len(names) == 1:
                w_try = {focus: 1.0}
            p_try = sum(w_try[n] * aligned[n].probabilities for n in names)
            pr_try = float(compute_advanced_metrics(y, p_try, threshold=0.5).get("pr_auc") or 0.0)
            if pr_try > best_pr:
                best_pr = pr_try
                best_w = w_try
        self.val_selected_weights = best_w

        # 3. Logistic meta-learner on calibrated validation probabilities
        X_meta = np.column_stack(cal_probs_val)
        meta = LogisticRegression(C=1.0, solver="lbfgs", max_iter=500)
        meta.fit(X_meta, y)
        self.logistic_meta = meta
        self.fitted = True

        return {
            "fitted_on": "val",
            "models": names,
            "val_pr_weights": self.val_pr_weights,
            "val_selected_weights": self.val_selected_weights,
        }

    def predict_all_strategies(
        self,
        outputs: Sequence[StandardizedModelOutput],
        feature_psi: float = 0.0,
        structural_drift_score: float = 0.0,
    ) -> Dict[str, np.ndarray]:
        """Compute F1-F9 fusion probabilities using available aligned outputs."""
        if not self.fitted:
            raise RuntimeError("OfflineEnsembleFusion must be fitted on validation data first.")
        _, aligned = align_model_outputs(outputs)
        avail_names = sorted(aligned.keys())
        n_obs = len(next(iter(aligned.values())).order_ids)

        # F1: Simple averaging
        f1 = np.mean(np.vstack([aligned[n].probabilities for n in avail_names]), axis=0)

        # F2: Validation-weighted averaging (re-normalized for missing models F8/F9)
        w2 = {n: self.val_pr_weights.get(n, 1.0 / len(avail_names)) for n in avail_names}
        s2 = max(1e-8, sum(w2.values()))
        f2 = sum((w2[n] / s2) * aligned[n].probabilities for n in avail_names)

        # F3: Calibration-first fusion (Platt-calibrated probabilities averaged)
        cal_dict: Dict[str, np.ndarray] = {}
        for n in avail_names:
            p = np.clip(aligned[n].probabilities, 1e-6, 1.0 - 1e-6)
            logits = np.log(p / (1.0 - p)).reshape(-1, 1)
            if n in self.platt_calibrators:
                cal_dict[n] = self.platt_calibrators[n].predict_proba(logits)[:, 1]
            else:
                cal_dict[n] = p
        f3 = np.mean(np.vstack([cal_dict[n] for n in avail_names]), axis=0)

        # F4: Rank fusion
        ranks = [rankdata(aligned[n].probabilities) / max(1, n_obs) for n in avail_names]
        f4 = np.mean(np.vstack(ranks), axis=0)

        # F5: Validation-selected weights
        w5 = {n: self.val_selected_weights.get(n, 1.0 / len(avail_names)) for n in avail_names}
        s5 = max(1e-8, sum(w5.values()))
        f5 = sum((w5[n] / s5) * aligned[n].probabilities for n in avail_names)

        # F6: Logistic fusion (fallback to F3 if subset of models differs from meta_order)
        if self.logistic_meta is not None and avail_names == self.meta_order:
            X_meta = np.column_stack([cal_dict[n] for n in self.meta_order])
            f6 = self.logistic_meta.predict_proba(X_meta)[:, 1]
        else:
            f6 = f3

        # F7: Reliability-weighted fusion (label-free drift/topology weighting)
        rel_w: Dict[str, float] = {}
        for n in avail_names:
            base = self.val_pr_weights.get(n, 0.2)
            if structural_drift_score >= 0.25:
                # Favor tabular LightGBM under severe graph sparsity
                mult = 3.0 if n == "lightgbm" else 0.3
            elif feature_psi >= 0.50:
                # Favor LayerNorm GraphSAGE / GraphSAGE+LGB under severe feature shift
                mult = 3.0 if "graphsage" in n else 0.4
            else:
                mult = 2.0 if n == "hgt_emb_lightgbm" else 1.0
            rel_w[n] = base * mult
        sr = max(1e-8, sum(rel_w.values()))
        f7 = sum((rel_w[n] / sr) * cal_dict[n] for n in avail_names)

        return {
            "F1_simple_avg": f1,
            "F2_val_weighted": f2,
            "F3_calibration_first": f3,
            "F4_rank_fusion": f4,
            "F5_val_selected": f5,
            "F6_logistic_fusion": f6,
            "F7_reliability_weighted": f7,
        }


class ResearchReliabilityPolicy:
    """
    Explainable offline reliability & abstention policy (RELIABLE, DEGRADED, UNCERTAIN, ABSTAIN).
    Never uses test labels.
    """

    def evaluate(
        self,
        fused_probs: np.ndarray,
        disagreement_std: np.ndarray,
        drift_level: str = "NORMAL",
        available_model_count: int = 5,
        abstain_std_threshold: float = 0.22,
        abstain_margin_threshold: float = 0.08,
    ) -> Dict[str, Any]:
        p = np.asarray(fused_probs, dtype=float)
        d_std = np.asarray(disagreement_std, dtype=float)
        margin = np.abs(p - 0.5)

        states: List[str] = []
        abstain_mask = np.zeros(len(p), dtype=bool)
        for i in range(len(p)):
            if available_model_count <= 1 or (drift_level == "CRITICAL" and d_std[i] >= abstain_std_threshold):
                states.append("ABSTAIN")
                abstain_mask[i] = True
            elif d_std[i] >= abstain_std_threshold and margin[i] <= abstain_margin_threshold:
                states.append("ABSTAIN")
                abstain_mask[i] = True
            elif d_std[i] >= abstain_std_threshold:
                states.append("UNCERTAIN")
            elif drift_level in {"HIGH", "CRITICAL"} or available_model_count < 4:
                states.append("DEGRADED")
            else:
                states.append("RELIABLE")

        cov_mask = ~abstain_mask
        return {
            "states": states,
            "abstain_mask": abstain_mask,
            "covered_mask": cov_mask,
            "coverage": round(float(np.mean(cov_mask)), 4),
            "abstention_rate": round(float(np.mean(abstain_mask)), 4),
            "state_counts": {st: states.count(st) for st in ("RELIABLE", "DEGRADED", "UNCERTAIN", "ABSTAIN")},
        }
