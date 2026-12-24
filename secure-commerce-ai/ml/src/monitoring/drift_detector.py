"""
SHOPIVO Sprint 9 — Statistical Feature & Population Drift Detector.
Implements PSI, Kolmogorov-Smirnov (2-sample), Jensen-Shannon divergence,
and Chi-square tests with configurable thresholds, Bonferroni multiple-testing
awareness, and small-sample warnings.
"""

from typing import Any, Dict, List, Optional

import numpy as np
import pandas as pd
from scipy.spatial.distance import jensenshannon
from scipy.stats import chisquare, ks_2samp

from src.data.feature_manifest import ALLOWED_FEATURES


def compute_psi(ref: np.ndarray, cur: np.ndarray, bins: int = 10, eps: float = 1e-6) -> float:
    if len(ref) == 0 or len(cur) == 0:
        return 0.0
    quantiles = np.linspace(0, 100, bins + 1)
    edges = np.unique(np.percentile(ref, quantiles))
    if len(edges) < 2:
        return 0.0
    edges[0] = -np.inf
    edges[-1] = np.inf
    ref_counts, _ = np.histogram(ref, bins=edges)
    cur_counts, _ = np.histogram(cur, bins=edges)
    ref_pct = np.clip(ref_counts / max(1, len(ref)), eps, 1.0)
    cur_pct = np.clip(cur_counts / max(1, len(cur)), eps, 1.0)
    psi = float(np.sum((cur_pct - ref_pct) * np.log(cur_pct / ref_pct)))
    return round(max(0.0, psi), 6)


def compute_js_divergence(ref: np.ndarray, cur: np.ndarray, bins: int = 10, eps: float = 1e-6) -> float:
    if len(ref) == 0 or len(cur) == 0:
        return 0.0
    combined = np.concatenate([ref, cur])
    edges = np.unique(np.percentile(combined, np.linspace(0, 100, bins + 1)))
    if len(edges) < 2:
        return 0.0
    ref_counts, _ = np.histogram(ref, bins=edges)
    cur_counts, _ = np.histogram(cur, bins=edges)
    p = np.clip(ref_counts / max(1, ref_counts.sum()), eps, 1.0)
    q = np.clip(cur_counts / max(1, cur_counts.sum()), eps, 1.0)
    p = p / p.sum()
    q = q / q.sum()
    return round(float(jensenshannon(p, q)), 6)


