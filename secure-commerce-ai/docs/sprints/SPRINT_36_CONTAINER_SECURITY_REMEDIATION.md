# SHOPIVO — Sprint 36: Container Security Remediation, Image Scanning & CI Verification Preparation

**Project:** SHOPIVO (`secure-commerce-ai`)  
**Sprint:** 36  
**Date:** 2026-11-28  
**Verdict:** **PASS WITH LIMITATIONS** (`shopivo-inference:sprint36` remediated Debian `13.8` `libzstd1 CVE-2026-124851` to `0` fixed CRITICAL/HIGH OS advisories; `shopivo-backend:sprint35` passed container rootfs + `app/app.jar` Trivy CI gate via `docker export -o` + `trivy rootfs`; Spring Boot `4.x` feasibility documented; `ensurepip` bundled metadata in `python:3.11-slim` and unexecuted remote GitHub Actions CI remain as documented limitations).

---

## 1. Environment & Baseline Audit

- **Docker Engine:** `29.9.3` (`Compose v5.7.1`, WSL2 `desktop-linux`, `overlayfs`, `16` CPUs, `7.60 GiB` daemon RAM).
- **Host:** Windows 11 (`15.7 GB` RAM, `0.75 GB` free at preflight).
- **Pre-existing Docker Resources Preserved:** Container `great_allen` (`hello-world`), networks `bridge`/`host`/`none`, images `hello-world:latest`, `postgres:16-alpine`, `shopivo-backend:sprint35` (`c64e02c8d818`), `shopivo-inference:sprint35` (`2edb6e3300b7`).

---

## 2. Inference Base Image Remediation & Rebuild (`shopivo-inference:sprint36`)

- **Sprint 35 Findings Identified (`trivy rootfs` on `shopivo-inference:sprint35`):**
  - **OS (`debian 13.8`):** `libzstd1` `1.5.7+dfsg-1` — `CVE-2026-124851` (`HIGH`, fixed in `1.5.7+dfsg-1+deb13u1`).
  - **Base Python packaging (`ensurepip` / `_vendor`):** `jaraco.context` `5.3.0` (`CVE-2026-23949`, `HIGH`, fixed `6.1.0`), `wheel` `0.45.1` (`CVE-2026-24049`, `HIGH`, fixed `0.46.2`).
  - **All `requirements-inference.txt` packages:** `0` vulnerabilities.
- **Remediation Applied (`ml/inference/Dockerfile`):**
  - Added `apt-get update && apt-get upgrade -y --no-install-recommends && rm -rf /var/lib/apt/lists/*` (patched `libzstd1` -> `1.5.7+dfsg-1+deb13u1`, `login.defs`, `passwd`).
  - Upgraded `pip` (`26.3`), `setuptools` (`84.2.1`), `wheel` (`0.48.0`), and `jaraco.context` (`6.1.2`).
  - Preserved `USER shopivo`, `HEALTHCHECK`, and `FRAUD_INFERENCE_MODEL_ENABLED=false`.
- **Build & Runtime (`shopivo-inference:sprint36`):**
  - Build: `INFERENCE_S36_BUILD_EXIT=0`, `DURATION_SEC=815.69`, ID `bdc550cd2ff6`, Size `799MB`.
  - Isolated Runtime (`shopivo-s36-inference`, `127.0.0.1:18091:8090`): `GET /health` -> `200 {"status":"UP","service":"shopivo-fraud-ml-inference","version":"1.0.0"}`, `id` -> `uid=100(shopivo)`, stopped and removed cleanly.
- **Trivy Scan Comparison (Sprint 35 -> Sprint 36):**
  - **Debian `13.8` fixed CRITICAL/HIGH OS advisories:** `1 -> 0` (**REMEDIATED**).
  - **All `requirements-inference.txt` packages:** `0 -> 0`.
  - **Remaining base-image `python-pkg` METADATA:** `3` non-runtime `ensurepip` bundled wheel metadata entries (`setuptools 70.3.0 CVE-2025-47273`, `jaraco.context 5.3.0 CVE-2026-23949`, `wheel 0.45.1 CVE-2026-24049`) inside Python's stdlib `ensurepip` bundle (not imported at runtime).
  - **All-severities count (`shopivo-inference:sprint36`):** `LOW: 80, MEDIUM: 86, HIGH: 56` (including unfixed Debian advisories).

