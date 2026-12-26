import request from './index'

/**
 * Scenario Workbench API (M4).
 *
 * Simulation service (through the MES gateway, composed on top of `request.baseURL`):
 *   /sim/v1/scenarios, /sim/v1/scenarios/{id}, /sim/v1/scenarios/{id}/validate,
 *   /sim/v1/scenarios/{id}/snapshots, /sim/v1/sim-runs, /sim/v1/comparisons
 * AI orchestrator (through the MES gateway):
 *   /ai/orchestrator/scenarios:generate, /ai/orchestrator/runs
 *
 * Backends are still evolving, so every response goes through a tolerant
 * normaliser: bare arrays, `{ items }`, `{ data }`, `{ runs }` wrappers and
 * camelCase/snake_case field names are all accepted.
 */

/* ==================== Types ==================== */

export type ScenarioPayload = Record<string, unknown>

export interface ScenarioSummary {
  scenarioId: string
  name: string
  description?: string
  version?: string
  stationCount: number
  productCount: number
  orderCount: number
  createdAt?: string
  updatedAt?: string
  raw?: Record<string, unknown>
}

export interface ScenarioDetail extends ScenarioSummary {
  /** Full scenario document as returned by the backend (pretty-printed by the JSON viewer). */
  definition: Record<string, unknown>
}

export interface Violation {
  code: string
  severity: string
  message: string
  entityIds: string[]
  fixHint?: string
}

export interface ValidationSummary {
  errorCount?: number
  warningCount?: number
  infoCount?: number
  total?: number
  [key: string]: unknown
}

export interface ValidationResult {
  schemaVersion?: string
  scenarioId: string
  valid: boolean
  violations: Violation[]
  summary?: ValidationSummary
  raw?: Record<string, unknown>
}

export interface SnapshotSummary {
  snapshotId: string
  scenarioId?: string
  label: string
  version?: string
  createdAt?: string
  raw?: Record<string, unknown>
}

/**
 * Simulation KPI bag. Known keys are documented for convenience only: the UI
 * renders every key generically, so unknown backend metrics are never dropped.
 */
export interface SimKpi {
  throughput?: number
  utilization?: number
  wip?: number
  cycleTime?: number
  leadTime?: number
  onTimeDelivery?: number
  tardiness?: number
  makespan?: number
  bottleneck?: string
  [key: string]: unknown
}

export interface KpiEntry {
  key: string
  value: unknown
  formatted: string
}

export interface SimRun {
  runId: string
  scenarioId: string
  status: string
  seeds: number[]
  aggregate: SimKpi
  kpis: SimKpi
  eventLogRefs: string[]
  label?: string
  createdAt?: string
  raw?: Record<string, unknown>
}

export interface SubmitSimRunPayload {
  scenarioId: string
  seeds?: number[]
  detail?: boolean | string | Record<string, unknown>
}

export interface GenerateScenarioPayload {
  goal: string
  baseScenarioId?: string
  variants?: number
  seeds?: number[]
  saveSnapshot?: boolean
}

export type DeltaDirection = 'up' | 'down' | 'flat' | 'none'

export interface OrchestratorCandidate {
  scenarioId: string
  name?: string
  valid: boolean
  violations: Violation[]
  runId?: string
  kpis: SimKpi
  score?: number
  rank?: number
  recommended: boolean
  raw?: Record<string, unknown>
}

export interface OrchestratorResult {
  runId: string
  traceRef?: string
  recommended?: string
  candidates: OrchestratorCandidate[]
  status?: string
  goal?: string
  createdAt?: string
  /** Whether the orchestration run trace has been approved (`POST /ai/orchestrator/runs/{runId}/approve`). */
  approved?: boolean
  approvedAt?: string
  approvedBy?: string
  raw?: Record<string, unknown>
}

export interface ComparisonRun {
  runId: string
  scenarioId?: string
  label?: string
  status?: string
  seeds: number[]
  kpis: SimKpi
  raw?: Record<string, unknown>
}

export interface StationUtilization {
  stationId: string
  name?: string
  /** Utilization per run, aligned with `ComparisonResult.runs` (null when not reported). */
  values: Array<number | null>
}

export interface ComparisonCell {
  runId: string
  raw: unknown
  formatted: string
  numeric: number | null
}

export interface ComparisonDelta {
  key: string
  baseRunId: string
  runId: string
  absolute: number | null
  percent: number | null
  direction: DeltaDirection
}

export interface ComparisonRow {
  key: string
  values: ComparisonCell[]
  /** Delta vs the first (base) run; index 0 is always null. */
  deltas: Array<ComparisonDelta | null>
}

export interface ComparisonResult {
  runs: ComparisonRun[]
  stations: StationUtilization[]
  deltas?: unknown
  raw?: Record<string, unknown>
}

export interface ComparisonRowInput {
  runId: string
  kpis?: Record<string, unknown> | null
  aggregate?: Record<string, unknown> | null
}

/* ==================== Primitive guards ==================== */

function isRecord(value: unknown): value is Record<string, unknown> {
  return !!value && typeof value === 'object' && !Array.isArray(value)
}

function hasValue(value: unknown): boolean {
  if (value === undefined || value === null) return false
  if (typeof value === 'string') return value.trim() !== ''
  return true
}

function pick<T = unknown>(obj: Record<string, unknown> | null | undefined, ...keys: string[]): T | undefined {
  if (!obj) return undefined
  for (const key of keys) {
    const value = obj[key]
    if (hasValue(value)) return value as T
  }
  return undefined
}

function text(value: unknown): string {
  if (typeof value === 'string') return value.trim()
  if (typeof value === 'number' && Number.isFinite(value)) return String(value)
  return ''
}

function num(value: unknown): number | undefined {
  if (typeof value === 'number') return Number.isFinite(value) ? value : undefined
  if (typeof value === 'string' && value.trim() !== '') {
    const parsed = Number(value)
    return Number.isFinite(parsed) ? parsed : undefined
  }
  return undefined
}

/**
 * Unwrap common gateway envelopes (`{ data: {...} }`, `{ result: {...} }`, ...)
 * until the object exposes one of the marker keys. Returns `{}` when neither a
 * marker nor an unwrappable payload object is found (e.g. an empty ack body).
 */
