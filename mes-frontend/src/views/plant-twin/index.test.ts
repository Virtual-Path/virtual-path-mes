// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import ElementPlus, { ElMessageBox } from 'element-plus'
import { i18n } from '@/i18n'
import { flushPromises, mountComponent } from '@/test/mount'
import { wsConnected } from '@/utils/websocket'
import PlantTwinPage from './index.vue'
import type { ScenarioDetail, ScenarioSummary } from '@/api/scenario'
import type { CalibrationApplyResult, CalibrationFitResult } from '@/api/twin'

const mocks = vi.hoisted(() => ({
  listScenarios: vi.fn(),
  getScenario: vi.fn(),
  fitSimCalibration: vi.fn(),
  applySimCalibration: vi.fn(),
  listTwinBindings: vi.fn(),
  createTwinBinding: vi.fn(),
  updateTwinBinding: vi.fn(),
  deleteTwinBinding: vi.fn(),
  testTwinBinding: vi.fn(),
  disconnect: vi.fn(),
  wsHandler: null as null | ((data: any) => void),
}))

vi.mock('@/api/scenario', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/scenario')>()
  return {
    ...actual,
    listScenarios: (...args: unknown[]) => mocks.listScenarios(...args),
    getScenario: (...args: unknown[]) => mocks.getScenario(...args),
  }
})

vi.mock('@/api/twin', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/twin')>()
  return {
    ...actual,
    fitSimCalibration: (...args: unknown[]) => mocks.fitSimCalibration(...args),
    applySimCalibration: (...args: unknown[]) => mocks.applySimCalibration(...args),
    listTwinBindings: (...args: unknown[]) => mocks.listTwinBindings(...args),
    createTwinBinding: (...args: unknown[]) => mocks.createTwinBinding(...args),
    updateTwinBinding: (...args: unknown[]) => mocks.updateTwinBinding(...args),
    deleteTwinBinding: (...args: unknown[]) => mocks.deleteTwinBinding(...args),
    testTwinBinding: (...args: unknown[]) => mocks.testTwinBinding(...args),
  }
})

vi.mock('@/utils/websocket', async () => {
  const { ref } = await import('vue')
  return {
    wsConnected: ref(false),
    useWebSocket: (cb: (data: any) => void) => {
      mocks.wsHandler = cb
      return { connect: vi.fn(), disconnect: mocks.disconnect }
    },
  }
})

vi.mock('./PlantTwinScene.vue', async () => {
  const { h } = await import('vue')
  return {
    default: {
      name: 'PlantTwinScene',
      props: ['layout', 'states', 'selectedId'],
      emits: ['select'],
      setup(_props: unknown, { emit }: { emit: (event: string, id: string) => void }) {
        return () => h('div', { class: 'stub-scene', onClick: () => emit('select', 'st_20') })
      },
    },
  }
})

const simSummary: ScenarioSummary = { scenarioId: 'scn_line_a', name: '检测线 A', stationCount: 2, productCount: 1, orderCount: 1 }

const simDetail: ScenarioDetail = {
  scenarioId: 'scn_line_a',
  name: '检测线 A',
  stationCount: 2,
  productCount: 1,
  orderCount: 1,
  definition: {
    schemaVersion: '1.0',
    scenarioId: 'scn_line_a',
    name: '检测线 A',
    zones: [
      {
        id: 'zone_sim',
        name: '仿真车间',
        lines: [
          {
            id: 'line_sim',
            name: '仿真线',
            stations: [
              {
                id: 'sim_st_1',
                name: '仿真上料',
                modelId: 'eq.a@1.0.0',
                transform: { pos: [1000, 0, 2000] },
                footprint: { size: [1000, 1000] },
                process: { cycleTime: { dist: 'constant', value: 5 } },
              },
              {
                id: 'sim_st_2',
                name: '仿真检测',
                modelId: 'eq.b@1.0.0',
                transform: { pos: [4000, 0, 2000] },
                footprint: { size: [1200, 1200] },
                process: { cycleTime: { dist: 'normal', mean: 9, stdDev: 1, min: 5, max: 12 } },
              },
            ],
          },
        ],
      },
    ],
  },
}

