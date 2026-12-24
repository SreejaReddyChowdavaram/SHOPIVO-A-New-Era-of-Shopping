"""
SHOPIVO Sprint 11 — Read-Only Dataset, Experiment & Artifact Integrity Verifier.
Verifies SHA-256 checksum_manifest.json and reproducibility metadata without
ever modifying, overwriting, or deleting historical artifacts.
States: VERIFIED, MISMATCH, MISSING, INCOMPLETE, NOT_CHECKED.
"""

import hashlib
import json
from pathlib import Path
from typing import Any, Dict, List


def _sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(8192), b""):
            h.update(chunk)
    return h.hexdigest()


def verify_artifact_bundle(bundle_dir: Path) -> Dict[str, Any]:
    bundle = Path(bundle_dir)
    if not bundle.exists() or not bundle.is_dir():
        return {
            "bundle_dir": str(bundle),
            "integrity_status": "MISSING",
            "reproducibility_status": "NOT_CHECKED",
            "verified_files": 0,
            "mismatched_files": [],
            "missing_files": [],
        }

    manifest_path = bundle / "checksum_manifest.json"
    mismatched: List[str] = []
    missing: List[str] = []
    verified_count = 0

    if not manifest_path.exists():
        integrity_status = "INCOMPLETE"
        missing.append("checksum_manifest.json")
    else:
        manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
        for fname, expected_sha in manifest.items():
            fpath = bundle / fname
            if not fpath.exists():
                missing.append(fname)
                continue
            actual_sha = _sha256_file(fpath)
            if actual_sha != expected_sha:
                mismatched.append(fname)
            else:
                verified_count += 1

        if mismatched:
            integrity_status = "MISMATCH"
        elif missing:
            integrity_status = "MISSING"
        elif verified_count == 0:
            integrity_status = "INCOMPLETE"
        else:
            integrity_status = "VERIFIED"

    # Check reproducibility metadata if experiment_report.json exists
    repro_status = "NOT_CHECKED"
    missing_repro_fields: List[str] = []
    exp_report = bundle / "experiment_report.json"
    if exp_report.exists():
        rep = json.loads(exp_report.read_text(encoding="utf-8"))
        required = [
            "dataset_version",
            "dataset_checksum",
            "manifest_checksum",
            "artifact_checksum",
            "feature_schema_version",
            "algorithm",
            "random_seed",
        ]
        missing_repro_fields = [k for k in required if rep.get(k) in (None, "", {})]
        env = rep.get("environment") or {}
        if not (rep.get("python_version") or env.get("python")):
            missing_repro_fields.append("python_version")
        if not (rep.get("library_versions") or env.get("scikit_learn")):
            missing_repro_fields.append("library_versions")
        repro_status = "VERIFIED" if not missing_repro_fields else "INCOMPLETE"

    return {
        "bundle_dir": str(bundle),
        "integrity_status": integrity_status,
        "reproducibility_status": repro_status,
        "verified_files": verified_count,
        "mismatched_files": mismatched,
        "missing_files": missing,
        "missing_reproducibility_fields": missing_repro_fields,
    }
