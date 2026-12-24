-- V39__create_fraud_adjudication_history_and_dataset_versions.sql
-- Additive, non-destructive schema for Sprint 5:
-- Immutable Adjudication History, Label Maturity & Immutable Dataset Versioning.

ALTER TABLE fraud_alerts
    ADD COLUMN IF NOT EXISTS label_maturity VARCHAR(30) NOT NULL DEFAULT 'NOT_REVIEWED',
    ADD COLUMN IF NOT EXISTS evidence_reference VARCHAR(255);

CREATE TABLE IF NOT EXISTS fraud_adjudication_history (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    alert_id BIGINT REFERENCES fraud_alerts(id) ON DELETE SET NULL,
    previous_outcome VARCHAR(30),
    new_outcome VARCHAR(30) NOT NULL,
    label_maturity VARCHAR(30) NOT NULL DEFAULT 'REVIEWED',
    evidence_reference VARCHAR(255),
    reason TEXT,
    adjudicated_by VARCHAR(100) NOT NULL,
    adjudicated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_adj_hist_order ON fraud_adjudication_history(order_id, adjudicated_at DESC);
CREATE INDEX IF NOT EXISTS idx_adj_hist_alert ON fraud_adjudication_history(alert_id, adjudicated_at DESC);

CREATE TABLE IF NOT EXISTS fraud_dataset_versions (
    id BIGSERIAL PRIMARY KEY,
    dataset_version VARCHAR(64) NOT NULL UNIQUE,
    schema_version VARCHAR(20) NOT NULL DEFAULT '1.0.0',
    feature_manifest_version VARCHAR(20) NOT NULL DEFAULT '1.0.0',
    source_period_start TIMESTAMP WITH TIME ZONE,
    source_period_end TIMESTAMP WITH TIME ZONE,
    eligible_count INT NOT NULL DEFAULT 0,
    excluded_count INT NOT NULL DEFAULT 0,
    fraud_count INT NOT NULL DEFAULT 0,
    legitimate_count INT NOT NULL DEFAULT 0,
    label_coverage_pct DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    class_distribution_json TEXT NOT NULL DEFAULT '{}',
    exclusion_summary_json TEXT NOT NULL DEFAULT '{}',
    data_quality_json TEXT NOT NULL DEFAULT '{}',
    export_checksum VARCHAR(128) NOT NULL,
    export_format VARCHAR(20) NOT NULL DEFAULT 'CSV',
    methodology TEXT NOT NULL,
    created_by VARCHAR(100) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_dataset_ver_created ON fraud_dataset_versions(created_at DESC);
