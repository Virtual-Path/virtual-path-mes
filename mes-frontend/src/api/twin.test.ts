import { beforeEach, describe, expect, it, vi } from 'vitest'

const get = vi.fn()
const post = vi.fn()
const put = vi.fn()
const del = vi.fn()

vi.mock('./index', () => ({
  default: {
    get: (...args: unknown[]) => get(...args),
    post: (...args: unknown[]) => post(...args),
    put: (...args: unknown[]) => put(...args),
    delete: (...args: unknown[]) => del(...args),
  },
}))

import {
  applySimCalibration,
  buildBindingPayload,
  createTwinBinding,
  deleteTwinBinding,
  fitSimCalibration,
  formatDeviation,
  listTwinBindings,
  normalizeApplyResult,
  normalizeBinding,
  normalizeBindings,
  normalizeDistribution,
  normalizeFitResult,
  normalizeMapping,
  normalizeTestResult,
  summarizeMapping,
  testTwinBinding,
  unwrapPayload,
  updateTwinBinding,
} from './twin'

beforeEach(() => {
  get.mockReset()
  post.mockReset()
  put.mockReset()
  del.mockReset()
})

const bindingSource = {
  id: '12',
  deviceId: 'DEV-001',
  pointKey: 'holding:40001',
  modelInstanceId: 'st_20',
  property: 'state',
  valueType: 'ENUM',
  mapping: { enumMap: { '0': 'IDLE', '1': 'RUNNING' }, enumDefault: 'IDLE' },
  enabled: true,
  remark: 'main gate',
  createdAt: '2026-12-01T10:00:00',
  updatedAt: '2026-12-02T11:30:00',
}

describe('unwrapPayload', () => {
  it('unwraps the shared Result envelope and bare { data } wrappers', () => {
    expect(unwrapPayload({ code: 200, message: 'success', data: { a: 1 }, timestamp: 1 })).toEqual({ a: 1 })
    expect(unwrapPayload({ code: 200, data: [1, 2] })).toEqual([1, 2])
    expect(unwrapPayload({ data: { scenarioId: 's1' } })).toEqual({ scenarioId: 's1' })
    expect(unwrapPayload({ code: 200, data: { data: { deep: true } } })).toEqual({ deep: true })
  })

  it('passes through arrays, primitives and payload-like objects with a data field', () => {
    expect(unwrapPayload([1, 2])).toEqual([1, 2])
    expect(unwrapPayload('text')).toBe('text')
    expect(unwrapPayload(null)).toBeNull()
    expect(unwrapPayload({ deviceId: 'DEV-1', data: { extra: 1 } })).toEqual({ deviceId: 'DEV-1', data: { extra: 1 } })
    expect(unwrapPayload({ code: 200, message: 'ok', distribution: { dist: 'normal' }, data: {} })).toMatchObject({
      distribution: { dist: 'normal' },
    })
  })
})

describe('normalizeMapping / summarizeMapping', () => {
  it('normalizes objects and JSON strings', () => {
    const mapping = { scale: 0.1, offset: 2 }
    expect(normalizeMapping(mapping)).toEqual(mapping)
    expect(normalizeMapping('{"scale":0.1,"offset":2}')).toEqual(mapping)
    expect(normalizeMapping(' { } ')).toEqual({})
    expect(normalizeMapping('not-json')).toEqual({})
    expect(normalizeMapping('[1,2]')).toEqual({})
    expect(normalizeMapping(null)).toEqual({})
  })

  it('builds compact summaries', () => {
    expect(summarizeMapping(null)).toBe('原值')
    expect(summarizeMapping({})).toBe('原值')
    expect(summarizeMapping({ scale: 0.1, offset: 2, min: 0, max: 10 })).toBe('×0.1 · +2 · [0, 10]')
    expect(summarizeMapping({ scale: 2, offset: -5, max: 10 })).toBe('×2 · -5 · [-∞, 10]')
    expect(summarizeMapping({ enumMap: { '0': 'IDLE', '1': 'RUNNING' }, enumDefault: 'IDLE' })).toBe('enum 2 项 · 默认 IDLE')
    expect(summarizeMapping({ bitIndex: 2 })).toBe('bit#2')
    expect(summarizeMapping({ trueValue: 1, falseValue: 0 })).toBe('真值 1 / 假值 0')
    expect(summarizeMapping({ bitIndex: 1, enumMap: { a: 'ON' }, scale: 100 })).toBe('bit#1 · enum 1 项 · ×100')
  })
})

