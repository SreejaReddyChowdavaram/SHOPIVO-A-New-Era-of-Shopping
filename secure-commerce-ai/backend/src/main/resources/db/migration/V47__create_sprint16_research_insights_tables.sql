-- V47__create_sprint16_research_insights_tables.sql
-- Additive, non-destructive schema for Sprint 16:
-- Deterministic Research Insights Engine & Auditable Lifecycle History.

CREATE TABLE IF NOT EXISTS fraud_research_insights (
    id BIGSERIAL PRIMARY KEY,
    insight_id VARCHAR(64) NOT NULL UNIQUE,
    dedup_key VARCHAR(180) NOT NULL UNIQUE,
    category VARCHAR(40) NOT NULL,
    title VARCHAR(200) NOT NULL,
    observed_facts TEXT NOT NULL,
    system_interpretation TEXT NOT NULL,
    recommended_action TEXT NOT NULL,
    severity VARCHAR(20) NOT NULL,
    priority VARCHAR(10) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    rule_id VARCHAR(40) NOT NULL,
    rule_version VARCHAR(20) NOT NULL DEFAULT '1.0.0',
    confidence_classification VARCHAR(40) NOT NULL DEFAULT 'HIGH_EVIDENCE',
    evidence_refs_json TEXT NOT NULL DEFAULT '[]',
    related_entities_json TEXT NOT NULL DEFAULT '{}',
    occurrence_count INT NOT NULL DEFAULT 1,
    first_detected_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_detected_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    dismissal_reason TEXT,
    updated_by VARCHAR(120)
);

CREATE INDEX IF NOT EXISTS idx_res_ins_status ON fraud_research_insights(status, last_detected_at DESC);
CREATE INDEX IF NOT EXISTS idx_res_ins_cat ON fraud_research_insights(category, severity);

CREATE TABLE IF NOT EXISTS fraud_research_insight_history (
    id BIGSERIAL PRIMARY KEY,
    insight_id VARCHAR(64) NOT NULL,
    previous_status VARCHAR(30),
    new_status VARCHAR(30) NOT NULL,
    action_type VARCHAR(40) NOT NULL,
    actor_ref VARCHAR(120) NOT NULL,
    reason TEXT,
    rule_version VARCHAR(20) NOT NULL DEFAULT '1.0.0',
    changed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_res_ins_hist_id ON fraud_research_insight_history(insight_id, changed_at DESC);
