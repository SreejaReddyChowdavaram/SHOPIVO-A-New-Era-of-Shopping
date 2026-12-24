-- V38__create_fraud_governance_and_canary.sql
-- Additive, non-destructive schema for Sprint 4:
-- Dual-Approval Promotion Governance, Controlled Canary, Hybrid Score Experiments & Monitoring.
-- All canary/hybrid features remain DISABLED by default.

-- 1. Model Promotion Requests (Dual-Approval + Optimistic Locking)
CREATE TABLE IF NOT EXISTS fraud_model_promotion_requests (
    id BIGSERIAL PRIMARY KEY,
    request_id VARCHAR(64) NOT NULL UNIQUE,
    model_id VARCHAR(64) NOT NULL,
    model_version VARCHAR(30) NOT NULL,
    current_status VARCHAR(20) NOT NULL,
    target_status VARCHAR(20) NOT NULL,
    deployment_mode VARCHAR(30) NOT NULL,
    canary_percentage INT NOT NULL DEFAULT 0 CHECK (canary_percentage IN (0, 1, 5, 10)),
    rule_weight DOUBLE PRECISION NOT NULL DEFAULT 1.0 CHECK (rule_weight >= 0.0 AND rule_weight <= 1.0),
    ml_weight DOUBLE PRECISION NOT NULL DEFAULT 0.0 CHECK (ml_weight >= 0.0 AND ml_weight <= 1.0),
    evaluation_id VARCHAR(64) NOT NULL,
    reason TEXT NOT NULL,
    requested_by VARCHAR(100) NOT NULL,
    request_status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    reviewed_by VARCHAR(100),
    review_notes TEXT,
    reviewed_at TIMESTAMP WITH TIME ZONE,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_promo_req_status ON fraud_model_promotion_requests(request_status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_promo_req_model ON fraud_model_promotion_requests(model_id, model_version);

-- 2. Server-Authoritative Canary Configuration (Disabled by default)
CREATE TABLE IF NOT EXISTS fraud_canary_configurations (
    id BIGSERIAL PRIMARY KEY,
    config_key VARCHAR(50) NOT NULL UNIQUE,
    canary_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    canary_status VARCHAR(30) NOT NULL DEFAULT 'DISABLED',
    canary_percentage INT NOT NULL DEFAULT 0 CHECK (canary_percentage IN (0, 1, 5, 10)),
    model_id VARCHAR(64) NOT NULL DEFAULT 'NONE',
    model_version VARCHAR(30) NOT NULL DEFAULT '0.0.0',
    rule_weight DOUBLE PRECISION NOT NULL DEFAULT 1.0,
    ml_weight DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    min_eligible_sample_size INT NOT NULL DEFAULT 30,
    max_failure_rate DOUBLE PRECISION NOT NULL DEFAULT 0.10,
    max_p95_latency_ms DOUBLE PRECISION NOT NULL DEFAULT 500.0,
    max_disagreement_rate DOUBLE PRECISION NOT NULL DEFAULT 0.40,
    approved_request_id VARCHAR(64),
    start_time TIMESTAMP WITH TIME ZONE,
    end_time TIMESTAMP WITH TIME ZONE,
    updated_by VARCHAR(100) NOT NULL DEFAULT 'SYSTEM',
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 3. Deterministic Canary Assignment Ledger
CREATE TABLE IF NOT EXISTS fraud_canary_assignments (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL UNIQUE REFERENCES orders(id) ON DELETE CASCADE,
    customer_bucket INT NOT NULL CHECK (customer_bucket >= 0 AND customer_bucket < 100),
    assigned_to_canary BOOLEAN NOT NULL,
    model_id VARCHAR(64) NOT NULL,
    model_version VARCHAR(30) NOT NULL,
    config_id BIGINT REFERENCES fraud_canary_configurations(id) ON DELETE SET NULL,
    assigned_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_canary_assign_canary ON fraud_canary_assignments(assigned_to_canary, assigned_at DESC);

-- 4. Isolated Experimental Hybrid Score Ledger
CREATE TABLE IF NOT EXISTS fraud_hybrid_score_experiments (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    rule_score INT NOT NULL,
    ml_probability DOUBLE PRECISION,
    rule_weight DOUBLE PRECISION NOT NULL,
    ml_weight DOUBLE PRECISION NOT NULL,
    hybrid_score INT,
    status VARCHAR(30) NOT NULL,
    model_id VARCHAR(64) NOT NULL,
    model_version VARCHAR(30) NOT NULL,
    feature_schema_version VARCHAR(20) NOT NULL DEFAULT '1.0.0',
    computed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_hybrid_exp_order ON fraud_hybrid_score_experiments(order_id);
CREATE INDEX IF NOT EXISTS idx_hybrid_exp_computed ON fraud_hybrid_score_experiments(computed_at DESC);

-- 5. Canary Monitoring & Passive Rollback Snapshots
CREATE TABLE IF NOT EXISTS fraud_canary_monitoring_snapshots (
    id BIGSERIAL PRIMARY KEY,
    monitoring_status VARCHAR(30) NOT NULL,
    canary_orders BIGINT NOT NULL DEFAULT 0,
    non_canary_orders BIGINT NOT NULL DEFAULT 0,
    inference_success_rate DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    inference_failure_rate DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    avg_latency_ms DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    p95_latency_ms DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    disagreement_rate DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    rollback_recommended BOOLEAN NOT NULL DEFAULT FALSE,
    rollback_reasons_json TEXT NOT NULL DEFAULT '[]',
    model_id VARCHAR(64) NOT NULL DEFAULT 'NONE',
    model_version VARCHAR(30) NOT NULL DEFAULT '0.0.0',
    snapshot_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_canary_mon_snap_at ON fraud_canary_monitoring_snapshots(snapshot_at DESC);
