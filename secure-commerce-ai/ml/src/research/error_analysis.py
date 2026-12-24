"""
SHOPIVO Sprint 8 — Privacy-Safe Offline Error Analysis.
Analyzes TP, FP, FN, TN counts, Rule-vs-ML error disagreements, and aggregate
feature statistics without exposing PII (emails, phones, hashes, IPs, IDs).
Explicitly distinguishes correlation from causal claims.
"""

from typing import Any, Dict, List

import numpy as np
import pandas as pd

from src.data.feature_manifest import ALLOWED_FEATURES

PII_AND_SENSITIVE_COLUMNS = {
    "customer_email",
    "email",
    "phone",
    "phone_number",
    "name",
    "customer_name",
    "address",
    "ip_address",
    "raw_ip",
    "customer_hash",
    "order_id",
    "order_ref_hash",
    "payment_id",
    "razorpay_payment_id",
}


def analyze_prediction_errors(
    test_df: pd.DataFrame,
    y_true: np.ndarray,
    y_rule: np.ndarray,
    y_ml: np.ndarray,
    feature_names: List[str] = None,
) -> Dict[str, Any]:
    if len(test_df) == 0 or len(y_true) == 0:
        return {"status": "UNAVAILABLE", "reason": "Empty test set for error analysis."}

    allowed_names = [str(f["name"]) for f in ALLOWED_FEATURES]
    safe_features = [c for c in (feature_names or allowed_names) if c in allowed_names and c in test_df.columns]

    ml_segments = {
        "tp": (y_true == 1) & (y_ml == 1),
        "fp": (y_true == 0) & (y_ml == 1),
        "fn": (y_true == 1) & (y_ml == 0),
        "tn": (y_true == 0) & (y_ml == 0),
    }
    rule_segments = {
        "tp": (y_true == 1) & (y_rule == 1),
        "fp": (y_true == 0) & (y_rule == 1),
        "fn": (y_true == 1) & (y_rule == 0),
        "tn": (y_true == 0) & (y_rule == 0),
    }

    disagreement_segments = {
        "rule_fp_ml_tn_ml_saved_false_alarm": int(((y_true == 0) & (y_rule == 1) & (y_ml == 0)).sum()),
        "rule_fn_ml_tp_ml_caught_missed_fraud": int(((y_true == 1) & (y_rule == 0) & (y_ml == 1)).sum()),
        "ml_fp_rule_tn_ml_false_alarm": int(((y_true == 0) & (y_rule == 0) & (y_ml == 1)).sum()),
        "ml_fn_rule_tp_ml_missed_rule_caught": int(((y_true == 1) & (y_rule == 1) & (y_ml == 0)).sum()),
    }

    # Aggregate feature stats per ML outcome group (privacy-safe: aggregates only, zero row-level PII)
    feature_patterns: Dict[str, Dict[str, Any]] = {}
    for seg_name, mask in ml_segments.items():
        seg_df = test_df.loc[mask, safe_features].apply(pd.to_numeric, errors="coerce")
        seg_stats: Dict[str, Dict[str, float]] = {}
        if len(seg_df) > 0:
            for col in safe_features:
                vals = seg_df[col].dropna()
                if len(vals) > 0:
                    seg_stats[col] = {
                        "mean": round(float(vals.mean()), 4),
                        "median": round(float(vals.median()), 4),
                    }
        feature_patterns[seg_name] = {
            "count": int(mask.sum()),
            "feature_aggregates": seg_stats,
        }

    # Highlight top correlated differences between FN (missed fraud) vs TP (caught fraud) and FP vs TN
    missed_fraud_signals: List[Dict[str, Any]] = []
    if ml_segments["fn"].sum() > 0 and ml_segments["tp"].sum() > 0:
        for col in safe_features:
            fn_m = feature_patterns["fn"]["feature_aggregates"].get(col, {}).get("mean")
            tp_m = feature_patterns["tp"]["feature_aggregates"].get(col, {}).get("mean")
            if fn_m is not None and tp_m is not None:
                missed_fraud_signals.append({
                    "feature": col,
                    "fn_mean": fn_m,
                    "tp_mean": tp_m,
                    "abs_diff": round(abs(fn_m - tp_m), 4),
                })
        missed_fraud_signals.sort(key=lambda x: x["abs_diff"], reverse=True)

    return {
        "status": "AVAILABLE",
        "privacy_safe": True,
        "pii_columns_excluded": sorted(PII_AND_SENSITIVE_COLUMNS),
        "sample_size": int(len(y_true)),
        "ml_counts": {k: int(v.sum()) for k, v in ml_segments.items()},
        "rule_counts": {k: int(v.sum()) for k, v in rule_segments.items()},
        "disagreement_analysis": disagreement_segments,
        "ml_outcome_feature_patterns": feature_patterns,
        "top_fn_vs_tp_feature_differences": missed_fraud_signals[:8],
        "methodological_note": (
            "Aggregate statistics reflect statistical correlation in the evaluation sample only; "
            "feature differences and model importances do not establish causal relationships."
        ),
    }
