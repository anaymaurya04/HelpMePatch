$ErrorActionPreference = "Stop"
.\mvnw.cmd -q test
if (docker version --format '{{.Server.Version}}' 2>$null) {
  .\mvnw.cmd -q verify
} else {
  Write-Warning "Docker is not running; skipping integration tests."
}
if (Test-Path "frontend\node_modules") {
  Push-Location frontend
  npm run build
  Pop-Location
}
