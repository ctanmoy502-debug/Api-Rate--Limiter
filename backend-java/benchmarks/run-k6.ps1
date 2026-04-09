param(
  [string]$BaseUrl = "http://localhost:5001",
  [string]$Endpoint = "/api/data",
  [string]$Profile = "standard",
  [string]$JwtToken = "",
  [string]$ApiKey = "",
  [int]$Rate = 0,
  [string]$Duration = "",
  [int]$PreAllocatedVUs = 0,
  [int]$MaxVUs = 0,
  [int]$P95ThresholdMs = 0,
  [int]$P99ThresholdMs = 0,
  [string]$Tag = ""
)

function Is-PlaceholderToken([string]$Value) {
  if ([string]::IsNullOrWhiteSpace($Value)) {
    return $false
  }
  $normalized = $Value.Trim().ToUpperInvariant()
  return $normalized -in @(
    "<YOUR_JWT>",
    "YOUR_REAL_JWT",
    "REAL_JWT_TOKEN_HERE",
    "PASTE_REAL_JWT_HERE"
  )
}

if ([string]::IsNullOrWhiteSpace($JwtToken) -and [string]::IsNullOrWhiteSpace($ApiKey)) {
  throw "Provide -JwtToken or -ApiKey."
}

if (Is-PlaceholderToken $JwtToken) {
  throw "You passed a placeholder JWT. Use a real token from /auth/login (or provide -ApiKey)."
}

if (-not (Test-Path $PSScriptRoot)) {
  throw "Script root is not accessible: $PSScriptRoot"
}

$k6Command = Get-Command k6 -ErrorAction SilentlyContinue
if ($null -eq $k6Command) {
  $fallbackCandidates = @(
    "C:\Program Files\k6\k6.exe",
    "C:\Program Files (x86)\k6\k6.exe"
  )
  $fallback = $fallbackCandidates | Where-Object { Test-Path $_ } | Select-Object -First 1
  if (-not [string]::IsNullOrWhiteSpace($fallback)) {
    $k6Command = [PSCustomObject]@{ Source = $fallback }
  } else {
    throw "k6 is not installed or not on PATH. Install with: winget install -e --id GrafanaLabs.k6 --source winget"
  }
}

$resultsDir = Join-Path $PSScriptRoot "results"
New-Item -ItemType Directory -Force -Path $resultsDir | Out-Null

$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
if ([string]::IsNullOrWhiteSpace($Tag)) {
  $Tag = $Profile
}

$summaryFile = Join-Path $resultsDir "$Tag-$timestamp-summary-export.json"
$stdoutFile = Join-Path $resultsDir "$Tag-$timestamp-stdout.txt"
$scriptFile = Join-Path $PSScriptRoot "k6/token-bucket-benchmark.js"
if (-not (Test-Path $scriptFile)) {
  throw "k6 script not found: $scriptFile"
}

$env:BASE_URL = $BaseUrl
$env:ENDPOINT = $Endpoint
$env:PROFILE = $Profile
$env:JWT_TOKEN = $JwtToken
$env:API_KEY = $ApiKey

if ($Rate -gt 0) { $env:RATE = "$Rate" } else { Remove-Item Env:RATE -ErrorAction SilentlyContinue }
if (-not [string]::IsNullOrWhiteSpace($Duration)) { $env:DURATION = $Duration } else { Remove-Item Env:DURATION -ErrorAction SilentlyContinue }
if ($PreAllocatedVUs -gt 0) { $env:PREALLOCATED_VUS = "$PreAllocatedVUs" } else { Remove-Item Env:PREALLOCATED_VUS -ErrorAction SilentlyContinue }
if ($MaxVUs -gt 0) { $env:MAX_VUS = "$MaxVUs" } else { Remove-Item Env:MAX_VUS -ErrorAction SilentlyContinue }
if ($P95ThresholdMs -gt 0) { $env:P95_THRESHOLD_MS = "$P95ThresholdMs" } else { Remove-Item Env:P95_THRESHOLD_MS -ErrorAction SilentlyContinue }
if ($P99ThresholdMs -gt 0) { $env:P99_THRESHOLD_MS = "$P99ThresholdMs" } else { Remove-Item Env:P99_THRESHOLD_MS -ErrorAction SilentlyContinue }

Write-Host "Running k6 benchmark..."
Write-Host "Profile: $Profile"
Write-Host "Base URL: $BaseUrl"
Write-Host "Endpoint: $Endpoint"
Write-Host "Summary export: $summaryFile"

& $k6Command.Source run --summary-export $summaryFile $scriptFile 2>&1 | Tee-Object -FilePath $stdoutFile
if ($LASTEXITCODE -ne 0) {
  throw "k6 execution failed with exit code $LASTEXITCODE. See: $stdoutFile"
}

Write-Host ""
Write-Host "Saved:"
Write-Host " - $summaryFile"
Write-Host " - $stdoutFile"
Write-Host " - $(Join-Path $resultsDir 'latest-k6-summary.json')"