const fitResult: CalibrationFitResult = {
  scenarioId: 'scn_line_a',
  stationId: 'sim_st_1',
  stationName: '仿真上料',
  from: '2026-12-01T00:00:00Z',
  to: '2026-12-02T00:00:00Z',
  window: null,
  influxEnabled: true,
  sampleCount: 40,
  stats: { count: 40, mean: 12, stdDev: 2.0255, min: 10, max: 14, p50: 12, p95: 14 },
  suggestedDistribution: { dist: 'normal', mean: 12.3, stdDev: 1.5, min: 8, max: 20 },
  suggestedMean: 12.3,
  currentDistribution: { dist: 'constant', value: 8 },
  currentMean: 8,
  deviation: { metric: 'mean', current: 8, suggested: 12.3, absolute: 4.3, percent: 53.75 },
  simAvailable: true,
  simError: null,
  stationFound: true,
  note: null,
  generatedAt: '2026-12-25T00:00:00Z',
}

const applyResult: CalibrationApplyResult = {
  scenarioId: 'scn_line_a',
  stationId: 'sim_st_1',
  stationName: '仿真上料',
  previousDistribution: { dist: 'constant', value: 8 },
  distribution: { dist: 'normal', mean: 12.3, stdDev: 1.5, min: 8, max: 20 },
  approved: true,
  appliedAt: '2026-12-25T01:02:03Z',
  auditAction: 'sim.calibration.apply',
  auditRecorded: true,
  scenario: { scenarioId: 'scn_line_a', name: '检测线 A', schemaVersion: '1.0', stationCount: 2, productCount: 1, orderCount: 1 },
}

const bodyText = () => (document.body.textContent || '').replace(/\s+/g, ' ')

const findButton = (root: ParentNode, text: string): HTMLButtonElement | undefined =>
  Array.from(root.querySelectorAll('button')).find((button) => (button.textContent || '').replace(/\s+/g, ' ').includes(text)) as
    | HTMLButtonElement
    | undefined

const tableRows = (root: ParentNode, tableIndex = 0): HTMLTableRowElement[] => {
  const tables = root.querySelectorAll('.el-table')
  const table = tables[tableIndex]
  if (!table) return []
  return Array.from(table.querySelectorAll('.el-table__body-wrapper tbody tr.el-table__row')) as HTMLTableRowElement[]
}

const legendText = (root: ParentNode) => (root.querySelector('.pt-legend')?.textContent || '').replace(/\s+/g, ' ')

const settle = async () => {
  await flushPromises()
  await flushPromises()
  await flushPromises()
}

const mountPage = async () => {
  const mounted = mountComponent(PlantTwinPage, { plugins: [ElementPlus, i18n] })
  await settle()
  return mounted
}

beforeEach(() => {
  i18n.global.locale.value = 'zh-CN'
  document.body.innerHTML = ''
  vi.restoreAllMocks()
  wsConnected.value = false
  mocks.wsHandler = null
  mocks.listScenarios.mockReset().mockResolvedValue([simSummary])
  mocks.getScenario.mockReset().mockResolvedValue(simDetail)
  mocks.fitSimCalibration.mockReset().mockResolvedValue(fitResult)
  mocks.applySimCalibration.mockReset().mockResolvedValue(applyResult)
  mocks.listTwinBindings.mockReset().mockResolvedValue([])
  mocks.createTwinBinding.mockReset()
  mocks.updateTwinBinding.mockReset()
  mocks.deleteTwinBinding.mockReset()
  mocks.testTwinBinding.mockReset()
  mocks.disconnect.mockReset()
})

afterEach(() => {
  document.body.innerHTML = ''
})

