export type FleetItem = {
  service: string
  env: string
  current_version: string
  last_healthy_version: string | null
  replicas: number
  deploy_frozen: boolean
  error_rate: number
  latency_ms: number
}
