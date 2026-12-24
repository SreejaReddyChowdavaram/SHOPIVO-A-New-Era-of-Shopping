-- V36__extend_fraud_shadow_evaluations_sprint_3c.sql
-- Additive, non-destructive migration for Sprint 3C Shadow-Mode ML Integration.
-- Never modifies V1-V35 or drops existing data.

ALTER TABLE fraud_shadow_evaluations
    ADD COLUMN IF NOT EXISTS ml_probability DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS ml_threshold DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS ml_prediction VARCHAR(30),
    ADD COLUMN IF NOT EXISTS feature_schema_version VARCHAR(20),
    ADD COLUMN IF NOT EXISTS agreement BOOLEAN,
    ADD COLUMN IF NOT EXISTS disagreement_type VARCHAR(40),
    ADD COLUMN IF NOT EXISTS evaluation_status VARCHAR(40) NOT NULL DEFAULT 'COMPLETED',
    ADD COLUMN IF NOT EXISTS failure_reason VARCHAR(255);

CREATE INDEX IF NOT EXISTS idx_fraud_shadow_status
    ON fraud_shadow_evaluations(evaluation_status, evaluated_at DESC);

CREATE INDEX IF NOT EXISTS idx_fraud_shadow_agreement
    ON fraud_shadow_evaluations(agreement, evaluated_at DESC);

CREATE INDEX IF NOT EXISTS idx_fraud_shadow_model_version
    ON fraud_shadow_evaluations(model_version, evaluated_at DESC);

CREATE UNIQUE INDEX IF NOT EXISTS uq_fraud_shadow_order_model_ver
    ON fraud_shadow_evaluations(order_id, model_id, model_version)
    WHERE evaluation_status = 'COMPLETED';
