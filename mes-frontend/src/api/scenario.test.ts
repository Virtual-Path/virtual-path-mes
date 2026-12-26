import { beforeEach, describe, expect, it, vi } from 'vitest'

const get = vi.fn()
const post = vi.fn()
const put = vi.fn()

vi.mock('./index', () => ({
  default: {
    get: (...args: unknown[]) => get(...args),
    post: (...args: unknown[]) => post(...args),
    put: (...args: unknown[]) => put(...args),
  },
}))

import {
  ORCHESTRATOR_TIMEOUT_MS,
  approveOrchestratorRun,
  compareRuns,
  computeComparisonRows,
  createScenario,
  createSnapshot,
  extractComparison,
  formatDeltaAbsolute,
  formatDeltaPercent,
  formatKpiValue,
  formatSignedNumber,
  generateScenario,
  getOrchestratorRun,
  getScenario,
  kpiEntries,
  listOrchestratorRuns,
  listScenarios,
  listSimRuns,
  listSnapshots,
  normalizeKpi,
  normalizeOrchestratorResult,
  normalizeScenario,
  normalizeSimRun,
  normalizeValidation,
  submitSimRun,
  toArray,
  toNumeric,
  updateScenario,
  validateScenario,
} from './scenario'

beforeEach(() => {
  get.mockReset()
  post.mockReset()
  put.mockReset()
})

describe('toArray', () => {
  it('returns a bare array as-is', () => {
    expect(toArray([1, 2])).toEqual([1, 2])
  })

  it('unwraps items / data / value wrappers', () => {
    expect(toArray({ items: ['a'] })).toEqual(['a'])
    expect(toArray({ data: ['b'] })).toEqual(['b'])
    expect(toArray({ value: ['c'] })).toEqual(['c'])
  })

  it('unwraps nested wrappers and service-specific keys', () => {
    expect(toArray({ data: { items: [1] } })).toEqual([1])
    expect(toArray({ data: { runs: [{ runId: 'r1' }] } }, ['runs'])).toEqual([{ runId: 'r1' }])
    expect(toArray({ scenarios: [{ scenarioId: 's1' }] }, ['scenarios'])).toEqual([{ scenarioId: 's1' }])
  })

  it('returns [] for null, primitives and malformed shapes', () => {
    expect(toArray(null)).toEqual([])
    expect(toArray(undefined)).toEqual([])
    expect(toArray('nope')).toEqual([])
    expect(toArray({})).toEqual([])
    expect(toArray({ items: 'not-an-array' })).toEqual([])
  })
})

describe('normalizeScenario', () => {
  it('reads explicit count fields (snake_case tolerated)', () => {
    const summary = normalizeScenario({
      scenario_id: 'line-a',
      name: 'Line A',
      description: 'Base line',
      station_count: 4,
      product_count: 2,
      order_count: 9,
      updated_at: '2026-12-01T10:00:00Z',
    })
    expect(summary).toMatchObject({
      scenarioId: 'line-a',
      name: 'Line A',
      description: 'Base line',
      stationCount: 4,
      productCount: 2,
      orderCount: 9,
      updatedAt: '2026-12-01T10:00:00Z',
    })
  })

  it('counts arrays from the scenario body and nested definition', () => {
    const flat = normalizeScenario({
      scenarioId: 's1',
      name: 'Flat',
      stations: [{ id: 'st1' }, { id: 'st2' }],
      products: [{ id: 'p1' }],
      orders: [{ id: 'o1' }, { id: 'o2' }, { id: 'o3' }],
    })
    expect(flat).toMatchObject({ stationCount: 2, productCount: 1, orderCount: 3 })

    const nested = normalizeScenario({
      scenarioId: 's2',
      name: 'Nested',
      definition: {
        stations: { 'st-1': {}, 'st-2': {}, 'st-3': {} },
        products: [{ id: 'p1' }, { id: 'p2' }],
        orders: [{ id: 'o1' }],
      },
    })
    expect(nested).toMatchObject({ stationCount: 3, productCount: 2, orderCount: 1 })
  })

  it('falls back to the scenarioId for name and to the supplied fallback id', () => {
    expect(normalizeScenario({ scenarioId: 'only-id' }).name).toBe('only-id')
    expect(normalizeScenario({}, 'fallback').scenarioId).toBe('fallback')
    expect(normalizeScenario(null, 'x').stationCount).toBe(0)
  })

  it('extracts counts from stats / meta blocks', () => {
    const summary = normalizeScenario({
      scenarioId: 's3',
      name: 'With stats',
      stats: { stations: 5, products: 6, orders: 7 },
    })
    expect(summary).toMatchObject({ stationCount: 5, productCount: 6, orderCount: 7 })
  })
})

