# SHOPIVO — Sprint 34: Remote CI/CD Dry-Run, Trivy Security Verification & Container Build Validation

**Project:** SHOPIVO (`secure-commerce-ai`)  
**Sprint:** 34  
**Date:** 2026-11-28  
**Verdict:** **PASS WITH LIMITATIONS** (Trivy `0.76.2` installed locally and executed across dependencies, Dockerfiles, and secrets; CI Trivy gate verified; `ml/inference/Dockerfile` hardened to 0 Trivy misconfigurations; `docker` and `act` are not installed locally so container image builds/runtime and remote GitHub Actions execution remain unverified).

---

## 1. Executive Summary

Sprint 34 audited SHOPIVO's GitHub Actions CI workflow (`.github/workflows/ci.yml`), Dockerfiles (`backend/Dockerfile`, `ml/inference/Dockerfile`), `.dockerignore` files, and security scanning pipeline. Trivy `0.76.2` was installed locally via Scoop (SHA-verified) and executed against the repository filesystem, lockfiles, and Dockerfiles. Trivy confirmed the exact two `spring-webmvc 6.2.19` advisories (`CVE-2026-47884`, `CVE-2026-47890`) reported by OSV.dev in Sprint 33 and proved that CI's `aquasecurity/trivy-action@0.28.0` (`exit-code: '1'`) would fail unless a justified, time-bounded exception was documented. A time-bounded `.trivyignore` (`exp:2027-03-01`) was added while preserving visibility via `scripts/scan-backend-deps.py`. Dockerfiles were audited and `ml/inference/Dockerfile` was updated with a non-intrusive `HEALTHCHECK`, bringing its Trivy config score to `27/27` (`0` failures). Because `docker` and `act` are not installed locally and pushes are prohibited, Docker image builds, container runtime execution, and remote GitHub Actions execution remain `NOT VERIFIED`.

## 2. Sprint Objectives

1. Audit `.github/workflows/ci.yml` permissions, job graph, isolation, and security steps.
2. Install and execute Trivy locally across dependencies, Dockerfiles, and secrets.
3. Investigate CI Trivy failure behavior on remaining `spring-webmvc 6.2.19` CVEs.
4. Audit Dockerfiles and `.dockerignore` files; execute container builds/runtime where available.
5. Update `docs/SHOPIVO_RELEASE_CHECKLIST.md` and `docs/SHOPIVO_MASTER_PROGRESS_TRACKER.md`.

## 3. CI Architecture

`.github/workflows/ci.yml` defines 5 jobs on `ubuntu-latest`:
- `backend-regression`: `./mvnw -B test` (isolated H2).
- `frontend-layer-a`: `npm ci`, `npm audit --omit=dev`, `npm run build`, `npm run test:e2e`.
- `python-ml-and-inference`: `pytest ml/tests -q`, `pytest ml/inference/tests -q`.
- `security-scans`: `fetch-depth: 0`, `scripts/scan-git-secrets.py`, `gitleaks/gitleaks-action@v2`, `mvnw dependency:list` + `scripts/scan-backend-deps.py`, `aquasecurity/trivy-action@0.28.0`.
- `fullstack-layer-c-postgres` (`needs: [backend-regression, frontend-layer-a]`): ephemeral `postgres:16-alpine` service (`55432:5432`), `SPRING_PROFILES_ACTIVE=e2e`, `npm run test:e2e:fullstack`.

## 4. Workflow Audit

- Updated `ci.yml` line 135 to pass `-DappendOutput=false` to `mvnw dependency:list` so `target/deps.txt` never accumulates stale dependency lines across repeated local/cached runs.
- Verified ephemeral PostgreSQL 16 isolation (`shopivo_e2e_test` / `shopivo_e2e` / synthetic CI password), `concurrency.cancel-in-progress: true`, and artifact upload on failure (`retention-days: 7`).
- Action versions audited: `actions/checkout@v4`, `actions/setup-java@v4`, `actions/setup-node@v4`, `actions/setup-python@v5`, `actions/upload-artifact@v4`, `gitleaks/gitleaks-action@v2`, `aquasecurity/trivy-action@0.28.0`. (Pinned to major tags; immutable commit SHA pinning noted as an optional supply-chain hardening improvement.)

## 5. Workflow Permissions

- Top-level `permissions: contents: read` enforced.
- No `packages: write`, `id-token: write`, or deployment/publish secrets referenced.

## 6. GitHub Actions Validation

- Local YAML parse: `CI_YAML_OK jobs=['backend-regression', 'frontend-layer-a', 'python-ml-and-inference', 'security-scans', 'fullstack-layer-c-postgres']`.
- `act` CLI: `NOT_FOUND` locally.
- Local equivalents of CI steps executed directly (`mvnw test`, `npm audit`, `npm run build`, `test:e2e`, `test:e2e:fullstack`, `pytest`, `scan-git-secrets.py`, `scan-backend-deps.py`, `trivy fs`, `trivy config`).

## 7. Remote CI Status

- **NOT VERIFIED** — No code was committed or pushed to GitHub (prohibited by Sprint 34 safety rules).

## 8. Trivy Installation Status

- Installed **Trivy `0.76.2`** locally via `scoop install trivy` (official Scoop `main` bucket, SHA-256 verified) and downloaded `trivy-db:2`.

## 9. Trivy Scan Results

- **Pre-policy `trivy fs --scanners vuln --severity CRITICAL,HIGH,MEDIUM,LOW`:**
  - `frontend/package-lock.json`: **0** vulnerabilities.
  - `backend/pom.xml`: **2** vulnerabilities (`LOW: 0, MEDIUM: 0, HIGH: 0, CRITICAL: 2`) — `CVE-2026-47884` (`XsltView`) and `CVE-2026-47890` (SSE fragment rendering) on `org.springframework:spring-webmvc 6.2.19` (`fixed: 7.0.9`).
