"""
SHOPIVO Sprint 13 — Offline Experiment Orchestration, Reproducibility Tracking,
Immutable Artifact Registry, Experiment Comparison & PII-Safe Evidence Bundles.
"""

from __future__ import annotations

import hashlib
import json
import os
import platform
import re
import sys
import time
import uuid
import zipfile
from concurrent.futures import ThreadPoolExecutor, TimeoutError as FuturesTimeoutError
from dataclasses import asdict, dataclass, field
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional

import numpy as np
import pandas as pd
import sklearn


MAX_BATCH_SIZE = 10
MAX_CONCURRENCY = 2
MAX_RETRIES = 3
MAX_EXPORT_BYTES = 10 * 1024 * 1024  # 10 MB bounded archive limit
SAFE_ID_RE = re.compile(r"^[A-Za-z0-9._-]{3,64}$")

ALLOWED_ALGORITHMS = frozenset({
    "logistic_regression",
    "decision_tree",
    "random_forest",
    "extra_trees",
    "gradient_boosting",
    "hist_gradient_boosting",
    "lightgbm",
    "isolation_forest",
})

ALLOWED_EVALUATION_STRATEGIES = frozenset({
    "stratified",
    "chronological",
    "group",
    "group_chronological",
})

NON_RETRYABLE_CATEGORIES = frozenset({
    "VALIDATION_FAILED",
    "UNSUPPORTED_ALGORITHM",
    "PERMANENT_DATASET_FAILURE",
})

PII_OR_SECRET_KEYS = frozenset({
    "customer_email",
    "email",
    "phone",
    "customer_phone",
    "shipping_line1",
    "password",
    "password_hash",
    "jwt_token",
    "secret_key",
    "api_token",
    "payment_token",
    "card_number",
})


def canonical_json(obj: Any) -> str:
    return json.dumps(obj, sort_keys=True, separators=(",", ":"), default=str)


def sha256_text(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(8192), b""):
            h.update(chunk)
    return h.hexdigest()


@dataclass
class ExperimentConfig:
    experiment_name: str
    research_objective: str
    dataset_version: str
    algorithm: str
    feature_groups: List[str] = field(default_factory=lambda: ["core_transaction"])
    hyperparameters: Dict[str, Any] = field(default_factory=dict)
    evaluation_strategy: str = "group_chronological"
    random_seed: int = 42
    dataset_readiness_status: str = "NOT_READY"
    leakage_passed: bool = False
    config_version: str = "1.0.0"

    def to_canonical_dict(self) -> Dict[str, Any]:
        d = asdict(self)
        d["feature_groups"] = sorted(self.feature_groups)
        return d

    def checksum(self) -> str:
        return sha256_text(canonical_json(self.to_canonical_dict()))

    def validate(self) -> Dict[str, Any]:
        errors: List[str] = []
        if not self.experiment_name or len(self.experiment_name) > 120:
            errors.append("experiment_name must be 1..120 characters.")
        if not SAFE_ID_RE.match(self.dataset_version):
            errors.append("dataset_version must match ^[A-Za-z0-9._-]{3,64}$.")
        if self.algorithm not in ALLOWED_ALGORITHMS:
            errors.append(f"Unsupported algorithm: {self.algorithm}")
        if self.evaluation_strategy not in ALLOWED_EVALUATION_STRATEGIES:
            errors.append(f"Unsupported evaluation_strategy: {self.evaluation_strategy}")
        if not self.leakage_passed:
            errors.append("Leakage check must pass before experiment execution.")
        if self.dataset_readiness_status not in {"READY", "READY_FOR_RESEARCH", "READY_FOR_ADVANCED_VALIDATION"}:
            errors.append(f"Dataset readiness '{self.dataset_readiness_status}' is not ready for execution.")
        if "n_estimators" in self.hyperparameters:
            ne = int(self.hyperparameters["n_estimators"])
            if ne < 1 or ne > 500:
                errors.append("hyperparameters.n_estimators must be in [1, 500].")
        if "max_depth" in self.hyperparameters and self.hyperparameters["max_depth"] is not None:
            md = int(self.hyperparameters["max_depth"])
            if md < 1 or md > 32:
                errors.append("hyperparameters.max_depth must be in [1, 32].")

        return {
            "valid": len(errors) == 0,
            "errors": errors,
            "config_checksum": self.checksum(),
        }


