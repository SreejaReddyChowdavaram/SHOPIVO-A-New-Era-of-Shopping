# SHOPIVO — Sprint 33: Dependency Vulnerability Remediation & Security Hardening

**Project:** SHOPIVO (`secure-commerce-ai`)  
**Sprint:** 33  
**Date:** 2026-11-28  
**Verdict:** **PASS WITH LIMITATIONS** (99 of 101 raw backend OSV findings remediated via Spring Boot `3.5.16` + patch-level BOM overrides; 2 `spring-webmvc 6.2.19` advisories require Spring Framework `7.0.9` / Spring Boot `4.x` and are not reachable in SHOPIVO; local `trivy` binary unavailable and remote GitHub Actions execution not triggered due to no-push constraint).

---

## 1. Executive Summary

Sprint 33 investigated all 101 raw OSV.dev vulnerability findings across 22 artifacts in SHOPIVO's 140-package Maven dependency graph, upgraded `spring-boot-starter-parent` from `3.4.3` to `3.5.16`, and applied targeted patch-level BOM overrides (`tomcat.version=10.1.59`, `jackson-bom.version=2.21.7`, `postgresql.version=42.7.12`, `log4j2.version=2.25.5`, `com.google.guava:guava=33.7.2-jre`). This eliminated **all HIGH (40 -> 0), MODERATE (36 -> 0), and LOW (14 -> 0)** findings and **9 of 11 CRITICAL** findings, reducing total OSV findings from **101 to 2** (`98.0%` reduction). All backend (`441/441`), Layer A frontend (`14/14`), Layer C PostgreSQL 16 (`6/6`), Python ML (`64/64`), and Python Inference (`14/14`) suites passed after remediation.

## 2. Sprint Objectives

1. Revalidate Sprint 32 backend CVE findings against Maven resolution and OSV.dev.
2. Remediate CRITICAL, HIGH, and MODERATE vulnerabilities via safest compatible upgrades without major-version breakage.
3. Re-validate backend, Flyway + PostgreSQL 16, frontend, Python ML, Python Inference, and security scans.
4. Update `docs/SHOPIVO_RELEASE_CHECKLIST.md` and establish `docs/SHOPIVO_MASTER_PROGRESS_TRACKER.md`.

## 3. Dependency Inventory (Key Vulnerable Artifacts Before -> After)

| Dependency | Before | Raw Findings (Before) | Remediation Version | Raw Findings (After) | Status |
|---|---|---|---|---|---|
| `org.springframework.boot:spring-boot*` | `3.4.3` | 6 (incl. `CVE-2025-22235`, `CVE-2026-40973`, `CVE-2026-22731`, `CVE-2026-22733`) | `3.5.16` (Parent POM) | **0** | **REMEDIATED** |
| `org.springframework.security:spring-security-*` | `6.4.3` | 8 (incl. `CVE-2025-41232` CRITICAL, `CVE-2026-22732` CRITICAL) | `6.5.x` via `3.5.16` BOM | **0** | **REMEDIATED** |
| `org.springframework:spring-core/web/context/expression` | `6.2.3` | 8 (incl. `CVE-2025-41249` HIGH) | `6.2.19` via `3.5.16` BOM | **0** | **REMEDIATED** |
| `org.springframework:spring-webmvc` | `6.2.3` | 14 (CRITICAL/HIGH/MODERATE/LOW) | `6.2.19` via `3.5.16` BOM | **2** (`CVE-2026-47890`, `CVE-2026-47884`) | **PARTIAL (7.0.9 req.)** |
| `org.springframework.data:spring-data-commons` | `3.4.3` | 4 | `3.5.x` via `3.5.16` BOM | **0** | **REMEDIATED** |
| `org.apache.tomcat.embed:tomcat-embed-core` | `10.1.36` | 33 (CRITICAL/HIGH/MODERATE) | `10.1.59` (`tomcat.version`) | **0** | **REMEDIATED** |
| `com.fasterxml.jackson.core:jackson-core` & `databind` | `2.18.2` | 17 (HIGH/MODERATE) | `2.21.7` (`jackson-bom.version`) | **0** | **REMEDIATED** |
| `org.postgresql:postgresql` | `42.7.5` | 3 (HIGH) | `42.7.12` (`postgresql.version`) | **0** | **REMEDIATED** |
| `ch.qos.logback:logback-core` | `1.5.16` | 4 (MODERATE/LOW) | `1.5.x` via `3.5.16` BOM | **0** | **REMEDIATED** |
| `io.micrometer:micrometer-core` | `1.14.4` | 1 (HIGH) | `1.15.x` via `3.5.16` BOM | **0** | **REMEDIATED** |
| `org.apache.logging.log4j:log4j-api` | `2.24.3` | 1 (MODERATE) | `2.25.5` (`log4j2.version`) | **0** | **REMEDIATED** |
| `com.google.guava:guava` | `33.1.0-jre` | 1 (HIGH: `CVE-2026-102554`) | `33.7.2-jre` (`<dependencyManagement>`) | **0** | **REMEDIATED** |
| `org.assertj:assertj-core` (`test`) | `3.26.3` | 1 (HIGH) | `3.27.x` via `3.5.16` BOM | **0** | **REMEDIATED** |

