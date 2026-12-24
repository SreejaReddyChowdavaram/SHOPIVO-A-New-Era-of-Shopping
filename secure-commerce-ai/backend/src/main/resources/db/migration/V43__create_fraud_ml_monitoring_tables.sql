-- V43__create_fraud_ml_monitoring_tables.sql
-- Additive, non-destructive migration for Sprint 9: Fraud ML Monitoring, Drift Detection & Observability.
-- Strictly observational and advisory; never activates ML or modifies live commerce.

CREATE TABLE IF NOT EXISTS fraud_ml_monitoring_configs (
    id BIGSERIAL PRIMARY KEY,
    config_key VARCHAR(50) NOT NULL UNIQUE,
    config_version VARCHAR(20) NOT NULL DEFAULT '1.0.0',
    psi_warning_threshold DOUBLE PRECISION NOT NULL DEFAULT 0.10,
    psi_critical_threshold DOUBLE PRECISION NOT NULL DEFAULT 0.25,
    ks_alpha DOUBLE PRECISION NOT NULL DEFAULT 0.05,
    js_warning_threshold DOUBLE PRECISION NOT NULL DEFAULT 0.10,
    max_missing_pct DOUBLE PRECISION NOT NULL DEFAULT 10.0,
    max_staleness_hours DOUBLE PRECISION NOT NULL DEFAULT 48.0,
    min_sample_size INT NOT NULL DEFAULT 30,
    alert_cooldown_minutes INT NOT NULL DEFAULT 60,
    updated_by VARCHAR(100) NOT NULL DEFAULT 'SYSTEM',
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS fraud_ml_monitoring_runs (
    id BIGSERIAL PRIMARY KEY,
    run_id VARCHAR(64) NOT NULL UNIQUE,
    config_version VARCHAR(20) NOT NULL DEFAULT '1.0.0',
    dataset_version VARCHAR(64),
    dataset_checksum VARCHAR(64),
    model_id VARCHAR(64),
    model_version VARCHAR(30),
    feature_schema_version VARCHAR(20) NOT NULL DEFAULT '1.0.0',
    data_origin VARCHAR(30) NOT NULL DEFAULT 'REAL_PERSISTED',
    reference_sample_size INT NOT NULL DEFAULT 0,
    current_sample_size INT NOT NULL DEFAULT 0,
    data_quality_score DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    data_quality_status VARCHAR(30) NOT NULL DEFAULT 'NO_DATA',
    drift_status VARCHAR(30) NOT NULL DEFAULT 'INSUFFICIENT_SAMPLE',
    performance_status VARCHAR(30) NOT NULL DEFAULT 'INSUFFICIENT_LABELS',
    overall_status VARCHAR(30) NOT NULL DEFAULT 'COMPLETED',
    drift_report_json TEXT NOT NULL DEFAULT '{}',
    data_quality_json TEXT NOT NULL DEFAULT '{}',
    performance_json TEXT NOT NULL DEFAULT '{}',
    alert_summary_json TEXT NOT NULL DEFAULT '{}',
    execution_duration_ms DOUBLE PRECISION,
    failure_details TEXT,
    triggered_by VARCHAR(100) NOT NULL DEFAULT 'ADMIN',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_ml_mon_runs_created ON fraud_ml_monitoring_runs(created_at DESC);
CREATE INDEX IF NOT EXISTS idx_ml_mon_runs_status ON fraud_ml_monitoring_runs(overall_status, created_at DESC);

CREATE TABLE IF NOT EXISTS fraud_ml_monitoring_alerts (
    id BIGSERIAL PRIMARY KEY,
    alert_id VARCHAR(64) NOT NULL UNIQUE,
    run_id VARCHAR(64) NOT NULL,
    category VARCHAR(40) NOT NULL,
    severity VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'OPEN',
    title VARCHAR(200) NOT NULL,
    message TEXT NOT NULL,
    evidence_json TEXT NOT NULL DEFAULT '{}',
    correlation_id VARCHAR(64),
    dedup_key VARCHAR(128) NOT NULL,
    acknowledged_by VARCHAR(100),
    acknowledged_at TIMESTAMP WITH TIME ZONE,
    resolved_by VARCHAR(100),
    resolved_at TIMESTAMP WITH TIME ZONE,
    resolution_notes TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_ml_mon_alerts_status ON fraud_ml_monitoring_alerts(status, severity, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_ml_mon_alerts_dedup ON fraud_ml_monitoring_alerts(dedup_key, created_at DESC);
