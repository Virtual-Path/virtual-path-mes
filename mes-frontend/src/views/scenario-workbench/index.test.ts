// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import ElementPlus from 'element-plus'
import { i18n } from '@/i18n'
import { mountComponent, flushPromises } from '@/test/mount'
import ScenarioWorkbench from './index.vue'
import type { ComparisonResult, ScenarioDetail, ScenarioSummary, SimRun, SnapshotSummary, ValidationResult } from '@/api/scenario'

const listScenarios = vi.fn()
const getScenario = vi.fn()
const validateScenario = vi.fn()
const listSnapshots = vi.fn()
const submitSimRun = vi.fn()
const listSimRuns = vi.fn()
const compareRuns = vi.fn()

vi.mock('@/api/scenario', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/scenario')>()
  return {
    ...actual,
    listScenarios: (...args: unknown[]) => listScenarios(...args),
    getScenario: (...args: unknown[]) => getScenario(...args),
    validateScenario: (...args: unknown[]) => validateScenario(...args),
    listSnapshots: (...args: unknown[]) => listSnapshots(...args),
    submitSimRun: (...args: unknown[]) => submitSimRun(...args),
    listSimRuns: (...args: unknown[]) => listSimRuns(...args),
    compareRuns: (...args: unknown[]) => compareRuns(...args),
  }
})

const scenarios: ScenarioSummary[] = [
  {
    scenarioId: 'line-a',
    name: 'Line A',
    description: 'Base line',
    stationCount: 4,
    productCount: 2,
    orderCount: 9,
    updatedAt: '2026-12-01T10:00:00Z',
  },
  { scenarioId: 'line-b', name: 'Line B', stationCount: 3, productCount: 1, orderCount: 5 },
]

const runs: SimRun[] = [
  {
    runId: 'run-1',
    scenarioId: 'line-a',
    status: 'COMPLETED',
    seeds: [42],
    aggregate: { throughput: 100, utilization: 0.8, custom_metric: 'alpha' },
    kpis: { throughput: 100, utilization: 0.8, custom_metric: 'alpha' },
    eventLogRefs: ['logs/run-1.jsonl'],
    createdAt: '2026-12-02T08:00:00Z',
  },
  {
    runId: 'run-2',
    scenarioId: 'line-b',
    status: 'COMPLETED',
    seeds: [7],
    aggregate: { throughput: 125, utilization: 0.6, custom_metric: 'beta' },
    kpis: { throughput: 125, utilization: 0.6, custom_metric: 'beta' },
    eventLogRefs: [],
    createdAt: '2026-12-03T08:00:00Z',
  },
]

const findButton = (root: ParentNode, text: string): HTMLButtonElement | undefined =>
  Array.from(root.querySelectorAll('button')).find((button) => (button.textContent || '').replace(/\s+/g, ' ').includes(text)) as
    | HTMLButtonElement
    | undefined

const bodyText = () => (document.body.textContent || '').replace(/\s+/g, ' ')

const tableRows = (root: ParentNode, tableIndex: number): HTMLTableRowElement[] => {
  const tables = root.querySelectorAll('.el-table')
  const table = tables[tableIndex]
  if (!table) return []
  return Array.from(table.querySelectorAll('.el-table__body-wrapper tbody tr.el-table__row')) as HTMLTableRowElement[]
}

const mountPage = async () => {
  const mounted = mountComponent(ScenarioWorkbench, { plugins: [ElementPlus, i18n] })
  await flushPromises()
  await flushPromises()
  return mounted
}

beforeEach(() => {
  i18n.global.locale.value = 'zh-CN'
  document.body.innerHTML = ''
  vi.clearAllMocks()
  listScenarios.mockResolvedValue(scenarios)
  listSimRuns.mockResolvedValue(runs)
})

afterEach(() => {
  document.body.innerHTML = ''
})

