import type { DispatchBatch, DispatchWhitelist } from '@/api/dispatch'

type TagType = 'success' | 'danger' | 'warning' | 'info' | 'primary'

/** Element Plus tag type for a dispatch batch status. */
export function batchStatusTagType(status: string | undefined | null): TagType {
  switch (String(status || '').toUpperCase()) {
    case 'COMPLETED':
      return 'success'
    case 'FAILED':
      return 'danger'
    case 'APPROVED':
      return 'primary'
    case 'DRY_RUN':
    case 'DISPATCHING':
      return 'warning'
    default:
      return 'info'
  }
}

/** i18n key (or raw status) for a dispatch batch status label. */
export function batchStatusLabelKey(status: string | undefined | null): string {
  const value = String(status || '').toUpperCase()
  const keys: Record<string, string> = {
    DRAFT: '草稿',
    DRY_RUN: '已干跑',
    APPROVED: '已审批',
    DISPATCHING: '下发中',
    COMPLETED: '已完成',
    FAILED: '失败',
    ROLLED_BACK: '已回滚',
  }
  return keys[value] || value || '-'
}

/** Element Plus tag type for a dispatch command status. */
export function commandStatusTagType(status: string | undefined | null): TagType {
  switch (String(status || '').toUpperCase()) {
    case 'ACKED':
      return 'success'
    case 'FAILED':
      return 'danger'
    case 'SENT':
      return 'warning'
    case 'ROLLED_BACK':
      return 'info'
    default:
      return 'info'
  }
}

/** i18n key (or raw status) for a dispatch command status label. */
export function commandStatusLabelKey(status: string | undefined | null): string {
  const value = String(status || '').toUpperCase()
  const keys: Record<string, string> = {
    PENDING: '待发送',
    SENT: '已发送',
    ACKED: '已确认',
    FAILED: '失败',
    ROLLED_BACK: '已回滚',
  }
  return keys[value] || value || '-'
}

/** Action availability derived from the server-side batch state machine. */
export function batchActions(status: string | undefined | null): {
  canDryRun: boolean
  canApprove: boolean
  canDispatch: boolean
  canRollback: boolean
} {
  const value = String(status || '').toUpperCase()
  return {
    canDryRun: value === 'DRAFT' || value === 'DRY_RUN',
    canApprove: value === 'DRAFT' || value === 'DRY_RUN',
    canDispatch: value === 'APPROVED',
    canRollback: value === 'COMPLETED' || value === 'FAILED',
  }
}

export type ScenarioParseResult =
  | { ok: true; scenario: Record<string, unknown> }
  | { ok: false; code: 'EMPTY' | 'SYNTAX' | 'NOT_OBJECT'; message?: string }

/** Parses pasted Scenario v1 JSON text into a plain object. */
export function parseScenarioJson(text: string): ScenarioParseResult {
  const trimmed = (text || '').trim()
  if (!trimmed) return { ok: false, code: 'EMPTY' }
  let parsed: unknown
  try {
    parsed = JSON.parse(trimmed)
  } catch (error) {
    return { ok: false, code: 'SYNTAX', message: error instanceof Error ? error.message : String(error) }
  }
  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
    return { ok: false, code: 'NOT_OBJECT' }
  }
  return { ok: true, scenario: parsed as Record<string, unknown> }
}

/** Localised error text for a failed scenario parse. */
export function scenarioParseError(
  result: Extract<ScenarioParseResult, { ok: false }>,
  t: (key: string, params?: Record<string, unknown>) => string,
): string {
  if (result.code === 'EMPTY') return t('请输入 Scenario JSON')
  if (result.code === 'NOT_OBJECT') return t('Scenario JSON 必须是对象')
  return t('JSON 格式错误：{message}', { message: result.message || '' })
}

/** Format an ISO timestamp as `YYYY-MM-DD HH:mm:ss` (local time); invalid values are shown verbatim. */
export function formatDateTime(value: string | undefined | null): string {
  if (!value) return '-'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return String(value)
  const pad = (part: number) => String(part).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

/** Pretty-prints the detail payload of a batch event. */
export function formatEventDetail(detail: unknown): string {
  if (detail === undefined || detail === null) return ''
  if (typeof detail === 'string') return detail
  try {
    return JSON.stringify(detail)
  } catch {
    return String(detail)
  }
}

/** Data type choices offered by the whitelist editor (`*` matches any type). */
export const WHITELIST_DATA_TYPES = ['*', 'UInt16', 'Int16', 'UInt32', 'Int32', 'Float32']

export interface WhitelistForm {
  id?: string
  deviceId: string
  addressPattern: string
  dataType: string
  enabled: boolean
  remark: string
}

export function emptyWhitelistForm(): WhitelistForm {
  return { deviceId: '', addressPattern: '', dataType: '*', enabled: true, remark: '' }
}

export function whitelistToForm(entry: DispatchWhitelist): WhitelistForm {
  return {
    id: entry.id,
    deviceId: entry.deviceId,
    addressPattern: entry.addressPattern,
    dataType: entry.dataType || '*',
    enabled: entry.enabled,
    remark: entry.remark || '',
  }
}

/** Client-side validation mirroring the backend whitelist rules; returns an error key or null. */
export function validateWhitelistForm(form: WhitelistForm): string | null {
  const deviceId = (form.deviceId || '').trim()
  const pattern = (form.addressPattern || '').trim()
  if (!deviceId) return '请输入设备 ID'
  if (!/^[A-Za-z0-9_.:-]{1,64}$/.test(deviceId)) return '设备 ID 格式不合法'
  if (!pattern) return '请输入地址或前缀模式'
  if (!/^(\*|[A-Za-z0-9_:.-]+\*?)$/.test(pattern)) return '地址模式格式不合法（示例：holding:40001 或 holding:400*）'
  return null
}

/** Counts commands by status for batch summaries. */
export function countCommands(batch: DispatchBatch): Record<string, number> {
  const counts: Record<string, number> = {}
  for (const command of batch.commands || []) {
    const key = String(command.status || 'PENDING').toUpperCase()
    counts[key] = (counts[key] || 0) + 1
  }
  return counts
}
