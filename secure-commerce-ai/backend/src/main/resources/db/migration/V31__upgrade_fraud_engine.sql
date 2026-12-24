-- ==============================================================================
-- V31: Upgrade Fraud Engine (Engine Version 2.0)
-- Purpose: Adds engine versioning, performance indexes, and fraud audit enhancements
-- Mode: Monitoring & Review (Non-blocking)
-- ==============================================================================

-- 1. Add engine_version column to fraud_risk_scores
ALTER TABLE fraud_risk_scores 
ADD COLUMN IF NOT EXISTS engine_version VARCHAR(20) DEFAULT '2.0';

-- 2. Performance indexes for hybrid risk evaluations and duplicate alert checks
CREATE INDEX IF NOT EXISTS idx_fraud_alerts_order_status 
ON fraud_alerts(order_id, status);

CREATE INDEX IF NOT EXISTS idx_fraud_scores_user_time 
ON fraud_risk_scores(user_id, evaluated_at DESC);