function unwrapEnvelope(raw: unknown, payloadKeys: string[], markers: string[]): Record<string, unknown> {
  let current: unknown = raw
  for (let depth = 0; depth < 4; depth++) {
    if (!isRecord(current)) return {}
    const obj = current
    if (markers.some((key) => obj[key] !== undefined && obj[key] !== null)) return obj
    let next: unknown
    for (const key of payloadKeys) {
      if (isRecord(obj[key])) {
        next = obj[key]
        break
      }
    }
    if (!isRecord(next)) return {}
    current = next
  }
  return isRecord(current) ? current : {}
}

/* ==================== List normalisation ==================== */

const LIST_KEYS = ['items', 'data', 'value', 'records', 'results', 'list']

/**
 * Normalise list payloads into a plain array. Accepts a raw array, `{ items }`,
 * `{ data }`, `{ value }`, `{ data: { items } }` and service-specific wrapper
 * keys passed via `extraKeys`.
 */
export function toArray<T = unknown>(payload: unknown, extraKeys: string[] = [], depth = 0): T[] {
  if (Array.isArray(payload)) return payload as T[]
  if (!isRecord(payload) || depth > 3) return []
  const keys = [...extraKeys, ...LIST_KEYS]
  for (const key of keys) {
    const value = payload[key]
    if (Array.isArray(value)) return value as T[]
    if (isRecord(value)) {
      const nested = toArray<T>(value, extraKeys, depth + 1)
      if (nested.length) return nested
    }
  }
  return []
}

/* ==================== Scenario normalisation ==================== */

function countFromSources(sources: Record<string, unknown>[], arrayKeys: string[], countKeys: string[]): number {
  for (const key of countKeys) {
    for (const source of sources) {
      const value = num(source[key])
      if (value !== undefined) return value
    }
  }
  for (const key of arrayKeys) {
    for (const source of sources) {
      const value = source[key]
      if (Array.isArray(value)) return value.length
      const direct = num(value)
      if (direct !== undefined) return direct
      if (isRecord(value)) {
        const nested = toArray(value)
        if (nested.length) return nested.length
        const keys = Object.keys(value)
        if (keys.length) return keys.length
      }
    }
  }
  return 0
}

function countZonesStations(source: Record<string, unknown>): number {
  const zones = source.zones
  if (!Array.isArray(zones)) return 0
  let total = 0
  for (const zone of zones) {
    if (!isRecord(zone) || !Array.isArray(zone.lines)) continue
    for (const line of zone.lines) {
      if (isRecord(line) && Array.isArray(line.stations)) total += line.stations.length
    }
  }
  return total
}

export function normalizeScenario(raw: unknown, fallbackId = ''): ScenarioSummary {
  const src = isRecord(raw) ? raw : {}
  const nestedCandidates = [src.definition, src.scenario, src.content, src.spec, src.payload, src.meta, src.stats]
  const sources: Record<string, unknown>[] = [src]
  for (const candidate of nestedCandidates) {
    if (isRecord(candidate)) sources.push(candidate)
  }
  const scenarioId =
    text(pick(src, 'scenarioId', 'scenario_id', 'id', 'code', 'key')) ||
    text(pick(sources[1], 'scenarioId', 'scenario_id', 'id')) ||
    fallbackId
  const name =
    text(pick(src, 'name', 'scenarioName', 'scenario_name', 'title', 'label')) ||
    text(pick(sources[1], 'name', 'title', 'label')) ||
    scenarioId
  const countSources = sources
  // Real Scenario v1 documents nest stations under zones[].lines[].stations[]; the list endpoint
  // sends a flat numeric `stations` count instead. Prefer explicit/flat counts, fall back to nesting.
  const flatStationCount = countFromSources(
    countSources,
    ['stations', 'workstations', 'workstationList', 'workstation_list', 'stationList', 'station_list', 'resources'],
    ['stationCount', 'station_count', 'stationsCount', 'stations_count', 'workstationCount', 'workstation_count', 'workstationsCount'],
  )
  let nestedStationCount = 0
  for (const source of countSources) {
    const count = countZonesStations(source)
    if (count > 0) {
      nestedStationCount = count
      break
    }
  }
  const summary: ScenarioSummary = {
    scenarioId,
    name,
    description: text(pick(src, 'description', 'desc', 'summary', 'remark')) || text(pick(sources[1], 'description', 'desc')) || undefined,
    version: text(pick(src, 'version', 'schemaVersion', 'schema_version')) || text(pick(sources[1], 'version', 'schemaVersion', 'schema_version')) || undefined,
    stationCount: flatStationCount || nestedStationCount,
    productCount: countFromSources(
      countSources,
      ['products', 'productList', 'product_list', 'productModels', 'product_models'],
      ['productCount', 'product_count', 'productsCount', 'products_count'],
    ),
    orderCount: countFromSources(
      countSources,
      ['orders', 'orderList', 'order_list', 'demandOrders', 'demand_orders', 'demands'],
      ['orderCount', 'order_count', 'ordersCount', 'orders_count'],
    ),
    createdAt: text(pick(src, 'createdAt', 'created_at', 'createTime', 'create_time', 'created')) || undefined,
    updatedAt: text(pick(src, 'updatedAt', 'updated_at', 'updateTime', 'update_time', 'modifiedAt', 'updated')) || undefined,
    raw: isRecord(raw) ? src : undefined,
  }
  return summary
}

export function normalizeScenarios(raw: unknown): ScenarioSummary[] {
  return toArray<unknown>(raw, ['scenarios']).map((item, index) => normalizeScenario(item, `scenario-${index + 1}`))
}

export function normalizeScenarioDetail(raw: unknown, fallbackId = ''): ScenarioDetail {
  const src = unwrapEnvelope(
    raw,
    ['scenario', 'data', 'item', 'result'],
    ['scenarioId', 'scenario_id', 'id', 'name', 'stations', 'products', 'orders', 'definition', 'resources', 'demands'],
  )
  const summary = normalizeScenario(src, fallbackId)
  return { ...summary, definition: src }
}

function fallbackScenarioId(payload: ScenarioPayload): string {
  return text(pick(payload, 'scenarioId', 'scenario_id', 'id', 'name'))
}

/* ==================== Validation / snapshot normalisation ==================== */

export function normalizeSeverity(value: unknown): string {
  const raw = text(value).toLowerCase()
  if (!raw) return 'error'
  if (['error', 'err', 'fatal', 'critical', 'blocker', 'blocking', 'high'].includes(raw)) return 'error'
  if (['warning', 'warn', 'medium', 'major'].includes(raw)) return 'warning'
  if (['info', 'information', 'notice', 'low', 'hint'].includes(raw)) return 'info'
  return raw
}

