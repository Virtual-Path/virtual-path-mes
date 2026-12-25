import request from './index'

/**
 * M5 Twin APIs (through the MES gateway, composed on top of `request.baseURL`):
 *   /dashboard/twin/bindings                     CRUD + dry-run `/test` for PLC point → model property bindings
 *   /dashboard/sim-calibration/fit | /apply      InfluxDB measured cycle time → distribution fit → approved sim write-back
 *
 * Backend responses use the shared `Result` envelope `{ code, message, data, timestamp }`; every normaliser
 * unwraps the envelope and tolerates bare payloads (direct gateway / tests).
 */

/* ==================== Types ==================== */

export type TwinValueType = 'number' | 'boolean' | 'string' | 'enum'

export const TWIN_VALUE_TYPES: TwinValueType[] = ['number', 'boolean', 'string', 'enum']

export interface TwinMapping {
  scale?: number
  offset?: number
  bitIndex?: number
  min?: number
  max?: number
  enumMap?: Record<string, string | number | boolean>
  enumDefault?: string | number | boolean
  trueValue?: string | number | boolean
  falseValue?: string | number | boolean
  [key: string]: unknown
}

export interface TwinBinding {
  id: string
  deviceId: string
  pointKey: string
  modelInstanceId: string
  property: string
  valueType: string
  mapping: TwinMapping
  enabled: boolean
  remark?: string
  createdAt?: string
  updatedAt?: string
}

export interface TwinBindingInput {
  deviceId: string
  pointKey: string
  modelInstanceId: string
  property: string
  valueType?: string
  mapping?: TwinMapping | string | null
  enabled?: boolean
  remark?: string
}

export interface TwinBindingQuery {
  deviceId?: string
  modelInstanceId?: string
}

export interface TwinBindingTestInput {
  id?: string | number
  rawValue: unknown
  valueType?: string
  mapping?: TwinMapping | string | null
}

export interface TwinBindingTestResult {
  rawValue: unknown
  value: unknown
  valueType: string
  bindingId?: string
}

export interface CalibrationStats {
  count: number
  mean: number
  stdDev: number
  min: number
  max: number
  p50: number
  p95: number
}

export interface CalibrationDistribution {
  dist: string
  value?: number
  mean?: number
  stdDev?: number
  min?: number
  max?: number
  mode?: number
  mu?: number
  sigma?: number
  samples?: number[]
  [key: string]: unknown
}

export interface CalibrationDeviation {
  metric: string
  current: number
  suggested: number
  absolute: number
  percent: number | null
}

export interface CalibrationFitInput {
  scenarioId: string
  stationId: string
  from: string
  to: string
  window?: string
}

export interface CalibrationFitResult {
  scenarioId: string
  stationId: string
  stationName?: string
  from: string
  to: string
  window: string | null
  influxEnabled: boolean
  sampleCount: number
  stats: CalibrationStats | null
  suggestedDistribution: CalibrationDistribution | null
  suggestedMean: number | null
  currentDistribution: CalibrationDistribution | null
  currentMean: number | null
  deviation: CalibrationDeviation | null
  simAvailable: boolean
  simError: string | null
  stationFound?: boolean
  note: string | null
  measurement?: string
  generatedAt?: string
  raw?: Record<string, unknown>
}

export interface CalibrationApplyInput {
  scenarioId: string
  stationId: string
  distribution: CalibrationDistribution
  approved: boolean
}

export interface CalibrationScenarioSummary {
  scenarioId?: string
  name?: string
  schemaVersion?: string
  stationCount?: number
  lineCount?: number
  productCount?: number
  orderCount?: number
}

export interface CalibrationApplyResult {
  scenarioId: string
  stationId: string
  stationName?: string
  previousDistribution: CalibrationDistribution | null
  distribution: CalibrationDistribution
  approved: boolean
  appliedAt?: string
  auditAction?: string
  auditRecorded: boolean
  scenario?: CalibrationScenarioSummary
  raw?: Record<string, unknown>
}

/* ==================== Primitive helpers ==================== */

function isRecord(value: unknown): value is Record<string, unknown> {
  return !!value && typeof value === 'object' && !Array.isArray(value)
}

