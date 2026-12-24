"""
SHOPIVO Sprint 11 — Artifact Integrity & Reproducibility Verification Tests.
"""

import json
import sys
from pathlib import Path

ML_ROOT = Path(__file__).resolve().parent.parent
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from run_sprint8_evaluation import build_simulated_benchmark_dataset
from src.research.integrity_verifier import verify_artifact_bundle
from src.research.report_generator import write_sprint8_artifacts
from src.research.rule_vs_ml_evaluator import run_sprint8_evaluation


def test_integrity_verifier_states(tmp_path):
    # Missing directory -> MISSING
    assert verify_artifact_bundle(tmp_path / "does_not_exist")["integrity_status"] == "MISSING"

    # Generate valid Sprint 8 bundle -> VERIFIED
    df = build_simulated_benchmark_dataset(n=80, seed=42)
    rep = run_sprint8_evaluation(
        df=df,
        dataset_version="ds-s11",
        data_origin="SIMULATED",
        stability_seeds=[42],
        output_root=str(tmp_path / "s8"),
        experiments_root=str(tmp_path / "exp"),
    )
    out_dir = write_sprint8_artifacts(rep, output_root=str(tmp_path / "s8"))
    res_ok = verify_artifact_bundle(out_dir)
    assert res_ok["integrity_status"] == "VERIFIED"
    assert res_ok["verified_files"] >= 10

    # Also verify experiment_runner bundle reproducibility metadata
    exp_id = rep["best_model_summary"]["experiment_id"]
    exp_res = verify_artifact_bundle(tmp_path / "exp" / exp_id)
    assert exp_res["reproducibility_status"] == "VERIFIED"
    assert exp_res["missing_reproducibility_fields"] == []

    # Tamper a file -> MISMATCH (never auto-deletes)
    target = out_dir / "experiment_metadata.json"
    target.write_text(target.read_text(encoding="utf-8") + "\n", encoding="utf-8")
    res_tampered = verify_artifact_bundle(out_dir)
    assert res_tampered["integrity_status"] == "MISMATCH"
    assert "experiment_metadata.json" in res_tampered["mismatched_files"]
    assert target.exists()

    # Delete a file -> MISSING
    target.unlink()
    res_missing = verify_artifact_bundle(out_dir)
    assert res_missing["integrity_status"] == "MISSING"
    assert "experiment_metadata.json" in res_missing["missing_files"]
