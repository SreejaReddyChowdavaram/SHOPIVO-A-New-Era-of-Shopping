-- V37__create_fraud_model_evaluations.sql
-- Additive, non-destructive table for persisting Sprint 3D versioned ML evaluation & calibration reports.

CREATE TABLE IF NOT EXISTS fraud_model_evaluations (
    id BIGSERIAL PRIMARY KEY,
    evaluation_id VARCHAR(64) NOT NULL UNIQUE,
    evaluation_version VARCHAR(20) NOT NULL DEFAULT '1.0.0',
    model_id VARCHAR(64) NOT NULL,
    model_name VARCHAR(100) NOT NULL,
    model_version VARCHAR(30) NOT NULL,
    model_checksum VARCHAR(128),
    feature_schema_version VARCHAR(20) NOT NULL DEFAULT '1.0.0',
    dataset_version VARCHAR(50) NOT NULL,
    sample_size INT NOT NULL DEFAULT 0,
    fraud_count INT NOT NULL DEFAULT 0,
    legitimate_count INT NOT NULL DEFAULT 0,
    label_coverage_pct DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    is_sufficient_sample BOOLEAN NOT NULL DEFAULT FALSE,
    dataset_quality_json TEXT NOT NULL,
    comparison_json TEXT NOT NULL,
    thresholds_json TEXT NOT NULL,
    calibration_json TEXT NOT NULL,
    limitations_json TEXT NOT NULL,
    evaluated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_fraud_model_eval_evaluated_at
    ON fraud_model_evaluations(evaluated_at DESC);

CREATE INDEX IF NOT EXISTS idx_fraud_model_eval_model_ver
    ON fraud_model_evaluations(model_id, model_version, evaluated_at DESC);