describe('binding normalisation', () => {
  it('normalizes a binding from the Result envelope', () => {
    const binding = normalizeBinding({ code: 200, message: 'success', data: bindingSource, timestamp: 1 })
    expect(binding).toEqual({
      id: '12',
      deviceId: 'DEV-001',
      pointKey: 'holding:40001',
      modelInstanceId: 'st_20',
      property: 'state',
      valueType: 'enum',
      mapping: { enumMap: { '0': 'IDLE', '1': 'RUNNING' }, enumDefault: 'IDLE' },
      enabled: true,
      remark: 'main gate',
      createdAt: '2026-12-01T10:00:00',
      updatedAt: '2026-12-02T11:30:00',
    })
  })

  it('tolerates numeric ids, stringified mappings and loose booleans', () => {
    const binding = normalizeBinding({
      id: 99,
      deviceId: 'DEV-9',
      pointKey: 'mqtt:speed',
      modelInstanceId: 'st_10',
      property: 'speed',
      mapping: '{"scale":0.1}',
      enabled: 0,
    })
    expect(binding.id).toBe('99')
    expect(binding.valueType).toBe('number')
    expect(binding.mapping).toEqual({ scale: 0.1 })
    expect(binding.enabled).toBe(false)
    expect(binding.remark).toBeUndefined()

    expect(normalizeBinding({ id: 1, enabled: 'false' }).enabled).toBe(false)
    expect(normalizeBinding({ id: 1, enabled: 'true' }).enabled).toBe(true)
    expect(normalizeBinding({ id: 1, enabled: 1 }).enabled).toBe(true)
    expect(normalizeBinding({ id: 1 }).enabled).toBe(true)
    expect(normalizeBinding({}).id).toBe('')
  })

  it('normalizes binding lists from envelopes, bare arrays and items wrappers', () => {
    expect(normalizeBindings({ code: 200, data: [bindingSource] }).map((b) => b.id)).toEqual(['12'])
    expect(normalizeBindings([bindingSource, { ...bindingSource, id: 13 }]).map((b) => b.id)).toEqual(['12', '13'])
    expect(normalizeBindings({ items: [bindingSource] })).toHaveLength(1)
    expect(normalizeBindings({ data: { bindings: [bindingSource] } })).toHaveLength(1)
    expect(normalizeBindings({ data: null })).toEqual([])
    expect(normalizeBindings(null)).toEqual([])
  })

  it('builds request payloads with trimmed fields and optional mapping/remark', () => {
    expect(
      buildBindingPayload({
        deviceId: ' DEV-001 ',
        pointKey: ' holding:40001 ',
        modelInstanceId: ' st_20 ',
        property: ' state ',
        valueType: 'ENUM',
        mapping: { enumMap: { '1': 'RUNNING' } },
        enabled: true,
        remark: ' note ',
      }),
    ).toEqual({
      deviceId: 'DEV-001',
      pointKey: 'holding:40001',
      modelInstanceId: 'st_20',
      property: 'state',
      valueType: 'enum',
      enabled: true,
      mapping: { enumMap: { '1': 'RUNNING' } },
      remark: 'note',
    })
    expect(buildBindingPayload({ deviceId: 'D', pointKey: 'p', modelInstanceId: 'm', property: 'x' })).toEqual({
      deviceId: 'D',
      pointKey: 'p',
      modelInstanceId: 'm',
      property: 'x',
      valueType: 'number',
      enabled: true,
      mapping: null,
    })
  })
})

