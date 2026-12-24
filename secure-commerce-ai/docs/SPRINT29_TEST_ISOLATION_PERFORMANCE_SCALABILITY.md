# SPRINT 29 — TEST ISOLATION, PERFORMANCE, LOAD TESTING & SCALABILITY

**Project:** SHOPIVO (`secure-commerce-ai`)  
**Sprint:** 29  
**Date:** 2026-11-28

---

## 1. Sprint Objectives
Resolve the Sprint 28 shared-H2 test isolation regression, audit backend test isolation, establish reproducible API and PostgreSQL 16 performance baselines under progressive concurrency, identify and fix evidence-backed bottlenecks, and verify full-platform regression across all layers.

## 2. Test Isolation Audit & Sprint 9 Root Cause
- **Root Cause (`Sprint9MlMonitoringIntegrationTest.monitoringRunAlertDeduplicationLifecycleAndConfigWork`)**:
  - `application-test.yml` configures a shared in-memory H2 database (`jdbc:h2:mem:testdb;DB_CLOSE_DELAY=-1`).
  - Non-`@Transactional` `@SpringBootTest(webEnvironment = RANDOM_PORT)` suites (e.g. `Sprint28ConcurrencyAndIntegrityIntegrationTest`, `FraudOutboxPostgresIntegrationTest`) commit rows to `fraud_shadow_evaluations` in the shared H2 database.
  - `Sprint9MlMonitoringIntegrationTest` expected an empty `fraud_shadow_evaluations` table so `triggerMonitoringRun` would emit 1 `NO_DATA` alert. When run after those tests, `total_rows` was `6` (`HEALTHY`), producing `0` alerts and causing `alerts.get(0)` NPE.
- **Fix**:
  - Annotated `Sprint9MlMonitoringIntegrationTest` with `@TestPropertySource(properties = "spring.datasource.url=jdbc:h2:mem:s9_monitoring_isolated;DB_CLOSE_DELAY=-1;MODE=PostgreSQL")`.
  - Preserved all test assertions without weakening any checks.
  - Verified standalone (`2/2`), after `Sprint28ConcurrencyAndIntegrityIntegrationTest` (`8/8`), and in the full 416-test Maven suite (`416/416`, `0` failures, `0` errors).

## 3. Performance Test Environment
- **OS**: Microsoft Windows 11 Home Single Language (`10.0.26300`)
- **CPU / RAM**: 13th Gen Intel Core i7-13620H (16 logical processors), 15.7 GB RAM
- **Java**: OpenJDK `21.0.12 LTS` (`Temurin-21.0.12+8`)
- **Database**: Disposable local PostgreSQL 16 (`127.0.0.1:55432/shopivo_e2e_test`) with full Flyway migrations (`V1`–`V51`)
- **Backend**: Spring Boot (`e2e` profile, `127.0.0.1:8085`, HikariCP `maximum-pool-size=10`, `minimum-idle=5`, `connection-timeout=30000ms`)
- **Tooling**: Custom guarded Python concurrent HTTP runner (`scripts/run-sprint29-load-test.py`) + PostgreSQL `pg_stat_database` / `pg_stat_user_tables` / `EXPLAIN ANALYZE` (`k6`/`jmeter`/`locust` not installed locally).

## 4. Bottlenecks Found & Fixed (Before vs After)
1. **HikariCP `REQUIRES_NEW` Connection-Pool Deadlock (`EventLoggingServiceImpl`)**:
   - **Finding**: `EventLoggingServiceImpl.logEvent*` used `@Transactional(propagation = Propagation.REQUIRES_NEW)`. At concurrency `c >= 10` (`hikari.maximum-pool-size = 10`), 10 outer `@Transactional` requests (`POST /api/cart/items`, `POST /api/orders`) each held 1 connection and deadlocked waiting 30s for a 2nd connection (`HikariPool-1 - Connection is not available, request timed out after 30008ms`, `total=10, active=10, idle=0, waiting=23`).
   - **Fix**: Updated `EventLoggingServiceImpl` to reuse the active read-write transaction (`REQUIRED` semantics) when one is open, and dispatch to a dedicated 2-thread daemon executor (`event-log-writer`) in a fresh `REQUIRES_NEW` read-write transaction when the outer transaction is `readOnly=true`.
   - **Before -> After**:
     - `POST /api/cart/items` (`c=10`, 20 reqs): `50.0%` error rate (`15,131 ms` total, `avg 7563ms`, `p95 15012ms`) -> **`0.0%` error rate (`0.204s` total, `98.14 RPS`, `avg 86.96ms`, `p95 129.34ms`)**.
     - `POST /api/orders` (400 boundary, `c=10`, 40 reqs): `25.0%` error rate (`avg 3798ms`, `p95 15018ms`) -> **`0.0%` error rate (`400.48 RPS`, `avg 23.65ms`, `p95 49.08ms`)**.
     - Inventory contention (15 concurrent buyers on product `#11`, stock `120`): `0/15` succeeded (`15,013ms` timeout) -> **`15/15` succeeded, `0` rejected, `final_stock = 105`, `oversold = false`, `0.622s` total (`avg 395.31ms`, `p95 597.75ms`)**.
