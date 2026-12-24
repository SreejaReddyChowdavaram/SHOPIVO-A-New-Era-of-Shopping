-- ==============================================================================
-- V32: Add Fraud Adjudication Outcome Model
-- Purpose: Separates alert workflow status from ground-truth fraud adjudication labels
-- Mode: Monitoring & Review (Non-blocking)
-- ==============================================================================

-- 1. Add adjudication fields to fraud_alerts
ALTER TABLE fraud_alerts 
ADD COLUMN IF NOT EXISTS adjudication_outcome VARCHAR(30) DEFAULT 'UNVERIFIED';

ALTER TABLE fraud_alerts 
ADD COLUMN IF NOT EXISTS adjudicated_by BIGINT REFERENCES users(id) ON DELETE SET NULL;

ALTER TABLE fraud_alerts 
ADD COLUMN IF NOT EXISTS adjudicated_at TIMESTAMPTZ;

ALTER TABLE fraud_alerts 
ADD COLUMN IF NOT EXISTS adjudication_notes TEXT;

-- 2. Performance index for verified label queries and training set exports
CREATE INDEX IF NOT EXISTS idx_fraud_alerts_adjudication_outcome 
ON fraud_alerts(adjudication_outcome);
