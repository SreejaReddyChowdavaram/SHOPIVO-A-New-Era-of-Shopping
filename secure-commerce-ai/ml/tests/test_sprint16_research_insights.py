"""
SHOPIVO Sprint 16 — Synthetic Unit Tests for Deterministic Research Insights Engine.
"""

from src.research_insights.insight_engine import (
    INSIGHT_RULES,
    ResearchInsightEngine,
    compute_priority,
    stable_dedup_key,
)


def test_rule_catalog_priority_and_empty_data():
    assert len(INSIGHT_RULES) == 8
    assert compute_priority("CRITICAL", 1) == "P0"
    assert compute_priority("MEDIUM", 1) == "P2"
    assert compute_priority("MEDIUM", 3) == "P1"

    engine = ResearchInsightEngine()
    assert engine.evaluate({}) == []


def test_deterministic_generation_dedup_and_facts_vs_interpretation():
    engine = ResearchInsightEngine()
    snap = {
        "total_trusted_labels": 0,
        "datasets": [
            {"dataset_version": "ds-syn-1", "eligible_count": 10, "readiness_status": "NOT_READY", "leakage_status": "FAILED"},
        ],
        "runs": [{"run_id": "RUN-1", "status": "FAILED"}],
        "assessments": [{"assessment_id": "ASM-1", "decision_status": "BLOCKED"}],
        "bundles": [{"bundle_id": "BND-1", "completeness_status": "INCOMPLETE_EVIDENCE"}],
    }

    first = engine.evaluate(snap)
    assert len(first) == 5
    leak_ins = [i for i in first if i["rule_id"] == "INS-R02"][0]
    assert leak_ins["severity"] == "CRITICAL"
    assert leak_ins["priority"] == "P0"
    assert leak_ins["observed_facts"] != leak_ins["system_interpretation"]
    assert leak_ins["dedup_key"] == stable_dedup_key("INS-R02", "DATASET", "ds-syn-1")

    # Second evaluation updates occurrence_count without creating duplicate records
    second = engine.evaluate(snap)
    assert len(second) == 5
    leak_ins2 = [i for i in second if i["rule_id"] == "INS-R02"][0]
    assert leak_ins2["insight_id"] == leak_ins["insight_id"]
    assert leak_ins2["occurrence_count"] == 2
