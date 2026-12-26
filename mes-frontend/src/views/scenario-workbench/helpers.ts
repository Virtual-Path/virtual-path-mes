import { formatKpiValue, kpiEntries } from '@/api/scenario'
import type { SimKpi, SimRun } from '@/api/scenario'

/** Localised labels for well-known KPI keys; unknown keys fall back to the raw key. */
const KPI_LABEL_KEYS: Record<string, string> = {
  throughput: '吞吐量',
  utilization: '利用率',
  util: '利用率',
  wip: '在制品',
  cycleTime: '周期时间',
  cycle_time: '周期时间',
  leadTime: '交付周期',
  lead_time: '交付周期',
  onTimeDelivery: '准时交付率',
  on_time_delivery: '准时交付率',
  tardiness: '延误时间',
  makespan: '完工时间',
  bottleneck: '瓶颈工位',
  bottleneckStation: '瓶颈工位',
  bottleneck_station: '瓶颈工位',
}

/** i18n key for a KPI key (unknown keys are returned as-is). */
export function kpiLabelKey(key: string): string {
  return KPI_LABEL_KEYS[key] || key
}

/** Tag type for a normalised violation severity. */
export function severityTagType(severity: string): 'danger' | 'warning' | 'info' {
  if (severity === 'error') return 'danger'
  if (severity === 'warning') return 'warning'
  return 'info'
}

/** i18n key (or raw value) for a violation severity. */
export function severityLabelKey(severity: string): string {
  if (severity === 'error') return '错误'
  if (severity === 'warning') return '警告'
  if (severity === 'info') return '信息'
  return severity
}

/** Tag type for a simulation run / orchestrator status value. */
export function statusTagType(status: string | undefined | null): 'success' | 'danger' | 'warning' | 'info' | 'primary' {
  const value = String(status || '').toUpperCase()
  if (['COMPLETED', 'SUCCESS', 'SUCCEEDED', 'DONE', 'FINISHED', 'OK'].includes(value)) return 'success'
  if (['FAILED', 'FAILURE', 'ERROR', 'CANCELLED', 'CANCELED', 'TIMEOUT'].includes(value)) return 'danger'
  if (['RUNNING', 'IN_PROGRESS', 'ACTIVE'].includes(value)) return 'primary'
  if (['PENDING', 'QUEUED', 'SUBMITTED', 'WAITING'].includes(value)) return 'warning'
  return 'info'
}

/** Format an ISO timestamp as `YYYY-MM-DD HH:mm` (local time); invalid values are shown verbatim. */
export function formatDateTime(value: string | undefined | null): string {
  if (!value) return '-'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return String(value)
  const pad = (part: number) => String(part).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}

/** Pretty-print any JSON value for the viewer / copy action. */
export function prettyJson(value: unknown): string {
  if (value === undefined) return ''
  try {
    return JSON.stringify(value, null, 2) ?? String(value)
  } catch {
    return String(value)
  }
}

/** Extract a human-readable message from an API error, falling back to a translated default. */
export function extractErrorMessage(error: unknown, fallback: string): string {
  if (error && typeof error === 'object') {
    const candidate = error as {
      message?: unknown
      response?: { data?: { message?: unknown; msg?: unknown; detail?: unknown } }
    }
    const data = candidate.response?.data
    let fromResponse = ''
    if (data && typeof data === 'object') {
      if (typeof data.message === 'string' && data.message.trim()) fromResponse = data.message.trim()
      else if (typeof data.msg === 'string' && data.msg.trim()) fromResponse = data.msg.trim()
      else if (typeof data.detail === 'string' && data.detail.trim()) fromResponse = data.detail.trim()
    }
    if (fromResponse) return fromResponse
    if (typeof candidate.message === 'string' && candidate.message.trim()) return candidate.message.trim()
  }
  return fallback
}

export type ScenarioJsonParseResult =
  | { ok: true; value: Record<string, unknown> }
  | { ok: false; kind: 'empty' | 'invalid' | 'not-object'; detail?: string }

/** Parse pasted / uploaded scenario JSON. Only plain objects are accepted. */
export function parseScenarioJsonInput(input: string): ScenarioJsonParseResult {
  const source = String(input ?? '').trim()
  if (!source) return { ok: false, kind: 'empty' }
  let parsed: unknown
  try {
    parsed = JSON.parse(source)
  } catch (error) {
    return { ok: false, kind: 'invalid', detail: error instanceof Error ? error.message : String(error) }
  }
  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
    return { ok: false, kind: 'not-object' }
  }
  return { ok: true, value: parsed as Record<string, unknown> }
}

/** Primary KPI bag for a run: `aggregate` wins, `kpis` fills any missing keys. */
export function mergedRunKpi(run: Pick<SimRun, 'aggregate' | 'kpis'> | null | undefined): SimKpi {
  if (!run) return {}
  return { ...(run.kpis || {}), ...(run.aggregate || {}) }
}

/** Compact KPI preview rows for a run (used in the runs table). */
export function runKpiPreview(run: Pick<SimRun, 'aggregate' | 'kpis'> | null | undefined, limit = 3) {
  return kpiEntries(mergedRunKpi(run)).slice(0, limit)
}

/** Format an optional score for display. */
export function formatScore(score: number | undefined | null): string {
  if (score === undefined || score === null) return '-'
  return formatKpiValue(score)
}
