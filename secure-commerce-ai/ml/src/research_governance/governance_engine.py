"""
SHOPIVO Sprint 14 — Versioned Research Policies, Automated Quality-Gate Engine,
Experiment Lineage, Reproducibility Quality Assessment & Remediation Recommendations.

All assessments are strictly offline research governance — never model activation.
"""

from __future__ import annotations

import hashlib
import json
from dataclasses import asdict, dataclass, field
from datetime import datetime, timezone
from typing import Any, Dict, List, Optional


VALID_STATUSES = frozenset({"PASS", "FAIL", "WARNING", "NOT_APPLICABLE", "NOT_EVALUATED"})
VALID_SEVERITIES = frozenset({"INFO", "LOW", "MEDIUM", "HIGH", "CRITICAL"})
GOVERNANCE_DECISIONS = frozenset({"BLOCKED", "NEEDS_REVIEW", "INCOMPLETE", "PASS_RESEARCH_POLICY"})


@dataclass
class ResearchPolicy:
    policy_version: str = "1.0.0"
    policy_name: str = "SHOPIVO Standard Fraud Research Policy"
    min_samples: int = 50
    min_positive_samples: int = 10
    min_negative_samples: int = 20
    min_label_coverage_pct: float = 70.0
    require_leakage_pass: bool = True
    require_feature_manifest: bool = True
    require_config_checksum: bool = True
    require_dataset_checksum: bool = True
    require_artifact_checksum: bool = True
    require_confidence_intervals: bool = True
    require_robustness_evidence: bool = True
    require_explainability: bool = True
    require_evidence_bundle: bool = True
    allowed_algorithms: List[str] = field(default_factory=lambda: [
        "logistic_regression", "decision_tree", "random_forest", "extra_trees",
        "gradient_boosting", "hist_gradient_boosting", "lightgbm", "isolation_forest",
    ])
    weights: Dict[str, float] = field(default_factory=lambda: {
        "dataset": 0.30,
        "experiment": 0.20,
        "reproducibility": 0.25,
        "evidence": 0.25,
    })

    def validate(self) -> Dict[str, Any]:
        errors: List[str] = []
        if self.min_samples < 1 or self.min_positive_samples < 1 or self.min_negative_samples < 1:
            errors.append("Sample thresholds must be >= 1.")
        if not (0.0 <= self.min_label_coverage_pct <= 100.0):
            errors.append("min_label_coverage_pct must be in [0, 100].")
        w_sum = sum(self.weights.values())
        if abs(w_sum - 1.0) > 1e-4:
            errors.append(f"Policy weights must sum to 1.0 (got {w_sum:.4f}).")
        if not self.allowed_algorithms:
            errors.append("allowed_algorithms cannot be empty.")
        return {
            "valid": len(errors) == 0,
            "errors": errors,
            "policy_checksum": self.checksum(),
        }

    def checksum(self) -> str:
        raw = json.dumps(asdict(self), sort_keys=True, separators=(",", ":")).encode("utf-8")
        return hashlib.sha256(raw).hexdigest()


def _make_check(
    check_id: str,
    name: str,
    category: str,
    status: str,
    severity: str,
    evidence: Any,
    explanation: str,
    policy_version: str,
    remediation: Optional[str] = None,
) -> Dict[str, Any]:
    return {
        "check_id": check_id,
        "check_name": name,
        "category": category,
        "status": status,
        "severity": severity,
        "evidence": evidence,
        "explanation": explanation,
        "policy_version": policy_version,
        "remediation": remediation,
    }


