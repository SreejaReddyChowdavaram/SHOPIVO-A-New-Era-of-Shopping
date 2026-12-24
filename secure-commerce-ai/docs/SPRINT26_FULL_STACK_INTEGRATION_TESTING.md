# SPRINT 26 — FULL-STACK INTEGRATION TESTING & API CONTRACT VERIFICATION

**Project:** SHOPIVO (`secure-commerce-ai`)  
**Sprint:** 26  
**Date:** 2026-11-27

---

## 1. Architecture & Isolation

- **Database Isolation Guard** (`backend/src/test/java/com/securecommerce/platform/DatabaseIsolationGuard.java`):
  - Enforces `"test"` Spring profile active and verifies JDBC URL starts with `jdbc:h2:mem:` (or an explicit `_test`/`testdb` PostgreSQL URL).
  - Fails closed (`IllegalStateException`) if `securecommerce`, `prod`, `production`, or `onrender.com` appears in the JDBC URL.
- **Testcontainers Limitation**: Docker is not installed on this workstation, so Testcontainers PostgreSQL cannot run here. Isolated in-memory H2 in PostgreSQL mode (`MODE=PostgreSQL` via `application-test.yml`) provides strict isolation with zero risk to the local `securecommerce` PostgreSQL database.

---

## 2. Verification Layers

| Layer | Mechanism | Real Backend / DB? | Status |
|---|---|---|---|
| **API Contract Integration** | `Sprint26FullStackApiContractIntegrationTest` (`RANDOM_PORT` + `TestRestTemplate` over TCP) | **Yes** (real Spring Boot + real isolated H2 `testdb`) | Executed & Passed |
| **Browser UI E2E (Sprint 25)** | Playwright Chromium (`frontend/e2e/*.spec.js`) | Mocked `/api/**` (`mockApi.js`) | Executed & Passed (`13/13`) |
| **Full-Stack Browser Config** | `frontend/playwright.fullstack.config.js` | Prepared for CI with local backend on `:8085` | Config verified; live browser-to-backend run deferred to CI |

---

## 3. Contracts Verified Over Real HTTP (`Sprint26FullStackApiContractIntegrationTest`)

1. **Database Isolation**: `jdbc:h2:mem:` verified; `securecommerce` rejected.
2. **Authentication**: `POST /api/auth/register` (`201 Created`, JWT token), `POST /api/auth/login` invalid password (`401 Unauthorized`), `GET /api/auth/me` (`200 OK`).
3. **Products & Categories**: `GET /api/products?page=0&size=10` (`200 OK`, `data.content` array), `GET /api/categories` (`200 OK`, `data` array).
4. **Cart & Checkout Validation**: `GET /api/cart` (`200 OK`), invalid `CartItemRequest` (`400 Bad Request`), `POST /api/orders` missing `addressId` (`400 Bad Request`), `GET /api/orders/mine` (`200 OK`).
5. **Seller & Admin RBAC**: `CUSTOMER` -> `/api/admin/fraud/overview` (`403`), `CUSTOMER` -> `/api/seller/products` (`403`), `SELLER` -> `/api/seller/products` (`200`), `SELLER` -> `/api/admin/fraud/overview` (`403`), unauthenticated -> `/api/admin/fraud/deployment-readiness/overview` (`401`).

---

## 4. Safety Guarantees

- `fraudRuleEngine = ACTIVE`, `mlScoring = INACTIVE`, `liveMl/shadowMl/canaryMl/hybridMl = DISABLED`.
- No live `securecommerce` database tables modified; no Razorpay live transactions; no commits/pushes/deployments.
