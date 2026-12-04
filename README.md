# HelpMePatch

> **Say what you need; it patches safely.**

HelpMePatch is a local WebIntentOS prototype for incident response. An operator describes a goal, the system gathers evidence from the running demo shop, proposes a typed workflow, checks role policy, previews the change, requests approval when required, executes the permitted action, verifies the result, and records the run.

This is a judge/demo application, not a production operations tool. The shop is a mock application with no real customers, payments, or external services. Demo role switching is not real authentication. The separate legacy fleet scenarios remain simulated and are hidden while the local live-shop mode is active.

## What the demo does

The local shop is a small Java application with Auth, Order, and Payment modules. HelpMePatch starts it as a separate child JVM, gives it a dedicated PostgreSQL role and schema, and proxies an allow-listed set of storefront requests. Requests through that proxy produce the evidence shown in the fleet and incident panels.

The demo payment incident is a reviewed, fixed source patch: the payment module times out at deterministic points (attempts 17, 34, 50, 67, 84, and 100 in the first 100-attempt cycle). The displayed rate is calculated from HTTP outcomes actually observed by the proxy; it is not a generated fleet metric or a promise of a random 6% rate for every arbitrary sample. Any 100 consecutive attempts contain six failures, so the fixed 100-check probe demonstrates six failures out of 100.

For a live-shop rollback, the planner uses the observed shop evidence rather than depending on Gemini. The rollback action reverts the managed shop's incident commit, checks the restored source tree against its recorded healthy release, restarts the mock app, and runs a fresh 100-check verification probe before marking the release healthy. A run and its evidence remain in HelpMePatch's PostgreSQL records. Admins can reset the local shop to the fixed incident for another demo.

```mermaid
flowchart LR
  I[Operator intent] --> E[Observed shop evidence]
  E --> P[Typed response plan]
  P --> R[Role and policy validation]
  R --> D[Preview]
  D --> A{Approval needed?}
  A -->|Yes| H[Authorized approver]
  A -->|No| X[Execute]
  H --> X
  X --> V[Fresh shop verification]
  V --> L[Run and audit history]
```

## Demo walkthrough

1. Start the app and open `http://localhost:5173/shop`.
2. Show the mock storefront and explain that checkout requests go through the local proxy to the child shop process. Place a mock order if you want to show the customer path.
3. Click **Run fixed 100-check probe**. The UI should show the observed failures and rate (6/100, 6%). Explain that the figure comes from the payment module's deterministic failure pattern and proxy-recorded HTTP results.
4. Open the operations console at `http://localhost:5173`. The live incident panel and fleet evidence show the same shop requests; simulated fleet rows are hidden in live-shop mode.
5. As **Engineer**, enter:
   `payment service is failing in the local shop; inspect the observed checkout failures and restore the last healthy release`
6. Review the evidence, policy verdict, and read-only Git preview. An engineer's rollback requires release-lead approval. Switch to **Release Lead** and approve the plan.
7. Follow the run timeline. The system reverts the managed demo source, restarts the child app, and measures a fresh verification sample. The healthy release should return 0/100 failures.
8. As **Admin**, use **Reset demo incident** on the shop page to restore the fixed incident for another run. This resets only the demo shop's release and clears its session-scoped shop metrics.

For a shorter demo, the Admin role can execute the rollback directly. The role switcher is a demo convenience, not identity verification.

## Local setup (Windows / PowerShell)

### Prerequisites

- Java 21
- Docker Desktop
- Node.js and npm

If frontend dependencies are not installed:

```powershell
Push-Location .\frontend
npm ci
Pop-Location
```

Start the database, backend, and frontend from the repository root:

```powershell
.\scripts\dev.ps1
```

The script loads supported local settings from an ignored `.env` file without printing values, starts PostgreSQL with Docker Compose, and opens separate backend and frontend terminals. It enables the local shop by default for this script. Keep the terminals open while using the app.

- Operations console: `http://localhost:5173`
- Mock storefront: `http://localhost:5173/shop`
- Backend health: `http://localhost:8081/healthz`
- Local shop child process: `http://127.0.0.1:4100` (accessed through the backend proxy)
- PostgreSQL: `localhost:5433`

To run manually, start the database and use separate terminals:

```powershell
docker compose up -d db
```

```powershell
$env:SPRING_PROFILES_ACTIVE = 'local'
$env:SHOP_LIVE_ENABLED = 'true'
.\mvnw.cmd spring-boot:run
```

```powershell
Push-Location .\frontend
npm run dev
Pop-Location
```

The shop is disabled by default when starting the backend outside `scripts/dev.ps1`. It can only start under the local Spring profile with a loopback backend binding. Do not expose this demo to a public network.

### Gemini planner

Gemini is the default planner whenever `GEMINI_API_KEY` is set. It gets one repair attempt if its JSON fails validation, and only then does the backend fall back to the built-in planner for that request. Failed fallbacks are not cached, so a retry can reach Gemini again. The live-shop incident path is the exception: it always uses the deterministic shop planner so the demo does not depend on the network.

Create an ignored `.env` file:

```text
GEMINI_API_KEY=your-key
GEMINI_MODEL=gemini-3.5-flash-lite
```

Restart the backend after editing `.env`. Never paste the key into chat, screenshots, or source control. The planner badge indicates which planner supplied a plan (`GEMINI` or `FALLBACK`).

## Build and tests

Backend tests (integration tests use Testcontainers and need Docker):

```powershell
.\mvnw.cmd -q verify
```

Frontend tests and production build:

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

## Boundaries and unfinished work

- The only non-simulated target is the isolated local mock shop. No production service, cloud account, Kubernetes cluster, or real payment provider is connected.
- Generic fleet, deploy, scale, and rollback scenarios remain simulator-backed. In live-shop mode, the UI hides those simulated service rows so observed shop evidence is not mixed with them.
- The runtime uses a local child JVM and a dedicated schema, but is not a deployment platform and does not provide production-grade isolation or multi-user security.
- Authentication and role approval are demo-only role switching. Do not use this as a real authorization system.
- The demo is local-only; staging/canary promotion and public deployment are not implemented.
