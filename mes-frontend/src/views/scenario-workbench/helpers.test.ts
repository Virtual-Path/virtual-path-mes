import { describe, expect, it } from 'vitest'
import {
  extractErrorMessage,
  formatDateTime,
  formatScore,
  kpiLabelKey,
  mergedRunKpi,
  parseScenarioJsonInput,
  prettyJson,
  runKpiPreview,
  severityLabelKey,
  severityTagType,
  statusTagType,
} from './helpers'

describe('parseScenarioJsonInput', () => {
  it('accepts a JSON object and trims surrounding whitespace', () => {
    const result = parseScenarioJsonInput('  {"scenarioId":"s1","stations":[{"id":"st1"}]}  ')
    expect(result).toEqual({ ok: true, value: { scenarioId: 's1', stations: [{ id: 'st1' }] } })
  })

  it('reports empty or whitespace-only input', () => {
    expect(parseScenarioJsonInput('')).toEqual({ ok: false, kind: 'empty' })
    expect(parseScenarioJsonInput('   \n ')).toEqual({ ok: false, kind: 'empty' })
  })

  it('reports invalid JSON with a parser detail', () => {
    const result = parseScenarioJsonInput('{not-json')
    expect(result.ok).toBe(false)
    if (!result.ok) {
      expect(result.kind).toBe('invalid')
      expect(result.detail).toBeTruthy()
    }
  })

  it.each(['[1,2,3]', 'null', '"text"', '42', 'true'])('rejects non-object JSON: %s', (input) => {
    expect(parseScenarioJsonInput(input)).toEqual({ ok: false, kind: 'not-object' })
  })
})

describe('KPI label helpers', () => {
  it('maps known KPI keys to i18n keys and keeps unknown keys verbatim', () => {
    expect(kpiLabelKey('throughput')).toBe('吞吐量')
    expect(kpiLabelKey('cycle_time')).toBe('周期时间')
    expect(kpiLabelKey('on_time_delivery')).toBe('准时交付率')
    expect(kpiLabelKey('bottleneck_station')).toBe('瓶颈工位')
    expect(kpiLabelKey('custom_metric')).toBe('custom_metric')
    expect(kpiLabelKey('extra.deep.value')).toBe('extra.deep.value')
  })

  it('merges aggregate over kpis and previews the first entries', () => {
    const run = {
      aggregate: { throughput: 12.5, wip: 4, custom: 'x' },
      kpis: { throughput: 1, utilization: 0.8 },
    }
    expect(mergedRunKpi(run)).toEqual({ throughput: 12.5, utilization: 0.8, wip: 4, custom: 'x' })
    expect(runKpiPreview(run, 2).map((entry) => entry.key)).toEqual(['throughput', 'utilization'])
    expect(runKpiPreview(run)[0]).toEqual({ key: 'throughput', value: 12.5, formatted: '12.5' })
    expect(mergedRunKpi(null)).toEqual({})
    expect(runKpiPreview(undefined)).toEqual([])
  })

  it('formats optional scores', () => {
    expect(formatScore(88.5)).toBe('88.5')
    expect(formatScore(0)).toBe('0')
    expect(formatScore(undefined)).toBe('-')
    expect(formatScore(null)).toBe('-')
  })
})

describe('severity helpers', () => {
  it('maps severities to tag types and i18n keys', () => {
    expect(severityTagType('error')).toBe('danger')
    expect(severityTagType('warning')).toBe('warning')
    expect(severityTagType('info')).toBe('info')
    expect(severityTagType('custom')).toBe('info')
    expect(severityLabelKey('error')).toBe('错误')
    expect(severityLabelKey('warning')).toBe('警告')
    expect(severityLabelKey('info')).toBe('信息')
    expect(severityLabelKey('custom')).toBe('custom')
  })
})

describe('statusTagType', () => {
  it.each(['COMPLETED', 'success', 'done'])('treats %s as success', (status) => {
    expect(statusTagType(status)).toBe('success')
  })

  it.each(['FAILED', 'error', 'cancelled'])('treats %s as danger', (status) => {
    expect(statusTagType(status)).toBe('danger')
  })

  it('distinguishes active, waiting and unknown statuses', () => {
    expect(statusTagType('RUNNING')).toBe('primary')
    expect(statusTagType('QUEUED')).toBe('warning')
    expect(statusTagType('SOMETHING_ELSE')).toBe('info')
    expect(statusTagType('')).toBe('info')
    expect(statusTagType(undefined)).toBe('info')
  })
})

describe('formatDateTime', () => {
  it('returns a dash for empty values', () => {
    expect(formatDateTime('')).toBe('-')
    expect(formatDateTime(null)).toBe('-')
    expect(formatDateTime(undefined)).toBe('-')
  })

  it('formats a valid timestamp as YYYY-MM-DD HH:mm in local time', () => {
    const date = new Date(2026, 11, 1, 9, 5)
    expect(formatDateTime(date.toISOString())).toBe('2026-12-01 09:05')
  })

  it('returns unparseable values verbatim', () => {
    expect(formatDateTime('not-a-date')).toBe('not-a-date')
  })
})

describe('prettyJson / extractErrorMessage', () => {
  it('pretty prints JSON and tolerates undefined / circular values', () => {
    expect(prettyJson({ a: 1, b: [1, 2] })).toBe('{\n  "a": 1,\n  "b": [\n    1,\n    2\n  ]\n}')
    expect(prettyJson(undefined)).toBe('')
    const circular: Record<string, unknown> = {}
    circular.self = circular
    expect(prettyJson(circular)).toBe('[object Object]')
  })

  it('prefers response message fields, then Error.message, then the fallback', () => {
    const withResponse = Object.assign(new Error('Request failed (HTTP 500)'), {
      response: { data: { message: 'Backend exploded' } },
    })
    expect(extractErrorMessage(withResponse, 'fallback')).toBe('Backend exploded')
    expect(extractErrorMessage({ response: { data: { msg: 'msg field' } } }, 'fallback')).toBe('msg field')
    expect(extractErrorMessage({ response: { data: { detail: 'detail field' } } }, 'fallback')).toBe('detail field')
    expect(extractErrorMessage(new Error('plain error'), 'fallback')).toBe('plain error')
    expect(extractErrorMessage('a string', 'fallback')).toBe('fallback')
    expect(extractErrorMessage(null, 'fallback')).toBe('fallback')
    expect(extractErrorMessage(new Error('   '), 'fallback')).toBe('fallback')
  })
})
