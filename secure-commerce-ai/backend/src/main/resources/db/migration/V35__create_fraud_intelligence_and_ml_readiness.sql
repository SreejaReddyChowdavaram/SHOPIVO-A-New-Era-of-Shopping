-- V35__create_fraud_intelligence_and_ml_readiness.sql
-- Additive schema expansion for Fraud Intelligence, Explainability, Model Registry & Shadow Mode

-- 1. Explainable Fraud Risk Snapshot
CREATE TABLE IF NOT EXISTS fraud_risk_explanations (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    risk_score_id BIGINT REFERENCES fraud_risk_scores(id) ON DELETE SET NULL,
    risk_score INT NOT NULL,
    risk_level VARCHAR(20) NOT NULL,
    engine_version VARCHAR(20) NOT NULL DEFAULT '2.0',
    explanation_summary TEXT NOT NULL,
    rule_contributions TEXT NOT NULL,
    feature_snapshot TEXT NOT NULL,
    evaluated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_fraud_explanations_order ON fraud_risk_explanations(order_id);
CREATE INDEX IF NOT EXISTS idx_fraud_explanations_risk_score ON fraud_risk_explanations(risk_score_id);
CREATE INDEX IF NOT EXISTS idx_fraud_explanations_eval_at ON fraud_risk_explanations(evaluated_at DESC);

-- 2. ML Model Metadata and Lifecycle Management
CREATE TABLE IF NOT EXISTS fraud_model_metadata (
    id BIGSERIAL PRIMARY KEY,
    model_id VARCHAR(50) NOT NULL UNIQUE,
    model_name VARCHAR(100) NOT NULL,
    model_version VARCHAR(30) NOT NULL,
    model_type VARCHAR(50) NOT NULL,
    feature_schema_version VARCHAR(20) NOT NULL DEFAULT '1.0.0',
    training_dataset_version VARCHAR(50),
    evaluation_metrics TEXT,
    status VARCHAR(20) NOT NULL DEFAULT 'INACTIVE',
    description TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_fraud_models_status ON fraud_model_metadata(status);

-- 3. Shadow Mode Dual-Evaluation Comparison Ledger
CREATE TABLE IF NOT EXISTS fraud_shadow_evaluations (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    rule_risk_score INT NOT NULL,
    rule_risk_level VARCHAR(20) NOT NULL,
    model_id VARCHAR(50) NOT NULL,
    model_version VARCHAR(30) NOT NULL,
    model_score INT NOT NULL,
    model_confidence DOUBLE PRECISION,
    score_disagreement INT NOT NULL,
    inference_time_ms BIGINT NOT NULL DEFAULT 0,
    evaluated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_fraud_shadow_order ON fraud_shadow_evaluations(order_id);
CREATE INDEX IF NOT EXISTS idx_fraud_shadow_model ON fraud_shadow_evaluations(model_id, evaluated_at DESC);
CREATE INDEX IF NOT EXISTS idx_fraud_shadow_disagreement ON fraud_shadow_evaluations(score_disagreement DESC);

-- 4. Fraud Intelligence Audit Trail (Compliance & Data Export Logging)
CREATE TABLE IF NOT EXISTS fraud_audit_logs (
    id BIGSERIAL PRIMARY KEY,
    action VARCHAR(50) NOT NULL,
    performed_by VARCHAR(100) NOT NULL,
    details TEXT,
    ip_address VARCHAR(50),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_fraud_audit_logs_action ON fraud_audit_logs(action, created_at DESC);
