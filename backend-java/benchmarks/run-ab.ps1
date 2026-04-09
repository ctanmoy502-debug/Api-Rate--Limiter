param(
  [string]$BaseUrl = "http://localhost:5001",
  [string]$Endpoint = "/api/data",
  [int]$Requests = 10000,
  [int]$Concurrency = 200,
  [string]$JwtToken = "",
  [string]$ApiKey = "",
  [string]$Tag = "ab"
)

if ([string]::IsNullOrWhiteSpace($JwtToken) -and [string]::IsNullOrWhiteSpace($ApiKey)) {
  throw "Provide -JwtToken or -ApiKey."
}

$resultsDir = Join-Path $PSScriptRoot "results"
New-Item -ItemType Directory -Force -Path $resultsDir | Out-Null

$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
$outFile = Join-Path $resultsDir "$Tag-$timestamp-ab.txt"
$targetUrl = "$BaseUrl$Endpoint"

$headerArgs = @()
if (-not [string]::IsNullOrWhiteSpace($JwtToken)) {
  $headerArgs += @("-H", "Authorization: Bearer $JwtToken")
}
if (-not [string]::IsNullOrWhiteSpace($ApiKey)) {
  $headerArgs += @("-H", "x-api-key: $ApiKey")
}

Write-Host "Running ApacheBench..."
Write-Host "Target: $targetUrl"
Write-Host "Requests: $Requests | Concurrency: $Concurrency"

ab -n $Requests -c $Concurrency @headerArgs $targetUrl | Tee-Object -FilePath $outFile

Write-Host ""
Write-Host "Saved: $outFile"