export function normalizeViolation(raw: unknown): Violation {
  const src = isRecord(raw) ? raw : {}
  const entityRaw = pick(src, 'entityIds', 'entity_ids', 'entities', 'entityId', 'entity_id', 'entity', 'stationIds', 'station_ids', 'orderIds', 'order_ids')
  let entityIds: string[] = []
  if (Array.isArray(entityRaw)) {
    entityIds = entityRaw.map((item) => text(item)).filter(Boolean)
  } else if (hasValue(entityRaw) && !isRecord(entityRaw)) {
    entityIds = [text(entityRaw)]
  }
  const fixHint = text(pick(src, 'fixHint', 'fix_hint', 'hint', 'suggestion', 'remediation'))
  return {
    code: text(pick(src, 'code', 'rule', 'ruleCode', 'rule_code', 'ruleId', 'rule_id', 'id')) || 'UNKNOWN',
    severity: normalizeSeverity(pick(src, 'severity', 'level')),
    message: text(pick(src, 'message', 'msg', 'detail', 'description')),
    entityIds,
    fixHint: fixHint || undefined,
  }
}

export function normalizeValidation(raw: unknown, fallbackScenarioId = ''): ValidationResult {
  const src = unwrapEnvelope(
    raw,
    ['validation', 'result', 'data', 'item'],
    ['valid', 'isValid', 'is_valid', 'violations', 'issues', 'scenarioId', 'scenario_id', 'schemaVersion', 'schema_version'],
  )
  const rawViolations = pick(src, 'violations', 'issues', 'problems')
  const list = Array.isArray(rawViolations) ? rawViolations : isRecord(rawViolations) ? toArray(rawViolations) : []
  const violations = list.map((item) => normalizeViolation(item))
  let explicitValid: boolean | undefined
  if (typeof src.valid === 'boolean') explicitValid = src.valid
  else if (typeof src.isValid === 'boolean') explicitValid = src.isValid
  else if (typeof src.is_valid === 'boolean') explicitValid = src.is_valid
  const valid = explicitValid ?? !violations.some((item) => item.severity === 'error')
  const summaryRaw = pick(src, 'summary', 'stats')
  return {
    schemaVersion: text(pick(src, 'schemaVersion', 'schema_version', 'version')) || undefined,
    scenarioId: text(pick(src, 'scenarioId', 'scenario_id')) || fallbackScenarioId,
    valid,
    violations,
    summary: isRecord(summaryRaw) ? normalizeValidationSummary(summaryRaw) : undefined,
    raw: src,
  }
}

/** Sim sends `{ errors, warnings, infos }`; the UI types also use `errorCount/warningCount/infoCount/total`. */
function normalizeValidationSummary(raw: Record<string, unknown>): ValidationSummary {
  const summary = { ...raw } as ValidationSummary
  const errors = num(pick(raw, 'errorCount', 'errors'))
  const warnings = num(pick(raw, 'warningCount', 'warnings'))
  const infos = num(pick(raw, 'infoCount', 'infos'))
  if (errors !== undefined) summary.errorCount = errors
  if (warnings !== undefined) summary.warningCount = warnings
  if (infos !== undefined) summary.infoCount = infos
  const total = num(raw.total)
  summary.total = total !== undefined ? total : (errors ?? 0) + (warnings ?? 0) + (infos ?? 0)
  return summary
}

export function normalizeSnapshot(raw: unknown, fallbackScenarioId = '', fallbackIndex = 0, fallbackLabel = ''): SnapshotSummary {
  const src = unwrapEnvelope(raw, ['snapshot', 'data', 'item', 'result'], ['snapshotId', 'snapshot_id', 'id', 'label', 'createdAt', 'created_at', 'version'])
  const label = text(pick(src, 'label', 'name', 'comment', 'message')) || fallbackLabel || text(pick(src, 'snapshotId', 'snapshot_id', 'id', 'version'))
  const snapshotId = text(pick(src, 'snapshotId', 'snapshot_id', 'id', 'version')) || label || `snapshot-${fallbackIndex + 1}`
  return {
    snapshotId,
    scenarioId: text(pick(src, 'scenarioId', 'scenario_id')) || fallbackScenarioId || undefined,
    label: label || snapshotId,
    version: text(pick(src, 'version', 'schemaVersion', 'schema_version')) || undefined,
    createdAt: text(pick(src, 'createdAt', 'created_at', 'createTime', 'create_time', 'created', 'timestamp')) || undefined,
    raw: isRecord(raw) ? src : undefined,
  }
}

export function normalizeSnapshots(raw: unknown, scenarioId = ''): SnapshotSummary[] {
  return toArray<unknown>(raw, ['snapshots']).map((item, index) => normalizeSnapshot(item, scenarioId, index))
}

/* ==================== KPI helpers ==================== */

const KPI_WRAPPER_KEYS = ['kpis', 'kpi', 'metrics', 'aggregate', 'aggregates', 'summary', 'stats', 'values']

/**
 * Native virtual-path-sim `KpiAggregate` embeds per-station aggregates (`stations[]`) and kernel
 * diagnostics (`warnings[]`). They are run details (stations get their own comparison table), not
 * scalar KPI card entries, so they are kept in `raw` only.
 */
const STRUCTURAL_KPI_KEYS = ['stations', 'warnings']

function stripStructuralKpiFields(kpi: SimKpi): SimKpi {
  const out: SimKpi = {}
  for (const [key, value] of Object.entries(kpi)) {
    if (STRUCTURAL_KPI_KEYS.includes(key)) continue
    out[key] = value
  }
  return out
}

function isEmptyContainer(value: unknown): boolean {
  return (isRecord(value) && Object.keys(value).length === 0) || (Array.isArray(value) && value.length === 0)
}

/**
 * Normalise a KPI bag from an object, `{ kpis: {...} }` wrapper, or a list of
 * `{ key, value }` entries. Unknown keys are preserved verbatim.
 */
export function normalizeKpi(raw: unknown, depth = 0): SimKpi {
  if (Array.isArray(raw)) {
    const out: SimKpi = {}
    for (const item of raw) {
      if (!isRecord(item)) continue
      const key = text(pick(item, 'key', 'name', 'metric', 'code', 'id'))
      const value = pick(item, 'value', 'val', 'amount', 'metricValue', 'metric_value')
      if (key && value !== undefined) out[key] = value
    }
    return out
  }
  if (!isRecord(raw)) return {}
  const entries = Object.entries(raw).filter(([, value]) => value !== undefined)
  const nonWrapper = entries.filter(([key]) => !KPI_WRAPPER_KEYS.includes(key))
  if (depth < 2 && nonWrapper.length === 0) {
    for (const key of KPI_WRAPPER_KEYS) {
      const inner = raw[key]
      if ((isRecord(inner) && Object.keys(inner).length) || (Array.isArray(inner) && inner.length)) {
        return normalizeKpi(inner, depth + 1)
      }
    }
  }
  const result: SimKpi = {}
  for (const [key, value] of entries) {
    if (KPI_WRAPPER_KEYS.includes(key) && isEmptyContainer(value)) continue
    result[key] = value
  }
  return result
}

