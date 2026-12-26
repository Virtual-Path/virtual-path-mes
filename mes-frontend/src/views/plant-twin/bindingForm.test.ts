import { describe, expect, it } from 'vitest'
import {
  emptyMappingForm,
  formToMapping,
  mappingToForm,
  parseEnumMapText,
  parseSampleRawValue,
  type MappingFormModel,
} from './bindingForm'

const form = (patch: Partial<MappingFormModel> = {}): MappingFormModel => ({ ...emptyMappingForm(), ...patch })

describe('mappingToForm', () => {
  it('converts a persisted mapping into editable strings', () => {
    const result = mappingToForm({
      scale: 0.1,
      offset: -5,
      min: 0,
      max: 100,
      bitIndex: 3,
      enumMap: { '0': 'IDLE', '1': 'RUNNING' },
      enumDefault: 'IDLE',
      trueValue: 1,
      falseValue: 0,
    })
    expect(result).toEqual({
      scale: '0.1',
      offset: '-5',
      min: '0',
      max: '100',
      bitIndex: '3',
      enumMapText: '0=IDLE\n1=RUNNING',
      enumDefault: 'IDLE',
      trueValue: '1',
      falseValue: '0',
    })
  })

  it('handles empty, missing and JSON-string mappings', () => {
    expect(mappingToForm(null)).toEqual(emptyMappingForm())
    expect(mappingToForm('{"scale":2}').scale).toBe('2')
    expect(mappingToForm({ enumMap: 'not-an-object' }).enumMapText).toBe('')
  })
})

describe('parseEnumMapText', () => {
  it('parses key=value lines, commas/semicolons and colon separators', () => {
    expect(parseEnumMapText('0=IDLE\n1=RUNNING')).toEqual({ map: { '0': 'IDLE', '1': 'RUNNING' } })
    expect(parseEnumMapText('0=IDLE; 1=RUNNING, 2=ALARM')).toEqual({ map: { '0': 'IDLE', '1': 'RUNNING', '2': 'ALARM' } })
    expect(parseEnumMapText('1:RUNNING\n2:ALARM')).toEqual({ map: { '1': 'RUNNING', '2': 'ALARM' } })
    expect(parseEnumMapText('')).toEqual({ map: {} })
    expect(parseEnumMapText('   ')).toEqual({ map: {} })
  })

  it('coerces numeric / boolean scalar values', () => {
    expect(parseEnumMapText('0=0\n1=10\ntrue=true\nok=ON')).toEqual({
      map: { '0': 0, '1': 10, true: true, ok: 'ON' },
    })
  })

  it('accepts JSON objects', () => {
    expect(parseEnumMapText('{"0":"IDLE","1":"RUNNING"}')).toEqual({ map: { '0': 'IDLE', '1': 'RUNNING' } })
    expect(parseEnumMapText('{"1": true, "2": 3, "bad": {}}')).toEqual({ map: { '1': true, '2': 3 } })
  })

  it('reports invalid entries', () => {
    expect(parseEnumMapText('no-separator')).toEqual({ map: {}, invalid: 'no-separator' })
    expect(parseEnumMapText('=IDLE')).toEqual({ map: {}, invalid: '=IDLE' })
    expect(parseEnumMapText('1=')).toEqual({ map: {}, invalid: '1=' })
    expect(parseEnumMapText('0=IDLE\nbad-line')).toEqual({ map: {}, invalid: 'bad-line' })
  })
})

describe('formToMapping', () => {
  it('returns an empty mapping for a blank form', () => {
    expect(formToMapping(form(), 'number')).toEqual({ mapping: {} })
    expect(formToMapping(form(), 'enum')).toEqual({ mapping: {} })
  })

  it('builds numeric, bit, enum fields', () => {
    const { mapping, error } = formToMapping(
      form({
        scale: ' 0.1 ',
        offset: '-5',
        min: '0',
        max: '10',
        bitIndex: '2',
        enumMapText: '0=IDLE\n1=RUNNING',
        enumDefault: 'UNKNOWN',
      }),
      'enum',
    )
    expect(error).toBeUndefined()
    expect(mapping).toEqual({
      scale: 0.1,
      offset: -5,
      min: 0,
      max: 10,
      bitIndex: 2,
      enumMap: { '0': 'IDLE', '1': 'RUNNING' },
      enumDefault: 'UNKNOWN',
    })
  })

  it('coerces numeric enum default and boolean true/false values only for boolean type', () => {
    expect(formToMapping(form({ enumDefault: '0' }), 'enum').mapping.enumDefault).toBe(0)
    expect(formToMapping(form({ trueValue: '1', falseValue: 'off' }), 'boolean').mapping).toEqual({
      trueValue: 1,
      falseValue: 'off',
    })
    expect(formToMapping(form({ trueValue: '1', falseValue: '0' }), 'number').mapping).toEqual({})
  })

  it('rejects non-numeric, inverted and out-of-range fields with i18n error descriptors', () => {
    expect(formToMapping(form({ scale: 'abc' }), 'number')).toEqual({
      mapping: {},
      error: { key: '映射字段必须是数值：{field}', field: 'scale' },
    })
    expect(formToMapping(form({ max: 'NaN' }), 'number').error?.field).toBe('max')
    expect(formToMapping(form({ min: '10', max: '5' }), 'number')).toEqual({
      mapping: {},
      error: { key: 'min 不能大于 max' },
    })
    expect(formToMapping(form({ bitIndex: '1.5' }), 'number').error?.key).toBe('bitIndex 必须是 0~63 的整数')
    expect(formToMapping(form({ bitIndex: '64' }), 'number').error?.key).toBe('bitIndex 必须是 0~63 的整数')
    expect(formToMapping(form({ bitIndex: '-1' }), 'number').error?.key).toBe('bitIndex 必须是 0~63 的整数')
    expect(formToMapping(form({ enumMapText: 'oops' }), 'enum')).toEqual({
      mapping: {},
      error: { key: '枚举映射项格式应为 key=value：{item}', field: 'oops' },
    })
  })

  it('accepts boundary values', () => {
    expect(formToMapping(form({ min: '0', max: '0', bitIndex: '0' }), 'number').mapping).toEqual({
      min: 0,
      max: 0,
      bitIndex: 0,
    })
    expect(formToMapping(form({ bitIndex: '63' }), 'number').mapping).toEqual({ bitIndex: 63 })
  })
})

describe('parseSampleRawValue', () => {
  it('parses numbers, booleans and strings', () => {
    expect(parseSampleRawValue('150')).toBe(150)
    expect(parseSampleRawValue(' 12.5 ')).toBe(12.5)
    expect(parseSampleRawValue('-3')).toBe(-3)
    expect(parseSampleRawValue('true')).toBe(true)
    expect(parseSampleRawValue('false')).toBe(false)
    expect(parseSampleRawValue('ON')).toBe('ON')
    expect(parseSampleRawValue('')).toBe('')
    expect(parseSampleRawValue('   ')).toBe('')
  })
})
