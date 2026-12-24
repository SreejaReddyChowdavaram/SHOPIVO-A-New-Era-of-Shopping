"""
SHOPIVO Sprint 61 — Multi-Type Feature-Health Monitor, Strict PyG Relation Validator,
and Independent Synthetic Fraud Generators.

Strictly offline research module. Never accesses production databases.
"""

from __future__ import annotations

import copy
from typing import Any, Dict, List, Optional, Sequence, Tuple, Union

import numpy as np
import torch
from torch_geometric.data import HeteroData

from src.evaluation.drift_detector import ORDER_FEATURE_SCHEMA, compute_psi
from src.models.graph.drift_adaptive_reliability import FORBIDDEN_ADAPTATION_KEYS
from src.models.graph.selective_realignment_calibrated import classify_feature_schema

FEATURE_HEALTH_STATES = ("FEATURE_HEALTHY", "FEATURE_DEGRADED", "FEATURE_UNRELIABLE", "FEATURE_INVALID")


class FeatureHealthMonitor:
    """
    Comprehensive feature-health monitor covering continuous, categorical, count,
    cyclical features, zero-fraction spikes, constant-column collapse, missingness,
    NaN/Inf, schema/dimension/order corruption, and partial/entire block zeroing.
    """

    def __init__(self, schema: Sequence[Tuple[str, str]] = ORDER_FEATURE_SCHEMA) -> None:
        self.schema = tuple(schema)
        self.manifest: List[Dict[str, Any]] = []
        self.ref_stats: List[Dict[str, Any]] = []
        self.X_val_ref: Optional[np.ndarray] = None
        self.fitted_split: Optional[str] = None

    def fit_val(
        self,
        X_val: np.ndarray,
        split: str = "val",
        **forbidden: Any,
    ) -> Dict[str, Any]:
        bad = FORBIDDEN_ADAPTATION_KEYS.intersection(forbidden.keys())
        if bad:
            raise ValueError(f"Forbidden leakage keys passed to FeatureHealthMonitor.fit_val: {sorted(bad)}")
        if split == "test":
            raise ValueError("Refusing to fit FeatureHealthMonitor on 'test' split.")

        X = np.asarray(X_val, dtype=float)
        if X.ndim != 2 or X.shape[1] != len(self.schema) or len(X) < 10:
            raise ValueError(f"Expected finite validation array with shape (>=10, {len(self.schema)}), got {X.shape}.")
        if not np.isfinite(X).all():
            raise ValueError("Validation features contain NaN or Inf.")

        self.X_val_ref = X.copy()
        self.manifest = classify_feature_schema(X, self.schema)
        self.ref_stats = []
        for j, m in enumerate(self.manifest):
            col = X[:, j]
            self.ref_stats.append({
                "index": j,
                "name": m["name"],
                "type": m["inferred_type"],
                "mean": float(np.mean(col)),
                "std": float(np.std(col)),
                "min": float(np.min(col)),
                "max": float(np.max(col)),
                "zero_frac": float(np.mean(col == 0.0)),
                "unique_count": int(len(np.unique(col))),
                "non_negative": bool(np.all(col >= 0.0)),
            })
        self.fitted_split = split
        return {"feature_count": len(self.schema), "manifest": list(self.manifest)}

    def assess(
        self,
        X_eval: Optional[np.ndarray],
        schema: Sequence[Tuple[str, str]] = ORDER_FEATURE_SCHEMA,
        **forbidden: Any,
    ) -> Dict[str, Any]:
        bad = FORBIDDEN_ADAPTATION_KEYS.intersection(forbidden.keys())
        if bad:
            raise ValueError(f"Forbidden leakage keys passed to FeatureHealthMonitor.assess: {sorted(bad)}")
        if self.X_val_ref is None or not self.ref_stats:
            raise RuntimeError("FeatureHealthMonitor must be fitted via fit_val() first.")

        if tuple(schema) != self.schema:
            return {"feature_health_state": "FEATURE_INVALID", "reasons": ["schema_mismatch"], "collapsed_columns": [], "max_psi": None, "zeroed_block_fraction": 1.0}
        if X_eval is None or not isinstance(X_eval, np.ndarray) or X_eval.ndim != 2 or len(X_eval) == 0:
            return {"feature_health_state": "FEATURE_INVALID", "reasons": ["empty_or_invalid_array"], "collapsed_columns": [], "max_psi": None, "zeroed_block_fraction": 1.0}
        if X_eval.shape[1] != len(self.schema):
            return {"feature_health_state": "FEATURE_INVALID", "reasons": ["dimension_mismatch"], "collapsed_columns": [], "max_psi": None, "zeroed_block_fraction": 1.0}
        if not np.isfinite(X_eval).all():
            return {"feature_health_state": "FEATURE_INVALID", "reasons": ["nan_or_inf_detected"], "collapsed_columns": [], "max_psi": None, "zeroed_block_fraction": 1.0}

        reasons: List[str] = []
        collapsed_cols: List[str] = []
        degraded_cols: List[str] = []
        psis: List[float] = []
        order_mismatch_count = 0

        for j, ref in enumerate(self.ref_stats):
            col = X_eval[:, j]
            z_frac = float(np.mean(col == 0.0))
            col_std = float(np.std(col))
            uniq_cnt = int(len(np.unique(col)))
            psi_j = float(compute_psi(self.X_val_ref[:, j], col)) if ref["std"] > 1e-6 else 0.0
            psis.append(psi_j)

            # Constant / zeroed collapse check
            if (ref["unique_count"] > 1 and uniq_cnt <= 1) or (z_frac >= 0.90 and ref["zero_frac"] < 0.50):
                collapsed_cols.append(ref["name"])
            # Negative value in non-negative count feature
            elif ref["type"] == "count" and ref["non_negative"] and np.any(col < 0.0):
                degraded_cols.append(ref["name"])
                reasons.append(f"negative_count_{ref['name']}")
            # Feature order corruption heuristic (mean/range wildly swapped across columns)
            elif ref["std"] > 1e-6 and abs(float(np.mean(col)) - ref["mean"]) > 15.0 * ref["std"] and ref["type"] == "cyclical":
                order_mismatch_count += 1
            elif psi_j >= 0.25 or abs(z_frac - ref["zero_frac"]) >= 0.20:
                degraded_cols.append(ref["name"])

        n_cols = len(self.schema)
        collapsed_frac = len(collapsed_cols) / max(1, n_cols)
        max_psi = max(psis) if psis else 0.0

        if collapsed_frac >= 0.99:
            state = "FEATURE_INVALID"
            reasons.append("entire_feature_block_collapsed")
        elif order_mismatch_count > 0:
            state = "FEATURE_INVALID"
            reasons.append("feature_order_corruption")
        elif collapsed_frac >= 0.40 or max_psi >= 0.50:
            state = "FEATURE_UNRELIABLE"
            if collapsed_frac >= 0.40:
                reasons.append("partial_feature_block_collapsed")
            if max_psi >= 0.50:
                reasons.append("severe_distribution_drift")
        elif collapsed_cols or degraded_cols or max_psi >= 0.20:
            state = "FEATURE_DEGRADED"
            reasons.append("moderate_feature_degradation")
        else:
            state = "FEATURE_HEALTHY"
            reasons.append("all_features_healthy")

        return {
            "feature_health_state": state,
            "reasons": reasons,
            "collapsed_columns": collapsed_cols,
            "degraded_columns": degraded_cols,
            "zeroed_block_fraction": round(collapsed_frac, 4),
            "max_psi": round(max_psi, 4),
        }