describe('listScenarios / getScenario', () => {
  it('lists scenarios from { items } and plain arrays', async () => {
    get.mockResolvedValueOnce({
      items: [
        { scenarioId: 's1', name: 'Alpha', stationCount: 3, productCount: 2, orderCount: 10 },
        { scenarioId: 's2', name: 'Beta', stations: [1, 2], products: [1], orders: [1, 2, 3, 4] },
      ],
    })
    const list = await listScenarios()
    expect(get).toHaveBeenCalledWith('/sim/v1/scenarios')
    expect(list).toHaveLength(2)
    expect(list[0]).toMatchObject({ scenarioId: 's1', name: 'Alpha', stationCount: 3, productCount: 2, orderCount: 10 })
    expect(list[1]).toMatchObject({ scenarioId: 's2', stationCount: 2, productCount: 1, orderCount: 4 })

    get.mockResolvedValueOnce([{ scenarioId: 's3', name: 'Gamma' }])
    const bare = await listScenarios()
    expect(bare.map((item) => item.scenarioId)).toEqual(['s3'])
  })

  it('tolerates { data: { scenarios: [...] } } and missing ids', async () => {
    get.mockResolvedValueOnce({ data: { scenarios: [{ name: 'No id' }] } })
    const list = await listScenarios()
    expect(list).toHaveLength(1)
    expect(list[0].scenarioId).toBe('scenario-1')
  })

  it('propagates request errors', async () => {
    get.mockRejectedValueOnce(new Error('gateway down'))
    await expect(listScenarios()).rejects.toThrow('gateway down')
  })

  it('fetches a single scenario with an encoded id and unwraps envelopes', async () => {
    get.mockResolvedValueOnce({
      data: {
        scenarioId: 'line A',
        name: 'Line A',
        stations: [{ id: 'st1' }],
        products: [{ id: 'p1' }, { id: 'p2' }],
        orders: [{ id: 'o1' }],
        extra: { nested: true },
      },
    })
    const detail = await getScenario('line A')
    expect(get).toHaveBeenCalledWith('/sim/v1/scenarios/line%20A')
    expect(detail).toMatchObject({ scenarioId: 'line A', name: 'Line A', stationCount: 1, productCount: 2, orderCount: 1 })
    expect(detail.definition).toMatchObject({ extra: { nested: true } })
  })

  it('falls back to the requested id when the detail body is an empty ack', async () => {
    get.mockResolvedValueOnce({ code: 200, data: null })
    const detail = await getScenario('s9')
    expect(detail.scenarioId).toBe('s9')
    expect(detail.definition).toEqual({})
  })
})

describe('createScenario / updateScenario', () => {
  it('posts the scenario payload and normalises the created scenario', async () => {
    post.mockResolvedValueOnce({ data: { scenarioId: 'new-1', name: 'Created', stations: [1, 2] } })
    const created = await createScenario({ scenarioId: 'new-1', name: 'Created', stations: [1, 2] })
    expect(post).toHaveBeenCalledWith('/sim/v1/scenarios', { scenarioId: 'new-1', name: 'Created', stations: [1, 2] })
    expect(created).toMatchObject({ scenarioId: 'new-1', name: 'Created', stationCount: 2 })
  })

  it('falls back to the submitted payload for an ack-only response', async () => {
    post.mockResolvedValueOnce({})
    const payload = { scenarioId: 'ack-1', name: 'Ack', stations: [{ id: 'a' }, { id: 'b' }], products: [{ id: 'p' }] }
    const created = await createScenario(payload)
    expect(created).toMatchObject({ scenarioId: 'ack-1', name: 'Ack', stationCount: 2, productCount: 1 })
    expect(created.definition).toEqual(payload)
  })

  it('puts updates with an encoded id', async () => {
    put.mockResolvedValueOnce({})
    const updated = await updateScenario('a/b', { name: 'Renamed', orders: [1, 2] })
    expect(put).toHaveBeenCalledWith('/sim/v1/scenarios/a%2Fb', { name: 'Renamed', orders: [1, 2] })
    expect(updated).toMatchObject({ scenarioId: 'a/b', name: 'Renamed', orderCount: 2 })
  })
})

