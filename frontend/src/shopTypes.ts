export type ShopMetrics = {
  mode: string
  running: boolean
  release_sha: string | null
  last_healthy_sha: string | null
  shopper_requests: number
  shopper_failures: number
  shopper_error_rate: number | null
  latest_probe_requests: number
  latest_probe_failures: number
  latest_probe_error_rate: number | null
  latest_probe_source: string | null
  latest_probe_at: string | null
}

export type ShopProduct = {
  sku: string
  name: string
  priceCents: number
}

export type ShopRuntimeState = {
  mode: string
  running: boolean
  release_sha: string | null
  last_healthy_sha: string | null
  base_url: string | null
  metrics: ShopMetrics
}
