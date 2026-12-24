<#
.SYNOPSIS
  Sprint 29 — Controlled Performance, Load Testing & PostgreSQL Diagnostic Runner.
  Spins up isolated disposable PostgreSQL 16 (127.0.0.1:55432/shopivo_e2e_test),
  starts Spring Boot ('e2e' profile, 127.0.0.1:8085), runs progressive load & contention tests,
  captures PostgreSQL pg_stat & EXPLAIN ANALYZE + JVM memory, and tears down cleanly.
#>
$ErrorActionPreference = 'Stop'

$RepoRoot    = Split-Path -Parent $PSScriptRoot
$BackendDir  = Join-Path $RepoRoot 'backend'
$PgBin       = 'C:\Users\SREEJA\scoop\apps\postgresql16\current\bin'
$PgData      = Join-Path $env:TEMP 'shopivo_sprint29_pgdata'
$PgLog       = Join-Path $env:TEMP 'shopivo_sprint29_pg.log'
$BackendLog  = Join-Path $env:TEMP 'shopivo_sprint29_backend.log'
$BackendErr  = Join-Path $env:TEMP 'shopivo_sprint29_backend.err.log'
$PgPort      = 55432
$PgDb        = 'shopivo_e2e_test'
$PgUser      = 'shopivo_e2e'
$PgPass      = 'shopivo_e2e_pass'
$BackendPort = 8085
$BackendProc = $null
$PgProc      = $null

try {
    Write-Host '=== [1/5] Starting Disposable PostgreSQL 16 (127.0.0.1:55432) ==='
    if (Test-Path $PgData) {
        $prev = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
        & (Join-Path $PgBin 'pg_ctl.exe') -D $PgData stop -m immediate 2>$null | Out-Null
        $ErrorActionPreference = $prev
        Start-Sleep -Seconds 1
        Remove-Item -Recurse -Force $PgData
    }
    Start-Process -FilePath (Join-Path $PgBin 'initdb.exe') -ArgumentList @('-D', $PgData, '-U', $PgUser, '--auth=trust', '-E', 'UTF8', '--locale=C') -Wait -NoNewWindow -RedirectStandardOutput (Join-Path $env:TEMP 's29_initdb.log') -RedirectStandardError (Join-Path $env:TEMP 's29_initdb.err.log')
    Add-Content -Path (Join-Path $PgData 'postgresql.conf') -Value "`nport = $PgPort`nlisten_addresses = '127.0.0.1'`n"

    $PgProc = Start-Process -FilePath (Join-Path $PgBin 'postgres.exe') -ArgumentList @('-D', $PgData) -RedirectStandardOutput $PgLog -RedirectStandardError (Join-Path $env:TEMP 's29_pg.err.log') -PassThru -NoNewWindow
    for ($i = 0; $i -lt 30; $i++) {
        & (Join-Path $PgBin 'pg_isready.exe') -h 127.0.0.1 -p $PgPort -U $PgUser 2>&1 | Out-Null
        if ($LASTEXITCODE -eq 0) { break }
        Start-Sleep -Seconds 1
    }
    & (Join-Path $PgBin 'psql.exe') -h 127.0.0.1 -p $PgPort -U $PgUser -d postgres -c "ALTER USER $PgUser WITH PASSWORD '$PgPass';" | Out-Null
    & (Join-Path $PgBin 'psql.exe') -h 127.0.0.1 -p $PgPort -U $PgUser -d postgres -c "CREATE DATABASE $PgDb OWNER $PgUser;" | Out-Null

    Write-Host '=== [2/5] Packaging & Starting Spring Boot Backend (profile=e2e, port=8085) ==='
    Push-Location $BackendDir
    & .\mvnw.cmd -q -DskipTests package
    if ($LASTEXITCODE -ne 0) { throw 'Backend package failed' }
    Pop-Location
    $jar = Get-ChildItem (Join-Path $BackendDir 'target\*.jar') | Where-Object { $_.Name -notlike '*.original' } | Select-Object -First 1

    $env:SPRING_PROFILES_ACTIVE = 'e2e'
    $env:E2E_DB_URL             = "jdbc:postgresql://127.0.0.1:${PgPort}/${PgDb}"
    $env:E2E_DB_USERNAME        = $PgUser
    $env:E2E_DB_PASSWORD        = $PgPass
    $env:E2E_BACKEND_PORT       = "$BackendPort"
    $env:SPRINT29_API_URL       = "http://127.0.0.1:${BackendPort}/api"

    $BackendProc = Start-Process -FilePath 'java' -ArgumentList @('-jar', "target\$($jar.Name)") -WorkingDirectory $BackendDir -RedirectStandardOutput $BackendLog -RedirectStandardError $BackendErr -PassThru -NoNewWindow
    $healthy = $false
    for ($i = 0; $i -lt 60; $i++) {
        if ($BackendProc.HasExited) { throw "Backend exited with code $($BackendProc.ExitCode)" }
        try {
            $resp = Invoke-RestMethod -Uri "http://127.0.0.1:${BackendPort}/api/actuator/health" -TimeoutSec 2
            if ($resp.status -eq 'UP') { $healthy = $true; break }
        } catch { Start-Sleep -Seconds 1 }
    }
    if (-not $healthy) { throw 'Backend failed health check' }

    Write-Host '=== [3/5] Running Progressive API Load & Contention Tests ==='
    & python (Join-Path $PSScriptRoot 'run-sprint29-load-test.py')
    if ($LASTEXITCODE -ne 0) { throw 'Load test script failed' }

    Write-Host '=== [4/5] PostgreSQL Diagnostics & JVM Memory ==='
    $pgDiag = @"
SELECT datname, numbackends, xact_commit, xact_rollback, blks_read, blks_hit FROM pg_stat_database WHERE datname = '$PgDb';
SELECT relname, seq_scan, idx_scan, n_live_tup FROM pg_stat_user_tables WHERE relname IN ('products','cart_items','orders','order_items','users') ORDER BY relname;
EXPLAIN ANALYZE SELECT p.id, p.name, p.price FROM products p WHERE p.status = 'APPROVED' ORDER BY p.created_at DESC LIMIT 16;
"@
    & (Join-Path $PgBin 'psql.exe') -h 127.0.0.1 -p $PgPort -U $PgUser -d $PgDb -c $pgDiag

    $procInfo = Get-Process -Id $BackendProc.Id
    Write-Host ("JVM WorkingSetMB={0:N2}, PrivateMemoryMB={1:N2}, CPU_s={2:N2}" -f ($procInfo.WorkingSet64 / 1MB), ($procInfo.PrivateMemorySize64 / 1MB), $procInfo.CPU)
}
finally {
    Write-Host '=== [5/5] Cleanup ==='
    if ($BackendProc -and -not $BackendProc.HasExited) {
        Stop-Process -Id $BackendProc.Id -Force -ErrorAction SilentlyContinue
        Start-Sleep -Seconds 1
    }
    if (Test-Path $PgData) {
        $prev = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
        & (Join-Path $PgBin 'pg_ctl.exe') -D $PgData stop -m immediate 2>$null | Out-Null
        if ($PgProc -and -not $PgProc.HasExited) { Stop-Process -Id $PgProc.Id -Force -ErrorAction SilentlyContinue }
        $ErrorActionPreference = $prev
        Start-Sleep -Seconds 1
        Remove-Item -Recurse -Force $PgData -ErrorAction SilentlyContinue
    }
}
