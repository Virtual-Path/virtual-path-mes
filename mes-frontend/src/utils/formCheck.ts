import { translate } from '@/i18n'

export type FormCheckLevel = 'error' | 'warning' | 'info'
export type FormCheckStatus = 'pass' | 'warning' | 'error'

export interface FormCheckIssue {
  field: string
  level: FormCheckLevel
  message: string
  suggestion?: string
}

export interface FormCheckResult {
  success?: boolean
  entity_type?: string
  score: number
  status: FormCheckStatus
  summary: string
  issues: FormCheckIssue[]
  source?: 'ai' | 'local'
  llm_used?: boolean
  ai_review?: string | null
}

const PLACEHOLDER_WORDS = ['test', '测试', 'xxx', 'asdf', 'qwerty', '123456', 'demo', '示例', '占位', 'todo']
const CODE_RE = /^[A-Za-z0-9\u4e00-\u9fa5][A-Za-z0-9\u4e00-\u9fa5_-]*$/
const BOM_CODE_RE = /^[A-Za-z0-9_-]+$/
const VERSION_RE = /^[Vv]?\d+(\.\d+){0,2}$/
const ID_RE = /^\d+$/

const text = (value: unknown) => (value === null || value === undefined ? '' : String(value).trim())
const numberOrNull = (value: unknown): number | null => {
  if (value === null || value === undefined || value === '' || typeof value === 'boolean') return null
  const n = Number(value)
  return Number.isFinite(n) ? n : null
}
const isPositiveId = (value: unknown) => {
  const v = text(value)
  return ID_RE.test(v) && Number(v) > 0
}
const hasPlaceholder = (value: string) => PLACEHOLDER_WORDS.some(word => value.toLowerCase().includes(word))
const looksRepetitive = (value: string) => {
  const compact = value.replace(/\s+/g, '')
  return compact.length >= 4 && new Set(compact.split('')).size === 1
}

const FIELD_LABELS: Record<string, string> = {
  materialCode: '物料编码',
  materialName: '物料名称',
  materialType: '物料类型',
  unit: '单位',
  spec: '规格型号',
  defaultPrice: '单价',
  minStock: '最低库存',
  maxStock: '最高库存',
  status: '状态',
  description: '备注',
  bomCode: 'BOM编号',
  bomName: 'BOM名称',
  productId: '产品',
  productQuantity: '产出数量',
  version: '版本',
  materialId: '物料',
  quantity: '数量',
  scrapRate: '损耗率(%)',
  sequence: '工序序号',
  remark: '备注',
  lineCode: '生产线编码',
  lineName: '生产线名称',
  workstationCode: '工位编码',
  workstationName: '工位名称',
  productionLineId: '所属生产线',
  capacityPerHour: '每小时产能',
  isBottleneck: '瓶颈设备',
  warehouse: '仓库',
  batchNo: '批次',
  mode: '调整方式',
  amount: '调整数量',
}
const labelOf = (field: string) => translate(FIELD_LABELS[field] || field)

function push(issues: FormCheckIssue[], field: string, level: FormCheckLevel, message: string) {
  issues.push({ field, level, message })
}

function checkRequiredText(
  issues: FormCheckIssue[],
  data: Record<string, unknown>,
  field: string,
  minLen = 1,
  maxLen = 100,
  checkQuality = true,
): string {
  const label = labelOf(field)
  const value = text(data[field])
  if (!value) {
    push(issues, field, 'error', translate('{label}不能为空', { label }))
    return ''
  }
  if (value.length > maxLen) {
    push(issues, field, 'error', translate('{label}长度不能超过 {max} 个字符', { label, max: maxLen }))
  } else if (value.length < minLen) {
    push(issues, field, 'warning', translate('{label}过短，建议至少 {min} 个字符', { label, min: minLen }))
  }
  if (checkQuality && hasPlaceholder(value)) {
    push(issues, field, 'warning', translate('{label}疑似测试或占位内容', { label }))
  }
  if (checkQuality && looksRepetitive(value)) {
    push(issues, field, 'warning', translate('{label}包含大量重复字符', { label }))
  }
  return value
}

function checkCode(
  issues: FormCheckIssue[],
  data: Record<string, unknown>,
  field: string,
  strictPattern = false,
): string {
  const label = labelOf(field)
  const value = checkRequiredText(issues, data, field, 3, 50)
  if (!value) return ''
  if (/\s/.test(value)) {
    push(issues, field, 'error', translate('{label}不能包含空格', { label }))
  } else if (strictPattern && !BOM_CODE_RE.test(value)) {
    push(issues, field, 'error', translate('{label}只能包含字母、数字、横线和下划线', { label }))
  } else if (!strictPattern && !CODE_RE.test(value)) {
    push(issues, field, 'warning', translate('{label}建议仅使用字母、数字、中文、横线和下划线', { label }))
  }
  return value
}

