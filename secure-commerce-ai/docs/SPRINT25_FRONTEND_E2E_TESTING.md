# SPRINT 25 — AUTOMATED FRONTEND E2E TESTING & CRITICAL COMMERCE JOURNEY PROTECTION

**Project:** SHOPIVO (`secure-commerce-ai`)  
**Sprint:** 25  
**Date:** 2026-11-27

---

## 1. Architecture Audit Summary

- **Routing**: React Router v7 in `frontend/src/routes/AppRoutes.jsx` with `ProtectedRoute` and `RoleRoute` (`ROLES.CUSTOMER`, `ROLES.SELLER`, `ROLES.ADMIN`), redirecting unauthenticated traffic to `/auth/portal-selection` and unauthorized roles to `/forbidden`.
- **Auth State**: Redux Toolkit `authSlice.js` persists `sc_access_token` and `sc_user` in `localStorage`.
- **CI Status**: No `.github` directory or CI pipeline existed prior to Sprint 25.

---

## 2. E2E Framework & Isolation

- **Framework**: `@playwright/test` with Chromium (`frontend/playwright.config.js`).
- **Production Guard**: `playwright.config.js` throws an error if `PLAYWRIGHT_BASE_URL` is not `localhost` or `127.0.0.1`.
- **Failure Diagnostics**: `screenshot: 'only-on-failure'`, `trace: 'retain-on-failure'`, HTML report (`open: 'never'`).
- **API & Database Isolation**: `frontend/e2e/helpers/mockApi.js` intercepts `**/api/**` via `page.route` with deterministic synthetic responses. **No live database records, orders, users, or Razorpay sandbox payments are mutated.**

---

## 3. Test Suites (`frontend/e2e/`)

| File | Coverage |
|---|---|
| `auth-and-rbac.spec.js` | Logged-out redirects, invalid credentials (`401`), valid customer login, role restrictions (`CUSTOMER` -> `/admin` & `/seller`, `SELLER` -> `/admin`), `ADMIN` dashboard & FraudIntelligence access |
| `commerce-journey.spec.js` | Product listing & detail navigation, cart item & calculation rendering, checkout page load without live Razorpay, order history/detail & `404` invalid order ID |
| `seller-admin-security.spec.js` | Seller products & orders views, Admin users/sellers/orders & FraudIntelligence Tab 20/21 navigation, HTTP `500` resilience without blank screen or secret leaks |

---

## 4. Execution Commands

```bash
cd frontend
npm run test:e2e
```

---

## 5. Limitations & Untested Workflows

- Live end-to-end backend-to-PostgreSQL browser tests (against a live Spring Boot + PostgreSQL instance) and real Razorpay checkout popup transactions were **not** executed in this sprint to preserve database isolation and avoid financial test-mode side effects.