/**
 * Format an arbitrary KPI value for display. Numbers are rounded to at most 4
 * decimals, arrays are joined, nullish values become `-`.
 */
export function formatKpiValue(value: unknown): string {
  if (value === null || value === undefined || value === '') return '-'
  if (typeof value === 'number') {
    if (!Number.isFinite(value)) return '-'
    if (Number.isInteger(value)) return String(value)
    return String(Number(value.toFixed(4)) + 0)
  }
  if (typeof value === 'boolean') return value ? 'true' : 'false'
  if (typeof value === 'string') return value
  if (Array.isArray(value)) return value.map((item) => formatKpiValue(item)).join(', ')
  try {
    return JSON.stringify(value) ?? String(value)
  } catch {
    return String(value)
  }
}

/**
 * Flatten a KPI bag into display rows. Nested wrapper objects (`kpis`, `metrics`,
 * `aggregate`, ...) are inlined, other nested objects use dotted keys.
 */
export function kpiEntries(kpi: SimKpi | Record<string, unknown> | null | undefined, prefix = '', depth = 0): KpiEntry[] {
  if (!isRecord(kpi) || depth > 4) return []
  const rows: KpiEntry[] = []
  for (const [key, value] of Object.entries(kpi)) {
    if (value === undefined) continue
    if (isRecord(value)) {
      const nestedPrefix = prefix === '' && KPI_WRAPPER_KEYS.includes(key) ? '' : `${prefix}${key}.`
      rows.push(...kpiEntries(value, nestedPrefix, depth + 1))
      continue
    }
    rows.push({ key: `${prefix}${key}`, value: value ?? null, formatted: formatKpiValue(value) })
  }
  return rows
}

/* ==================== Sim run normalisation ==================== */

function normalizeSeeds(raw: unknown): number[] {
  if (Array.isArray(raw)) return raw.map((item) => num(item)).filter((item): item is number => item !== undefined)
  if (typeof raw === 'string' && /[,\s;]/.test(raw)) {
    return raw
      .split(/[,\s;]+/)
      .map((item) => num(item))
      .filter((item): item is number => item !== undefined)
  }
  const single = num(raw)
  return single === undefined ? [] : [single]
}

function normalizeEventLogRefs(raw: unknown): string[] {
  if (!Array.isArray(raw)) return []
  return raw
    .map((item) => {
      if (typeof item === 'string') return item.trim()
      if (isRecord(item)) {
        return (
          text(pick(item, 'href', 'url', 'path', 'ref', 'file', 'id', 'key', 'eventLogRef', 'event_log_ref')) ||
          (() => {
            try {
              return JSON.stringify(item)
            } catch {
              return ''
            }
          })()
        )
      }
      return text(item)
    })
    .filter(Boolean)
}

export function normalizeSimRun(raw: unknown): SimRun {
  const src = unwrapEnvelope(
    raw,
    ['run', 'result', 'data', 'item'],
    ['runId', 'run_id', 'id', 'scenarioId', 'scenario_id', 'aggregate', 'kpis', 'kpi', 'status', 'eventLogRefs', 'event_log_refs'],
  )
  const scenarioRaw = src.scenario
  const scenarioId =
    text(pick(src, 'scenarioId', 'scenario_id')) ||
    (isRecord(scenarioRaw) ? text(pick(scenarioRaw, 'scenarioId', 'scenario_id', 'id')) : text(scenarioRaw))
  // Real SimRunRecord: `kpis` is the per-seed list (not a KPI bag) and `aggregate` is the scalar
  // KPI object; `normalizeKpi` yields {} for the per-seed list, so aggregate fills kpis below.
  let aggregate = stripStructuralKpiFields(normalizeKpi(pick(src, 'aggregate', 'aggregates', 'metrics', 'summary', 'stats')))
  let kpis = stripStructuralKpiFields(normalizeKpi(pick(src, 'kpis', 'kpi')))
  if (!Object.keys(aggregate).length && Object.keys(kpis).length) aggregate = kpis
  if (!Object.keys(kpis).length && Object.keys(aggregate).length) kpis = aggregate
  return {
    runId: text(pick(src, 'runId', 'run_id', 'id', 'simRunId', 'sim_run_id')) || text(pick(src, 'run')),
    scenarioId,
    status: text(pick(src, 'status', 'state')) || 'UNKNOWN',
    seeds: normalizeSeeds(pick(src, 'seeds', 'seed')),
    aggregate,
    kpis,
    eventLogRefs: normalizeEventLogRefs(pick(src, 'eventLogRefs', 'event_log_refs', 'eventLogs', 'event_logs', 'logs')),
    label: text(pick(src, 'label', 'name')) || undefined,
    createdAt: text(pick(src, 'createdAt', 'created_at', 'createTime', 'create_time', 'timestamp', 'created')) || undefined,
    raw: src,
  }
}

export function normalizeSimRuns(raw: unknown): SimRun[] {
  return toArray<unknown>(raw, ['runs', 'simRuns', 'sim_runs']).map((item) => normalizeSimRun(item))
}

/* ==================== Comparison normalisation ==================== */

function extractRunKpis(src: Record<string, unknown>): SimKpi {
  let best: SimKpi | null = null
  for (const key of ['aggregate', 'aggregates', 'kpis', 'kpi', 'metrics', 'summary', 'stats']) {
    const value = src[key]
    if (!isRecord(value) && !Array.isArray(value)) continue
    const candidate = normalizeKpi(value)
    const size = kpiEntries(candidate).length
    if (size && (!best || size > kpiEntries(best).length)) best = candidate
  }
  if (best) return stripStructuralKpiFields(best)
  const metaKeys = new Set([
    'runId', 'run_id', 'id', 'scenarioId', 'scenario_id', 'status', 'state', 'seeds', 'seed',
    'createdAt', 'created_at', 'updatedAt', 'updated_at', 'label', 'name', 'eventLogRefs', 'event_log_refs',
    'traceRef', 'trace_ref', 'stations', 'stationUtilizations', 'station_utilizations',
  ])
  const fallback: SimKpi = {}
  for (const [key, value] of Object.entries(src)) {
    if (metaKeys.has(key) || value === null || value === undefined) continue
    if (typeof value === 'number' || typeof value === 'string' || typeof value === 'boolean') fallback[key] = value
  }
  return fallback
}

