# SHOPIVO — System & Fraud Network Architecture

**Repository:** `secure-commerce-ai`  
**Stack:** React `19.2.8` + Vite `8.4.0` | Java `21` + Spring Boot `3.5.16` | PostgreSQL `16` (Flyway) / H2 (`test`)

---

## 1. High-Level System Architecture

```mermaid
flowchart TD
    Browser["Admin / Seller / Customer Browser"] --> SPA["React 19 + Vite 8.4 SPA"]
    SPA -->|"REST /api/* (JWT Bearer)"| Sec["Spring Security 6 (RateLimit, CORS, JwtAuthFilter)"]
    Sec --> Controllers["REST Controllers (Auth, Customer, Seller, Admin, FraudNetwork)"]
    Controllers --> Services["Transactional Service Layer"]
    Services --> Fraud["Rule-Based Fraud Engine + Evaluation Outbox"]
    Services --> JPA["Spring Data JPA / Hibernate 6.6"]
    JPA --> PG["PostgreSQL 16 (Flyway) / H2 (test)"]
    SPA -->|"Web Worker"| Worker["fraudNetworkLayout.worker.js (Barnes-Hut Quadtree)"]
```

---

## 2. Frontend Architecture (`frontend/`)

- **Routing & Guards**: `AppRoutes.jsx`, `ProtectedRoute.jsx`, and `RoleRoute.jsx` enforce role-specific portals (`/auth/*`, `/customer/*`, `/seller/*`, `/admin/*`, `/forbidden`).
- **State & API Layer**: Redux Toolkit (`authSlice`, `cartSlice`) + Axios service modules (`authService`, `orderService`, `paymentService`, `returnService`, `fraudService`, `fraudNetworkService`, etc.).
- **Fraud Network Workspace**:
  - `FraudNetwork.jsx` & `FraudNetworkCanvas.jsx`: Dual renderer (`SVG` and `CANVAS_2D`), toolbar controls, search-to-focus, investigation panel, and error fallback.
  - `fraudNetworkLayout.worker.js` + `barnesHutQuadtree.js` + `fraudNetworkGraph.js`: Off-thread force layout with deterministic seeding, component packing, and worker cancellation/stale-response protection.

---

## 3. Backend Architecture (`backend/`)

- **Security & Isolation**:
  - `JwtAuthFilter` validates HMAC-SHA256 JWTs and populates `@AuthenticationPrincipal User`.
  - `@PreAuthorize` enforces `CUSTOMER`, `SELLER`, and `ADMIN` access boundaries.
  - `DatabaseIsolationGuard` (`test` profile) and `E2eDatabaseIsolationGuard` (`e2e` profile) + `PostgresTestIsolationSupport` prevent any connection to production `securecommerce`, `onrender.com`, or port `5432`.
- **Commerce Workflows**:
  - **Customer**: Product browse/search → cart → server-computed checkout → sandbox payment (`TEST` mode) → order tracking, cancellation with stock restitution, returns, refunds, PDF invoices, and verified reviews.
  - **Seller**: Product submission (`PENDING`), inventory updates, seller-filtered order fulfillment (`CONFIRMED` → `PROCESSING` → `SHIPPED` → `DELIVERED`), refund workflow, and analytics.
  - **Admin**: Product moderation, user/seller status control, platform order/payment oversight, rule-based fraud review, and Fraud Network Intelligence.
- **Rule-Based Fraud Engine & Outbox**:
  - `FraudDetectionService` evaluates order risk deterministically using rule-based scoring and writes `FraudRiskScore`, `FraudAlert`, and `FraudRiskExplanation` records.
  - `FraudEvaluationOutboxServiceImpl` coordinates PostgreSQL-safe claiming, lease renewal heartbeats, stale-worker rollback protection, and retry scheduling.
  - ML/HGT/GraphSAGE/Shadow/Canary/Hybrid production scoring remains disabled (`fraud.ml.inference.enabled: false`).

---

## 4. Fraud Network Intelligence Architecture

> **Administrative Investigation Aid:** The Fraud Network workspace operates on synthetic/demo graph data (`AdminFraudNetworkService`) and assists administrators in exploring entity relationships. Path or cluster presence does not automatically establish fraud or trigger enforcement.

- **Entity Types (`VALID_ENTITY_TYPES`)**: `user`, `seller`, `order`, `product`, `device`, `ip`, `address`, `payment`.
- **Relationship Types (`VALID_RELATIONSHIP_TYPES`)**: `placed`, `contains`, `owns`, `paid_by`, `uses_device`, `uses_ip`, `ships_to`, `reviewed`.
- **Backend Graph APIs (`/api/admin/fraud-network`, `@PreAuthorize("hasRole('ADMIN')")`)**:
  - `GET /summary`, `GET /graph`, `GET /search?q=`, `GET /entities/{entityId}`, `GET /entities/{entityId}/neighbors?depth=`, `GET /clusters`, `GET /analytics`, `GET /path?source=&target=&mode=`, `POST /validate`
  - Investigation workflow: `GET /investigations`, `POST /investigations`, `PATCH /investigations/{id}/status`, `POST /investigations/{id}/notes`, `POST /investigations/{id}/timeline`
- **Rendering & Performance**:
  - **SVG Renderer**: Viewport-culled SVG nodes/edges with interactive selection and label collision handling.
  - **Canvas2D Renderer**: High-scale `<canvas>` rendering paired with a synchronized `VirtualFocusOverlay` (`role="button"`, `tabIndex={0}`, `aria-label`, `aria-pressed`) so keyboard users and screen readers retain full node focus parity.
  - **Barnes-Hut Quadtree Layout**: Reusable-buffer Barnes-Hut repulsion in `fraudNetworkLayout.worker.js` (`10,000`-node layout `225.98 ms` median in Sprint 73).
  - **Search-to-Focus**: Local indexed/filtered search (`0.806 ms` 10k-node median), Next/Prev/Clear result cycling, pan/zoom centering (`0 px` drift), and live screen-reader announcements (`sr-only`).
  - **Worker Error Fallback**: Cancellation of stale requests and automatic fallback to `sync-fallback` layout mode if the Web Worker fails or times out.
