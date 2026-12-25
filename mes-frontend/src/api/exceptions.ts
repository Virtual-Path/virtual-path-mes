import request from './index'
import { apiErrorMessage, toList, unwrapData } from './dispatch'

export { apiErrorMessage }

/**
 * Exception Grading API (M6 异常分级决策).
 *
 * Backend: mes-dashboard (through the MES gateway, relative to `request.baseURL`):
 *   GET/POST/PUT/DELETE /dashboard/exception-rules*
 *   POST /dashboard/exceptions/evaluate
 *   GET  /dashboard/exceptions?status=&level=
 *   GET  /dashboard/exceptions/{id}
 *   POST /dashboard/exceptions/{id}/resolve | /escalate
 *   GET  /dashboard/exceptions/degraded
 */

/* ==================== Types ==================== */

export type ExceptionLevel = 'AUTO_RESOLVE' | 'DEGRADE' | 'MANUAL'

export type ExceptionCaseStatus = 'OPEN' | 'AUTO_RESOLVED' | 'DEGRADED' | 'ESCALATED' | 'RESOLVED'

export interface ExceptionRule {
  id: string
  name: string
  priority: number
  enabled: boolean
  conditionJson: string
  level: ExceptionLevel | string
  actionConfig: string
  createdAt?: string
  updatedAt?: string
  raw?: Record<string, unknown>
}

export interface ExceptionCase {
  id: string
  sourceType: string
  sourceId?: string
  deviceId?: string
  title: string
  detail?: string
  facts: Record<string, unknown>
  factsJson?: string
  ruleId?: string
  level: ExceptionLevel | string
  action: string
  status: ExceptionCaseStatus | string
  aiSuggestion?: string
  handledBy?: string
  handledAt?: string
  createdAt?: string
  updatedAt?: string
  raw?: Record<string, unknown>
}

export interface DegradedDevice {
  deviceId: string
  caseId?: string
  title?: string
  degradedAt?: string
}

export interface RulePayload {
  name: string
  priority: number
  enabled: boolean
  conditionJson: string
  level: string
  actionConfig?: string
}

export interface EvaluatePayload {
  sourceType: string
  sourceId?: string
  deviceId?: string
  title: string
  detail?: string
  facts: Record<string, unknown>
}

export interface CaseActionPayload {
  handledBy?: string
  remark?: string
}

export const EXCEPTION_LEVELS: ExceptionLevel[] = ['AUTO_RESOLVE', 'DEGRADE', 'MANUAL']

export const EXCEPTION_CASE_STATUSES: ExceptionCaseStatus[] = [
  'OPEN',
  'AUTO_RESOLVED',
  'DEGRADED',
  'ESCALATED',
  'RESOLVED',
]

export const EXCEPTION_SOURCE_TYPES = ['ALARM', 'QUALITY', 'DEVICE', 'MANUAL']

/** Default action flags suggested when creating a rule. */
export const DEFAULT_ACTION_CONFIG = '{"notify":true,"markDegraded":false,"createMaintenanceProposal":false}'

/* ==================== Primitive guards ==================== */

function isRecord(value: unknown): value is Record<string, unknown> {
  return !!value && typeof value === 'object' && !Array.isArray(value)
}

function text(value: unknown): string {
  if (typeof value === 'string') return value.trim()
  if (typeof value === 'number' && Number.isFinite(value)) return String(value)
  if (typeof value === 'bigint') return String(value)
  return ''
}

function optionalText(value: unknown): string | undefined {
  const result = text(value)
  return result === '' ? undefined : result
}

function num(value: unknown, fallback: number): number {
  if (typeof value === 'number' && Number.isFinite(value)) return value
  if (typeof value === 'string' && value.trim() !== '') {
    const parsed = Number(value)
    if (Number.isFinite(parsed)) return parsed
  }
  return fallback
}

function bool(value: unknown, fallback = false): boolean {
  if (typeof value === 'boolean') return value
  if (typeof value === 'number') return value !== 0
  if (typeof value === 'string') {
    const normalized = value.trim().toLowerCase()
    if (['true', '1', 'yes', 'on'].includes(normalized)) return true
    if (['false', '0', 'no', 'off'].includes(normalized)) return false
  }
  return fallback
}