function normalizeComparisonRun(raw: unknown, fallbackRunId = ''): ComparisonRun {
  if (typeof raw === 'string') return { runId: raw, seeds: [], kpis: {} }
  const wrapper = isRecord(raw) ? raw : {}
  const inner = isRecord(wrapper.run) ? wrapper.run : wrapper
  return {
    runId: text(pick(inner, 'runId', 'run_id', 'id', 'run')) || fallbackRunId,
    scenarioId: text(pick(inner, 'scenarioId', 'scenario_id')) || undefined,
    label: text(pick(inner, 'label', 'name')) || undefined,
    status: text(pick(inner, 'status', 'state')) || undefined,
    seeds: normalizeSeeds(pick(inner, 'seeds', 'seed')),
    kpis: extractRunKpis(inner),
    raw: isRecord(raw) ? raw : undefined,
  }
}

function utilizationNumber(value: unknown): number | null {
  if (isRecord(value)) {
    return utilizationNumber(pick(value, 'utilization', 'util', 'value', 'rate', 'ratio', 'utilizationRate', 'utilization_rate'))
  }
  const parsed = num(value)
  return parsed === undefined ? null : parsed
}

/** Map arbitrary per-run utilization shapes onto `runIds`. */
function resolveRunValues(raw: unknown, runIds: string[]): Record<string, number | null> {
  const out: Record<string, number | null> = {}
  if (raw === null || raw === undefined) return out
  if (Array.isArray(raw)) {
    const keyed: Array<[string, number | null]> = []
    for (const item of raw) {
      if (!isRecord(item)) continue
      const runId = text(pick(item, 'runId', 'run_id', 'run', 'id', 'key'))
      if (!runId || (runIds.length > 0 && !runIds.includes(runId))) continue
      const value = pick(item, 'utilization', 'util', 'value', 'rate', 'ratio')
      keyed.push([runId, utilizationNumber(value === undefined ? item : value)])
    }
    if (keyed.length) {
      for (const [runId, value] of keyed) out[runId] = value
      return out
    }
    raw.forEach((item, index) => {
      const runId = runIds[index]
      if (runId !== undefined) out[runId] = utilizationNumber(item)
    })
    return out
  }
  if (isRecord(raw)) {
    const keys = Object.keys(raw)
    const matchesRun = runIds.length === 0 || keys.some((key) => runIds.includes(key))
    if (matchesRun) {
      for (const [key, value] of Object.entries(raw)) out[key] = utilizationNumber(value)
      return out
    }
    const inner = pick(raw, 'utilizations', 'values', 'byRun', 'by_run', 'runs', 'utilization', 'util', 'value', 'rate', 'ratio')
    if (inner !== undefined) return resolveRunValues(inner, runIds)
    const values = Object.values(raw)
    if (values.length === runIds.length) {
      runIds.forEach((runId, index) => {
        out[runId] = utilizationNumber(values[index])
      })
    }
    return out
  }
  if (runIds.length === 1) out[runIds[0]] = utilizationNumber(raw)
  return out
}

const STATION_LIST_KEYS = ['stations', 'stationUtilizations', 'station_utilizations', 'perStation', 'per_station', 'stationMetrics', 'station_metrics']

function extractStationUtilization(src: Record<string, unknown>, runs: ComparisonRun[]): StationUtilization[] {
  const runIds = runs.map((run) => run.runId)
  const order: string[] = []
  const byStation = new Map<string, { stationId: string; name?: string; byRun: Record<string, number | null> }>()
  const ensure = (stationId: string, name?: string) => {
    let entry = byStation.get(stationId)
    if (!entry) {
      entry = { stationId, byRun: {} }
      byStation.set(stationId, entry)
      order.push(stationId)
    }
    if (!entry.name && name) entry.name = name
    return entry
  }
  const add = (stationId: string, runId: string | undefined, value: number | null, name?: string, overwrite = true) => {
    if (!stationId) return
    const entry = ensure(stationId, name)
    if (!runId) return
    if (!overwrite && entry.byRun[runId] !== undefined) return
    entry.byRun[runId] = value
  }
  const addFromItem = (item: unknown, fallbackId: string) => {
    if (!isRecord(item)) {
      if (runIds.length === 1 && fallbackId) add(fallbackId, runIds[0], utilizationNumber(item))
      return
    }
    const stationId =
      text(pick(item, 'stationId', 'station_id', 'workstationId', 'workstation_id', 'station', 'code', 'id', 'name')) || fallbackId
    const name = text(pick(item, 'stationName', 'station_name', 'name', 'label')) || undefined
    const perRunRaw = pick(
      item,
      'utilizations', 'byRun', 'by_run', 'runValues', 'run_values', 'utilizationByRun', 'utilization_by_run',
      'values', 'runs', 'perRun', 'per_run', 'usage',
    )
    let values = resolveRunValues(perRunRaw, runIds)
    if (!Object.keys(values).length) {
      const direct = pick(item, 'utilization', 'util', 'utilizationRate', 'utilization_rate', 'rate', 'ratio', 'value')
      if (isRecord(direct) || Array.isArray(direct)) values = resolveRunValues(direct, runIds)
      else if (runIds.length === 1) {
        const value = utilizationNumber(direct)
        if (value !== null) values = { [runIds[0]]: value }
      }
    }
    for (const runId of runIds) {
      if (values[runId] === undefined && item[runId] !== undefined) values[runId] = utilizationNumber(item[runId])
    }
    ensure(stationId, name)
    for (const [runId, value] of Object.entries(values)) add(stationId, runId, value)
  }
  const consume = (source: unknown) => {
    if (Array.isArray(source)) {
      source.forEach((item, index) => addFromItem(item, `S${index + 1}`))
      return
    }
    if (!isRecord(source)) return
    const nested = pick(source, 'stations', 'items', 'stationUtilizations', 'station_utilizations')
    if (Array.isArray(nested)) {
      nested.forEach((item, index) => addFromItem(item, `S${index + 1}`))
      return
    }
    for (const [stationId, value] of Object.entries(source)) {
      if (isRecord(value)) addFromItem({ stationId, ...value }, stationId)
      else if (Array.isArray(value)) addFromItem({ stationId, values: value }, stationId)
      else if (runIds.length === 1) add(stationId, runIds[0], utilizationNumber(value))
    }
  }

  const topSource = pick(src, ...STATION_LIST_KEYS)
  if (topSource !== undefined) consume(topSource)

  // Merge per-run embedded station utilization when not already provided at top level.
  for (const run of runs) {
    const raw = isRecord(run.raw) ? run.raw : {}
    const embedded = pick(raw, ...STATION_LIST_KEYS)
    if (Array.isArray(embedded)) {
      embedded.forEach((item, index) => {
        if (!isRecord(item)) return
        const stationId = text(pick(item, 'stationId', 'station_id', 'id', 'code', 'name')) || `S${index + 1}`
        const name = text(pick(item, 'stationName', 'station_name', 'name', 'label')) || undefined
        const value = pick(item, 'utilization', 'util', 'utilizationRate', 'utilization_rate', 'rate', 'ratio', 'value')
        add(stationId, run.runId, utilizationNumber(value === undefined ? item : value), name, false)
      })
    } else if (isRecord(embedded)) {
      for (const [stationId, value] of Object.entries(embedded)) {
        add(stationId, run.runId, utilizationNumber(value), undefined, false)
      }
    } else if (run.kpis) {
      const kpiStations = pick(run.kpis, 'stations', 'stationUtilization', 'station_utilization', 'stationUtilizations', 'station_utilizations')
      if (isRecord(kpiStations)) {
        for (const [stationId, value] of Object.entries(kpiStations)) {
          add(stationId, run.runId, utilizationNumber(value), undefined, false)
        }
      }
    }
  }

  return order.map((stationId) => {
    const entry = byStation.get(stationId)
    if (!entry) return { stationId, values: runIds.map(() => null) }
    return {
      stationId: entry.stationId,
      name: entry.name,
      values: runIds.map((runId) => (entry.byRun[runId] === undefined ? null : entry.byRun[runId])),
    }
  })
}

