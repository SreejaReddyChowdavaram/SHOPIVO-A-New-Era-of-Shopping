# SPRINT 31 — CI/CD SECURITY, DEPLOYMENT ARCHITECTURE & RELEASE READINESS

**Project:** SHOPIVO (`secure-commerce-ai`)  
**Sprint:** 31  
**Date:** 2026-11-28

---

## 1. Executive Summary
Completed Sprint 31 release-readiness engineering locally without deploying, committing, pushing, or publishing artifacts. Audited CI/CD, containers, secrets, dependency security, environment separation, Flyway migration safety, and rollback architecture; created a least-privilege CI verification workflow (`.github/workflows/ci.yml`), `backend/.dockerignore`, `ProductionReleaseSafetyGuard`, `scripts/generate-release-manifest.ps1`, `docs/SHOPIVO_RELEASE_CHECKLIST.md`, and ran full regression across all layers.

## 2. CI/CD & Workflow Security Audit
- **Baseline**: No `.github/workflows/`, `.gitlab-ci.yml`, or `Jenkinsfile` existed previously; `render.yaml` defines Render Blueprint deployment and `docker-compose.yml` is a commented placeholder.
- **Added `.github/workflows/ci.yml`**:
  - `permissions: contents: read` (strict least privilege).
  - Runs 4 isolated jobs: `backend-regression`, `frontend-layer-a`, `python-ml-and-inference`, and `fullstack-layer-c-postgres` (disposable `postgres:16-alpine` service container on `55432:5432`, DB `shopivo_e2e_test`).
  - Zero deployment triggers, zero artifact publishing, zero production secrets.

## 3. Dependency Security & Secret Detection
- **Frontend (`npm audit --omit=dev` & `npm audit`)**: `0 vulnerabilities`.
- **Python (`python -m pip check`)**: `No broken requirements found`.
- **Backend Maven**: Dedicated OWASP/Trivy CVE scanner is not installed locally (`NOT VERIFIED` in checklist).
- **Secret Detection**: Regex scan of `backend/src/main/resources/*.yml` and `render.yaml` for live keys (`rzp_live`, `sk_live`, `AKIA`, `BEGIN RSA PRIVATE KEY`, `ghp_`) found `0` matches. `.gitignore` protects `.env*`, `credentials.local`, and `SHOPIVO_ALL_ACCOUNTS_AND_CREDENTIALS.txt`.

## 4. Container, Environment & Migration Safety
- **Containers**: `backend/Dockerfile` (multi-stage `maven:3.9.9-eclipse-temurin-21` -> `eclipse-temurin:21-jre-jammy`, non-root `USER shopivo` uid `1001`) and `ml/inference/Dockerfile` (`python:3.11-slim`, non-root `USER shopivo`) audited; added `backend/.dockerignore` to exclude `target/`, `*.log`, `.env*`.
- **Release Configuration Guard**: Added `@Profile("prod")` `ProductionReleaseSafetyGuard` enforcing `ddl-auto=validate`, `flyway.enabled=true`, consistent Razorpay `live-enabled`/`mode`, and disabled ML inference/shadow scoring.
- **Database Migration Safety**: Flyway `V1`–`V51` verified from scratch on disposable PostgreSQL 16 (`127.0.0.1:55432/shopivo_e2e_test`). Note: Flyway Community does not support automatic SQL rollback; schema rollback requires forward-compatible additive migrations or pre-migration DB snapshot restore.

## 5. Rollback Strategy
- **Application Rollback (Frontend/Backend)**: Redeploy previous immutable Render build / tagged container image + previous static `dist/` bundle (`SHA-256` tracked via `scripts/generate-release-manifest.ps1`).
- **Configuration / Feature-Flag Rollback**: Revert `RAZORPAY_MODE` to `TEST` / `RAZORPAY_LIVE_ENABLED=false`, keep `FRAUD_ML_INFERENCE_ENABLED=false` and `FRAUD_ML_SHADOW_ENABLED=false`.
- **Database vs Application Rollback**: Application binaries roll back immediately when migrations are backward-compatible (additive columns/tables). Destructive schema changes cannot be rolled back by Flyway and require restoring from a verified PostgreSQL backup.

## 6. Build Integrity
- `scripts/generate-release-manifest.ps1` generates a local `build-integrity-manifest.json` containing `SHA-256` hashes and byte sizes for `backend/target/*.jar`, `frontend/dist/index.html`, and `frontend/dist/assets/index-*.js` (`publishStatus: LOCAL_ONLY_NOT_PUBLISHED`).
