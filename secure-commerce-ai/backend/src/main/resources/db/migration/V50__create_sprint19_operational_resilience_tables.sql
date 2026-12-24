-- V50__create_sprint19_operational_resilience_tables.sql
--
-- Sprint 19: Operational Readiness, Disaster Recovery, Backup Validation & Resilience
-- Additive only. No existing tables modified.

-- ─────────────────────────────────────────────────────────────
-- 1. EXPERIMENT RECOVERY RECORDS
--    Tracks stale / interrupted experiment detection and recovery attempts.
-- ─────────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS fraud_experiment_recovery_records (
    id                   BIGSERIAL PRIMARY KEY,
    recovery_id          VARCHAR(64)  NOT NULL UNIQUE,
    run_id               VARCHAR(64)  NOT NULL,
    batch_id             VARCHAR(64),
    config_id            VARCHAR(64)  NOT NULL,
    detected_status      VARCHAR(30)  NOT NULL,          -- status when stale detected
    recovery_action      VARCHAR(60)  NOT NULL,          -- e.g. MARK_INTERRUPTED, MARK_FAILED
    recovery_status      VARCHAR(30)  NOT NULL DEFAULT 'PENDING',  -- PENDING, APPLIED, SKIPPED, FAILED
    stale_duration_ms    BIGINT,                          -- how long run was stale (ms)
    stale_since          TIMESTAMPTZ,
    failure_reason       TEXT,
    recovery_note        TEXT,
    initiated_by         VARCHAR(120) NOT NULL DEFAULT 'SYSTEM',
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    applied_at           TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_exp_recovery_run_id  ON fraud_experiment_recovery_records (run_id);
CREATE INDEX IF NOT EXISTS idx_exp_recovery_status  ON fraud_experiment_recovery_records (recovery_status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_exp_recovery_created ON fraud_experiment_recovery_records (created_at DESC);

-- ─────────────────────────────────────────────────────────────
-- 2. ARTIFACT INTEGRITY VALIDATION LOG
--    Records each artifact integrity check without modifying artifacts.
-- ─────────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS fraud_artifact_integrity_checks (
    id                   BIGSERIAL PRIMARY KEY,
    check_id             VARCHAR(64)  NOT NULL UNIQUE,
    artifact_id          VARCHAR(64)  NOT NULL,
    run_id               VARCHAR(64)  NOT NULL,
    artifact_type        VARCHAR(50)  NOT NULL,
    artifact_path        VARCHAR(255) NOT NULL,
    registered_checksum  VARCHAR(128) NOT NULL,
    observed_checksum    VARCHAR(128),
    registered_size_bytes BIGINT      NOT NULL,
    observed_size_bytes  BIGINT,
    file_exists          BOOLEAN      NOT NULL DEFAULT FALSE,
    checksum_matches     BOOLEAN,
    size_matches         BOOLEAN,
    validation_status    VARCHAR(30)  NOT NULL,  -- VALID, MISSING, CHECKSUM_MISMATCH, SIZE_MISMATCH, ERROR
    recommendation       TEXT,
    validated_by         VARCHAR(120) NOT NULL DEFAULT 'SYSTEM',
    validated_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_art_integrity_artifact  ON fraud_artifact_integrity_checks (artifact_id, validated_at DESC);
CREATE INDEX IF NOT EXISTS idx_art_integrity_status    ON fraud_artifact_integrity_checks (validation_status, validated_at DESC);
CREATE INDEX IF NOT EXISTS idx_art_integrity_run       ON fraud_artifact_integrity_checks (run_id, validated_at DESC);

-- ─────────────────────────────────────────────────────────────
-- 3. BACKUP VALIDATION METADATA
--    Framework for recording backup detection and validation findings.
--    Does NOT create or modify actual backups.
-- ─────────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS fraud_backup_validation_records (
    id                     BIGSERIAL PRIMARY KEY,
    validation_id          VARCHAR(64)  NOT NULL UNIQUE,
    backup_source          VARCHAR(120) NOT NULL,         -- e.g. POSTGRES_DUMP, DATASET_EXPORT
    backup_label           VARCHAR(120),
    backup_detected        BOOLEAN      NOT NULL DEFAULT FALSE,
    backup_path            VARCHAR(512),
    backup_size_bytes      BIGINT,
    backup_timestamp       TIMESTAMPTZ,
    registered_checksum    VARCHAR(128),
    observed_checksum      VARCHAR(128),
    checksum_verified      BOOLEAN,
    validation_status      VARCHAR(40)  NOT NULL,         -- NOT_CONFIGURED, DETECTED, INTEGRITY_VERIFIED, RESTORE_NOT_TESTED, FAILED
    restore_test_status    VARCHAR(40)  NOT NULL DEFAULT 'NOT_TESTED', -- NOT_TESTED, ISOLATED_ENV_REQUIRED
    validation_findings    TEXT,
    limitations_note       TEXT,
    validated_by           VARCHAR(120) NOT NULL DEFAULT 'SYSTEM',
    created_at             TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    validated_at           TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_backup_val_source  ON fraud_backup_validation_records (backup_source, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_backup_val_status  ON fraud_backup_validation_records (validation_status, created_at DESC);

-- ─────────────────────────────────────────────────────────────
-- 4. OPERATIONAL EVENTS LOG
--    Lightweight operational events: health checks, recovery attempts,
--    retry exhaustions, dependency failures (PII-free).
-- ─────────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS fraud_operational_events (
    id              BIGSERIAL PRIMARY KEY,
    event_id        VARCHAR(64)  NOT NULL UNIQUE,
    event_type      VARCHAR(60)  NOT NULL,   -- HEALTH_CHECK, RECOVERY_DETECTED, RETRY_EXHAUSTED, DEPENDENCY_FAILURE, INTEGRITY_VIOLATION
    event_category  VARCHAR(40)  NOT NULL,   -- DATABASE, EXPERIMENT, ARTIFACT, BACKUP, RESEARCH, APPLICATION
    severity        VARCHAR(20)  NOT NULL DEFAULT 'INFO',  -- INFO, WARN, ERROR, CRITICAL
    resource_type   VARCHAR(60),
    resource_id     VARCHAR(64),
    description     TEXT         NOT NULL,
    metadata_json   TEXT         NOT NULL DEFAULT '{}',
    is_resolved     BOOLEAN      NOT NULL DEFAULT FALSE,
    resolution_note TEXT,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    resolved_at     TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_ops_event_type     ON fraud_operational_events (event_type, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_ops_event_severity ON fraud_operational_events (severity, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_ops_event_category ON fraud_operational_events (event_category, is_resolved, created_at DESC);

-- ─────────────────────────────────────────────────────────────
-- 5. RETRY ATTEMPT LOG
--    Records retry attempts across research operations.
-- ─────────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS fraud_retry_attempt_log (
    id                BIGSERIAL PRIMARY KEY,
    attempt_id        VARCHAR(64)  NOT NULL UNIQUE,
    operation_type    VARCHAR(60)  NOT NULL,  -- EXPERIMENT_RUN, EVIDENCE_BUNDLE, INTEGRITY_CHECK, EXPORT
    operation_id      VARCHAR(64)  NOT NULL,
    attempt_number    INT          NOT NULL,
    max_attempts      INT          NOT NULL,
    outcome           VARCHAR(30)  NOT NULL,  -- SUCCESS, FAILED, EXHAUSTED, SKIPPED
    failure_category  VARCHAR(60),
    failure_reason    TEXT,
    is_retryable      BOOLEAN      NOT NULL DEFAULT FALSE,
    backoff_ms        BIGINT,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_retry_op      ON fraud_retry_attempt_log (operation_type, operation_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_retry_outcome ON fraud_retry_attempt_log (outcome, created_at DESC);

-- ─────────────────────────────────────────────────────────────
-- 6. RECOVERY RECOMMENDATIONS
--    Analyst-facing recovery guidance, generated from integrity/health checks.
-- ─────────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS fraud_recovery_recommendations (
    id                 BIGSERIAL PRIMARY KEY,
    recommendation_id  VARCHAR(64)  NOT NULL UNIQUE,
    failure_category   VARCHAR(60)  NOT NULL,   -- STALE_EXPERIMENT, MISSING_ARTIFACT, CHECKSUM_MISMATCH, DB_HEALTH, BACKUP_NOT_CONFIGURED
    affected_resource  VARCHAR(60),
    resource_id        VARCHAR(64),
    severity           VARCHAR(20)  NOT NULL,    -- LOW, MEDIUM, HIGH, CRITICAL
    observed_evidence  TEXT         NOT NULL,
    recommended_action TEXT         NOT NULL,
    recovery_status    VARCHAR(30)  NOT NULL DEFAULT 'OPEN',  -- OPEN, IN_PROGRESS, RESOLVED, DISMISSED
    resolution_note    TEXT,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    resolved_at        TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_rec_rec_category ON fraud_recovery_recommendations (failure_category, recovery_status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_rec_rec_severity ON fraud_recovery_recommendations (severity, recovery_status, created_at DESC);