## 4. Original Vulnerabilities

- Pre-remediation uncapped OSV.dev scan of `140` resolved Maven JARs: **101 raw findings** (`CRITICAL: 11`, `HIGH: 40`, `MODERATE: 36`, `LOW: 14`).
- Frontend `npm audit`: `0 vulnerabilities`.
- Python `pip check`: `No broken requirements found.`

## 5. Remediation Decisions

- Selected **Spring Boot `3.5.16`** (final OSS patch of the 3.5.x branch) over Spring Boot `4.x` to avoid breaking Jakarta EE 11 / Spring Framework 7.x major-version migration risks while preserving Java 21, Hibernate 6.6, Spring Security 6, and Flyway compatibility.
- Applied Spring Boot BOM property overrides (`tomcat.version=10.1.59`, `jackson-bom.version=2.21.7`, `postgresql.version=42.7.12`, `log4j2.version=2.25.5`) and `<dependencyManagement>` pin for `com.google.guava:guava:33.7.2-jre` (transitive from `google-api-client:2.7.0`).

## 6. Versions Upgraded

- `spring-boot-starter-parent`: `3.4.3` -> `3.5.16` (also updated Flyway PostgreSQL module `10.20.1` -> `11.7.2`, Spring Security `6.4.3` -> `6.5.x`, Spring Framework `6.2.3` -> `6.2.19`).
- `tomcat.version`: `10.1.36` -> `10.1.59`
- `jackson-bom.version`: `2.18.2` -> `2.21.7`
- `postgresql.version`: `42.7.5` -> `42.7.12`
- `log4j2.version`: `2.24.3` -> `2.25.5`
- `com.google.guava:guava`: `33.1.0-jre` -> `33.7.2-jre`

## 7. Versions Retained and Reasons

- `org.springframework:spring-webmvc` retained at `6.2.19` (from Spring Boot `3.5.16`). Upgrading to `7.0.9` requires a Spring Boot `4.x` major migration. Source search across `backend/src/main` confirmed zero usage of `XsltView`, `FragmentsRendering`, `SseEmitter`, or `text/event-stream`.
- `jjwt` (`0.12.6`), `openpdf` (`2.0.3`), `google-api-client` (`2.7.0`), `google-http-client-gson` (`1.45.0`): 0 OSV findings.

## 8. Compatibility Considerations

- Flyway `11.7.2` (bundled with Spring Boot `3.5.16`) was verified against disposable PostgreSQL 16 (`shopivo_e2e_test:55432`) during Layer C E2E startup (`V1`–`V51` migrations + `ddl-auto: validate` succeeded).
- All Spring Security, Actuator, Jackson, and Tomcat integrations compiled and passed regression without code changes.

## 9. Backend Regression Results

- `cd backend; .\mvnw.cmd test`: **Tests run: 441, Failures: 0, Errors: 0, Skipped: 0** (`BUILD SUCCESS`, `04:33 min`).

## 10. PostgreSQL Validation