function asRecord(value: unknown): Record<string, unknown> {
  return isRecord(value) ? value : {}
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

function optionalNum(value: unknown): number | null {
  const parsed = num(value)
  return parsed === undefined ? null : parsed
}

function bool(value: unknown): boolean {
  if (typeof value === 'boolean') return value
  if (typeof value === 'number') return value !== 0
  const raw = text(value).toLowerCase()
  return raw === 'true' || raw === '1' || raw === 'yes' || raw === 'on'
}

const PAYLOAD_MARKERS = [
  'deviceId',
  'modelInstanceId',
  'pointKey',
  'scenarioId',
  'stats',
  'distribution',
  'suggestedDistribution',
  'rawValue',
  'valueType',
  'enabled',
]

/**
 * Unwrap the shared `Result` envelope (`{ code, message, data, timestamp }`) and tolerate
 * bare payloads (`{ data: ... }` from a direct gateway call). Arrays pass through untouched.
 */
export function unwrapPayload(raw: unknown): unknown {
  let current = raw
  for (let depth = 0; depth < 3; depth++) {
    if (!isRecord(current)) return current
    const record: Record<string, unknown> = current
    const keys = Object.keys(record)
    if (!('data' in record)) return record
    const looksLikePayload = PAYLOAD_MARKERS.some((key) => key in record)
    if (looksLikePayload) return record
    const envelopeKeys = ['code', 'message', 'timestamp', 'success', 'data']
    const onlyEnvelopeKeys = keys.every((key) => envelopeKeys.includes(key))
    if (onlyEnvelopeKeys) {
      current = record.data
      continue
    }
    return record
  }
  return current
}

/* ==================== Mapping helpers ==================== */

export function normalizeMapping(raw: unknown): TwinMapping {
  let value = raw
  if (typeof value === 'string') {
    const trimmed = value.trim()
    if (!trimmed) return {}
    try {
      value = JSON.parse(trimmed)
    } catch {
      return {}
    }
  }
  if (!isRecord(value)) return {}
  return { ...value } as TwinMapping
}

/** Compact human-readable mapping summary for tables, e.g. `×0.1 · +2 · [0, 10] · enum 2 项`. */
export function summarizeMapping(mapping: unknown): string {
  const m = normalizeMapping(mapping)
  const keys = Object.keys(m).filter((key) => m[key] !== undefined && m[key] !== null)
  if (keys.length === 0) return '原值'
  const parts: string[] = []
  if (m.bitIndex !== undefined) parts.push(`bit#${m.bitIndex}`)
  if (isRecord(m.enumMap)) parts.push(`enum ${Object.keys(m.enumMap).length} 项`)
  if (m.enumDefault !== undefined) parts.push(`默认 ${String(m.enumDefault)}`)
  if (m.scale !== undefined) parts.push(`×${String(m.scale)}`)
  if (m.offset !== undefined) {
    const offset = num(m.offset)
    parts.push(offset !== undefined && offset >= 0 ? `+${String(m.offset)}` : String(m.offset))
  }
  if (m.min !== undefined || m.max !== undefined) {
    parts.push(`[${m.min === undefined ? '-∞' : String(m.min)}, ${m.max === undefined ? '+∞' : String(m.max)}]`)
  }
  if (m.trueValue !== undefined || m.falseValue !== undefined) {
    parts.push(`真值 ${m.trueValue === undefined ? '-' : String(m.trueValue)} / 假值 ${m.falseValue === undefined ? '-' : String(m.falseValue)}`)
  }
  return parts.join(' · ')
}

/** Request body for POST/PUT bindings: trims text fields and drops empty mappings. */
export function buildBindingPayload(input: TwinBindingInput): Record<string, unknown> {
  const mapping = normalizeMapping(input.mapping)
  const body: Record<string, unknown> = {
    deviceId: text(input.deviceId),
    pointKey: text(input.pointKey),
    modelInstanceId: text(input.modelInstanceId),
    property: text(input.property),
    valueType: text(input.valueType).toLowerCase() || 'number',
    enabled: input.enabled !== false,
    mapping: Object.keys(mapping).length ? mapping : null,
  }
  const remark = text(input.remark)
  if (remark) body.remark = remark
  return body
}

/* ==================== Binding normalisation ==================== */

export function normalizeBinding(raw: unknown): TwinBinding {
  const src = asRecord(unwrapPayload(raw))
  const binding: TwinBinding = {
    id: text(src.id),
    deviceId: text(src.deviceId),
    pointKey: text(src.pointKey),
    modelInstanceId: text(src.modelInstanceId),
    property: text(src.property),
    valueType: text(src.valueType).toLowerCase() || 'number',
    mapping: normalizeMapping(src.mapping),
    enabled: src.enabled === undefined ? true : bool(src.enabled),
  }
  const remark = text(src.remark)
  if (remark) binding.remark = remark
  const createdAt = text(src.createdAt)
  if (createdAt) binding.createdAt = createdAt
  const updatedAt = text(src.updatedAt)
  if (updatedAt) binding.updatedAt = updatedAt
  return binding
}

export function normalizeBindings(raw: unknown): TwinBinding[] {
  const payload = unwrapPayload(raw)
  let list: unknown[] = []
  if (Array.isArray(payload)) {
    list = payload
  } else if (isRecord(payload)) {
    for (const key of ['items', 'bindings', 'records', 'list']) {
      if (Array.isArray(payload[key])) {
        list = payload[key] as unknown[]
        break
      }
    }
  }
  return list.map((item) => normalizeBinding(item))
}

export function normalizeTestResult(raw: unknown): TwinBindingTestResult {
  const src = asRecord(unwrapPayload(raw))
  const result: TwinBindingTestResult = {
    rawValue: src.rawValue,
    value: src.value,
    valueType: text(src.valueType).toLowerCase() || 'number',
  }
  const bindingId = text(src.bindingId)
  if (bindingId) result.bindingId = bindingId
  return result
}

/* ==================== Calibration normalisation ==================== */

export function normalizeDistribution(raw: unknown): CalibrationDistribution | null {
  const src = asRecord(raw)
  const dist = text(src.dist).toLowerCase()
  if (!dist) return null
  const out: CalibrationDistribution = { dist }
  for (const key of ['value', 'mean', 'stdDev', 'min', 'max', 'mode', 'mu', 'sigma']) {
    const parsed = num(src[key])
    if (parsed !== undefined) out[key] = parsed
  }
  if (Array.isArray(src.samples)) {
    out.samples = src.samples.map((item) => num(item)).filter((item): item is number => item !== undefined)
  }
  for (const [key, value] of Object.entries(src)) {
    if (key in out) continue
    if (typeof value === 'string' || typeof value === 'number' || typeof value === 'boolean') out[key] = value
  }
  return out
}

export function normalizeStats(raw: unknown): CalibrationStats | null {
  if (!isRecord(raw)) return null
  const count = num(raw.count)
  if (count === undefined) return null
  return {
    count,
    mean: num(raw.mean) ?? 0,
    stdDev: num(raw.stdDev) ?? 0,
    min: num(raw.min) ?? 0,
    max: num(raw.max) ?? 0,
    p50: num(raw.p50) ?? 0,
    p95: num(raw.p95) ?? 0,
  }
}

export function normalizeDeviation(raw: unknown): CalibrationDeviation | null {
  if (!isRecord(raw)) return null
  const current = num(raw.current)
  const suggested = num(raw.suggested)
  if (current === undefined || suggested === undefined) return null
  return {
    metric: text(raw.metric) || 'mean',
    current,
    suggested,
    absolute: num(raw.absolute) ?? suggested - current,
    percent: raw.percent === null || raw.percent === undefined ? null : optionalNum(raw.percent),
  }
}

export function normalizeFitResult(raw: unknown): CalibrationFitResult {
  const src = asRecord(unwrapPayload(raw))
  const stats = normalizeStats(src.stats)
  const result: CalibrationFitResult = {
    scenarioId: text(src.scenarioId),
    stationId: text(src.stationId),
    from: text(src.from),
    to: text(src.to),
    window: text(src.window) || null,
    influxEnabled: bool(src.influxEnabled),
    sampleCount: num(src.sampleCount) ?? stats?.count ?? 0,
    stats,
    suggestedDistribution: normalizeDistribution(src.suggestedDistribution),
    suggestedMean: optionalNum(src.suggestedMean),
    currentDistribution: normalizeDistribution(src.currentDistribution),
    currentMean: optionalNum(src.currentMean),
    deviation: normalizeDeviation(src.deviation),
    simAvailable: bool(src.simAvailable),
    simError: text(src.simError) || null,
    note: text(src.note) || null,
  }
  const stationName = text(src.stationName)
  if (stationName) result.stationName = stationName
  if (src.stationFound !== undefined && src.stationFound !== null) result.stationFound = bool(src.stationFound)
  const measurement = text(src.measurement)
  if (measurement) result.measurement = measurement
  const generatedAt = text(src.generatedAt)
  if (generatedAt) result.generatedAt = generatedAt
  if (isRecord(src) && Object.keys(src).length) result.raw = src
  return result
}

export function normalizeScenarioSummary(raw: unknown): CalibrationScenarioSummary | undefined {
  if (!isRecord(raw)) return undefined
  const summary: CalibrationScenarioSummary = {}
  const scenarioId = text(raw.scenarioId)
  if (scenarioId) summary.scenarioId = scenarioId
  const name = text(raw.name)
  if (name) summary.name = name
  const schemaVersion = text(raw.schemaVersion)
  if (schemaVersion) summary.schemaVersion = schemaVersion
  for (const key of ['stationCount', 'lineCount', 'productCount', 'orderCount'] as const) {
    const parsed = num(raw[key])
    if (parsed !== undefined) summary[key] = parsed
  }
  return Object.keys(summary).length ? summary : undefined
}

export function normalizeApplyResult(raw: unknown): CalibrationApplyResult {
  const src = asRecord(unwrapPayload(raw))
  const result: CalibrationApplyResult = {
    scenarioId: text(src.scenarioId),
    stationId: text(src.stationId),
    previousDistribution: normalizeDistribution(src.previousDistribution),
    distribution: normalizeDistribution(src.distribution) ?? { dist: '' },
    approved: bool(src.approved),
    auditRecorded: bool(src.auditRecorded),
  }
  const stationName = text(src.stationName)
  if (stationName) result.stationName = stationName
  const appliedAt = text(src.appliedAt)
  if (appliedAt) result.appliedAt = appliedAt
  const auditAction = text(src.auditAction)
  if (auditAction) result.auditAction = auditAction
  const scenario = normalizeScenarioSummary(src.scenario)
  if (scenario) result.scenario = scenario
  if (isRecord(src) && Object.keys(src).length) result.raw = src
  return result
}

/** Format the fitted-vs-current deviation for display, e.g. `+0.3s (+2.5%)`. */
export function formatDeviation(deviation: CalibrationDeviation | null | undefined): string {
  if (!deviation) return '-'
  const absolute = Number(deviation.absolute)
  const absText = Number.isFinite(absolute)
    ? `${absolute > 0 ? '+' : ''}${Number(absolute.toFixed(4))}s`
    : '-'
  if (deviation.percent === null || deviation.percent === undefined || !Number.isFinite(Number(deviation.percent))) {
    return absText
  }
  const percent = Number(deviation.percent)
  return `${absText} (${percent > 0 ? '+' : ''}${Number(percent.toFixed(2))}%)`
}

/* ==================== Binding API ==================== */

/** `GET /dashboard/twin/bindings?deviceId=&modelInstanceId=` → bindings. */
export async function listTwinBindings(query: TwinBindingQuery = {}): Promise<TwinBinding[]> {
  const params: Record<string, string> = {}
  const deviceId = text(query.deviceId)
  const modelInstanceId = text(query.modelInstanceId)
  if (deviceId) params.deviceId = deviceId
  if (modelInstanceId) params.modelInstanceId = modelInstanceId
  const res = await request.get<unknown, unknown>('/dashboard/twin/bindings', { params })
  return normalizeBindings(res)
}

/** `POST /dashboard/twin/bindings` → created binding. */
export async function createTwinBinding(input: TwinBindingInput): Promise<TwinBinding> {
  const res = await request.post<unknown, unknown>('/dashboard/twin/bindings', buildBindingPayload(input))
  return normalizeBinding(res)
}

/** `PUT /dashboard/twin/bindings/{id}` → updated binding. */
export async function updateTwinBinding(id: string | number, input: TwinBindingInput): Promise<TwinBinding> {
  const res = await request.put<unknown, unknown>(
    `/dashboard/twin/bindings/${encodeURIComponent(String(id))}`,
    buildBindingPayload(input),
  )
  return normalizeBinding(res)
}

/** `DELETE /dashboard/twin/bindings/{id}`. */
export async function deleteTwinBinding(id: string | number): Promise<void> {
  await request.delete<unknown, unknown>(`/dashboard/twin/bindings/${encodeURIComponent(String(id))}`)
}

/** `POST /dashboard/twin/bindings/test` → dry-run mapped output for a sample raw value. */
export async function testTwinBinding(input: TwinBindingTestInput): Promise<TwinBindingTestResult> {
  const body: Record<string, unknown> = { rawValue: input.rawValue }
  if (input.id !== undefined && input.id !== null && String(input.id).trim() !== '') body.id = input.id
  const valueType = text(input.valueType).toLowerCase()
  if (valueType) body.valueType = valueType
  const mapping = normalizeMapping(input.mapping)
  if (Object.keys(mapping).length) body.mapping = mapping
  const res = await request.post<unknown, unknown>('/dashboard/twin/bindings/test', body)
  return normalizeTestResult(res)
}

/* ==================== Calibration API ==================== */

/** `POST /dashboard/sim-calibration/fit` → measured stats + suggested distribution + current comparison. */
export async function fitSimCalibration(input: CalibrationFitInput): Promise<CalibrationFitResult> {
  const body: Record<string, unknown> = {
    scenarioId: text(input.scenarioId),
    stationId: text(input.stationId),
    from: text(input.from),
    to: text(input.to),
  }
  const window = text(input.window)
  if (window) body.window = window
  const res = await request.post<unknown, unknown>('/dashboard/sim-calibration/fit', body)
  return normalizeFitResult(res)
}

/** `POST /dashboard/sim-calibration/apply` → write the approved distribution back to the sim scenario. */
export async function applySimCalibration(input: CalibrationApplyInput): Promise<CalibrationApplyResult> {
  const body = {
    scenarioId: text(input.scenarioId),
    stationId: text(input.stationId),
    distribution: input.distribution,
    approved: input.approved === true,
  }
  const res = await request.post<unknown, unknown>('/dashboard/sim-calibration/apply', body)
  return normalizeApplyResult(res)
}
