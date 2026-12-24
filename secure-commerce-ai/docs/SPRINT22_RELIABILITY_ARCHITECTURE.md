# SPRINT 22 — SYSTEM RELIABILITY, FAULT INJECTION & FAILURE RECOVERY ARCHITECTURE

**Project:** SHOPIVO (`secure-commerce-ai`)  
**Sprint:** 22  
**Date:** 2026-11-27

---

## 1. Overview

Sprint 22 strengthens platform dependability through controlled fault injection, negative testing, optimistic-locking verification, transaction rollback verification, idempotency under concurrency barriers, artifact integrity failure testing, Python ML offline failure testing, and exception-handler hardening — without adding redundant UI tabs, without modifying commerce workflows, and without activating ML scoring.

---

## 2. Exception Handling & API Resilience Fix (`GlobalExceptionHandler.java`)

Audit of `GlobalExceptionHandler.java` identified that optimistic locking conflicts (`OptimisticLockingFailureException`), constraint violations (`DataIntegrityViolationException`), malformed JSON payloads (`HttpMessageNotReadableException`), and invalid arguments (`IllegalArgumentException`) previously fell through to the catch-all `Exception` handler and returned `HTTP 500`.

**Hardening implemented in `GlobalExceptionHandler.java`:**
- `OptimisticLockingFailureException` -> `409 Conflict`
- `DataIntegrityViolationException` -> `409 Conflict`
- `HttpMessageNotReadableException` -> `400 Bad Request`
- `IllegalArgumentException` -> `400 Bad Request`

All responses use structured `ApiError` JSON with zero stack traces or internal SQL/entity leaks.

---

## 3. Reliability Test Coverage (`Sprint22ReliabilityAndFaultInjectionIntegrationTest`)

| Category | Test Scenario | Isolation Guarantee |
|---|---|---|
| `API_FAILURE` | Malformed JSON, unsafe path ID (`../etc/passwd`), missing required fields, non-existent IDs | `@Transactional` test rollback |
| `AUTHORIZATION_FAILURE` | Unauthenticated (`401`), `SELLER` role (`403`) on ADMIN research/operations/readiness endpoints | MockMvc security context |
| `CONCURRENCY_FAILURE` | `@Version` optimistic locking stale-entity update throws `OptimisticLockingFailureException` | Isolated test entity |
| `IDEMPOTENCY_FAILURE` | 3-thread `CyclicBarrier` concurrent `createBatch` with shared `idempotencyKey` produces at most 1 batch | Isolated UUID keys |
| `TRANSACTION_FAILURE` | Mid-transaction exception rolls back `FraudDatasetVersion` with zero partial writes | `TransactionTemplate` rollback |
| `ORCHESTRATION_FAILURE` | `VALIDATION_FAILED` non-retryable rejection, `MAX_RETRIES` (3) exhaustion rejection | `@Transactional` rollback |
| `RECOVERY_FAILURE` | Stale `RUNNING` (> 60m) run marked `INTERRUPTED`, second pass does not duplicate recovery or rerun | `@Transactional` rollback |
| `ARTIFACT_FAILURE` | Temporary synthetic artifact missing path & SHA-256 mismatch detected read-only | `Files.createTempFile` cleaned in `finally` |
| `ML_SAFETY` / `INTEGRITY_FAILURE` | Simulated non-`INACTIVE` model triggers `CRITICAL` `ML_SAFETY_VIOLATION` in `ResearchPlatformHealthServiceImpl` | `@Transactional` rollback |

---

## 4. Python ML Offline Failure Testing (`ml/tests/test_sprint22_reliability_negative.py`)

- Missing / empty / corrupted CSV dataset rejection
- Leakage column (`is_fraud`, `confirmed_fraud`, `customer_email`) rejection
- Missing or checksum-mismatched model artifact rejection (verified in both `ml/tests/` and `ml/inference/tests/`)
- Statistical validation withholding metrics on empty / single-class data

---

## 5. ML Safety & Commerce Isolation

- `fraudRuleEngine`: **ACTIVE** (sole authoritative fraud decision engine)
- `mlScoring`: **INACTIVE**
- `liveMl`, `shadowMl`, `canaryMl`, `hybridMl`: **DISABLED**
- No live commerce, checkout, payment, Razorpay, order, refund, seller, or customer workflows were modified.
- No production-accessible fault-injection endpoint was created.

---

## 6. Known Limitations & Untested Areas

- **JVM-local locks**: `synchronized` methods (e.g., `runReadOnlyIntegrityValidation`) protect single-JVM execution only; multi-instance horizontal scaling would require DB advisory locks or distributed coordination if deployed across multiple replicas.
- **Database outage simulation**: Full PostgreSQL process kill was not executed against the live DB; transaction rollback and unavailability handling were tested via `TransactionTemplate` faults and isolated test contexts.
- **Frontend UI error states**: Verified via `npm run build` (`vite build`) and backend HTTP 400/401/403/404/409 contract tests; automated headless browser UI fault-injection tests (Playwright/Cypress) are not configured in this repository.
