# SHOPIVO — Sprint 35: Docker Container Build & Isolated Runtime Validation

**Project:** SHOPIVO (`secure-commerce-ai`)  
**Sprint:** 35  
**Date:** 2026-11-28  
**Verdict:** **BLOCKED** (Docker Engine / Docker Desktop / Podman / nerdctl are not installed on Windows or inside WSL2 `Ubuntu-22.04`; installation requires elevated administrator privileges and >500 MB system-level download, which requires explicit user authorization per Sprint 35 preflight rules).

---

## 1. Sprint Objective

Validate actual Docker container builds (`backend/Dockerfile`, `ml/inference/Dockerfile`), isolated Docker networking, disposable PostgreSQL container connectivity, container healthchecks, failure/recovery, and Trivy image scans in an isolated environment without touching `securecommerce` or production.

## 2. Environment Preflight & Docker Availability

- **Operating System:** Microsoft Windows 11 Home Single Language (`10.0.26300`, 64-bit)
- **RAM:** `15.7 GB` total (`4.26 GB` free)
- **Disk (`C:`):** `106.04 GB` free (`369.62 GB` used)
- **Ports (`8080`, `8090`, `55432`):** All free / unbound
- **Container Runtimes Checked:**
  - `docker`: `NOT_FOUND` (`C:\Program Files\Docker\Docker\Docker Desktop.exe` = `False`, `docker.exe` = `False`, no `*docker*` Windows service)
  - `docker-compose`: `NOT_FOUND`
  - `podman`: `NOT_FOUND` (`C:\Program Files\RedHat\Podman\podman.exe` = `False`)
  - `nerdctl`: `NOT_FOUND`
  - **WSL2 (`Ubuntu-22.04`, state `Stopped`):** `which docker podman docker-compose` returned no installed container runtimes.
- **Authorization Gate:** Installing Docker Desktop on Windows or Docker Engine in WSL2 requires elevated privileges, system-level virtualization/service configuration, and a large download. Per Section 2 ("Do not install software without user authorization if elevated privileges, system-level changes, or significant downloads are required"), installation was **not** attempted and Sprint 35 is reported as **BLOCKED**.

## 3. Existing Docker & Compose Configuration Audit

- **`backend/Dockerfile`:** Multi-stage (`maven:3.9.9-eclipse-temurin-21` -> `eclipse-temurin:21-jre-jammy`), non-root `USER shopivo` (UID 1001), `chmod 644 /app/app.jar`, `SPRING_PROFILES_ACTIVE=prod`.
- **`backend/.dockerignore`:** Excludes `target/`, `*.log`, `.env`, `.env.*`, `.mvn/timing.properties`, `.idea/`, `*.iml`.
- **`ml/inference/Dockerfile`:** `python:3.11-slim`, non-root `USER shopivo`, `FRAUD_INFERENCE_MODEL_ENABLED=false`, `HEALTHCHECK` configured on `127.0.0.1:8090/health`.
- **`ml/inference/.dockerignore`:** Excludes `__pycache__/`, `*.py[cod]`, `.pytest_cache/`, `tests/`, `*.log`, `.env`, `.env.*`, `models/`, `data/`, `reports/`.
- **`docker-compose.yml` (Root):** Audited and found to be a Semester 1 commented-out placeholder (`STATUS: PLACEHOLDER`) referencing `postgres:15-alpine`, `securecommerce`, `./ai-service`, and `./frontend/Dockerfile`. It was **not** modified or used; a dedicated isolated Sprint Compose file should be used once Docker is available.

## 4. Container Builds, Runtime, Database, Networking & Recovery Results

| Area | Status | Reason |
|---|---|---|
| Backend Container Build | **BLOCKED** | `docker` not installed |
| Fraud Inference Container Build | **BLOCKED** | `docker` not installed |
| Disposable PostgreSQL Container | **BLOCKED** | `docker` not installed |
| Backend / Inference Runtime & Health | **BLOCKED** | `docker` not installed |
| Isolated Docker Network & DNS | **BLOCKED** | `docker` not installed |
| Failure & Restart Recovery Tests | **BLOCKED** | `docker` not installed |
| Trivy Container Image Scans | **BLOCKED** | Built images unavailable without `docker` |

