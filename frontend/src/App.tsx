import { useEffect, useState } from 'react'
import './App.css'
import { api } from './api'
import { FleetPanel } from './FleetPanel'
import type { FleetItem } from './fleetTypes'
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
  const [fleet, setFleet] = useState<FleetItem[]>([])
  const [fleetLoaded, setFleetLoaded] = useState(false)
  const [prompt, setPrompt] = useState(
    'payment-service is throwing errors in prod, roll back to the last healthy version if the error rate is above 2%',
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
        const body = await api('/api/fleet', token)
        setFleet(body.items)
        setFleetLoaded(true)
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
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  const payment = fleet.find(item => item.service === 'payment-service' && item.env === 'prod')
  const paymentNeedsAttention = payment != null && payment.error_rate >= 0.02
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
      : 'The read-only investigation completed without changing the simulated service.'
    : null

  return (
    <main className="app">
      <header>
        <div className="brand">
          <span className="brand-mark">H</span>
          <div><strong>HelpMePatch</strong><small>Incident response copilot</small></div>
        </div>
        <div className="session">
          <select value={role} onChange={e => void switchRole(e.target.value)} disabled={busy}>
            <option value="engineer">Engineer</option>
            <option value="release_lead">Release lead</option>
            <option value="admin">Admin</option>
          </select>
          <button className="secondary" onClick={() => void reset()} disabled={busy}>Reset demo</button>
        </div>
      </header>

      {error && <div className="error">{error}</div>}

      <section className="incident-brief">
        <div className="incident-copy">
          <span className="eyebrow">A SAFE INCIDENT-RESPONSE DEMO</span>
          <h1>From a problem report to a reviewed fix.</h1>
          <p>
            HelpMePatch reads the simulated service health, proposes a response, previews what
            would change, and verifies the result. It never connects to a real service.
          </p>
        </div>
        <div className="incident-facts">
          <div className="incident-facts-title">
            <strong>Demo incident: payment service</strong>
            <span className={paymentNeedsAttention ? 'health-pill unhealthy' : 'health-pill'}>
              {payment ? (paymentNeedsAttention ? 'Needs attention' : 'Healthy now') : 'Loading'}
            </span>
          </div>
          {payment ? (
            <dl>
              <div><dt>Production failure rate</dt><dd>{formatRate(payment.error_rate)}</dd></div>
              <div><dt>Running release</dt><dd>{payment.current_version}</dd></div>
              <div><dt>Last known healthy</dt><dd>{payment.last_healthy_version ?? 'Not recorded'}</dd></div>
            </dl>
          ) : fleetLoaded ? (
            <p className="loading-note">The fleet is empty. An admin can add a service below.</p>
          ) : (
            <p className="loading-note">Loading the simulated fleet...</p>
          )}
          <small>Failure rate means the share of requests that did not succeed.</small>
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
          Try the example to see evidence checks, a 2% safety condition, and a rollback to the last
          healthy release.
        </small>
      </section>

      <section className="grid">
        <FleetPanel fleet={fleet} role={role} token={token} disabled={busy}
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
                        <small>{['get_status', 'get_metrics', 'list_deploys', 'correlate_changes']
                          .includes(step.action) ? 'Read-only check' : 'Changes simulated service data'}</small>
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
                      && step.guard_result == null) return null
                    return (
                      <div className="preview-step" key={step.step_index}>
                        <b>{actionLabel(step.action)}</b>
                        {step.error && (
                          <small className="preview-error">{previewErrorLabel(step.error)}</small>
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
                  <button onClick={() => void approve()} disabled={busy}>Approve & run simulation</button>
                )}
                {canExecute && (
                  <button onClick={() => void execute()} disabled={busy}>Run simulation</button>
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
                <strong>Simulation complete</strong><span>{runOutcome}</span>
              </div>}
              {run.status === 'FAILED' && <div className="outcome failure">
                <strong>Simulation did not complete</strong>
                <span>Review the failed step above; the system may have reversed a partial change.</span>
              </div>}
              <small className="simulation-reminder">All results shown here belong to the local simulation.</small>
            </>
          )}
        </div>
      </section>
    </main>
  )
}

export default App