describe('validateScenario / normalizeValidation', () => {
  it('posts to the validate endpoint and normalises violations', async () => {
    post.mockResolvedValueOnce({
      schemaVersion: '1.0',
      scenarioId: 's1',
      valid: false,
      violations: [
        { code: 'STATION_OVERLOAD', severity: 'ERROR', message: 'Station overloaded', entityIds: ['ST-1', 'ST-2'], fixHint: 'Add a station' },
        { code: 'MISSING_DUE_DATE', severity: 'warn', message: 'Order without due date', entity_ids: ['ORD-1'] },
        { code: 'LOW_CONFIDENCE', level: 'critical', msg: 'Critical rule', hint: 'Review', entityId: 'R1' },
      ],
      summary: { errorCount: 2, warningCount: 1 },
    })
    const result = await validateScenario('s1')
    expect(post).toHaveBeenCalledWith('/sim/v1/scenarios/s1/validate')
    expect(result.valid).toBe(false)
    expect(result.schemaVersion).toBe('1.0')
    expect(result.scenarioId).toBe('s1')
    expect(result.violations).toEqual([
      { code: 'STATION_OVERLOAD', severity: 'error', message: 'Station overloaded', entityIds: ['ST-1', 'ST-2'], fixHint: 'Add a station' },
      { code: 'MISSING_DUE_DATE', severity: 'warning', message: 'Order without due date', entityIds: ['ORD-1'], fixHint: undefined },
      { code: 'LOW_CONFIDENCE', severity: 'error', message: 'Critical rule', entityIds: ['R1'], fixHint: 'Review' },
    ])
    expect(result.summary).toMatchObject({ errorCount: 2, warningCount: 1 })
  })

  it('derives valid from violations when the flag is missing', () => {
    const onlyWarnings = normalizeValidation({ violations: [{ code: 'W', severity: 'warning', message: 'w' }] }, 's2')
    expect(onlyWarnings.valid).toBe(true)
    expect(onlyWarnings.scenarioId).toBe('s2')

    const withError = normalizeValidation({ data: { valid: false, violations: [{ code: 'E', severity: 'error', message: 'e' }] } })
    expect(withError.valid).toBe(false)
    expect(withError.violations[0].severity).toBe('error')
  })

  it('unwraps { data } envelopes and defaults a violation without code/severity', () => {
    const result = normalizeValidation({ code: 200, data: { isValid: false, issues: [{ message: 'Broken' }] } }, 's3')
    expect(result.valid).toBe(false)
    expect(result.violations).toEqual([{ code: 'UNKNOWN', severity: 'error', message: 'Broken', entityIds: [], fixHint: undefined }])
  })

  it('propagates request errors', async () => {
    post.mockRejectedValueOnce(new Error('validation failed'))
    await expect(validateScenario('s1')).rejects.toThrow('validation failed')
  })
})

describe('snapshots API', () => {
  it('lists snapshots from { snapshots } / { items } wrappers', async () => {
    get.mockResolvedValueOnce({
      snapshots: [
        { snapshotId: 'snap-1', scenarioId: 's1', label: 'Baseline', createdAt: '2026-12-01T00:00:00Z' },
        { id: 'snap-2', label: 'After tuning', created_at: '2026-12-02T00:00:00Z' },
      ],
    })
    const list = await listSnapshots('s1')
    expect(get).toHaveBeenCalledWith('/sim/v1/scenarios/s1/snapshots')
    expect(list[0]).toMatchObject({ snapshotId: 'snap-1', scenarioId: 's1', label: 'Baseline', createdAt: '2026-12-01T00:00:00Z' })
    expect(list[1]).toMatchObject({ snapshotId: 'snap-2', scenarioId: 's1', label: 'After tuning', createdAt: '2026-12-02T00:00:00Z' })
  })

  it('creates a snapshot with a label and tolerates ack-only responses', async () => {
    post.mockResolvedValueOnce({ data: { snapshotId: 'snap-9', label: 'v1', createdAt: '2026-12-03T00:00:00Z' } })
    const created = await createSnapshot('s1', 'v1')
    expect(post).toHaveBeenCalledWith('/sim/v1/scenarios/s1/snapshots', { label: 'v1' })
    expect(created).toMatchObject({ snapshotId: 'snap-9', label: 'v1', scenarioId: 's1' })

    post.mockResolvedValueOnce({})
    const ack = await createSnapshot('s2', 'baseline')
    expect(ack).toMatchObject({ snapshotId: 'baseline', label: 'baseline', scenarioId: 's2' })
  })

  it('propagates snapshot request errors', async () => {
    get.mockRejectedValueOnce(new Error('snapshots unavailable'))
    await expect(listSnapshots('s1')).rejects.toThrow('snapshots unavailable')
  })
})

