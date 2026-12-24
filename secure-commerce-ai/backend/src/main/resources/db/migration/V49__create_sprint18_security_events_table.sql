-- V49__create_sprint18_security_events_table.sql
-- Additive, non-destructive schema for Sprint 18:
-- Research Security Event Framework & Threat Hardening.

CREATE TABLE IF NOT EXISTS fraud_research_security_events (
    id BIGSERIAL PRIMARY KEY,
    event_id VARCHAR(64) NOT NULL UNIQUE,
    category VARCHAR(40) NOT NULL,
    event_type VARCHAR(60) NOT NULL,
    actor_ref VARCHAR(120) NOT NULL,
    operation VARCHAR(120) NOT NULL,
    resource_type VARCHAR(60),
    resource_ref VARCHAR(120),
    outcome VARCHAR(30) NOT NULL,
    correlation_id VARCHAR(64),
    reason VARCHAR(500),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_res_sec_ev_cat ON fraud_research_security_events(category, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_res_sec_ev_out ON fraud_research_security_events(outcome, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_res_sec_ev_created ON fraud_research_security_events(created_at DESC);
