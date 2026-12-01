# HelpMePatch

A policy-aware incident-response copilot: plan a remediation, see exactly who must approve each step, execute it safely, and prove what happened with a tamper-evident audit chain.

## Stack

- Java 21, Spring Boot 3.3, Maven
- PostgreSQL (local Docker Compose or Neon)
- React + Vite (later)
- No Spring Security; demo-only JWT sessions

## Prerequisites

- Java 21
- Docker Desktop (for local Postgres and integration tests)
- Node 20+ (frontend, later)

## Local development

```powershell
docker compose up -d db
.\mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=local
```

Or start Postgres, the backend, and (when present) the frontend together:

```powershell
.\scripts\dev.ps1
```

## Check

```powershell
.\scripts\check.ps1
```

Runs unit tests, integration tests when Docker is available, and the frontend build when `frontend/node_modules` exists.

## API smoke check

```powershell
Invoke-RestMethod http://localhost:8080/healthz
Invoke-RestMethod http://localhost:8080/warmup
Invoke-RestMethod http://localhost:8080/api/fleet
```

`GET /api/fleet` is a thin Day 1 smoke endpoint; the full authenticated API arrives later.

## Architecture

Placeholder for the architecture diagram.

## Auth

Demo-only role switching and signed session tokens. This project is not a production authentication system.
