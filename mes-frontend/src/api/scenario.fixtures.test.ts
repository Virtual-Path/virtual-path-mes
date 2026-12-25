/**
 * Real-payload contract tests (M4 integration).
 *
 * Every JSON / NDJSON file under `./__fixtures__/` was captured from a live run of
 * `virtual-path-sim` + `mes-ai-service` (see `scripts/e2e_sim_orchestrator.py --dump-fixtures`).
 * These tests push the real payloads through the same normalisers the Scenario Workbench uses
 * and assert the exact shapes the pages consume. Only oversized nested arrays inside
 * `orchestrator-generate.json` (comparison runs' station lists, KPI rows, station rows and
 * snapshot runKpis station lists) were trimmed; every field name and shape is unchanged.
 */
import { describe, expect, it } from 'vitest'
import comparisonFixture from './__fixtures__/sim-comparison.json'
import eventsRaw from './__fixtures__/sim-run-events.ndjson?raw'
import runCreateFixture from './__fixtures__/sim-run-create.json'
import runFixture from './__fixtures__/sim-run.json'
import scenarioFixture from './__fixtures__/sim-scenario.json'
import scenariosFixture from './__fixtures__/sim-scenarios.json'
import snapshotCreateFixture from './__fixtures__/sim-snapshot-create.json'
import snapshotsFixture from './__fixtures__/sim-snapshots.json'
import validateInvalidFixture from './__fixtures__/sim-validate-invalid.json'
import validateValidFixture from './__fixtures__/sim-validate-valid.json'
import orchestratorFixture from './__fixtures__/orchestrator-generate.json'
import {
  computeComparisonRows,
  extractComparison,
  kpiEntries,
  normalizeKpi,
  normalizeOrchestratorResult,
  normalizeScenarioDetail,
  normalizeScenarios,
  normalizeSimRun,
  normalizeSnapshot,
  normalizeSnapshots,
  normalizeValidation,
} from './scenario'

const round4 = (value: number) => Math.round(value * 10000) / 10000 + 0
const scalarKeys = (aggregate: Record<string, unknown>) =>
  Object.keys(aggregate).filter((key) => key !== 'stations' && key !== 'warnings')

describe('real sim scenario fixtures', () => {
  it('normalises the real GET /api/v1/scenarios summary list', () => {
    const scenarios = normalizeScenarios(scenariosFixture)

    expect(scenarios).toHaveLength(scenariosFixture.length)
    expect(scenarios.map((item) => item.scenarioId)).toEqual(scenariosFixture.map((item) => item.scenarioId))
    for (const [index, raw] of scenariosFixture.entries()) {
      expect(scenarios[index]).toMatchObject({
        scenarioId: raw.scenarioId,
        name: raw.name,
        stationCount: raw.stations,
        productCount: raw.products,
        orderCount: raw.orders,
      })
    }
    // Flat summary counts with no description / timestamps still render as valid rows.
    expect(scenarios[0]).toMatchObject({ scenarioId: 'scn_inspection_line', stationCount: 4, productCount: 1, orderCount: 2 })
    expect(scenarios.some((item) => item.scenarioId.startsWith('scn_inspection_line-'))).toBe(true)
  })

  it('normalises the real GET /api/v1/scenarios/{id} document (counts nested zones[].lines[].stations[])', () => {
    const detail = normalizeScenarioDetail(scenarioFixture, 'fallback-should-not-win')
    const nestedStations = scenarioFixture.zones.reduce(
      (total, zone) => total + zone.lines.reduce((lineTotal, line) => lineTotal + line.stations.length, 0),
      0,
    )

    expect(detail.scenarioId).toBe('scn_inspection_line')
    expect(detail.name).toBe(scenarioFixture.name)
    expect(detail.description).toBe(scenarioFixture.description)
    expect(detail.version).toBe('1.0')
    expect(detail.stationCount).toBe(4)
    expect(detail.stationCount).toBe(nestedStations)
    expect(detail.productCount).toBe(scenarioFixture.products.length)
    expect(detail.orderCount).toBe(scenarioFixture.orders.length)
    expect(detail.definition).toEqual(scenarioFixture)
    expect(Array.isArray(detail.definition.zones)).toBe(true)
  })
})

