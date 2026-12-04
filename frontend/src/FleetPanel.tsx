import { useEffect, useMemo, useState } from 'react'
import type { FormEvent } from 'react'
import { api } from './api'
import type { FleetItem } from './fleetTypes'
import type { ShopMetrics } from './shopTypes'

type Release = {
  service_name: string
  version: string
  healthy: boolean
}

type Props = {
  fleet: FleetItem[]
  role: string
  token: string
  disabled: boolean
  shopMetrics: ShopMetrics | null
  onFleetUpdated: (items: FleetItem[]) => void
}

export function FleetPanel({ fleet, role, token, disabled, shopMetrics, onFleetUpdated }: Props) {
  const [releases, setReleases] = useState<Release[]>([])
  const [service, setService] = useState('')
  const [version, setVersion] = useState('')
  const [env, setEnv] = useState('prod')
  const [error, setError] = useState('')
  const [saving, setSaving] = useState(false)

  const services = useMemo(
    () => [...new Set(releases.map(release => release.service_name))],
    [releases],
  )
  const versions = releases.filter(release => release.service_name === service)
  const liveShop = shopMetrics?.mode === 'LOCAL_LIVE'
  const visibleFleet = fleet

  useEffect(() => {
    if (!token || role !== 'admin') return
    let active = true
    void api('/api/fleet/releases', token)
      .then(body => {
        if (!active) return
        setReleases(body.items)
        const firstService = body.items[0]?.service_name ?? ''
        setService(current => current || firstService)
        setVersion(current => current || body.items[0]?.version || '')
      })
      .catch(e => {
        if (active) setError((e as Error).message)
      })
    return () => { active = false }
  }, [role, token])

  const refreshFleet = async () => {
    const body = await api('/api/fleet', token)
    onFleetUpdated(body.items)
  }

  const add = async (event: FormEvent) => {
    event.preventDefault()
    setSaving(true)
    setError('')
    try {
      await api('/api/fleet', token, {
        method: 'POST',
        body: JSON.stringify({ service, env, version }),
      })
      await refreshFleet()
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setSaving(false)
    }
  }

  const remove = async (item: FleetItem) => {
    if (!window.confirm(`Remove ${item.service}/${item.env}? Its run and deploy history will be kept.`)) {
      return
    }
    setSaving(true)
    setError('')
    try {
      await api(`/api/fleet/${encodeURIComponent(item.service)}/${encodeURIComponent(item.env)}`,
        token, { method: 'DELETE' })
      await refreshFleet()
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setSaving(false)
    }
  }

  return (
    <div className="panel fleet-panel">
      <div className="panel-title">
        <h2>Fleet</h2><span>{liveShop ? 'Local shop · observed' : 'Simulated demo services'}</span>
      </div>
      <section className="fleet-shop-evidence">
        <strong>payment-service / prod</strong>
        <span>
          {shopMetrics?.latest_probe_requests
            ? `${shopMetrics.latest_probe_failures} / ${shopMetrics.latest_probe_requests} failed`
            : shopMetrics?.shopper_requests
              ? `${shopMetrics.shopper_failures} / ${shopMetrics.shopper_requests} customer checkouts failed`
              : 'No real shop requests recorded yet'}
        </span>
        <small>
          {liveShop
            ? shopMetrics?.latest_probe_error_rate != null
              ? `${(shopMetrics.latest_probe_error_rate * 100).toFixed(2)}% from the latest ${shopMetrics.latest_probe_source} sample · release ${shopMetrics.release_sha?.slice(0, 12) ?? 'unknown'}`
              : 'No observed checkout sample. Run the fixed probe in the live shop.'
            : 'Live shop evidence is unavailable; this demo fleet is simulated.'}
        </small>
      </section>
      <details className="simulated-fleet" open={!liveShop}>
        <summary>{liveShop
          ? 'Simulated service fleet · separate demo data'
          : 'Manage simulated demo services'}</summary>
        <div className="fleet-simulated-label">
          This list is simulator-backed and is separate from the observed local shop above.
        </div>
        {visibleFleet.length === 0 && <p className="fleet-empty">No simulated services are in this demo fleet.</p>}
        {visibleFleet.map(item => (
          <article className="service" key={`${item.service}-${item.env}`}>
            <div>
              <strong>{item.service}</strong>
              <small>{item.env}</small>
            </div>
            <div className="metric"><span>Version</span><b>{item.current_version}</b></div>
            <div className="metric"><span>Replicas</span><b>{item.replicas}</b></div>
            <div className="metric"><span>Error rate</span><b>{(item.error_rate * 100).toFixed(1)}%</b></div>
            {role === 'admin' && (
              <button className="fleet-remove" onClick={() => void remove(item)}
                disabled={disabled || saving} aria-label={`Remove ${item.service} ${item.env}`}>
                Remove
              </button>
            )}
          </article>
        ))}
        {role === 'admin' && (
        <form className="fleet-add" onSubmit={event => void add(event)}>
          <strong>Add service environment</strong>
          <label>
            Service
            <select value={service} onChange={event => {
              const nextService = event.target.value
              setService(nextService)
              setVersion(releases.find(release => release.service_name === nextService)?.version ?? '')
            }} disabled={disabled || saving}>
              {services.map(name => <option key={name} value={name}>{name}</option>)}
            </select>
          </label>
          <label>
            Release
            <select value={version} onChange={event => setVersion(event.target.value)}
              disabled={disabled || saving}>
              {versions.map(release => (
                <option key={release.version} value={release.version}>
                  {release.version}{release.healthy ? ' (healthy)' : ' (unhealthy)'}
                </option>
              ))}
            </select>
          </label>
          <label>
            Environment
            <select value={env} onChange={event => setEnv(event.target.value)}
              disabled={disabled || saving}>
              <option value="prod">Production</option>
              <option value="staging">Staging</option>
            </select>
          </label>
          <button type="submit" disabled={disabled || saving || !service || !version}>
            Add to fleet
          </button>
        </form>
        )}
      </details>
      {error && <p className="fleet-error" role="alert">{error}</p>}
    </div>
  )
}