describe('binding API calls', () => {
  it('lists bindings with optional trimmed filters', async () => {
    get.mockResolvedValueOnce({ code: 200, message: 'success', data: [bindingSource], timestamp: 1 })
    const list = await listTwinBindings()
    expect(get).toHaveBeenCalledWith('/dashboard/twin/bindings', { params: {} })
    expect(list).toHaveLength(1)
    expect(list[0].id).toBe('12')

    get.mockResolvedValueOnce({ code: 200, data: [] })
    await listTwinBindings({ deviceId: ' DEV-001 ', modelInstanceId: 'st_20' })
    expect(get).toHaveBeenLastCalledWith('/dashboard/twin/bindings', {
      params: { deviceId: 'DEV-001', modelInstanceId: 'st_20' },
    })

    get.mockRejectedValueOnce(new Error('gateway down'))
    await expect(listTwinBindings()).rejects.toThrow('gateway down')
  })

  it('creates, updates and deletes bindings', async () => {
    post.mockResolvedValueOnce({ code: 200, data: { ...bindingSource, id: '21' } })
    const created = await createTwinBinding({
      deviceId: 'DEV-001',
      pointKey: 'holding:40001',
      modelInstanceId: 'st_20',
      property: 'state',
      valueType: 'enum',
      mapping: { enumMap: { '1': 'RUNNING' } },
      enabled: true,
      remark: 'r',
    })
    expect(post).toHaveBeenCalledWith('/dashboard/twin/bindings', {
      deviceId: 'DEV-001',
      pointKey: 'holding:40001',
      modelInstanceId: 'st_20',
      property: 'state',
      valueType: 'enum',
      enabled: true,
      mapping: { enumMap: { '1': 'RUNNING' } },
      remark: 'r',
    })
    expect(created.id).toBe('21')

    put.mockResolvedValueOnce({ code: 200, data: { ...bindingSource, property: 'runState' } })
    const updated = await updateTwinBinding('a/b', {
      deviceId: 'DEV-001',
      pointKey: 'holding:40001',
      modelInstanceId: 'st_20',
      property: 'runState',
    })
    expect(put).toHaveBeenCalledWith('/dashboard/twin/bindings/a%2Fb', expect.objectContaining({ property: 'runState' }))
    expect(updated.property).toBe('runState')

    del.mockResolvedValueOnce({ code: 200, message: 'success', data: null })
    await deleteTwinBinding(21)
    expect(del).toHaveBeenCalledWith('/dashboard/twin/bindings/21')

    post.mockRejectedValueOnce(new Error('相同设备/点位/模型实例/属性的绑定已存在'))
    await expect(createTwinBinding({ deviceId: 'D', pointKey: 'p', modelInstanceId: 'm', property: 'x' })).rejects.toThrow('已存在')
  })

  it('dry-runs a mapping and omits empty optional fields', async () => {
    post.mockResolvedValueOnce({ code: 200, data: { rawValue: 150, value: 10, valueType: 'number', bindingId: 7 } })
    const result = await testTwinBinding({ rawValue: 150, valueType: 'NUMBER', mapping: { scale: 0.1, max: 10 } })
    expect(post).toHaveBeenCalledWith('/dashboard/twin/bindings/test', {
      rawValue: 150,
      valueType: 'number',
      mapping: { scale: 0.1, max: 10 },
    })
    expect(result).toEqual({ rawValue: 150, value: 10, valueType: 'number', bindingId: '7' })

    post.mockResolvedValueOnce({ code: 200, data: { rawValue: '1', value: 'RUNNING', valueType: 'enum' } })
    const saved = await testTwinBinding({ id: 7, rawValue: '1' })
    expect(post).toHaveBeenLastCalledWith('/dashboard/twin/bindings/test', { rawValue: '1', id: 7 })
    expect(saved).toEqual({ rawValue: '1', value: 'RUNNING', valueType: 'enum' })

    post.mockResolvedValueOnce({ code: 200, data: { rawValue: 1, value: true, valueType: 'boolean' } })
    const bare = await testTwinBinding({ id: '7', rawValue: 1, mapping: {} })
    expect(post).toHaveBeenLastCalledWith('/dashboard/twin/bindings/test', { rawValue: 1, id: '7' })
    expect(bare.bindingId).toBeUndefined()

    expect(normalizeTestResult({ rawValue: 1, value: 'x' }).valueType).toBe('number')
  })
})