describe('real validation fixtures', () => {
  it('normalises the real valid POST /api/v1/validate result', () => {
    const result = normalizeValidation(validateValidFixture, 'scn_inspection_line')

    expect(result.valid).toBe(true)
    expect(result.schemaVersion).toBe('1.0')
    expect(result.scenarioId).toBe('scn_inspection_line')
    expect(result.violations).toEqual([])
    expect(result.summary).toMatchObject({ errors: 0, warnings: 0, infos: 0, errorCount: 0, warningCount: 0, infoCount: 0, total: 0 })
  })

  it('normalises the real invalid POST /api/v1/validate result with rule violations', () => {
    const result = normalizeValidation(validateInvalidFixture, 'fallback')
    const fixture = validateInvalidFixture

    expect(result.valid).toBe(false)
    expect(result.schemaVersion).toBe(fixture.schemaVersion)
    expect(result.scenarioId).toBe(fixture.scenarioId)
    expect(result.violations).toHaveLength(fixture.violations.length)
    expect(result.violations).toEqual(
      fixture.violations.map((violation) => ({
        code: violation.code,
        severity: violation.severity,
        message: violation.message,
        entityIds: violation.entityIds,
        fixHint: violation.fixHint,
      })),
    )
    // Every row rendered by ValidationDialog has a taggable severity + entity chips + hint.
    for (const violation of result.violations) {
      expect(violation.severity).toBe('error')
      expect(violation.message.length).toBeGreaterThan(0)
      expect(violation.entityIds.length).toBeGreaterThan(0)
      expect(violation.fixHint).toBeTruthy()
    }
    expect(result.violations.map((violation) => violation.code)).toEqual(
      expect.arrayContaining(['ROUTE_UNKNOWN_STATION', 'ORDER_UNKNOWN_PRODUCT']),
    )
    expect(result.summary).toMatchObject({
      errors: 2,
      warnings: 0,
      infos: 0,
      errorCount: 2,
      warningCount: 0,
      infoCount: 0,
      total: 2,
    })
  })
})

describe('real sim run fixtures', () => {
  it('normalises the real SimRunRecord from POST and GET /api/v1/sim-runs (per-seed kpis list + aggregate)', () => {
    const posted = normalizeSimRun(runCreateFixture)
    const fetched = normalizeSimRun(runFixture)
    const expectedKeys = scalarKeys(runFixture.aggregate)

    expect(posted.runId).toBe(runFixture.runId)
    expect(posted.scenarioId).toBe('scn_inspection_line')
    expect(posted.status).toBe('COMPLETED')
    expect(posted.seeds).toEqual([101, 102])
    expect(posted.createdAt).toBe(runFixture.createdAt)

    // The scalar KPI bag comes from `aggregate`; the per-seed `kpis` list is not mistaken for it.
    expect(Object.keys(posted.aggregate).sort()).toEqual([...expectedKeys].sort())
    expect(posted.kpis).toEqual(posted.aggregate)
    expect(posted.kpis.throughputUnits).toBe(runFixture.aggregate.throughputUnits)
    expect(posted.kpis.leadTimeAvgSec).toBe(runFixture.aggregate.leadTimeAvgSec)
    expect(posted.kpis.onTimeRate).toBe(runFixture.aggregate.onTimeRate)
    expect(posted.kpis).not.toHaveProperty('stations')
    expect(posted.kpis).not.toHaveProperty('warnings')
    expect(Object.keys(posted.kpis).length).toBeGreaterThanOrEqual(8)

    // Event log refs resolve to the real NDJSON download URLs, not stringified objects.
    expect(posted.eventLogRefs).toEqual(runFixture.eventLogRefs.map((ref) => ref.href))
    expect(posted.eventLogRefs[0]).toBe(`/api/v1/sim-runs/${runFixture.runId}/events?seed=101`)

    // KPI grid rows: every scalar entry formats to a non-empty value and hides run details.
    const entries = kpiEntries(posted.kpis)
    expect(entries.map((entry) => entry.key).sort()).toEqual([...expectedKeys].sort())
    expect(entries.every((entry) => entry.formatted !== '')).toBe(true)
    expect(entries.some((entry) => entry.key === 'stations' || entry.key === 'warnings')).toBe(false)

    // GET and POST records are identical; `{ data }` envelopes are tolerated too.
    expect(fetched.kpis).toEqual(posted.kpis)
    expect(fetched.eventLogRefs).toEqual(posted.eventLogRefs)
    expect(normalizeSimRun({ data: runFixture }).runId).toBe(posted.runId)

    // Raw aggregate keeps the structural detail (stations[] / warnings[]) for viewers.
    const rawAggregate = runFixture.aggregate as Record<string, unknown>
    expect(Array.isArray(normalizeKpi(rawAggregate).stations)).toBe(true)
    expect(Array.isArray(normalizeKpi(rawAggregate).warnings)).toBe(true)
  })

  it('keeps the captured NDJSON event log fixture parseable (first lines of seed 101)', () => {
    const lines = eventsRaw.trim().split(/\r?\n/)
    expect(lines).toHaveLength(25)
    const events = lines.map((line) => JSON.parse(line) as { t: number; type: string; entityId: string; entityType: string })
    for (const event of events) {
      expect(typeof event.t).toBe('number')
      expect(typeof event.type).toBe('string')
      expect(typeof event.entityId).toBe('string')
      expect(typeof event.entityType).toBe('string')
    }
    expect(events[0]).toMatchObject({ t: 0, type: 'shift.change' })
    for (let index = 1; index < events.length; index += 1) {
      expect(events[index].t).toBeGreaterThanOrEqual(events[index - 1].t)
    }
  })
})

