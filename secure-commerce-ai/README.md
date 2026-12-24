# SHOPIVO — Secure Commerce & AI Fraud Detection Platform

[![Java](https://img.shields.io/badge/Java-21%20LTS-orange.svg)](https://adoptium.net/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.5.16-brightgreen.svg)](https://spring.io/projects/spring-boot)
[![React](https://img.shields.io/badge/React-19.2.8-blue.svg)](https://react.dev/)
[![Vite](https://img.shields.io/badge/Vite-8.4.0-purple.svg)](https://vitejs.dev/)
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-336791.svg)](https://www.postgresql.org/)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

---

## 1. Project Overview

**SHOPIVO** (`secure-commerce-ai`) is a multi-vendor e-commerce and fraud intelligence platform built as a B.Tech Computer Science Capstone Project. It combines:
- **Multi-Role E-Commerce Monolith**: Customer shopping workflows, Seller catalog/inventory/fulfillment operations, and Admin governance.
- **Authoritative Rule-Based Fraud Detection**: Real-time order risk scoring, fraud alerts, explanation records, outbox-backed asynchronous evaluation, and analyst adjudication.
- **Admin Fraud Network Intelligence**: Interactive graph exploration workspace with dual `SVG` + `Canvas2D` rendering, Web Worker Barnes-Hut layout, search-to-focus, keyboard navigation, and investigation timelines (strictly an administrative investigation aid using synthetic/demo data).

> **Governance & Safety Boundary:** Production ML/HGT/GraphSAGE/Shadow/Canary/Hybrid scoring remains **disabled**. The rule-based fraud engine is authoritative, no automatic fraud enforcement is active, and no live payment or refund gateways are invoked in test/evaluation modes.

---

## 2. Main Features

- **Customer Portal**: Registration/login, catalog browsing, search & recommendations, cart, wishlist, address book, sandbox checkout, order history, cancellations, returns, refunds, reviews, coupons, PDF invoices, and notifications.
- **Seller Portal**: Merchant onboarding/verification, product CRUD (`PENDING`/`APPROVED`/`REJECTED`), inventory updates, seller-scoped order fulfillment (`CONFIRMED` → `PROCESSING` → `SHIPPED` → `DELIVERED`), refund handling, and sales analytics.
- **Admin Portal**: Product moderation, user/seller governance, order & payment oversight, rule-based fraud alerts & intelligence, and **Fraud Network Intelligence** (`/admin/fraud-network`).
- **Fraud Network Intelligence**:
  - **8 Entity Types**: `user`, `seller`, `order`, `product`, `device`, `ip`, `address`, `payment`.
  - **8 Relationship Types**: `placed`, `contains`, `owns`, `paid_by`, `uses_device`, `uses_ip`, `ships_to`, `reviewed`.
  - **Hybrid Rendering & Scale**: Viewport-culled `SVG` for standard graphs and `Canvas2D` + `VirtualFocusOverlay` for large graphs, powered by a reusable-buffer Barnes-Hut quadtree Web Worker (`fraudNetworkLayout.worker.js`) with synchronous fallback.
  - **Accessibility & UX**: Search-to-focus with Next/Prev/Clear, keyboard navigation, `aria-label`/`aria-pressed` semantics, and screen-reader live announcements.

---

## 3. Technology Stack

| Layer | Technologies |
|---|---|
| **Frontend** | React `19.2.8`, Vite `8.4.0`, React Router DOM `7.18.2`, Redux Toolkit `2.12.0`, Tailwind CSS `4.3.3`, Axios `1.21.1`, Recharts `3.10.1`, Lucide React `1.31.0`, Zod `4.6.7` |
| **Frontend Quality** | Playwright `1.65.1`, Oxlint `1.75.0` |
| **Backend** | Java `21`, Spring Boot `3.5.16`, Spring Security 6, Stateless JWT (`jjwt 0.12.6`), Spring Data JPA / Hibernate `6.6`, Flyway (`50` SQL migrations), iText PDF |
| **Databases** | PostgreSQL `16` (runtime / isolated `e2e_test`), H2 in-memory `MODE=PostgreSQL` (`test` profile) |
| **ML Research (`ml/`)** | Python research/benchmark scripts & reports (production ML scoring disabled by governance) |

---

## 4. Architecture Overview & Repository Structure

See [ARCHITECTURE.md](ARCHITECTURE.md) for full system, security, workflow, and Fraud Network data-flow documentation.

```text
secure-commerce-ai/
├── frontend/                   # React 19 + Vite 8.4 SPA, Web Worker, Playwright E2E
│   ├── e2e/                    # Layer A mocked Playwright specs
│   ├── e2e-fullstack/          # Layer C real browser-to-backend Playwright specs
│   └── src/
│       ├── components/fraud/   # FraudNetworkCanvas (SVG + Canvas2D + VirtualFocusOverlay)
│       ├── pages/              # auth/, customer/, seller/, admin/ (FraudNetwork, FraudIntelligence)
│       ├── utils/              # barnesHutQuadtree.js, fraudNetworkGraph.js, wasmBarnesHut.js
│       └── workers/            # fraudNetworkLayout.worker.js
├── backend/                    # Java 21 + Spring Boot 3.5.16 modular monolith
│   ├── src/main/java/com/securecommerce/platform/
│   │   ├── auth/, user/, product/, cart/, order/, payment/, returns/, review/, analytics/
│   │   ├── fraud/              # Rule engine, outbox, FraudNetwork controller/service
│   │   ├── security/, config/  # JwtAuthFilter, SecurityConfig, E2eDatabaseIsolationGuard
│   └── src/main/resources/
│       ├── application*.yml    # Base, dev, test (H2), e2e (PostgreSQL)
│       └── db/migration/       # 50 Flyway SQL migrations
├── docs/                       # Progress tracker, sprint architecture docs, runbooks
├── ml/                         # ML research scripts & Sprint/Handover JSON reports
├── scripts/                    # Isolated E2E, perf, and verification scripts
├── ARCHITECTURE.md             # System & Fraud Network architecture guide
└── README.md                   # Project overview, setup, testing, scope & handover
```

---

## 5. Installation & Environment Configuration Guide

### Frontend Setup
- **Prerequisites**: Node.js `22+` (or `18+`), npm.
- **Install dependencies**:
  ```powershell
  cd frontend
  npm ci
  ```
- **Environment configuration**: Optional `.env.local` (e.g., `VITE_API_URL=http://127.0.0.1:8080/api`). Never commit secrets.
- **Development server**:
  ```powershell
  npm run dev
  ```
- **Production build**:
  ```powershell
  npm run build
  ```

### Backend Setup
- **Prerequisites**: Java `21` LTS, Maven Wrapper (`./mvnw` / `.\mvnw.cmd`).
- **Configuration profiles**:
  - `test` (`application-test.yml`): Isolated H2 in-memory database (`jdbc:h2:mem:testdb;MODE=PostgreSQL`), Flyway disabled, Hibernate `create-drop`.
  - `e2e` (`application-e2e.yml`): Isolated localhost PostgreSQL (`127.0.0.1:55432`), Flyway enabled, `ddl-auto=validate`, guarded by `E2eDatabaseIsolationGuard`.
  - `postgres-e2e-test` (`backend/src/test/resources/application-postgres-e2e-test.yml`): Centralized PostgreSQL integration-test profile paired with `e2e`, targeting `${PG_TEST_DB_URL:jdbc:postgresql://127.0.0.1:55432/e2e_test}`.
- **Build backend JAR (skipping tests)**:
  ```powershell
  cd backend
  .\mvnw.cmd -B -DskipTests package
  ```

### Database Setup & Isolation Rules
- **Never** connect test or demo runs to the production `securecommerce` database or port `5432`.
- **H2 Testing**: Runs automatically under `@ActiveProfiles("test")` with zero external database setup.
- **PostgreSQL Integration Testing**: Requires:
  - Active `e2e` and `postgres-e2e-test` profiles.
  - Database name **`e2e_test`** on `127.0.0.1:55432` (default) or a validated localhost `PG_TEST_DB_URL` ending in `/e2e_test`.
  - PostgreSQL integration tests **fail closed** via `E2eDatabaseIsolationGuard` and `PostgresTestIsolationSupport` and **never silently fall back to H2**.

---

## 6. Testing Guide

| Check | Exact Command | Requires Postgres? | Latest Verified Evidence |
|---|---|---|---|
| **Frontend Build** | `cd frontend && npm run build` | No | `PASS` (`698 ms`, `2557` modules) |
| **Frontend Lint** | `cd frontend && npm run lint` | No | Available via `oxlint` |
| **Playwright Layer A (5 core specs)** | `cd frontend && npx playwright test e2e/auth-and-rbac.spec.js e2e/commerce-journey.spec.js e2e/seller-admin-security.spec.js e2e/sprint74-search-to-focus.spec.js e2e/sprint75-fraud-network-smoke.spec.js --reporter=list --timeout=90000` | No (mocked `/api/**`) | `18/18 PASS` (`2.0m`) |
| **Fraud Network Layout & Search Benchmark** | `node ml/reports/graph_experiments/sprint74/run_sprint74_benchmarks.mjs` | No | `PASS` (`0.806 ms` 10k search, `0 px` drift) |
| **Backend H2 Regression (14 classes)** | `cd backend && .\mvnw.cmd -B test "-Dtest=Sprint62FraudNetworkIntegrationTest,Sprint63FraudNetworkIntegrationTest,Sprint64FraudNetworkIntegrationTest,Sprint64RealBrowserE2eIntegrationTest,Sprint18SecurityHardeningIntegrationTest,FraudDetectionIntegrationTest,FraudIntelligenceIntegrationTest,AdminOrderManagementIntegrationTest,AdminPaymentManagementIntegrationTest,CustomerRegressionIntegrationTest,SellerOrderManagementIntegrationTest,SellerRefundWorkflowIntegrationTest,AuthRateLimitingIntegrationTest,SearchAndRecommendationIntegrationTest"` | No (H2 `test` profile) | `132/132 PASS` (`02:52 min`) |
| **Isolated PostgreSQL Tests** | `cd backend && .\mvnw.cmd -B test "-Dtest=FraudOutboxPostgresIntegrationTest,Sprint12AnalyticsOptimizationPostgresTest"` | **Yes** (`e2e_test` on `127.0.0.1:55432`) | `14/14 PASS` (`13/13` Outbox + `1/1` Analytics, `32.43 s`) |

---

## 7. Security & Governance

- **Authentication & RBAC**: Stateless JWT (`JwtAuthFilter`) + Spring Security `@PreAuthorize` role enforcement (`CUSTOMER`, `SELLER`, `ADMIN`), rate limiting (`AuthRateLimitingIntegrationTest`), and server-derived actor identity (`@AuthenticationPrincipal`).
- **Database Isolation**: `DatabaseIsolationGuard` (`test` profile) and `E2eDatabaseIsolationGuard` (`e2e` profile) + `PostgresTestIsolationSupport` fail closed if any URL references `securecommerce`, `prod`, `onrender.com`, or port `5432`.
- **Dependency Audit**: `cd frontend && npm audit fix` closed Sprint 75 advisories to **`0` vulnerabilities** (`0` critical, `0` high, `0` moderate, `0` low).
- **Payment & Fraud Authority**: Razorpay runs in `TEST` / sandbox mode (`live-enabled: false`). ML/HGT/GraphSAGE/Shadow/Canary/Hybrid production scoring is disabled; the rule-based engine is authoritative. *(This project does not claim external security certification.)*

---

## 8. Final Project Scope Matrix

| Feature / Area | Implementation Status | Verification Evidence | Remaining Limitation |
|---|---|---|---|
| **Authentication, RBAC & Rate Limiting** | `PASS` | `auth-and-rbac.spec.js` (`6/6`), `Sprint18SecurityHardeningIntegrationTest`, `AuthRateLimitingIntegrationTest` | Evaluated in synthetic test profiles |
| **Customer Commerce (Browse, Cart, Checkout, Orders)** | `PASS` | `commerce-journey.spec.js` (`4/4`), `CustomerRegressionIntegrationTest`, `SearchAndRecommendationIntegrationTest` | Sandbox payment simulation only (`live-enabled: false`) |
| **Seller Operations (Catalog, Inventory, Orders, Refunds)** | `PASS` | `seller-admin-security.spec.js`, `SellerOrderManagementIntegrationTest`, `SellerRefundWorkflowIntegrationTest` | Automated bank payout disbursement out of scope |
| **Admin Governance & Moderation** | `PASS` | `seller-admin-security.spec.js` (`3/3`), `AdminOrderManagementIntegrationTest`, `AdminPaymentManagementIntegrationTest` | Evaluated in isolated test environment |
| **Rule-Based Fraud Detection & Outbox** | `PASS` | `FraudDetectionIntegrationTest`, `FraudIntelligenceIntegrationTest`, `FraudOutboxPostgresIntegrationTest` (`13/13` on `e2e_test`) | No automatic fraud enforcement; analyst review required |
| **Fraud Network Intelligence (`SVG` + `Canvas2D`)** | `PASS` | `Sprint62`-`64` + `Sprint64RealBrowserE2eIntegrationTest` (`2/2`), `sprint74-search-to-focus` (`2/2`), `sprint75-fraud-network-smoke` (`3/3`), `run_sprint74_benchmarks.mjs` | Administrative investigation aid using synthetic/demo graph data |
| **PostgreSQL Analytics & Outbox Integration** | `PASS WITH LIMITATIONS` | `14/14` combined pass on disposable `e2e_test:55432` | Requires explicit isolated `e2e_test` Postgres instance; fails closed otherwise |
| **ML / HGT / GraphSAGE / Shadow / Canary / Hybrid Scoring** | `NOT IMPLEMENTED` (Production Active) | Intentionally disabled by governance (`fraud.ml.inference.enabled: false`) | Research artifacts exist in `ml/`, production ML scoring disabled |
| **Citizen / Officer Civic Complaint Workflows** | `OUT OF SCOPE` | Not applicable — SHOPIVO is a multi-vendor e-commerce & fraud platform | Not part of repository domain |

---

## 9. Known Limitations & Handover Notes

1. **PostgreSQL Dependency for `@Tag("postgres")` Tests**: `FraudOutboxPostgresIntegrationTest` and `Sprint12AnalyticsOptimizationPostgresTest` intentionally fail closed if an isolated `e2e_test` PostgreSQL instance is not running on `127.0.0.1:55432` (or `PG_TEST_DB_URL`).
2. **Sandbox Payments & Disabled ML Scoring**: Live payment capture and automated ML-based order blocking are intentionally disabled.
3. **Evaluation Scope**: All regression and E2E verifications were executed against isolated H2, disposable PostgreSQL `e2e_test`, and mocked/synthetic test environments rather than production.

---

## 10. Key Handover Documentation

- **System & Fraud Network Architecture**: [ARCHITECTURE.md](ARCHITECTURE.md)
- **Master Progress Tracker**: [docs/SHOPIVO_MASTER_PROGRESS_TRACKER.md](docs/SHOPIVO_MASTER_PROGRESS_TRACKER.md) (`94%` completion)
- **Machine-Readable Handover Artifacts**: `ml/reports/graph_experiments/final_handover/`
- **License**: [MIT License](LICENSE)
