-- ==============================================================================
-- V33: Database-Level Active Fraud Alert Idempotency
-- Purpose: Prevents duplicate active (OPEN or INVESTIGATING) alerts for the same order across clustered instances
-- ==============================================================================

CREATE UNIQUE INDEX IF NOT EXISTS idx_fraud_alerts_active_order_unique
ON fraud_alerts (order_id)
WHERE status IN ('OPEN', 'INVESTIGATING');
