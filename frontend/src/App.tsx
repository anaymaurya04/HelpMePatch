import { useEffect, useState } from 'react'
import './App.css'
import { api } from './api'
import { FleetPanel } from './FleetPanel'
import { LiveShop } from './LiveShop'
import type { FleetItem } from './fleetTypes'
import type { ShopMetrics } from './shopTypes'
import {
  actionLabel,
  changeValue,
  fieldLabel,
  formatRate,
  planSummary,
  previewErrorLabel,
  resultSummary,
  sourceLabel,
  statusLabel,
  verdictCopy,
} from './demoCopy'

type Plan = {
  run_id: string | null
  status: string | null
  source: string
  explanation: string
  overall_verdict: string | null
  required_role: string | null
  clarification_needed: boolean
  clarification_question: string | null
  dry_run: Array<{
    step_index: number
    action: string
    changes?: Array<{ field: string; from: unknown; to: unknown }>
    predicted_error_rate?: number | null
    guard_result?: boolean | null
    error: string | null
    before?: Record<string, unknown>
    after?: Record<string, unknown>
  }>
  plan: { steps: Array<{
    action: string
    params: Record<string, unknown>
    guard?: { metric?: string; op?: string; value?: number } | null
  }> } | null
}

type Run = {
  id: string
  goal: string
  status: string
  outcome: string | null
  steps: Array<{
    step_index: number
    action: string
    params?: Record<string, unknown>
    status: string
    result?: Record<string, unknown> | null
  }>
}

