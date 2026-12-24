-- V51__create_sprint20_deployment_readiness_tables.sql
--
-- Sprint 20: Deployment Readiness, Configuration Governance & Environment Validation
-- Additive only. Stores secret-free, PII-free assessment metadata and release risk findings.

CREATE TABLE IF NOT EXISTS fraud_deployment_readiness_assessments (
    id                 BIGSERIAL PRIMARY KEY,
    assessment_id      VARCHAR(64)  NOT NULL UNIQUE,
    active_profile     VARCHAR(64)  NOT NULL,
    readiness_status   VARCHAR(30)  NOT NULL,  -- READY_FOR_REVIEW, NEEDS_REVIEW, BLOCKED, INCOMPLETE
    total_checks       INT          NOT NULL DEFAULT 0,
    pass_count         INT          NOT NULL DEFAULT 0,
    warning_count      INT          NOT NULL DEFAULT 0,
    fail_count         INT          NOT NULL DEFAULT 0,
    not_verified_count INT          NOT NULL DEFAULT 0,
    summary_json       TEXT         NOT NULL DEFAULT '{}',
    evidence_checksum  VARCHAR(128),
    assessed_by        VARCHAR(120) NOT NULL DEFAULT 'SYSTEM',
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_dep_assess_created ON fraud_deployment_readiness_assessments (created_at DESC);
CREATE INDEX IF NOT EXISTS idx_dep_assess_status  ON fraud_deployment_readiness_assessments (readiness_status, created_at DESC);

CREATE TABLE IF NOT EXISTS fraud_release_risk_findings (
    id                 BIGSERIAL PRIMARY KEY,
    finding_id         VARCHAR(64)  NOT NULL UNIQUE,
    assessment_id      VARCHAR(64)  NOT NULL,
    category           VARCHAR(40)  NOT NULL,  -- CONFIGURATION, SECURITY, DATABASE, DEPENDENCY, API_COMPATIBILITY, INFRASTRUCTURE, RESEARCH, ML_SAFETY, OPERATIONAL_READINESS
    severity           VARCHAR(20)  NOT NULL,  -- LOW, MEDIUM, HIGH, CRITICAL
    title              VARCHAR(200) NOT NULL,
    description        TEXT         NOT NULL,
    evidence           TEXT         NOT NULL,
    affected_component VARCHAR(120) NOT NULL,
    remediation        TEXT         NOT NULL,
    validation_status  VARCHAR(30)  NOT NULL,  -- PASS, WARNING, FAIL, NOT_APPLICABLE, NOT_VERIFIED
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_rel_risk_assess   ON fraud_release_risk_findings (assessment_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_rel_risk_severity ON fraud_release_risk_findings (severity, category, created_at DESC);
