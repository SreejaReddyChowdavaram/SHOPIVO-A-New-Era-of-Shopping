-- V48__create_sprint17_scalability_integrity_and_indexes.sql
-- Additive, non-destructive schema for Sprint 17:
-- 1. Justified composite indexes for research analytics & insights
-- 2. Optimistic locking version columns for concurrency safety
-- 3. Read-only Research Integrity Runs & Findings tables
-- 4. Lightweight Research Performance Observability table

-- 1. Justified Composite & Filter Indexes
CREATE INDEX IF NOT EXISTS idx_dataset_ver_readiness_leak
    ON fraud_dataset_versions(readiness_status, leakage_status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_exp_run_ds_status
    ON fraud_experiment_runs(dataset_version, status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_res_art_integrity
    ON fraud_research_artifacts(integrity_status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_res_gov_decision_pol
    ON fraud_research_governance_assessments(decision_status, policy_version, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_res_ins_prio_status
    ON fraud_research_insights(status, priority, last_detected_at DESC);

CREATE INDEX IF NOT EXISTS idx_ml_mon_alert_sev_stat
    ON fraud_ml_monitoring_alerts(status, severity, created_at DESC);

-- 2. Optimistic Locking Columns
ALTER TABLE fraud_research_insights
    ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

ALTER TABLE fraud_experiment_runs
    ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

-- 3. Read-Only Research Integrity Validation Runs & Findings
CREATE TABLE IF NOT EXISTS fraud_research_integrity_runs (
    id BIGSERIAL PRIMARY KEY,
    run_id VARCHAR(64) NOT NULL UNIQUE,
    overall_status VARCHAR(30) NOT NULL,
    total_findings INT NOT NULL DEFAULT 0,
    critical_count INT NOT NULL DEFAULT 0,
    high_count INT NOT NULL DEFAULT 0,
    medium_count INT NOT NULL DEFAULT 0,
    low_count INT NOT NULL DEFAULT 0,
    duration_ms DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    triggered_by VARCHAR(120) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_res_int_run_created ON fraud_research_integrity_runs(created_at DESC);

CREATE TABLE IF NOT EXISTS fraud_research_integrity_findings (
    id BIGSERIAL PRIMARY KEY,
    finding_id VARCHAR(64) NOT NULL UNIQUE,
    run_id VARCHAR(64) NOT NULL,
    category VARCHAR(40) NOT NULL,
    severity VARCHAR(20) NOT NULL,
    entity_type VARCHAR(50) NOT NULL,
    entity_ref VARCHAR(120) NOT NULL,
    observed_issue TEXT NOT NULL,
    recommended_action TEXT NOT NULL,
    resolution_status VARCHAR(30) NOT NULL DEFAULT 'OPEN',
    detected_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_res_int_find_run ON fraud_research_integrity_findings(run_id, severity);
CREATE INDEX IF NOT EXISTS idx_res_int_find_stat ON fraud_research_integrity_findings(resolution_status, detected_at DESC);

-- 4. Lightweight Performance Observability Metrics
CREATE TABLE IF NOT EXISTS fraud_research_perf_metrics (
    id BIGSERIAL PRIMARY KEY,
    metric_id VARCHAR(64) NOT NULL UNIQUE,
    operation_name VARCHAR(80) NOT NULL,
    duration_ms DOUBLE PRECISION NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'SUCCESS',
    recorded_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_res_perf_op ON fraud_research_perf_metrics(operation_name, recorded_at DESC);