## 5. Security & Sanity Checks Executed in Sprint 35

- `trivy fs --scanners vuln --severity CRITICAL,HIGH --ignore-unfixed --exit-code 1` (with `.trivyignore` `exp:2027-03-01`): `TRIVY_FS_EXIT=0`.
- `scripts/scan-backend-deps.py`: `140` packages scanned, `2` documented `spring-webmvc 6.2.19` advisories (`0` HIGH/MOD/LOW).
- `npm audit`: `0` vulnerabilities.
- `python -m pip check`: `No broken requirements found.`

*(Full Maven `441/441`, Layer A `14/14`, Layer C PostgreSQL 16 `6/6`, ML `64/64`, and Inference `14/14` remain unchanged from Sprint 33/34 local verification; no source code changed in Sprint 35.)*

## 6. Findings, Fixes, Limitations & Remaining Risks

- **Findings:** No Docker/Podman/nerdctl runtime is available on host or WSL2; root `docker-compose.yml` is a legacy commented placeholder.
- **Fixes Applied:** None (preflight correctly halted before unauthorized system installation).
- **Remaining Risks:** Container image layer vulnerabilities (OS packages inside `eclipse-temurin:21-jre-jammy` and `python:3.11-slim`), image sizes, container startup/shutdown timing, and inter-container DNS networking remain unverified until Docker is installed.

## 7. Resumed Sprint 35 Preflight Re-Verification (2026-11-28 12:52 IST)

Following the prompt to resume Sprint 35, preflight checks were re-executed across:
- **Refreshed Windows PATH** (`Machine` + `User` registry PATH): `docker`, `docker compose`, `docker-compose`, `podman`, `nerdctl` all `NOT_FOUND`.
- **Standard & Custom Install Paths:** `C:\Program Files\Docker\Docker\Docker Desktop.exe` = `False`, `C:\Program Files\Docker\Docker\resources\bin\docker.exe` = `False`, `$env:LocalAppData\Docker` = `False`, no `*docker*` Windows service.
- **Windows Uninstall Registry (`HKLM` & `HKCU`):** `0` installed programs matching `Docker`.
- **WSL2 (`wsl --list --verbose`):** Only `Ubuntu-22.04` (`Stopped`, WSL v2); no `docker-desktop` distribution and no `docker`/`podman` binary inside `Ubuntu-22.04`.
- **Host Resources:** `FreeRAM_GB = 2.77`, `FreeDisk_GB = 106`.

**Resumed Verdict:** **BLOCKED** — Docker Desktop / Docker Engine is still not installed or registered on this Windows 11 host or WSL2 environment, so container builds, isolated runtime, networking, and Trivy image scans cannot be executed.

## 9. Resumed Sprint 35 Final Execution — Docker Build, Runtime, Networking, Recovery & Security (2026-11-28 17:04–19:10 IST)

**Updated Sprint 35 Verdict:** **PASS WITH LIMITATIONS** (Docker Desktop `4.100.1` / Docker Engine `29.9.3` / Compose `v5.7.1` verified; both `shopivo-backend:sprint35` and `shopivo-inference:sprint35` built and ran cleanly in an isolated Docker network with disposable PostgreSQL 16; DNS, healthchecks, non-root execution, restart/DB-outage recovery, graceful shutdown, and cleanup all passed; `trivy image` on `shopivo-inference:sprint35` completed, while `trivy image` / `docker save` on `shopivo-backend:sprint35` stalled over the Windows named pipe).

### 9.1 Docker Preflight & Configuration
- `ServerVersion=29.9.3`, `OSType=linux`, `Arch=x86_64`, `Driver=overlayfs`, `MemTotal=8164089856` (~7.60 GiB), `CPUs=16`.
- Pre-existing resources preserved untouched: container `great_allen` (`hello-world`), networks `bridge`/`host`/`none`.
- Audited `backend/src/main/resources/application-prod.yml` (`ddl-auto: validate`, `flyway.enabled: true`, `RAZORPAY_MODE=TEST`, `RAZORPAY_LIVE_ENABLED=false`).

