import { describe, expect, it } from 'vitest'
import {
  actionLabel,
  formatRate,
  planSummary,
  previewErrorLabel,
  resultSummary,
} from './demoCopy'

describe('plain-language demo explanations', () => {
  it('describes the rollback target and its error-rate guard', () => {
    const steps = [{
      action: 'rollback',
      params: { targetVersion: 'v1.0.4' },
      guard: { metric: 'error_rate', op: 'GT', value: 0.02 },
    }]

    expect(actionLabel('rollback', steps[0].params)).toBe('Roll back to v1.0.4')
    expect(planSummary(steps)).toContain('only if the failure rate is above 2.0%')
  })

  it('formats service investigation results for a non-technical audience', () => {
    expect(resultSummary('correlate_changes', {
      correlation: 'Errors began after v1.0.5 (unhealthy). Last healthy version: v1.0.4.',
    })).toContain('clue, not proof of cause')
    expect(formatRate(0.06)).toBe('6.0%')
  })

  it('does not expose internal guard codes in the dry-run preview', () => {
    expect(previewErrorLabel('GUARD_NOT_MET'))
      .toBe('The safety condition was not met, so this change will not run.')
  })
})