function pick(obj: Record<string, unknown> | null | undefined, ...keys: string[]): unknown {
  if (!obj) return undefined
  for (const key of keys) {
    const value = obj[key]
    if (value !== undefined && value !== null) return value
  }
  return undefined
}

/** Serialises a JSON string or object field to compact text (tolerant of already-stringified values). */
function jsonText(value: unknown, fallback: string): string {
  if (typeof value === 'string') {
    const trimmed = value.trim()
    return trimmed === '' ? fallback : trimmed
  }
  if (isRecord(value) || Array.isArray(value)) {
    try {
      return JSON.stringify(value)
    } catch {
      return fallback
    }
  }
  return fallback
}

function parseJson<T>(raw: string | undefined): T | undefined {
  if (!raw) return undefined
  try {
    return JSON.parse(raw) as T
  } catch {
    return undefined
  }
}

/**
 * Validates editor text as a JSON object. Returns `{ ok, value }` or `{ ok: false, error }`.
 */
export function parseJsonObjectText(raw: string): {
  ok: boolean
  value?: Record<string, unknown>
  error?: string
} {
  const trimmed = (raw || '').trim()
  if (!trimmed) return { ok: false, error: 'JSON 不能为空' }
  let parsed: unknown
  try {
    parsed = JSON.parse(trimmed)
  } catch {
    return { ok: false, error: 'JSON 格式不合法' }
  }
  if (!isRecord(parsed)) return { ok: false, error: '必须是 JSON 对象（{...}）' }
  if (Object.keys(parsed).length === 0) return { ok: false, error: 'JSON 对象不能为空' }
  return { ok: true, value: parsed }
}

/* ==================== Normalisers ==================== */

export function normalizeLevel(value: unknown): string {
  const normalized = text(value).toUpperCase().replace(/[\s-]+/g, '_')
  return (EXCEPTION_LEVELS as string[]).includes(normalized) ? normalized : normalized || 'MANUAL'
}

export function normalizeRule(raw: unknown): ExceptionRule {
  const src = isRecord(raw) ? raw : {}
  const rule: ExceptionRule = {
    id: text(pick(src, 'id', 'ruleId', 'rule_id')),
    name: text(pick(src, 'name', 'title')),
    priority: num(pick(src, 'priority', 'order'), 100),
    enabled: bool(pick(src, 'enabled', 'active'), true),
    conditionJson: jsonText(pick(src, 'conditionJson', 'condition_json', 'condition'), '{}'),
    level: normalizeLevel(pick(src, 'level', 'action')),
    actionConfig: jsonText(pick(src, 'actionConfig', 'action_config'), '{}'),
    createdAt: optionalText(pick(src, 'createdAt', 'created_at', 'createTime', 'create_time')),
    updatedAt: optionalText(pick(src, 'updatedAt', 'updated_at', 'updateTime', 'update_time')),
  }
  if (Object.keys(src).length) rule.raw = src
  return rule
}

export function normalizeRules(raw: unknown): ExceptionRule[] {
  return toList<unknown>(raw).map((item) => normalizeRule(item))
}

function normalizeFacts(src: Record<string, unknown>): Record<string, unknown> {
  const direct = pick(src, 'facts')
  if (isRecord(direct)) return { ...direct }
  if (typeof direct === 'string') {
    const parsed = parseJson<unknown>(direct)
    if (isRecord(parsed)) return { ...parsed }
  }
  const fromJson = parseJson<unknown>(optionalText(pick(src, 'factsJson', 'facts_json')))
  return isRecord(fromJson) ? { ...fromJson } : {}
}

export function normalizeExceptionCase(raw: unknown): ExceptionCase {
  const src = isRecord(raw) ? raw : {}
  const item: ExceptionCase = {
    id: text(pick(src, 'id', 'caseId', 'case_id')),
    sourceType: text(pick(src, 'sourceType', 'source_type')).toUpperCase() || 'MANUAL',
    sourceId: optionalText(pick(src, 'sourceId', 'source_id')),
    deviceId: optionalText(pick(src, 'deviceId', 'device_id')),
    title: text(pick(src, 'title', 'name')),
    detail: optionalText(pick(src, 'detail', 'description')),
    facts: normalizeFacts(src),
    factsJson: optionalText(pick(src, 'factsJson', 'facts_json')),
    ruleId: optionalText(pick(src, 'ruleId', 'rule_id')),
    level: normalizeLevel(pick(src, 'level')),
    action: normalizeLevel(pick(src, 'action', 'level')),
    status: text(pick(src, 'status', 'state')).toUpperCase() || 'OPEN',
    aiSuggestion: optionalText(pick(src, 'aiSuggestion', 'ai_suggestion', 'suggestion')),
    handledBy: optionalText(pick(src, 'handledBy', 'handled_by')),
    handledAt: optionalText(pick(src, 'handledAt', 'handled_at')),
    createdAt: optionalText(pick(src, 'createdAt', 'created_at', 'createTime', 'create_time')),
    updatedAt: optionalText(pick(src, 'updatedAt', 'updated_at', 'updateTime', 'update_time')),
  }
  if (Object.keys(src).length) item.raw = src
  return item
}