function looksLikeRun(value: unknown): boolean {
  if (!isRecord(value)) return false
  return ['runId', 'run_id', 'id', 'aggregate', 'aggregates', 'kpis', 'kpi', 'metrics', 'status', 'scenarioId', 'scenario_id'].some(
    (key) => value[key] !== undefined,
  )
}

/**
 * Tolerantly extract a comparison payload into `{ runs, stations, deltas }`.
 * Falls back to the requested run IDs (with empty KPIs) when the backend
 * returns no run list so the comparison table can still be rendered.
 */
export function extractComparison(raw: unknown, requestedRunIds: string[] = []): ComparisonResult {
  const src: Record<string, unknown> = Array.isArray(raw)
    ? { runs: raw }
    : unwrapEnvelope(raw, ['comparison', 'result', 'data'], [
        'runs', 'results', 'deltas', 'stations', 'stationUtilizations', 'station_utilizations', 'baseline', 'runIds', 'run_ids',
      ])
  const runsRaw = pick(src, 'runs', 'results', 'items', 'runResults', 'run_results')
  let runs: ComparisonRun[] = []
  if (Array.isArray(runsRaw)) {
    runs = runsRaw.map((item) => normalizeComparisonRun(item))
  } else if (isRecord(runsRaw)) {
    const entries = Object.entries(runsRaw)
    const isRunMap = entries.length > 0 && entries.every(([, value]) => looksLikeRun(value) || typeof value === 'string' || typeof value === 'number')
    runs = isRunMap
      ? entries.map(([runId, value]) => normalizeComparisonRun(value, runId))
      : toArray<unknown>(runsRaw, ['runs', 'items']).map((item) => normalizeComparisonRun(item))
  }
  if (!runs.length && isRecord(src.baseline)) {
    // Tolerate `{ baseline: {...}, candidates: [...] }` shaped responses.
    const baseline = normalizeComparisonRun(src.baseline)
    const extra = Array.isArray(src.candidates) ? src.candidates.map((item) => normalizeComparisonRun(item)) : []
    runs = [baseline, ...extra].filter((run) => run.runId)
  }
  if (!runs.length) {
    runs = requestedRunIds.map((runId) => ({ runId, seeds: [], kpis: {} }))
  }
  const stations = extractStationUtilization(src, runs)
  return {
    runs,
    stations,
    deltas: src.deltas,
    raw: isRecord(raw) ? raw : undefined,
  }
}

/* ==================== Comparison helpers ==================== */

const EPSILON = 1e-9

function round4(value: number): number {
  return Math.round(value * 10000) / 10000 + 0
}

/** Parse a numeric value (number or numeric string) for delta maths. */
export function toNumeric(value: unknown): number | null {
  if (typeof value === 'number') return Number.isFinite(value) ? value : null
  if (typeof value === 'string' && value.trim() !== '') {
    const parsed = Number(value)
    return Number.isFinite(parsed) ? parsed : null
  }
  return null
}

function buildDelta(key: string, baseRunId: string, runId: string, base: number | null, current: number | null): ComparisonDelta {
  if (base === null || current === null) {
    return { key, baseRunId, runId, absolute: null, percent: null, direction: 'none' }
  }
  const diff = current - base
  if (Math.abs(diff) < EPSILON) {
    return { key, baseRunId, runId, absolute: 0, percent: 0, direction: 'flat' }
  }
  const absolute = round4(diff)
  const percent = base === 0 ? null : round4((diff / Math.abs(base)) * 100)
  return { key, baseRunId, runId, absolute, percent, direction: diff > 0 ? 'up' : 'down' }
}

/**
 * Build comparison table rows from runs: the union of all KPI keys (base run
 * order first) with formatted values per run and a delta (absolute + percent)
 * of every run against the first run.
 */
export function computeComparisonRows(runs: ComparisonRowInput[]): ComparisonRow[] {
  if (!Array.isArray(runs) || runs.length === 0) return []
  const perRun: Array<Map<string, KpiEntry>> = runs.map((run) => {
    let kpi = normalizeKpi(run.kpis)
    if (!Object.keys(kpi).length) kpi = normalizeKpi(run.aggregate)
    return new Map(kpiEntries(kpi).map((entry) => [entry.key, entry]))
  })
  const keys: string[] = []
  const seen = new Set<string>()
  for (const map of perRun) {
    for (const key of map.keys()) {
      if (!seen.has(key)) {
        seen.add(key)
        keys.push(key)
      }
    }
  }
  const baseRunId = runs[0].runId
  return keys.map((key) => {
    const values: ComparisonCell[] = runs.map((run, index) => {
      const entry = perRun[index].get(key)
      return {
        runId: run.runId,
        raw: entry ? entry.value : null,
        formatted: entry ? entry.formatted : '-',
        numeric: entry ? toNumeric(entry.value) : null,
      }
    })
    const base = values[0].numeric
    const deltas: Array<ComparisonDelta | null> = values.map((cell, index) => {
      if (index === 0) return null
      return buildDelta(key, baseRunId, cell.runId, base, cell.numeric)
    })
    return { key, values, deltas }
  })
}

