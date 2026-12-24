# SPRINT 27 — REAL BROWSER-TO-BACKEND END-TO-END INTEGRATION TESTING

**Project:** SHOPIVO (`secure-commerce-ai`)  
**Sprint:** 27  
**Date:** 2026-11-28

---

## 1. Architecture & Three-Layer Test Separation

| Layer | Suite | Target Backend & DB | API Mocking |
|---|---|---|---|
| **Layer A** | `frontend/e2e/*.spec.js` (`playwright.config.js`) | Vite preview `:5173`, no backend | **Yes** (`mockApi.js` intercepts `/api/**`) |
| **Layer B** | `backend/src/test/.../Sprint26FullStackApiContractIntegrationTest.java` | Spring Boot `RANDOM_PORT` + H2 `MODE=PostgreSQL` | **No** (real TCP HTTP) |
| **Layer C (Sprint 27)** | `frontend/e2e-fullstack/*.spec.js` (`playwright.fullstack.config.js`) | Vite preview `:5173` -> Spring Boot `e2e` `:8085` -> **Isolated PostgreSQL 16** `:55432/shopivo_e2e_test` | **No** (mocking strictly forbidden) |

---

## 2. Disposable PostgreSQL 16 Setup & Isolation Guard

- **Why Disposable Local PostgreSQL 16 instead of Testcontainers**: Docker is not installed on this workstation. Instead of falling back to H2 or touching the developer `securecommerce` database on port `5432`, `scripts/run-sprint27-fullstack-e2e.ps1` provisions an isolated, disposable PostgreSQL 16 cluster via `initdb.exe` and `postgres.exe` in `%TEMP%\shopivo_sprint27_pgdata`:
  - **Host / Port**: `127.0.0.1:55432` (localhost-only, never `5432`).
  - **Database**: `shopivo_e2e_test` (owned by synthetic role `shopivo_e2e`).
  - **Schema**: Managed by real **Flyway** migrations (`V1`–`V51`) with `spring.jpa.hibernate.ddl-auto: validate`.
  - **Teardown**: Stopped and deleted in `finally` after every run.

- **Runtime Fail-Closed Guard (`E2eDatabaseIsolationGuard.java`)**:
  - Active only on `@Profile("e2e")`.
  - Refuses to boot Spring Boot if:
    - `e2e` profile is not active.
    - `app.razorpay.live-enabled=true` or `app.razorpay.mode=LIVE`.
    - `fraud.ml.inference.enabled=true` or `shadow-enabled=true`.
    - JDBC URL contains `securecommerce`, `prod`, `onrender.com`, or `:5432/`.
    - JDBC URL does not start with `jdbc:postgresql://127.0.0.1:` or `localhost:` or does not contain `e2e_test`.
    - Live SQL query `SELECT current_database(), inet_server_port()` fails isolation checks.

---

## 3. Target Blocking & Security Controls

- `frontend/playwright.fullstack.config.js` rejects non-localhost `PLAYWRIGHT_BASE_URL` or `VITE_API_URL`, and aborts if `PLAYWRIGHT_MOCK_API=true`.
- `frontend/e2e-fullstack/helpers/fullstackGuard.js` (`installFullStackTargetGuard`) intercepts all browser network requests and aborts any request leaving `127.0.0.1` / `localhost` (e.g. Render production URLs or external Razorpay scripts).

---

## 4. Journeys Verified in Layer C (`6/6` Passed)

1. **Unauthenticated Redirects & Target Blocking** (`01-auth-and-rbac.spec.js`): Protected customer/seller/admin routes redirect to `/auth/portal-selection`; external `onrender.com` requests are blocked by the localhost guard.
2. **Real Auth, Persistence, RBAC & Invalid Login** (`01-auth-and-rbac.spec.js`): Customer registers via UI (`POST /api/auth/register` -> `201`), persists session across reload (`GET /api/auth/me` -> `200`), is blocked from seller/admin UI (`/forbidden`) and API (`403`), logs out, and receives real `401` on bad password.
3. **Catalog Browsing, Cart Persistence, Checkout Boundary & Orders** (`02-commerce-browsing-cart-checkout-orders.spec.js`): Customer browses Flyway-seeded PostgreSQL products (`GET /api/products` -> `200`), views product details (`GET /api/products/:id` -> `200`), adds to cart (`POST /api/cart/items`), reloads `/customer/cart` to verify PostgreSQL persistence (`GET /api/cart`), verifies invalid product contract (`400`/`404`), loads `/customer/checkout` without live Razorpay transactions, verifies missing `addressId` checkout validation (`400`), and loads `/customer/orders` (`GET /api/orders/mine` -> `200`) and invalid order `/customer/orders/999999` safely.
4. **Seller Isolation** (`03-seller-admin-and-error-handling.spec.js`): Registers two synthetic sellers, Seller A creates a product (`POST /api/seller/products`), Seller B is denied access (`403`/`404`), Seller A logs in via `/auth/seller` and views `/seller/products` & `/seller/orders`, and is blocked from `/admin/dashboard` (`/forbidden`) and `/api/admin/fraud/overview` (`403`).
5. **Admin Authorization** (`03-seller-admin-and-error-handling.spec.js`): Synthetic E2E admin (`s27_admin@shopivo.test`, seeded only in disposable `shopivo_e2e_test`) logs in via `/auth/admin` (`POST /api/auth/login` -> `200`) and accesses `/admin/users`, `/admin/sellers`, `/admin/orders`, and `/admin/fraud-intelligence` (`200`).
6. **Cross-Layer Error Handling** (`03-seller-admin-and-error-handling.spec.js`): Verifies real `401` and `404` responses, plus UI stability without blank screens or secret/stack-trace leakage on simulated `503`.

---

## 5. Execution Commands

- **Layer C (Full-Stack Real Browser -> Spring Boot -> Disposable PostgreSQL 16)**:
  ```powershell
  powershell -ExecutionPolicy Bypass -File .\scripts\run-sprint27-fullstack-e2e.ps1
  ```
- **Layer A (Mocked Browser E2E)**:
  ```powershell
  cd frontend && npm run build && npm run test:e2e
  ```
- **Layer B (Backend API Contract Integration Tests)**:
  ```powershell
  cd backend && .\mvnw.cmd test -Dtest=Sprint26FullStackApiContractIntegrationTest
  ```

---

## 6. Limitations, Risks & Safety Guarantees

- **Limitations**:
  - Docker is unavailable on this workstation, so Testcontainers PostgreSQL is not used; disposable local PostgreSQL 16 (`initdb` + `postgres.exe` on `127.0.0.1:55432`) provides equivalent real-PostgreSQL + Flyway coverage locally.
  - Real Razorpay payment completion and real refund settlement are intentionally not executed; checkout stops safely at the pre-payment boundary and validation checks.
- **Safety Guarantees**:
  - `fraudRuleEngine = ACTIVE`, `mlScoring = INACTIVE`, `liveMl/shadowMl/canaryMl/hybridMl = DISABLED`.
  - Zero modifications to `securecommerce` database, historical Flyway migrations, or production payment/checkout workflows.
  - No git commit, push, or deployment performed.
