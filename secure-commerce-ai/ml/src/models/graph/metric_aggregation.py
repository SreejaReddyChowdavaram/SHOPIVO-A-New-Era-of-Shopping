"""
SHOPIVO Sprint 54 — Strict Metric Aggregation Integrity Module.

Ensures coverage, fraud-retention, normal-retention, sample counts, calibration,
classification, and latency metrics are aggregated transparently without silently
converting undefined/NaN/Inf values to zero.
"""

from __future__ import annotations

import math
from typing import Any, Dict, Iterable, List, Optional, Sequence

import numpy as np

RATE_AND_CLASSIFICATION_KEYS = (
    "actual_coverage",
    "target_coverage",
    "coverage_error",
    "abstention_rate",
    "fraud_retention_rate",
    "normal_retention_rate",
    "fraud_abstention_rate",
    "normal_abstention_rate",
    "pr_auc",
    "roc_auc",
    "f1",
    "recall",
    "precision",
    "balanced_accuracy",
    "specificity",
    "fpr",
    "fnr",
    "ece",
    "brier_score",
    "log_loss",
    "precision_at_k",
    "recall_at_k",
    "fp_per_1000",
    "threshold_std",
    "latency_ms",
    "adaptation_delay",
    "recovery_time",
    "retained_fraud_prevalence",
    "abstained_fraud_prevalence",
)

COUNT_KEYS = (
    "covered_count",
    "abstained_count",
    "fraud_count",
    "normal_count",
    "sample_count",
)


def _is_valid_number(val: Any) -> bool:
    if val is None or isinstance(val, bool):
        return False
    try:
        f = float(val)
    except (TypeError, ValueError):
        return False
    return math.isfinite(f)


def aggregate_seed_metrics_strict(
    runs: Sequence[Dict[str, Any]],
    metric_keys: Optional[Iterable[str]] = None,
    strict_unique_seeds: bool = True,
    expected_sample_count: Optional[int] = None,
) -> Dict[str, Any]:
    """
    Aggregate per-seed metrics with strict NaN/Inf/None preservation.

    - Never replaces None/NaN/Inf with 0.0.
    - Returns mean, std, median, min, max, valid_seed_count, total_seed_count.
    - Rejects duplicate seed entries when `strict_unique_seeds=True`.
    - Validates `covered_count + abstained_count == expected_sample_count` if provided.
    """
    if not runs:
        return {"status": "EMPTY_RUNS", "total_seed_count": 0}

    seen_seeds = set()
    for r in runs:
        if strict_unique_seeds and "seed" in r and r["seed"] is not None:
            s = r["seed"]
            if s in seen_seeds:
                raise ValueError(f"Duplicate seed detected in aggregation: {s}")
            seen_seeds.add(s)
        if expected_sample_count is not None:
            if "covered_count" in r and "abstained_count" in r:
                c = r["covered_count"]
                a = r["abstained_count"]
                if _is_valid_number(c) and _is_valid_number(a) and int(c) + int(a) != int(expected_sample_count):
                    raise ValueError(
                        f"Sample count mismatch: covered({c}) + abstained({a}) != expected({expected_sample_count})"
                    )

    if metric_keys is None:
        all_present = set().union(*(r.keys() for r in runs))
        keys: List[str] = [
            k for k in (*RATE_AND_CLASSIFICATION_KEYS, *COUNT_KEYS) if k in all_present
        ]
        for k in sorted(all_present):
            if k not in keys and k not in {"seed", "status"} and any(_is_valid_number(r.get(k)) for r in runs):
                keys.append(k)
    else:
        keys = list(metric_keys)

    total_n = len(runs)
    out: Dict[str, Any] = {}
    for k in keys:
        vals = [float(r[k]) for r in runs if _is_valid_number(r.get(k))]
        if not vals:
            out[k] = {
                "status": "UNDEFINED",
                "valid_seed_count": 0,
                "total_seed_count": total_n,
                "mean": None,
                "std": None,
                "median": None,
                "min": None,
                "max": None,
            }
            continue
        arr = np.asarray(vals, dtype=float)
        entry: Dict[str, Any] = {
            "valid_seed_count": len(vals),
            "total_seed_count": total_n,
            "mean": round(float(np.mean(arr)), 4),
            "std": round(float(np.std(arr, ddof=0)), 4),
            "median": round(float(np.median(arr)), 4),
            "min": round(float(np.min(arr)), 4),
            "max": round(float(np.max(arr)), 4),
        }
        if k in COUNT_KEYS:
            entry["sum"] = int(round(float(np.sum(arr))))
        out[k] = entry

    return out
