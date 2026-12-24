<#
.SYNOPSIS
  SHOPIVO Sprint 23 — Isolated PostgreSQL Backup & Restore Verification Script.
.DESCRIPTION
  Safely validates a PostgreSQL custom-format dump (.dump) and restores ONLY into
  an isolated verification database. Strictly refuses to target 'securecommerce',
  'postgres', or any production database.
#>
param(
    [Parameter(Mandatory=$true)][string]$DumpFilePath,
    [Parameter(Mandatory=$false)][string]$ExpectedSha256 = "",
    [Parameter(Mandatory=$false)][string]$TargetHost = "localhost",
    [Parameter(Mandatory=$false)][int]$TargetPort = 5432,
    [Parameter(Mandatory=$false)][string]$TargetUser = "postgres",
    [Parameter(Mandatory=$false)][string]$TargetDb = "shopivo_isolated_restore_test",
    [switch]$CleanupIsolatedTestDb
)

$ErrorActionPreference = "Stop"

# Mandatory isolation guard — never touch live/application DBs
$ForbiddenDbs = @("securecommerce", "postgres", "prod", "production", "template0", "template1")
if ($ForbiddenDbs -contains $TargetDb.ToLower()) {
    throw "SAFETY BLOCK: Refusing to restore into protected/production database '$TargetDb'."
}

if (-not (Test-Path $DumpFilePath)) {
    throw "Backup artifact not found: $DumpFilePath"
}

$fileInfo = Get-Item $DumpFilePath
$observedHash = (Get-FileHash -Path $DumpFilePath -Algorithm SHA256).Hash.ToLower()
Write-Output "Backup Artifact: $($fileInfo.Name) | Size: $($fileInfo.Length) bytes | SHA256: $observedHash"

if ($ExpectedSha256 -ne "" -and $observedHash -ne $ExpectedSha256.ToLower()) {
    throw "INTEGRITY FAILURE: Expected SHA256 '$ExpectedSha256' does not match observed '$observedHash'."
}

# Read-only format inspection via pg_restore --list
pg_restore --list $DumpFilePath | Out-Null
Write-Output "pg_restore format check: PASSED"

# Isolated restore into $TargetDb (never securecommerce)
psql -h $TargetHost -p $TargetPort -U $TargetUser -d postgres -c "CREATE DATABASE $TargetDb;"
try {
    pg_restore -h $TargetHost -p $TargetPort -U $TargetUser -d $TargetDb --no-owner --no-privileges $DumpFilePath
    $tableCount = psql -h $TargetHost -p $TargetPort -U $TargetUser -d $TargetDb -t -A -c "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = 'public';"
    Write-Output "Isolated restore complete into '$TargetDb'. Public table count: $tableCount"
} finally {
    if ($CleanupIsolatedTestDb) {
        psql -h $TargetHost -p $TargetPort -U $TargetUser -d postgres -c "DROP DATABASE IF EXISTS $TargetDb;"
        Write-Output "Cleaned up isolated test database '$TargetDb'."
    }
}
