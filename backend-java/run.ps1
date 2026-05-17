# API Rate Limiter - Run Script
# This script starts the Spring Boot application on port 5001

Write-Host "================================" -ForegroundColor Green
Write-Host "API Rate Limiter - Spring Boot" -ForegroundColor Green
Write-Host "================================" -ForegroundColor Green
Write-Host ""

# Check if Maven is installed
$mvnTest = mvn --version 2>$null
if ($LASTEXITCODE -ne 0) {
    Write-Host "ERROR: Maven is not installed or not in PATH" -ForegroundColor Red
    exit 1
}

Write-Host "Starting application..." -ForegroundColor Yellow
Write-Host "Dashboard will open at: http://localhost:5001/dashboard" -ForegroundColor Cyan
Write-Host ""

# Run the Spring Boot application
mvn spring-boot:run
