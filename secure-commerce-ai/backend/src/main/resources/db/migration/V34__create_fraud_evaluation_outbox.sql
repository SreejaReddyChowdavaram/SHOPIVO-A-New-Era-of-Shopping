-- ==============================================================================
-- V34: Create Fraud Evaluation Outbox Table
-- Purpose: Guarantees reliable, asynchronous, transactional fraud evaluation without
--          blocking checkout or dropping evaluation events under thread pool saturation.
-- Mode: Transactional Outbox Pattern with Distributed Lease Claiming
-- ==============================================================================

CREATE TABLE IF NOT EXISTS fraud_evaluation_outbox (
    id              BIGSERIAL PRIMARY KEY,
    order_id        BIGINT NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    customer_id     BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    status          VARCHAR(30) NOT NULL DEFAULT 'PENDING', -- PENDING, PROCESSING, COMPLETED, FAILED
    attempt_count   INT NOT NULL DEFAULT 0,
    max_attempts    INT NOT NULL DEFAULT 3,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_attempt_at TIMESTAMPTZ,
    last_error      TEXT,
    claimed_at      TIMESTAMPTZ,
    lease_expires_at TIMESTAMPTZ,
    claimed_by      VARCHAR(100),
    idempotency_key VARCHAR(100) NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    completed_at    TIMESTAMPTZ,
    CONSTRAINT uq_fraud_outbox_order UNIQUE (order_id),
    CONSTRAINT uq_fraud_outbox_idempotency UNIQUE (idempotency_key)
);

CREATE INDEX IF NOT EXISTS idx_fraud_outbox_claim 
ON fraud_evaluation_outbox(status, next_attempt_at, lease_expires_at);

CREATE INDEX IF NOT EXISTS idx_fraud_outbox_order 
ON fraud_evaluation_outbox(order_id);
