# SHOPIVO — Sprint 32: Concurrency Defect Investigation, Security Scanning & CI Verification

**Project:** SHOPIVO (`secure-commerce-ai`)  
**Sprint:** 32  
**Date:** 2026-11-28  
**Scope:** Local concurrency root-cause resolution, repeatability validation, backend CVE scanning, git-history secret scanning, CI workflow hardening, and full multi-layer regression. No code was committed, pushed, or deployed.

---

## 1. Concurrency Defect Investigation (`test36`)

- **Symptom (Sprint 31):** `FraudDetectionIntegrationTest.test36_MultipleInstancesProcessingDifferentRecordsConcurrently` passed standalone but failed during the full Maven suite with `expected: <4> but was: <3>`.
- **Root Cause Analysis:**
  1. `FraudOutboxWorker.pollAndProcessPendingOutbox` runs on `@Scheduled(fixedDelayString = "${shopivo.fraud.outbox.poll-interval-ms:3000}", initialDelay = 5000)`. During a full suite run (>5s elapsed), the background worker woke up and claimed 1 of `test36`'s 4 newly inserted `PENDING` outbox rows before `executor.invokeAll` ran, leaving `totalDispatched = 3`.
  2. When disabling the background worker alone, prior `@Transactional(propagation = Propagation.NOT_SUPPORTED)` tests in `FraudDetectionIntegrationTest` left 1 unclaimed `PENDING` row in the shared H2 `testdb`, causing `totalDispatched = 5`.
- **Fix Applied (`backend/src/test/java/com/securecommerce/platform/FraudDetectionIntegrationTest.java`):**
  - Added `@TestPropertySource(properties = { "shopivo.fraud.outbox.enabled=false", "spring.datasource.url=jdbc:h2:mem:fraud_det_isolated;DB_CLOSE_DELAY=-1;MODE=PostgreSQL" })` to isolate the test class from the background poller and shared H2 state.
  - Added pre-test drain (`fraudEvaluationOutboxService.claimAndDispatchBatch(50, "pre-test36-drain", 300L)`) at the start of `test36`.
- **Verification:**
  - `FraudDetectionIntegrationTest` + `Sprint32ConcurrencyValidationTest`: **63 tests run, 0 failures, 0 errors, 0 skipped**.
  - `Sprint32ConcurrencyValidationTest` (`@RepeatedTest(20)` in isolated `s32_concurrency_db` with `shopivo.fraud.outbox.enabled=false`): **20/20 passed** (`11.46s`).

---

## 2. Backend Dependency Vulnerability Scanning (`scripts/scan-backend-deps.py`)

- **Tooling Gap Closed:** Dedicated Maven OWASP/Trivy CLI binaries were not installed locally. Created `scripts/scan-backend-deps.py` to query the OSV.dev batch API (`https://api.osv.dev/v1/querybatch` + `/v1/vulns/{id}`) against resolved Maven coordinates in `backend/target/deps.txt` (`.\mvnw.cmd -q dependency:list "-DoutputFile=target/deps.txt"`).
- **Observed Results:**
  - **Scanned packages:** `140` resolved Maven JARs
  - **Detailed findings recorded:** `50` (script detail list capped at 50)
  - **Notable HIGH/MODERATE CVEs observed:**
    - `org.springframework.boot:spring-boot 3.4.3` (`CVE-2025-22235`, `CVE-2026-40973` — HIGH)
    - `org.apache.tomcat.embed:tomcat-embed-core 10.1.36` (`CVE-2025-53506`, `CVE-2025-55752`, `CVE-2025-52520`, `CVE-2026-34487` — HIGH)
    - `org.springframework:spring-webmvc 6.2.3` (`CVE-2026-41845` — HIGH)
    - `ch.qos.logback:logback-core 1.5.16` (`CVE-2025-11226` — MODERATE)
- **Remediation Note:** Upgrading Spring Boot `3.4.3` to the latest `3.4.x` patch release is recommended in a dedicated dependency-upgrade pass (kept out of Sprint 32 to preserve baseline stability without unvalidated framework bumps).

---

## 3. Git History & Working-Tree Secret Scanning (`scripts/scan-git-secrets.py`)

- **Scope:** Scanned full local git commit history (`git log --all --no-color -p`) and working tree files (`*.yml`, `*.yaml`, `*.json`, `*.properties`, `*.java`, `*.py`, `*.js`, `*.jsx`, `*.ts`, `*.tsx`, `*.ps1`, `*.sh`, `*.md`, `.env*`).
- **Observed Results:**
  - `git_history_scanned: true`
  - `history_findings_count: 2` — both in `PaymentGatewayIntegrationTest.java` (commit `46b2132ca9e3`)
  - `working_tree_findings_count: 4` — `PaymentGatewayIntegrationTest.java` lines 727 & 759 (synthetic fail-fast test fixtures `rzp_live_secretkey12345` and `rzp_live_prodkey12345`), plus gitignored local `backend/.env` line 26 (`RAZORPAY_KEY_ID`) and `frontend/.env` line 4 (`VITE_RAZORPAY_KEY_ID`). Secret values were never printed.
  - **Conclusion:** **0 real secrets leaked** in tracked source code, config, or git history.

---

## 4. CI Workflow Hardening (`.github/workflows/ci.yml`)

- Added `security-scans` job under `permissions: contents: read` with `fetch-depth: 0`:
  - Runs `python scripts/scan-git-secrets.py` + `gitleaks/gitleaks-action@v2`
  - Generates `backend/target/deps.txt` + runs `python scripts/scan-backend-deps.py`
  - Runs `aquasecurity/trivy-action@0.28.0` (`severity: CRITICAL,HIGH`, `ignore-unfixed: true`)
- **Validation:** Local YAML parsing succeeded (`CI_YAML_VALID jobs=backend-regression,frontend-layer-a,python-ml-and-inference,security-scans,fullstack-layer-c-postgres`). Remote GitHub Actions execution was **not** performed (pushes/commits prohibited).

---

## 5. Full Multi-Layer Regression Results

| Layer / Suite | Command | Result |
|---|---|---|
| Backend Maven Full Suite | `cd backend; .\mvnw.cmd test` | **441 run, 0 failures, 0 errors, 0 skipped** (`BUILD SUCCESS`, `05:35 min`) |
| Concurrency Repeatability | `Sprint32ConcurrencyValidationTest` (`@RepeatedTest(20)`) | **20/20 passed** (`11.46s`) |
| Frontend Build + Layer A E2E | `cd frontend; npm run build; npm run test:e2e` | **Vite build OK (`768ms`), 14/14 Playwright tests passed (`38.4s`)** |
| Layer C PostgreSQL 16 Full-Stack E2E | `scripts/run-sprint27-fullstack-e2e.ps1` | **6/6 passed (`18.7s`)** on disposable `shopivo_e2e_test:55432` |
| Python ML Research | `python -m pytest ml/tests -q` | **64 passed** (`22.88s`, 1 warning) |
| Python ML Inference | `python -m pytest ml/inference/tests -q` | **14 passed** (`12.14s`, 5 warnings) |

---

## 6. Governance & Safety Confirmation

- Authoritative fraud engine: **Rule-based** (`fraud.ml.inference.enabled=false`, shadow/canary/hybrid inactive).
- Razorpay mode: **TEST** (`live-enabled=false`).
- Production DB (`securecommerce`): **Untouched**.
- Git operations: **No commit, push, deploy, or artifact publish performed**.
