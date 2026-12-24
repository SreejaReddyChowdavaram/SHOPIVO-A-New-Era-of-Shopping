# SHOPIVO — Release Readiness Checklist

**Project:** SHOPIVO (`secure-commerce-ai`)  
**Sprint:** 38  
**Date:** 2026-11-28

| Category | Requirement | Status | Evidence |
|---|---|---|---|
| **Security** | No hardcoded live secrets in config/workflows/git history | **VERIFIED LOCALLY** | `scripts/scan-git-secrets.py` scanned full `git log --all -p` + working tree: 0 real leaked secrets (synthetic test strings in `PaymentGatewayIntegrationTest.java`, doc reference in `SPRINT32` doc, gitignored `.env` files); Gitleaks CI step configured |
| **Security** | Frontend npm dependencies free of known CVEs | **VERIFIED LOCALLY** | `npm audit`: `found 0 vulnerabilities` (Sprint 33) |
| **Security** | Python ML/inference dependency consistency | **VERIFIED LOCALLY** | `python -m pip check`: `No broken requirements found.` (Sprint 33) |
| **Security** | Backend Maven CVE scan (OSV.dev / Trivy) | **VERIFIED LOCALLY (WITH POLICY EXCEPTION)** | Trivy `0.76.2` installed & executed locally (`TRIVY_FS_EXIT=0` with time-bounded `.trivyignore` `exp:2027-03-01` for 2 unreachable `spring-webmvc 6.2.19` advisories `CVE-2026-47884` & `CVE-2026-47890`); `scripts/scan-backend-deps.py` preserves visibility (`140` packages, `2` advisories, `0` HIGH/MOD/LOW) |
| **Security** | CI workflow least-privilege permissions & YAML validity | **VERIFIED LOCALLY / REMOTE PENDING** | `.github/workflows/ci.yml` uses `permissions: contents: read`, `-DappendOutput=false`, no deploy/publish; YAML parsed cleanly locally (`5` jobs); `act` & remote GitHub Actions execution not run |
| **Security** | Auth, RBAC, Seller & Admin isolation | **VERIFIED LOCALLY** | Backend suite (`441/441`) + Layer A (`14/14`) + Layer C (`6/6`) |
| **Security** | Payment safety (`TEST` mode, `live-enabled=false`) | **VERIFIED LOCALLY** | `application-prod.yml`, `ProductionReleaseSafetyGuard`, `E2eDatabaseIsolationGuard` |
| **Security** | Fraud governance (Rule engine active, ML inactive) | **VERIFIED LOCALLY** | `fraud.ml.inference.enabled=false`, `shadow-enabled=false`, `fraudGovernanceHealthIndicator` |
| **Reliability** | Full backend Maven regression | **VERIFIED LOCALLY** | `mvnw test` on Spring Boot `3.5.16`: `441` run, `0` failures, `0` errors, `0` skipped (`BUILD SUCCESS`) |
| **Reliability** | Outbox concurrency (`test36`) & 20x repeatability | **VERIFIED LOCALLY** | `FraudDetectionIntegrationTest.test36` isolated; `Sprint32ConcurrencyValidationTest` passed `20/20` (included in `441/441`) |
| **Reliability** | Frontend build + Layer A & chunk recovery E2E | **VERIFIED LOCALLY** | `npm run build` (`1.53s`) + `npm run test:e2e` (`14/14` passed) |
| **Reliability** | Layer C real browser-to-backend PostgreSQL 16 E2E | **VERIFIED LOCALLY** | `scripts/run-sprint27-fullstack-e2e.ps1` (`6/6` passed on isolated `shopivo_e2e_test:55432`) |
| **Reliability** | ML research & inference test suites | **VERIFIED LOCALLY** | `pytest ml/tests` (`64/64` passed) & `pytest ml/inference/tests` (`14/14` passed) |
| **Reliability** | Flyway migrations (`V1`–`V51`) on fresh PostgreSQL 16 | **VERIFIED LOCALLY** | Flyway `11.7.2` applied cleanly during Layer C (`ddl-auto: validate`) |
| **Infrastructure** | Environment separation & isolation guards | **VERIFIED LOCALLY** | `DatabaseIsolationGuard`, `E2eDatabaseIsolationGuard`, `ProductionReleaseSafetyGuard` |
| **Infrastructure** | Container security, builds & runtime (non-root, `.dockerignore`, Trivy) | **VERIFIED IN ISOLATED CONTAINERS** | `shopivo-backend:sprint35` (`c64e02c8d818`) passed `trivy rootfs` CI gate (`ubuntu 22.04`: `0`, `app/app.jar`: `0` with `.trivyignore` `exp:2027-03-01`); `shopivo-inference:sprint36` (`bdc550cd2ff6`, `799MB`, `uid=100`) remediated `libzstd1 CVE-2026-124851` (`debian 13.8`: `0` fixed CRITICAL/HIGH OS vulns; `3` non-runtime `ensurepip` metadata entries remain) |
| **Operations** | Structured logging, correlation IDs, health & metrics | **VERIFIED LOCALLY** | `CorrelationIdFilter`, `ObservabilityHealthAndMetricsConfig`, admin-only `/actuator/metrics` |
| **Operations** | Rollback strategy documented | **VERIFIED LOCALLY** | Documented in `docs/SPRINT31_CICD_SECURITY_RELEASE_READINESS.md` & `docs/SPRINT32_CONCURRENCY_SECURITY_CI_VERIFICATION.md` |
| **Release** | Local SHA-256 build artifact manifest | **VERIFIED LOCALLY** | `scripts/generate-release-manifest.ps1` -> `build-integrity-manifest.json` (Sprint 31) |
| **Release** | Controlled Git staging, diff audit & commit gate | **VERIFIED LOCALLY / AWAITING COMMIT AUTH** | Sprint 38 staged `525` explicitly allowlisted files (`140` excluded, `.gitignore` updated for Playwright reports, `0` real secrets in staged diff); fresh `441/441` backend, `14/14` Layer A, `6/6` Layer C, `64/64` ML, `14/14` Inference passed; awaiting explicit commit/push authorization |
| **Release** | Staging/Production deployment authorization | **NOT APPLICABLE / PENDING** | Strictly prohibited in Sprint 38 (controlled local staging & commit gate only; no commit/push/deploy) |
