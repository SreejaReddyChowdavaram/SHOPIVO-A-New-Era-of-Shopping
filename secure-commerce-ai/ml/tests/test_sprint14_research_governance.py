"""
SHOPIVO Sprint 14 — Synthetic Unit Tests for Versioned Research Policies,
Quality-Gate Engine, Governance Decisions, Lineage, Reproducibility & Remediation.
"""

from src.research_governance.governance_engine import (
    ResearchPolicy,
    build_research_lineage,
    evaluate_quality_gates,
)


def test_versioned_policy_validation_and_checksum():
    p1 = ResearchPolicy()
    p2 = ResearchPolicy()
    assert p1.validate()["valid"] is True
    assert p1.checksum() == p2.checksum()

    bad = ResearchPolicy(weights={"dataset": 0.5, "experiment": 0.5, "reproducibility": 0.5, "evidence": 0.5})
    assert bad.validate()["valid"] is False


def test_quality_gates_empty_blocked_and_pass_states():
    policy = ResearchPolicy()

    # 1. Empty dataset -> INCOMPLETE, unscored (None)
    empty_res = evaluate_quality_gates(policy, {})
    assert empty_res["decision_status"] == "INCOMPLETE"
    assert empty_res["research_quality_score"] is None
    assert empty_res["authorizes_deployment"] is False
    assert empty_res["authorizes_live_ml"] is False
    assert len(empty_res["remediation_recommendations"]) > 0

    # 2. Leakage failure -> BLOCKED
    blocked_res = evaluate_quality_gates(policy, {
        "labeled_samples": 100,
        "positive_samples": 20,
        "negative_samples": 80,
        "label_coverage_pct": 95.0,
        "leakage_passed": False,
        "algorithm": "random_forest",
        "config_checksum": "cfg_chk",
        "metrics": {"pr_auc": 0.85},
    })
    assert blocked_res["decision_status"] == "BLOCKED"

    # 3. Complete synthetic evidence -> PASS_RESEARCH_POLICY
    full_res = evaluate_quality_gates(policy, {
        "labeled_samples": 100,
        "positive_samples": 20,
        "negative_samples": 80,
        "label_coverage_pct": 95.0,
        "leakage_passed": True,
        "duplicate_samples": 0,
        "feature_manifest_checksum": "fm_chk",
        "dataset_checksum": "ds_chk",
        "random_seed": 42,
        "algorithm": "random_forest",
        "config_checksum": "cfg_chk",
        "metrics": {"pr_auc": 0.85, "f1": 0.80},
        "confidence_computed": True,
        "robustness_computed": True,
        "artifact_verified": True,
        "explainability_present": True,
        "evidence_bundle_complete": True,
    })
    assert full_res["decision_status"] == "PASS_RESEARCH_POLICY"
    assert full_res["research_quality_score"] == 100.0
    assert full_res["authorizes_live_ml"] is False


def test_lineage_graph_detects_missing_links():
    partial = build_research_lineage("ds-syn-1", dataset_checksum="chk1")
    assert partial["complete"] is False
    assert "EXPERIMENT_RUN" in partial["missing_links"]

    complete = build_research_lineage(
        "ds-syn-1", "chk1", "2.0.0", "CFG-1", "BATCH-1", "RUN-1", ["ART-1"], "BND-1", "ASM-1"
    )
    assert complete["complete"] is True
    assert complete["pii_excluded"] is True
