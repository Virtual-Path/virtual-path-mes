import request from './index'

/**
 * Parameter Dispatch Center API (M6 方案下发).
 *
 * Backend: mes-dashboard `/dashboard/dispatch/**` (through the MES gateway, so paths are
 * relative to `request.baseURL`, e.g. `/api` + `/dashboard/dispatch/batches`).
 *   POST   /dashboard/dispatch/batches                 create batch (DRAFT) from Scenario v1 JSON
 *   GET    /dashboard/dispatch/batches?status=         list batches
 *   GET    /dashboard/dispatch/batches/{id}            batch detail with commands + events
 *   POST   /dashboard/dispatch/batches/{id}/dry-run    re-validate whitelist, no device contact
 *   POST   /dashboard/dispatch/batches/{id}/approve    requires X-Approved-By header
 *   POST   /dashboard/dispatch/batches/{id}/dispatch   only from APPROVED
 *   POST   /dashboard/dispatch/batches/{id}/rollback   only from COMPLETED / FAILED
 *   GET/POST/PUT/DELETE /dashboard/dispatch/whitelist* writable-point whitelist CRUD
 *
 * Responses are `{code, message, data}` envelopes; every payload goes through a tolerant
 * normaliser so camelCase / snake_case and string / numeric ids are both accepted.
 */

/* ==================== Types ==================== */

export type DispatchStatus =
  | 'DRAFT'
  | 'DRY_RUN'
  | 'APPROVED'
  | 'DISPATCHING'
  | 'COMPLETED'
  | 'FAILED'
  | 'ROLLED_BACK'

export type CommandStatus = 'PENDING' | 'SENT' | 'ACKED' | 'FAILED' | 'ROLLED_BACK'

export interface DispatchEvent {
  at?: string
  type: string
  actor?: string
  detail?: unknown
}

export interface DispatchCommand {
  id: string
  batchId?: string
  deviceId: string
  address: string
  dataType: string
  valueText: string
  previousValueText?: string
  status: CommandStatus | string
  idempotencyKey?: string
  sentAt?: string
  ackedAt?: string
  readbackValue?: string
  errorMessage?: string
  createdAt?: string
  updatedAt?: string
  raw?: Record<string, unknown>
}

export interface DispatchBatch {
  id: string
  scenarioId: string
  snapshotId?: string
  version: number
  status: DispatchStatus | string
  createdBy?: string
  approvedBy?: string
  note?: string
  createdAt?: string
  updatedAt?: string
  commands: DispatchCommand[]
  events: DispatchEvent[]
  raw?: Record<string, unknown>
}

export interface DispatchWhitelist {
  id: string
  deviceId: string
  addressPattern: string
  dataType: string
  enabled: boolean
  remark?: string
  createdAt?: string
  updatedAt?: string
  raw?: Record<string, unknown>
}

export interface CreateBatchPayload {
  scenarioId?: string
  scenario: Record<string, unknown>
  snapshotId?: string
  note?: string
}

export interface WhitelistPayload {
  deviceId: string
  addressPattern: string
  dataType?: string
  enabled?: boolean
  remark?: string
}

export const DISPATCH_STATUSES: DispatchStatus[] = [
  'DRAFT',
  'DRY_RUN',
  'APPROVED',
  'DISPATCHING',
  'COMPLETED',
  'FAILED',
  'ROLLED_BACK',
]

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

