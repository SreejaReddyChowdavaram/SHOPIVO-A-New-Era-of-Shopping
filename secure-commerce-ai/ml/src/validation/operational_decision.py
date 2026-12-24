"""
SHOPIVO Sprint 12 — Robustness, Operating-Point Intelligence, Hypothetical Workload,
Paired Rule-vs-ML Comparison & Research Decision Reports.
"""

from __future__ import annotations

from datetime import datetime, timezone
from typing import Any, Dict, List, Optional

import numpy as np
from scipy.stats import binomtest
from sklearn.metrics import balanced_accuracy_score, confusion_matrix, f1_score, precision_score, recall_score


def analyze_robustness_stability(
    seed_metrics: List[Dict[str, float]],
    metric_keys: Optional[List[str]] = None,
) -> Dict[str, Any]:
    if not seed_metrics or len(seed_metrics) < 2:
        return {
            "status": "INSUFFICIENT_RUNS",
            "run_count": len(seed_metrics) if seed_metrics else 0,
            "stability_score": None,
            "summary": {},
            "limitations": ["At least 2 seed/window runs are required to compute stability."],
            "methodology": "Stability score = 100 * max(0, 1 - mean(std / max(mean, 1e-6))); withheld when runs < 2.",
        }

    keys = metric_keys or ["f1", "precision", "recall", "pr_auc"]
    summary: Dict[str, Dict[str, float]] = {}
    cvs: List[float] = []

    for k in keys:
        vals = [float(r[k]) for r in seed_metrics if r.get(k) is not None and np.isfinite(r[k])]
        if not vals:
            continue
        mean_v = float(np.mean(vals))
        std_v = float(np.std(vals))
        cv = std_v / max(abs(mean_v), 1e-6)
        cvs.append(cv)
        summary[k] = {
            "mean": round(mean_v, 4),
            "median": round(float(np.median(vals)), 4),
            "std": round(std_v, 4),
            "min": round(float(np.min(vals)), 4),
            "max": round(float(np.max(vals)), 4),
            "cv": round(cv, 4),
        }

    stability_score = round(100.0 * max(0.0, 1.0 - float(np.mean(cvs))), 2) if cvs else None
    return {
        "status": "COMPUTED",
        "run_count": len(seed_metrics),
        "stability_score": stability_score,
        "summary": summary,
        "limitations": [
            "Stability reflects variance across tested seeds/subsets only and does not guarantee invariance under future distribution shift."
        ],
        "methodology": "Stability score = 100 * max(0, 1 - mean(CV across tracked metrics)).",
    }


def _eval_operating_point(y_true: np.ndarray, y_prob: np.ndarray, thr: float) -> Dict[str, Any]:
    y_pred = (y_prob >= thr).astype(int)
    tn, fp, fn, tp = confusion_matrix(y_true, y_pred, labels=[0, 1]).ravel()
    total = max(1, len(y_true))
    flagged = int(fp + tp)
    return {
        "threshold": round(float(thr), 2),
        "precision": round(float(precision_score(y_true, y_pred, zero_division=0)), 4),
        "recall": round(float(recall_score(y_true, y_pred, zero_division=0)), 4),
        "f1": round(float(f1_score(y_true, y_pred, zero_division=0)), 4),
        "specificity": round(float(tn / (tn + fp)) if (tn + fp) > 0 else 0.0, 4),
        "fpr": round(float(fp / (fp + tn)) if (fp + tn) > 0 else 0.0, 4),
        "fnr": round(float(fn / (fn + tp)) if (fn + tp) > 0 else 0.0, 4),
        "balanced_accuracy": round(float(balanced_accuracy_score(y_true, y_pred)) if len(np.unique(y_true)) >= 2 else 0.0, 4),
        "flagged_count": flagged,
        "legitimate_flagged": int(fp),
        "fraud_missed": int(fn),
        "flagged_per_1k": round(flagged * 1000.0 / total, 2),
        "fp_burden_per_1k": round(fp * 1000.0 / total, 2),
    }