describe('simulation runs API', () => {
  it('submits a run with only the required fields by default', async () => {
    post.mockResolvedValueOnce({
      runId: 'run-1',
      scenarioId: 's1',
      status: 'COMPLETED',
      seeds: [42],
      aggregate: { throughput: 12.5, utilization: 0.83, custom_metric: 'ok' },
      kpis: { throughput: 12.5, utilization: 0.83, custom_metric: 'ok' },
      eventLogRefs: ['logs/run-1.jsonl', { ref: 'logs/run-1-extra.jsonl' }],
    })
    const run = await submitSimRun({ scenarioId: 's1' })
    expect(post).toHaveBeenCalledWith('/sim/v1/sim-runs', { scenarioId: 's1' })
    expect(run).toMatchObject({
      runId: 'run-1',
      scenarioId: 's1',
      status: 'COMPLETED',
      seeds: [42],
      aggregate: { throughput: 12.5, utilization: 0.83, custom_metric: 'ok' },
      eventLogRefs: ['logs/run-1.jsonl', 'logs/run-1-extra.jsonl'],
    })
  })

  it('passes optional seeds and detail through', async () => {
    post.mockResolvedValueOnce({ runId: 'run-2', scenarioId: 's2', status: 'QUEUED' })
    await submitSimRun({ scenarioId: 's2', seeds: [1, 2], detail: true })
    expect(post).toHaveBeenCalledWith('/sim/v1/sim-runs', { scenarioId: 's2', seeds: [1, 2], detail: true })
  })

  it('normalises wrapped / snake_case runs and fills kpis from aggregate', () => {
    const run = normalizeSimRun({
      data: {
        run: {
          run_id: 'run-3',
          scenario_id: 's3',
          state: 'completed',
          seed: '7, 8',
          aggregate: { throughput: '15', wip: 4 },
          event_log_refs: 'not-an-array',
          created_at: '2026-12-05T08:00:00Z',
        },
      },
    })
    expect(run).toMatchObject({
      runId: 'run-3',
      scenarioId: 's3',
      status: 'completed',
      seeds: [7, 8],
      aggregate: { throughput: '15', wip: 4 },
      kpis: { throughput: '15', wip: 4 },
      eventLogRefs: [],
      createdAt: '2026-12-05T08:00:00Z',
    })
  })

  it('unwraps aggregate-only wrappers and list payloads', async () => {
    const run = normalizeSimRun({ runId: 'r', scenarioId: 's', aggregate: { kpis: { throughput: 3 } } })
    expect(run.aggregate).toEqual({ throughput: 3 })
    expect(run.kpis).toEqual({ throughput: 3 })

    get.mockResolvedValueOnce({ data: { runs: [{ runId: 'r1', scenarioId: 's1' }, { runId: 'r2', scenarioId: 's2' }] } })
    const runs = await listSimRuns()
    expect(get).toHaveBeenCalledWith('/sim/v1/sim-runs', { params: {} })
    expect(runs.map((item) => item.runId)).toEqual(['r1', 'r2'])

    get.mockResolvedValueOnce([{ runId: 'r3', scenarioId: 's9' }])
    const filtered = await listSimRuns('s9')
    expect(get).toHaveBeenLastCalledWith('/sim/v1/sim-runs', { params: { scenarioId: 's9' } })
    expect(filtered.map((item) => item.runId)).toEqual(['r3'])
  })

  it('propagates submit errors', async () => {
    post.mockRejectedValueOnce(new Error('sim service offline'))
    await expect(submitSimRun({ scenarioId: 's1' })).rejects.toThrow('sim service offline')
  })
})