describe('Scenario Workbench page', () => {
  it('loads and renders scenarios and simulation runs', async () => {
    const { host, unmount } = await mountPage()

    expect(listScenarios).toHaveBeenCalledTimes(1)
    expect(listSimRuns).toHaveBeenCalledWith(undefined)

    const scenarioRows = tableRows(host, 0)
    expect(scenarioRows).toHaveLength(2)
    expect(scenarioRows[0].textContent).toContain('line-a')
    expect(scenarioRows[0].textContent).toContain('Line A')
    expect(scenarioRows[0].textContent).toContain('Base line')
    expect(scenarioRows[0].textContent).toContain('4')
    expect(scenarioRows[0].textContent).toContain('9')
    expect(scenarioRows[1].textContent).toContain('line-b')

    const runRows = tableRows(host, 1)
    expect(runRows).toHaveLength(2)
    expect(runRows[0].textContent).toContain('run-1')
    expect(runRows[0].textContent).toContain('COMPLETED')
    expect(runRows[0].textContent).toContain('42')
    expect(runRows[0].textContent).toContain('吞吐量')
    expect(runRows[0].textContent).toContain('100')
    expect(runRows[0].textContent).toContain('custom_metric')
    expect(runRows[1].textContent).toContain('run-2')

    // Compare requires at least two selected runs.
    const compareButton = findButton(host, '对比所选')
    expect(compareButton?.disabled).toBe(true)
    expect(compareButton?.textContent).toContain('对比所选 (0)')
    unmount()
  })

  it('validates a scenario and shows violations in the dialog', async () => {
    const validation: ValidationResult = {
      schemaVersion: '1.0',
      scenarioId: 'line-a',
      valid: false,
      violations: [
        {
          code: 'STATION_OVERLOAD',
          severity: 'error',
          message: 'Station overloaded',
          entityIds: ['ST-1', 'ST-2'],
          fixHint: 'Add a station',
        },
        { code: 'MISSING_DUE_DATE', severity: 'warning', message: 'Order without due date', entityIds: [] },
      ],
      summary: { errorCount: 1, warningCount: 1 },
    }
    validateScenario.mockResolvedValue(validation)
    const { host, unmount } = await mountPage()

    findButton(tableRows(host, 0)[0], '校验')!.click()
    await flushPromises()
    await flushPromises()

    expect(validateScenario).toHaveBeenCalledWith('line-a')
    const text = bodyText()
    expect(text).toContain('方案校验')
    expect(text).toContain('方案校验未通过')
    expect(text).toContain('错误 1 / 警告 1 / 信息 0')
    expect(text).toContain('STATION_OVERLOAD')
    expect(text).toContain('Station overloaded')
    expect(text).toContain('Add a station')
    expect(text).toContain('ST-1')
    expect(text).toContain('ST-2')
    expect(text).toContain('MISSING_DUE_DATE')
    expect(text).toContain('Order without due date')
    unmount()
  })

  it('shows a passing validation result without violations', async () => {
    validateScenario.mockResolvedValue({ schemaVersion: '1.0', scenarioId: 'line-b', valid: true, violations: [] })
    const { host, unmount } = await mountPage()

    findButton(tableRows(host, 0)[1], '校验')!.click()
    await flushPromises()
    await flushPromises()

    expect(validateScenario).toHaveBeenCalledWith('line-b')
    const text = bodyText()
    expect(text).toContain('方案校验通过')
    expect(text).toContain('未发现违规项')
    expect(text).not.toContain('方案校验未通过')
    unmount()
  })

  it('opens the pretty-printed JSON viewer', async () => {
    const detail: ScenarioDetail = {
      scenarioId: 'line-a',
      name: 'Line A',
      stationCount: 1,
      productCount: 0,
      orderCount: 0,
      definition: { scenarioId: 'line-a', name: 'Line A', stations: [{ id: 'st-1' }], meta: { schemaVersion: '1.0' } },
    }
    getScenario.mockResolvedValue(detail)
    const { host, unmount } = await mountPage()

    findButton(tableRows(host, 0)[0], '查看 JSON')!.click()
    await flushPromises()
    await flushPromises()

    expect(getScenario).toHaveBeenCalledWith('line-a')
    const text = bodyText()
    expect(text).toContain('方案 JSON')
    expect(text).toContain('"scenarioId": "line-a"')
    expect(text).toContain('"id": "st-1"')
    expect(text).toContain('"schemaVersion": "1.0"')
    unmount()
  })

  it('submits a simulation run and shows the KPI summary from aggregate', async () => {
    const newRun: SimRun = {
      runId: 'run-9',
      scenarioId: 'line-a',
      status: 'COMPLETED',
      seeds: [42, 43],
      aggregate: { throughput: 12.5, utilization: 0.83, custom_metric: 'ok' },
      kpis: { throughput: 12.5, utilization: 0.83, custom_metric: 'ok' },
      eventLogRefs: ['logs/run-9.jsonl'],
      createdAt: '2026-12-05T09:30:00Z',
    }
    submitSimRun.mockResolvedValue(newRun)
    const { host, unmount } = await mountPage()

    findButton(tableRows(host, 0)[0], '运行仿真')!.click()
    await flushPromises()
    await flushPromises()
    await flushPromises()

    expect(submitSimRun).toHaveBeenCalledWith({ scenarioId: 'line-a' })
    // The runs list is reloaded after a simulation finishes.
    expect(listSimRuns).toHaveBeenCalledTimes(2)
    const text = bodyText()
    expect(text).toContain('仿真结果')
    expect(text).toContain('run-9')
    expect(text).toContain('吞吐量')
    expect(text).toContain('12.5')
    expect(text).toContain('custom_metric')
    expect(text).toContain('ok')
    expect(text).toContain('0.83')
    expect(text).toContain('42, 43')
    expect(text).toContain('logs/run-9.jsonl')
    unmount()
  })

  it('compares selected runs and renders KPI deltas and station utilization', async () => {
    const comparison: ComparisonResult = {
      runs: [
        { runId: 'run-1', scenarioId: 'line-a', seeds: [], kpis: { throughput: 100, utilization: 0.8 } },
        { runId: 'run-2', scenarioId: 'line-b', seeds: [], kpis: { throughput: 125, utilization: 0.6 } },
      ],
      stations: [
        { stationId: 'ST-1', name: 'Cutting', values: [0.8, 0.9] },
        { stationId: 'ST-2', values: [0.5, null] },
      ],
      deltas: [],
    }
    compareRuns.mockResolvedValue(comparison)
    const { host, unmount } = await mountPage()

    const runRows = tableRows(host, 1)
    runRows[0].querySelector<HTMLInputElement>('input[type="checkbox"]')!.click()
    await flushPromises()
    runRows[1].querySelector<HTMLInputElement>('input[type="checkbox"]')!.click()
    await flushPromises()

    expect(bodyText()).toContain('已选择 2 个运行')
    const compareButton = findButton(host, '对比所选')!
    expect(compareButton.disabled).toBe(false)
    compareButton.click()
    await flushPromises()
    await flushPromises()

    expect(compareRuns).toHaveBeenCalledWith(['run-1', 'run-2'])
    const text = bodyText()
    expect(text).toContain('方案对比')
    expect(text).toContain('KPI 对比')
    expect(text).toContain('吞吐量')
    expect(text).toContain('+25')
    expect(text).toContain('(+25%)')
    expect(text).toContain('-0.2')
    expect(text).toContain('(-25%)')
    expect(text).toContain('工位利用率对比')
    expect(text).toContain('ST-1')
    expect(text).toContain('Cutting')
    expect(text).toContain('0.9')
    expect(text).toContain('ST-2')

    // Up / down deltas are colour-coded via distinct classes.
    expect(document.body.querySelector('.delta--up')).toBeTruthy()
    expect(document.body.querySelector('.delta--down')).toBeTruthy()
    unmount()
  })

  it('opens the snapshots dialog for a scenario', async () => {
    const snapshots: SnapshotSummary[] = [
      { snapshotId: 'snap-1', scenarioId: 'line-a', label: 'Baseline', createdAt: '2026-12-01T00:00:00Z' },
    ]
    listSnapshots.mockResolvedValue(snapshots)
    const { host, unmount } = await mountPage()

    findButton(tableRows(host, 0)[0], '快照')!.click()
    await flushPromises()
    await flushPromises()

    expect(listSnapshots).toHaveBeenCalledWith('line-a')
    const text = bodyText()
    expect(text).toContain('场景快照')
    expect(text).toContain('snap-1')
    expect(text).toContain('Baseline')
    unmount()
  })

  it('shows error states for both sections and retries loading', async () => {
    listScenarios.mockReset()
    listScenarios.mockRejectedValueOnce(new Error('gateway down')).mockResolvedValueOnce(scenarios)
    listSimRuns.mockReset()
    listSimRuns.mockRejectedValueOnce(new Error('sim offline')).mockResolvedValueOnce(runs)
    const { host, unmount } = await mountPage()

    expect(bodyText()).toContain('gateway down')
    expect(bodyText()).toContain('sim offline')
    expect(tableRows(host, 0)).toHaveLength(0)
    expect(tableRows(host, 1)).toHaveLength(0)

    findButton(host, '重试')!.click()
    await flushPromises()
    await flushPromises()
    expect(tableRows(host, 0)).toHaveLength(2)

    findButton(host, '重试')!.click()
    await flushPromises()
    await flushPromises()
    expect(tableRows(host, 1)).toHaveLength(2)
    expect(bodyText()).not.toContain('gateway down')
    expect(bodyText()).not.toContain('sim offline')
    unmount()
  })

  it('refreshes both sections when refresh is clicked', async () => {
    const { host, unmount } = await mountPage()

    findButton(host, '刷新')!.click()
    await flushPromises()
    await flushPromises()
    expect(listScenarios).toHaveBeenCalledTimes(2)
    expect(listSimRuns).toHaveBeenCalledTimes(2)
    unmount()
  })

  it('opens the JSON import and AI generation dialogs from the header', async () => {
    const { host, unmount } = await mountPage()

    findButton(host, 'JSON 导入')!.click()
    await flushPromises()
    expect(bodyText()).toContain('导入方案 JSON')
    expect(host.querySelector('.import-textarea textarea')).toBeTruthy()

    findButton(host, 'AI 生成方案')!.click()
    await flushPromises()
    expect(bodyText()).toContain('AI 方案生成')
    expect(bodyText()).toContain('生成目标')
    expect(bodyText()).toContain('开始生成')
    unmount()
  })
})
