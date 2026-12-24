# SPRINT 28 — COMPREHENSIVE REGRESSION, CONCURRENCY & TRANSACTION INTEGRITY

**Project:** SHOPIVO (`secure-commerce-ai`)  
**Sprint:** 28  
**Date:** 2026-11-28

---

## 1. Sprint Objectives
Verify transaction atomicity, concurrency safety, overselling prevention, duplicate order protection, rollback integrity, seller/authorization isolation, and full-platform regression across all backend, ML, inference, and browser E2E layers without modifying production/developer data or activating ML.

## 2. Architecture Audit & Transaction Boundaries
- **Cart (`CartServiceImpl`, `CartRepository`, `CartItem`)**: `@Transactional` service; `carts.user_id` UNIQUE; `cart_items` has `UNIQUE (cart_id, product_id)` (`uq_cart_product`) and `CHECK (quantity > 0)`.
- **Order & Inventory (`OrderServiceImpl`, `InventoryServiceImpl`, `ProductRepository`)**: `@Transactional` `placeOrder` creates `Order` + `OrderItem`s, reserves stock via `InventoryService.reserveStockForOrder` (`ProductRepository.findByIdWithLock`, `PESSIMISTIC_WRITE`), and clears cart. `products.stock_quantity` has DB `CHECK (stock_quantity >= 0)`.
- **Payment Webhooks (`PaymentServiceImpl`)**: Verifies HMAC signature, deduplicates via `payment_webhook_events.event_id` (`UNIQUE`).
- **Exception Handling (`GlobalExceptionHandler`)**: Maps `OptimisticLockingFailureException` and `DataIntegrityViolationException` to HTTP `409 Conflict` without leaking SQL details.

## 3. Concurrency Findings & Defects Reproduced / Fixed
1. **Defect 1 — Hibernate L1 Cache Masked `PESSIMISTIC_WRITE` Lock During Concurrent Stock Reservation (Overselling)**:
   - **Reproduced**: In `Sprint28ConcurrencyAndIntegrityIntegrationTest.concurrentInventoryPurchasesNeverOversellOrGoNegative`, 5 concurrent buyers each ordering 1 unit of a product with `stockQuantity = 3` all succeeded (`5` orders created, `stockQuantity = 2` instead of `0`).
   - **Root Cause**: `CartRepository.findByUserId` (`LEFT JOIN FETCH i.product`) and `OrderServiceImpl.placeOrder` (`findById`) loaded `Product` into the Hibernate L1 persistence context *before* `InventoryServiceImpl.reserveStockForOrder` called `findByIdWithLock(productId)`. Hibernate returned the stale L1-cached `Product` instance despite acquiring `SELECT ... FOR UPDATE`.
   - **Fix**: Added `entityManager.refresh(product, LockModeType.PESSIMISTIC_WRITE)` in `InventoryServiceImpl.reserveStockForOrder` and `restoreStockForOrder` so Hibernate always re-reads the committed row under lock.
2. **Defect 2 — Concurrent Duplicate Checkout Race on Same Customer Cart**:
   - **Root Cause**: `OrderServiceImpl.placeOrder` read `CartRepository.findByUserId(customerId)` without a row lock, allowing concurrent `placeOrder` calls from the same customer to both read non-empty cart items before either cleared the cart.
   - **Fix**: Added `CartRepository.findByUserIdWithLock` (`@Lock(LockModeType.PESSIMISTIC_WRITE)`) and invoked it at the start of `OrderServiceImpl.placeOrder` to serialize concurrent checkouts per customer.

## 4. Database Constraints & Isolation Strategy
- `DatabaseIsolationGuard` (Layer B) and `E2eDatabaseIsolationGuard` (Layer C) fail closed on `securecommerce`, `:5432/`, `prod`, or `onrender.com`.
- Layer B runs in isolated H2 `MODE=PostgreSQL` (`jdbc:h2:mem:testdb`); Layer C runs in disposable PostgreSQL 16 (`127.0.0.1:55432/shopivo_e2e_test`).

## 5. Concurrency, Rollback, Seller Isolation & Webhook Tests (`Sprint28ConcurrencyAndIntegrityIntegrationTest`)
1. **Cart Concurrency**: Concurrent `addItem` (5 threads), `updateQuantity` + `removeItem` -> single `CartItem` row, positive quantity, zero orphaned records (`PASSED`).
2. **Duplicate Order Requests**: 2 concurrent `placeOrder` calls for same customer -> 1 succeeds, 1 fails, stock decremented once (`PASSED`).
3. **Inventory Race**: 5 concurrent buyers on `stockQuantity = 3` -> 3 succeed, 2 fail, `stockQuantity == 0` (`PASSED`).
4. **Transaction Rollback**: Injected failure inside `TransactionTemplate` rolls back `Order` and restores `stockQuantity`, and subsequent valid `placeOrder` succeeds (`PASSED`).
5. **Seller Isolation**: Concurrent cross-seller `GET /api/seller/products/{id}` returns `403` for Seller B and `200` for Seller A (`PASSED`).
6. **Duplicate Webhook**: Duplicate `payment.captured` with identical `X-Razorpay-Event-Id` processed idempotently once (`PASSED`).

## 6. Full Regression Results
- **Sprint 28 Concurrency & Integrity (`Sprint28ConcurrencyAndIntegrityIntegrationTest`)**: `6/6` passed (`0` failed, `0` skipped).
- **Full Backend Maven Suite (`mvnw test`)**: `416` tests run: `415` passed, `0` failed, `0` skipped, `1` error (`Sprint9MlMonitoringIntegrationTest.monitoringRunAlertDeduplicationLifecycleAndConfigWork` NPE on `alerts.get(0)` when shared H2 `fraud_shadow_evaluations` already had 6 rows from earlier tests, making `dataQualityStatus=HEALTHY` with 0 alerts).
- **Python ML Research Suite (`python -m pytest ml/tests`)**: `64/64` passed.
- **Python Inference Suite (`python -m pytest ml/inference/tests`)**: `14/14` passed.
- **Frontend Production Build (`npm run build`)**: Passed (`2653` modules).
- **Layer A Mocked Playwright (`npm run test:e2e`)**: `13/13` passed.
- **Layer C Real Browser-to-Backend PostgreSQL 16 E2E (`run-sprint27-fullstack-e2e.ps1`)**: Re-run after final fixes (see Sprint 28 Final Report).

## 7. Limitations, Fraud Governance & Safety
- `Sprint28ConcurrencyAndIntegrityIntegrationTest` ran against isolated H2 `MODE=PostgreSQL` (`jdbc:h2:mem:testdb`), while Layer C ran against real disposable PostgreSQL 16 (`127.0.0.1:55432/shopivo_e2e_test`).
- Real Razorpay transactions and live refunds were not executed.
- Fraud rule engine remains authoritative; ML scoring, shadow, canary, and hybrid modes remain disabled.
- `securecommerce` DB untouched; no commits, pushes, or deployments performed.