def analyze_operating_points(
    y_val_true: np.ndarray,
    y_val_prob: np.ndarray,
    y_test_true: Optional[np.ndarray] = None,
    y_test_prob: Optional[np.ndarray] = None,
    min_precision: float = 0.0,
    min_recall: float = 0.0,
    max_fpr: float = 1.0,
    max_flagged_per_1k: float = 1000.0,
) -> Dict[str, Any]:
    """Select operating points strictly on validation data; optionally evaluate on untouched test set."""
    yv_t = np.asarray(y_val_true, dtype=int)
    yv_p = np.asarray(y_val_prob, dtype=float)
    if len(yv_t) == 0 or len(np.unique(yv_t)) < 2:
        return {"status": "INSUFFICIENT_VALIDATION_DATA", "scenarios": {}, "constrained_match": None}

    thresholds = [round(t, 2) for t in np.arange(0.10, 0.91, 0.05)]
    val_rows = [_eval_operating_point(yv_t, yv_p, t) for t in thresholds]

    scenarios = {
        "high_recall": max(val_rows, key=lambda r: (r["recall"], r["f1"])),
        "balanced": max(val_rows, key=lambda r: (r["f1"], r["balanced_accuracy"])),
        "high_precision": max(val_rows, key=lambda r: (r["precision"], r["recall"])),
        "low_fp_burden": min(val_rows, key=lambda r: (r["fp_burden_per_1k"], -r["recall"])),
    }

    feasible = [
        r for r in val_rows
        if r["precision"] >= min_precision
        and r["recall"] >= min_recall
        and r["fpr"] <= max_fpr
        and r["flagged_per_1k"] <= max_flagged_per_1k
    ]
    constrained_val = max(feasible, key=lambda r: r["f1"]) if feasible else None

    test_eval = None
    if constrained_val is not None and y_test_true is not None and y_test_prob is not None and len(y_test_true) > 0:
        yt_t = np.asarray(y_test_true, dtype=int)
        yt_p = np.asarray(y_test_prob, dtype=float)
        if len(np.unique(yt_t)) >= 2:
            test_eval = _eval_operating_point(yt_t, yt_p, constrained_val["threshold"])

    return {
        "status": "AVAILABLE",
        "optimization_partition": "VALIDATION_ONLY",
        "scenarios": scenarios,
        "constraints": {
            "min_precision": min_precision,
            "min_recall": min_recall,
            "max_fpr": max_fpr,
            "max_flagged_per_1k": max_flagged_per_1k,
        },
        "satisfies_constraints": constrained_val is not None,
        "constrained_validation_point": constrained_val,
        "heldout_test_evaluation": test_eval,
        "sweep": val_rows,
        "note": "No operating point is universally optimal; thresholds selected on validation set only.",
    }