class ReproducibilityTracker:
    """Captures evidence-based reproducibility metadata for an experiment run."""

    @staticmethod
    def capture(
        run_id: str,
        config: ExperimentConfig,
        dataset_checksum: str,
        feature_manifest_checksum: str,
        started_at: datetime,
        ended_at: datetime,
        artifact_checksum: Optional[str] = None,
        artifact_verified: bool = False,
        prior_matching_checksum: Optional[str] = None,
    ) -> Dict[str, Any]:
        if prior_matching_checksum and artifact_checksum and prior_matching_checksum == artifact_checksum:
            status = "REPRODUCTION_VERIFIED"
        elif artifact_verified and artifact_checksum:
            status = "ARTIFACT_VERIFIED"
        elif dataset_checksum and feature_manifest_checksum:
            status = "DATA_REPRODUCIBLE"
        elif sys.version:
            status = "ENVIRONMENT_REPRODUCIBLE"
        else:
            status = "REPRODUCTION_NOT_VERIFIED"

        return {
            "run_id": run_id,
            "reproducibility_status": status,
            "config_checksum": config.checksum(),
            "dataset_version": config.dataset_version,
            "dataset_checksum": dataset_checksum,
            "feature_manifest_checksum": feature_manifest_checksum,
            "algorithm": config.algorithm,
            "hyperparameters": config.hyperparameters,
            "random_seed": config.random_seed,
            "split_methodology": config.evaluation_strategy,
            "artifact_checksum": artifact_checksum,
            "python_version": sys.version.split()[0],
            "package_versions": {
                "scikit_learn": sklearn.__version__,
                "numpy": np.__version__,
                "pandas": pd.__version__,
            },
            "operating_environment": platform.platform(),
            "started_at": started_at.isoformat(),
            "ended_at": ended_at.isoformat(),
            "limitations": [
                "A fixed random seed alone does not guarantee cross-hardware floating-point bit-identity."
            ],
        }


class ResearchArtifactRegistry:
    """Immutable, path-safe, PII-free research artifact registry with SHA-256 verification."""

    def __init__(self, root_dir: str) -> None:
        self.root = Path(root_dir).resolve()
        self.root.mkdir(parents=True, exist_ok=True)
        self._records: Dict[str, Dict[str, Any]] = {}

    def register_json_artifact(
        self,
        run_id: str,
        artifact_type: str,
        payload: Dict[str, Any],
        max_bytes: int = MAX_EXPORT_BYTES,
    ) -> Dict[str, Any]:
        if not SAFE_ID_RE.match(run_id) or not SAFE_ID_RE.match(artifact_type):
            raise ValueError("Unsafe run_id or artifact_type identifier.")

        # Strip prohibited PII/secret keys recursively
        sanitized = _strip_pii(payload)
        raw = json.dumps(sanitized, indent=2, sort_keys=True, default=str).encode("utf-8")
        if len(raw) > max_bytes:
            raise ValueError(f"Artifact exceeds size limit ({len(raw)} > {max_bytes} bytes).")

        run_dir = (self.root / run_id).resolve()
        if run_dir.parent != self.root:
            raise ValueError("Path traversal detected.")
        run_dir.mkdir(parents=True, exist_ok=True)

        file_path = (run_dir / f"{artifact_type}.json").resolve()
        if file_path.exists():
            raise FileExistsError(f"Artifact already exists (immutable): {file_path.name}")

        file_path.write_bytes(raw)
        checksum = sha256_file(file_path)
        artifact_id = f"ART-{uuid.uuid4().hex[:10].upper()}"
        rec = {
            "artifact_id": artifact_id,
            "run_id": run_id,
            "artifact_type": artifact_type,
            "path": str(file_path),
            "sha256_checksum": checksum,
            "size_bytes": len(raw),
            "integrity_status": "VERIFIED",
        }
        self._records[artifact_id] = rec
        return rec

    def verify_integrity(self, artifact_id: str) -> Dict[str, Any]:
        if artifact_id not in self._records:
            raise KeyError(f"Unknown artifact_id: {artifact_id}")
        rec = self._records[artifact_id]
        path = Path(rec["path"])
        if not path.exists():
            rec["integrity_status"] = "MISSING"
            return {"artifact_id": artifact_id, "verified": False, "integrity_status": "MISSING"}
        actual = sha256_file(path)
        ok = actual == rec["sha256_checksum"]
        rec["integrity_status"] = "VERIFIED" if ok else "CHECKSUM_MISMATCH"
        return {"artifact_id": artifact_id, "verified": ok, "integrity_status": rec["integrity_status"]}