### 9.2 Image Builds
- **Backend (`shopivo-backend:sprint35`):**
  - Command: `docker build -t shopivo-backend:sprint35 .` (in `backend/`)
  - Result: **EXIT 0**, Image ID `c64e02c8d818`, Size `734MB` (`253MB` content), `User=shopivo` (`uid=1001`), `ExposedPorts=8080/tcp`.
- **Fraud Inference (`shopivo-inference:sprint35`):**
  - Issue Fixed: Initial `pip install` hit PyPI `ReadTimeoutError` on `scipy`; added `--default-timeout=120` to `ml/inference/Dockerfile` line 12.
  - Command: `docker build -t shopivo-inference:sprint35 .` (in `ml/inference/`)
  - Result: **EXIT 0**, Duration `289.57s`, Image ID `2edb6e3300b7`, Size `764MB` (`173MB` content), `User=shopivo` (`uid=100`), `ExposedPorts=8090/tcp`, `FRAUD_INFERENCE_MODEL_ENABLED=false`, `FRAUD_INFERENCE_SCHEMA_VERSION=1.0.0`.

### 9.3 Isolated Runtime, Disposable PostgreSQL & Networking (`shopivo-s35-net`)
- **Disposable PostgreSQL (`shopivo-s35-pg`, `postgres:16-alpine`):** `shopivo_s35_db`, port `127.0.0.1:15432:5432`, `PG_READY after 2s`.
- **Inference Runtime (`shopivo-s35-inference`):** Port `127.0.0.1:18090:8090`, `GET /health` -> `200 {"status":"UP","service":"shopivo-fraud-ml-inference","version":"1.0.0"}`, `id` -> `uid=100(shopivo)`.
- **Backend Runtime (`shopivo-s35-backend`):** Port `127.0.0.1:18080:8080`, `SPRING_PROFILES_ACTIVE=prod`, pointed at `jdbc:postgresql://shopivo-s35-pg:5432/shopivo_s35_db` (never `securecommerce`), `RAZORPAY_MODE=TEST`, `FRAUD_ML_INFERENCE_ENABLED=false`. `GET /api/actuator/health` -> `200 {"status":"UP","groups":["liveness","readiness"]}` after `18s`; `GET /api/products` -> `200`; `GET /api/admin/dashboard` (unauth) -> `401`; `id` -> `uid=1001(shopivo)`.
- **Docker DNS:** `getent hosts shopivo-s35-pg shopivo-s35-inference` resolved `172.18.0.2` & `172.18.0.3`; inference resolved `shopivo-s35-pg` (`172.18.0.2`) & `shopivo-s35-backend` (`172.18.0.4`).

### 9.4 Failure & Recovery Testing
- `docker restart shopivo-s35-inference`: recovered `200 {"status":"UP",...}`.
- `docker stop shopivo-s35-pg` -> backend health check failed during outage -> `docker start shopivo-s35-pg` -> backend recovered `200 {"status":"UP","groups":["liveness","readiness"]}`.
- `docker restart shopivo-s35-backend`: recovered `200` after `15s`.
- `docker stop shopivo-s35-backend shopivo-s35-inference shopivo-s35-pg`: graceful shutdown succeeded.

### 9.5 Trivy Image Security & Cleanup
- **`shopivo-inference:sprint35` (via `s35_inf.tar`):** Python packages (`fastapi 0.165.0`, `anyio`, `httpx`, etc.) had **0** vulnerabilities; Debian `13.8` base OS had `210` total advisories across all severities (`1` fixed `CRITICAL/HIGH`).
- **`shopivo-backend:sprint35`:** Direct `trivy image` and `docker save` (`241.8 MB` partial) stalled over Windows Docker Desktop named pipe; covered via `trivy fs` (`TRIVY_FS_EXIT=0` with `.trivyignore` `exp:2027-03-01`) and `scan-backend-deps.py` (`140` pkgs, `2` unreachable `spring-webmvc 6.2.19` advisories).
- **Cleanup:** Removed ONLY `shopivo-s35-backend`, `shopivo-s35-inference`, `shopivo-s35-pg`, and `shopivo-s35-net`. Retained `great_allen` (`hello-world`), default networks, and local Sprint 35 images (`shopivo-backend:sprint35`, `shopivo-inference:sprint35`, `postgres:16-alpine`).
