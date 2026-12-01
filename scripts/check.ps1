$ErrorActionPreference = "Continue"

.\mvnw.cmd -q test
if ($LASTEXITCODE -ne 0) { throw "Unit tests failed" }

docker version --format '{{.Server.Version}}' *> $null
if ($LASTEXITCODE -eq 0) {
  .\mvnw.cmd -q verify
  if ($LASTEXITCODE -ne 0) { throw "Integration tests failed" }
} else {
  Write-Warning "Docker is not running; skipping integration tests."
}

if (Test-Path "frontend\node_modules") {
  Push-Location frontend
  npm run build
  if ($LASTEXITCODE -ne 0) { Pop-Location; throw "Frontend build failed" }
  Pop-Location
}