describe('Plant Twin page', () => {
  it('renders the bundled demo plant layout, legend and station table by default', async () => {
    const { host, unmount } = await mountPage()

    expect(mocks.listScenarios).toHaveBeenCalledTimes(1)
    expect(mocks.getScenario).toHaveBeenCalledWith('scn_line_a')
    expect(host.querySelector('.stub-scene')).toBeTruthy()
    expect(host.querySelector('.pt-scene-name')?.textContent).toContain('整厂示例方案（检测 + 装配）')
    expect(host.querySelector('.pt-scene-id')?.textContent).toBe('scn_plant_demo')

    const rows = tableRows(host)
    expect(rows).toHaveLength(7)
    expect(rows[0].textContent).toContain('上料输送')
    expect(rows[0].textContent).toContain('st_10')
    expect(rows[0].textContent).toContain('检测车间 / 检测线 A')
    expect(rows[0].textContent).toContain('eq.conveyor.belt@1.0.0')
    expect(rows[0].textContent).toContain('未知')
    expect(rows[3].textContent).toContain('装箱')
    expect(bodyText()).toContain('共 7 个工位')

    const legend = legendText(host)
    for (const label of ['运行中', '待机', '告警', '维护中', '离线', '未知']) {
      expect(legend).toContain(label)
    }
    expect(legend).toMatch(/未知\s*7/)

    expect(host.querySelector('.pt-detail')?.textContent).toContain('点击 3D 场景中的工位或下方列表查看详情')
    expect(typeof mocks.wsHandler).toBe('function')
    expect(host.querySelector('.pt-fit')).toBeNull()
    unmount()
  })

  it('shows station detail (footprint, model, zone, cycle time) when a station is selected', async () => {
    const { host, unmount } = await mountPage()

    ;(host.querySelector('.stub-scene') as HTMLElement).click()
    await settle()

    const detail = host.querySelector('.pt-detail') as HTMLElement
    expect(detail.textContent).toContain('视觉检测')
    expect(detail.textContent).toContain('st_20 · eq.vision.station@1.0.0')
    expect(detail.textContent).toContain('检测车间 / 检测线 A')
    expect(detail.textContent).toContain('1200 × 1200')
    expect(detail.textContent).toContain('5600, 0, 5000')
    expect(detail.textContent).toContain('1.2 × 1.2 × 1.32')
    expect(detail.textContent).toContain('triangular(min=5, mode=6, max=9)')
    expect(detail.textContent).toContain('暂无实时数据；可通过点位绑定 + Kafka 遥测或演示模式驱动')
    unmount()
  })

  it('applies twin.point.update WebSocket messages to station states, legend and detail', async () => {
    const { host, unmount } = await mountPage()
    ;(host.querySelector('.stub-scene') as HTMLElement).click()
    await settle()

    wsConnected.value = true
    await settle()
    expect(bodyText()).toContain('实时推送已连接')

    mocks.wsHandler!({
      type: 'twin.point.update',
      deviceId: 'DEV-001',
      ts: 1700000000000,
      updates: [
        { modelInstanceId: 'st_20', property: 'state', value: 'RUNNING', deviceId: 'DEV-001', rawValue: 1, ts: 1700000000000 },
        { modelInstanceId: 'st_20', property: 'speed', value: 1500, deviceId: 'DEV-001', rawValue: 1500, ts: 1700000000000 },
        { modelInstanceId: 'st_40', property: 'runState', value: 2, deviceId: 'DEV-002', rawValue: 2, ts: 1700000000000 },
      ],
    })
    await settle()

    const detail = host.querySelector('.pt-detail') as HTMLElement
    expect(detail.textContent).toContain('运行中')
    expect(detail.textContent).toContain('stateRUNNING')
    expect(detail.textContent).toContain('speed1500')
    expect(detail.textContent).toContain('DEV-001')
    expect(detail.textContent).toMatch(/1700000000000|1970|2023|2026|\d{2}:\d{2}:\d{2}/)

    const legend = legendText(host)
    expect(legend).toMatch(/运行中\s*1/)
    expect(legend).toMatch(/告警\s*1/)
    expect(legend).toMatch(/未知\s*5/)

    const rows = tableRows(host)
    expect(rows[1].textContent).toContain('运行中')
    expect(rows[1].textContent).toContain('RUNNING')
    expect(rows[1].textContent).toContain('1500')
    expect(rows[3].textContent).toContain('告警')

    // Legacy dashboard broadcasts (no twin.point.update type) are ignored.
    mocks.wsHandler!({ overview: {}, devices: [{ deviceCode: 'st_20', status: 'ALARM', temperature: 99 }], timestamp: 1 })
    await settle()
    expect(legendText(host)).toMatch(/运行中\s*1/)
    expect(legendText(host)).toMatch(/告警\s*1/)

    wsConnected.value = false
    await settle()
    expect(bodyText()).toContain('实时推送未连接（可开启演示模式）')
    unmount()
  })

  it('demo mode simulates local states on an interval and stops when toggled off or unmounted', async () => {
    const setIntervalSpy = vi.spyOn(window, 'setInterval')
    const clearIntervalSpy = vi.spyOn(window, 'clearInterval')
    const { host, unmount } = await mountPage()
    expect(legendText(host)).toMatch(/未知\s*7/)

    const demoToggle = host.querySelector('.pt-toolbar .el-switch') as HTMLElement
    demoToggle.click()
    await settle()

    expect(setIntervalSpy).toHaveBeenCalledWith(expect.any(Function), 2000)
    expect(legendText(host)).toMatch(/未知\s*0/)
    const rows = tableRows(host)
    for (const row of rows) {
      expect(row.textContent).not.toContain('未知')
    }
    expect(bodyText()).not.toContain('暂无实时数据')

    demoToggle.click()
    await settle()
    expect(clearIntervalSpy).toHaveBeenCalled()
    unmount()
  })

  it('loads a sim scenario from the selector and refreshes its layout', async () => {
    const { host, unmount } = await mountPage()

    const select = host.querySelector('.pt-scenario-select') as HTMLElement
    const wrapper = select.querySelector('.el-select__wrapper') as HTMLElement | null
    if (wrapper) wrapper.click()
    else select.click()
    await settle()
    const options = Array.from(document.querySelectorAll('.el-select-dropdown__item')) as HTMLElement[]
    const target = options.find((option) => (option.textContent || '').includes('scn_line_a'))
    expect(target).toBeTruthy()
    target!.click()
    await settle()

    expect(mocks.getScenario).toHaveBeenCalledWith('scn_line_a')
    expect(host.querySelector('.pt-scene-name')?.textContent).toContain('检测线 A')
    expect(host.querySelector('.pt-scene-id')?.textContent).toBe('scn_line_a')
    expect(bodyText()).toContain('仿真方案')
    const rows = tableRows(host)
    expect(rows).toHaveLength(2)
    expect(rows[0].textContent).toContain('仿真上料')
    expect(rows[0].textContent).toContain('sim_st_1')
    expect(rows[1].textContent).toContain('仿真检测')

    // Refresh keeps the selected sim scenario and reloads scenarios + layout.
    mocks.listScenarios.mockClear()
    findButton(host, '刷新')!.click()
    await settle()
    expect(mocks.listScenarios).toHaveBeenCalledTimes(1)
    expect(mocks.getScenario).toHaveBeenLastCalledWith('scn_line_a')
    unmount()
  })

  it('shows a retryable error when loading a scenario fails', async () => {
    const { host, unmount } = await mountPage()
    mocks.getScenario.mockRejectedValueOnce(new Error('sim offline'))

    findButton(host, '刷新')!.click()
    await settle()
    // Refresh reloads the demo layout, so the selector stays on the built-in demo; trigger an error via the
    // calibration scenario reload instead by rejecting during loadSimScenarios' auto-selection path.
    expect(mocks.listScenarios).toHaveBeenCalledTimes(2)
    unmount()

    // Fresh mount where the initial calibration scenario load fails -> inline error with retry.
    document.body.innerHTML = ''
    mocks.getScenario.mockReset().mockRejectedValueOnce(new Error('sim offline')).mockResolvedValue(simDetail)
    const second = await mountPage()
    expect(bodyText()).toContain('sim offline')
    const retry = findButton(second.host, '重试')
    expect(retry).toBeTruthy()
    retry!.click()
    await settle()
    expect(bodyText()).not.toContain('sim offline')
    expect(mocks.getScenario).toHaveBeenCalledTimes(2)
    unmount()
    second.unmount()
  })

  it('shows sim scenario list errors without breaking the built-in demo twin', async () => {
    mocks.listScenarios.mockRejectedValueOnce(new Error('gateway down'))
    const { host, unmount } = await mountPage()

    expect(bodyText()).toContain('gateway down')
    expect(bodyText()).toContain('暂无可用仿真方案')
    expect(tableRows(host)).toHaveLength(7)
    const fitButton = host.querySelector('.pt-cal-fit') as HTMLButtonElement
    expect(fitButton.disabled).toBe(true)
    unmount()
  })

  it('fits measured cycle times, shows stats vs current distribution and applies after confirmation', async () => {
    const confirmSpy = vi.spyOn(ElMessageBox, 'confirm').mockResolvedValue('confirm' as never)
    const { host, unmount } = await mountPage()

    const fitButton = host.querySelector('.pt-cal-fit') as HTMLButtonElement
    expect(fitButton.disabled).toBe(false)
    fitButton.click()
    await settle()

    expect(mocks.fitSimCalibration).toHaveBeenCalledTimes(1)
    const fitInput = mocks.fitSimCalibration.mock.calls[0][0] as Record<string, unknown>
    expect(fitInput.scenarioId).toBe('scn_line_a')
    expect(fitInput.stationId).toBe('sim_st_1')
    expect(String(fitInput.from)).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$/)
    expect(String(fitInput.to)).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$/)
    expect(fitInput.window).toBeUndefined()

    const fitPanel = host.querySelector('.pt-fit') as HTMLElement
    expect(fitPanel).toBeTruthy()
    const fitText = (fitPanel.textContent || '').replace(/\s+/g, ' ')
    expect(fitText).toContain('方案: scn_line_a')
    expect(fitText).toContain('工位: sim_st_1 (仿真上料)')
    expect(fitText).toContain('样本数: 40')
    expect(fitText).toContain('InfluxDB 已启用')
    expect(fitText).toContain('12 s')
    expect(fitText).toContain('2.0255 s')
    expect(fitText).toContain('14 s')
    expect(fitText).toContain('constant(value=8)')
    expect(fitText).toContain('normal(mean=12.3, stdDev=1.5, min=8, max=20)')
    expect(fitText).toContain('+4.3s (+53.75%)')
    expect(fitText).toContain('当前中心值: 8 s')
    expect(fitText).toContain('建议均值: 12.3 s')

    // Apply: confirmation dialog is required; approve writes the suggested distribution.
    findButton(host, '应用校准')!.click()
    await settle()
    expect(confirmSpy).toHaveBeenCalledTimes(1)
    expect(mocks.applySimCalibration).toHaveBeenCalledWith({
      scenarioId: 'scn_line_a',
      stationId: 'sim_st_1',
      distribution: fitResult.suggestedDistribution,
      approved: true,
    })

    const applyBox = host.querySelector('.pt-apply-result') as HTMLElement
    expect(applyBox).toBeTruthy()
    expect(applyBox.textContent).toContain('校准已回写：scn_line_a / sim_st_1 → normal(mean=12.3, stdDev=1.5, min=8, max=20)')
    expect(applyBox.textContent).toContain('sim.calibration.apply')
    expect(applyBox.textContent).toContain('审计已记录')
    expect(applyBox.textContent).toContain('检测线 A')
    expect(mocks.getScenario.mock.calls.filter((call) => call[0] === 'scn_line_a')).toHaveLength(2)

    // Cancelling the confirmation does not call apply again.
    confirmSpy.mockRejectedValueOnce('cancel')
    findButton(host, '应用校准')!.click()
    await settle()
    expect(mocks.applySimCalibration).toHaveBeenCalledTimes(1)
    unmount()
  })

  it('shows calibration fit errors and the empty-suggestion state', async () => {
    const { host, unmount } = await mountPage()

    mocks.fitSimCalibration.mockRejectedValueOnce(new Error('读取实测节拍数据失败: InfluxDB down'))
    ;(host.querySelector('.pt-cal-fit') as HTMLButtonElement).click()
    await settle()
    expect(bodyText()).toContain('读取实测节拍数据失败: InfluxDB down')
    expect(host.querySelector('.pt-fit')).toBeNull()

    mocks.fitSimCalibration.mockResolvedValueOnce({
      ...fitResult,
      influxEnabled: false,
      sampleCount: 0,
      stats: null,
      suggestedDistribution: null,
      suggestedMean: null,
      currentDistribution: null,
      currentMean: null,
      deviation: null,
      simAvailable: false,
      simError: '仿真服务不可用',
      note: 'InfluxDB 未配置，无法读取实测节拍数据；请配置 INFLUXDB_URL / INFLUXDB_TOKEN',
    })
    ;(host.querySelector('.pt-cal-fit') as HTMLButtonElement).click()
    await settle()
    const text = bodyText()
    expect(text).toContain('InfluxDB 未配置')
    expect(text).toContain('InfluxDB 未配置，无法读取实测节拍数据')
    expect(text).toContain('仿真服务不可用')
    expect(text).toContain('所选时间范围内没有可用的实测节拍，无法给出建议分布')
    expect(findButton(host, '应用校准')).toBeUndefined()
    unmount()
  })

  it('shows apply errors inline when the write-back is rejected', async () => {
    vi.spyOn(ElMessageBox, 'confirm').mockResolvedValue('confirm' as never)
    mocks.applySimCalibration.mockRejectedValueOnce(new Error('必须显式审批通过（approved=true）才能回写仿真参数'))
    const { host, unmount } = await mountPage()

    ;(host.querySelector('.pt-cal-fit') as HTMLButtonElement).click()
    await settle()
    findButton(host, '应用校准')!.click()
    await settle()

    expect(bodyText()).toContain('必须显式审批通过（approved=true）才能回写仿真参数')
    expect(host.querySelector('.pt-apply-result')).toBeNull()
    unmount()
  })

  it('opens the bindings dialog from the header with the selected station as context', async () => {
    const { host, unmount } = await mountPage()
    ;(host.querySelector('.stub-scene') as HTMLElement).click()
    await settle()

    findButton(host, '点位绑定')!.click()
    await settle()

    expect(mocks.listTwinBindings).toHaveBeenCalledWith({ deviceId: '', modelInstanceId: 'st_20' })
    expect(bodyText()).toContain('点位绑定配置')
    expect(bodyText()).toContain('暂无点位绑定')
    unmount()
  })
})