describe('calibration normalisation', () => {
  it('normalizes distributions tolerantly', () => {
    expect(normalizeDistribution(null)).toBeNull()
    expect(normalizeDistribution({ dist: '  ' })).toBeNull()
    expect(normalizeDistribution({ dist: 'NORMAL', mean: '12.3', stdDev: 1.5, min: 8, max: '20', extra: 'keep', nested: {} })).toEqual({
      dist: 'normal',
      mean: 12.3,
      stdDev: 1.5,
      min: 8,
      max: 20,
      extra: 'keep',
    })
    expect(normalizeDistribution({ dist: 'empirical', samples: ['5', 6, 'bad', null, 9] })).toEqual({
      dist: 'empirical',
      samples: [5, 6, 9],
    })
    expect(normalizeDistribution({ dist: 'constant', value: '8' })).toEqual({ dist: 'constant', value: 8 })
  })

  it('normalizes a fit result from the Result envelope', () => {
    const raw = {
      code: 200,
      message: 'success',
      data: {
        scenarioId: 'scn_test',
        stationId: 'st_20',
        stationName: '视觉检测',
        from: '2026-12-01T00:00:00Z',
        to: '2026-12-02T00:00:00Z',
        window: '5m',
        influxEnabled: true,
        sampleCount: '40',
        stats: { count: '40', mean: '12', stdDev: 2.0255, min: 10, max: 14, p50: 12, p95: 14 },
        suggestedDistribution: { dist: 'normal', mean: 12, stdDev: 2.0255, min: 10, max: 14 },
        suggestedMean: 12,
        currentDistribution: { dist: 'normal', mean: 12, stdDev: 2, min: 8, max: 20 },
        currentMean: '12',
        deviation: { metric: 'mean', current: 12, suggested: 12, absolute: 0, percent: 0 },
        simAvailable: true,
        simError: null,
        stationFound: true,
        note: null,
        measurement: 'station_cycle_time',
        generatedAt: '2026-12-25T00:00:00Z',
      },
      timestamp: 1,
    }
    const result = normalizeFitResult(raw)
    expect(result).toMatchObject({
      scenarioId: 'scn_test',
      stationId: 'st_20',
      stationName: '视觉检测',
      from: '2026-12-01T00:00:00Z',
      to: '2026-12-02T00:00:00Z',
      window: '5m',
      influxEnabled: true,
      sampleCount: 40,
      suggestedMean: 12,
      currentMean: 12,
      simAvailable: true,
      simError: null,
      stationFound: true,
      note: null,
      measurement: 'station_cycle_time',
      generatedAt: '2026-12-25T00:00:00Z',
    })
    expect(result.stats).toEqual({ count: 40, mean: 12, stdDev: 2.0255, min: 10, max: 14, p50: 12, p95: 14 })
    expect(result.suggestedDistribution).toEqual({ dist: 'normal', mean: 12, stdDev: 2.0255, min: 10, max: 14 })
    expect(result.currentDistribution?.mean).toBe(12)
    expect(result.deviation).toEqual({ metric: 'mean', current: 12, suggested: 12, absolute: 0, percent: 0 })
    expect(result.raw).toBeDefined()
  })

  it('tolerates empty / failed samples and missing sim comparison', () => {
    const result = normalizeFitResult({
      data: {
        scenarioId: 'scn_x',
        stationId: 'st_1',
        influxEnabled: false,
        sampleCount: 0,
        stats: null,
        suggestedDistribution: null,
        currentDistribution: null,
        deviation: null,
        simAvailable: false,
        simError: '仿真服务不可用',
        note: 'InfluxDB 未配置',
      },
    })
    expect(result.sampleCount).toBe(0)
    expect(result.stats).toBeNull()
    expect(result.suggestedDistribution).toBeNull()
    expect(result.currentDistribution).toBeNull()
    expect(result.deviation).toBeNull()
    expect(result.suggestedMean).toBeNull()
    expect(result.currentMean).toBeNull()
    expect(result.window).toBeNull()
    expect(result.simAvailable).toBe(false)
    expect(result.simError).toBe('仿真服务不可用')
    expect(result.note).toBe('InfluxDB 未配置')
    expect(result.raw).toBeDefined()
  })

  it('normalizes an apply result and scenario summary', () => {
    const result = normalizeApplyResult({
      code: 200,
      data: {
        scenarioId: 'scn_test',
        stationId: 'st_20',
        stationName: '视觉检测',
        previousDistribution: { dist: 'normal', mean: 12, stdDev: 2, min: 8, max: 20 },
        distribution: { dist: 'normal', mean: 12.3, stdDev: 1.5, min: 8, max: 20 },
        approved: true,
        appliedAt: '2026-12-25T01:02:03Z',
        auditAction: 'sim.calibration.apply',
        auditRecorded: true,
        scenario: { scenarioId: 'scn_test', name: '检测线 A 方案', schemaVersion: '1.0', stationCount: 2, lineCount: 1, productCount: 1, orderCount: 0 },
      },
    })
    expect(result.approved).toBe(true)
    expect(result.auditRecorded).toBe(true)
    expect(result.auditAction).toBe('sim.calibration.apply')
    expect(result.distribution).toEqual({ dist: 'normal', mean: 12.3, stdDev: 1.5, min: 8, max: 20 })
    expect(result.previousDistribution).toEqual({ dist: 'normal', mean: 12, stdDev: 2, min: 8, max: 20 })
    expect(result.scenario).toEqual({ scenarioId: 'scn_test', name: '检测线 A 方案', schemaVersion: '1.0', stationCount: 2, lineCount: 1, productCount: 1, orderCount: 0 })

    const minimal = normalizeApplyResult({ scenarioId: 's', stationId: 'st', distribution: { dist: 'constant', value: 5 } })
    expect(minimal.approved).toBe(false)
    expect(minimal.auditRecorded).toBe(false)
    expect(minimal.previousDistribution).toBeNull()
    expect(minimal.scenario).toBeUndefined()
    expect(normalizeApplyResult({ data: { distribution: { dist: 'weird' } } }).distribution).toEqual({ dist: 'weird' })
  })

  it('formats deviations', () => {
    expect(formatDeviation(null)).toBe('-')
    expect(formatDeviation({ metric: 'mean', current: 12, suggested: 12.3, absolute: 0.3, percent: 2.5 })).toBe('+0.3s (+2.5%)')
    expect(formatDeviation({ metric: 'mean', current: 12, suggested: 11, absolute: -1, percent: -8.333333 })).toBe('-1s (-8.33%)')
    expect(formatDeviation({ metric: 'mean', current: 0, suggested: 5, absolute: 5, percent: null })).toBe('+5s')
  })
})