function num(value: unknown, fallback = 0): number {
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

/** Unwraps the backend `{code, message, data}` envelope (and bare `{ data }` wrappers). */
export function unwrapData(raw: unknown, depth = 0): unknown {
  if (!isRecord(raw) || depth > 4) return raw
  const hasEnvelopeMarker = 'code' in raw || 'message' in raw || 'timestamp' in raw
  if ('data' in raw && (hasEnvelopeMarker || Object.keys(raw).length === 1)) {
    return unwrapData(raw.data, depth + 1)
  }
  return raw
}

/** Normalises list payloads: bare array, `{items}`, `{records}`, `{list}` or `{code, data: [...]}`. */
export function toList<T = unknown>(raw: unknown): T[] {
  const unwrapped = unwrapData(raw)
  if (Array.isArray(unwrapped)) return unwrapped as T[]
  if (!isRecord(unwrapped)) return []
  for (const key of ['items', 'records', 'list', 'results', 'value']) {
    const value = unwrapped[key]
    if (Array.isArray(value)) return value as T[]
  }
  return []
}

/* ==================== Normalisers ==================== */

const COMMAND_STATUSES = ['PENDING', 'SENT', 'ACKED', 'FAILED', 'ROLLED_BACK']

export function normalizeCommandStatus(value: unknown): string {
  const normalized = text(value).toUpperCase()
  return COMMAND_STATUSES.includes(normalized) ? normalized : normalized || 'PENDING'
}

export function normalizeBatchStatus(value: unknown): string {
  const normalized = text(value).toUpperCase().replace(/[\s-]+/g, '_')
  return normalized || 'DRAFT'
}

export function normalizeCommand(raw: unknown): DispatchCommand {
  const src = isRecord(raw) ? raw : {}
  const command: DispatchCommand = {
    id: text(pick(src, 'id', 'commandId', 'command_id')),
    batchId: optionalText(pick(src, 'batchId', 'batch_id')),
    deviceId: text(pick(src, 'deviceId', 'device_id')),
    address: text(pick(src, 'address', 'point', 'pointAddress', 'point_address')),
    dataType: text(pick(src, 'dataType', 'data_type')) || 'UInt16',
    valueText: text(pick(src, 'valueText', 'value_text', 'value')),
    previousValueText: optionalText(pick(src, 'previousValueText', 'previous_value_text', 'previousValue', 'previous_value')),
    status: normalizeCommandStatus(pick(src, 'status')),
    idempotencyKey: optionalText(pick(src, 'idempotencyKey', 'idempotency_key')),
    sentAt: optionalText(pick(src, 'sentAt', 'sent_at')),
    ackedAt: optionalText(pick(src, 'ackedAt', 'acked_at')),
    readbackValue: optionalText(pick(src, 'readbackValue', 'readback_value', 'readback')),
    errorMessage: optionalText(pick(src, 'errorMessage', 'error_message', 'error')),
    createdAt: optionalText(pick(src, 'createdAt', 'created_at', 'createTime', 'create_time')),
    updatedAt: optionalText(pick(src, 'updatedAt', 'updated_at', 'updateTime', 'update_time')),
  }
  if (Object.keys(src).length) command.raw = src
  return command
}

export function normalizeEvent(raw: unknown): DispatchEvent {
  const src = isRecord(raw) ? raw : {}
  return {
    at: optionalText(pick(src, 'at', 'time', 'timestamp', 'createdAt')),
    type: text(pick(src, 'type', 'event', 'action')) || 'EVENT',
    actor: optionalText(pick(src, 'actor', 'by', 'user', 'operator')),
    detail: src.detail ?? src.payload ?? src.data,
  }
}

export function normalizeBatch(raw: unknown, fallbackId = ''): DispatchBatch {
  const src = isRecord(raw) ? raw : {}
  const commandsRaw = pick(src, 'commands', 'commandList', 'command_list')
  const eventsRaw = pick(src, 'events', 'eventLog', 'event_log')
  const commands = Array.isArray(commandsRaw) ? commandsRaw.map((item) => normalizeCommand(item)) : []
  const events = Array.isArray(eventsRaw) ? eventsRaw.map((item) => normalizeEvent(item)) : []
  const batch: DispatchBatch = {
    id: text(pick(src, 'id', 'batchId', 'batch_id')) || fallbackId,
    scenarioId: text(pick(src, 'scenarioId', 'scenario_id')),
    snapshotId: optionalText(pick(src, 'snapshotId', 'snapshot_id')),
    version: num(pick(src, 'version'), 1) || 1,
    status: normalizeBatchStatus(pick(src, 'status', 'state')),
    createdBy: optionalText(pick(src, 'createdBy', 'created_by', 'createBy')),
    approvedBy: optionalText(pick(src, 'approvedBy', 'approved_by', 'approveBy')),
    note: optionalText(pick(src, 'note', 'remark', 'comment')),
    createdAt: optionalText(pick(src, 'createdAt', 'created_at', 'createTime', 'create_time')),
    updatedAt: optionalText(pick(src, 'updatedAt', 'updated_at', 'updateTime', 'update_time')),
    commands,
    events,
  }
  if (Object.keys(src).length) batch.raw = src
  return batch
}

export function normalizeBatches(raw: unknown): DispatchBatch[] {
  return toList<unknown>(raw).map((item, index) => normalizeBatch(item, `batch-${index + 1}`))
}

export function normalizeWhitelist(raw: unknown): DispatchWhitelist {
  const src = isRecord(raw) ? raw : {}
  const whitelist: DispatchWhitelist = {
    id: text(pick(src, 'id')),
    deviceId: text(pick(src, 'deviceId', 'device_id')),
    addressPattern: text(pick(src, 'addressPattern', 'address_pattern', 'pattern')),
    dataType: text(pick(src, 'dataType', 'data_type')) || '*',
    enabled: bool(pick(src, 'enabled', 'active'), true),
    remark: optionalText(pick(src, 'remark', 'note', 'comment')),
    createdAt: optionalText(pick(src, 'createdAt', 'created_at', 'createTime', 'create_time')),
    updatedAt: optionalText(pick(src, 'updatedAt', 'updated_at', 'updateTime', 'update_time')),
  }
  if (Object.keys(src).length) whitelist.raw = src
  return whitelist
}

export function normalizeWhitelists(raw: unknown): DispatchWhitelist[] {
  return toList<unknown>(raw).map((item) => normalizeWhitelist(item))
}

/**
 * Best-effort extraction of a readable message from an axios / API error raised by `request`.
 */
export function apiErrorMessage(error: unknown, fallback: string): string {
  if (!error) return fallback
  const err = error as { message?: string; response?: { data?: { message?: string; msg?: string } } }
  const fromBody = err.response?.data?.message || err.response?.data?.msg
  if (typeof fromBody === 'string' && fromBody.trim()) return fromBody
  if (typeof err.message === 'string' && err.message.trim()) return err.message
  return fallback
}

/* ==================== Batch API ==================== */

export async function listDispatchBatches(status?: string): Promise<DispatchBatch[]> {
  const res = await request.get<unknown, unknown>('/dashboard/dispatch/batches', {
    params: status ? { status } : {},
  })
  return normalizeBatches(res)
}

export async function getDispatchBatch(id: string): Promise<DispatchBatch> {
  const res = await request.get<unknown, unknown>(`/dashboard/dispatch/batches/${encodeURIComponent(id)}`)
  return normalizeBatch(unwrapData(res), id)
}

export async function createDispatchBatch(payload: CreateBatchPayload): Promise<DispatchBatch> {
  const body: Record<string, unknown> = { scenario: payload.scenario }
  if (payload.scenarioId) body.scenarioId = payload.scenarioId
  if (payload.snapshotId) body.snapshotId = payload.snapshotId
  if (payload.note) body.note = payload.note
  const res = await request.post<unknown, unknown>('/dashboard/dispatch/batches', body)
  return normalizeBatch(unwrapData(res))
}

export async function dryRunDispatchBatch(id: string): Promise<DispatchBatch> {
  const res = await request.post<unknown, unknown>(`/dashboard/dispatch/batches/${encodeURIComponent(id)}/dry-run`)
  return normalizeBatch(unwrapData(res), id)
}

export async function approveDispatchBatch(id: string, approvedBy: string): Promise<DispatchBatch> {
  const res = await request.post<unknown, unknown>(
    `/dashboard/dispatch/batches/${encodeURIComponent(id)}/approve`,
    undefined,
    { headers: { 'X-Approved-By': approvedBy } },
  )
  return normalizeBatch(unwrapData(res), id)
}

export async function dispatchDispatchBatch(id: string): Promise<DispatchBatch> {
  const res = await request.post<unknown, unknown>(`/dashboard/dispatch/batches/${encodeURIComponent(id)}/dispatch`)
  return normalizeBatch(unwrapData(res), id)
}

export async function rollbackDispatchBatch(id: string): Promise<DispatchBatch> {
  const res = await request.post<unknown, unknown>(`/dashboard/dispatch/batches/${encodeURIComponent(id)}/rollback`)
  return normalizeBatch(unwrapData(res), id)
}

/* ==================== Whitelist API ==================== */

export async function listWhitelist(): Promise<DispatchWhitelist[]> {
  const res = await request.get<unknown, unknown>('/dashboard/dispatch/whitelist')
  return normalizeWhitelists(res)
}

export async function createWhitelist(payload: WhitelistPayload): Promise<DispatchWhitelist> {
  const res = await request.post<unknown, unknown>('/dashboard/dispatch/whitelist', payload)
  return normalizeWhitelist(unwrapData(res))
}

export async function updateWhitelist(id: string, payload: WhitelistPayload): Promise<DispatchWhitelist> {
  const res = await request.put<unknown, unknown>(`/dashboard/dispatch/whitelist/${encodeURIComponent(id)}`, payload)
  return normalizeWhitelist(unwrapData(res))
}

export async function setWhitelistEnabled(id: string, enabled: boolean): Promise<DispatchWhitelist> {
  const res = await request.patch<unknown, unknown>(
    `/dashboard/dispatch/whitelist/${encodeURIComponent(id)}/enabled`,
    undefined,
    { params: { enabled } },
  )
  return normalizeWhitelist(unwrapData(res))
}

export async function deleteWhitelist(id: string): Promise<void> {
  await request.delete<unknown, unknown>(`/dashboard/dispatch/whitelist/${encodeURIComponent(id)}`)
}
