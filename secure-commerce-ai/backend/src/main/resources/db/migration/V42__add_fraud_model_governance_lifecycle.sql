-- V42__add_fraud_model_governance_lifecycle.sql
-- Additive, non-destructive migration for ML Model Governance Lifecycle & Immutable Audit Trail.
-- Approved models remain INACTIVE; rule-based Fraud Engine remains authoritative.

ALTER TABLE fraud_model_metadata
    ADD COLUMN IF NOT EXISTS governance_status VARCHAR(30) NOT NULL DEFAULT 'REGISTERED',
    ADD COLUMN IF NOT EXISTS validation_status VARCHAR(40) NOT NULL DEFAULT 'NOT_VALIDATED',
    ADD COLUMN IF NOT EXISTS validation_report_ref VARCHAR(100),
    ADD COLUMN IF NOT EXISTS experiment_id VARCHAR(64),
    ADD COLUMN IF NOT EXISTS dataset_checksum VARCHAR(64),
    ADD COLUMN IF NOT EXISTS feature_manifest_checksum VARCHAR(64),
    ADD COLUMN IF NOT EXISTS artifact_checksum VARCHAR(64),
    ADD COLUMN IF NOT EXISTS validated_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS approved_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS approved_by VARCHAR(100),
    ADD COLUMN IF NOT EXISTS rejected_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS rejection_reason TEXT,
    ADD COLUMN IF NOT EXISTS archived_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS governance_notes TEXT,
    ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

CREATE INDEX IF NOT EXISTS idx_fraud_models_gov_status ON fraud_model_metadata(governance_status);

CREATE TABLE IF NOT EXISTS fraud_model_governance_audit (
    id BIGSERIAL PRIMARY KEY,
    model_id VARCHAR(50) NOT NULL,
    action VARCHAR(40) NOT NULL,
    previous_status VARCHAR(30),
    new_status VARCHAR(30) NOT NULL,
    administrator_id VARCHAR(100) NOT NULL,
    reason TEXT,
    evidence_checksum VARCHAR(64),
    correlation_id VARCHAR(64),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_gov_audit_model ON fraud_model_governance_audit(model_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_gov_audit_created ON fraud_model_governance_audit(created_at DESC);
