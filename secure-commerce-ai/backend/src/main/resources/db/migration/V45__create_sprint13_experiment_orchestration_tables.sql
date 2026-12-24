-- V45__create_sprint13_experiment_orchestration_tables.sql
-- Additive, non-destructive schema for Sprint 13:
-- Experiment Configurations, Bounded Batches, Run Lifecycle & Retries,
-- Immutable Research Artifacts & PII-Safe Evidence Bundles.

CREATE TABLE IF NOT EXISTS fraud_experiment_configs (
    id BIGSERIAL PRIMARY KEY,
    config_id VARCHAR(64) NOT NULL UNIQUE,
    config_version VARCHAR(20) NOT NULL DEFAULT '1.0.0',
    experiment_name VARCHAR(120) NOT NULL,
    research_objective VARCHAR(255) NOT NULL,
    description TEXT,
    dataset_version VARCHAR(64) NOT NULL,
    feature_groups_json TEXT NOT NULL DEFAULT '[]',
    algorithm VARCHAR(50) NOT NULL,
    hyperparameters_json TEXT NOT NULL DEFAULT '{}',
    evaluation_strategy VARCHAR(40) NOT NULL DEFAULT 'GROUP_CHRONOLOGICAL',
    random_seed INT NOT NULL DEFAULT 42,
    config_json TEXT NOT NULL DEFAULT '{}',
    config_checksum VARCHAR(128) NOT NULL,
    validation_status VARCHAR(30) NOT NULL DEFAULT 'VALIDATED',
    created_by VARCHAR(120) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_exp_cfg_dataset ON fraud_experiment_configs(dataset_version, created_at DESC);

CREATE TABLE IF NOT EXISTS fraud_experiment_batches (
    id BIGSERIAL PRIMARY KEY,
    batch_id VARCHAR(64) NOT NULL UNIQUE,
    batch_name VARCHAR(120) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'QUEUED',
    max_concurrency INT NOT NULL DEFAULT 2,
    max_retries INT NOT NULL DEFAULT 2,
    total_runs INT NOT NULL DEFAULT 0,
    completed_runs INT NOT NULL DEFAULT 0,
    failed_runs INT NOT NULL DEFAULT 0,
    cancelled_runs INT NOT NULL DEFAULT 0,
    idempotency_key VARCHAR(128) UNIQUE,
    created_by VARCHAR(120) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX IF NOT EXISTS idx_exp_batch_status ON fraud_experiment_batches(status, created_at DESC);

CREATE TABLE IF NOT EXISTS fraud_experiment_runs (
    id BIGSERIAL PRIMARY KEY,
    run_id VARCHAR(64) NOT NULL UNIQUE,
    batch_id VARCHAR(64) REFERENCES fraud_experiment_batches(batch_id) ON DELETE SET NULL,
    config_id VARCHAR(64) NOT NULL,
    config_checksum VARCHAR(128) NOT NULL,
    dataset_version VARCHAR(64) NOT NULL,
    dataset_checksum VARCHAR(128),
    algorithm VARCHAR(50) NOT NULL,
    random_seed INT NOT NULL DEFAULT 42,
    status VARCHAR(30) NOT NULL DEFAULT 'CREATED',
    reproducibility_status VARCHAR(40) NOT NULL DEFAULT 'CONFIGURATION_REPRODUCIBLE',
    reproducibility_json TEXT NOT NULL DEFAULT '{}',
    metrics_json TEXT NOT NULL DEFAULT '{}',
    failure_category VARCHAR(60),
    failure_reason VARCHAR(500),
    failure_stage VARCHAR(60),
    retry_eligible BOOLEAN NOT NULL DEFAULT FALSE,
    retry_count INT NOT NULL DEFAULT 0,
    previous_run_id VARCHAR(64),
    execution_log TEXT NOT NULL DEFAULT '',
    duration_ms DOUBLE PRECISION,
    created_by VARCHAR(120) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    started_at TIMESTAMP WITH TIME ZONE,
    completed_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX IF NOT EXISTS idx_exp_run_batch ON fraud_experiment_runs(batch_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_exp_run_status ON fraud_experiment_runs(status, created_at DESC);

CREATE TABLE IF NOT EXISTS fraud_research_artifacts (
    id BIGSERIAL PRIMARY KEY,
    artifact_id VARCHAR(64) NOT NULL UNIQUE,
    run_id VARCHAR(64) NOT NULL,
    artifact_type VARCHAR(50) NOT NULL,
    artifact_path VARCHAR(255) NOT NULL,
    sha256_checksum VARCHAR(128) NOT NULL,
    size_bytes BIGINT NOT NULL DEFAULT 0,
    integrity_status VARCHAR(30) NOT NULL DEFAULT 'VERIFIED',
    metadata_json TEXT NOT NULL DEFAULT '{}',
    created_by VARCHAR(120) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_res_art_run ON fraud_research_artifacts(run_id, created_at DESC);

CREATE TABLE IF NOT EXISTS fraud_research_evidence_bundles (
    id BIGSERIAL PRIMARY KEY,
    bundle_id VARCHAR(64) NOT NULL UNIQUE,
    dataset_version VARCHAR(64) NOT NULL,
    bundle_checksum VARCHAR(128) NOT NULL,
    completeness_status VARCHAR(40) NOT NULL DEFAULT 'INCOMPLETE_EVIDENCE',
    bundle_json TEXT NOT NULL DEFAULT '{}',
    missing_evidence_json TEXT NOT NULL DEFAULT '[]',
    created_by VARCHAR(120) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_res_bundle_ds ON fraud_research_evidence_bundles(dataset_version, created_at DESC);