export function normalizeExceptionCases(raw: unknown): ExceptionCase[] {
  return toList<unknown>(raw).map((item) => normalizeExceptionCase(item))
}

export function normalizeDegradedDevice(raw: unknown): DegradedDevice | null {
  const src = isRecord(raw) ? raw : typeof raw === 'string' ? { deviceId: raw } : {}
  const deviceId = text(pick(src, 'deviceId', 'device_id'))
  if (!deviceId) return null
  return {
    deviceId,
    caseId: optionalText(pick(src, 'caseId', 'case_id')),
    title: optionalText(pick(src, 'title', 'reason')),
    degradedAt: optionalText(pick(src, 'degradedAt', 'degraded_at')),
  }
}

export function normalizeDegradedDevices(raw: unknown): DegradedDevice[] {
  return toList<unknown>(raw)
    .map((item) => normalizeDegradedDevice(item))
    .filter((item): item is DegradedDevice => item !== null)
}

/* ==================== Rules API ==================== */

export async function listExceptionRules(): Promise<ExceptionRule[]> {
  const res = await request.get<unknown, unknown>('/dashboard/exception-rules')
  return normalizeRules(res)
}

export async function createExceptionRule(payload: RulePayload): Promise<ExceptionRule> {
  const res = await request.post<unknown, unknown>('/dashboard/exception-rules', payload)
  return normalizeRule(unwrapData(res))
}

export async function updateExceptionRule(id: string, payload: RulePayload): Promise<ExceptionRule> {
  const res = await request.put<unknown, unknown>(`/dashboard/exception-rules/${encodeURIComponent(id)}`, payload)
  return normalizeRule(unwrapData(res))
}

export async function deleteExceptionRule(id: string): Promise<void> {
  await request.delete<unknown, unknown>(`/dashboard/exception-rules/${encodeURIComponent(id)}`)
}

/* ==================== Cases API ==================== */

export async function evaluateException(payload: EvaluatePayload): Promise<ExceptionCase> {
  const res = await request.post<unknown, unknown>('/dashboard/exceptions/evaluate', payload)
  return normalizeExceptionCase(unwrapData(res))
}

export async function listExceptionCases(filters: { status?: string; level?: string } = {}): Promise<ExceptionCase[]> {
  const params: Record<string, string> = {}
  if (filters.status) params.status = filters.status
  if (filters.level) params.level = filters.level
  const res = await request.get<unknown, unknown>('/dashboard/exceptions', { params })
  return normalizeExceptionCases(res)
}

export async function getExceptionCase(id: string): Promise<ExceptionCase> {
  const res = await request.get<unknown, unknown>(`/dashboard/exceptions/${encodeURIComponent(id)}`)
  return normalizeExceptionCase(unwrapData(res))
}

export async function resolveExceptionCase(id: string, payload: CaseActionPayload = {}): Promise<ExceptionCase> {
  const res = await request.post<unknown, unknown>(`/dashboard/exceptions/${encodeURIComponent(id)}/resolve`, payload)
  return normalizeExceptionCase(unwrapData(res))
}

export async function escalateExceptionCase(id: string, payload: CaseActionPayload = {}): Promise<ExceptionCase> {
  const res = await request.post<unknown, unknown>(`/dashboard/exceptions/${encodeURIComponent(id)}/escalate`, payload)
  return normalizeExceptionCase(unwrapData(res))
}

export async function listDegradedDevices(): Promise<DegradedDevice[]> {
  const res = await request.get<unknown, unknown>('/dashboard/exceptions/degraded')
  return normalizeDegradedDevices(res)
}
