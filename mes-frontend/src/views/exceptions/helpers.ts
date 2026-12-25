import type { ExceptionCase, ExceptionRule } from '@/api/exceptions'
import { DEFAULT_ACTION_CONFIG, EXCEPTION_LEVELS, parseJsonObjectText } from '@/api/exceptions'

type TagType = 'success' | 'danger' | 'warning' | 'info' | 'primary'

const LEVEL_LABEL_KEYS: Record<string, string> = {
  AUTO_RESOLVE: '自动处置',
  DEGRADE: '降级运行',
  MANUAL: '人工介入',
}

const STATUS_LABEL_KEYS: Record<string, string> = {
  OPEN: '待处理',
  AUTO_RESOLVED: '自动处置',
  DEGRADED: '已降级',
  ESCALATED: '已升级',
  RESOLVED: '已解决',
}

const SOURCE_LABEL_KEYS: Record<string, string> = {
  ALARM: '报警',
  QUALITY: '质量',
  DEVICE: '设备',
  MANUAL: '人工',
}

/** Element Plus tag type for a grading level/action. */
export function levelTagType(level: string | undefined | null): TagType {
  switch (String(level || '').toUpperCase()) {
    case 'AUTO_RESOLVE':
      return 'success'
    case 'DEGRADE':
      return 'warning'
    case 'MANUAL':
      return 'danger'
    default:
      return 'info'
  }
}

/** i18n key (or raw value) for a grading level/action label. */
export function levelLabelKey(level: string | undefined | null): string {
  const value = String(level || '').toUpperCase()
  return LEVEL_LABEL_KEYS[value] || value || '-'
}

/** Element Plus tag type for an exception case status. */
export function caseStatusTagType(status: string | undefined | null): TagType {
  switch (String(status || '').toUpperCase()) {
    case 'AUTO_RESOLVED':
    case 'RESOLVED':
      return 'success'
    case 'DEGRADED':
      return 'warning'
    case 'OPEN':
    case 'ESCALATED':
      return 'danger'
    default:
      return 'info'
  }
}

/** i18n key (or raw value) for an exception case status label. */
export function caseStatusLabelKey(status: string | undefined | null): string {
  const value = String(status || '').toUpperCase()
  return STATUS_LABEL_KEYS[value] || value || '-'
}

/** i18n key (or raw value) for a case source type label. */
export function sourceTypeLabelKey(sourceType: string | undefined | null): string {
  const value = String(sourceType || '').toUpperCase()
  return SOURCE_LABEL_KEYS[value] || value || '-'
}

/** Action availability derived from the case state machine. */
export function caseActions(status: string | undefined | null): { canResolve: boolean; canEscalate: boolean } {
  const value = String(status || '').toUpperCase()
  return {
    canResolve: ['OPEN', 'ESCALATED', 'DEGRADED'].includes(value),
    canEscalate: value === 'OPEN',
  }
}

