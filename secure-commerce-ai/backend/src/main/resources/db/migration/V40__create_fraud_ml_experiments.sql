-- V40__create_fraud_ml_experiments.sql
-- Additive, non-destructive schema for Sprint 6: Reproducible ML Experiment Registry.

CREATE TABLE IF NOT EXISTS fraud_ml_experiments (
    id BIGSERIAL PRIMARY KEY,
    experiment_id VARCHAR(64) NOT NULL UNIQUE,
    experiment_name VARCHAR(120) NOT NULL,
    description TEXT,
    algorithm VARCHAR(50) NOT NULL,
    dataset_version VARCHAR(64) NOT NULL,
    feature_schema_version VARCHAR(20) NOT NULL DEFAULT '1.0.0',
    label_schema_version VARCHAR(20) NOT NULL DEFAULT '1.0.0',
    split_strategy VARCHAR(30) NOT NULL,
    random_seed INT NOT NULL DEFAULT 42,
    imbalance_strategy VARCHAR(30) NOT NULL DEFAULT 'class_weight',
    max_combinations INT NOT NULL DEFAULT 1,
    hyperparameters_json TEXT NOT NULL DEFAULT '{}',
    training_config_json TEXT NOT NULL DEFAULT '{}',
    dataset_checksum VARCHAR(128),
    manifest_checksum VARCHAR(128),
    artifact_checksum VARCHAR(128),
    artifact_path VARCHAR(255),
    metrics_json TEXT NOT NULL DEFAULT '{}',
    calibration_json TEXT NOT NULL DEFAULT '{}',
    explainability_json TEXT NOT NULL DEFAULT '{}',
    status VARCHAR(20) NOT NULL DEFAULT 'QUEUED',
    failure_reason VARCHAR(500),
    training_duration_ms DOUBLE PRECISION,
    inference_latency_ms DOUBLE PRECISION,
    p95_latency_ms DOUBLE PRECISION,
    artifact_size_bytes BIGINT,
    python_version VARCHAR(30),
    library_versions_json TEXT,
    created_by VARCHAR(100) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX IF NOT EXISTS idx_ml_exp_status ON fraud_ml_experiments(status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_ml_exp_dataset ON fraud_ml_experiments(dataset_version, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_ml_exp_algo ON fraud_ml_experiments(algorithm, created_at DESC);
