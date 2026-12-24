# SPRINT 19 — OPERATIONAL READINESS, DISASTER RECOVERY, BACKUP VALIDATION & RESILIENCE

**Project:** SHOPIVO (Secure Commerce AI)  
**Sprint:** 19  
**Date:** 2026-11-26

---

## 1. Overview

Sprint 19 builds a production-grade operational resilience layer on top of the existing SHOPIVO fraud research platform. All components are additive, backward-compatible, and read-only advisory by default.

> [!IMPORTANT]
> ML scoring remains **INACTIVE**. The fraud rule engine remains the **sole authoritative decision system**.  
> No data was deleted, no database was reset, no commit was created.

---

## 2. Architecture

```mermaid
flowchart TD
    A["AdminFraudController\n/admin/fraud/operations/**"] --> B["OperationalResilienceService"]
    B --> C["FraudExperimentRunRepository\n(stale detection)"]
    B --> D["FraudResearchArtifactRepository\n(integrity validation)"]
    B --> E["FraudExperimentRecoveryRecordRepository"]
    B --> F["FraudArtifactIntegrityCheckRepository"]
    B --> G["FraudBackupValidationRecordRepository"]
    B --> H["FraudOperationalEventRepository"]
    B --> I["FraudRetryAttemptLogRepository"]
    B --> J["FraudRecoveryRecommendationRepository"]
    B --> K["DataSource / JdbcTemplate\n(DB health check)"]
    A --> L["Tab 20 — Operations & Recovery Center\n(FraudIntelligence.jsx)"]
```

---

## 3. Database Schema (V50)

**Migration:** `V50__create_sprint19_operational_resilience_tables.sql`

| Table | Purpose |
|---|---|
| `fraud_experiment_recovery_records` | Stale experiment detection and INTERRUPTED marking records |
| `fraud_artifact_integrity_checks` | Read-only artifact file existence and checksum validation results |
| `fraud_backup_validation_records` | Backup detection and validation metadata framework |
| `fraud_operational_events` | PII-free operational event log (health, recovery, retry, integrity) |
| `fraud_retry_attempt_log` | Research operation retry attempt records |
| `fraud_recovery_recommendations` | Analyst-facing recovery guidance generated from health/integrity checks |

All tables are additive. No existing tables were modified.

---

## 4. Health Checks & Readiness (Phase B)

**Endpoint:** `GET /admin/fraud/operations/readiness`

Returns:
- Application health (JVM status, memory, processors)
- Database connectivity (via `JdbcTemplate` + raw `DataSource` fallback)
- Applied Flyway migration count (non-sensitive)
- Research subsystem availability (experiment run counts)
- Artifact storage accessibility
- Orchestration availability (pending recovery count)

> [!NOTE]
> Health checks expose **no secrets**, no connection strings, no passwords, no internal paths.

---

## 5. Experiment Interruption & Recovery (Phase C)

**Endpoint:** `POST /admin/fraud/operations/detect-stale-experiments`

Stale detection logic:
1. Query all `FraudExperimentRun` records with `status = RUNNING`.
2. Identify runs where `startedAt` is older than **60 minutes**.
3. Skip runs that already have a `PENDING` recovery record or ≥3 prior recovery attempts.
4. Mark the run `INTERRUPTED` and set `failureCategory = STALE_EXECUTION`.
5. Create a `FraudExperimentRecoveryRecord` with `recoveryAction = MARK_INTERRUPTED`.
6. Create an `OperationalEvent` and a `RecoveryRecommendation`.

> [!WARNING]
> Recovery marking is a **metadata annotation only**. No experiment is automatically rerun.  
> Manual review is required before any rerun. Max 3 recovery attempts per run.

---

## 6. Retry Framework (Phase D)

**Endpoint:** `GET /admin/fraud/operations/retry-statistics`

Non-retryable categories (consistent with Sprint 13 orchestration):
- `VALIDATION_FAILED`
- `UNSUPPORTED_ALGORITHM`
- `PERMANENT_DATASET_FAILURE`
- `AUTHORIZATION_FAILURE`

Retry policy:
- Max 3 retries per recovery operation
- Linear backoff with jitter
- Idempotency enforced (duplicate recovery records blocked by `existsByRunIdAndRecoveryStatus`)
- Retry exhaustion recorded in `fraud_retry_attempt_log`

---

## 7. Artifact Integrity Validation (Phase E)

**Endpoint:** `POST /admin/fraud/operations/validate-artifact-integrity`

For each `FraudResearchArtifact`:
1. Check file existence at `artifactPath`.
2. If present: compute SHA-256 checksum and compare to registered checksum.
3. Compare observed size to registered `sizeBytes`.
4. Determine `validationStatus`: `VALID`, `MISSING`, `CHECKSUM_MISMATCH`, `SIZE_MISMATCH`, or `ERROR`.
5. Persist a `FraudArtifactIntegrityCheck` record (read-only: no files are deleted/replaced).
6. Create `RecoveryRecommendation` for missing or mismatched artifacts.

> [!CAUTION]
> Validation is **strictly read-only**. No artifacts are automatically deleted, replaced, or rewritten.

---

## 8. Database Recovery Readiness (Phase F)

**Endpoint:** `GET /admin/fraud/operations/database-recovery-readiness`

Reports:
- `CONNECTED` / `UNAVAILABLE` connectivity status
- Applied and total Flyway migration counts
- Latest applied migration version
- HikariCP connection pool configuration
- Explicit recovery limitations (what this framework does NOT do)