class BoundedBatchOrchestrator:
    """Offline bounded batch orchestrator with timeout, cancellation, and safe retry."""

    def __init__(self, max_concurrency: int = 2, max_retries: int = 2, timeout_sec: float = 30.0) -> None:
        if max_concurrency < 1 or max_concurrency > MAX_CONCURRENCY:
            raise ValueError(f"max_concurrency must be in [1, {MAX_CONCURRENCY}].")
        if max_retries < 0 or max_retries > MAX_RETRIES:
            raise ValueError(f"max_retries must be in [0, {MAX_RETRIES}].")
        self.max_concurrency = max_concurrency
        self.max_retries = max_retries
        self.timeout_sec = timeout_sec
        self._batches: Dict[str, Dict[str, Any]] = {}
        self._idempotency: Dict[str, str] = {}
        self._runs: Dict[str, Dict[str, Any]] = {}
        self._cancelled_runs: set[str] = set()

    def submit_batch(
        self,
        batch_name: str,
        configs: List[ExperimentConfig],
        executor_fn: Callable[[ExperimentConfig], Dict[str, Any]],
        idempotency_key: Optional[str] = None,
    ) -> Dict[str, Any]:
        if idempotency_key and idempotency_key in self._idempotency:
            return self._batches[self._idempotency[idempotency_key]]
        if not configs or len(configs) > MAX_BATCH_SIZE:
            raise ValueError(f"Batch size must be in [1, {MAX_BATCH_SIZE}].")

        batch_id = f"BATCH-{uuid.uuid4().hex[:10].upper()}"
        run_records: List[Dict[str, Any]] = []

        for cfg in configs:
            val = cfg.validate()
            run_id = f"RUN-{uuid.uuid4().hex[:10].upper()}"
            if not val["valid"]:
                rec = {
                    "run_id": run_id,
                    "batch_id": batch_id,
                    "config_checksum": val["config_checksum"],
                    "status": "VALIDATION_FAILED",
                    "failure_category": "VALIDATION_FAILED",
                    "failure_reason": "; ".join(val["errors"]),
                    "retry_eligible": False,
                    "retry_count": 0,
                }
                self._runs[run_id] = rec
                run_records.append(rec)
                continue
            rec = {
                "run_id": run_id,
                "batch_id": batch_id,
                "config": cfg,
                "config_checksum": val["config_checksum"],
                "status": "QUEUED",
                "retry_eligible": True,
                "retry_count": 0,
            }
            self._runs[run_id] = rec
            run_records.append(rec)

        queued = [r for r in run_records if r["status"] == "QUEUED"]
        with ThreadPoolExecutor(max_workers=self.max_concurrency) as pool:
            futures = {pool.submit(self._execute_single, r, executor_fn): r for r in queued}
            for fut, r in futures.items():
                if r["run_id"] in self._cancelled_runs:
                    r["status"] = "CANCELLED"
                    continue
                try:
                    res = fut.result(timeout=self.timeout_sec)
                    r["status"] = "COMPLETED"
                    r["result"] = res
                except FuturesTimeoutError:
                    r["status"] = "FAILED"
                    r["failure_category"] = "TIMEOUT"
                    r["failure_reason"] = f"Exceeded timeout {self.timeout_sec}s"
                    r["retry_eligible"] = True
                except Exception as exc:
                    r["status"] = "FAILED"
                    r["failure_category"] = "TRANSIENT_EXECUTION_ERROR"
                    r["failure_reason"] = str(exc)
                    r["retry_eligible"] = True

        batch = {
            "batch_id": batch_id,
            "batch_name": batch_name,
            "total_runs": len(run_records),
            "completed_runs": sum(1 for r in run_records if r["status"] == "COMPLETED"),
            "failed_runs": sum(1 for r in run_records if r["status"] in {"FAILED", "VALIDATION_FAILED"}),
            "cancelled_runs": sum(1 for r in run_records if r["status"] == "CANCELLED"),
            "runs": run_records,
        }
        self._batches[batch_id] = batch
        if idempotency_key:
            self._idempotency[idempotency_key] = batch_id
        return batch

    def _execute_single(self, rec: Dict[str, Any], executor_fn: Callable[[ExperimentConfig], Dict[str, Any]]) -> Dict[str, Any]:
        if rec["run_id"] in self._cancelled_runs:
            rec["status"] = "CANCELLED"
            return {}
        rec["status"] = "RUNNING"
        return executor_fn(rec["config"])

    def cancel_run(self, run_id: str) -> Dict[str, Any]:
        if run_id not in self._runs:
            raise KeyError(f"Unknown run_id: {run_id}")
        rec = self._runs[run_id]
        if rec["status"] in {"COMPLETED", "VALIDATION_FAILED"}:
            raise ValueError(f"Cannot cancel run in terminal status {rec['status']}")
        self._cancelled_runs.add(run_id)
        rec["status"] = "CANCELLED"
        rec["retry_eligible"] = False
        return rec

    def retry_run(self, run_id: str, executor_fn: Callable[[ExperimentConfig], Dict[str, Any]]) -> Dict[str, Any]:
        if run_id not in self._runs:
            raise KeyError(f"Unknown run_id: {run_id}")
        prev = self._runs[run_id]
        if not prev.get("retry_eligible") or prev.get("failure_category") in NON_RETRYABLE_CATEGORIES:
            raise ValueError(f"Run {run_id} is not eligible for retry ({prev.get('failure_category')}).")
        if prev.get("retry_count", 0) >= self.max_retries:
            raise ValueError(f"Max retries ({self.max_retries}) exceeded for {run_id}.")

        new_run_id = f"RUN-{uuid.uuid4().hex[:10].upper()}"
        cfg = prev["config"]
        new_rec = {
            "run_id": new_run_id,
            "batch_id": prev.get("batch_id"),
            "previous_run_id": run_id,
            "config": cfg,
            "config_checksum": prev["config_checksum"],
            "retry_count": prev["retry_count"] + 1,
            "retry_eligible": True,
            "status": "RUNNING",
        }
        try:
            new_rec["result"] = executor_fn(cfg)
            new_rec["status"] = "COMPLETED"
        except Exception as exc:
            new_rec["status"] = "FAILED"
            new_rec["failure_category"] = "TRANSIENT_EXECUTION_ERROR"
            new_rec["failure_reason"] = str(exc)
        self._runs[new_run_id] = new_rec
        return new_rec