def estimate_investigation_burden(
    flagged_rate: float,
    precision: float,
    daily_tx_volume: int = 10_000,
    avg_review_minutes: float = 8.0,
    work_hours_per_day: float = 7.5,
    reviewers_available: int = 5,
) -> Dict[str, Any]:
    if not (0.0 <= flagged_rate <= 1.0) or not (0.0 <= precision <= 1.0):
        raise ValueError("flagged_rate and precision must be in [0.0, 1.0].")
    if daily_tx_volume < 1 or avg_review_minutes <= 0 or work_hours_per_day <= 0 or reviewers_available < 1:
        raise ValueError("Volume, review minutes, work hours, and reviewers must be positive.")

    alerts_per_1k = round(flagged_rate * 1000.0, 2)
    fraud_alerts_per_1k = round(alerts_per_1k * precision, 2)
    legit_alerts_per_1k = round(alerts_per_1k * (1.0 - precision), 2)

    daily_alerts = round(daily_tx_volume * flagged_rate, 1)
    weekly_alerts = round(daily_alerts * 7.0, 1)
    monthly_alerts = round(daily_alerts * 30.0, 1)

    daily_review_hours = round(daily_alerts * avg_review_minutes / 60.0, 2)
    estimated_staff_needed = round(daily_review_hours / work_hours_per_day, 2)
    capacity_gap_hours = round(daily_review_hours - (reviewers_available * work_hours_per_day), 2)

    return {
        "label": "HYPOTHETICAL_RESEARCH_ESTIMATES",
        "is_hypothetical": True,
        "assumptions": {
            "daily_tx_volume": daily_tx_volume,
            "avg_review_minutes": avg_review_minutes,
            "work_hours_per_day": work_hours_per_day,
            "reviewers_available": reviewers_available,
            "assumed_flagged_rate": flagged_rate,
            "assumed_precision": precision,
        },
        "alerts_per_1k_tx": alerts_per_1k,
        "fraud_alerts_per_1k_tx": fraud_alerts_per_1k,
        "legitimate_alerts_per_1k_tx": legit_alerts_per_1k,
        "projected_daily_alerts": daily_alerts,
        "projected_weekly_alerts": weekly_alerts,
        "projected_monthly_alerts": monthly_alerts,
        "estimated_daily_review_hours": daily_review_hours,
        "estimated_reviewers_required": estimated_staff_needed,
        "daily_capacity_gap_hours": capacity_gap_hours,
    }


def compare_rule_vs_ml_paired(
    y_true: np.ndarray,
    y_rule_pred: np.ndarray,
    y_ml_prob: np.ndarray,
    ml_threshold: float = 0.5,
    n_bootstrap: int = 200,
    seed: int = 42,
) -> Dict[str, Any]:
    y_t = np.asarray(y_true, dtype=int)
    y_r = np.asarray(y_rule_pred, dtype=int)
    y_m = (np.asarray(y_ml_prob, dtype=float) >= ml_threshold).astype(int)

    if len(y_t) == 0 or len(np.unique(y_t)) < 2:
        return {
            "status": "REFUSED_INSUFFICIENT_GROUND_TRUTH",
            "reason": "Paired comparison requires non-empty trusted ground-truth labels with both classes.",
        }
    if not (len(y_t) == len(y_r) == len(y_m)):
        raise ValueError("y_true, y_rule_pred, and y_ml_prob must have identical lengths.")

    both_detect = int(((y_r == 1) & (y_m == 1) & (y_t == 1)).sum())
    rule_only = int(((y_r == 1) & (y_m == 0) & (y_t == 1)).sum())
    ml_only = int(((y_r == 0) & (y_m == 1) & (y_t == 1)).sum())
    neither = int(((y_r == 0) & (y_m == 0) & (y_t == 1)).sum())

    # McNemar exact test on overall prediction correctness disagreement
    rule_correct = (y_r == y_t)
    ml_correct = (y_m == y_t)
    b = int((rule_correct & ~ml_correct).sum())
    c = int((~rule_correct & ml_correct).sum())
    mcnemar_p = float(binomtest(min(b, c), max(1, b + c), 0.5).pvalue) if (b + c) > 0 else 1.0

    rng = np.random.default_rng(seed)
    n = len(y_t)
    f1_diffs: List[float] = []
    rec_diffs: List[float] = []
    for _ in range(n_bootstrap):
        idx = rng.choice(np.arange(n), size=n, replace=True)
        yb = y_t[idx]
        if len(np.unique(yb)) < 2:
            continue
        f1_diffs.append(float(f1_score(yb, y_m[idx], zero_division=0) - f1_score(yb, y_r[idx], zero_division=0)))
        rec_diffs.append(float(recall_score(yb, y_m[idx], zero_division=0) - recall_score(yb, y_r[idx], zero_division=0)))

    return {
        "status": "COMPARED",
        "sample_size": int(n),
        "ground_truth_source": "TRUSTED_ADJUDICATED_LABELS",
        "rule_engine": {
            "precision": round(float(precision_score(y_t, y_r, zero_division=0)), 4),
            "recall": round(float(recall_score(y_t, y_r, zero_division=0)), 4),
            "f1": round(float(f1_score(y_t, y_r, zero_division=0)), 4),
        },
        "experimental_ml": {
            "threshold": ml_threshold,
            "precision": round(float(precision_score(y_t, y_m, zero_division=0)), 4),
            "recall": round(float(recall_score(y_t, y_m, zero_division=0)), 4),
            "f1": round(float(f1_score(y_t, y_m, zero_division=0)), 4),
        },
        "paired_fraud_detections": {
            "both_detect": both_detect,
            "rule_only": rule_only,
            "ml_only": ml_only,
            "neither_detects": neither,
        },
        "mcnemar_test": {
            "rule_only_correct": b,
            "ml_only_correct": c,
            "p_value": round(mcnemar_p, 6),
        },
        "paired_differences_ml_minus_rule": {
            "f1_diff_mean": round(float(np.mean(f1_diffs)), 4) if f1_diffs else None,
            "f1_diff_ci_95": [round(float(np.percentile(f1_diffs, 2.5)), 4), round(float(np.percentile(f1_diffs, 97.5)), 4)] if f1_diffs else None,
            "recall_diff_mean": round(float(np.mean(rec_diffs)), 4) if rec_diffs else None,
            "recall_diff_ci_95": [round(float(np.percentile(rec_diffs, 2.5)), 4), round(float(np.percentile(rec_diffs, 97.5)), 4)] if rec_diffs else None,
        },
    }


