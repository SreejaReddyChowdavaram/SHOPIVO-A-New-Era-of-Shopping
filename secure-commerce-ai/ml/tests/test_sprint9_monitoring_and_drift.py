"""
SHOPIVO Sprint 9 (ML Monitoring) — Statistical Drift, Data Quality & Observability Tests.
"""

import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path

import numpy as np
import pandas as pd

ML_ROOT = Path(__file__).resolve().parent.parent
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from run_sprint8_evaluation import build_simulated_benchmark_dataset
from src.monitoring.data_quality_monitor import monitor_data_quality
from src.monitoring.drift_detector import compute_js_divergence, compute_psi, detect_feature_drift
from src.monitoring.monitoring_runner import run_monitoring_cycle


def test_psi_ks_js_and_chi_square_drift_detection():
    ref = build_simulated_benchmark_dataset(n=100, seed=42)
    cur_same = ref.copy()

    # Identical distribution -> zero PSI & JSD, OK status
    res_ok = detect_feature_drift(ref, cur_same, min_sample_size=30)
    assert res_ok["status"] == "OK"
    assert res_ok["drifted_features"] == []

    # Shifted distribution -> DRIFT_DETECTED
    cur_shifted = cur_same.copy()
    cur_shifted["order_amount"] = cur_shifted["order_amount"] * 10.0 + 500.0
    cur_shifted["has_impossible_travel"] = True

    psi_val = compute_psi(ref["order_amount"].to_numpy(), cur_shifted["order_amount"].to_numpy())
    jsd_val = compute_js_divergence(ref["order_amount"].to_numpy(), cur_shifted["order_amount"].to_numpy())
    assert psi_val > 0.25
    assert jsd_val > 0.10

    res_drift = detect_feature_drift(ref, cur_shifted, min_sample_size=30)
    assert res_drift["status"] == "DRIFT_DETECTED"
    assert "order_amount" in res_drift["drifted_features"]

    # Small sample -> INSUFFICIENT_SAMPLE
    res_small = detect_feature_drift(ref.head(10), cur_shifted.head(10), min_sample_size=30)
    assert res_small["status"] == "INSUFFICIENT_SAMPLE"


def test_data_quality_monitoring_and_monitoring_cycle():
    ref = build_simulated_benchmark_dataset(n=80, seed=42)
    cur = build_simulated_benchmark_dataset(n=80, seed=99)
    # Inject stale timestamp, schema mismatch, negative range violation, and nulls
    old_ts = (datetime.now(timezone.utc) - timedelta(hours=100)).isoformat()
    cur["evaluated_at"] = old_ts
    cur.loc[0:20, "order_amount"] = np.nan
    cur.loc[21, "order_amount"] = -50.0

    dq = monitor_data_quality(
        cur,
        dataset_version="ds-mon-test",
        data_origin="SIMULATED",
        expected_schema_version="1.0.0",
        actual_schema_version="2.0.0",
        max_missing_pct=10.0,
        max_staleness_hours=48.0,
    )
    assert dq["status"] == "CRITICAL"
    assert dq["schema_compatible"] is False
    assert dq["range_violations"] >= 1
    assert dq["data_quality_score"] < 60.0

    # Monitoring cycle with insufficient predictions -> performance withheld
    cycle = run_monitoring_cycle(ref, cur, dataset_version="ds-mon-test", data_origin="SIMULATED")
    assert cycle["advisory_only"] is True
    assert cycle["not_active"] is True
    assert cycle["performance_report"]["eligible"] is False
    assert len(cycle["alerts"]) >= 1
