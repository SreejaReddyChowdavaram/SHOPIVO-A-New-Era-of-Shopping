# SHOPIVO Sprint 18 — Research Platform Security, Access Control, Auditability & Threat Hardening

## 1. Security Architecture & Controls
- **Authentication & Authorization**: Stateless JWT (`JwtAuthFilter`), `BCryptPasswordEncoder(12)`, URL-level `/admin/**` `hasRole("ADMIN")`, and controller-level `@PreAuthorize("hasRole('ADMIN')")` on `AdminFraudController`.
- **HTTP Security Headers**: `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: strict-origin-when-cross-origin`, and `Permissions-Policy: geolocation=(), microphone=(), camera=()`.
- **AccessDeniedHandler**: Records `ACCESS_DENIED` / `AUTHORIZATION_FAILURE` events in `fraud_research_security_events` whenever a non-admin caller attempts `/admin/fraud/**`.
- **Export Hardening**: Strict `^[A-Za-z0-9._-]{3,64}$` ID validation, bounded row/byte limits, recursive PII/secret stripping, and CSV formula-injection neutralization (`=`, `+`, `-`, `@`, `\t`, `\r`).
- **Rate Limiting**: Extended `RateLimiterService` with `checkResearchOpLimit` (configurable fixed-window limit for expensive research operations).

## 2. ML Safety Status
- Fraud Rule Engine: **ACTIVE** (authoritative)
- ML Scoring: **INACTIVE**
- Live / Shadow / Canary / Hybrid ML: **DISABLED**