describe('extractComparison / compareRuns', () => {
  it('posts run ids and extracts runs, deltas and stations', async () => {
    post.mockResolvedValueOnce({
      runs: [
        { runId: 'r1', scenarioId: 's1', aggregate: { throughput: 10, wip: 5 } },
        { runId: 'r2', scenarioId: 's2', kpis: { throughput: 12, wip: 4 } },
      ],
      deltas: [{ key: 'throughput', delta: 2 }],
      stations: [
        { stationId: 'ST-1', name: 'Cutting', utilizations: [{ runId: 'r1', utilization: 0.8 }, { runId: 'r2', utilization: 0.9 }] },
        { stationId: 'ST-2', values: { r1: 0.5, r2: 0.4 } },
      ],
    })
    const result = await compareRuns(['r1', 'r2'])
    expect(post).toHaveBeenCalledWith('/sim/v1/comparisons', { runIds: ['r1', 'r2'] })
    expect(result.runs).toHaveLength(2)
    expect(result.runs[0]).toMatchObject({ runId: 'r1', scenarioId: 's1', kpis: { throughput: 10, wip: 5 } })
    expect(result.runs[1]).toMatchObject({ runId: 'r2', kpis: { throughput: 12, wip: 4 } })
    expect(result.deltas).toEqual([{ key: 'throughput', delta: 2 }])
    expect(result.stations).toEqual([
      { stationId: 'ST-1', name: 'Cutting', values: [0.8, 0.9] },
      { stationId: 'ST-2', name: undefined, values: [0.5, 0.4] },
    ])
  })

  it('falls back to the requested run ids when the backend returns no runs', async () => {
    post.mockResolvedValueOnce({})
    const result = await compareRuns(['a', 'b'])
    expect(result.runs).toEqual([
      { runId: 'a', scenarioId: undefined, label: undefined, status: undefined, seeds: [], kpis: {}, raw: undefined },
      { runId: 'b', scenarioId: undefined, label: undefined, status: undefined, seeds: [], kpis: {}, raw: undefined },
    ])
    expect(result.stations).toEqual([])
  })

  it('tolerates bare arrays, run maps and { data } envelopes', () => {
    const bare = extractComparison([{ runId: 'r1', aggregate: { throughput: 1 } }, { runId: 'r2', aggregate: { throughput: 2 } }])
    expect(bare.runs.map((run) => run.runId)).toEqual(['r1', 'r2'])

    const mapped = extractComparison({ data: { runs: { r1: { aggregate: { throughput: 1 } }, r2: { aggregate: { throughput: 2 } } } } })
    expect(mapped.runs.map((run) => run.runId)).toEqual(['r1', 'r2'])
    expect(mapped.runs[1].kpis).toEqual({ throughput: 2 })
  })

  it('extracts station utilization from maps, positional arrays and embedded run stations', () => {
    const fromMap = extractComparison(
      {
        runs: [{ runId: 'r1' }, { runId: 'r2' }],
        stations: { S1: { r1: 0.7, r2: 0.6 }, S2: [0.4, 0.5] },
      },
      ['r1', 'r2'],
    )
    expect(fromMap.stations).toEqual([
      { stationId: 'S1', name: undefined, values: [0.7, 0.6] },
      { stationId: 'S2', name: undefined, values: [0.4, 0.5] },
    ])

    const fromRuns = extractComparison({
      runs: [
        { runId: 'r1', aggregate: { throughput: 1 }, stations: [{ stationId: 'S1', utilization: 0.6 }, { stationId: 'S2', utilization: 0.3 }] },
        { runId: 'r2', aggregate: { throughput: 2 }, stations: [{ stationId: 'S1', utilization: 0.75 }] },
      ],
    })
    expect(fromRuns.stations).toEqual([
      { stationId: 'S1', name: undefined, values: [0.6, 0.75] },
      { stationId: 'S2', name: undefined, values: [0.3, null] },
    ])

    const fromTopLevel = extractComparison({
      runs: [{ runId: 'r1', stations: [{ stationId: 'S1', utilization: 0.1 }] }, { runId: 'r2', stations: [{ stationId: 'S1', utilization: 0.2 }] }],
      stations: [{ stationId: 'S1', utilizationByRun: { r1: 0.9, r2: 0.95 } }],
    })
    expect(fromTopLevel.stations).toEqual([{ stationId: 'S1', name: undefined, values: [0.9, 0.95] }])
  })

  it('reads KPI values from primitive top-level fields when no aggregate wrapper exists', () => {
    const result = extractComparison({
      runs: [
        { runId: 'r1', throughput: 10, status: 'DONE', seeds: [1] },
        { runId: 'r2', throughput: 11, status: 'DONE' },
      ],
    })
    expect(result.runs[0].kpis).toEqual({ throughput: 10 })
  })

  it('propagates compare errors', async () => {
    post.mockRejectedValueOnce(new Error('compare failed'))
    await expect(compareRuns(['r1', 'r2'])).rejects.toThrow('compare failed')
  })
})

