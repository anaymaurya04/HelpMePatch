$ErrorActionPreference = "Stop"
docker compose up -d db
Write-Host "Waiting for Postgres..."
do {
  Start-Sleep -Seconds 2
  $ready = docker compose exec -T db pg_isready -U helpmepatch -d helpmepatch 2>$null
} until ($LASTEXITCODE -eq 0)
Write-Host "Postgres ready."

Start-Process powershell -ArgumentList "-NoExit","-Command","`$env:SPRING_PROFILES_ACTIVE='local'; .\mvnw.cmd spring-boot:run"
if (Test-Path "frontend\package.json") {
  Start-Process powershell -ArgumentList "-NoExit","-Command","cd frontend; npm run dev"
}
