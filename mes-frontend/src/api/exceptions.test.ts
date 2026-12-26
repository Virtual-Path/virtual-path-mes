import { beforeEach, describe, expect, it, vi } from 'vitest'

const mocks = vi.hoisted(() => ({
  get: vi.fn(),
  post: vi.fn(),
  put: vi.fn(),
  del: vi.fn(),
}))

vi.mock('./index', () => ({
  default: {
    get: mocks.get,
    post: mocks.post,
    put: mocks.put,
    delete: mocks.del,
  },
}))

import {
  DEFAULT_ACTION_CONFIG,
  EXCEPTION_LEVELS,
  createExceptionRule,
  deleteExceptionRule,
  escalateExceptionCase,
  evaluateException,
  getExceptionCase,
  listDegradedDevices,
  listExceptionCases,
  listExceptionRules,
  normalizeDegradedDevices,
  normalizeExceptionCase,
  normalizeExceptionCases,
  normalizeLevel,
  normalizeRule,
  normalizeRules,
  parseJsonObjectText,
  resolveExceptionCase,
  updateExceptionRule,
} from './exceptions'

beforeEach(() => {
  vi.clearAllMocks()
})

describe('parseJsonObjectText', () => {
  it('accepts non-empty JSON objects', () => {
    const result = parseJsonObjectText(' {"alarmLevel":"CRITICAL","source":"device"} ')
    expect(result.ok).toBe(true)
    expect(result.value).toEqual({ alarmLevel: 'CRITICAL', source: 'device' })
  })

  it('rejects empty, malformed, non-object and empty-object input', () => {
    expect(parseJsonObjectText('')).toEqual({ ok: false, error: 'JSON 不能为空' })
    expect(parseJsonObjectText('   ')).toEqual({ ok: false, error: 'JSON 不能为空' })
    expect(parseJsonObjectText('{bad')).toEqual({ ok: false, error: 'JSON 格式不合法' })
    expect(parseJsonObjectText('[1,2]')).toEqual({ ok: false, error: '必须是 JSON 对象（{...}）' })
    expect(parseJsonObjectText('"text"')).toEqual({ ok: false, error: '必须是 JSON 对象（{...}）' })
    expect(parseJsonObjectText('{}')).toEqual({ ok: false, error: 'JSON 对象不能为空' })
  })
})

describe('exception normalisers', () => {
  it('normalises levels with a deterministic fallback', () => {
    expect(normalizeLevel('auto_resolve')).toBe('AUTO_RESOLVE')
    expect(normalizeLevel('degrade')).toBe('DEGRADE')
    expect(normalizeLevel('manual')).toBe('MANUAL')
    expect(normalizeLevel('')).toBe('MANUAL')
    expect(normalizeLevel('custom')).toBe('CUSTOM')
    expect(EXCEPTION_LEVELS).toEqual(['AUTO_RESOLVE', 'DEGRADE', 'MANUAL'])
  })

  it('normalises rules from objects and JSON-string fields', () => {
    const rule = normalizeRule({
      id: 12,
      name: 'Critical device alarm',
      priority: '100',
      enabled: 1,
      condition_json: '{"alarmLevel":"CRITICAL"}',
      level: 'auto_resolve',
      action_config: { notify: true },
      updated_at: '2026-12-25T10:00:00',
    })
    expect(rule).toMatchObject({
      id: '12',
      name: 'Critical device alarm',
      priority: 100,
      enabled: true,
      conditionJson: '{"alarmLevel":"CRITICAL"}',
      level: 'AUTO_RESOLVE',
      actionConfig: '{"notify":true}',
      updatedAt: '2026-12-25T10:00:00',
    })

    const fallback = normalizeRule({ enabled: 0 })
    expect(fallback.priority).toBe(100)
    expect(fallback.enabled).toBe(false)
    expect(fallback.conditionJson).toBe('{}')
    expect(fallback.actionConfig).toBe('{}')
    expect(fallback.level).toBe('MANUAL')
    expect(fallback.raw).toBeDefined()

    expect(normalizeRules({ code: 200, data: [{ id: 1 }, { id: 2 }] })).toHaveLength(2)
    expect(normalizeRules(null)).toEqual([])
  })

  it('normalises cases including facts from either facts or factsJson', () => {
    const item = normalizeExceptionCase({
      id: 55,
      source_type: 'device',
      source_id: 'evt-1',
      device_id: 'PLC-01',
      title: 'Axis fault',
      detail: 'servo alarm',
      facts: { deviceStatus: 'FAULT', delayMinutes: 45 },
      rule_id: 2,
      level: 'degrade',
      action: 'degrade',
      status: 'degraded',
      ai_suggestion: 'Rule matched: degrade',
      handled_by: 'system',
      handled_at: '2026-12-25T10:00:05',
      created_at: '2026-12-25T10:00:00',
    })
    expect(item).toMatchObject({
      id: '55',
      sourceType: 'DEVICE',
      sourceId: 'evt-1',
      deviceId: 'PLC-01',
      title: 'Axis fault',
      detail: 'servo alarm',
      facts: { deviceStatus: 'FAULT', delayMinutes: 45 },
      ruleId: '2',
      level: 'DEGRADE',
      action: 'DEGRADE',
      status: 'DEGRADED',
      aiSuggestion: 'Rule matched: degrade',
      handledBy: 'system',
    })

    const fromJson = normalizeExceptionCase({
      id: 56,
      facts_json: '{"delayMinutes":45}',
      facts: '{"qualityDefectRate":0.08}',
      ruleId: null,
      level: 'manual',
      action: 'manual',
      status: 'OPEN',
    })
    expect(fromJson.facts).toEqual({ qualityDefectRate: 0.08 })
    expect(fromJson.ruleId).toBeUndefined()
    expect(fromJson.sourceType).toBe('MANUAL')
    expect(fromJson.action).toBe('MANUAL')
    expect(fromJson.title).toBe('')

    const malformed = normalizeExceptionCase({ facts_json: '{bad', level: 'MANUAL' })
    expect(malformed.facts).toEqual({})

    const list = normalizeExceptionCases({ code: 200, data: [{ id: 1 }, { id: 2 }] })
    expect(list.map((c) => c.id)).toEqual(['1', '2'])
    expect(normalizeExceptionCases(undefined)).toEqual([])
  })

  it('normalises degraded devices and drops entries without a deviceId', () => {
    const list = normalizeDegradedDevices({
      code: 200,
      data: [
        { deviceId: 'PLC-01', caseId: 55, title: 'Axis fault', degradedAt: '2026-12-25T10:00:05' },
        'line-mes-01',
        { title: 'missing id' },
      ],
    })
    expect(list).toHaveLength(2)
    expect(list[0]).toEqual({ deviceId: 'PLC-01', caseId: '55', title: 'Axis fault', degradedAt: '2026-12-25T10:00:05' })
    expect(list[1]).toEqual({ deviceId: 'line-mes-01', caseId: undefined, title: undefined, degradedAt: undefined })
    expect(normalizeDegradedDevices(null)).toEqual([])
  })
})

