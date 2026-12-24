-- V41__extend_fraud_ml_experiments_validation.sql
-- Additive, non-destructive migration for Sprint 7: Generalization Validation & Operational Benchmarking.

ALTER TABLE fraud_ml_experiments
    ADD COLUMN IF NOT EXISTS validation_status VARCHAR(40) NOT NULL DEFAULT 'NOT_VALIDATED',
    ADD COLUMN IF NOT EXISTS readiness_json TEXT NOT NULL DEFAULT '{}',
    ADD COLUMN IF NOT EXISTS validation_report_json TEXT NOT NULL DEFAULT '{}',
    ADD COLUMN IF NOT EXISTS benchmark_json TEXT NOT NULL DEFAULT '{}';