function checkEnum(
  issues: FormCheckIssue[],
  data: Record<string, unknown>,
  field: string,
  allowed: string[],
  defaultOk?: string,
) {
  const value = text(data[field])
  if (!value) {
    if (!defaultOk) push(issues, field, 'error', translate('请选择{label}', { label: labelOf(field) }))
    return
  }
  if (!allowed.includes(value)) {
    push(issues, field, 'error', translate('{label}取值无效：{value}', { label: labelOf(field), value }))
  }
}

function checkNumberRange(
  issues: FormCheckIssue[],
  field: string,
  value: unknown,
  opts: { required?: boolean; min?: number; max?: number; tooLarge?: number; allowZero?: boolean } = {},
): number | null {
  const label = labelOf(field)
  const n = numberOrNull(value)
  if (n === null) {
    if (opts.required) push(issues, field, 'error', translate('{label}必须是有效数字', { label }))
    return null
  }
  if (opts.min !== undefined && n < opts.min) {
    push(issues, field, 'error', translate('{label}不能小于 {min}', { label, min: opts.min }))
    return n
  }
  if (opts.max !== undefined && n > opts.max) {
    push(issues, field, 'error', translate('{label}不能大于 {max}', { label, max: opts.max }))
    return n
  }
  if (opts.allowZero === false && n === 0) {
    push(issues, field, 'error', translate('{label}必须大于 0', { label }))
    return n
  }
  if (opts.tooLarge !== undefined && Math.abs(n) > opts.tooLarge) {
    push(issues, field, 'warning', translate('{label}数值较大，请确认单位', { label }))
  }
  return n
}

function checkMaterial(issues: FormCheckIssue[], d: Record<string, unknown>) {
  checkCode(issues, d, 'materialCode')
  checkRequiredText(issues, d, 'materialName', 2, 200)
  const type = text(d.materialType)
  const legacy: Record<string, string> = { 原材料: 'RAW', 半成品: 'SEMI', 成品: 'FINISHED', 辅助: 'SUPPLY', 辅助材料: 'SUPPLY' }
  if (!type) push(issues, 'materialType', 'error', translate('请选择{label}', { label: labelOf('materialType') }))
  else if (legacy[type]) push(issues, 'materialType', 'error', translate('旧版物料类型「{value}」应使用标准编码', { value: type }))
  else if (!['RAW', 'SEMI', 'FINISHED', 'SUPPLY'].includes(type)) {
    push(issues, 'materialType', 'error', translate('物料类型无效：{value}', { value: type }))
  }
  checkRequiredText(issues, d, 'unit', 1, 20, false)
  const spec = text(d.spec)
  if (spec.length > 200) push(issues, 'spec', 'error', translate('{label}长度不能超过 {max} 个字符', { label: labelOf('spec'), max: 200 }))
  const price = checkNumberRange(issues, 'defaultPrice', d.defaultPrice, { required: true, min: 0, tooLarge: 1000000 })
  if (price === 0) push(issues, 'defaultPrice', 'warning', translate('默认单价为 0，请确认是否免费或尚未定价'))
  const minStock = numberOrNull(d.minStock) ?? 0
  const maxStock = numberOrNull(d.maxStock) ?? 0
  if (minStock < 0 || maxStock < 0) push(issues, 'minStock', 'error', translate('库存上下限不能小于 0'))
  else if (minStock > maxStock) push(issues, 'maxStock', 'error', translate('最高库存不能小于最低库存'))
  else if (minStock === 0 && maxStock === 0) push(issues, 'minStock', 'info', translate('未设置库存上下限，低库存预警可能不准确'))
  checkEnum(issues, d, 'status', ['ACTIVE', 'INACTIVE'], 'ACTIVE')
  if (text(d.description).length > 300) push(issues, 'description', 'warning', translate('{label}超过 {max} 个字符，可能不易阅读', { label: labelOf('description'), max: 300 }))
}

function checkBom(issues: FormCheckIssue[], d: Record<string, unknown>, ctx: Record<string, any>) {
  checkCode(issues, d, 'bomCode', true)
  checkRequiredText(issues, d, 'bomName', 2, 100)
  if (!isPositiveId(d.productId)) {
    push(issues, 'productId', 'error', translate('请选择有效的{label}', { label: labelOf('productId') }))
  } else if (ctx.productType && ctx.productType !== 'FINISHED') {
    push(issues, 'productId', 'warning', translate('所选产品类型为 {type}，非常见的成品类型 FINISHED', { type: ctx.productType }))
  }
  checkNumberRange(issues, 'productQuantity', d.productQuantity, { required: true, min: 0, allowZero: false, tooLarge: 100000 })
  const version = text(d.version)
  if (version.length > 20) push(issues, 'version', 'error', translate('{label}长度不能超过 {max} 个字符', { label: labelOf('version'), max: 20 }))
  else if (version && !VERSION_RE.test(version)) push(issues, 'version', 'warning', translate('版本格式不常见，建议使用 V1.0 / V1.1 格式'))
  checkEnum(issues, d, 'status', ['DRAFT', 'VALIDATED', 'PUBLISHED', 'RELEASED'], 'DRAFT')
  if (ctx.itemCount === 0 && ['PUBLISHED', 'RELEASED', 'VALIDATED'].includes(text(d.status).toUpperCase())) {
    push(issues, 'status', 'warning', translate('BOM 尚无物料明细，不建议直接设为已发布/已验证'))
  }
  if (text(d.description).length > 500) push(issues, 'description', 'warning', translate('{label}超过 {max} 个字符，可能不易阅读', { label: labelOf('description'), max: 500 }))
}