def evaluate_quality_gates(
    policy: ResearchPolicy,
    context: Dict[str, Any],
) -> Dict[str, Any]:
    """
    Evaluate 14 deterministic research quality-gate checks against a versioned policy.
    Never fabricates missing evidence or activates any model.
    """
    pv = policy.policy_version
    checks: List[Dict[str, Any]] = []

    ds_rows = int(context.get("labeled_samples", 0) or 0)
    pos_n = int(context.get("positive_samples", 0) or 0)
    neg_n = int(context.get("negative_samples", 0) or 0)
    cov_pct = float(context.get("label_coverage_pct", 0.0) or 0.0)
    leakage_passed = context.get("leakage_passed")
    dup_count = int(context.get("duplicate_samples", 0) or 0)

    # 1. Dataset Readiness
    ds_ok = ds_rows >= policy.min_samples and pos_n >= policy.min_positive_samples and neg_n >= policy.min_negative_samples
    checks.append(_make_check(
        "QG-01", "Dataset Sample Sufficiency", "DATASET",
        "PASS" if ds_ok else "FAIL",
        "INFO" if ds_ok else "CRITICAL",
        {"labeled_samples": ds_rows, "positive_samples": pos_n, "negative_samples": neg_n},
        "Dataset meets minimum sample and dual-class counts." if ds_ok else f"Dataset has n={ds_rows}, pos={pos_n}, neg={neg_n}; below policy thresholds.",
        pv,
        None if ds_ok else "Collect additional adjudicated fraud and legitimate cases.",
    ))

    # 2. Data Quality (Duplicates)
    dq_ok = dup_count == 0
    checks.append(_make_check(
        "QG-02", "Duplicate Record Check", "DATASET",
        "PASS" if dq_ok else "FAIL",
        "INFO" if dq_ok else "HIGH",
        {"duplicate_samples": dup_count},
        "No duplicate transaction references detected." if dq_ok else f"Detected {dup_count} duplicate records.",
        pv,
        None if dq_ok else "Deduplicate dataset records before training.",
    ))

    # 3. Trusted Label Coverage
    lbl_ok = cov_pct >= policy.min_label_coverage_pct
    checks.append(_make_check(
        "QG-03", "Trusted Label Coverage", "DATASET",
        "PASS" if lbl_ok else "FAIL",
        "INFO" if lbl_ok else "HIGH",
        {"label_coverage_pct": cov_pct},
        f"Label coverage {cov_pct}% satisfies >= {policy.min_label_coverage_pct}%." if lbl_ok else f"Label coverage {cov_pct}% < {policy.min_label_coverage_pct}%.",
        pv,
        None if lbl_ok else "Increase confirmed adjudication coverage.",
    ))

    # 4. Leakage Status
    if leakage_passed is None:
        checks.append(_make_check(
            "QG-04", "Leakage Assessment", "DATASET",
            "NOT_EVALUATED", "HIGH", {}, "Leakage assessment has not been executed.", pv,
            "Run point-in-time leakage validation on the dataset.",
        ))
    else:
        checks.append(_make_check(
            "QG-04", "Leakage Assessment", "DATASET",
            "PASS" if leakage_passed else "FAIL",
            "INFO" if leakage_passed else "CRITICAL",
            {"leakage_passed": leakage_passed},
            "Point-in-time and group leakage checks passed." if leakage_passed else "Leakage check failed.",
            pv,
            None if leakage_passed else "Remove post-event features or overlapping customer groups.",
        ))

    # 5. Feature Manifest Completeness
    fm_ok = bool(context.get("feature_manifest_checksum"))
    checks.append(_make_check(
        "QG-05", "Feature Manifest Completeness", "REPRODUCIBILITY",
        "PASS" if fm_ok else ("FAIL" if policy.require_feature_manifest else "WARNING"),
        "INFO" if fm_ok else "MEDIUM",
        {"feature_manifest_checksum": context.get("feature_manifest_checksum")},
        "Feature manifest checksum recorded." if fm_ok else "Feature manifest checksum missing.",
        pv,
        None if fm_ok else "Generate and attach versioned feature manifest.",
    ))

    # 6. Experiment Config Validity
    algo = context.get("algorithm")
    cfg_ok = bool(context.get("config_checksum")) and (algo in policy.allowed_algorithms if algo else False)
    checks.append(_make_check(
        "QG-06", "Experiment Configuration Validity", "EXPERIMENT",
        "PASS" if cfg_ok else ("NOT_EVALUATED" if not algo else "FAIL"),
        "INFO" if cfg_ok else "HIGH",
        {"algorithm": algo, "config_checksum": context.get("config_checksum")},
        "Algorithm and config checksum validated." if cfg_ok else "Missing or policy-disallowed algorithm/configuration.",
        pv,
        None if cfg_ok else "Use a policy-approved algorithm with a validated configuration checksum.",
    ))

    # 7. Metric Completeness
    metrics = context.get("metrics") or {}
    m_ok = bool(metrics) and ("pr_auc" in metrics or "f1" in metrics)
    checks.append(_make_check(
        "QG-07", "Evaluation Metric Completeness", "EXPERIMENT",
        "PASS" if m_ok else "FAIL",
        "INFO" if m_ok else "HIGH",
        {"metric_keys": sorted(metrics.keys())},
        "Evaluation metrics present." if m_ok else "No evaluation metrics recorded.",
        pv,
        None if m_ok else "Run offline evaluation to compute PR-AUC, F1, and calibration metrics.",
    ))

    # 8. Statistical Confidence Analysis
    ci_ok = bool(context.get("confidence_computed"))
    checks.append(_make_check(
        "QG-08", "Statistical Confidence Intervals", "EVIDENCE",
        "PASS" if ci_ok else ("FAIL" if policy.require_confidence_intervals else "WARNING"),
        "INFO" if ci_ok else "MEDIUM",
        {"confidence_computed": ci_ok},
        "Bootstrap confidence intervals recorded." if ci_ok else "Statistical confidence report missing.",
        pv,
        None if ci_ok else "Generate bootstrap confidence intervals for key metrics.",
    ))

    # 9. Robustness Evidence
    rob_ok = bool(context.get("robustness_computed"))
    checks.append(_make_check(
        "QG-09", "Multi-Seed Robustness Evidence", "EVIDENCE",
        "PASS" if rob_ok else ("WARNING" if policy.require_robustness_evidence else "NOT_APPLICABLE"),
        "INFO" if rob_ok else "MEDIUM",
        {"robustness_computed": rob_ok},
        "Multi-seed robustness evidence present." if rob_ok else "Robustness/stability evidence missing.",
        pv,
        None if rob_ok else "Evaluate model across multiple seeds/windows.",
    ))

    # 10. Reproducibility Evidence
    ds_chk_ok = bool(context.get("dataset_checksum"))
    seed_ok = context.get("random_seed") is not None
    rep_ok = ds_chk_ok and seed_ok and fm_ok and bool(context.get("config_checksum"))
    checks.append(_make_check(
        "QG-10", "Reproducibility Metadata Completeness", "REPRODUCIBILITY",
        "PASS" if rep_ok else "FAIL",
        "INFO" if rep_ok else "HIGH",
        {"dataset_checksum": ds_chk_ok, "random_seed": seed_ok, "feature_manifest": fm_ok},
        "All required reproducibility metadata present." if rep_ok else "Missing dataset checksum, config checksum, manifest, or seed.",
        pv,
        None if rep_ok else "Record complete dataset, manifest, config checksums, and random seed.",
    ))

    # 11. Artifact Integrity
    art_ok = bool(context.get("artifact_verified"))
    checks.append(_make_check(
        "QG-11", "Artifact Checksum Integrity", "REPRODUCIBILITY",
        "PASS" if art_ok else ("FAIL" if policy.require_artifact_checksum else "WARNING"),
        "INFO" if art_ok else "HIGH",
        {"artifact_verified": art_ok},
        "Artifact SHA-256 integrity verified." if art_ok else "Artifact integrity not verified.",
        pv,
        None if art_ok else "Verify artifact SHA-256 checksum in the artifact registry.",
    ))

    # 12. Explainability Evidence
    exp_ok = bool(context.get("explainability_present"))
    checks.append(_make_check(
        "QG-12", "Explainability Evidence", "EVIDENCE",
        "PASS" if exp_ok else ("WARNING" if policy.require_explainability else "NOT_APPLICABLE"),
        "INFO" if exp_ok else "LOW",
        {"explainability_present": exp_ok},
        "Explainability report attached." if exp_ok else "Explainability report missing.",
        pv,
        None if exp_ok else "Generate SHAP/permutation explainability report with limitations.",
    ))

    # 13. Evidence Bundle Completeness
    bnd_ok = bool(context.get("evidence_bundle_complete"))
    checks.append(_make_check(
        "QG-13", "Evidence Bundle Completeness", "EVIDENCE",
        "PASS" if bnd_ok else ("FAIL" if policy.require_evidence_bundle else "WARNING"),
        "INFO" if bnd_ok else "MEDIUM",
        {"evidence_bundle_complete": bnd_ok},
        "Research evidence bundle is complete." if bnd_ok else "Research evidence bundle is incomplete or missing.",
        pv,
        None if bnd_ok else "Assemble and verify a complete research evidence bundle.",
    ))

    # Governance Decision
    critical_or_high_fails = [c for c in checks if c["status"] == "FAIL" and c["severity"] in {"CRITICAL", "HIGH"}]
    any_fails = [c for c in checks if c["status"] == "FAIL"]
    any_warnings = [c for c in checks if c["status"] in {"WARNING", "NOT_EVALUATED"}]

    if ds_rows == 0 and not metrics:
        decision = "INCOMPLETE"
    elif critical_or_high_fails:
        decision = "BLOCKED"
    elif any_fails or any_warnings:
        decision = "NEEDS_REVIEW"
    else:
        decision = "PASS_RESEARCH_POLICY"

    # Transparent Weighted Research Evidence Quality Indicator (null when unscored/empty)
    quality_score: Optional[float] = None
    if ds_rows > 0 or metrics:
        cat_scores: Dict[str, float] = {}
        for cat, cat_key in [("DATASET", "dataset"), ("EXPERIMENT", "experiment"), ("REPRODUCIBILITY", "reproducibility"), ("EVIDENCE", "evidence")]:
            cat_checks = [c for c in checks if c["category"] == cat and c["status"] != "NOT_APPLICABLE"]
            if cat_checks:
                passed = sum(1.0 if c["status"] == "PASS" else (0.5 if c["status"] == "WARNING" else 0.0) for c in cat_checks)
                cat_scores[cat_key] = passed / len(cat_checks) * 100.0
            else:
                cat_scores[cat_key] = 0.0
        quality_score = round(sum(cat_scores[k] * policy.weights.get(k, 0.25) for k in cat_scores), 2)

    remediations = [c["remediation"] for c in checks if c["remediation"]]
    missing_evidence = [c["check_name"] for c in checks if c["status"] in {"FAIL", "NOT_EVALUATED", "WARNING"}]

    return {
        "policy_version": pv,
        "policy_checksum": policy.checksum(),
        "assessed_at": datetime.now(timezone.utc).isoformat(),
        "decision_status": decision,
        "authorizes_deployment": False,
        "authorizes_live_ml": False,
        "research_quality_score": quality_score,
        "score_note": "Evidence completeness indicator only; NOT model accuracy or production readiness.",
        "checks": checks,
        "missing_evidence": missing_evidence,
        "remediation_recommendations": remediations,
    }