def generate_research_decision_report(
    dataset_version: str,
    dataset_checksum: str,
    experiment_id: str,
    algorithm: str,
    sufficiency: Dict[str, Any],
    confidence: Dict[str, Any],
    robustness: Dict[str, Any],
    operating_points: Dict[str, Any],
    workload: Optional[Dict[str, Any]],
    rule_vs_ml: Dict[str, Any],
    leakage_passed: bool,
) -> Dict[str, Any]:
    suff_status = sufficiency.get("status", "NO_DATA")
    conf_status = confidence.get("status", "NO_DATA")
    stab_score = robustness.get("stability_score")

    if suff_status == "NO_DATA":
        overall_status = "INSUFFICIENT_DATA"
    elif not leakage_passed or suff_status in {"DATA_QUALITY_ISSUES", "GROUP_LEAKAGE_RISK", "INSUFFICIENT_DATA", "INSUFFICIENT_LABELS", "INSUFFICIENT_POSITIVE_SAMPLES", "INSUFFICIENT_NEGATIVE_SAMPLES", "TEMPORAL_COVERAGE_INSUFFICIENT"}:
        overall_status = "NOT_READY"
    elif conf_status != "COMPUTED" or stab_score is None:
        overall_status = "NEEDS_MORE_VALIDATION"
    elif suff_status == "READY_FOR_ADVANCED_VALIDATION" and stab_score >= 75.0 and rule_vs_ml.get("status") == "COMPARED":
        overall_status = "READY_FOR_SHADOW_REVIEW"
    else:
        overall_status = "RESEARCH_ONLY"

    return {
        "report_version": "1.0.0",
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "dataset_version": dataset_version,
        "dataset_checksum": dataset_checksum,
        "experiment_id": experiment_id,
        "algorithm": algorithm,
        "overall_research_status": overall_status,
        "authorizes_shadow_mode": False,
        "live_ml_active": False,
        "dataset_sufficiency": sufficiency,
        "leakage_passed": leakage_passed,
        "statistical_confidence": confidence,
        "robustness": robustness,
        "operating_points": operating_points,
        "hypothetical_workload": workload,
        "rule_vs_ml_comparison": rule_vs_ml,
        "limitations": [
            "READY_FOR_SHADOW_REVIEW is an offline research recommendation only and never authorizes or enables live/shadow ML.",
            "All workload estimates are hypothetical research projections.",
        ],
    }
