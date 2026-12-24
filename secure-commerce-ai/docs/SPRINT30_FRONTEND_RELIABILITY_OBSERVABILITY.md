# SPRINT 30 — FRONTEND OPTIMIZATION, COLD-START RELIABILITY & PRODUCTION OBSERVABILITY

**Project:** SHOPIVO (`secure-commerce-ai`)  
**Sprint:** 30  
**Date:** 2026-11-28

---

## 1. Sprint Objectives
Eliminate the concurrent cold-start `GET /api/cart` `409 Conflict` race, optimize the frontend production bundle via route-based code splitting and bounded chunk-failure recovery, and strengthen production observability (request correlation IDs, structured logging, safe health indicators, and admin-only metrics) without exposing secrets or weakening governance.

## 2. Cold-Start Cart Reliability
- **Root Cause**: `CartServiceImpl.getCart` and `CartServiceImpl.addItem` checked `cartRepository.findByUserId(userId)` and lazily called `createEmptyCart(userId)`. Under concurrent first-time requests for a newly registered user, multiple threads attempted `INSERT INTO carts (user_id, ...)` simultaneously and hit `carts.user_id` UNIQUE (`409 Conflict`).
- **Fix**:
  - Added `UserRepository.findByIdWithLock(id)` (`@Lock(LockModeType.PESSIMISTIC_WRITE)`).
  - Updated `CartServiceImpl.getOrCreateCart(userId)` so the fast path uses `cartRepository.findByUserId(userId)` without locking, and only the cold-start miss path locks the user row, re-checks `cartRepository.findByUserId(userId)`, and creates the cart once.
  - Preserves `carts.user_id` UNIQUE constraint and uses a single HikariCP connection.
- **Verification**: `Sprint30ColdStartAndObservabilityIntegrationTest.concurrentColdStartGetCartRequestsSucceedWithout409AndCreateSingleCart` (`10` concurrent `GET /api/cart` requests for a new user -> `10/10` `200 OK`, `1` cart row).

## 3. Frontend Bundle Optimization & Route Code Splitting
- **Before**: `AppRoutes.jsx` eagerly imported 50+ pages into one `2,133.16 kB` (`gzip: 450.43 kB`) JS bundle (`1` chunk, triggering Vite's `> 500 kB` warning).
- **After**: Converted Auth, Customer, Seller, Admin, and FraudIntelligence pages in `frontend/src/routes/AppRoutes.jsx` to `React.lazy(...)` with `<Suspense>` and `ChunkLoadErrorBoundary`:
  - **Main JS entry bundle (`index-*.js`)**: `459.94 kB` (`gzip: 138.63 kB`) — **78.4% smaller** (`69.2%` gzip reduction), **0 Vite chunk-size warnings**.
  - **Total JS chunks**: `113` on-demand chunks (`CustomerAnalyticsSkeleton`: `360.82 kB`, `FraudIntelligence`: `302.86 kB`, individual route chunks `6–39 kB`).
  - **Build time**: `1.06s`–`1.30s`.

## 4. Chunk Loading Failure Recovery & API Error Handling
- Implemented `ChunkLoadErrorBoundary.jsx`: catches `ChunkLoadError` / dynamic module import failures, renders dark-themed recovery UI with "Retry Loading Page", and performs a bounded `sessionStorage`-guarded reload (`sc_chunk_retry_count < 2`) to clear failed ES module promises without infinite reload loops.
- Verified in `frontend/e2e/lazy-and-chunk-recovery.spec.js`: aborting `**/assets/Products-*.js` triggers the recovery UI, and clicking "Retry Loading Page" loads the route cleanly.
- Existing `api.js` error interceptor preserves `400/401/403/404/409/429/500/503` and network error normalization without automatic blind retries on mutating `POST` order/payment calls.

## 5. Async Event Logging & Search-History Reliability
- `EventLoggingServiceImpl` reuses active read-write transactions (`REQUIRED` semantics) and dispatches via a bounded 2-thread daemon `event-log-writer` when outer transactions are `readOnly=true`.
- `ProductSearchServiceImpl` persists `SearchQuery` asynchronously via a bounded 2-thread daemon `search-history-writer` (`PROPAGATION_REQUIRES_NEW`, `readOnly=false`), keeping `GET /api/products?search=...` fast and free of PostgreSQL `25006` errors.

## 6. Observability: Correlation IDs, Structured Logging, Health & Metrics
- **Correlation IDs (`CorrelationIdFilter.java`)**: Validates inbound `X-Correlation-Id` (`^[a-zA-Z0-9_-]{8,64}$`) or generates `corr-<12hex>`, binds to SLF4J `MDC`, sets `X-Correlation-Id` response header, and logs `event=HTTP_REQUEST correlationId=... method=... path=... status=... durationMs=...` without PII or secrets.
- **Health & Metrics (`ObservabilityHealthAndMetricsConfig.java`, `application.yml`, `SecurityConfig.java`)**:
  - Exposed `health,info,metrics` and enabled health probes (`liveness`/`readiness`).
  - Added `paymentModeHealthIndicator` (`mode=TEST`, `liveEnabled=false`) and `fraudGovernanceHealthIndicator` (`ruleEngine=ACTIVE`, `mlScoringEnabled=false`).
  - `/actuator/health` remains public (`show-details: when-authorized`); `/actuator/metrics` and `/actuator/health/**` require `ROLE_ADMIN`.

## 7. Safety & Governance
- `securecommerce` DB untouched; Layer C verified against disposable PostgreSQL 16 (`127.0.0.1:55432/shopivo_e2e_test`).
- Fraud rule engine authoritative; ML/shadow/canary/hybrid disabled; Razorpay in TEST mode; no commits, pushes, or deployments.
