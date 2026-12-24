# SHOPIVO — DISASTER RECOVERY RUNBOOK

**Document ID:** `SHOPIVO-DR-RUNBOOK-v1`  
**Safety Notice:** Every command in this runbook that restores data targets an **isolated verification database** (`shopivo_isolated_restore_test`). **NEVER** run `pg_restore`, `DROP DATABASE`, or `TRUNCATE` against the live `securecommerce` database.

---

## 1. Database Failure / Unavailability
1. **Detection**: `GET /api/actuator/health` or `GET /api/admin/fraud/operations/readiness` reports `databaseHealth.status = UNAVAILABLE`.
2. **Impact**: Backend APIs and Flyway-managed tables unavailable; HikariCP connections fail.
3. **Recovery Steps**:
   - Check PostgreSQL host/service health (`pg_isready -h <DB_HOST> -p 5432`).
   - Inspect hosting provider (Render PostgreSQL) metrics and connection limits (`maxPoolSize=10`).
   - If disk/storage exhausted or instance crashed, provision a fresh isolated PostgreSQL instance and verify restore using `scripts/verify_isolated_restore.ps1` before cutting over connection strings.
4. **Verification**: `SELECT 1` succeeds and `flyway_schema_history` matches expected version (`V51`).

## 2. Backup Failure / Missing Backup
1. **Detection**: `GET /api/admin/fraud/operations/backup-validation` reports `NOT_CONFIGURED` or `FAILED`.
2. **Recovery Steps (Non-Prod / Maintenance Window)**:
   - Run logical custom-format backup: `pg_dump -h <DB_HOST> -U <DB_USER> -Fc -f shopivo_backup_YYYYMMDD.dump securecommerce`
   - Compute SHA-256: `(Get-FileHash shopivo_backup_YYYYMMDD.dump -Algorithm SHA256).Hash`
   - Register & verify metadata via `POST /api/admin/fraud/operations/backup-validation/verify-metadata`.
   - Test isolated restore via `scripts/verify_isolated_restore.ps1 -DumpFilePath <path> -ExpectedSha256 <hash> -CleanupIsolatedTestDb`.

## 3. Application Failure / Crash Loop
1. **Detection**: `/api/actuator/health` non-200 or JVM OOM.
2. **Recovery Steps**:
   - Inspect container logs (verify no secrets printed).
   - Verify required env vars (`SPRING_PROFILES_ACTIVE=prod`, `JWT_SECRET` >= 32 bytes, `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`).
   - Roll back container image tag in hosting platform; verify `fraud.ml.inference.enabled=false`.

## 4. Credential Compromise (JWT / DB / Razorpay)
1. **Detection**: Unauthorized access alerts in `GET /api/admin/fraud/security-center/events`.
2. **Recovery Steps**:
   - Rotate compromised secret (`JWT_SECRET`, `DB_PASSWORD`, or Razorpay keys) in the hosting secret manager (Render Dashboard) — **never** commit secrets to Git.
   - Restart backend service so new `JWT_SECRET` invalidates prior tokens.

## 5. Research Artifact Corruption
1. **Detection**: `POST /api/admin/fraud/operations/validate-artifact-integrity` reports `MISSING` or `CHECKSUM_MISMATCH`.
2. **Recovery Steps**:
   - Preserve corrupted file for audit; **do not overwrite**.
   - Re-run experiment from `FraudExperimentConfig` (`configChecksum`, `randomSeed`) to regenerate artifact cleanly.
