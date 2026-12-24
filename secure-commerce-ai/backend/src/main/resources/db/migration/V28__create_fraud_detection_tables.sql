-- ==============================================================================
-- V28: Create Fraud Detection and Risk Scoring Tables
-- Purpose: Real-time risk evaluation and suspicious activity monitoring.
-- Mode: Monitoring & Review (Non-blocking)
-- ==============================================================================

-- 1. Table: fraud_risk_scores
-- Stores transaction risk evaluation details and explainable risk factor breakdown
CREATE TABLE IF NOT EXISTS fraud_risk_scores (
    id              BIGSERIAL PRIMARY KEY,
    order_id        BIGINT REFERENCES orders(id) ON DELETE CASCADE,
    payment_id      BIGINT REFERENCES payments(id) ON DELETE SET NULL,
    user_id         BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    risk_score      INT NOT NULL CHECK (risk_score BETWEEN 0 AND 100),
    risk_level      VARCHAR(20) NOT NULL, -- LOW (0-29), MEDIUM (30-59), HIGH (60-79), CRITICAL (80-100)
    risk_factors    TEXT NOT NULL,        -- JSON-serialized array of triggered risk factor objects
    decision        VARCHAR(30) NOT NULL DEFAULT 'MONITOR', -- MONITOR, REVIEW, APPROVED
    evaluated_at    TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_fraud_scores_order ON fraud_risk_scores(order_id);
CREATE INDEX IF NOT EXISTS idx_fraud_scores_user ON fraud_risk_scores(user_id);
CREATE INDEX IF NOT EXISTS idx_fraud_scores_level ON fraud_risk_scores(risk_level);
CREATE INDEX IF NOT EXISTS idx_fraud_scores_evaluated_at ON fraud_risk_scores(evaluated_at DESC);

-- 2. Table: fraud_alerts
-- Stores administrative alerts for transactions or user behaviors exceeding risk thresholds
CREATE TABLE IF NOT EXISTS fraud_alerts (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    order_id        BIGINT REFERENCES orders(id) ON DELETE SET NULL,
    alert_type      VARCHAR(50) NOT NULL, -- VELOCITY_BURST, HIGH_VALUE_ANOMALY, PAYMENT_FAILURE_BURST, NEW_ACCOUNT_HIGH_VALUE, GEOGRAPHIC_ANOMALY, COMBINED_RISK
    severity        VARCHAR(20) NOT NULL, -- LOW, MEDIUM, HIGH, CRITICAL
    description     TEXT NOT NULL,
    status          VARCHAR(30) NOT NULL DEFAULT 'OPEN', -- OPEN, INVESTIGATING, RESOLVED, FALSE_POSITIVE
    resolution_note TEXT,
    resolved_by     BIGINT REFERENCES users(id) ON DELETE SET NULL,
    resolved_at     TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_fraud_alerts_user ON fraud_alerts(user_id);
CREATE INDEX IF NOT EXISTS idx_fraud_alerts_order ON fraud_alerts(order_id);
CREATE INDEX IF NOT EXISTS idx_fraud_alerts_status ON fraud_alerts(status);
CREATE INDEX IF NOT EXISTS idx_fraud_alerts_severity ON fraud_alerts(severity);
CREATE INDEX IF NOT EXISTS idx_fraud_alerts_created_at ON fraud_alerts(created_at DESC);