---

## 9. Backup Validation Framework (Phase G)

**Endpoint:** `GET /admin/fraud/operations/backup-validation`

> [!IMPORTANT]
> No external backup infrastructure is provisioned within this application.  
> Backup records are **honestly initialized** as `NOT_CONFIGURED`.  
> No backup success is fabricated. No restore tests are auto-performed.

Initial `FraudBackupValidationRecord` entries are seeded for:
- `POSTGRES_DUMP`
- `DATASET_EXPORT`
- `ARTIFACT_BACKUP`

Each records `restoreTestStatus = NOT_TESTED` and documents the limitations honestly.

---

## 10. Restore Testing Safeguards (Phase H)

**Endpoint:** `GET /admin/fraud/operations/restore-test-readiness`

The endpoint returns:
- `liveRestoreProhibited: true`
- `isolatedEnvironmentRequired: true`
- `restoreTestStatus: NOT_TESTED`
- A step-by-step documented workflow for safe isolated restore testing

> [!CAUTION]
> **Never restore into the live database.** The documented workflow requires an isolated PostgreSQL instance.

---

## 11. Operational Observability (Phase J)

**Endpoints:**
- `GET /admin/fraud/operations/timeline` — paginated operational event timeline
- `GET /admin/fraud/operations/recovery-recommendations` — paginated recommendations
- `GET /admin/fraud/operations/retry-statistics` — retry policy and counts
- `GET /admin/fraud/operations/overview` — aggregated multi-subsystem overview

Operational events are PII-free and recorded for:
- Database connectivity failures
- Stale experiment detection
- Artifact integrity violations

---

## 12. Tab 20 — Research Operations & Recovery Center

**Location:** `frontend/src/pages/admin/FraudIntelligence.jsx`  
**Tab ID:** `operations-recovery`

Sections:
| Section | Content |
|---|---|
| §1 Operational Overview | App health, DB health, research subsystem, artifact storage, orchestration, open recommendations |
| §2 Experiment Recovery | Running/interrupted/failed counts, stale detection action, recovery records table |
| §3 Artifact Integrity | Integrity counts, validate-all action, integrity history table |
| §4 Backup Readiness | Framework status, limitations, recommendation (honest NOT_CONFIGURED) |
| §5 Recovery Recommendations | Severity-tagged recommendations with evidence and action |
| §6 Operational Timeline | Paginated events table |
| §7 ML Safety Status | Real backend values: fraudRuleEngine=ACTIVE, mlScoring=INACTIVE, all others DISABLED |

---

## 13. API Reference

All endpoints require `ROLE_ADMIN`.

| Method | Path | Description |
|---|---|---|
| GET | `/admin/fraud/operations/overview` | Full aggregated overview |
| GET | `/admin/fraud/operations/readiness` | Health and readiness check |
| POST | `/admin/fraud/operations/detect-stale-experiments` | Detect and mark stale runs INTERRUPTED |
| GET | `/admin/fraud/operations/recovery-records` | Paginated recovery records |
| GET | `/admin/fraud/operations/retry-statistics` | Retry policy and statistics |
| POST | `/admin/fraud/operations/validate-artifact-integrity` | Validate all artifact checksums |
| GET | `/admin/fraud/operations/artifact-integrity-history` | Paginated integrity check history |
| GET | `/admin/fraud/operations/database-recovery-readiness` | DB connectivity and migration status |
| GET | `/admin/fraud/operations/backup-validation` | Backup framework status |
| GET | `/admin/fraud/operations/restore-test-readiness` | Restore testing workflow documentation |
| GET | `/admin/fraud/operations/timeline` | Paginated operational event timeline |
| GET | `/admin/fraud/operations/recovery-recommendations` | Paginated recovery recommendations |
| GET | `/admin/fraud/operations/ml-safety-status` | ML safety configuration status |

---

## 14. ML Safety

```
Fraud Rule Engine:  ACTIVE      ← sole authoritative fraud decision system
ML Scoring:         INACTIVE    ← DisabledFraudModelScoringService active
Offline ML:         AVAILABLE   ← research pipeline only, no live scoring
Live ML:            DISABLED
Shadow ML:          DISABLED
Canary ML:          DISABLED
Hybrid ML:          DISABLED
```

---

## 15. Failure Scenario Testing

The `Sprint19OperationalResilienceIntegrationTest` covers:
- Unauthenticated requests rejected (401)
- Non-ADMIN requests forbidden (403)
- Stale detection: safe metadata marking, correct structure, no rerun
- Artifact integrity: persists check records, read-only
- Backup validation: honestly reports NOT_CONFIGURED, does NOT fabricate success
- Restore test readiness: documents workflow, prohibits live restore
- ML safety: confirms all ML disabled, rule engine active
- Operations overview: all subsystems aggregated

---

## 16. Known Limitations

| Area | Limitation |
|---|---|
| Backup | No backup infrastructure provisioned; requires external tooling (pg_dump, cloud snapshots) |
| Restore Testing | Requires isolated environment; live restore prohibited by framework |
| Artifact Storage | File checks use path from DB registry; no artifact storage root is configured |
| Stale Detection | Only detects runs in RUNNING state older than 60 minutes; interrupted runs are metadata-only |
| Retry Log | Retry log is populated by explicit service calls; not automatically hooked into all retry paths |
| Checksum | Large artifact files may skip checksum computation (permissions/size) and report as VALID with note |