def enumerate_relations(graph: HeteroData) -> Dict[str, Any]:
    """Enumerate all PyG HeteroData node counts and canonical edge types."""
    return {
        "node_counts": {nt: int(graph[nt].num_nodes) for nt in graph.node_types},
        "canonical_edge_types": [
            {"edge_type": list(et), "src": et[0], "rel": et[1], "dst": et[2], "count": int(graph[et].edge_index.shape[1])}
            for et in graph.edge_types
        ],
    }


def degrade_graph_relation(
    graph: HeteroData,
    target_relation: Union[str, Tuple[str, str, str]],
    drop_fraction: float,
    seed: int = 42,
    drop_reverse: bool = True,
) -> Tuple[HeteroData, Dict[str, Any]]:
    """
    Validate canonical relation name/tuple and drop `drop_fraction` of edges.
    Explicitly raises ValueError if the requested relation does not exist or is ambiguous.
    """
    if not (0.0 <= drop_fraction <= 1.0):
        raise ValueError("drop_fraction must be in [0, 1].")

    if isinstance(target_relation, tuple):
        matches = [et for et in graph.edge_types if et == target_relation]
    else:
        matches = [et for et in graph.edge_types if et[1] == target_relation]

    if not matches:
        raise ValueError(
            f"Requested relation {target_relation!r} not found in graph edge_types: {graph.edge_types}"
        )
    if len(matches) > 1:
        raise ValueError(f"Ambiguous relation {target_relation!r} matched multiple edge types: {matches}")

    et = matches[0]
    rev_et = (et[2], f"rev_{et[1]}", et[0]) if not et[1].startswith("rev_") else (et[2], et[1][4:], et[0])
    has_rev = rev_et in graph.edge_types

    gc = copy.deepcopy(graph)
    ei = gc[et].edge_index
    before_cnt = int(ei.shape[1])
    rng = np.random.default_rng(seed)
    keep = rng.random(before_cnt) >= drop_fraction
    keep_t = torch.from_numpy(keep)
    gc[et].edge_index = ei[:, keep_t]
    after_cnt = int(gc[et].edge_index.shape[1])

    rev_before = int(gc[rev_et].edge_index.shape[1]) if has_rev else 0
    if has_rev and drop_reverse and rev_before == before_cnt:
        gc[rev_et].edge_index = gc[rev_et].edge_index[:, keep_t]
    rev_after = int(gc[rev_et].edge_index.shape[1]) if has_rev else 0

    return gc, {
        "target_relation": list(et),
        "reverse_relation": list(rev_et) if has_rev else None,
        "before_edges": before_cnt,
        "after_edges": after_cnt,
        "actual_removal_pct": round(100.0 * (before_cnt - after_cnt) / max(1, before_cnt), 2),
        "reverse_before_edges": rev_before,
        "reverse_after_edges": rev_after,
        "reverse_consistent": (not has_rev) or (after_cnt == rev_after),
    }