function checkBomItem(issues: FormCheckIssue[], d: Record<string, unknown>, ctx: Record<string, any>) {
  if (!isPositiveId(d.materialId)) push(issues, 'materialId', 'error', translate('请选择{label}', { label: labelOf('materialId') }))
  checkNumberRange(issues, 'quantity', d.quantity, { required: true, min: 0, allowZero: false, tooLarge: 1000000 })
  const unit = text(d.unit)
  if (unit.length > 20) push(issues, 'unit', 'error', translate('{label}长度不能超过 {max} 个字符', { label: labelOf('unit'), max: 20 }))
  else if (unit && ctx.materialUnit && unit !== text(ctx.materialUnit)) {
    push(issues, 'unit', 'warning', translate('单位与物料默认单位不一致'))
  }
  const scrap = numberOrNull(d.scrapRate) ?? 0
  if (scrap < 0 || scrap > 100) push(issues, 'scrapRate', 'error', translate('损耗率必须在 0 到 100 之间'))
  else if (scrap > 30) push(issues, 'scrapRate', 'warning', translate('损耗率偏高，请确认是否按百分比填写'))
  const sequence = numberOrNull(d.sequence) ?? 0
  if (sequence < 0) push(issues, 'sequence', 'error', translate('{label}不能小于 0', { label: labelOf('sequence') }))
  else if (!Number.isInteger(sequence)) push(issues, 'sequence', 'warning', translate('工序序号建议使用整数'))
  const id = text(d.materialId)
  const existing = Array.isArray(ctx.existingMaterialIds) ? ctx.existingMaterialIds.map((x: unknown) => text(x)) : []
  if (id && existing.includes(id)) push(issues, 'materialId', 'warning', translate('当前 BOM 已包含该物料行项'))
  if (text(d.remark).length > 200) push(issues, 'remark', 'warning', translate('{label}超过 {max} 个字符，可能不易阅读', { label: labelOf('remark'), max: 200 }))
}

function checkProductionLine(issues: FormCheckIssue[], d: Record<string, unknown>) {
  checkCode(issues, d, 'lineCode')
  checkRequiredText(issues, d, 'lineName', 2, 100)
  checkEnum(issues, d, 'status', ['NORMAL', 'STOPPED'], 'NORMAL')
}

function checkWorkstation(issues: FormCheckIssue[], d: Record<string, unknown>) {
  checkCode(issues, d, 'workstationCode')
  checkRequiredText(issues, d, 'workstationName', 2, 100)
  if (!isPositiveId(d.productionLineId)) {
    push(issues, 'productionLineId', 'error', translate('请选择{label}', { label: labelOf('productionLineId') }))
  }
  checkEnum(issues, d, 'status', ['IDLE', 'RUNNING', 'STOPPED'], 'IDLE')
  const capacity = numberOrNull(d.capacityPerHour)
  if (capacity === null) push(issues, 'capacityPerHour', 'warning', translate('未填写每小时产能，将使用默认值 100'))
  else if (capacity < 0) push(issues, 'capacityPerHour', 'error', translate('{label}不能小于 0', { label: labelOf('capacityPerHour') }))
  else if (capacity === 0) push(issues, 'capacityPerHour', 'warning', translate('每小时产能为 0，可能无法参与排产'))
  else if (capacity > 1000000) push(issues, 'capacityPerHour', 'warning', translate('{label}数值较大，请确认单位', { label: labelOf('capacityPerHour') }))
  const bottleneck = numberOrNull(d.isBottleneck)
  if (d.isBottleneck !== null && d.isBottleneck !== undefined && text(d.isBottleneck) !== '') {
    if (bottleneck === null || ![0, 1].includes(bottleneck)) {
      push(issues, 'isBottleneck', 'error', translate('{label}取值无效：{value}', { label: labelOf('isBottleneck'), value: text(d.isBottleneck) }))
    } else if (bottleneck === 1 && (capacity === null || capacity <= 0)) {
      push(issues, 'isBottleneck', 'warning', translate('标记为瓶颈设备但未填写有效产能'))
    }
  }
}