describe('real comparison fixture', () => {
  const fixture = comparisonFixture
  const comparison = extractComparison(fixture, fixture.runIds)

  it('extracts runs with aggregate scalar KPIs and station utilizations per run', () => {
    expect(comparison.runs).toHaveLength(fixture.runs.length)
    expect(comparison.runs.map((run) => run.runId)).toEqual(fixture.runIds)
    for (const [index, raw] of fixture.runs.entries()) {
      const run = comparison.runs[index]
      expect(run.scenarioId).toBe(raw.scenarioId)
      expect(run.seeds).toEqual(raw.seeds)
      expect(run.kpis).toEqual(
        Object.fromEntries(Object.entries(raw.aggregate).filter(([key]) => key !== 'stations' && key !== 'warnings')),
      )
      expect(run.kpis).not.toHaveProperty('stations')
      expect(run.kpis).not.toHaveProperty('warnings')
    }

    expect(comparison.stations).toHaveLength(fixture.stations.length)
    for (const [index, raw] of fixture.stations.entries()) {
      expect(comparison.stations[index].stationId).toBe(raw.stationId)
      expect(comparison.stations[index].values).toEqual(raw.values.map((cell) => cell.utilization))
    }
  })

  it('builds comparison rows with deltas vs the baseline run matching sim percentages', () => {
    const rows = computeComparisonRows(comparison.runs.map((run) => ({ runId: run.runId, kpis: run.kpis })))
    const expectedRowKeys = Object.keys(comparison.runs[0].kpis)

    // Rows are the union of aggregate scalar keys (seedCount + the 9 sim delta-table KPIs) in base-run order.
    expect(rows.map((row) => row.key)).toEqual(expectedRowKeys)
    expect(rows.map((row) => row.key)).toEqual(expect.arrayContaining(fixture.kpis.map((row) => row.kpi)))
    expect(rows.some((row) => row.key === 'stations' || row.key === 'warnings')).toBe(false)

    for (const rawRow of fixture.kpis) {
      const row = rows.find((item) => item.key === rawRow.kpi)
      expect(row).toBeDefined()
      if (!row) continue
      const rawValues = rawRow.values as Array<{ value: number; absoluteDelta: number; percentageDelta?: number | null }>
      expect(row.values.map((cell) => cell.numeric)).toEqual(rawValues.map((cell) => cell.value))
      expect(row.deltas[0]).toBeNull()
      const rawDelta = rawValues[1]
      const delta = row.deltas[1]
      expect(delta?.absolute).toBe(round4(rawDelta.absoluteDelta))
      if (rawDelta.percentageDelta !== null && rawDelta.percentageDelta !== undefined) {
        expect(delta?.percent).toBe(round4(rawDelta.percentageDelta))
      }
    }

    const leadTimeRow = rows.find((row) => row.key === 'leadTimeAvgSec')
    expect(leadTimeRow).toBeDefined()
    // The variant candidate runs a scaled cycle time: real non-zero comparison delta.
    expect(leadTimeRow?.deltas[1]?.absolute).toBeLessThan(0)
    expect(leadTimeRow?.deltas[1]?.direction).toBe('down')
    expect(leadTimeRow?.deltas[1]?.percent).toBeCloseTo(fixture.kpis[1].values[1].percentageDelta ?? 0, 4)
    const throughputRow = rows.find((row) => row.key === 'throughputUnits')
    expect(throughputRow?.deltas[1]?.direction).toBe('flat')
  })
})

describe('real snapshot fixtures', () => {
  it('normalises the real POST /api/v1/scenarios/{id}/snapshots response', () => {
    const snapshot = normalizeSnapshot(snapshotCreateFixture, 'fallback')

    expect(snapshot.snapshotId).toBe(snapshotCreateFixture.snapshotId)
    expect(snapshot.snapshotId.startsWith('snp_')).toBe(true)
    expect(snapshot.scenarioId).toBe(snapshotCreateFixture.scenarioId)
    expect(snapshot.label).toBe('Baseline inspection line')
    expect(snapshot.createdAt).toBe(snapshotCreateFixture.createdAt)
    expect(snapshot.raw).toMatchObject({ contentHash: snapshotCreateFixture.contentHash, runIds: [runFixture.runId] })
  })

  it('normalises the real GET /api/v1/scenarios/{id}/snapshots list (snapshot created by the orchestrator)', () => {
    const recommendedId = orchestratorFixture.recommendedScenarioId
    const snapshots = normalizeSnapshots(snapshotsFixture, recommendedId)

    expect(snapshots).toHaveLength(snapshotsFixture.length)
    expect(snapshots[0].snapshotId).toBe(orchestratorFixture.snapshot.snapshotId)
    expect(snapshots[0].snapshotId).toBe(snapshotsFixture[0].snapshotId)
    expect(snapshots[0].scenarioId).toBe(recommendedId)
    expect(snapshots[0].label).toBe(`AI ${orchestratorFixture.goal}`)
    expect(snapshots[0].createdAt).toBe(snapshotsFixture[0].createdAt)
    expect(snapshots[0].raw).toBeDefined()
  })
})

