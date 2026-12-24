# SPRINT 23 — PRODUCTION INFRASTRUCTURE SECURITY, BACKUP/RESTORE VALIDATION & DISASTER RECOVERY

**Project:** SHOPIVO (`secure-commerce-ai`)  
**Sprint:** 23  
**Date:** 2026-11-27

---

## 1. Infrastructure & Configuration Audit

| Component | Verified Fact | Status |
|---|---|---|
| `backend/Dockerfile` | Multi-stage `maven:3.9.9-eclipse-temurin-21` -> `eclipse-temurin:21-jre-jammy`, non-root user `shopivo` (UID 1001), `SPRING_PROFILES_ACTIVE=prod` | `VERIFIED` |
| `ml/inference/Dockerfile` | `python:3.11-slim`, non-root user `shopivo`, `FRAUD_INFERENCE_MODEL_ENABLED=false` | `VERIFIED` |
| `docker-compose.yml` | All services commented out (`STATUS: PLACEHOLDER`) | `NOT_CONFIGURED` |
| `render.yaml` | Defines `shopivo-backend`, `shopivo-frontend`, `shopivo-db` | `PARTIALLY_VERIFIED` (blueprint inspected; live Render cloud not probed) |
| `backup/` directory | Contains `demo_password_hashes_backup_20261111_142828.json`, `products_backup.csv`, `users_backup.csv` — CSV/JSON data snapshots, **not** a full `pg_dump` | `NOT_CONFIGURED` |
| PostgreSQL CLI tools | `pg_dump.exe`, `pg_restore.exe`, `psql.exe` (PostgreSQL 16) installed locally; `localhost:5432` listening | `VERIFIED` |
| TLS / HTTPS | Terminated externally at Render edge / reverse proxy; not verifiable from app runtime | `NOT_VERIFIED` |

---

## 2. Secret Management & Configuration Security

- **JWT (`JwtUtil.java`)**: Uses `HS256`. In `prod`/`production` profiles, `JwtUtil` throws `IllegalStateException` if `JWT_SECRET` is blank, matches `DEFAULT_DEV_SECRET`, or is `< 32` bytes (`256 bits`).
- **Database Credentials**: Externalized via `SPRING_DATASOURCE_URL` / `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`. Never logged or returned in API responses.
- **Razorpay**: `mode=TEST`, `live-enabled=false`, secrets externalized (`RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET`, `RAZORPAY_WEBHOOK_SECRET`).
- **CORS (`SecurityConfig.java`)**: Explicit origin allowlist (`https://shopivo-a-new-era-of-shopping-znib.onrender.com`, `http://localhost:5173`, `http://localhost:3000`); wildcard `*` explicitly stripped.
- **Git Hygiene (`.gitignore`)**: Ignores `.env`, `.env.*`, `.env.local`, `credentials.local`, `SHOPIVO_ALL_ACCOUNTS_AND_CREDENTIALS.txt`, `*.log`.

---

## 3. PostgreSQL Backup Architecture & Validation

- **Current State**: No automated `pg_dump` or WAL archiving schedule exists in-repo (`NOT_CONFIGURED`).
- **Safe Backup Metadata Validator** (`POST /admin/fraud/operations/backup-validation/verify-metadata`, `ROLE_ADMIN` only):
  - Validates `backupSource`, `backupSizeBytes > 0`, and 64-hex SHA-256 `registeredChecksum`.
  - Verifies `observedChecksum` when supplied (`INTEGRITY_VERIFIED` vs `FAILED`, or `VALIDATION_PENDING` if omitted).
  - Strictly prohibits `targetRestoreDatabase` values `securecommerce`, `prod`, `production`, `postgres`.
  - Never touches original backup files or live databases.
- **Isolated Restore Verification Script**: `scripts/verify_isolated_restore.ps1` validates SHA-256 + `pg_restore --list` and restores **only** into an isolated database (`shopivo_isolated_restore_test`), refusing to target `securecommerce`.
- **Restore Test Status**: `NOT_TESTED` (no live `pg_dump` archive was restored during this sprint; no restore test was fabricated).

---

## 4. Recovery Objectives (Recommendations Only)

- **Recommended RPO**: ≤ 24 hours with automated nightly `pg_dump` (or ≤ 15 minutes if managed PostgreSQL PITR/WAL archiving is enabled). *Not an established system property.*
- **Recommended RTO**: ≤ 60 minutes once isolated restore drill is practiced and timed. *Not yet tested.*

---

## 5. Dependency & Migration Security

- **`frontend/` `npm audit`**: `5 high` vulnerabilities (`0 critical`, `0 moderate`, `0 low`, `0 info`) — documented without blind breaking upgrades.
- **Flyway `V1`–`V51`**: Verified contiguous except historical `V21` gap; no destructive migrations; no `V52` required (`FraudBackupValidationRecord` from `V50` reused).

---

## 6. ML & Commerce Safety

- `fraudRuleEngine = ACTIVE`, `mlScoring = INACTIVE`, `liveMl = DISABLED`, `shadowMl = DISABLED`, `canaryMl = DISABLED`, `hybridMl = DISABLED`.
- No commerce, checkout, payment, Razorpay, order, or refund paths modified.
