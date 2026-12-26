import { normalizeMapping, type TwinMapping } from '@/api/twin'

/** Form model for the optional mapping spec (all inputs are strings). */
export interface MappingFormModel {
  scale: string
  offset: string
  min: string
  max: string
  bitIndex: string
  enumMapText: string
  enumDefault: string
  trueValue: string
  falseValue: string
}

export interface MappingFormError {
  /** i18n key (zh-CN source string, may contain `{field}` / `{item}` placeholders). */
  key: string
  field?: string
}

export function emptyMappingForm(): MappingFormModel {
  return {
    scale: '',
    offset: '',
    min: '',
    max: '',
    bitIndex: '',
    enumMapText: '',
    enumDefault: '',
    trueValue: '',
    falseValue: '',
  }
}

/** Convert a persisted mapping object into editable form strings. */
export function mappingToForm(mapping: unknown): MappingFormModel {
  const m = normalizeMapping(mapping)
  const str = (value: unknown) => (value === undefined || value === null ? '' : String(value))
  const enumMap = m.enumMap
  const enumMapText =
    enumMap && typeof enumMap === 'object' && !Array.isArray(enumMap)
      ? Object.entries(enumMap as Record<string, unknown>)
          .map(([key, value]) => `${key}=${String(value)}`)
          .join('\n')
      : ''
  return {
    scale: str(m.scale),
    offset: str(m.offset),
    min: str(m.min),
    max: str(m.max),
    bitIndex: str(m.bitIndex),
    enumMapText,
    enumDefault: str(m.enumDefault),
    trueValue: str(m.trueValue),
    falseValue: str(m.falseValue),
  }
}

function coerceScalar(raw: string): string | number | boolean {
  if (raw === 'true') return true
  if (raw === 'false') return false
  const parsed = Number(raw)
  if (raw !== '' && Number.isFinite(parsed)) return parsed
  return raw
}

/**
 * Parse the enum map textarea. Accepts either a JSON object (`{"0":"IDLE"}`) or line/`,`/`;`
 * separated `key=value` (or `key:value`) pairs (e.g. `0=IDLE\n1=RUNNING`).
 */
export function parseEnumMapText(text: string): { map: Record<string, string | number | boolean>; invalid?: string } {
  const trimmed = (text || '').trim()
  if (!trimmed) return { map: {} }
  if (trimmed.startsWith('{')) {
    try {
      const parsed = JSON.parse(trimmed)
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
        const map: Record<string, string | number | boolean> = {}
        for (const [key, value] of Object.entries(parsed)) {
          if (typeof value === 'string' || typeof value === 'number' || typeof value === 'boolean') map[key] = value
        }
        return { map }
      }
    } catch {
      // fall through to key=value parsing
    }
  }
  const map: Record<string, string | number | boolean> = {}
  for (const piece of trimmed.split(/[\n,;]+/)) {
    const item = piece.trim()
    if (!item) continue
    const equals = item.indexOf('=')
    const colon = item.indexOf(':')
    const sep = equals >= 0 ? equals : colon
    if (sep <= 0 || sep >= item.length - 1) return { map: {}, invalid: item }
    const key = item.slice(0, sep).trim()
    const rawValue = item.slice(sep + 1).trim()
    if (!key || !rawValue) return { map: {}, invalid: item }
    map[key] = coerceScalar(rawValue)
  }
  return { map }
}

/**
 * Build the mapping object from the form. Blank numeric fields are omitted; invalid values return
 * an i18n error descriptor instead of throwing.
 */
export function formToMapping(
  form: MappingFormModel,
  valueType: string,
): { mapping: TwinMapping; error?: MappingFormError } {
  const mapping: TwinMapping = {}
  const numericFields: Array<'scale' | 'offset' | 'min' | 'max'> = ['scale', 'offset', 'min', 'max']
  for (const field of numericFields) {
    const raw = (form[field] || '').trim()
    if (raw === '') continue
    const parsed = Number(raw)
    if (!Number.isFinite(parsed)) {
      return { mapping: {}, error: { key: '映射字段必须是数值：{field}', field } }
    }
    mapping[field] = parsed
  }
  if (mapping.min !== undefined && mapping.max !== undefined && mapping.min > mapping.max) {
    return { mapping: {}, error: { key: 'min 不能大于 max' } }
  }
  const bitRaw = (form.bitIndex || '').trim()
  if (bitRaw !== '') {
    const bit = Number(bitRaw)
    if (!Number.isInteger(bit) || bit < 0 || bit > 63) {
      return { mapping: {}, error: { key: 'bitIndex 必须是 0~63 的整数' } }
    }
    mapping.bitIndex = bit
  }
  const enumText = (form.enumMapText || '').trim()
  if (enumText !== '') {
    const parsed = parseEnumMapText(enumText)
    if (parsed.invalid !== undefined) {
      return { mapping: {}, error: { key: '枚举映射项格式应为 key=value：{item}', field: parsed.invalid } }
    }
    if (Object.keys(parsed.map).length) mapping.enumMap = parsed.map
  }
  const enumDefault = (form.enumDefault || '').trim()
  if (enumDefault !== '') mapping.enumDefault = coerceScalar(enumDefault)
  if ((valueType || '').toLowerCase() === 'boolean') {
    const trueValue = (form.trueValue || '').trim()
    const falseValue = (form.falseValue || '').trim()
    if (trueValue !== '') mapping.trueValue = coerceScalar(trueValue)
    if (falseValue !== '') mapping.falseValue = coerceScalar(falseValue)
  }
  return { mapping }
}

/** Parse the dry-run sample raw value input: numbers / booleans / otherwise string. */
export function parseSampleRawValue(raw: string): unknown {
  const trimmed = (raw ?? '').trim()
  if (trimmed === '') return ''
  if (trimmed === 'true') return true
  if (trimmed === 'false') return false
  const parsed = Number(trimmed)
  if (Number.isFinite(parsed)) return parsed
  return trimmed
}