describe('exceptions API calls', () => {
  it('calls rule CRUD endpoints', async () => {
    const payload = {
      name: 'Rule',
      priority: 100,
      enabled: true,
      conditionJson: '{"deviceStatus":"FAULT"}',
      level: 'DEGRADE',
      actionConfig: DEFAULT_ACTION_CONFIG,
    }
    mocks.get.mockResolvedValueOnce({ code: 200, data: [{ id: 1, name: 'Rule' }] })
    const rules = await listExceptionRules()
    expect(mocks.get).toHaveBeenLastCalledWith('/dashboard/exception-rules')
    expect(rules).toHaveLength(1)

    mocks.post.mockResolvedValueOnce({ code: 200, data: { id: 9, ...payload } })
    const created = await createExceptionRule(payload)
    expect(mocks.post).toHaveBeenLastCalledWith('/dashboard/exception-rules', payload)
    expect(created.id).toBe('9')

    mocks.put.mockResolvedValueOnce({ code: 200, data: { id: 9, ...payload, priority: 120 } })
    const updated = await updateExceptionRule('9', { ...payload, priority: 120 })
    expect(mocks.put).toHaveBeenLastCalledWith('/dashboard/exception-rules/9', { ...payload, priority: 120 })
    expect(updated.priority).toBe(120)

    mocks.del.mockResolvedValueOnce({ code: 200 })
    await deleteExceptionRule('9')
    expect(mocks.del).toHaveBeenLastCalledWith('/dashboard/exception-rules/9')
  })

  it('calls evaluation, listing, detail and transition endpoints', async () => {
    const evaluatePayload = {
      sourceType: 'DEVICE',
      deviceId: 'PLC-01',
      title: 'Axis fault',
      facts: { deviceStatus: 'FAULT' },
    }
    mocks.post.mockResolvedValueOnce({ code: 200, data: { id: 55, title: 'Axis fault', status: 'DEGRADED', level: 'DEGRADE' } })
    const created = await evaluateException(evaluatePayload)
    expect(mocks.post).toHaveBeenLastCalledWith('/dashboard/exceptions/evaluate', evaluatePayload)
    expect(created.status).toBe('DEGRADED')

    mocks.get.mockResolvedValueOnce({ code: 200, data: [{ id: 55 }] })
    await listExceptionCases()
    expect(mocks.get).toHaveBeenLastCalledWith('/dashboard/exceptions', { params: {} })

    mocks.get.mockResolvedValueOnce({ code: 200, data: [{ id: 55 }] })
    await listExceptionCases({ status: 'OPEN', level: 'MANUAL' })
    expect(mocks.get).toHaveBeenLastCalledWith('/dashboard/exceptions', { params: { status: 'OPEN', level: 'MANUAL' } })

    mocks.get.mockResolvedValueOnce({ code: 200, data: { id: 55, status: 'OPEN', level: 'MANUAL' } })
    const detail = await getExceptionCase('55')
    expect(mocks.get).toHaveBeenLastCalledWith('/dashboard/exceptions/55')
    expect(detail.id).toBe('55')

    mocks.post.mockResolvedValueOnce({ code: 200, data: { id: 55, status: 'ESCALATED' } })
    const escalated = await escalateExceptionCase('55', { handledBy: 'alice', remark: 'needs help' })
    expect(mocks.post).toHaveBeenLastCalledWith('/dashboard/exceptions/55/escalate', { handledBy: 'alice', remark: 'needs help' })
    expect(escalated.status).toBe('ESCALATED')

    mocks.post.mockResolvedValueOnce({ code: 200, data: { id: 55, status: 'RESOLVED' } })
    const resolved = await resolveExceptionCase('55')
    expect(mocks.post).toHaveBeenLastCalledWith('/dashboard/exceptions/55/resolve', {})
    expect(resolved.status).toBe('RESOLVED')

    mocks.get.mockResolvedValueOnce({ code: 200, data: [{ deviceId: 'PLC-01' }] })
    const degraded = await listDegradedDevices()
    expect(mocks.get).toHaveBeenLastCalledWith('/dashboard/exceptions/degraded')
    expect(degraded[0].deviceId).toBe('PLC-01')
  })
})