def generate_independent_datasets(seed: int = 42) -> Dict[str, Dict[str, Any]]:
    """
    Generate 3 materially different independent synthetic fraud datasets (zero fraud-ring IDs):
    1. overlapping_nonlinear_gaussian
    2. temporal_heavy_tail_drift
    3. community_interaction_sparse
    """
    rng = np.random.default_rng(seed)
    datasets: Dict[str, Dict[str, Any]] = {}

    # 1. Overlapping nonlinear Gaussian (4% label noise)
    n1 = 4000
    X1 = rng.normal(0.0, 1.0, size=(n1, 10))
    logit1 = 0.8 * X1[:, 0] - 0.6 * X1[:, 1] + 0.5 * (X1[:, 2] * X1[:, 3]) + rng.normal(0.0, 0.9, n1)
    y1 = (1.0 / (1.0 + np.exp(-logit1)) > 0.72).astype(int)
    flip1 = rng.random(n1) < 0.04
    y1[flip1] = 1 - y1[flip1]
    datasets["gen1_overlapping_nonlinear"] = {"X": X1, "y": y1, "prevalence": round(float(y1.mean()), 4), "split_idx": 2500}

    # 2. Temporal heavy-tail lognormal + time-varying drift
    n2 = 4000
    t_idx = np.linspace(0.0, 1.0, n2)
    X2 = np.column_stack([
        rng.lognormal(mean=3.0 + 0.6 * t_idx, sigma=0.7, size=n2),
        rng.poisson(lam=2.0 + 1.0 * np.sin(2 * np.pi * t_idx), size=n2),
        rng.normal(0.0, 1.0, size=(n2, 6)),
    ])
    logit2 = 0.5 * np.log1p(X2[:, 0]) - 2.2 + 0.4 * X2[:, 1] + 0.7 * X2[:, 2] - 0.5 * X2[:, 3] + rng.normal(0.0, 0.8, n2)
    y2 = (1.0 / (1.0 + np.exp(-logit2)) > 0.58).astype(int)
    datasets["gen2_temporal_heavy_tail"] = {"X": X2, "y": y2, "prevalence": round(float(y2.mean()), 4), "split_idx": 2500}

    # 3. Sparse multimodal interaction
    n3 = 4000
    X3 = rng.normal(0.0, 1.0, size=(n3, 10))
    mask_sp = rng.random(size=(n3, 6)) < 0.40
    X3[:, 4:10][mask_sp] = 0.0
    logit3 = 0.9 * np.abs(X3[:, 0]) - 0.7 * X3[:, 1] + 0.8 * (X3[:, 4] > 0.5) - 1.5 + rng.normal(0.0, 0.85, n3)
    y3 = (1.0 / (1.0 + np.exp(-logit3)) > 0.55).astype(int)
    datasets["gen3_sparse_interaction"] = {"X": X3, "y": y3, "prevalence": round(float(y3.mean()), 4), "split_idx": 2500}

    return datasets
