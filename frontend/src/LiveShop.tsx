import { useEffect, useState } from 'react'
import { api } from './api'
import type { ShopMetrics, ShopProduct, ShopRuntimeState } from './shopTypes'

type Props = {
  token: string
  role: string
  disabled: boolean
  onMetricsUpdated: (metrics: ShopMetrics) => void
}

type ShopResult = {
  status: number
  body: Record<string, unknown> | Array<Record<string, unknown>>
  module: string | null
}

export function LiveShop({ token, role, disabled, onMetricsUpdated }: Props) {
  const [state, setState] = useState<ShopRuntimeState | null>(null)
  const [products, setProducts] = useState<ShopProduct[]>([])
  const [email, setEmail] = useState('judge@example.test')
  const [shopToken, setShopToken] = useState('')
  const [lastOrder, setLastOrder] = useState<Record<string, unknown> | null>(null)
  const [probe, setProbe] = useState<{ requests: number; failures: number; error_rate: number } | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')

  const refresh = async () => {
    const result = await api('/api/shop/state', token) as ShopRuntimeState
    setState(result)
    onMetricsUpdated(result.metrics)
  }

  useEffect(() => {
    if (!token) return
    let active = true
    const load = async () => {
      try {
        const [shopState, productResponse] = await Promise.all([
          api('/api/shop/state', token) as Promise<ShopRuntimeState>,
          fetchShop('/api/shop/products', token),
        ])
        if (!active) return
        setState(shopState)
        onMetricsUpdated(shopState.metrics)
        if (productResponse.status >= 400) {
          throw new Error(`Shop catalogue returned HTTP ${productResponse.status}`)
        }
        setProducts(productResponse.body as ShopProduct[])
      } catch (e) {
        if (active) setError((e as Error).message)
      }
    }
    void load()
    const timer = window.setInterval(() => {
      void api('/api/shop/state', token)
        .then((result: ShopRuntimeState) => {
          if (!active) return
          setState(result)
          onMetricsUpdated(result.metrics)
        })
        .catch(e => {
          if (active) setError((e as Error).message)
        })
    }, 5000)
    return () => {
      active = false
      window.clearInterval(timer)
    }
  }, [token, onMetricsUpdated])

  const checkout = async (product: ShopProduct) => {
    setBusy(true)
    setError('')
    setNotice('')
    try {
      let activeShopToken = shopToken
      if (!activeShopToken) {
        const login = await fetchShop('/api/shop/login', token, {
          method: 'POST',
          body: JSON.stringify({ email }),
        })
        if (login.status >= 400 || typeof login.body !== 'object'
          || !('token' in login.body) || typeof login.body.token !== 'string') {
          throw new Error(`Demo login failed (HTTP ${login.status})`)
        }
        activeShopToken = login.body.token
        setShopToken(activeShopToken)
      }
      const result = await fetchShop('/api/shop/orders', token, {
        method: 'POST',
        headers: { 'X-Shop-Token': activeShopToken },
        body: JSON.stringify({ items: [{ sku: product.sku, qty: 1 }] }),
      })
      if (result.status >= 400) {
        const message = result.body && !Array.isArray(result.body)
          && typeof result.body.error === 'string' ? result.body.error : 'Payment did not complete'
        throw new Error(`${message} (HTTP ${result.status}; ${result.module ?? 'shop'} module)`)
      }
      if (Array.isArray(result.body)) throw new Error('Unexpected order response')
      setLastOrder(result.body)
      setNotice(`Order ${String(result.body.id)} completed with ${String(result.body.status)}.`)
      await refresh()
    } catch (e) {
      setError((e as Error).message)
      await refresh().catch(() => undefined)
    } finally {
      setBusy(false)
    }
  }

  const runProbe = async () => {
    setBusy(true)
    setError('')
    setNotice('')
    try {
      const result = await api('/api/shop/probe', token, {
        method: 'POST',
        body: JSON.stringify({}),
      })
      setProbe(result)
      await refresh()
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  const resetIncident = async () => {
    setBusy(true)
    setError('')
    setNotice('')
    try {
      await api('/api/shop/reset', token, { method: 'POST', body: JSON.stringify({}) })
      setShopToken('')
      setLastOrder(null)
      setProbe(null)
      setNotice('The fixed demo payment incident is active again.')
      await refresh()
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  const metrics = state?.metrics

  return (
    <section className="shop-page">
      <div className="shop-hero">
        <div>
          <span className="eyebrow">LOCAL MOCK STORE · NO REAL PAYMENTS</span>
          <h1>HelpMePatch Shop</h1>
          <p>Place mock orders, observe the payment module, then use the operations console to recover it.</p>
        </div>
        <div className="shop-runtime">
          <span className={state?.running ? 'health-pill unhealthy' : 'health-pill'}>
            {state?.running ? 'Local shop running' : state?.mode ?? 'Connecting'}
          </span>
          <small>Active release</small>
          <code>{shortSha(state?.release_sha)}</code>
          <small>Last verified healthy</small>
          <code>{shortSha(state?.last_healthy_sha)}</code>
        </div>
      </div>

      <div className="shop-toolbar">
        <label>
          Demo customer email
          <input value={email} onChange={event => setEmail(event.target.value)}
            disabled={busy || Boolean(shopToken)} />
        </label>
        <div className="shop-actions">
          <button className="secondary" onClick={() => void runProbe()}
            disabled={disabled || busy || !state?.running}>
            Run fixed 100-check probe
          </button>
          {role === 'admin' && (
            <button className="shop-reset" onClick={() => void resetIncident()}
              disabled={disabled || busy || !state?.running}>
              Reset demo incident
            </button>
          )}
        </div>
      </div>

      <div className="shop-layout">
        <section className="shop-products">
          <div className="shop-section-heading">
            <h2>Storefront</h2><span>Auth · Order · Payment modules</span>
          </div>
          {products.map(product => (
            <article className="shop-product" key={product.sku}>
              <div className="product-icon">{product.sku.split('-')[0].slice(0, 1)}</div>
              <div className="product-info">
                <small>{product.sku}</small>
                <strong>{product.name}</strong>
                <span>${(product.priceCents / 100).toFixed(2)}</span>
              </div>
              <button onClick={() => void checkout(product)} disabled={disabled || busy || !state?.running}>
                Place mock order
              </button>
            </article>
          ))}
          {products.length === 0 && (
            <p className="shop-empty">The local shop catalogue is not available yet.</p>
          )}
          {lastOrder && (
            <div className="shop-order-result">
              <strong>Latest order #{String(lastOrder.id)}</strong>
              <span>{String(lastOrder.status)} · ${(Number(lastOrder.totalCents ?? 0) / 100).toFixed(2)}</span>
              <small>Release {shortSha(typeof lastOrder.release === 'string' ? lastOrder.release : null)}</small>
            </div>
          )}
        </section>

        <aside className="shop-evidence">
          <div className="shop-section-heading"><h2>Observed payment evidence</h2><span>Proxy-recorded</span></div>
          <div className="shop-evidence-row">
            <span>Latest fixed sample</span>
            <strong>{probe
              ? `${probe.failures} / ${probe.requests} (${formatRate(probe.error_rate)})`
              : metrics?.latest_probe_requests
                ? `${metrics.latest_probe_failures} / ${metrics.latest_probe_requests} (${formatRate(metrics.latest_probe_error_rate)})`
                : 'No probe sample yet'}</strong>
          </div>
          <div className="shop-evidence-row">
            <span>Customer checkouts observed</span>
            <strong>{metrics ? `${metrics.shopper_failures} failed / ${metrics.shopper_requests}` : 'Loading'}</strong>
          </div>
          <p>Failure rate is calculated from HTTP checkout outcomes: failed responses ÷ observed checkout requests.</p>
          {probe && <p className={probe.failures ? 'shop-warning' : 'shop-success'}>
            Probe finished: {probe.failures} failures in {probe.requests} consecutive mock checkouts.
          </p>}
          {notice && <p className="shop-success" role="status">{notice}</p>}
          {error && <p className="shop-error" role="alert">{error}</p>}
          <button className="shop-plan-link" onClick={() => {
            window.history.pushState({}, '', '/')
            window.dispatchEvent(new PopStateEvent('popstate'))
          }}>
            Open HelpMePatch operations
          </button>
        </aside>
      </div>
    </section>
  )
}

async function fetchShop(path: string, token: string, options: RequestInit = {}): Promise<ShopResult> {
  const response = await fetch(path, {
    ...options,
    headers: {
      Authorization: `Bearer ${token}`,
      ...(options.body ? { 'Content-Type': 'application/json' } : {}),
      ...options.headers,
    },
  })
  const body = await response.json().catch(() => ({}))
  return {
    status: response.status,
    body,
    module: response.headers.get('X-Shop-Module'),
  }
}

function shortSha(value: string | null | undefined) {
  return value ? value.slice(0, 12) : 'not recorded'
}

function formatRate(value: number | null) {
  return value == null ? 'no data' : `${(value * 100).toFixed(2)}%`
}