/** Format an ISO timestamp as `YYYY-MM-DD HH:mm:ss` (local time); invalid values are shown verbatim. */
export function formatDateTime(value: string | undefined | null): string {
  if (!value) return '-'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return String(value)
  const pad = (part: number) => String(part).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

/** Pretty-print any JSON value (facts, condition, config). */
export function prettyJson(value: unknown): string {
  if (value === undefined) return ''
  try {
    return JSON.stringify(value, null, 2) ?? String(value)
  } catch {
    return String(value)
  }
}

function prettyIfJson(raw: string): string {
  try {
    return JSON.stringify(JSON.parse(raw), null, 2)
  } catch {
    return raw
  }
}

/* ==================== Rule form ==================== */

export interface RuleForm {
  id?: string
  name: string
  priority: number
  enabled: boolean
  level: string
  conditionJson: string
  actionConfig: string
}

export const RULE_CONDITION_PLACEHOLDER =
  '{"alarmLevel":"CRITICAL","source":"device"} 或 {"qualityDefectRateGt":0.05}'

export function emptyRuleForm(): RuleForm {
  return {
    name: '',
    priority: 100,
    enabled: true,
    level: 'MANUAL',
    conditionJson: '{\n  "deviceStatus": "FAULT"\n}',
    actionConfig: DEFAULT_ACTION_CONFIG,
  }
}

export function ruleToForm(rule: ExceptionRule): RuleForm {
  return {
    id: rule.id,
    name: rule.name,
    priority: rule.priority,
    enabled: rule.enabled,
    level: String(rule.level || 'MANUAL').toUpperCase(),
    conditionJson: prettyIfJson(rule.conditionJson || '{}'),
    actionConfig: prettyIfJson(rule.actionConfig || '{}'),
  }
}

/**
 * Validates the rule editor form. Returns an i18n error key (or literal message key) or null.
 */
export function validateRuleForm(form: RuleForm): string | null {
  const name = (form.name || '').trim()
  if (!name) return '请输入规则名称'
  if (name.length > 200) return '规则名称不能超过 200 个字符'
  const priority = Number(form.priority)
  if (!Number.isInteger(priority) || priority < 0 || priority > 1000000) return '优先级必须为 0 到 1000000 的整数'
  if (!(EXCEPTION_LEVELS as string[]).includes(String(form.level || '').toUpperCase())) return '请选择处置级别'
  const condition = parseJsonObjectText(form.conditionJson)
  if (!condition.ok) return condition.error || 'JSON 格式不合法'
  const actionConfig = parseJsonObjectText(form.actionConfig)
  if (!actionConfig.ok) return actionConfig.error || 'JSON 格式不合法'
  return null
}

/** Builds a compact payload from the editor form (`priority` coerced to a number). */
export function ruleFormPayload(form: RuleForm) {
  return {
    name: form.name.trim(),
    priority: Number(form.priority),
    enabled: !!form.enabled,
    conditionJson: JSON.stringify(JSON.parse(form.conditionJson)),
    level: String(form.level).toUpperCase(),
    actionConfig: JSON.stringify(JSON.parse(form.actionConfig || '{}')),
  }
}

/* ==================== Evaluate form ==================== */

export interface EvaluateForm {
  sourceType: string
  sourceId: string
  deviceId: string
  title: string
  detail: string
  factsJson: string
}

export interface EvaluatePreset {
  key: string
  labelKey: string
  form: EvaluateForm
}

/** Demo presets matching the seeded rules so the grading flow can be triggered from the UI. */
export const EVALUATE_PRESETS: EvaluatePreset[] = [
  {
    key: 'critical-alarm',
    labelKey: '严重设备报警（自动处置）',
    form: {
      sourceType: 'ALARM',
      sourceId: 'alarm-1001',
      deviceId: 'line-mes-01',
      title: '主轴温度严重超限',
      detail: '温度传感器读数超过 90°C 且持续上升',
      factsJson: '{\n  "alarmLevel": "CRITICAL",\n  "source": "device",\n  "temperature": 92\n}',
    },
  },
  {
    key: 'device-fault',
    labelKey: '设备故障（降级运行）',
    form: {
      sourceType: 'DEVICE',
      sourceId: 'dev-fault-01',
      deviceId: 'PLC-01',
      title: '伺服轴报故障',
      detail: '驱动器上报 FAULT 状态',
      factsJson: '{\n  "deviceStatus": "FAULT"\n}',
    },
  },
  {
    key: 'quality-defect',
    labelKey: '质量不良率超标（降级运行）',
    form: {
      sourceType: 'QUALITY',
      sourceId: 'qc-batch-77',
      deviceId: 'line-mes-01',
      title: '批次不良率超过 5%',
      detail: '抽检不良率 8%',
      factsJson: '{\n  "qualityDefectRate": 0.08\n}',
    },
  },
  {
    key: 'order-delay',
    labelKey: '工单延误（人工介入）',
    form: {
      sourceType: 'MANUAL',
      sourceId: 'wo_201',
      deviceId: '',
      title: '工单已延误 45 分钟',
      detail: '等待物料导致开工延误',
      factsJson: '{\n  "delayMinutes": 45\n}',
    },
  },
]

export function emptyEvaluateForm(): EvaluateForm {
  return {
    sourceType: EVALUATE_PRESETS[0].form.sourceType,
    sourceId: '',
    deviceId: '',
    title: '',
    detail: '',
    factsJson: '{\n  \n}',
  }
}

/** Returns an i18n error key or null when the evaluate form is valid. */
export function validateEvaluateForm(form: EvaluateForm): string | null {
  if (!(form.title || '').trim()) return '请输入异常标题'
  const facts = parseJsonObjectText(form.factsJson)
  if (!facts.ok) return facts.error || 'JSON 格式不合法'
  return null
}

/** Builds the evaluate request payload; assumes {@link validateEvaluateForm} passed. */
export function evaluatePayload(form: EvaluateForm) {
  const facts = parseJsonObjectText(form.factsJson).value || {}
  return {
    sourceType: String(form.sourceType || 'MANUAL').toUpperCase(),
    sourceId: form.sourceId.trim() || undefined,
    deviceId: form.deviceId.trim() || undefined,
    title: form.title.trim(),
    detail: form.detail.trim() || undefined,
    facts,
  }
}

/** Short single-line JSON preview for table cells. */
export function compactJson(raw: string, maxLength = 80): string {
  const compact = (raw || '').replace(/\s+/g, ' ').trim()
  return compact.length > maxLength ? `${compact.slice(0, maxLength)}…` : compact
}

/** Whether the detail drawer should offer the resolve button. */
export function canResolveCase(item: ExceptionCase): boolean {
  return caseActions(item.status).canResolve
}