def detect_feature_drift(
    ref_df: pd.DataFrame,
    cur_df: pd.DataFrame,
    psi_warning_threshold: float = 0.10,
    psi_critical_threshold: float = 0.25,
    ks_alpha: float = 0.05,
    js_warning_threshold: float = 0.10,
    min_sample_size: int = 30,
    features: Optional[List[str]] = None,
) -> Dict[str, Any]:
    ref_n = len(ref_df) if ref_df is not None else 0
    cur_n = len(cur_df) if cur_df is not None else 0
    if ref_n == 0 or cur_n == 0:
        return {
            "status": "NO_DATA",
            "reference_sample_size": ref_n,
            "current_sample_size": cur_n,
            "features": [],
            "drifted_features": [],
            "warning_features": [],
            "note": "Reference or current dataset is empty.",
        }

    small_sample = ref_n < min_sample_size or cur_n < min_sample_size
    allowed = [str(f["name"]) for f in ALLOWED_FEATURES]
    target_features = [f for f in (features or allowed) if f in ref_df.columns and f in cur_df.columns]
    bonferroni_alpha = round(ks_alpha / max(1, len(target_features)), 6)

    feature_reports: List[Dict[str, Any]] = []
    drifted: List[str] = []
    warned: List[str] = []

    for col in target_features:
        if col == "has_impossible_travel":
            r_vals = ref_df[col].dropna().astype(str).value_counts()
            c_vals = cur_df[col].dropna().astype(str).value_counts()
            cats = sorted(set(r_vals.index).union(set(c_vals.index)))
            r_arr = np.array([r_vals.get(k, 0) for k in cats], dtype=float)
            c_arr = np.array([c_vals.get(k, 0) for k in cats], dtype=float)
            expected = np.clip((r_arr / max(1.0, r_arr.sum())) * max(1.0, c_arr.sum()), 1e-6, None)
            if len(cats) >= 2 and c_arr.sum() > 0:
                chi2_stat, p_val = chisquare(f_obs=c_arr, f_exp=expected)
                chi2_stat = round(float(chi2_stat), 6)
                p_val = round(float(p_val), 6)
            else:
                chi2_stat, p_val = 0.0, 1.0

            status = "INSUFFICIENT_SAMPLE" if small_sample else ("DRIFT_DETECTED" if p_val < bonferroni_alpha else ("WARNING" if p_val < ks_alpha else "OK"))
            if status == "DRIFT_DETECTED":
                drifted.append(col)
            elif status == "WARNING":
                warned.append(col)

            feature_reports.append({
                "feature": col,
                "method": "CHI_SQUARE",
                "drift_score": chi2_stat,
                "p_value": p_val,
                "threshold": bonferroni_alpha,
                "status": status,
                "reference_sample_size": int(r_arr.sum()),
                "current_sample_size": int(c_arr.sum()),
                "reference_summary": {k: int(r_vals.get(k, 0)) for k in cats},
                "current_summary": {k: int(c_vals.get(k, 0)) for k in cats},
                "explanation": f"Chi-square test (p={p_val}, Bonferroni alpha={bonferroni_alpha}).",
            })
            continue

        r_num = pd.to_numeric(ref_df[col], errors="coerce").dropna().to_numpy(dtype=float)
        c_num = pd.to_numeric(cur_df[col], errors="coerce").dropna().to_numpy(dtype=float)
        if len(r_num) == 0 or len(c_num) == 0:
            feature_reports.append({
                "feature": col,
                "method": "PSI_KS_JS",
                "drift_score": None,
                "p_value": None,
                "threshold": psi_critical_threshold,
                "status": "INSUFFICIENT_SAMPLE",
                "reference_sample_size": int(len(r_num)),
                "current_sample_size": int(len(c_num)),
                "explanation": "Missing numeric values in reference or current window.",
            })
            continue

        psi = compute_psi(r_num, c_num)
        jsd = compute_js_divergence(r_num, c_num)
        ks_stat, ks_p = ks_2samp(r_num, c_num)
        ks_stat = round(float(ks_stat), 6)
        ks_p = round(float(ks_p), 6)

        if small_sample or len(r_num) < min_sample_size or len(c_num) < min_sample_size:
            status = "INSUFFICIENT_SAMPLE"
        elif psi >= psi_critical_threshold or (ks_p < bonferroni_alpha and jsd >= js_warning_threshold):
            status = "DRIFT_DETECTED"
            drifted.append(col)
        elif psi >= psi_warning_threshold or jsd >= js_warning_threshold or ks_p < ks_alpha:
            status = "WARNING"
            warned.append(col)
        else:
            status = "OK"

        feature_reports.append({
            "feature": col,
            "method": "PSI_KS_JS",
            "drift_score": psi,
            "psi": psi,
            "ks_statistic": ks_stat,
            "ks_p_value": ks_p,
            "js_divergence": jsd,
            "threshold": psi_critical_threshold,
            "warning_threshold": psi_warning_threshold,
            "bonferroni_alpha": bonferroni_alpha,
            "status": status,
            "reference_sample_size": int(len(r_num)),
            "current_sample_size": int(len(c_num)),
            "reference_summary": {"mean": round(float(np.mean(r_num)), 4), "std": round(float(np.std(r_num)), 4)},
            "current_summary": {"mean": round(float(np.mean(c_num)), 4), "std": round(float(np.std(c_num)), 4)},
            "explanation": f"PSI={psi} (warn>={psi_warning_threshold}, crit>={psi_critical_threshold}; configurable), KS p={ks_p}, JSD={jsd}.",
        })

    overall = (
        "INSUFFICIENT_SAMPLE" if small_sample
        else ("DRIFT_DETECTED" if drifted else ("WARNING" if warned else "OK"))
    )

    return {
        "status": overall,
        "reference_sample_size": ref_n,
        "current_sample_size": cur_n,
        "min_sample_size": min_sample_size,
        "bonferroni_alpha": bonferroni_alpha,
        "configurable_thresholds": {
            "psi_warning_threshold": psi_warning_threshold,
            "psi_critical_threshold": psi_critical_threshold,
            "ks_alpha": ks_alpha,
            "js_warning_threshold": js_warning_threshold,
        },
        "drifted_features": drifted,
        "warning_features": warned,
        "features": feature_reports,
        "note": "PSI thresholds are configurable operational conventions, not universal scientific laws.",
    }
