"""
SHOPIVO Sprint 13 — Synthetic Unit Tests for Experiment Orchestration, Reproducibility,
Failure/Retry Handling, Artifact Registry, Comparison & Safe Evidence Bundles.
"""

import time
import zipfile

import pytest

from src.orchestration.experiment_orchestrator import (
    BoundedBatchOrchestrator,
    ExperimentConfig,
    ReproducibilityTracker,
    ResearchArtifactRegistry,
    build_research_evidence_bundle,
    compare_experiments_structured,
    safe_export_bundle_zip,
)
from datetime import datetime, timezone


def test_experiment_config_deterministic_checksum_and_validation():
    c1 = ExperimentConfig("Syn Exp", "Ablation", "ds-syn-1", "random_forest", ["velocity", "core_transaction"], {"n_estimators": 50}, dataset_readiness_status="READY", leakage_passed=True)
    c2 = ExperimentConfig("Syn Exp", "Ablation", "ds-syn-1", "random_forest", ["core_transaction", "velocity"], {"n_estimators": 50}, dataset_readiness_status="READY", leakage_passed=True)
    assert c1.checksum() == c2.checksum()
    assert c1.validate()["valid"] is True

    bad_algo = ExperimentConfig("Bad", "Obj", "ds-syn-1", "unsupported_net", dataset_readiness_status="READY", leakage_passed=True)
    assert bad_algo.validate()["valid"] is False

    bad_leak = ExperimentConfig("Bad", "Obj", "ds-syn-1", "random_forest", dataset_readiness_status="READY", leakage_passed=False)
    assert bad_leak.validate()["valid"] is False


def test_batch_orchestration_idempotency_cancellation_timeout_and_retry():
    orch = BoundedBatchOrchestrator(max_concurrency=2, max_retries=2, timeout_sec=0.3)

    cfg_ok = ExperimentConfig("OK", "Obj", "ds-syn-1", "random_forest", dataset_readiness_status="READY", leakage_passed=True)
    cfg_invalid = ExperimentConfig("Bad", "Obj", "ds-syn-1", "bad_algo", dataset_readiness_status="READY", leakage_passed=True)

    b1 = orch.submit_batch("Batch 1", [cfg_ok, cfg_invalid], lambda c: {"f1": 0.85}, idempotency_key="idem-1")
    b2 = orch.submit_batch("Batch 1", [cfg_ok, cfg_invalid], lambda c: {"f1": 0.85}, idempotency_key="idem-1")
    assert b1["batch_id"] == b2["batch_id"]
    assert b1["completed_runs"] == 1
    assert b1["failed_runs"] == 1

    # Validation failure cannot be retried
    invalid_run = [r for r in b1["runs"] if r["status"] == "VALIDATION_FAILED"][0]
    with pytest.raises(ValueError, match="not eligible"):
        orch.retry_run(invalid_run["run_id"], lambda c: {"f1": 0.9})

    # Timeout failure IS retryable
    def slow_then_fast(c):
        time.sleep(0.5)
        return {"f1": 0.8}

    b_timeout = orch.submit_batch("Timeout Batch", [cfg_ok], slow_then_fast)
    t_run = b_timeout["runs"][0]
    assert t_run["status"] == "FAILED"
    assert t_run["failure_category"] == "TIMEOUT"

    retried = orch.retry_run(t_run["run_id"], lambda c: {"f1": 0.82})
    assert retried["status"] == "COMPLETED"
    assert retried["previous_run_id"] == t_run["run_id"]
    assert retried["retry_count"] == 1


def test_reproducibility_artifact_registry_comparison_and_safe_zip_export(tmp_path):
    cfg = ExperimentConfig("Rep", "Obj", "ds-syn-1", "logistic_regression", dataset_readiness_status="READY", leakage_passed=True)
    reg = ResearchArtifactRegistry(str(tmp_path / "artifacts"))

    art = reg.register_json_artifact("RUN-001", "metrics_report", {
        "f1": 0.84,
        "customer_email": "secret@example.com",
        "password": "leaked",
    })
    assert reg.verify_integrity(art["artifact_id"])["verified"] is True

    # Immutability check
    with pytest.raises(FileExistsError):
        reg.register_json_artifact("RUN-001", "metrics_report", {"f1": 0.99})

    now = datetime.now(timezone.utc)
    rep = ReproducibilityTracker.capture("RUN-001", cfg, "ds_chk", "fm_chk", now, now, art["sha256_checksum"], artifact_verified=True)
    assert rep["reproducibility_status"] == "ARTIFACT_VERIFIED"

    cmp = compare_experiments_structured([
        {"run_id": "RUN-001", "dataset_version": "ds-1", "algorithm": "logistic_regression", "metrics": {"f1": 0.80}},
        {"run_id": "RUN-002", "dataset_version": "ds-2", "algorithm": "random_forest", "metrics": {"f1": 0.85}},
    ])
    assert cmp["dataset_comparable"] is False
    assert cmp["comparisons"][1]["f1_delta_vs_baseline"] == 0.05

    bundle = build_research_evidence_bundle("ds-1", "ds_chk", {"version": "2.0.0"}, [{"run_id": "RUN-001"}], None)
    assert bundle["completeness_status"] == "INCOMPLETE_EVIDENCE"
    assert "research_decision_report" in bundle["missing_evidence"]

    exported = safe_export_bundle_zip(bundle, str(tmp_path / "exports"), "bundle-syn-1")
    with zipfile.ZipFile(exported["export_path"], "r") as zf:
        names = zf.namelist()
        assert "evidence_bundle.json" in names
        content = zf.read("evidence_bundle.json").decode("utf-8")
        assert "secret@example.com" not in content

    with pytest.raises(ValueError, match="Unsafe export filename"):
        safe_export_bundle_zip(bundle, str(tmp_path / "exports"), "../evil")
