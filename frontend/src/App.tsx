import { useEffect, useState } from 'react'
import './App.css'

type FleetItem = {
  service: string
  env: string
  current_version: string
  last_healthy_version: string | null
  replicas: number
  deploy_frozen: boolean
  error_rate: number
  latency_ms: number
}

type Plan = {
  run_id: string | null
  status: string | null
  source: string
  explanation: string
  overall_verdict: string | null
  required_role: string | null
  clarification_needed: boolean
  clarification_question: string | null
  dry_run: Array<{ step_index: number; action: string; error: string | null }>
  plan: unknown
}

type Run = {
  id: string
  goal: string
  status: string
  outcome: string | null
  steps: Array<{ step_index: number; action: string; status: string }>
}

const api = async (path: string, token: string, options?: RequestInit) => {
  const response = await fetch(path, {
    ...options,
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${token}`,
      ...options?.headers,
    },
  })
  if (!response.ok) {
    const body = await response.json().catch(() => ({ message: 'Request failed' }))
    throw new Error(body.message || `HTTP ${response.status}`)
  }
  return response.json()
}

function App() {
  const [token, setToken] = useState('')
  const [role, setRole] = useState('engineer')
  const [fleet, setFleet] = useState<FleetItem[]>([])
  const [prompt, setPrompt] = useState('payment-service is throwing errors in prod, roll it back')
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
      setPlan(null)
      setRun(null)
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
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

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

      <section className="command">
        <label htmlFor="prompt">What needs to happen?</label>
        <div className="prompt-row">
          <input id="prompt" value={prompt} onChange={e => setPrompt(e.target.value)}
            placeholder="Describe the incident..." />
          <button onClick={() => void createPlan()} disabled={!token || busy}>Create plan</button>
        </div>
      </section>

      <section className="grid">
        <div className="panel fleet-panel">
          <div className="panel-title"><h2>Fleet</h2><span>Live simulation</span></div>
          {fleet.map(item => (
            <article className="service" key={`${item.service}-${item.env}`}>
              <div>
                <strong>{item.service}</strong>
                <small>{item.env}</small>
              </div>
              <div className="metric"><span>Version</span><b>{item.current_version}</b></div>
              <div className="metric"><span>Replicas</span><b>{item.replicas}</b></div>
              <div className="metric"><span>Error rate</span><b>{(item.error_rate * 100).toFixed(1)}%</b></div>
            </article>
          ))}
        </div>

        <div className="panel plan-panel">
          <div className="panel-title"><h2>Plan</h2>{plan && <span>{plan.source}</span>}</div>
          {!plan && <p className="empty">Submit an incident request to generate a safe plan.</p>}
          {plan?.clarification_needed && (
            <div className="clarification">
              <b>Clarification needed</b>
              <p>{plan.clarification_question}</p>
            </div>
          )}
          {plan && !plan.clarification_needed && (
            <>
              <p className="explanation">{plan.explanation}</p>
              <div className={`verdict ${plan.overall_verdict?.toLowerCase()}`}>
                <span>Verdict</span>
                <b>{plan.overall_verdict}</b>
                {plan.required_role && <small>Requires {plan.required_role}</small>}
              </div>
              {plan.dry_run?.length > 0 && (
                <div className="steps">
                  {plan.dry_run.map(step => (
                    <div className="step" key={step.step_index}>
                      <span>{step.step_index + 1}</span>
                      <div><b>{step.action}</b><small>{step.error || 'Dry run predicted safe'}</small></div>
                    </div>
                  ))}
                </div>
              )}
              <div className="actions">
                {plan.status === 'AWAITING_APPROVAL' && (
                  <button onClick={() => void approve()} disabled={busy}>Approve & execute</button>
                )}
                {plan.status === 'PLANNED' && (
                  <button onClick={() => void execute()} disabled={busy}>Execute</button>
                )}
              </div>
            </>
          )}
        </div>

        <div className="panel run-panel">
          <div className="panel-title"><h2>Run timeline</h2>{run && <span>{run.status}</span>}</div>
          {!run && <p className="empty">No active run.</p>}
          {run && (
            <>
              <p className="goal">{run.goal}</p>
              <div className="timeline">
                {run.steps.map(step => (
                  <div className={`timeline-step ${step.status.toLowerCase()}`} key={step.step_index}>
                    <i />
                    <div><b>{step.action}</b><small>{step.status}</small></div>
                  </div>
                ))}
              </div>
              {run.outcome && <div className="outcome">Outcome: {run.outcome}</div>}
            </>
          )}
        </div>
      </section>
    </main>
  )
}

export default App