def build_research_lineage(
    dataset_version: str,
    dataset_checksum: Optional[str] = None,
    feature_manifest_version: Optional[str] = None,
    config_id: Optional[str] = None,
    batch_id: Optional[str] = None,
    run_id: Optional[str] = None,
    artifact_ids: Optional[List[str]] = None,
    bundle_id: Optional[str] = None,
    assessment_id: Optional[str] = None,
) -> Dict[str, Any]:
    """Construct a bounded, PII-free research lineage graph and detect missing links."""
    nodes = [
        {"type": "DATASET", "id": dataset_version, "checksum": dataset_checksum},
        {"type": "FEATURE_MANIFEST", "id": feature_manifest_version},
        {"type": "EXPERIMENT_CONFIG", "id": config_id},
        {"type": "EXPERIMENT_BATCH", "id": batch_id},
        {"type": "EXPERIMENT_RUN", "id": run_id},
        {"type": "ARTIFACTS", "ids": (artifact_ids or [])[:20]},
        {"type": "EVIDENCE_BUNDLE", "id": bundle_id},
        {"type": "GOVERNANCE_ASSESSMENT", "id": assessment_id},
    ]
    missing_links = [n["type"] for n in nodes if (n.get("id") is None and not n.get("ids"))]
    return {
        "dataset_version": dataset_version,
        "node_count": len(nodes),
        "nodes": nodes,
        "missing_links": missing_links,
        "complete": len(missing_links) == 0,
        "pii_excluded": True,
    }
