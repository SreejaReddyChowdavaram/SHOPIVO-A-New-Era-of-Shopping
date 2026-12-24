"""
SHOPIVO Sprint 10 — Dataset Growth & Milestone Tracker (Python).
Reuses evaluate_dataset_eligibility and analyze_label_quality.
Tracks 4 research milestones independently without hiding missing class requirements.
"""

from typing import Any, Dict, List

import pandas as pd

from src.research.dataset_eligibility import evaluate_dataset_eligibility
from src.research.label_quality import analyze_label_quality

MILESTONE_TARGETS = [
    ("Milestone 1 — Collection Baseline", 30, 5, 5, 50.0, 0.0),
    ("Milestone 2 — Improved Dataset", 100, 10, 10, 60.0, 70.0),
    ("Milestone 3 — Research Dataset", 300, 25, 25, 70.0, 80.0),
    ("Milestone 4 — Generalization Evaluation", 500, 40, 40, 75.0, 85.0),
]


def compute_dataset_milestones(
    df: pd.DataFrame,
    dataset_version: str = "ds-v1",
    data_origin: str = "REAL",
) -> Dict[str, Any]:
    elig = evaluate_dataset_eligibility(df, dataset_version=dataset_version, data_origin=data_origin)
    lq = analyze_label_quality(df)
    stats = elig.get("stats", {})

    cur_recs = int(stats.get("eligible_rows", 0))
    cur_fraud = int(stats.get("fraud_count", 0))
    cur_legit = int(stats.get("legitimate_count", 0))
    cur_cov = float(stats.get("label_coverage_pct", 0.0))
    cur_ev = float(lq.get("evidence_completeness_pct", 0.0))

    is_real = elig.get("data_origin") in ("REAL", "REAL_PERSISTED")
    rows: List[Dict[str, Any]] = []
    for name, t_rec, t_fraud, t_legit, t_cov, t_ev in MILESTONE_TARGETS:
        met = (
            is_real
            and cur_recs >= t_rec
            and cur_fraud >= t_fraud
            and cur_legit >= t_legit
            and cur_cov >= t_cov
            and cur_ev >= t_ev
        )
        rows.append({
            "name": name,
            "met": met,
            "target_records": t_rec,
            "current_records": cur_recs,
            "remaining_records": max(0, t_rec - cur_recs),
            "records_progress_pct": min(100.0, round(cur_recs / t_rec * 100.0, 2)),
            "target_fraud_labels": t_fraud,
            "current_fraud_labels": cur_fraud,
            "fraud_progress_pct": min(100.0, round(cur_fraud / t_fraud * 100.0, 2)),
            "target_legitimate_labels": t_legit,
            "current_legitimate_labels": cur_legit,
            "legitimate_progress_pct": min(100.0, round(cur_legit / t_legit * 100.0, 2)),
            "target_label_coverage_pct": t_cov,
            "current_label_coverage_pct": cur_cov,
            "target_evidence_completeness_pct": t_ev,
            "current_evidence_completeness_pct": cur_ev,
        })

    return {
        "advisory_only": True,
        "tracking_targets_only": True,
        "not_deployment_permission": True,
        "data_origin": elig.get("data_origin"),
        "eligibility_status": elig.get("eligibility_status"),
        "milestones": rows,
    }
