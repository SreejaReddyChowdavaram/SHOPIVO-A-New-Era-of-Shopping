-- V46__create_sprint14_research_governance_tables.sql
-- Additive, non-destructive schema for Sprint 14:
-- Versioned Research Policies & Automated Quality-Gate Governance Assessments.

CREATE TABLE IF NOT EXISTS fraud_research_policies (
    id BIGSERIAL PRIMARY KEY,
    policy_id VARCHAR(64) NOT NULL UNIQUE,
    policy_version VARCHAR(30) NOT NULL,
    policy_name VARCHAR(120) NOT NULL,
    description TEXT,
    policy_json TEXT NOT NULL DEFAULT '{}',
    policy_checksum VARCHAR(128) NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by VARCHAR(120) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_res_pol_ver ON fraud_research_policies(policy_version, created_at DESC);

CREATE TABLE IF NOT EXISTS fraud_research_governance_assessments (
    id BIGSERIAL PRIMARY KEY,
    assessment_id VARCHAR(64) NOT NULL UNIQUE,
    policy_id VARCHAR(64) NOT NULL,
    policy_version VARCHAR(30) NOT NULL,
    dataset_version VARCHAR(64) NOT NULL,
    run_id VARCHAR(64),
    bundle_id VARCHAR(64),
    decision_status VARCHAR(30) NOT NULL,
    research_quality_score DOUBLE PRECISION,
    checks_json TEXT NOT NULL DEFAULT '[]',
    remediation_json TEXT NOT NULL DEFAULT '[]',
    missing_evidence_json TEXT NOT NULL DEFAULT '[]',
    created_by VARCHAR(120) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_res_gov_ds ON fraud_research_governance_assessments(dataset_version, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_res_gov_status ON fraud_research_governance_assessments(decision_status, created_at DESC);