describe('calibration API calls', () => {
  it('posts fit requests and normalizes the response', async () => {
    post.mockResolvedValueOnce({
      code: 200,
      data: {
        scenarioId: 'scn_test',
        stationId: 'st_20',
        from: '2026-12-01T00:00:00Z',
        to: '2026-12-02T00:00:00Z',
        sampleCount: 3,
        stats: { count: 3, mean: 6.6667, stdDev: 2.0817, min: 5, max: 9, p50: 6, p95: 8.7 },
        suggestedDistribution: { dist: 'empirical', samples: [5, 6, 9] },
        currentDistribution: { dist: 'normal', mean: 12, stdDev: 2 },
        deviation: { metric: 'mean', current: 12, suggested: 6.6667, absolute: -5.3333, percent: -44.44 },
        simAvailable: true,
        influxEnabled: true,
      },
    })
    const result = await fitSimCalibration({
      scenarioId: 'scn_test',
      stationId: 'st_20',
      from: '2026-12-01T00:00:00Z',
      to: '2026-12-02T00:00:00Z',
      window: '5m',
    })
    expect(post).toHaveBeenCalledWith('/dashboard/sim-calibration/fit', {
      scenarioId: 'scn_test',
      stationId: 'st_20',
      from: '2026-12-01T00:00:00Z',
      to: '2026-12-02T00:00:00Z',
      window: '5m',
    })
    expect(result.suggestedDistribution).toEqual({ dist: 'empirical', samples: [5, 6, 9] })
    expect(result.stats?.p95).toBe(8.7)
    expect(result.deviation?.percent).toBe(-44.44)

    post.mockResolvedValueOnce({ code: 200, data: { scenarioId: 'scn_test', stationId: 'st_20' } })
    await fitSimCalibration({ scenarioId: 'scn_test', stationId: 'st_20', from: 'a', to: 'b' })
    expect(post).toHaveBeenLastCalledWith('/dashboard/sim-calibration/fit', {
      scenarioId: 'scn_test',
      stationId: 'st_20',
      from: 'a',
      to: 'b',
    })

    post.mockRejectedValueOnce(new Error('读取实测节拍数据失败: boom'))
    await expect(fitSimCalibration({ scenarioId: 's', stationId: 'st', from: 'a', to: 'b' })).rejects.toThrow('读取实测节拍数据失败')
  })

  it('posts approved apply requests', async () => {
    const distribution = { dist: 'normal', mean: 12.3, stdDev: 1.5, min: 8, max: 20 }
    post.mockResolvedValueOnce({
      code: 200,
      data: {
        scenarioId: 'scn_test',
        stationId: 'st_20',
        previousDistribution: { dist: 'normal', mean: 12, stdDev: 2 },
        distribution,
        approved: true,
        auditRecorded: true,
        auditAction: 'sim.calibration.apply',
        scenario: { scenarioId: 'scn_test', name: '检测线 A 方案', stationCount: 2 },
      },
    })
    const result = await applySimCalibration({ scenarioId: 'scn_test', stationId: 'st_20', distribution, approved: true })
    expect(post).toHaveBeenCalledWith('/dashboard/sim-calibration/apply', {
      scenarioId: 'scn_test',
      stationId: 'st_20',
      distribution,
      approved: true,
    })
    expect(result.approved).toBe(true)
    expect(result.scenario?.name).toBe('检测线 A 方案')

    post.mockRejectedValueOnce(new Error('必须显式审批通过（approved=true）才能回写仿真参数'))
    await expect(
      applySimCalibration({ scenarioId: 'scn_test', stationId: 'st_20', distribution, approved: false }),
    ).rejects.toThrow('approved=true')
  })
})
