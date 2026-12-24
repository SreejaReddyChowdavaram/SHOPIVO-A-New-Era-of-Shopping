# SPRINT 20 — DEPLOYMENT READINESS, CONFIGURATION GOVERNANCE & ENVIRONMENT VALIDATION

**Project:** SHOPIVO (Secure Commerce AI)  
**Sprint:** 20  
**Date:** 2026-11-27

---

## 1. Overview

Sprint 20 provides a **deployment-readiness assessment, configuration governance, drift analysis, dependency compatibility, migration readiness, API compatibility, deterministic release-risk evaluation, and secret-free evidence export** layer for SHOPIVO.

> [!IMPORTANT]
> **Assessment-Only Sprint:** Sprint 20 does **not** deploy SHOPIVO, does **not** automatically modify configuration, and does **not** activate ML scoring.  
> `fraudRuleEngine = ACTIVE` | `mlScoring = INACTIVE` | `liveMl = DISABLED` | `shadowMl = DISABLED` | `canaryMl = DISABLED` | `hybridMl = DISABLED`.

---

## 2. Architecture

```mermaid
flowchart TD
    A["AdminFraudController\n/admin/fraud/deployment-readiness/**"] --> B["DeploymentReadinessService"]
    B --> C["Spring Environment & Config Inventory"]
    B --> D["Config Drift Analyzer\n(yml profiles, render.yaml, docker-compose.yml)"]
    B --> E["Security & API Compatibility Checks"]
    B --> F["Dependency & Flyway Migration Scanner"]
    B --> G["Deterministic Release Risk Engine"]
    B --> H["FraudDeploymentReadinessAssessmentRepository"]
    B --> I["FraudReleaseRiskFindingRepository"]
    B --> J["OperationalResilienceService\n(ML Safety & Backup Status)"]
    A --> K["Tab 21 — Deployment Readiness & Config Governance\n(FraudIntelligence.jsx)"]
```

---

## 3. Configuration Inventory & Governance

`GET /admin/fraud/deployment-readiness/config-inventory` classifies configuration items across six categories:
1. `REQUIRED` (`spring.datasource.url`, `spring.jpa.hibernate.ddl-auto`, `app.cors.allowed-origins`)
2. `OPTIONAL` (`spring.mail.host`, `app.google.client-id`)
3. `ENVIRONMENT_SPECIFIC` (`spring.profiles.active`, `spring.flyway.enabled`, `spring.flyway.baseline-on-migrate`, `server.error.include-stacktrace`)
4. `SECURITY_SENSITIVE` (`app.jwt.secret`, `spring.datasource.password`, `app.razorpay.key-secret`, `app.rate-limit.auth.enabled`) — **redacted; raw values are never returned or persisted**
5. `RESEARCH_SPECIFIC` (`app.razorpay.mode`, `fraud.ml.inference.api-token`)
6. `ML_SAFETY_CRITICAL` (`fraud.ml.inference.enabled`, `fraud.ml.inference.shadow-enabled`)

Validation statuses: `PASS`, `WARNING`, `FAIL`, `NOT_APPLICABLE`, `NOT_VERIFIED`.

---

## 4. Configuration Drift Detection

`GET /admin/fraud/deployment-readiness/config-drift` compares:
- `application.yml` vs `application-dev.yml` vs `application-prod.yml`
- `docker-compose.yml` (commented-out placeholder) vs `render.yaml` (active Render blueprint)
- `frontend/.env.example` vs `render.yaml` `VITE_API_URL`

---

## 5. Security, Dependency, Migration & API Readiness

- **Security Readiness** (`GET /admin/fraud/deployment-readiness/security-readiness`): Evaluates JWT secret state (without exposing value), RBAC (`@EnableMethodSecurity` + `/admin/**`), CORS allowlist, stateless sessions, HTTP security headers, rate limiting, stacktrace policy, and marks external TLS/HTTPS termination as `NOT_VERIFIED` from app runtime.
- **Dependency Compatibility** (`GET /admin/fraud/deployment-readiness/dependencies`): Reports runtime Java & Spring Boot versions, `frontend/package.json` (`react`, `vite`, `axios`), and Python requirements presence (`ml/requirements.txt`, `ml/inference/requirements-inference.txt`), falling back to `NOT_VERIFIED` if workspace files are absent.
- **Migration Readiness** (`GET /admin/fraud/deployment-readiness/migrations`): Scans `classpath*:db/migration/V*__*.sql`, detects historical version gaps (e.g., `V21`), and checks `flyway_schema_history` when reachable.
- **API Compatibility** (`GET /admin/fraud/deployment-readiness/api-compatibility`): Verifies `/api` context-path alignment, CORS origin coverage, and `Authorization: Bearer` token contract with `frontend/src/services/api.js`.

---

## 6. Deterministic Release Risk Engine & Assessment Statuses

`POST /admin/fraud/deployment-readiness/assess` computes findings across `CONFIGURATION`, `SECURITY`, `DATABASE`, `DEPENDENCY`, `API_COMPATIBILITY`, `INFRASTRUCTURE`, `RESEARCH`, `ML_SAFETY`, and `OPERATIONAL_READINESS` (`LOW`, `MEDIUM`, `HIGH`, `CRITICAL`) and assigns:
- `BLOCKED`: Any `FAIL` check or `CRITICAL`/`HIGH` risk finding.
- `NEEDS_REVIEW`: Warnings or `NOT_VERIFIED` items present without blocking failures.
- `READY_FOR_REVIEW`: No failures or warnings detected; still requires human sign-off (`deploymentAuthorized = false`).

---

## 7. Release Evidence & Database Schema (`V51`)

- **Flyway `V51__create_sprint20_deployment_readiness_tables.sql`**:
  - `fraud_deployment_readiness_assessments`
  - `fraud_release_risk_findings`
- **Evidence Export** (`GET /admin/fraud/deployment-readiness/evidence/{assessmentId}/export`): Produces a deterministic, PII-free, secret-free JSON evidence bundle with SHA-256 `evidenceChecksum`.

---

## 8. Admin Tab 21 & APIs

**Tab 21 (`deployment-readiness`: Deployment Readiness & Config)** in `FraudIntelligence.jsx` renders 9 sections: Readiness Overview, Configuration Governance, Configuration Drift, Security Readiness, Dependency Compatibility, Database Migration Readiness, API Compatibility, Release Risk Findings, and Release Evidence (with `Run Assessment` and `Export Evidence` protected by `ROLE_ADMIN`).

---

## 9. Limitations

- TLS/HTTPS termination at external reverse proxies (e.g., Render edge) cannot be verified from inside the Spring Boot runtime (`NOT_VERIFIED`).
- `docker-compose.yml` contains commented placeholder services; Render (`render.yaml`) is the configured deployment blueprint.
- External PostgreSQL backups remain `NOT_CONFIGURED` / `NOT_TESTED` per Sprint 19.
- Assessment status `READY_FOR_REVIEW` is advisory only and never authorizes or triggers deployment.
