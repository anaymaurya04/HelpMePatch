# HelpMePatch

> **Say what you need; it patches safely.**

HelpMePatch is a policy-aware incident-response copilot built for the SNH'26 Web Development track challenge SNH-WD-05 (WebIntentOS). An operator describes an incident in plain language; the app proposes a typed remediation plan, checks it against role-based policy, previews its effects, and runs it in a simulated environment.

**Demo scope:** This is a local prototype, not a production operations tool. Its fleet and remediation actions are simulated in PostgreSQL; it does not connect to or change real services, cloud accounts, Kubernetes clusters, or source repositories. Authentication is demo-only role switching, not real user login.

## The problem and the approach

During an incident, an operator needs to understand what changed and choose a safe response quickly. HelpMePatch explores how a natural-language interface can make remediation easier to propose and review without giving an AI unrestricted authority to act.

The planner only proposes a structured plan. The backend validates the plan, evaluates policy, previews the changes, and controls whether execution is allowed or requires approval. Actions are performed by a deterministic engine against the simulated fleet.

```mermaid
flowchart LR
  U[Operator prompt] --> P[Planner: Gemini or fallback]
  P --> V[Validate plan and resolve targets]
  V --> R[Role and risk policy]
  R --> D[Dry-run preview]
  D --> H[Operator review]
  H -->|Allowed| E[Simulated execution]
  H -->|Approval required| A[Role-checked approval]
  A --> E
  E --> C[Verify or compensate]
  C --> L[Run and audit records]
```

## What works in the current demo

- **A seeded service fleet:** `payment-service` in production starts unhealthy; staging and two other services provide healthy, frozen, and scaling scenarios.
- **Natural-language planning:** Gemini can propose plans when configured. Without a usable Gemini key, the deterministic fallback keeps the demo available.
- **Safety checks:** Plans are restricted to registered actions and validated against known services, environments, versions, and parameter types. Policy considers role, action risk, and environment.
- **Preview before execution:** The backend performs a dry run in a rolled-back database transaction and returns a change preview.
- **Controlled execution:** The operator starts an allowed run; approval-required runs are checked by the backend against the approver's role. The engine executes steps, verifies results, retries/reconciles some ambiguous failures, and can compensate for applied changes.
- **Run timeline:** The React UI displays plan and step statuses. It currently refreshes run status by polling.
- **Session isolation:** Demo data and run records are scoped to a signed demo session token.

The action registry includes status, metrics, deploy history, change correlation, deploy, rollback, scale, status update, and page-on-call actions. Mutating actions operate only on simulated data.

## Try the demo

The seeded scenario is designed to show investigation followed by a rollback:

1. Start the app using the local setup below and open `http://localhost:5173`.
2. Ask **“Why is payment-service failing?”** to see a read-only investigation plan.
3. Ask **“Roll back payment-service in prod”** to propose the simulated rollback to the last healthy version.
4. Review the verdict and dry-run preview, then select **Execute**.
5. Watch the run timeline reach a terminal status.

The fallback planner currently recognizes “rollback” and “roll back”; the phrase **“roll it back”** may be interpreted as investigation instead. For a predictable demo, use the exact examples above.

## Local setup (Windows / PowerShell)

### Prerequisites

- Java 21
- Docker Desktop running
- Node.js and npm (Node 20+)

If dependencies have not been installed in a fresh checkout:

```powershell
Push-Location .\frontend
npm ci
Pop-Location
```

### Start everything

From the repository root:

```powershell
.\scripts\dev.ps1
```

The script starts PostgreSQL through Docker Compose, then opens separate PowerShell windows for the backend and Vite frontend. Keep those windows open while using the app.

- Frontend: `http://localhost:5173`
- Backend health check: `http://localhost:8081/healthz`
- PostgreSQL: `localhost:5433` (the Compose mapping avoids a local PostgreSQL service on port 5432)

To start services manually instead, use separate terminals:

```powershell
# Terminal 1: database
docker compose up -d db
```

```powershell
# Terminal 2: backend
$env:SPRING_PROFILES_ACTIVE = 'local'
.\mvnw.cmd spring-boot:run
```

```powershell
# Terminal 3: frontend
Push-Location .\frontend
npm run dev
Pop-Location
```

The Vite development server proxies API requests to the backend. Protected API routes require the demo bearer token; use the browser UI for the complete flow.

### Optional Gemini planner

The demo works without Gemini and uses the fallback planner. To enable Gemini for a local run, set the API key in the shell before starting the backend:

```powershell
$env:GEMINI_API_KEY = '<your-local-key>'
$env:GEMINI_MODEL = 'gemini-2.5-flash'
$env:SPRING_PROFILES_ACTIVE = 'local'
.\mvnw.cmd spring-boot:run
```

Never commit API keys. If Gemini is unavailable, the planner falls back to the deterministic templates.

## Tests and build

Run the backend unit and integration tests (integration tests use Testcontainers and need Docker):

```powershell
.\mvnw.cmd -q verify
```

Run the frontend checks:

```powershell
Push-Location .\frontend
npm test
npm run build
Pop-Location
```

Or run the repository helper:

```powershell
.\scripts\check.ps1
```

## Current prototype boundaries

- **Simulated operations only.** No production provider, deployment platform, cluster, incident-management service, or source-code patch integration is configured.
- **Demo authentication only.** Users select a role; this is not suitable for real accounts or production authorization.
- **Fallback language coverage is limited.** Use the documented prompts for a reliable demo.
- **Approval handoff needs UI work.** The server enforces role requirements, but switching roles currently clears the visible plan and run.
- **Live progress uses polling.** The SSE route is not yet a full event stream.
- **Several planned judge-facing flows are unfinished.** Audit viewing/verification, chaos controls, and user undo are not complete end-to-end UI flows.
- **Deployment packaging is not ready.** There is no Dockerfile or configured public deployment in this repository yet.
- **Frontend test coverage is minimal.** Its current Vitest test is only a sanity check; browser-flow regression tests are still needed.

## Hackathon readiness

The core local story—intent, policy-aware preview, and simulated execution—is working and suitable for demonstrating the concept. This repository should **not yet be presented as a finished submission** against its own [build plan](./plans/README.md): the plan calls for a complete browser demo, audit/chaos/undo experiences, deployment, and submission materials. Finish and rehearse the exact judging flow, deploy it if a live URL is required, and be explicit that the current remediation target is simulated.

The [Build Spec v3](./HelpMePatch%20Build%20Spec%20v3.docx) is the source of truth for the intended demo scenarios and safety invariants. The plan pack in [`plans/`](./plans/) breaks those requirements into implementation and test tasks.