describe('computeComparisonRows', () => {
  it('builds the union of KPI keys with deltas against the first run', () => {
    const rows = computeComparisonRows([
      { runId: 'base', kpis: { throughput: 100, utilization: 0.8, bottleneck: 'ST-1' } },
      { runId: 'cand-1', kpis: { throughput: 125, utilization: 0.6, bottleneck: 'ST-2', extra: 5 } },
      { runId: 'cand-2', kpis: { throughput: 100, utilization: 0.8 } },
    ])
    expect(rows.map((row) => row.key)).toEqual(['throughput', 'utilization', 'bottleneck', 'extra'])

    const throughput = rows[0]
    expect(throughput.values.map((cell) => cell.formatted)).toEqual(['100', '125', '100'])
    expect(throughput.deltas[0]).toBeNull()
    expect(throughput.deltas[1]).toMatchObject({ baseRunId: 'base', runId: 'cand-1', absolute: 25, percent: 25, direction: 'up' })
    expect(throughput.deltas[2]).toMatchObject({ absolute: 0, percent: 0, direction: 'flat' })

    const utilization = rows[1]
    expect(utilization.deltas[1]).toMatchObject({ absolute: -0.2, percent: -25, direction: 'down' })

    // Non-numeric values have no delta.
    const bottleneck = rows[2]
    expect(bottleneck.values.map((cell) => cell.formatted)).toEqual(['ST-1', 'ST-2', '-'])
    expect(bottleneck.deltas[1]).toMatchObject({ absolute: null, percent: null, direction: 'none' })

    // Keys missing in the base run are still shown, with no delta.
    const extra = rows[3]
    expect(extra.values.map((cell) => cell.formatted)).toEqual(['-', '5', '-'])
    expect(extra.deltas[1]).toMatchObject({ absolute: null, percent: null, direction: 'none' })
  })

  it('handles numeric strings, zero bases and missing runs', () => {
    const rows = computeComparisonRows([
      { runId: 'base', aggregate: { throughput: '0', score: '10' } },
      { runId: 'cand', kpis: { throughput: '5', score: '7.5' } },
    ])
    expect(rows[0].key).toBe('throughput')
    expect(rows[0].deltas[1]).toMatchObject({ absolute: 5, percent: null, direction: 'up' })
    expect(rows[1].deltas[1]).toMatchObject({ absolute: -2.5, percent: -25, direction: 'down' })
  })

  it('flattens nested KPI objects into dotted keys', () => {
    const rows = computeComparisonRows([
      { runId: 'r1', kpis: { extra: { a: 1 }, 'extra.b': 10 } },
      { runId: 'r2', kpis: { extra: { a: 2 }, 'extra.b': 8 } },
    ])
    expect(rows.map((row) => row.key)).toEqual(['extra.a', 'extra.b'])
    expect(rows[0].deltas[1]).toMatchObject({ absolute: 1, percent: 100, direction: 'up' })
    expect(rows[1].deltas[1]).toMatchObject({ absolute: -2, percent: -20, direction: 'down' })
  })

  it('returns [] for no runs and has no deltas for a single run', () => {
    expect(computeComparisonRows([])).toEqual([])
    const single = computeComparisonRows([{ runId: 'only', kpis: { throughput: 1 } }])
    expect(single).toHaveLength(1)
    expect(single[0].deltas).toEqual([null])
  })
})

describe('KPI helpers and formatting', () => {
  it('normalizes KPI wrappers, entry lists and empty containers', () => {
    expect(normalizeKpi({ kpis: { throughput: 5 } })).toEqual({ throughput: 5 })
    expect(normalizeKpi({ aggregate: { aggregate: { wip: 2 } } })).toEqual({ wip: 2 })
    expect(normalizeKpi([{ key: 'throughput', value: 8 }, { name: 'wip', value: 3 }, { bad: true }])).toEqual({ throughput: 8, wip: 3 })
    expect(normalizeKpi({ kpis: {} })).toEqual({})
    expect(normalizeKpi(null)).toEqual({})
    expect(normalizeKpi({ 'kpis': { throughput: 4 }, custom: 1 })).toEqual({ kpis: { throughput: 4 }, custom: 1 })
  })

  it('formats KPI values', () => {
    expect(formatKpiValue(null)).toBe('-')
    expect(formatKpiValue(undefined)).toBe('-')
    expect(formatKpiValue('')).toBe('-')
    expect(formatKpiValue(12)).toBe('12')
    expect(formatKpiValue(12.34567)).toBe('12.3457')
    expect(formatKpiValue(0.1 + 0.2)).toBe('0.3')
    expect(formatKpiValue(Number.NaN)).toBe('-')
    expect(formatKpiValue('OEE 82%')).toBe('OEE 82%')
    expect(formatKpiValue(true)).toBe('true')
    expect(formatKpiValue([1, 2.5])).toBe('1, 2.5')
    expect(formatKpiValue({ a: 1 })).toBe('{"a":1}')
  })

  it('flattens KPI bags into display entries', () => {
    const entries = kpiEntries({
      throughput: 12.5,
      kpis: { wip: 4, utilization: 0.8 },
      extra: { deep: { value: 2 } },
      empty: {},
      skipped: undefined,
      missing: null,
    })
    expect(entries).toEqual([
      { key: 'throughput', value: 12.5, formatted: '12.5' },
      { key: 'wip', value: 4, formatted: '4' },
      { key: 'utilization', value: 0.8, formatted: '0.8' },
      { key: 'extra.deep.value', value: 2, formatted: '2' },
      { key: 'missing', value: null, formatted: '-' },
    ])
    expect(kpiEntries(null)).toEqual([])
  })

  it('formats signed deltas', () => {
    expect(formatSignedNumber(2.5)).toBe('+2.5')
    expect(formatSignedNumber(-2.5)).toBe('-2.5')
    expect(formatSignedNumber(0)).toBe('0')
    expect(formatSignedNumber(Number.NaN)).toBe('-')
    expect(formatDeltaAbsolute(3)).toBe('+3')
    expect(formatDeltaAbsolute(-0.125)).toBe('-0.125')
    expect(formatDeltaAbsolute(null)).toBe('-')
    expect(formatDeltaPercent(25)).toBe('+25%')
    expect(formatDeltaPercent(-12.345)).toBe('-12.35%')
    expect(formatDeltaPercent(undefined)).toBe('-')
  })

  it('parses numeric values', () => {
    expect(toNumeric(3)).toBe(3)
    expect(toNumeric(' 4.5 ')).toBe(4.5)
    expect(toNumeric('')).toBeNull()
    expect(toNumeric('abc')).toBeNull()
    expect(toNumeric(true)).toBeNull()
    expect(toNumeric(null)).toBeNull()
  })
})

