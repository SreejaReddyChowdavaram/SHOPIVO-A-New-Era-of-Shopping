<#
.SYNOPSIS
  Sprint 31 — Local Build Artifact SHA-256 Integrity Manifest Generator.
  Does NOT publish, upload, or deploy any artifacts.
#>
$ErrorActionPreference = 'Stop'

$RepoRoot    = Split-Path -Parent $PSScriptRoot
$BackendDir  = Join-Path $RepoRoot 'backend'
$FrontendDir = Join-Path $RepoRoot 'frontend'
$OutFile     = Join-Path $RepoRoot 'build-integrity-manifest.json'

$artifacts = @()

$jar = Get-ChildItem (Join-Path $BackendDir 'target\*.jar') -ErrorAction SilentlyContinue | Where-Object { $_.Name -notlike '*.original' } | Select-Object -First 1
if ($jar) {
    $hash = (Get-FileHash -Path $jar.FullName -Algorithm SHA256).Hash
    $artifacts += [ordered]@{
        component = 'backend-jar'
        file      = $jar.Name
        bytes     = $jar.Length
        sha256    = $hash
    }
}

$indexHtml = Join-Path $FrontendDir 'dist\index.html'
if (Test-Path $indexHtml) {
    $hash = (Get-FileHash -Path $indexHtml -Algorithm SHA256).Hash
    $artifacts += [ordered]@{
        component = 'frontend-entry-html'
        file      = 'dist/index.html'
        bytes     = (Get-Item $indexHtml).Length
        sha256    = $hash
    }
}

$mainJs = Get-ChildItem (Join-Path $FrontendDir 'dist\assets\index-*.js') -ErrorAction SilentlyContinue | Select-Object -First 1
if ($mainJs) {
    $hash = (Get-FileHash -Path $mainJs.FullName -Algorithm SHA256).Hash
    $artifacts += [ordered]@{
        component = 'frontend-main-js'
        file      = "dist/assets/$($mainJs.Name)"
        bytes     = $mainJs.Length
        sha256    = $hash
    }
}

$manifest = [ordered]@{
    generatedAtUtc = (Get-Date).ToUniversalTime().ToString('o')
    publishStatus  = 'LOCAL_ONLY_NOT_PUBLISHED'
    artifacts      = $artifacts
}

$manifest | ConvertTo-Json -Depth 4 | Set-Content -Path $OutFile -Encoding UTF8
Write-Host "Generated local SHA-256 manifest at $OutFile ($($artifacts.Count) artifacts)"
Get-Content $OutFile
