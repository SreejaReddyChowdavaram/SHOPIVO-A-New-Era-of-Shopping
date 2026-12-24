"""
SHOPIVO Sprint 9 — Advisory Label Quality & Maturity Analyzer.
Analyzes outcome distribution, label maturity (REVIEWED vs FINALIZED vs REOPENED),
evidence completeness, label conflicts, and coverage without altering outcomes.
"""

from typing import Any, Dict, List

import pandas as pd


def analyze_label_quality(df: pd.DataFrame) -> Dict[str, Any]:
    if df is None or len(df) == 0:
        return {
            "status": "NO_DATA",
            "advisory_only": True,
            "total_records": 0,
            "outcome_distribution": {},
            "maturity_distribution": {},
            "label_coverage_pct": 0.0,
            "evidence_completeness_pct": 0.0,
            "reopened_rate_pct": 0.0,
            "label_conflicts": 0,
            "advisory_warnings": ["Dataset is empty (0 rows)."],
        }

    n = len(df)
    warnings: List[str] = []

    outcomes = (
        df["adjudication_outcome"].fillna("UNVERIFIED").astype(str).value_counts().to_dict()
        if "adjudication_outcome" in df.columns
        else {"UNVERIFIED": n}
    )
    maturities = (
        df["label_maturity"].fillna("NOT_REVIEWED").astype(str).value_counts().to_dict()
        if "label_maturity" in df.columns
        else {"NOT_REVIEWED": n}
    )

    reviewed_n = int(maturities.get("REVIEWED", 0))
    finalized_n = int(maturities.get("FINALIZED", 0))
    reopened_n = int(maturities.get("REOPENED", 0))
    adjudicated_n = n - int(outcomes.get("UNVERIFIED", 0))

    label_coverage_pct = round(adjudicated_n / n * 100.0, 2) if n > 0 else 0.0
    reopened_rate_pct = round(reopened_n / max(1, reviewed_n + finalized_n + reopened_n) * 100.0, 2)

    evidence_complete = 0
    if "evidence_reference" in df.columns and adjudicated_n > 0:
        adj_mask = df["adjudication_outcome"].fillna("UNVERIFIED") != "UNVERIFIED"
        ev_series = df.loc[adj_mask, "evidence_reference"].fillna("").astype(str).str.strip()
        evidence_complete = int((ev_series != "").sum())
    evidence_completeness_pct = round(evidence_complete / adjudicated_n * 100.0, 2) if adjudicated_n > 0 else 0.0

    # Detect label conflicts (e.g. CONFIRMED_FRAUD with is_fraud_label == 0)
    conflicts = 0
    if "adjudication_outcome" in df.columns and "is_fraud_label" in df.columns:
        c1 = ((df["adjudication_outcome"] == "CONFIRMED_FRAUD") & (df["is_fraud_label"] != 1)).sum()
        c2 = (df["adjudication_outcome"].isin(["LEGITIMATE_TRANSACTION", "FALSE_POSITIVE_ALERT"]) & (df["is_fraud_label"] != 0)).sum()
        conflicts = int(c1 + c2)
        if conflicts > 0:
            warnings.append(f"Detected {conflicts} outcome-vs-label conflicts requiring manual review.")

    if label_coverage_pct < 50.0:
        warnings.append(f"Low label coverage ({label_coverage_pct}% < 50%).")
    if adjudicated_n > 0 and evidence_completeness_pct < 80.0:
        warnings.append(f"Evidence completeness is {evidence_completeness_pct}% (< 80%).")
    if reopened_n > 0:
        warnings.append(f"{reopened_n} records have REOPENED maturity.")

    return {
        "status": "ANALYZED",
        "advisory_only": True,
        "total_records": n,
        "adjudicated_records": adjudicated_n,
        "outcome_distribution": outcomes,
        "maturity_distribution": maturities,
        "reviewed_count": reviewed_n,
        "finalized_count": finalized_n,
        "reopened_count": reopened_n,
        "label_coverage_pct": label_coverage_pct,
        "evidence_completeness_pct": evidence_completeness_pct,
        "reopened_rate_pct": reopened_rate_pct,
        "label_conflicts": conflicts,
        "advisory_warnings": warnings,
    }
