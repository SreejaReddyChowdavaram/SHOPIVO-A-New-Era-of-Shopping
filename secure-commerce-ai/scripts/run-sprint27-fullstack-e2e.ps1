<#
.SYNOPSIS
  Sprint 27 — Reproducible Real Browser-to-Backend Full-Stack E2E Runner.
  Spins up a 100% isolated disposable PostgreSQL 16 cluster (port 55432, db: shopivo_e2e_test),
  boots Spring Boot ('e2e' profile, port 8085), builds Vite production bundle pointing at :8085/api,
  runs Playwright Layer C (e2e-fullstack), and cleanly tears down all disposable processes/data.
#>
$ErrorActionPreference = 'Stop'

$RepoRoot     = Split-Path -Parent $PSScriptRoot
$BackendDir   = Join-Path $RepoRoot 'backend'
$FrontendDir  = Join-Path $RepoRoot 'frontend'
$PgBin        = 'C:\Users\SREEJA\scoop\apps\postgresql16\current\bin'
$PgData       = Join-Path $env:TEMP 'shopivo_sprint27_pgdata'
$PgLog        = Join-Path $env:TEMP 'shopivo_sprint27_pg.log'
$BackendLog   = Join-Path $env:TEMP 'shopivo_sprint27_backend.log'
$BackendErr   = Join-Path $env:TEMP 'shopivo_sprint27_backend.err.log'
$PgPort       = 55432
$PgDb         = 'shopivo_e2e_test'
$PgUser       = 'shopivo_e2e'
$PgPass       = 'shopivo_e2e_pass'
$BackendPort  = 8085
$BackendProc  = $null
$PgProc       = $null

if (-not (Test-Path (Join-Path $PgBin 'initdb.exe'))) {
    throw "PostgreSQL 16 binaries not found at $PgBin"
}

