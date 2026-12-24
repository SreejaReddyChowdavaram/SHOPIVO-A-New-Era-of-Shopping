"""
SHOPIVO Sprint 16 — Deterministic Rule-Based Research Insight Engine.

Evaluates actual research records across Datasets, Experiments, Models,
Governance, Monitoring, and Reproducibility. Never fabricates evidence or
activates ML models.
"""

from __future__ import annotations

import hashlib
from dataclasses import dataclass
from datetime import datetime, timezone
from typing import Any, Dict, List


RULE_VERSION = "1.0.0"

INSIGHT_RULES: List[Dict[str, str]] = [
    {
        "rule_id": "INS-R01",
        "rule_name": "Insufficient Dataset Samples",
        "category": "DATASET",
        "rule_version": RULE_VERSION,
        "severity": "HIGH",
        "trigger": "eligible_count < 30 or readiness_status != READY",
        "recommended_action": "Collect additional adjudicated fraud and legitimate cases before training.",
    },
    {
        "rule_id": "INS-R02",
        "rule_name": "Dataset Leakage Failure",
        "category": "DATASET",
        "rule_version": RULE_VERSION,
        "severity": "CRITICAL",
        "trigger": "leakage_status == FAILED",
        "recommended_action": "Remove post-event features or overlapping customer groups immediately.",
    },
    {
        "rule_id": "INS-R03",
        "rule_name": "Missing Trusted Labels",
        "category": "DATASET",
        "rule_version": RULE_VERSION,
        "severity": "MEDIUM",
        "trigger": "total_trusted_labels == 0",
        "recommended_action": "Begin verified fraud adjudication to build ground-truth labels.",
    },
    {
        "rule_id": "INS-R04",
        "rule_name": "Failed Experiment Run",
        "category": "EXPERIMENT",
        "rule_version": RULE_VERSION,
        "severity": "HIGH",
        "trigger": "experiment status in {FAILED, VALIDATION_FAILED}",
        "recommended_action": "Inspect failure category and retry only if retry_eligible is true.",
    },
    {
        "rule_id": "INS-R05",
        "rule_name": "Model Awaiting Validation or Rejected",
        "category": "MODEL",
        "rule_version": RULE_VERSION,
        "severity": "MEDIUM",
        "trigger": "governance_status in {PENDING_VALIDATION, REJECTED}",
        "recommended_action": "Review model validation evidence in Model Governance.",
    },
    {
        "rule_id": "INS-R06",
        "rule_name": "Governance Assessment Blocked",
        "category": "GOVERNANCE",
        "rule_version": RULE_VERSION,
        "severity": "CRITICAL",
        "trigger": "decision_status == BLOCKED",
        "recommended_action": "Resolve critical/high quality-gate failures before further research use.",
    },
    {
        "rule_id": "INS-R07",
        "rule_name": "Open Monitoring Alert",
        "category": "MONITORING",
        "rule_version": RULE_VERSION,
        "severity": "HIGH",
        "trigger": "monitoring alert status == OPEN",
        "recommended_action": "Inspect drift/data-quality monitoring snapshot and acknowledge or resolve.",
    },
    {
        "rule_id": "INS-R08",
        "rule_name": "Incomplete Reproducibility Evidence Bundle",
        "category": "REPRODUCIBILITY",
        "rule_version": RULE_VERSION,
        "severity": "MEDIUM",
        "trigger": "completeness_status == INCOMPLETE_EVIDENCE",
        "recommended_action": "Generate missing experiment runs or reports to complete evidence bundle.",
    },
]


def compute_priority(severity: str, occurrence_count: int = 1) -> str:
    """Deterministic priority formula based on severity and persistence."""
    sev = severity.upper()
    if sev == "CRITICAL":
        return "P0"
    if sev == "HIGH":
        return "P0" if occurrence_count >= 5 else "P1"
    if sev == "MEDIUM":
        return "P1" if occurrence_count >= 3 else "P2"
    return "P3"


def stable_dedup_key(rule_id: str, category: str, entity_ref: str) -> str:
    return f"{rule_id}:{category}:{entity_ref}"