2. **PostgreSQL Read-Only Transaction INSERT Error on Product Search (`ProductSearchServiceImpl`)**:
   - **Finding**: `ProductSearchServiceImpl.searchProducts` (`@Transactional(readOnly = true)`) called `searchQueryRepository.save(...)` synchronously, causing `100.0%` error rate (`SQLState 25006: cannot execute INSERT in a read-only transaction`) on `GET /api/products?search=Wireless` in PostgreSQL (hidden in H2).
   - **Fix**: Moved `searchQueryRepository.save(...)` to an asynchronous 2-thread daemon executor (`search-history-writer`) with a dedicated `PROPAGATION_REQUIRES_NEW`, `readOnly = false` `TransactionTemplate`.
   - **Before -> After**: `GET /api/products?search=Wireless` (`c=10`, 40 reqs): `100.0%` errors -> **`0.0%` errors, `248.3 RPS`, `avg 37.25ms`, `p95 57.29ms`**.
3. **Cold-Start Lazy Cart Creation Race (`GET /api/cart`, Remaining Low-Severity Finding)**:
   - When 10 concurrent `GET /api/cart` requests hit simultaneously for a brand-new user with zero prior cart row, 9/40 (`22.5%`) hit `carts.user_id` unique constraint (`409 Conflict`). Subsequent `GET /api/cart` calls have `0%` errors.
4. **Frontend Bundle Size (`vite build`)**:
   - Single JS bundle chunk `dist/assets/index-*.js` is `2,133.16 kB` (`gzip: 450.43 kB`), triggering Vite's `> 500 kB` chunk warning.

## 5. Measured API Performance (Post-Fix, Isolated PostgreSQL 16)
- `GET /api/products?page=0&size=16`:
  - `c=1`: `59.01 RPS`, `avg 16.46ms`, `p95 30.74ms`, `0%` err
  - `c=5`: `246.73 RPS`, `avg 18.63ms`, `p95 26.70ms`, `0%` err
  - `c=10`: `326.49 RPS`, `avg 26.84ms`, `p95 38.06ms`, `0%` err
  - `c=25`: `469.77 RPS`, `avg 44.35ms`, `p95 81.23ms`, `0%` err
  - `c=50`: `526.71 RPS`, `avg 49.07ms`, `p95 78.79ms`, `p99 89.68ms`, `0%` err
- `GET /api/categories` (`c=10`): `560.19 RPS`, `avg 14.41ms`, `p95 23.31ms`, `0%` err
- `GET /api/products/11` (`c=10`): `404.52 RPS`, `avg 23.22ms`, `p95 36.98ms`, `0%` err
- `GET /api/orders/mine` (`c=10`): `495.89 RPS`, `avg 19.06ms`, `p95 27.79ms`, `0%` err
- `GET /api/seller/products` (`c=10`): `553.07 RPS`, `avg 16.76ms`, `p95 21.84ms`, `0%` err
- `POST /api/auth/login` (`c=5`): `14.53 RPS`, `avg 341.58ms`, `p95 364.92ms`, `0%` err (BCrypt cost-12)

## 6. PostgreSQL 16 & JVM Diagnostics
- `pg_stat_database` (`shopivo_e2e_test`): `numbackends=11`, `xact_commit=1340`, `xact_rollback=18`, `blks_read=104`, `blks_hit=271398` (`99.96%` buffer cache hit ratio).
- `EXPLAIN ANALYZE` on approved products browse: `Index Scan using idx_products_status_created on products p`, execution time **`0.053 ms`**.
- JVM Memory after load suite: `WorkingSetMB=925.15`, `PrivateMemoryMB=974.11`, `CPU_s=112.19`.

## 7. Full Regression Summary
- **Full Backend Maven Suite (`mvnw test`)**: `416/416` passed (`0` failures, `0` errors, `0` skipped).
- **Python ML Research (`pytest ml/tests`)**: `64/64` passed.
- **Python Inference (`pytest ml/inference/tests`)**: `14/14` passed.
- **Frontend Production Build (`npm run build`)**: Passed (`2653` modules).
- **Layer A Mocked Playwright (`npm run test:e2e`)**: `13/13` passed.
- **Layer C Real Browser-to-Backend PostgreSQL 16 E2E (`run-sprint27-fullstack-e2e.ps1`)**: Executed post-fix (see Final Report).

## 8. Safety & Fraud Governance
- `securecommerce` DB untouched; disposable PostgreSQL 16 (`127.0.0.1:55432`) destroyed after each run.
- Fraud rule engine remains authoritative; ML scoring, shadow, canary, and hybrid modes remain disabled.
- Razorpay remains in TEST mode; no live payments or refunds executed; no commits, pushes, or deployments made.