try {
    Write-Host '=== [1/6] Preparing Disposable PostgreSQL 16 Cluster (127.0.0.1:55432) ==='
    if (Test-Path $PgData) {
        $prevErrPref = $ErrorActionPreference
        $ErrorActionPreference = 'Continue'
        & (Join-Path $PgBin 'pg_ctl.exe') -D $PgData stop -m immediate 2>$null | Out-Null
        if ($PgProc -and -not $PgProc.HasExited) {
            Stop-Process -Id $PgProc.Id -Force -ErrorAction SilentlyContinue
        }
        $ErrorActionPreference = $prevErrPref
        Start-Sleep -Seconds 1
        Remove-Item -Recurse -Force $PgData
    }
    if (Test-Path $PgLog) { Remove-Item -Force $PgLog }

    Start-Process -FilePath (Join-Path $PgBin 'initdb.exe') -ArgumentList @('-D', $PgData, '-U', $PgUser, '--auth=trust', '-E', 'UTF8', '--locale=C') -Wait -NoNewWindow -RedirectStandardOutput (Join-Path $env:TEMP 'shopivo_sprint27_initdb.log') -RedirectStandardError (Join-Path $env:TEMP 'shopivo_sprint27_initdb.err.log')
    if (-not (Test-Path (Join-Path $PgData 'postgresql.conf'))) { throw 'initdb failed' }

    $pgConf = Join-Path $PgData 'postgresql.conf'
    Add-Content -Path $pgConf -Value "`nport = $PgPort`nlisten_addresses = '127.0.0.1'`n"

    $PgProc = Start-Process -FilePath (Join-Path $PgBin 'postgres.exe') -ArgumentList @('-D', $PgData) -RedirectStandardOutput $PgLog -RedirectStandardError (Join-Path $env:TEMP 'shopivo_sprint27_pg.err.log') -PassThru -NoNewWindow
    $pgReady = $false
    for ($i = 0; $i -lt 30; $i++) {
        & (Join-Path $PgBin 'pg_isready.exe') -h 127.0.0.1 -p $PgPort -U $PgUser 2>&1 | Out-Null
        if ($LASTEXITCODE -eq 0) { $pgReady = $true; break }
        Start-Sleep -Seconds 1
    }
    if (-not $pgReady) { throw "Disposable PostgreSQL failed to accept connections. Check $PgLog" }

    & (Join-Path $PgBin 'psql.exe') -h 127.0.0.1 -p $PgPort -U $PgUser -d postgres -c "ALTER USER $PgUser WITH PASSWORD '$PgPass';" | Out-Null
    & (Join-Path $PgBin 'psql.exe') -h 127.0.0.1 -p $PgPort -U $PgUser -d postgres -c "CREATE DATABASE $PgDb OWNER $PgUser;" | Out-Null
    $dbCheck = & (Join-Path $PgBin 'psql.exe') -h 127.0.0.1 -p $PgPort -U $PgUser -d $PgDb -t -A -c "SELECT current_database() || ':' || inet_server_port();"
    if ($dbCheck.Trim() -ne "${PgDb}:${PgPort}") {
        throw "Isolation verification failed: got '$dbCheck'"
    }
    Write-Host "Verified isolated PostgreSQL: $dbCheck"

    Write-Host '=== [2/6] Packaging Spring Boot Backend ==='
    Push-Location $BackendDir
    $MvnCmd = if (Test-Path (Join-Path $BackendDir 'mvnw.cmd')) { Join-Path $BackendDir 'mvnw.cmd' } else { 'mvn' }
    & $MvnCmd -q -DskipTests package
    if ($LASTEXITCODE -ne 0) { throw 'Backend maven package failed' }
    $jar = Get-ChildItem (Join-Path $BackendDir 'target\*.jar') | Where-Object { $_.Name -notlike '*.original' } | Select-Object -First 1
    if (-not $jar) { throw 'Packaged backend JAR not found' }
    Pop-Location

    Write-Host "=== [3/6] Starting Real Spring Boot Backend (profile=e2e, port=$BackendPort) ==="
    $env:SPRING_PROFILES_ACTIVE = 'e2e'
    $env:E2E_DB_URL             = "jdbc:postgresql://127.0.0.1:${PgPort}/${PgDb}"
    $env:E2E_DB_USERNAME        = $PgUser
    $env:E2E_DB_PASSWORD        = $PgPass
    $env:E2E_BACKEND_PORT       = "$BackendPort"
    $env:APP_CORS_ALLOWED_ORIGINS = 'http://127.0.0.1:5173,http://localhost:5173'

    $BackendProc = Start-Process -FilePath 'java' -ArgumentList @('-jar', "target\$($jar.Name)") -WorkingDirectory $BackendDir -RedirectStandardOutput $BackendLog -RedirectStandardError $BackendErr -PassThru -NoNewWindow

    $healthy = $false
    for ($i = 0; $i -lt 60; $i++) {
        if ($BackendProc.HasExited) {
            Get-Content $BackendLog -Tail 40 -ErrorAction SilentlyContinue
            Get-Content $BackendErr -Tail 40 -ErrorAction SilentlyContinue
            throw "Backend exited prematurely with code $($BackendProc.ExitCode)"
        }
        try {
            $resp = Invoke-RestMethod -Uri "http://127.0.0.1:${BackendPort}/api/actuator/health" -TimeoutSec 2
            if ($resp.status -eq 'UP') {
                $healthy = $true
                break
            }
        } catch {
            Start-Sleep -Seconds 1
        }
    }
    if (-not $healthy) { throw "Backend failed to become healthy within 60s. Check $BackendLog" }
    Write-Host 'Backend UP and Flyway migrations applied to isolated PostgreSQL.'

    Write-Host '=== [4/6] Seeding Synthetic E2E Admin in Disposable PostgreSQL ==='
    $seedSql = @"
CREATE EXTENSION IF NOT EXISTS pgcrypto;
INSERT INTO users (email, password_hash, first_name, last_name, role, enabled, created_at, updated_at)
VALUES ('s27_admin@shopivo.test', crypt('Admin@E2E2026!', gen_salt('bf', 10)), 'Sprint27', 'Admin', 'ADMIN', TRUE, NOW(), NOW())
ON CONFLICT (email) DO NOTHING;
"@
    & (Join-Path $PgBin 'psql.exe') -h 127.0.0.1 -p $PgPort -U $PgUser -d $PgDb -c $seedSql | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Failed to seed synthetic E2E admin' }

    Write-Host '=== [5/6] Building React Production Bundle for Isolated Backend ==='
    Push-Location $FrontendDir
    $env:VITE_API_URL = "http://127.0.0.1:${BackendPort}/api"
    $env:PLAYWRIGHT_BASE_URL = 'http://127.0.0.1:5173'
    $prevErrPref = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    & npm run build
    $buildExit = $LASTEXITCODE
    $ErrorActionPreference = $prevErrPref
    if ($buildExit -ne 0) { throw 'Frontend production build failed' }

    Write-Host '=== [6/6] Running Playwright Layer C (Real Browser -> Real Backend -> Isolated PostgreSQL) ==='
    & npm run test:e2e:fullstack
    $pwExit = $LASTEXITCODE
    Pop-Location
    if ($pwExit -ne 0) { throw "Playwright full-stack suite failed with exit code $pwExit" }
}
finally {
    Write-Host '=== Cleanup: Stopping Backend & Destroying Disposable PostgreSQL ==='
    if ($BackendProc -and -not $BackendProc.HasExited) {
        Stop-Process -Id $BackendProc.Id -Force -ErrorAction SilentlyContinue
        Start-Sleep -Seconds 1
    }
    if (Test-Path $PgData) {
        $prevErrPref = $ErrorActionPreference
        $ErrorActionPreference = 'Continue'
        & (Join-Path $PgBin 'pg_ctl.exe') -D $PgData stop -m immediate 2>$null | Out-Null
        if ($PgProc -and -not $PgProc.HasExited) {
            Stop-Process -Id $PgProc.Id -Force -ErrorAction SilentlyContinue
        }
        $ErrorActionPreference = $prevErrPref
        Start-Sleep -Seconds 1
        Remove-Item -Recurse -Force $PgData -ErrorAction SilentlyContinue
    }
}
