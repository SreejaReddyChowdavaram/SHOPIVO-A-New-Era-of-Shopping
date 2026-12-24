"""
SHOPIVO Sprint 9 — End-to-End Advisory ML Monitoring Runner.
Combines Data Quality, Feature & Population Drift, Conditional Model Performance
(only when sufficient adjudicated labels exist), and Advisory Alert Generation.
"""

import time
import uuid
from datetime import datetime, timezone
from typing import Any, Dict, List, Optional

import numpy as np
import pandas as pd

from src.data.feature_manifest import SCHEMA_VERSION
from src.monitoring.data_quality_monitor import monitor_data_quality
from src.monitoring.drift_detector import detect_feature_drift
from src.shadow_eval.calibration_analyzer import analyze_calibration
from src.shadow_eval.metrics_calculator import compute_classification_metrics


def run_monitoring_cycle(
    ref_df: pd.DataFrame,
    cur_df: pd.DataFrame,
    dataset_version: str = "ds-v1",
    data_origin: str = "REAL_PERSISTED",
    model_id: Optional[str] = None,
    model_version: Optional[str] = None,
    config: Optional[Dict[str, Any]] = None,
) -> Dict[str, Any]:
    t0 = time.perf_counter()
    cfg = config or {}
    psi_warn = float(cfg.get("psi_warning_threshold", 0.10))
    psi_crit = float(cfg.get("psi_critical_threshold", 0.25))
    ks_alpha = float(cfg.get("ks_alpha", 0.05))
    js_warn = float(cfg.get("js_warning_threshold", 0.10))
    max_missing = float(cfg.get("max_missing_pct", 10.0))
    max_stale = float(cfg.get("max_staleness_hours", 48.0))
    min_n = int(cfg.get("min_sample_size", 30))

    run_id = f"mon_{uuid.uuid4().hex[:12]}"
    dq = monitor_data_quality(
        cur_df,
        dataset_version=dataset_version,
        data_origin=data_origin,
        max_missing_pct=max_missing,
        max_staleness_hours=max_stale,
    )
    drift = detect_feature_drift(
        ref_df,
        cur_df,
        psi_warning_threshold=psi_warn,
        psi_critical_threshold=psi_crit,
        ks_alpha=ks_alpha,
        js_warning_threshold=js_warn,
        min_sample_size=min_n,
    )

    # Conditional model performance monitoring (strictly when adjudicated labels & predictions exist)
    perf: Dict[str, Any] = {
        "status": "INSUFFICIENT_LABELS",
        "eligible": False,
        "reason": "Adjudicated ground-truth labels and/or model probabilities unavailable.",
    }
    if cur_df is not None and len(cur_df) > 0 and "is_fraud_label" in cur_df.columns and "ml_probability" in cur_df.columns:
        labeled = cur_df[cur_df["is_fraud_label"].isin([0, 1]) & cur_df["ml_probability"].notna()]
        fraud_n = int((labeled["is_fraud_label"] == 1).sum()) if len(labeled) > 0 else 0
        legit_n = int((labeled["is_fraud_label"] == 0).sum()) if len(labeled) > 0 else 0
        if len(labeled) >= min_n and fraud_n >= 5 and legit_n >= 5:
            y_true = labeled["is_fraud_label"].to_numpy(dtype=int)
            y_prob = labeled["ml_probability"].to_numpy(dtype=float)
            y_pred = (y_prob >= float(cfg.get("ml_threshold", 0.50))).astype(int)
            perf = {
                "status": "MONITORED",
                "eligible": True,
                "sample_size": int(len(labeled)),
                "fraud_count": fraud_n,
                "legitimate_count": legit_n,
                "metrics": compute_classification_metrics(y_true, y_pred, y_prob=y_prob),
                "calibration": analyze_calibration(y_true, y_prob),
            }
        else:
            perf["sample_size"] = int(len(labeled))
            perf["fraud_count"] = fraud_n
            perf["legitimate_count"] = legit_n

    # Generate advisory monitoring alerts (never mutates live commerce or model status)
    alerts: List[Dict[str, Any]] = []
    if dq["status"] in ("WARNING", "CRITICAL", "NO_DATA"):
        alerts.append({
            "category": "DATA_QUALITY" if dq["schema_compatible"] else "SCHEMA_MISMATCH",
            "severity": "CRITICAL" if dq["status"] == "CRITICAL" else "WARNING",
            "title": f"Data quality status: {dq['status']} (score={dq['data_quality_score']})",
            "message": "; ".join(dq.get("criticals", []) + dq.get("warnings", [])) or "Dataset empty or degraded.",
            "dedup_key": f"DQ:{dataset_version}:{dq['status']}",
        })
    if drift["status"] in ("WARNING", "DRIFT_DETECTED"):
        alerts.append({
            "category": "FEATURE_DRIFT",
            "severity": "CRITICAL" if drift["status"] == "DRIFT_DETECTED" else "WARNING",
            "title": f"Feature drift {drift['status']}: {len(drift['drifted_features'])} drifted, {len(drift['warning_features'])} warning",
            "message": f"Drifted={drift['drifted_features']}, Warning={drift['warning_features']}",
            "dedup_key": f"DRIFT:{dataset_version}:{','.join(sorted(drift['drifted_features'] + drift['warning_features']))}",
        })

    duration_ms = round((time.perf_counter() - t0) * 1000.0, 2)
    return {
        "run_id": run_id,
        "created_at": datetime.now(timezone.utc).isoformat(),
        "advisory_only": True,
        "not_active": True,
        "feature_schema_version": SCHEMA_VERSION,
        "dataset_version": dataset_version,
        "dataset_checksum": dq.get("dataset_checksum"),
        "data_origin": data_origin,
        "model_id": model_id,
        "model_version": model_version,
        "data_quality": dq,
        "drift_report": drift,
        "performance_report": perf,
        "alerts": alerts,
        "execution_duration_ms": duration_ms,
    }