- **Post-policy `trivy fs --scanners vuln --severity CRITICAL,HIGH --ignore-unfixed --exit-code 1` (with `.trivyignore`):**
  - `TRIVY_FS_EXIT=0` (`backend/pom.xml: 0`, `frontend/package-lock.json: 0`).
- **`trivy fs --scanners secret`:** `0` secrets detected in scanned manifests.
- **`trivy config`:**
  - `ml/inference/Dockerfile`: **27/27 passed, 0 failures** (after adding `HEALTHCHECK`).
  - `backend/Dockerfile`: **26/27 passed, 1 LOW** (`DS-0026`: missing `HEALTHCHECK` in `eclipse-temurin:21-jre-jammy`, which omits `curl`/`wget`; Render handles health checks via `healthCheckPath: /api/actuator/health`).

## 10. Security Findings

- **`.trivyignore` Policy Exception:** Documented `CVE-2026-47884` and `CVE-2026-47890` with `exp:2027-03-01`. Both require Spring Framework `7.0.9` (Spring Boot `4.x`). Source audit confirmed 0 usages of `XsltView`, `FragmentsRendering`, `SseEmitter`, or `text/event-stream` in `backend/src/main`. Visibility remains enforced by `scripts/scan-backend-deps.py`.
- **`scripts/scan-git-secrets.py`:** `git_history_scanned: true`, `history_findings_count: 2` (synthetic Razorpay test strings in `PaymentGatewayIntegrationTest.java`), `working_tree_findings_count: 5` (synthetic test fixtures, Sprint 32 doc reference, and gitignored local `.env` files). **0 real secrets leaked.**

## 11. Dockerfile Audit

- **`backend/Dockerfile`:** Multi-stage (`maven:3.9.9-eclipse-temurin-21` -> `eclipse-temurin:21-jre-jammy`), non-root `USER shopivo` (UID 1001), `chmod 644 /app/app.jar`, no embedded secrets, `SPRING_PROFILES_ACTIVE=prod`. Updated stale header comment `Spring Boot 3.4.3` -> `3.5.16`.
- **`backend/.dockerignore`:** Excludes `target/`, `*.log`, `.env`, `.env.*`, `.mvn/timing.properties`, `.idea/`, `*.iml`.
- **`ml/inference/Dockerfile`:** `python:3.11-slim`, non-root `USER shopivo`, `FRAUD_INFERENCE_MODEL_ENABLED=false` by default, added `HEALTHCHECK` using Python `urllib.request` on `http://127.0.0.1:8090/health`.
- **`ml/inference/.dockerignore`:** Excludes `__pycache__/`, `*.py[cod]`, `.pytest_cache/`, `tests/`, `*.log`, `.env`, `.env.*`, `models/`, `data/`, `reports/`.
- **Frontend Dockerfile:** Not present (frontend is built and served as a static bundle; none created).

## 12. Docker Build Results

- **NOT VERIFIED** — `docker` CLI/daemon is not installed in this Windows environment (`docker: NOT_FOUND`).

## 13. Runtime Validation

- **Container Runtime:** **NOT VERIFIED** (`docker` unavailable locally).
- **Non-container Local Runtime:** Verified in Sprint 33 across Spring Boot `3.5.16` + disposable PostgreSQL 16 (`shopivo_e2e_test:55432`), React Vite build, and Python inference `TestClient`.

## 14. Isolation Details

- All local checks ran against isolated test environments only. No production database (`securecommerce`), no live Razorpay endpoints, and no ML scoring modes were accessed or enabled.

## 15. Regression Results

- **Sprint 34 Fresh Checks:** `trivy fs` CI gate (`EXIT=0`), `trivy config` (`ml/inference/Dockerfile: 0` failures, `backend/Dockerfile: 1 LOW`), `npm audit` (`0 vulnerabilities`), `pip check` (`No broken requirements found`), `scan-git-secrets.py` (`0` real secrets), `scan-backend-deps.py` (`140` packages, `2` documented `spring-webmvc` advisories), CI YAML parse (`OK`).
- **Sprint 33 Unchanged-Code Baseline (Java/React/Python ML source unchanged in Sprint 34):** Backend Maven `441/441`, Layer A Playwright `14/14`, Layer C PostgreSQL 16 `6/6`, Python ML `64/64`, Python Inference `14/14`.

## 16. Failures and Limitations

- `docker` and `act` are not installed locally, preventing local Docker image builds, container runtime tests, and `act` workflow simulation.
- Remote GitHub Actions execution was not triggered (commits/pushes prohibited).

## 17. Remaining Blockers

- Docker daemon availability for local container build/runtime validation.
- Remote GitHub Actions runner verification upon authorized push.

## 18. Safety Confirmation

- Production `securecommerce` DB: **Untouched**.
- Git commit/push/deploy/publish: **None performed**.
- Live Razorpay payments/refunds: **None executed**.
- ML/shadow/canary/hybrid scoring: **Inactive**.

## 19. Final Verdict

**PASS WITH LIMITATIONS** — Trivy `0.76.2` is now installed and verified locally, CI Trivy gating is aligned with a documented time-bounded `.trivyignore` (`exp:2027-03-01`), and `ml/inference/Dockerfile` passes `27/27` Trivy config checks; Docker image builds/runtime and remote GitHub Actions execution remain unverified due to missing local `docker`/`act` and the no-push constraint.