class ResearchInsightEngine:
    """In-memory deterministic insight evaluator with duplicate prevention."""

    def __init__(self) -> None:
        self._store: Dict[str, Dict[str, Any]] = {}

    def evaluate(self, snapshot: Dict[str, Any]) -> List[Dict[str, Any]]:
        if not snapshot:
            return []

        now = datetime.now(timezone.utc).isoformat()
        detected: List[Dict[str, Any]] = []

        # Dataset checks
        for ds in snapshot.get("datasets", []):
            ver = ds.get("dataset_version", "unknown")
            if ds.get("leakage_status") == "FAILED":
                detected.append(self._upsert(
                    "INS-R02", "DATASET", f"Leakage failure on dataset {ver}",
                    f"Dataset {ver} recorded leakage_status=FAILED.",
                    "Dataset cannot be used for valid ML training or evaluation until leakage is resolved.",
                    "Remove post-event features or overlapping customer groups.",
                    "CRITICAL", [ver], {"dataset_version": ver}, now,
                ))
            elif int(ds.get("eligible_count", 0)) < 30 or ds.get("readiness_status") != "READY":
                detected.append(self._upsert(
                    "INS-R01", "DATASET", f"Insufficient readiness on dataset {ver}",
                    f"Dataset {ver} has eligible_count={ds.get('eligible_count', 0)}, readiness={ds.get('readiness_status')}.",
                    "Sample size or readiness criteria are insufficient for reliable supervised evaluation.",
                    "Collect additional adjudicated fraud and legitimate cases.",
                    "HIGH", [ver], {"dataset_version": ver}, now,
                ))

        if snapshot.get("total_trusted_labels", None) == 0:
            detected.append(self._upsert(
                "INS-R03", "DATASET", "No trusted fraud labels recorded",
                "Trusted label store currently contains 0 adjudicated records.",
                "Supervised ML evaluation and paired rule-vs-ML comparisons remain blocked.",
                "Record verified fraud and legitimate adjudications.",
                "MEDIUM", ["trusted_labels:0"], {}, now,
            ))

        # Experiment checks
        for run in snapshot.get("runs", []):
            if run.get("status") in {"FAILED", "VALIDATION_FAILED"}:
                rid = run.get("run_id", "unknown")
                detected.append(self._upsert(
                    "INS-R04", "EXPERIMENT", f"Experiment run {rid} failed",
                    f"Run {rid} ended with status={run.get('status')}.",
                    "Offline experiment did not produce valid evaluation artifacts.",
                    "Inspect failure reason and retry if retry_eligible.",
                    "HIGH", [rid], {"run_id": rid}, now,
                ))

        # Governance checks
        for asm in snapshot.get("assessments", []):
            if asm.get("decision_status") == "BLOCKED":
                aid = asm.get("assessment_id", "unknown")
                detected.append(self._upsert(
                    "INS-R06", "GOVERNANCE", f"Governance assessment {aid} BLOCKED",
                    f"Assessment {aid} recorded decision_status=BLOCKED.",
                    "Critical or high-severity quality gates failed for this research package.",
                    "Remediate failed quality gates before progressing research review.",
                    "CRITICAL", [aid], {"assessment_id": aid}, now,
                ))

        # Evidence bundle checks
        for bnd in snapshot.get("bundles", []):
            if bnd.get("completeness_status") == "INCOMPLETE_EVIDENCE":
                bid = bnd.get("bundle_id", "unknown")
                detected.append(self._upsert(
                    "INS-R08", "REPRODUCIBILITY", f"Incomplete evidence bundle {bid}",
                    f"Bundle {bid} is missing required evidence artifacts.",
                    "Full independent reproducibility cannot be verified without complete bundle artifacts.",
                    "Generate missing runs/reports and rebuild bundle.",
                    "MEDIUM", [bid], {"bundle_id": bid}, now,
                ))

        return detected

    def _upsert(
        self,
        rule_id: str,
        category: str,
        title: str,
        observed_facts: str,
        system_interpretation: str,
        recommended_action: str,
        severity: str,
        evidence_refs: List[str],
        related_entities: Dict[str, Any],
        now_iso: str,
    ) -> Dict[str, Any]:
        entity_key = str(next(iter(related_entities.values()), "global"))
        dkey = stable_dedup_key(rule_id, category, entity_key)
        if dkey in self._store:
            existing = self._store[dkey]
            existing["occurrence_count"] += 1
            existing["last_detected_at"] = now_iso
            existing["priority"] = compute_priority(severity, existing["occurrence_count"])
            return existing

        ins_id = "INS-" + hashlib.sha256(dkey.encode("utf-8")).hexdigest()[:10].upper()
        rec = {
            "insight_id": ins_id,
            "dedup_key": dkey,
            "rule_id": rule_id,
            "rule_version": RULE_VERSION,
            "category": category,
            "title": title,
            "observed_facts": observed_facts,
            "system_interpretation": system_interpretation,
            "recommended_action": recommended_action,
            "severity": severity,
            "priority": compute_priority(severity, 1),
            "status": "ACTIVE",
            "evidence_refs": evidence_refs,
            "related_entities": related_entities,
            "occurrence_count": 1,
            "first_detected_at": now_iso,
            "last_detected_at": now_iso,
        }
        self._store[dkey] = rec
        return rec