def compare_experiments_structured(runs: List[Dict[str, Any]]) -> Dict[str, Any]:
    if not runs:
        return {"status": "NO_RUNS", "comparisons": [], "limitations": ["No experiment runs provided."]}

    dataset_versions = {r.get("dataset_version") for r in runs}
    comparable = len(dataset_versions) == 1
    limitations: List[str] = []
    if not comparable:
        limitations.append(f"Runs span multiple dataset versions {sorted(str(x) for x in dataset_versions)}; direct metric comparison is limited.")

    baseline = runs[0]
    base_f1 = (baseline.get("metrics") or {}).get("f1")
    rows = []
    for r in runs:
        m = r.get("metrics") or {}
        f1 = m.get("f1")
        delta_f1 = round(float(f1 - base_f1), 4) if (f1 is not None and base_f1 is not None) else None
        rows.append({
            "run_id": r.get("run_id"),
            "dataset_version": r.get("dataset_version"),
            "algorithm": r.get("algorithm"),
            "feature_groups": r.get("feature_groups"),
            "random_seed": r.get("random_seed"),
            "metrics": m,
            "f1_delta_vs_baseline": delta_f1,
            "reproducibility_status": r.get("reproducibility_status"),
        })

    return {
        "status": "COMPARED",
        "dataset_comparable": comparable,
        "ranking_methodology": "Multi-metric comparison (PR-AUC, F1, calibration, FP burden); no single-metric absolute ranking.",
        "comparisons": rows,
        "limitations": limitations,
    }