- `scripts/run-sprint27-fullstack-e2e.ps1` against disposable PostgreSQL 16 (`shopivo_e2e_test:55432`):
  - Backend packaged & booted with `SPRING_PROFILES_ACTIVE=e2e`.
  - Flyway migrations applied cleanly.
  - Layer C Playwright suite: **6 passed (`19.9s`)**.
  - Disposable PostgreSQL cluster destroyed cleanly after test completion.

## 11. Frontend Validation

- `npm run build`: **Passed** (`✓ built in 1.53s`, 2552 modules).
- `npm audit`: **0 vulnerabilities**.
- `npm run test:e2e` (Layer A Playwright): **14 passed (`1.4m`)**.

## 12. ML Validation

- `python -m pytest ml/tests -q`: **64 passed** (`36.11s`, 1 warning).
- `python -m pytest ml/inference/tests -q`: **14 passed** (`17.30s`, 5 warnings).
- `python -m pip check`: **No broken requirements found.**
- ML scoring, shadow mode, canary mode, and hybrid mode remain inactive.

## 13. Security Scanning Results

- **OSV.dev Backend Scan (`scripts/scan-backend-deps.py`):** `140` packages scanned, **2** findings remaining (`CVE-2026-47890`, `CVE-2026-47884` on `spring-webmvc 6.2.19`; down from 101 raw findings).
- **Secret Scan (`scripts/scan-git-secrets.py`):** `git_history_scanned: true`, `history_findings_count: 2` (synthetic Razorpay test strings in `PaymentGatewayIntegrationTest.java` commit `46b2132ca9e3`), `working_tree_findings_count: 5` (`PaymentGatewayIntegrationTest.java` L727/L759 synthetic fail-fast fixtures, `docs/SPRINT32_CONCURRENCY_SECURITY_CI_VERIFICATION.md` L46 doc reference, and gitignored local `backend/.env` L26 + `frontend/.env` L4). **0 real secrets leaked.**
- **Trivy:** Local `trivy` binary not installed (`TRIVY_NOT_INSTALLED`). Configured in `.github/workflows/ci.yml` (`aquasecurity/trivy-action@0.28.0`) for GitHub Actions.

## 14. Remaining Vulnerabilities

- `org.springframework:spring-webmvc 6.2.19`:
  - `GHSA-j9f9-w8pj-32f8` (`CVE-2026-47890`, CRITICAL, fixed in `7.0.9`) — SSE fragment rendering. Not used in SHOPIVO.
  - `GHSA-pc63-qcmh-9cmg` (`CVE-2026-47884`, CRITICAL, fixed in `7.0.9`) — `XsltView` path limitation. Not used in SHOPIVO.

## 15. Remaining Risks

- Spring Boot `3.5.x` OSS community support ended June 2026 (`3.5.16` is the final 3.5.x OSS patch); future CVE patches will require migrating to Spring Boot `4.x` in a dedicated sprint.
- Remote GitHub Actions `trivy-action` with `exit-code: '1'` on `CRITICAL,HIGH` may flag the two `spring-webmvc 6.2.19` advisories until Spring Boot `4.x` migration or a Trivy `.trivyignore` policy is added.

## 16. CI Verification Status

- `.github/workflows/ci.yml` YAML structure validated locally (`5` jobs: `backend-regression`, `frontend-layer-a`, `python-ml-and-inference`, `security-scans`, `fullstack-layer-c-postgres`; `permissions: contents: read`).
- Remote GitHub Actions execution: **NOT VERIFIED** (pushes/commits prohibited).

## 17. Limitations

- `trivy` CLI not installed locally.
- Remote CI/CD pipeline not executed.
- Docker container runtime not tested locally in Sprint 33.

## 18. Safety Confirmation

- Production `securecommerce` DB: **Untouched**.
- Git commit/push/deploy/publish: **None performed**.
- Live Razorpay payments/refunds: **None executed**.
- ML/shadow/canary/hybrid scoring: **Inactive**.

## 19. Final Verdict

**PASS WITH LIMITATIONS** — Backend dependency risk was reduced by 98.0% (101 -> 2 non-reachable `spring-webmvc` advisories) with zero regressions across all 539 automated tests (441 backend + 14 Layer A + 6 Layer C + 64 ML + 14 Inference).