/** Signed number string, e.g. `+1.5`, `-0.25`, `0`. */
export function formatSignedNumber(value: number, digits = 4): string {
  if (!Number.isFinite(value)) return '-'
  const rounded = Number(value.toFixed(digits)) + 0
  return `${rounded > 0 ? '+' : ''}${rounded}`
}

export function formatDeltaAbsolute(value: number | null | undefined): string {
  if (value === null || value === undefined || !Number.isFinite(value)) return '-'
  return formatSignedNumber(value, 4)
}

export function formatDeltaPercent(value: number | null | undefined): string {
  if (value === null || value === undefined || !Number.isFinite(value)) return '-'
  return `${formatSignedNumber(value, 2)}%`
}

/* ==================== AI orchestrator normalisation ==================== */

function hasFlag(src: Record<string, unknown>, keys: string[]): boolean {
  return keys.some((key) => src[key] === true)
}

/** Tolerantly read a boolean flag (`true`, `"true"`, `1`) from the first matching key. */
function pickFlag(src: Record<string, unknown>, keys: string[]): boolean | undefined {
  for (const key of keys) {
    const value = src[key]
    if (typeof value === 'boolean') return value
    if (typeof value === 'string') {
      const normalized = value.trim().toLowerCase()
      if (normalized === 'true' || normalized === '1') return true
      if (normalized === 'false' || normalized === '0') return false
    }
    if (typeof value === 'number' && Number.isFinite(value)) return value !== 0
  }
  return undefined
}

function normalizeCandidate(raw: unknown, index: number, recommendedId?: string): OrchestratorCandidate {
  const src = isRecord(raw) ? raw : {}
  const scenarioId = text(pick(src, 'scenarioId', 'scenario_id', 'id', 'candidateId', 'candidate_id'))
  const rawViolations = pick(src, 'violations', 'issues')
  const list = Array.isArray(rawViolations) ? rawViolations : isRecord(rawViolations) ? toArray(rawViolations) : []
  const violations = list.map((item) => normalizeViolation(item))
  let explicitValid: boolean | undefined
  if (typeof src.valid === 'boolean') explicitValid = src.valid
  else if (typeof src.isValid === 'boolean') explicitValid = src.isValid
  else if (typeof src.is_valid === 'boolean') explicitValid = src.is_valid
  const valid = explicitValid ?? (violations.length ? !violations.some((item) => item.severity === 'error') : true)
  const flagged =
    hasFlag(src, ['recommended', 'isRecommended', 'is_recommended']) || (!!recommendedId && scenarioId === recommendedId)
  return {
    scenarioId,
    name: text(pick(src, 'name', 'title')) || undefined,
    valid,
    violations,
    runId: text(pick(src, 'runId', 'run_id', 'simRunId', 'sim_run_id')) || undefined,
    kpis: stripStructuralKpiFields(normalizeKpi(pick(src, 'kpis', 'kpi', 'aggregate', 'metrics', 'summary'))),
    score: num(pick(src, 'score', 'totalScore', 'total_score', 'rating')),
    rank: num(pick(src, 'rank', 'position', 'order')) ?? index + 1,
    recommended: flagged,
    raw: isRecord(raw) ? src : undefined,
  }
}

export function normalizeOrchestratorResult(raw: unknown): OrchestratorResult {
  const src = unwrapEnvelope(
    raw,
    ['result', 'data', 'run', 'item'],
    ['candidates', 'recommended', 'runId', 'run_id', 'id', 'traceRef', 'trace_ref', 'traceId', 'trace_id'],
  )
  const runId = text(pick(src, 'runId', 'run_id', 'id', 'orchestratorRunId', 'orchestrator_run_id'))
  const recRaw = pick(src, 'recommended', 'recommendedScenarioId', 'recommended_scenario_id', 'winner', 'best', 'selected')
  const recommendedId =
    text(recRaw) || (isRecord(recRaw) ? text(pick(recRaw, 'scenarioId', 'scenario_id', 'id')) : '') || undefined
  const candidatesRaw = pick(src, 'candidates', 'items', 'results', 'scenarios', 'options')
  let list: unknown[] = []
  if (Array.isArray(candidatesRaw)) list = candidatesRaw
  else if (isRecord(candidatesRaw)) {
    list = Object.entries(candidatesRaw).map(([key, value]) => {
      if (isRecord(value) && !text(pick(value, 'scenarioId', 'scenario_id', 'id'))) return { ...value, scenarioId: key }
      return value
    })
  }
  const candidates = list.map((item, index) => normalizeCandidate(item, index, recommendedId))
  candidates.sort((a, b) => (a.rank ?? Number.MAX_SAFE_INTEGER) - (b.rank ?? Number.MAX_SAFE_INTEGER))
  const recommended = recommendedId || candidates.find((candidate) => candidate.recommended)?.scenarioId
  return {
    runId,
    traceRef: text(pick(src, 'traceRef', 'trace_ref', 'traceId', 'trace_id', 'trace')) || undefined,
    recommended,
    candidates,
    status: text(pick(src, 'status', 'state')) || undefined,
    goal: text(pick(src, 'goal', 'objective', 'prompt')) || undefined,
    createdAt: text(pick(src, 'createdAt', 'created_at', 'createTime', 'create_time', 'timestamp')) || undefined,
    approved: pickFlag(src, ['approved', 'isApproved', 'is_approved']) ?? false,
    approvedAt: text(pick(src, 'approvedAt', 'approved_at', 'approvalTime', 'approval_time', 'approvedTime')) || undefined,
    approvedBy: text(pick(src, 'approvedBy', 'approved_by', 'approver', 'approvedUser')) || undefined,
    raw: src,
  }
}

/* ==================== Simulation service API ==================== */

/** `GET /sim/v1/scenarios` → scenario summaries. */
export async function listScenarios(): Promise<ScenarioSummary[]> {
  const res = await request.get<unknown, unknown>('/sim/v1/scenarios')
  return normalizeScenarios(res)
}