---

## 3. Backend Image Security Scan (`shopivo-backend:sprint35`)

- **Troubleshooting:** In Sprint 35, `docker save` / `trivy image` over Windows Docker Desktop named pipe stalled at `241.8 MB`.
- **Resolved Method:** Used `docker create` + `docker export -o s36_be.tar` (`BE_EXPORT_EXIT=0, SIZE_MB=360`) + `tar -xf` + `trivy rootfs` directly on the extracted container filesystem (including `ubuntu 22.04` OS packages and `app/app.jar`).
- **Observed Result (CI Gate with `.trivyignore` `exp:2027-03-01`):**
  - `ubuntu 22.04` (OS packages): **0** fixed CRITICAL/HIGH vulnerabilities.
  - `app/app.jar` (Java fat JAR): **0** fixed CRITICAL/HIGH vulnerabilities (with `.trivyignore` for the 2 unreachable `spring-webmvc 6.2.19` advisories `CVE-2026-47884` & `CVE-2026-47890`).
  - `TRIVY_BE_ROOTFS_GATE_EXIT=0`.
- **Backend Rebuild Decision:** No Dockerfile changes were needed for `backend/Dockerfile` (`shopivo-backend:sprint35` `c64e02c8d818` already has `0` fixed CRITICAL/HIGH OS vulnerabilities).

---

## 4. Spring Boot 4.x Feasibility Analysis (No Upgrade Performed)

- **Current Baseline:** Spring Boot `3.5.16`, Java `21`, Spring Framework `6.2.19`, Spring Security `6.5.x`, Hibernate `6.6.x`, Jackson `2.21.7`, Flyway `11.7.2`, JJWT `0.12.6`.
- **Impact of Spring Boot `4.x`:**
  - Introduces **Spring Framework `7.0`**, **Jakarta EE 11**, **Hibernate `7.x`**, **Spring Security `7.x`**, and **Jackson `3.x`** (`tools.jackson` package migration), plus removal/refactoring of deprecated Boot 3 APIs and test annotations (`@MockBean` -> `@MockitoBean`).
  - Requires auditing all 68 JPA repositories, Security filter chain, Jackson configuration, Actuator endpoints, `jjwt 0.12.6` compatibility, and all 441 backend tests.
- **Assessment:** **Requires significant migration — Not currently advisable** during stabilization. The only driver (`CVE-2026-47884` & `CVE-2026-47890` in `spring-webmvc 6.2.19`) is non-reachable (`0` usages of `XsltView` or SSE fragment rendering) and covered by `.trivyignore` (`exp:2027-03-01`). Schedule Spring Boot `4.x` as a dedicated post-release architecture sprint.

---

## 5. CI Security Preparation

- Reviewed `.github/workflows/ci.yml`: YAML valid (`5` jobs), `permissions: contents: read`, `-DappendOutput=false` on `mvnw dependency:list`, isolated `postgres:16-alpine` service for Layer C, `scan-git-secrets.py` + `gitleaks-action@v2`, `scan-backend-deps.py`, and `trivy-action@0.28.0`.
- Remote GitHub Actions execution remains **NOT VERIFIED** (commits/pushes prohibited).

---

## 6. Regression, Cleanup & Safety

- **Freshly Executed in Sprint 36:** `trivy rootfs` on `shopivo-backend:sprint35` (`EXIT=0`), `trivy rootfs` on `shopivo-inference:sprint36` (`0` OS CRITICAL/HIGH), `trivy fs` CI gate, `scan-backend-deps.py`, `scan-git-secrets.py`, `npm audit`, `pip check`, `pytest ml/inference/tests`, CI YAML validation.
- **Historical Unchanged-Code Baseline (Sprints 33/35):** Backend Maven `441/441`, Frontend build & Layer A `14/14`, Layer C PostgreSQL 16 `6/6`, Python ML `64/64`, Docker runtime/recovery (`shopivo-s35-*`).
- **Cleanup:** Removed all temporary containers (`s36-inf-tmp`, `s36-be-tmp`, `shopivo-s36-inference`, `s36-inf-scan`) and scratch `.tar`/rootfs directories. Pre-existing `great_allen` and images remain untouched.
- **Safety:** Production untouched, `securecommerce` untouched, no destructive DB ops, no live payments/refunds, no commit/push/deploy, ML scoring inactive.
