param(
  [switch]$BackendOnly
)

$ErrorActionPreference = "Stop"

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
Set-Location $repoRoot

$dotenvPath = Join-Path $repoRoot '.env'
$supportedEnv = @(
  'DB_URL', 'DB_USER', 'DB_PASSWORD', 'JWT_SECRET',
  'GEMINI_API_KEY', 'GEMINI_MODEL', 'GEMINI_ENABLED', 'PORT',
  'SHOP_LIVE_ENABLED', 'SHOP_PORT'
)
if (Test-Path -LiteralPath $dotenvPath) {
  $lineNumber = 0
  foreach ($line in Get-Content -LiteralPath $dotenvPath) {
    $lineNumber++
    if ($line -match '^\s*(?:#|$)') { continue }
    if ($line -notmatch '^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*?)\s*$') {
      throw "Invalid .env syntax at line $lineNumber. Use KEY=value."
    }
    $name = $Matches[1]
    $value = $Matches[2]
    if ($supportedEnv -notcontains $name) {
      throw "Unsupported .env variable at line ${lineNumber}: $name"
    }
    if ($value.Length -ge 2 -and
      (($value.StartsWith('"') -and $value.EndsWith('"')) -or
       ($value.StartsWith("'") -and $value.EndsWith("'")))) {
      $value = $value.Substring(1, $value.Length - 2)
    }
    [Environment]::SetEnvironmentVariable($name, $value, 'Process')
  }
  Write-Host "Loaded local .env settings (secret values are not displayed)."
}

if ([string]::IsNullOrWhiteSpace($env:SHOP_LIVE_ENABLED)) {
  $env:SHOP_LIVE_ENABLED = 'true'
}

docker compose up -d db
Write-Host "Waiting for Postgres..."
do {
  Start-Sleep -Seconds 2
  $ready = docker compose exec -T db pg_isready -U helpmepatch -d helpmepatch 2>$null
} until ($LASTEXITCODE -eq 0)
Write-Host "Postgres ready."

Start-Process powershell -WorkingDirectory $repoRoot -ArgumentList "-NoExit","-Command","`$env:SPRING_PROFILES_ACTIVE='local'; .\mvnw.cmd spring-boot:run"
if (-not $BackendOnly -and (Test-Path "frontend\package.json")) {
  Start-Process powershell -WorkingDirectory $repoRoot -ArgumentList "-NoExit","-Command","cd frontend; npm run dev"
}