/** `GET /sim/v1/scenarios/{id}` → full scenario document. */
export async function getScenario(scenarioId: string): Promise<ScenarioDetail> {
  const res = await request.get<unknown, unknown>(`/sim/v1/scenarios/${encodeURIComponent(scenarioId)}`)
  return normalizeScenarioDetail(res, scenarioId)
}

/** `POST /sim/v1/scenarios` → created scenario (falls back to the submitted payload for ack-only responses). */
export async function createScenario(payload: ScenarioPayload): Promise<ScenarioDetail> {
  const res = await request.post<unknown, unknown>('/sim/v1/scenarios', payload)
  const fallbackId = fallbackScenarioId(payload)
  const detail = normalizeScenarioDetail(res, fallbackId)
  if (!Object.keys(detail.definition).length) return normalizeScenarioDetail(payload, fallbackId)
  return detail
}

/** `PUT /sim/v1/scenarios/{id}` → updated scenario (falls back to the submitted payload for ack-only responses). */
export async function updateScenario(scenarioId: string, payload: ScenarioPayload): Promise<ScenarioDetail> {
  const res = await request.put<unknown, unknown>(`/sim/v1/scenarios/${encodeURIComponent(scenarioId)}`, payload)
  const fallbackId = scenarioId || fallbackScenarioId(payload)
  const detail = normalizeScenarioDetail(res, fallbackId)
  if (!Object.keys(detail.definition).length) return normalizeScenarioDetail(payload, fallbackId)
  return detail
}

/** `POST /sim/v1/scenarios/{id}/validate` → validation result with violations. */
export async function validateScenario(scenarioId: string): Promise<ValidationResult> {
  const res = await request.post<unknown, unknown>(`/sim/v1/scenarios/${encodeURIComponent(scenarioId)}/validate`)
  return normalizeValidation(res, scenarioId)
}

/** `GET /sim/v1/scenarios/{id}/snapshots` → snapshot summaries. */
export async function listSnapshots(scenarioId: string): Promise<SnapshotSummary[]> {
  const res = await request.get<unknown, unknown>(`/sim/v1/scenarios/${encodeURIComponent(scenarioId)}/snapshots`)
  return normalizeSnapshots(res, scenarioId)
}

/** `POST /sim/v1/scenarios/{id}/snapshots` → created snapshot. */
export async function createSnapshot(scenarioId: string, label: string): Promise<SnapshotSummary> {
  const res = await request.post<unknown, unknown>(`/sim/v1/scenarios/${encodeURIComponent(scenarioId)}/snapshots`, { label })
  return normalizeSnapshot(res, scenarioId, 0, label)
}

/** `POST /sim/v1/sim-runs` → submitted simulation run. */
export async function submitSimRun(payload: SubmitSimRunPayload): Promise<SimRun> {
  const body: Record<string, unknown> = { scenarioId: payload.scenarioId }
  if (payload.seeds !== undefined) body.seeds = payload.seeds
  if (payload.detail !== undefined) body.detail = payload.detail
  const res = await request.post<unknown, unknown>('/sim/v1/sim-runs', body)
  return normalizeSimRun(res)
}

/** `GET /sim/v1/sim-runs?scenarioId=` → simulation runs (all scenarios when omitted). */
export async function listSimRuns(scenarioId?: string): Promise<SimRun[]> {
  const res = await request.get<unknown, unknown>('/sim/v1/sim-runs', { params: scenarioId ? { scenarioId } : {} })
  return normalizeSimRuns(res)
}

/** `POST /sim/v1/comparisons` → normalised run comparison. */
export async function compareRuns(runIds: string[]): Promise<ComparisonResult> {
  const res = await request.post<unknown, unknown>('/sim/v1/comparisons', { runIds })
  return extractComparison(res, runIds)
}

/* ==================== AI orchestrator API ==================== */

/** Scenario generation may run several simulations, so it gets a longer timeout than the global 30s. */
export const ORCHESTRATOR_TIMEOUT_MS = 150000

/** `POST /ai/orchestrator/scenarios:generate` → recommended scenario and candidates. */
export async function generateScenario(payload: GenerateScenarioPayload): Promise<OrchestratorResult> {
  const body: Record<string, unknown> = { goal: payload.goal }
  if (payload.baseScenarioId) body.baseScenarioId = payload.baseScenarioId
  if (payload.variants !== undefined) body.variants = payload.variants
  if (payload.seeds !== undefined) body.seeds = payload.seeds
  if (payload.saveSnapshot !== undefined) body.saveSnapshot = payload.saveSnapshot
  const res = await request.post<unknown, unknown>('/ai/orchestrator/scenarios:generate', body, {
    timeout: ORCHESTRATOR_TIMEOUT_MS,
  })
  return normalizeOrchestratorResult(res)
}

/** `GET /ai/orchestrator/runs` → orchestrator run summaries/history. */
export async function listOrchestratorRuns(): Promise<OrchestratorResult[]> {
  const res = await request.get<unknown, unknown>('/ai/orchestrator/runs')
  return toArray<unknown>(res, ['runs']).map((item) => normalizeOrchestratorResult(item))
}

/** `GET /ai/orchestrator/runs/{runId}` → orchestrator run detail. */
export async function getOrchestratorRun(runId: string): Promise<OrchestratorResult> {
  const res = await request.get<unknown, unknown>(`/ai/orchestrator/runs/${encodeURIComponent(runId)}`)
  return normalizeOrchestratorResult(res)
}

/**
 * `POST /ai/orchestrator/runs/{runId}/approve` → updated run summary.
 *
 * The backend wraps the summary as `{ success: true, run: {...} }`; the returned
 * `OrchestratorResult` carries `approved`, `approvedAt` and `approvedBy` (and an
 * empty `candidates` list when the response is a summary only). Approval is
 * idempotent server-side: re-approving keeps the first approver/time.
 */
export async function approveOrchestratorRun(runId: string): Promise<OrchestratorResult> {
  const res = await request.post<unknown, unknown>(`/ai/orchestrator/runs/${encodeURIComponent(runId)}/approve`)
  const result = normalizeOrchestratorResult(res)
  // The request succeeded, so the run is approved unless the payload explicitly says otherwise.
  const explicit = pickFlag(result.raw || {}, ['approved', 'isApproved', 'is_approved'])
  return {
    ...result,
    runId: result.runId || runId,
    approved: explicit === false ? false : true,
  }
}