describe('real orchestrator generate fixture', () => {
  const fixture = orchestratorFixture
  const result = normalizeOrchestratorResult(fixture)

  it('normalises run metadata, sorted candidates and the recommended scenario', () => {
    expect(result.runId).toBe(fixture.runId)
    expect(result.runId.startsWith('orch-')).toBe(true)
    expect(result.traceRef).toBe(fixture.traceRef)
    expect(result.goal).toBe(fixture.goal)
    expect(result.createdAt).toBe(fixture.timestamp)
    expect(result.recommended).toBe(fixture.recommendedScenarioId)
    expect(result.recommended).toBe(fixture.recommended.scenarioId)

    expect(result.candidates).toHaveLength(fixture.candidates.length)
    expect(result.candidates.map((candidate) => candidate.rank)).toEqual([1, 2])

    const top = result.candidates[0]
    expect(top).toMatchObject({
      scenarioId: fixture.recommendedScenarioId,
      runId: fixture.recommendedRunId,
      valid: true,
      rank: 1,
      score: fixture.recommended.score,
      recommended: true,
      name: fixture.recommended.name,
    })
    expect(top.score).toBeGreaterThan(0)
    expect(top.kpis.throughputUnits).toBe(fixture.recommended.kpis.throughputUnits)
    expect(top.kpis.leadTimeAvgSec).toBe(fixture.recommended.kpis.leadTimeAvgSec)
    expect(top.kpis.onTimeRate).toBe(fixture.recommended.kpis.onTimeRate)
    expect(top.kpis.scrapUnits).toBe(fixture.recommended.kpis.scrapUnits)
    expect(top.kpis.averageUtilization).toBe(fixture.recommended.kpis.averageUtilization)
    expect(top.kpis).not.toHaveProperty('stations')
    expect(top.kpis).not.toHaveProperty('warnings')
    expect(top.violations).toEqual([])

    for (const candidate of result.candidates) {
      const raw = fixture.candidates.find((item) => item.scenarioId === candidate.scenarioId)
      expect(raw).toBeDefined()
      expect(candidate.valid).toBe(true)
      expect(candidate.valid).toBe(raw?.valid)
      expect(candidate.runId).toBe(raw?.runId)
      expect(candidate.score).toBe(raw?.score)
      expect(candidate.rank).toBe(raw?.rank)
      expect(candidate.score).toBeGreaterThan(0)
      expect(candidate.recommended).toBe(candidate.scenarioId === fixture.recommendedScenarioId)
      expect(Object.keys(candidate.kpis).length).toBeGreaterThanOrEqual(8)
      expect(candidate.kpis).not.toHaveProperty('stations')
      const entries = kpiEntries(candidate.kpis)
      expect(entries.length).toBeGreaterThanOrEqual(8)
      expect(entries.every((entry) => entry.formatted !== '')).toBe(true)
    }

    // Candidate KPI cards keep only scalar aggregate fields (all 10 real aggregate scalars).
    expect(Object.keys(top.kpis).sort()).toEqual(scalarKeys(fixture.recommended.kpis as Record<string, unknown>).sort())
  })

  it('exposes the orchestrator snapshot and trace details to the UI', () => {
    const snapshot = normalizeSnapshot(fixture.snapshot, fixture.recommendedScenarioId)
    expect(snapshot.snapshotId).toBe(fixture.snapshot.snapshotId)
    expect(snapshot.scenarioId).toBe(fixture.recommendedScenarioId)
    expect(snapshot.label).toBe(`AI ${fixture.goal}`)
    expect(snapshot.createdAt).toBe(fixture.snapshot.createdAt)

    // The raw payload (used by getOrchestratorRun / audit views) keeps approval + trace fields.
    expect(result.raw).toMatchObject({
      baseScenarioId: 'scn_inspection_line',
      approved: false,
      approvedAt: null,
      approvedBy: null,
      recommendedRunId: fixture.recommendedRunId,
    })
    expect(Array.isArray(result.raw?.steps)).toBe(true)
    expect(Array.isArray(fixture.steps)).toBe(true)
    expect(fixture.steps.every((step) => step.ok)).toBe(true)
  })
})
