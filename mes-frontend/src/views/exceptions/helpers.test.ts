import { describe, expect, it } from 'vitest'
import type { ExceptionCase, ExceptionRule } from '@/api/exceptions'
import {
  EVALUATE_PRESETS,
  caseActions,
  caseStatusLabelKey,
  caseStatusTagType,
  compactJson,
  emptyEvaluateForm,
  emptyRuleForm,
  evaluatePayload,
  formatDateTime,
  levelLabelKey,
  levelTagType,
  prettyJson,
  ruleFormPayload,
  ruleToForm,
  sourceTypeLabelKey,
  validateEvaluateForm,
  validateRuleForm,
} from './helpers'

describe('exception helpers', () => {
  it('maps levels to tag types and labels', () => {
    expect(levelTagType('AUTO_RESOLVE')).toBe('success')
    expect(levelTagType('degrade')).toBe('warning')
    expect(levelTagType('MANUAL')).toBe('danger')
    expect(levelTagType('other')).toBe('info')
    expect(levelLabelKey('AUTO_RESOLVE')).toBe('自动处置')
    expect(levelLabelKey('DEGRADE')).toBe('降级运行')
    expect(levelLabelKey('MANUAL')).toBe('人工介入')
    expect(levelLabelKey('X')).toBe('X')
    expect(levelLabelKey(null)).toBe('-')
  })

  it('maps case statuses and source types', () => {
    expect(caseStatusTagType('AUTO_RESOLVED')).toBe('success')
    expect(caseStatusTagType('RESOLVED')).toBe('success')
    expect(caseStatusTagType('DEGRADED')).toBe('warning')
    expect(caseStatusTagType('OPEN')).toBe('danger')
    expect(caseStatusTagType('ESCALATED')).toBe('danger')
    expect(caseStatusTagType('???')).toBe('info')
    expect(caseStatusLabelKey('OPEN')).toBe('待处理')
    expect(caseStatusLabelKey('auto_resolved')).toBe('自动处置')
    expect(caseStatusLabelKey('DEGRADED')).toBe('已降级')
    expect(caseStatusLabelKey('ESCALATED')).toBe('已升级')
    expect(caseStatusLabelKey('RESOLVED')).toBe('已解决')
    expect(caseStatusLabelKey('X')).toBe('X')

    expect(sourceTypeLabelKey('ALARM')).toBe('报警')
    expect(sourceTypeLabelKey('QUALITY')).toBe('质量')
    expect(sourceTypeLabelKey('DEVICE')).toBe('设备')
    expect(sourceTypeLabelKey('MANUAL')).toBe('人工')
    expect(sourceTypeLabelKey('OTHER')).toBe('OTHER')
  })

  it('derives case action availability from the state machine', () => {
    expect(caseActions('OPEN')).toEqual({ canResolve: true, canEscalate: true })
    expect(caseActions('ESCALATED')).toEqual({ canResolve: true, canEscalate: false })
    expect(caseActions('DEGRADED')).toEqual({ canResolve: true, canEscalate: false })
    expect(caseActions('AUTO_RESOLVED')).toEqual({ canResolve: false, canEscalate: false })
    expect(caseActions('RESOLVED')).toEqual({ canResolve: false, canEscalate: false })
    expect(caseActions(undefined)).toEqual({ canResolve: false, canEscalate: false })
  })

  it('formats timestamps and JSON previews', () => {
    expect(formatDateTime('2026-12-25T08:05:09')).toBe('2026-12-25 08:05:09')
    expect(formatDateTime(null)).toBe('-')
    expect(prettyJson({ a: 1, b: [2] })).toBe('{\n  "a": 1,\n  "b": [\n    2\n  ]\n}')
    expect(prettyJson(undefined)).toBe('')
    expect(compactJson('{ "a":   1 }', 80)).toBe('{ "a": 1 }')
    expect(compactJson('{"long":"abcdefghij"}', 10)).toBe('{"long":"a…')
  })

  it('validates and builds rule payloads', () => {
    const base = emptyRuleForm()
    expect(validateRuleForm(base)).toBe('请输入规则名称')
    expect(validateRuleForm({ ...base, name: 'Fault degrade' })).toBeNull()
    expect(validateRuleForm({ ...base, name: '  ' })).toBe('请输入规则名称')
    expect(validateRuleForm({ ...base, name: 'x'.repeat(201) })).toBe('规则名称不能超过 200 个字符')
    expect(validateRuleForm({ ...base, name: 'r', priority: -1 })).toBe('优先级必须为 0 到 1000000 的整数')
    expect(validateRuleForm({ ...base, name: 'r', priority: 1.5 })).toBe('优先级必须为 0 到 1000000 的整数')
    expect(validateRuleForm({ ...base, name: 'r', level: 'ESCALATE' })).toBe('请选择处置级别')
    expect(validateRuleForm({ ...base, name: 'r', conditionJson: '' })).toBe('JSON 不能为空')
    expect(validateRuleForm({ ...base, name: 'r', conditionJson: '{bad' })).toBe('JSON 格式不合法')
    expect(validateRuleForm({ ...base, name: 'r', conditionJson: '{}' })).toBe('JSON 对象不能为空')
    expect(validateRuleForm({ ...base, name: 'r', conditionJson: '[1]' })).toBe('必须是 JSON 对象（{...}）')
    expect(validateRuleForm({ ...base, name: 'r', actionConfig: '' })).toBe('JSON 不能为空')
    expect(validateRuleForm({ ...base, name: 'r', actionConfig: '{bad' })).toBe('JSON 格式不合法')

    const form = {
      ...base,
      name: '  Fault degrade  ',
      priority: 80,
      enabled: false,
      level: 'degrade',
      conditionJson: '{\n  "deviceStatus": "FAULT"\n}',
      actionConfig: '{"notify": true}',
    }
    expect(validateRuleForm(form)).toBeNull()
    expect(ruleFormPayload(form)).toEqual({
      name: 'Fault degrade',
      priority: 80,
      enabled: false,
      conditionJson: '{"deviceStatus":"FAULT"}',
      level: 'DEGRADE',
      actionConfig: '{"notify":true}',
    })
  })

  it('converts a rule to an editable form with pretty-printed JSON', () => {
    const rule: ExceptionRule = {
      id: '1',
      name: 'Critical alarm',
      priority: 100,
      enabled: true,
      conditionJson: '{"alarmLevel":"CRITICAL"}',
      level: 'AUTO_RESOLVE',
      actionConfig: '{"notify":false}',
    }
    const form = ruleToForm(rule)
    expect(form.id).toBe('1')
    expect(form.conditionJson).toBe('{\n  "alarmLevel": "CRITICAL"\n}')
    expect(form.actionConfig).toBe('{\n  "notify": false\n}')
    expect(validateRuleForm(form)).toBeNull()

    const broken = ruleToForm({ ...rule, conditionJson: '{bad' })
    expect(broken.conditionJson).toBe('{bad')
  })

  it('validates and builds evaluate payloads', () => {
    const empty = emptyEvaluateForm()
    expect(validateEvaluateForm(empty)).toBe('请输入异常标题')
    expect(validateEvaluateForm({ ...empty, title: 'x', factsJson: '{}' })).toBe('JSON 对象不能为空')
    expect(validateEvaluateForm({ ...empty, title: 'x', factsJson: '[1]' })).toBe('必须是 JSON 对象（{...}）')

    const preset = EVALUATE_PRESETS[1]
    expect(validateEvaluateForm(preset.form)).toBeNull()
    expect(evaluatePayload(preset.form)).toEqual({
      sourceType: 'DEVICE',
      sourceId: 'dev-fault-01',
      deviceId: 'PLC-01',
      title: '伺服轴报故障',
      detail: '驱动器上报 FAULT 状态',
      facts: { deviceStatus: 'FAULT' },
    })

    const trimmed = evaluatePayload({ ...empty, title: '  T  ', factsJson: '{"a":1}' })
    expect(trimmed).toEqual({ sourceType: 'ALARM', sourceId: undefined, deviceId: undefined, title: 'T', detail: undefined, facts: { a: 1 } })

    expect(EVALUATE_PRESETS.map((p) => p.key)).toEqual(['critical-alarm', 'device-fault', 'quality-defect', 'order-delay'])
  })

  it('keeps the case helper compatible with detail drawer usage', () => {
    const item = { status: 'OPEN' } as ExceptionCase
    expect(caseActions(item.status).canResolve).toBe(true)
  })
})