function App() {
  const [token, setToken] = useState('')
  const [role, setRole] = useState('engineer')
  const [page, setPage] = useState(window.location.pathname === '/shop' ? 'shop' : 'console')
  const [fleet, setFleet] = useState<FleetItem[]>([])
  const [shopMetrics, setShopMetrics] = useState<ShopMetrics | null>(null)
  const [fleetLoaded, setFleetLoaded] = useState(false)
  const [prompt, setPrompt] = useState(
    'Payment checkout failures are observed in the local shop. Investigate and roll back to the last verified healthy release.',
  )
  const [plan, setPlan] = useState<Plan | null>(null)
  const [run, setRun] = useState<Run | null>(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  const switchRole = async (nextRole = role) => {
    setBusy(true)
    setError('')
    try {
      const body = await fetch('/api/auth/switch-role', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          ...(token ? { Authorization: `Bearer ${token}` } : {}),
        },
        body: JSON.stringify({ role: nextRole }),
      }).then(r => r.json())
      setToken(body.token)
      setRole(nextRole)
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  useEffect(() => {
    void switchRole('engineer')
  }, [])

  useEffect(() => {
    if (!token) return
    const load = async () => {
      try {
        const [fleetBody, shopState] = await Promise.all([
          api('/api/fleet', token),
          api('/api/shop/state', token),
        ])
        setFleet(fleetBody.items)
        setFleetLoaded(true)
        setShopMetrics(shopState.metrics)
      } catch (e) {
        setError((e as Error).message)
      }
    }
    void load()
    const timer = window.setInterval(load, 5000)
    return () => window.clearInterval(timer)
  }, [token])

  useEffect(() => {
    if (!token || !run) return
    if (!['RUNNING', 'COMPENSATING'].includes(run.status)) return
    const timer = window.setInterval(async () => {
      try {
        const detail = await api(`/api/runs/${run.id}`, token)
        setRun(detail)
        if (!['RUNNING', 'COMPENSATING'].includes(detail.status)) {
          window.clearInterval(timer)
          const fleetState = await api('/api/fleet', token)
          setFleet(fleetState.items)
          setFleetLoaded(true)
          const shopState = await api('/api/shop/state', token)
          setShopMetrics(shopState.metrics)
        }
      } catch (e) {
        setError((e as Error).message)
      }
    }, 700)
    return () => window.clearInterval(timer)
  }, [run?.id, run?.status, token])

  const createPlan = async () => {
    setBusy(true)
    setError('')
    try {
      const result = await api('/api/plan', token, {
        method: 'POST',
        body: JSON.stringify({ prompt }),
      })
      setPlan(result)
      if (result.run_id) {
        const detail = await api(`/api/runs/${result.run_id}`, token)
        setRun(detail)
      }
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  const approve = async () => {
    if (!plan?.run_id) return
    setBusy(true)
    setError('')
    try {
      await api(`/api/runs/${plan.run_id}/approve`, token, {
        method: 'POST',
        body: JSON.stringify({ note: 'Approved for demo' }),
      })
      setRun(current => current ? { ...current, status: 'RUNNING' } : current)
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  const execute = async () => {
    if (!plan?.run_id) return
    setBusy(true)
    setError('')
    try {
      await api(`/api/runs/${plan.run_id}/execute`, token, { method: 'POST' })
      setRun(current => current ? { ...current, status: 'RUNNING' } : current)
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  const reset = async () => {
    setBusy(true)
    setError('')
    try {
      await api('/api/session/reset', token, { method: 'POST' })
      setPlan(null)
      setRun(null)
      const body = await api('/api/fleet', token)
      setFleet(body.items)
      setFleetLoaded(true)
      const shopState = await api('/api/shop/state', token)
      setShopMetrics(shopState.metrics)
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  const payment = fleet.find(item => item.service === 'payment-service' && item.env === 'prod')
  const liveShop = shopMetrics?.mode === 'LOCAL_LIVE'
  const observedRate = shopMetrics?.latest_probe_error_rate
    ?? shopMetrics?.shopper_error_rate
  const paymentNeedsAttention = liveShop
    ? (shopMetrics?.latest_probe_failures ?? 0) > 0
      || (shopMetrics?.shopper_failures ?? 0) > 0
    : payment != null && payment.error_rate >= 0.02
  const activePlanRun = plan?.run_id && run?.id === plan.run_id ? run : null
  const canApprove = plan?.status === 'AWAITING_APPROVAL'
    && (!activePlanRun || activePlanRun.status === 'AWAITING_APPROVAL')
  const canExecute = plan?.status === 'PLANNED'
    && (!activePlanRun || activePlanRun.status === 'PLANNED')
  const changedServiceStep = run?.steps.find(step =>
    ['rollback', 'deploy', 'scale'].includes(step.action),
  )
  const changedService = changedServiceStep
    ? fleet.find(item =>
      item.service === changedServiceStep.params?.service
      && item.env === changedServiceStep.params?.env,
    )
    : undefined
  const changedServiceResult = changedServiceStep
    ? resultSummary(changedServiceStep.action, changedServiceStep.result)
    : null
  const changedVersion = changedServiceStep?.result?.version
  const updatedMetric = changedService
    && typeof changedVersion === 'string'
    && changedService.current_version === changedVersion
    ? ` Current failure rate: ${formatRate(changedService.error_rate)}.`
    : ''
  const runOutcome = run?.status === 'SUCCEEDED'
    ? changedServiceStep && changedServiceResult
      ? `${String(changedServiceStep.params?.service ?? 'Service')} in ${String(changedServiceStep.params?.env ?? 'the simulation')}: ${changedServiceResult} Verification passed.${updatedMetric}`
      : run.steps.some(step => step.action === 'rollback_shop')
        ? 'The managed local shop was reverted to a verified Git release and passed a fresh 100-check checkout verification.'
        : 'The read-only investigation completed without changing service state.'
    : null

  useEffect(() => {
    const onPopState = () => setPage(window.location.pathname === '/shop' ? 'shop' : 'console')
    window.addEventListener('popstate', onPopState)
    return () => window.removeEventListener('popstate', onPopState)
  }, [])

  const navigate = (nextPage: 'shop' | 'console') => {
    window.history.pushState({}, '', nextPage === 'shop' ? '/shop' : '/')
    setPage(nextPage)
  }

  return (
    <main className="app">
      <header>
        <div className="brand">
          <span className="brand-mark">H</span>
          <div><strong>HelpMePatch</strong><small>Incident response copilot</small></div>
        </div>
        <div className="session">
          <button className="secondary" onClick={() => navigate(page === 'shop' ? 'console' : 'shop')}>
            {page === 'shop' ? 'Operations console' : 'Open live shop'}
          </button>
          <select value={role} onChange={e => void switchRole(e.target.value)} disabled={busy}>
            <option value="engineer">Engineer</option>
            <option value="release_lead">Release lead</option>
            <option value="admin">Admin</option>
          </select>
          {page === 'console' && (
            <button className="secondary" onClick={() => void reset()} disabled={busy}>
              Reset simulation
            </button>
          )}
        </div>
      </header>

      {error && <div className="error">{error}</div>}

      {page === 'shop' ? (
        <LiveShop token={token} role={role} disabled={busy}
          onMetricsUpdated={setShopMetrics} />
      ) : (
      <>
      <section className="incident-brief">
        <div className="incident-copy">
          <span className="eyebrow">A SAFE INCIDENT-RESPONSE DEMO</span>
          <h1>From a problem report to a reviewed fix.</h1>
          <p>
            HelpMePatch reads observed local shop traffic, proposes a response, previews a
            release change, and verifies recovery. The shop is local and mock-only.
          </p>
        </div>
        <div className="incident-facts">
          <div className="incident-facts-title">
            <strong>Demo incident: payment service</strong>
            <span className={paymentNeedsAttention ? 'health-pill unhealthy' : 'health-pill'}>
              {liveShop
                ? paymentNeedsAttention ? 'Needs attention' : observedRate == null ? 'No data yet' : 'Healthy now'
                : payment ? paymentNeedsAttention ? 'Needs attention' : 'Healthy now' : 'Loading'}
            </span>
          </div>
          {payment || liveShop ? (
            <dl>
              <div><dt>Observed checkout failure rate</dt><dd>
                {liveShop ? observedRate == null ? 'No data' : formatRate(observedRate)
                  : formatRate(payment?.error_rate)}
              </dd></div>
              <div><dt>Running release</dt><dd>
                {liveShop ? shortSha(shopMetrics?.release_sha) : payment?.current_version}
              </dd></div>
              <div><dt>Last known healthy</dt><dd>
                {liveShop ? shortSha(shopMetrics?.last_healthy_sha)
                  : payment?.last_healthy_version ?? 'Not recorded'}
              </dd></div>
            </dl>
          ) : fleetLoaded ? (
            <p className="loading-note">The fleet is empty. An admin can add a service below.</p>
          ) : (
            <p className="loading-note">Loading the simulated fleet...</p>
          )}
          <small>{liveShop
            ? 'Live rate uses proxy-recorded mock checkouts; an empty sample is shown as no data.'
            : 'Other services use the simulator; failure rate is the share of requests that did not succeed.'}</small>
        </div>
      </section>

      <section className="command">
        <label htmlFor="prompt">Describe what is going wrong or what you want to do</label>
        <div className="prompt-row">
          <input id="prompt" value={prompt} onChange={e => setPrompt(e.target.value)}
            placeholder="Describe the incident..." />
          <button onClick={() => void createPlan()} disabled={!token || busy}>Build safe plan</button>
        </div>
        <small className="prompt-hint">
          Run the fixed 100-check shop probe first. The plan then cites observed failures and asks
          for release-lead approval before changing the local shop.
        </small>
      </section>

      <section className="grid">
        <FleetPanel fleet={fleet} role={role} token={token} disabled={busy}
          shopMetrics={shopMetrics}
          onFleetUpdated={items => {
            setFleet(items)
            setFleetLoaded(true)
          }} />

        <div className="panel plan-panel">
          <div className="panel-title">
            <h2>Proposed response</h2>{plan && <span>{sourceLabel(plan.source)}</span>}
          </div>
          {!plan && <p className="empty">Build a plan to see what the copilot recommends and why.</p>}
          {plan?.clarification_needed && (
            <div className="clarification">
              <b>Clarification needed</b>
              <p>{plan.clarification_question}</p>
            </div>
          )}
          {plan && !plan.clarification_needed && (
            <>
              <div className="explanation">
                <span className="eyebrow">WHY THIS PLAN</span>
                <p>{plan.explanation}</p>
                {plan.plan?.steps && <small>{planSummary(plan.plan.steps)}</small>}
              </div>
              <div className={`verdict ${plan.overall_verdict?.toLowerCase()}`}>
                <span>Safety check</span>
                <b>{plan.overall_verdict?.replaceAll('_', ' ')}</b>
                <small>{verdictCopy(plan.overall_verdict)}</small>
                {plan.required_role && <small>Approval role: {plan.required_role.replaceAll('_', ' ')}</small>}
              </div>
              {plan.plan?.steps?.length ? (
                <div className="steps">
                  <h3>What it will do</h3>
                  {plan.plan.steps.map((step, index) => (
                    <div className="step" key={`${step.action}-${index}`}>
                      <span>{index + 1}</span>
                      <div><b>{actionLabel(step.action, step.params)}</b>
                        <small>{['get_status', 'get_metrics', 'list_deploys', 'correlate_changes',
                          'get_shop_metrics'].includes(step.action) ? 'Read-only check'
                          : step.action === 'rollback_shop'
                            ? 'Changes the managed local shop release'
                            : 'Changes simulated service data'}</small>
                      </div>
                    </div>
                  ))}
                </div>
              ) : null}
              {plan.dry_run?.length > 0 && (
                <div className="preview">
                  <div className="preview-title">
                    <h3>Preview before changes</h3>
                    <span>Nothing has changed yet</span>
                  </div>
                  {plan.dry_run.map(step => {
                    const changes = step.changes ?? []
                    if (!changes.length && !step.error && step.predicted_error_rate == null
                      && step.guard_result == null && !step.before?.target_sha) return null
                    return (
                      <div className="preview-step" key={step.step_index}>
                        <b>{actionLabel(step.action)}</b>
                        {step.error && (
                          <small className="preview-error">{previewErrorLabel(step.error)}</small>
                        )}
                        {typeof step.before?.current_sha === 'string'
                          && typeof step.before?.target_sha === 'string' && (
                          <small>
                            Live Git preview: {String(step.before.current_sha).slice(0, 12)}
                            {' → '}{String(step.before.target_sha).slice(0, 12)}.
                            The preview does not restart or modify the shop.
                          </small>
                        )}
                        {changes.map(change => (
                          <div className="change" key={change.field}>
                            <span>{fieldLabel(change.field)}</span>
                            <strong>{changeValue(change.field, change.from)}</strong>
                            <i>to</i>
                            <strong>{changeValue(change.field, change.to)}</strong>
                          </div>
                        ))}
                        {step.predicted_error_rate != null && (
                          <small>Predicted steady-state failure rate after the simulated change: {formatRate(step.predicted_error_rate)}</small>
                        )}
                        {step.guard_result != null && step.error !== 'GUARD_NOT_MET' && (
                          <small>{step.guard_result ? 'Safety condition is met.' : 'Safety condition is not met; this step will not run.'}</small>
                        )}
                      </div>
                    )
                  })}
                </div>
              )}
              <div className="actions">
                {canApprove && (
                  <button onClick={() => void approve()} disabled={busy}>Approve & run plan</button>
                )}
                {canExecute && (
                  <button onClick={() => void execute()} disabled={busy}>Run plan</button>
                )}
              </div>
            </>
          )}
        </div>

        <div className="panel run-panel">
          <div className="panel-title"><h2>What happened</h2>{run && <span>{statusLabel(run.status)}</span>}</div>
          {!run && <p className="empty">After you run a plan, see each check and its result here.</p>}
          {run && (
            <>
              <p className="goal">{run.goal}</p>
              <div className="timeline">
                {run.steps.map(step => (
                  <div className={`timeline-step ${step.status.toLowerCase()}`} key={step.step_index}>
                    <i />
                    <div>
                      <b>{actionLabel(step.action, step.params)}</b>
                      <small>{statusLabel(step.status)}</small>
                      {resultSummary(step.action, step.result) && (
                        <p>{resultSummary(step.action, step.result)}</p>
                      )}
                    </div>
                  </div>
                ))}
              </div>
              {runOutcome && <div className="outcome success">
                <strong>Run complete</strong><span>{runOutcome}</span>
              </div>}
              {run.status === 'FAILED' && <div className="outcome failure">
                <strong>Simulation did not complete</strong>
                <span>Review the failed step above; the system may have reversed a partial change.</span>
              </div>}
              <small className="simulation-reminder">
                Local shop operations run against the managed mock app; other demo services remain simulated.
              </small>
            </>
          )}
        </div>
      </section>
      </>
      )}
    </main>
  )
}

function shortSha(value: string | null | undefined) {
  return value ? value.slice(0, 12) : 'not recorded'
}

export default App