function checkInventoryInit(issues: FormCheckIssue[], d: Record<string, unknown>, ctx: Record<string, any>) {
  checkNumberRange(issues, 'quantity', d.quantity, { required: true, min: 0, allowZero: false, tooLarge: 1000000000 })
  if (text(d.warehouse).length > 50) push(issues, 'warehouse', 'error', translate('{label}长度不能超过 {max} 个字符', { label: labelOf('warehouse'), max: 50 }))
  const batch = text(d.batchNo)
  if (batch.length > 100) push(issues, 'batchNo', 'error', translate('{label}长度不能超过 {max} 个字符', { label: labelOf('batchNo'), max: 100 }))
  else if (/\s/.test(batch)) push(issues, 'batchNo', 'warning', translate('批次号包含空格，可能影响检索与追溯'))
  if (ctx.hasDuplicate === true) push(issues, 'warehouse', 'error', translate('该物料在相同仓库和批次下已有库存记录'))
  if (text(d.remark).length > 200) push(issues, 'remark', 'warning', translate('{label}超过 {max} 个字符，可能不易阅读', { label: labelOf('remark'), max: 200 }))
}

function checkInventoryAdjust(issues: FormCheckIssue[], d: Record<string, unknown>, ctx: Record<string, any>) {
  const mode = text(d.mode).toLowerCase()
  if (!['in', 'out'].includes(mode)) push(issues, 'mode', 'error', translate('{label}取值无效：{value}', { label: labelOf('mode'), value: mode }))
  const amount = checkNumberRange(issues, 'amount', d.amount, { required: true, min: 0, allowZero: false })
  if (mode === 'out' && amount !== null && amount > 0) {
    const available = numberOrNull(ctx.availableQuantity)
    if (available !== null && amount > available + 1e-9) {
      push(issues, 'amount', 'error', translate('出库数量({amount})不能超过可用库存({available})', { amount, available }))
    }
  }
  if (!text(d.remark)) push(issues, 'remark', 'info', translate('建议填写调整原因，便于追溯'))
}

export function runLocalFormCheck(
  entityType: string,
  data: Record<string, any> = {},
  context: Record<string, any> = {},
): FormCheckResult {
  const issues: FormCheckIssue[] = []
  const d = data || {}
  const ctx = context || {}
  switch (entityType) {
    case 'material': checkMaterial(issues, d); break
    case 'bom': checkBom(issues, d, ctx); break
    case 'bomItem': checkBomItem(issues, d, ctx); break
    case 'productionLine': checkProductionLine(issues, d); break
    case 'workstation': checkWorkstation(issues, d); break
    case 'inventoryInit': checkInventoryInit(issues, d, ctx); break
    case 'inventoryAdjust': checkInventoryAdjust(issues, d, ctx); break
    default: break
  }
  const errors = issues.filter(i => i.level === 'error').length
  const warnings = issues.filter(i => i.level === 'warning').length
  const infos = issues.filter(i => i.level === 'info').length
  const score = Math.max(0, 100 - errors * 25 - warnings * 8 - infos * 2)
  let status: FormCheckStatus = 'pass'
  let summary = translate('输入准确完整，可以保存')
  if (errors) {
    status = 'error'
    summary = translate('发现 {errors} 个错误、{warnings} 个提醒，请修正后再保存', { errors, warnings })
  } else if (warnings) {
    status = 'warning'
    summary = translate('未发现阻断性问题，但有 {warnings} 个提醒建议确认', { warnings })
  } else if (infos) {
    status = 'warning'
    summary = translate('输入基本准确，附有优化建议')
  }
  return { success: true, entity_type: entityType, score, status, summary, issues, source: 'local', llm_used: false }
}

export function normalizeFormCheckResult(raw: any): FormCheckResult {
  const issues = Array.isArray(raw?.issues)
    ? raw.issues.map((item: any) => ({
        field: String(item?.field || ''),
        level: (['error', 'warning', 'info'].includes(item?.level) ? item.level : 'info') as FormCheckLevel,
        message: String(item?.message || ''),
        suggestion: item?.suggestion ? String(item.suggestion) : undefined,
      }))
    : []
  const score = Number.isFinite(Number(raw?.score)) ? Math.max(0, Math.min(100, Math.round(Number(raw.score)))) : 100
  const status: FormCheckStatus = ['pass', 'warning', 'error'].includes(raw?.status) ? raw.status : 'pass'
  return {
    success: raw?.success !== false,
    entity_type: raw?.entity_type,
    score,
    status,
    summary: String(raw?.summary || ''),
    issues,
    source: 'ai',
    llm_used: Boolean(raw?.llm_used),
    ai_review: raw?.ai_review ? String(raw.ai_review) : null,
  }
}