describe('AI orchestrator API', () => {
  it('generates scenarios with optional fields and a long timeout', async () => {
    post.mockResolvedValueOnce({
      runId: 'orch-1',
      traceRef: 'trace-1',
      recommended: 'cand-b',
      candidates: [
        { scenarioId: 'cand-a', valid: true, runId: 'run-a', kpis: { throughput: 10 }, score: 70, rank: 2 },
        {
          scenarioId: 'cand-b',
          valid: false,
          violations: [{ code: 'CAPACITY', severity: 'error', message: 'Over capacity', fixHint: 'Add shift' }],
          runId: 'run-b',
          kpis: { throughput: 14, wip: 9 },
          score: 88.5,
          rank: 1,
        },
      ],
    })
    const result = await generateScenario({ goal: 'Boost throughput 20%', baseScenarioId: 'base', variants: 3, seeds: [1, 2], saveSnapshot: true })
    expect(post).toHaveBeenCalledWith(
      '/ai/orchestrator/scenarios:generate',
      { goal: 'Boost throughput 20%', baseScenarioId: 'base', variants: 3, seeds: [1, 2], saveSnapshot: true },
      { timeout: ORCHESTRATOR_TIMEOUT_MS },
    )
    expect(result.runId).toBe('orch-1')
    expect(result.traceRef).toBe('trace-1')
    expect(result.recommended).toBe('cand-b')
    expect(result.candidates.map((item) => item.scenarioId)).toEqual(['cand-b', 'cand-a'])
    expect(result.candidates[0]).toMatchObject({
      scenarioId: 'cand-b',
      valid: false,
      recommended: true,
      runId: 'run-b',
      score: 88.5,
      rank: 1,
      kpis: { throughput: 14, wip: 9 },
    })
    expect(result.candidates[0].violations).toEqual([
      { code: 'CAPACITY', severity: 'error', message: 'Over capacity', entityIds: [], fixHint: 'Add shift' },
    ])
    expect(result.candidates[1]).toMatchObject({ scenarioId: 'cand-a', valid: true, recommended: false, rank: 2 })
  })

  it('omits optional generation fields when not provided', async () => {
    post.mockResolvedValueOnce({ runId: 'orch-2', candidates: [] })
    await generateScenario({ goal: 'Only goal' })
    expect(post).toHaveBeenCalledWith('/ai/orchestrator/scenarios:generate', { goal: 'Only goal' }, { timeout: ORCHESTRATOR_TIMEOUT_MS })
  })

  it('normalizes candidates tolerantly', () => {
    const result = normalizeOrchestratorResult({
      data: {
        run_id: 'orch-3',
        trace_ref: 'tr-3',
        recommended: { scenario_id: 'c-2' },
        candidates: {
          'c-1': { scenario_id: 'c-1', valid: true, score: '50', kpis: { aggregate: { throughput: 5 } } },
          'c-2': { scenario_id: 'c-2', violations: [{ code: 'W', severity: 'warning', message: 'w' }], score: 60 },
        },
      },
    })
    expect(result.runId).toBe('orch-3')
    expect(result.traceRef).toBe('tr-3')
    expect(result.recommended).toBe('c-2')
    // Missing ranks get the original index + 1, explicit flags mark the recommendation.
    const byId = Object.fromEntries(result.candidates.map((item) => [item.scenarioId, item]))
    expect(byId['c-1']).toMatchObject({ valid: true, score: 50, recommended: false, kpis: { throughput: 5 } })
    expect(byId['c-2']).toMatchObject({ valid: true, score: 60, recommended: true })
    expect(byId['c-2'].violations[0]).toMatchObject({ code: 'W', severity: 'warning' })

    const flagged = normalizeOrchestratorResult({
      run_id: 'orch-4',
      candidates: [
        { scenario_id: 'x', valid: false, violations: [{ code: 'E', message: 'boom' }] },
        { scenario_id: 'y', recommended: true },
      ],
    })
    expect(flagged.recommended).toBe('y')
    expect(flagged.candidates.find((item) => item.scenarioId === 'x')?.valid).toBe(false)
    expect(flagged.candidates.find((item) => item.scenarioId === 'y')?.recommended).toBe(true)
  })

  it('lists orchestrator runs and fetches a single run', async () => {
    get.mockResolvedValueOnce({
      runs: [
        { runId: 'orch-1', status: 'COMPLETED', recommended: 'cand-a', candidates: [{ scenarioId: 'cand-a' }] },
        { runId: 'orch-2', status: 'FAILED' },
      ],
    })
    const runs = await listOrchestratorRuns()
    expect(get).toHaveBeenCalledWith('/ai/orchestrator/runs')
    expect(runs.map((run) => run.runId)).toEqual(['orch-1', 'orch-2'])
    expect(runs[0]).toMatchObject({ status: 'COMPLETED', recommended: 'cand-a' })
    expect(runs[1]).toMatchObject({ status: 'FAILED', candidates: [] })

    get.mockResolvedValueOnce({ data: { run: { runId: 'orch-9', recommended: 'c-9', candidates: [{ scenarioId: 'c-9', valid: true }] } } })
    const run = await getOrchestratorRun('orch/9')
    expect(get).toHaveBeenLastCalledWith('/ai/orchestrator/runs/orch%2F9')
    expect(run).toMatchObject({ runId: 'orch-9', recommended: 'c-9' })
    expect(run.candidates).toHaveLength(1)
  })

  it('propagates orchestrator errors', async () => {
    post.mockRejectedValueOnce(new Error('orchestrator unavailable'))
    await expect(generateScenario({ goal: 'x' })).rejects.toThrow('orchestrator unavailable')
  })

  it('normalizes approval fields on orchestration runs (camelCase and snake_case)', () => {
    const pending = normalizeOrchestratorResult({ runId: 'orch-p', candidates: [] })
    expect(pending.approved).toBe(false)
    expect(pending.approvedAt).toBeUndefined()
    expect(pending.approvedBy).toBeUndefined()

    const approved = normalizeOrchestratorResult({
      run_id: 'orch-a',
      candidates: [],
      approved: true,
      approved_at: '2026-12-26T08:30:00Z',
      approved_by: 'admin',
    })
    expect(approved).toMatchObject({
      runId: 'orch-a',
      approved: true,
      approvedAt: '2026-12-26T08:30:00Z',
      approvedBy: 'admin',
    })

    const stringFlag = normalizeOrchestratorResult({ runId: 'orch-s', is_approved: 'true', approvedTime: '2026-12-26T09:00:00Z' })
    expect(stringFlag.approved).toBe(true)
    expect(stringFlag.approvedAt).toBe('2026-12-26T09:00:00Z')
  })

  it('approves an orchestration run and returns the updated summary with approval fields', async () => {
    post.mockResolvedValueOnce({
      success: true,
      run: {
        runId: 'orch-1',
        goal: 'Balance line',
        traceRef: 'data/orchestrator/runs/orch-1.json',
        approved: true,
        approvedAt: '2026-12-26T08:30:00Z',
        approvedBy: 'admin',
        candidateCount: 2,
      },
    })
    const approved = await approveOrchestratorRun('orch-1')
    expect(post).toHaveBeenCalledWith('/ai/orchestrator/runs/orch-1/approve')
    expect(approved).toMatchObject({
      runId: 'orch-1',
      goal: 'Balance line',
      traceRef: 'data/orchestrator/runs/orch-1.json',
      approved: true,
      approvedAt: '2026-12-26T08:30:00Z',
      approvedBy: 'admin',
      candidates: [],
    })

    // Path parameter is URL-encoded and a bare summary body is accepted too.
    post.mockResolvedValueOnce({ runId: 'orch/2', approved: true, approvedBy: 'bob' })
    const encoded = await approveOrchestratorRun('orch/2')
    expect(post).toHaveBeenLastCalledWith('/ai/orchestrator/runs/orch%2F2/approve')
    expect(encoded).toMatchObject({ runId: 'orch/2', approved: true, approvedBy: 'bob' })

    // A successful approve defaults to approved=true even when the summary omits the flag.
    post.mockResolvedValueOnce({ success: true, run: { runId: 'orch-3', traceRef: 't-3' } })
    await expect(approveOrchestratorRun('orch-3')).resolves.toMatchObject({ runId: 'orch-3', approved: true })

    post.mockRejectedValueOnce(new Error('编排运行记录不存在'))
    await expect(approveOrchestratorRun('orch-missing')).rejects.toThrow('编排运行记录不存在')
  })
})