def build_research_evidence_bundle(
    dataset_version: str,
    dataset_checksum: str,
    feature_manifest: Dict[str, Any],
    runs: List[Dict[str, Any]],
    decision_report: Optional[Dict[str, Any]] = None,
) -> Dict[str, Any]:
    missing: List[str] = []
    if not dataset_checksum:
        missing.append("dataset_checksum")
    if not feature_manifest:
        missing.append("feature_manifest")
    if not runs:
        missing.append("completed_experiment_runs")
    if not decision_report:
        missing.append("research_decision_report")

    bundle = {
        "bundle_id": f"BND-{uuid.uuid4().hex[:10].upper()}",
        "bundle_version": "1.0.0",
        "created_at": datetime.now(timezone.utc).isoformat(),
        "dataset_version": dataset_version,
        "dataset_checksum": dataset_checksum,
        "feature_manifest": _strip_pii(feature_manifest),
        "runs": [_strip_pii(r) for r in runs],
        "decision_report": _strip_pii(decision_report) if decision_report else None,
        "completeness_status": "COMPLETE" if not missing else "INCOMPLETE_EVIDENCE",
        "missing_evidence": missing,
        "pii_excluded": True,
    }
    bundle["bundle_checksum"] = sha256_text(canonical_json(bundle))
    return bundle


def safe_export_bundle_zip(bundle: Dict[str, Any], export_dir: str, filename: str) -> Dict[str, Any]:
    if not SAFE_ID_RE.match(filename.replace(".zip", "")):
        raise ValueError("Unsafe export filename.")
    root = Path(export_dir).resolve()
    root.mkdir(parents=True, exist_ok=True)
    target = (root / f"{filename.replace('.zip', '')}.zip").resolve()
    if target.parent != root:
        raise ValueError("Path traversal detected in export path.")

    sanitized = _strip_pii(bundle)
    payload_bytes = json.dumps(sanitized, indent=2, sort_keys=True, default=str).encode("utf-8")
    if len(payload_bytes) > MAX_EXPORT_BYTES:
        raise ValueError("Bundle exceeds maximum export size.")

    with zipfile.ZipFile(target, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        zf.writestr("evidence_bundle.json", payload_bytes)
        zf.writestr("checksum.txt", f"{bundle.get('bundle_checksum', '')}  evidence_bundle.json\n")

    return {
        "export_path": str(target),
        "zip_sha256": sha256_file(target),
        "size_bytes": target.stat().st_size,
        "pii_excluded": True,
    }


def _strip_pii(obj: Any) -> Any:
    if isinstance(obj, dict):
        return {
            k: _strip_pii(v)
            for k, v in obj.items()
            if str(k).lower() not in PII_OR_SECRET_KEYS
        }
    if isinstance(obj, list):
        return [_strip_pii(x) for x in obj]
    return obj
