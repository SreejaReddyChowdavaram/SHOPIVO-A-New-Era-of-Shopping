-- V44__create_sprint10_label_and_dataset_governance.sql
-- Additive, non-destructive schema for Sprint 10:
-- Trusted Fraud Label Management, Immutable Label History,
-- Leakage-Safe Dataset Manifests & Dataset Access Audit Trail.

CREATE TABLE IF NOT EXISTS fraud_trusted_labels (
    id BIGSERIAL PRIMARY KEY,
    label_uuid VARCHAR(64) NOT NULL UNIQUE,
    order_id BIGINT NOT NULL UNIQUE REFERENCES orders(id) ON DELETE CASCADE,
    alert_id BIGINT REFERENCES fraud_alerts(id) ON DELETE SET NULL,
    adjudication_outcome VARCHAR(40) NOT NULL,
    review_status VARCHAR(30) NOT NULL DEFAULT 'PENDING_REVIEW',
    label_source VARCHAR(40) NOT NULL DEFAULT 'ADMIN_ADJUDICATION',
    adjudicator_ref VARCHAR(120) NOT NULL,
    adjudicated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    label_available_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    evidence_reference VARCHAR(255),
    confidence_score DOUBLE PRECISION,
    label_version INT NOT NULL DEFAULT 1,
    correlation_id VARCHAR(64) NOT NULL,
    dispute_flag BOOLEAN NOT NULL DEFAULT FALSE,
    dispute_reason TEXT,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_trusted_labels_outcome ON fraud_trusted_labels(adjudication_outcome);
CREATE INDEX IF NOT EXISTS idx_trusted_labels_review ON fraud_trusted_labels(review_status);
CREATE INDEX IF NOT EXISTS idx_trusted_labels_available ON fraud_trusted_labels(label_available_at DESC);

CREATE TABLE IF NOT EXISTS fraud_trusted_label_history (
    id BIGSERIAL PRIMARY KEY,
    label_id BIGINT NOT NULL REFERENCES fraud_trusted_labels(id) ON DELETE CASCADE,
    label_version INT NOT NULL,
    previous_outcome VARCHAR(40),
    new_outcome VARCHAR(40) NOT NULL,
    previous_review_status VARCHAR(30),
    new_review_status VARCHAR(30) NOT NULL,
    actor_ref VARCHAR(120) NOT NULL,
    correction_reason TEXT,
    evidence_reference VARCHAR(255),
    correlation_id VARCHAR(64) NOT NULL,
    changed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_trusted_label_hist_label ON fraud_trusted_label_history(label_id, label_version DESC);

ALTER TABLE fraud_dataset_versions
    ADD COLUMN IF NOT EXISTS label_schema_version VARCHAR(20) NOT NULL DEFAULT '1.0.0',
    ADD COLUMN IF NOT EXISTS construction_mode VARCHAR(40) NOT NULL DEFAULT 'STRICT_ADJUDICATED',
    ADD COLUMN IF NOT EXISTS split_strategy VARCHAR(40) NOT NULL DEFAULT 'GROUP_CHRONOLOGICAL',
    ADD COLUMN IF NOT EXISTS temporal_cutoff TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS label_availability_cutoff TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS feature_manifest_checksum VARCHAR(128),
    ADD COLUMN IF NOT EXISTS manifest_json TEXT NOT NULL DEFAULT '{}',
    ADD COLUMN IF NOT EXISTS leakage_report_json TEXT NOT NULL DEFAULT '{}',
    ADD COLUMN IF NOT EXISTS readiness_report_json TEXT NOT NULL DEFAULT '{}',
    ADD COLUMN IF NOT EXISTS generation_status VARCHAR(30) NOT NULL DEFAULT 'COMPLETED',
    ADD COLUMN IF NOT EXISTS leakage_status VARCHAR(30) NOT NULL DEFAULT 'PASSED',
    ADD COLUMN IF NOT EXISTS readiness_status VARCHAR(30) NOT NULL DEFAULT 'NOT_READY';

CREATE TABLE IF NOT EXISTS fraud_dataset_access_logs (
    id BIGSERIAL PRIMARY KEY,
    dataset_version VARCHAR(64) NOT NULL,
    action_type VARCHAR(40) NOT NULL,
    actor_ref VARCHAR(120) NOT NULL,
    ip_address VARCHAR(64),
    record_count INT NOT NULL DEFAULT 0,
    export_format VARCHAR(20),
    correlation_id VARCHAR(64) NOT NULL,
    accessed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_dataset_access_ver ON fraud_dataset_access_logs(dataset_version, accessed_at DESC);
