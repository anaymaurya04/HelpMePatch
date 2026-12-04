export type PlanStep = {
  action: string
  params?: Record<string, unknown>
  guard?: { metric?: string; op?: string; value?: number } | null
}

export type ActionResult = Record<string, unknown>

const actionLabels: Record<string, string> = {
  correlate_changes: 'Look for a recent change linked to the incident',
  get_status: 'Check the service status',
  get_metrics: 'Measure errors and response time',
  get_shop_metrics: 'Read observed local shop request outcomes',
  list_deploys: 'Review recent releases',
  rollback: 'Roll back to a known version',
  rollback_shop: 'Restore the last verified local shop release',
  deploy: 'Deploy a version',
  scale: 'Change the number of service instances',
  post_status_update: 'Post an incident update',
  page_oncall: 'Notify the on-call engineer',
}

export function actionLabel(action: string, params: Record<string, unknown> = {}) {
  if (action === 'rollback' && params.targetVersion) {
    return `Roll back to ${String(params.targetVersion)}`
  }
  if (action === 'deploy' && params.targetVersion) {
    return `Deploy ${String(params.targetVersion)}`
  }
  if (action === 'scale' && params.replicas) {
    return `Set service instances to ${String(params.replicas)}`
  }
  return actionLabels[action] ?? action.replaceAll('_', ' ')
}

export function sourceLabel(source: string) {
  return source === 'GEMINI' ? 'Gemini planner' : 'Built-in planner'
}

export function verdictCopy(verdict: string | null) {
  switch (verdict) {
    case 'ALLOW':
      return 'Ready to run; live local actions use the managed demo shop.'
    case 'NEEDS_APPROVAL':
      return 'A higher-privilege demo role must approve before it can run.'
    case 'DENY':
      return 'Blocked by a safety rule. Review the plan before trying again.'
    default:
      return 'The backend is checking this plan.'
  }
}

export function formatRate(value: unknown) {
  if (typeof value !== 'number' || !Number.isFinite(value)) return 'unknown'
  return `${(value * 100).toFixed(1)}%`
}

export function planSummary(steps: PlanStep[]) {
  const rollback = steps.find(step =>
    step.action === 'rollback' || step.action === 'rollback_shop',
  )
  const reads = steps.some(step =>
    ['correlate_changes', 'get_status', 'get_metrics', 'get_shop_metrics',
      'list_deploys'].includes(step.action),
  )

  if (rollback) {
    if (rollback.action === 'rollback_shop') {
      return 'It reads proxy-observed checkout outcomes, restores the last verified local shop release, then runs 100 fresh mock checkouts.'
    }
    const target = rollback.params?.targetVersion
    const targetText = target ? ` to ${String(target)}` : ''
    const guard = rollback.guard
    const condition = guard?.metric === 'error_rate' && typeof guard.value === 'number'
      ? `, and only if the failure rate is above ${formatRate(guard.value)}`
      : ''
    return `${reads ? 'It first checks recent changes and service health, then' : 'It'} switches the simulated service${targetText}${condition}.`
  }
  if (reads) {
    return 'It gathers service health, error trends, and recent release information. These checks do not change the service.'
  }
  if (steps.some(step => step.action === 'deploy')) {
    return 'It changes the simulated service to the requested release, then checks whether the service is healthy.'
  }
  if (steps.some(step => step.action === 'scale')) {
    return 'It changes the number of simulated service instances, then checks the result.'
  }
  return 'The backend will validate this plan and show any required approval before it runs.'
}

export function resultSummary(action: string, result: ActionResult | null | undefined) {
  if (!result) return null

  if (action === 'correlate_changes' && typeof result.correlation === 'string') {
    return `${result.correlation} This timeline link is a clue, not proof of cause.`
  }
  if (action === 'get_status') {
    const current = result.current_version ? `Current release: ${String(result.current_version)}.` : ''
    const healthy = result.last_healthy_version
      ? ` Last known healthy release: ${String(result.last_healthy_version)}.`
      : ''
    const errors = typeof result.error_rate === 'number'
      ? ` Failure rate: ${formatRate(result.error_rate)}.`
      : ''
    const latency = typeof result.latency_ms === 'number'
      ? ` Response time: ${Math.round(result.latency_ms)} ms.`
      : ''
    return `${current}${healthy}${errors}${latency}`.trim() || null
  }
  if (action === 'get_metrics') {
    const current = typeof result.error_rate === 'number'
      ? `Current failure rate: ${formatRate(result.error_rate)}.`
      : ''
    const target = typeof result.target_error_rate === 'number'
      ? ` Expected rate for this release: ${formatRate(result.target_error_rate)}.`
      : ''
    const latency = typeof result.latency_ms === 'number'
      ? ` Response time: ${Math.round(result.latency_ms)} ms.`
      : ''
    return `${current}${target}${latency}`.trim() || null
  }
  if (action === 'get_shop_metrics') {
    const requests = Number(result.latest_probe_requests ?? result.shopper_requests ?? 0)
    const failures = Number(result.latest_probe_failures ?? result.shopper_failures ?? 0)
    const rate = result.latest_probe_error_rate ?? result.shopper_error_rate
    return requests > 0
      ? `Observed ${failures} failed checkouts out of ${requests} (${formatRate(rate)}).`
      : 'No shop checkout sample has been recorded yet.'
  }
  if (action === 'rollback_shop' && typeof result.release_sha === 'string') {
    return `The local shop is running release ${result.release_sha.slice(0, 12)}.`
  }
  if (action === 'list_deploys' && Array.isArray(result.deploys)) {
    const latest = result.deploys[0]
    if (!latest || typeof latest !== 'object') return 'No recent releases were found.'
    const deploy = latest as Record<string, unknown>
    const health = deploy.healthy === true ? 'marked healthy' : 'marked unhealthy'
    const version = deploy.version ? ` ${String(deploy.version)}` : ''
    return `Most recent recorded release${version} is ${health}.`
  }
  if (action === 'rollback' && result.version) {
    return `The simulated service switched to release ${String(result.version)}.`
  }
  if (action === 'deploy' && result.version) {
    return `The simulated service switched to release ${String(result.version)}.`
  }
  if (action === 'scale' && typeof result.replicas === 'number') {
    return `The simulated service now has ${result.replicas} instances.`
  }
  return null
}

export function fieldLabel(field: string) {
  switch (field) {
    case 'current_version': return 'Running release'
    case 'replicas': return 'Service instances'
    default: return field.replaceAll('_', ' ')
  }
}

export function changeValue(field: string, value: unknown) {
  if (field === 'error_rate') return formatRate(value)
  return value == null ? 'none' : String(value)
}

export function statusLabel(status: string) {
  switch (status) {
    case 'PENDING': return 'Waiting'
    case 'RUNNING': return 'In progress'
    case 'COMPENSATING': return 'Reversing a partial change'
    case 'SUCCEEDED': return 'Completed'
    case 'FAILED': return 'Failed'
    case 'SKIPPED': return 'Skipped'
    default: return status.replaceAll('_', ' ').toLowerCase()
  }
}

export function previewErrorLabel(error: string) {
  switch (error) {
    case 'GUARD_NOT_MET':
      return 'The safety condition was not met, so this change will not run.'
    case 'SKIPPED_BY_GUARD':
      return 'Skipped because an earlier safety condition was not met.'
    default:
      return error.replaceAll('_', ' ').toLowerCase()
  }
}
