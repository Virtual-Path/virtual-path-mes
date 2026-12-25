// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import ElementPlus, { ElMessageBox } from 'element-plus'
import { createPinia } from 'pinia'
import { i18n } from '@/i18n'
import { mountComponent, flushPromises } from '@/test/mount'
import DispatchPage from './index.vue'
import type { DispatchBatch, DispatchCommand, DispatchWhitelist } from '@/api/dispatch'

const api = vi.hoisted(() => ({
  listDispatchBatches: vi.fn(),
  getDispatchBatch: vi.fn(),
  createDispatchBatch: vi.fn(),
  dryRunDispatchBatch: vi.fn(),
  approveDispatchBatch: vi.fn(),
  dispatchDispatchBatch: vi.fn(),
  rollbackDispatchBatch: vi.fn(),
  listWhitelist: vi.fn(),
  createWhitelist: vi.fn(),
  updateWhitelist: vi.fn(),
  setWhitelistEnabled: vi.fn(),
  deleteWhitelist: vi.fn(),
}))
const scenarioApi = vi.hoisted(() => ({
  listScenarios: vi.fn(),
  getScenario: vi.fn(),
}))

vi.mock('@/api/dispatch', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/dispatch')>()
  return { ...actual, ...api }
})
vi.mock('@/api/scenario', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/scenario')>()
  return { ...actual, ...scenarioApi }
})

const makeCommand = (status: string, overrides: Partial<DispatchCommand> = {}): DispatchCommand => ({
  id: '1',
  batchId: '101',
  deviceId: 'line-mes-01',
  address: 'holding:40001',
  dataType: 'UInt16',
  valueText: '50',
  status,
  readbackValue: status === 'ACKED' || status === 'ROLLED_BACK' ? '50' : undefined,
  ...overrides,
})

const makeBatch = (status: string, overrides: Partial<DispatchBatch> = {}): DispatchBatch => ({
  id: '101',
  scenarioId: 'line-mes-01',
  version: 1,
  status,
  createdBy: 'system',
  createdAt: '2026-12-25T10:00:00',
  commands: [makeCommand('PENDING'), makeCommand('PENDING', { id: '2', address: 'holding:40011', valueText: '300' })],
  events: [{ type: 'CREATED', actor: 'system', at: '2026-12-25T10:00:00', detail: { commands: 2 } }],
  ...overrides,
})

const whitelistEntries = (): DispatchWhitelist[] => [
  { id: '1', deviceId: 'line-mes-01', addressPattern: 'holding:*', dataType: '*', enabled: true, remark: 'demo' },
  { id: '2', deviceId: 'PLC-01', addressPattern: 'holding:400*', dataType: 'UInt16', enabled: true, remark: 'prefix' },
]

const VALID_SCENARIO = JSON.stringify({
  schemaId: 'x',
  scenarioId: 'line-mes-01',
  zones: [{ id: 'z1', lines: [{ id: 'l1', stations: [{ id: 'st_10', process: { cycleTime: { dist: 'constant', value: 5 } } }] }] }],
})

const q = <T extends Element = HTMLElement>(testid: string) => document.querySelector(`[data-testid="${testid}"]`) as T | null

const setInput = async (testid: string, value: string) => {
  const root = q(testid)
  const input = (root?.matches('input, textarea') ? root : root?.querySelector('input, textarea')) as
    | HTMLInputElement
    | HTMLTextAreaElement
    | null
  if (!input) throw new Error(`input not found: ${testid}`)
  input.value = value
  input.dispatchEvent(new Event('input', { bubbles: true }))
  await flushPromises()
}

const click = async (el: Element | null) => {
  if (!el) throw new Error('element not found')
  ;(el as HTMLElement).click()
  await flushPromises()
  await flushPromises()
}

const tableRows = (root: ParentNode, index = 0): HTMLTableRowElement[] => {
  const table = root.querySelectorAll('.el-table')[index]
  if (!table) return []
  return Array.from(table.querySelectorAll('.el-table__body-wrapper tbody tr.el-table__row')) as HTMLTableRowElement[]
}

const mountPage = async () => {
  const mounted = mountComponent(DispatchPage, { plugins: [createPinia(), ElementPlus, i18n] })
  await flushPromises()
  await flushPromises()
  return mounted
}

let currentBatch: DispatchBatch

beforeEach(() => {
  i18n.global.locale.value = 'zh-CN'
  document.body.innerHTML = ''
  vi.clearAllMocks()
  currentBatch = makeBatch('DRAFT')
  api.listDispatchBatches.mockImplementation(async () => [currentBatch])
  api.getDispatchBatch.mockImplementation(async () => currentBatch)
  api.createDispatchBatch.mockResolvedValue(makeBatch('DRAFT'))
  api.dryRunDispatchBatch.mockImplementation(async () => {
    currentBatch = makeBatch('DRY_RUN', {
      events: [...currentBatch.events, { type: 'DRY_RUN', actor: 'system', at: '2026-12-25T10:01:00' }],
    })
    return currentBatch
  })
  api.approveDispatchBatch.mockImplementation(async (_id: string, approvedBy: string) => {
    currentBatch = makeBatch('APPROVED', {
      approvedBy,
      events: [...currentBatch.events, { type: 'APPROVE', actor: approvedBy, at: '2026-12-25T10:02:00' }],
    })
    return currentBatch
  })
  api.dispatchDispatchBatch.mockImplementation(async () => {
    currentBatch = {
      ...currentBatch,
      status: 'COMPLETED',
      commands: [
        makeCommand('ACKED', { readbackValue: '50' }),
        makeCommand('ACKED', { id: '2', address: 'holding:40011', valueText: '300', readbackValue: '300' }),
      ],
      events: [...currentBatch.events, { type: 'DISPATCH_COMPLETED', actor: 'system', at: '2026-12-25T10:03:00' }],
    }
    return currentBatch
  })
  api.rollbackDispatchBatch.mockImplementation(async () => {
    currentBatch = {
      ...currentBatch,
      status: 'ROLLED_BACK',
      commands: [
        makeCommand('ROLLED_BACK', { readbackValue: '0' }),
        makeCommand('ROLLED_BACK', { id: '2', address: 'holding:40011', valueText: '300', readbackValue: '0' }),
      ],
      events: [...currentBatch.events, { type: 'ROLLBACK', actor: 'system', at: '2026-12-25T10:04:00' }],
    }
    return currentBatch
  })
  api.listWhitelist.mockResolvedValue(whitelistEntries())
  api.createWhitelist.mockResolvedValue({ id: '9', deviceId: 'line-mes-01', addressPattern: 'coil:*', dataType: '*', enabled: true })
  api.updateWhitelist.mockResolvedValue({ id: '1', deviceId: 'line-mes-01', addressPattern: 'holding:*', dataType: '*', enabled: true, remark: 'edited' })
  api.setWhitelistEnabled.mockImplementation(async (id: string, enabled: boolean) => ({
    ...whitelistEntries().find((item) => item.id === id)!,
    enabled,
  }))
  api.deleteWhitelist.mockResolvedValue(undefined)
  scenarioApi.listScenarios.mockResolvedValue([{ scenarioId: 'line-mes-01', name: 'Demo line', stationCount: 1, productCount: 1, orderCount: 1 }])
  scenarioApi.getScenario.mockResolvedValue({ scenarioId: 'line-mes-01', name: 'Demo line', stationCount: 1, productCount: 1, orderCount: 1, definition: { scenarioId: 'line-mes-01', zones: [] } })
  vi.spyOn(ElMessageBox, 'confirm').mockResolvedValue('confirm' as never)
})

afterEach(() => {
  document.body.innerHTML = ''
  vi.restoreAllMocks()
})

describe('Dispatch Center page', () => {
  it('loads batches on mount and renders status, scenario and command count', async () => {
    const { host, unmount } = await mountPage()
    await flushPromises()

    expect(api.listDispatchBatches).toHaveBeenCalledTimes(1)
    const rows = tableRows(document, 0)
    expect(rows).toHaveLength(1)
    expect(rows[0].textContent).toContain('101')
    expect(rows[0].textContent).toContain('line-mes-01')
    expect(rows[0].textContent).toContain('草稿')
    expect(host.textContent).toContain('下发中心')
    unmount()
  })

  it('creates a batch from pasted Scenario JSON and opens the detail drawer', async () => {
    const { unmount } = await mountPage()

    await click(q('open-create-batch'))
    expect(scenarioApi.listScenarios).toHaveBeenCalled()
    await setInput('scenario-json-input', VALID_SCENARIO)
    await setInput('batch-note-input', 'demo batch')
    await click(q('submit-create-batch'))

    expect(api.createDispatchBatch).toHaveBeenCalledWith({
      scenarioId: 'line-mes-01',
      scenario: JSON.parse(VALID_SCENARIO),
      snapshotId: undefined,
      note: 'demo batch',
    })
    expect(api.listDispatchBatches).toHaveBeenCalledTimes(2)
    expect(q('batch-detail')).toBeTruthy()
    expect(q('batch-detail')!.textContent).toContain('holding:40001')
    expect(q('batch-detail')!.textContent).toContain('CREATED')
    unmount()
  })

  it('shows client-side JSON errors and backend whitelist violations in the create dialog', async () => {
    const { unmount } = await mountPage()
    await click(q('open-create-batch'))

    await click(q('submit-create-batch'))
    expect(q('create-batch-error')!.textContent).toContain('请输入 Scenario JSON')
    expect(api.createDispatchBatch).not.toHaveBeenCalled()

    await setInput('scenario-json-input', '{not json')
    await click(q('submit-create-batch'))
    expect(q('create-batch-error')!.textContent).toContain('JSON 格式错误')

    await setInput('scenario-json-input', VALID_SCENARIO)
    api.createDispatchBatch.mockRejectedValueOnce({
      response: { data: { message: 'Whitelist violation: ROGUE-01 holding:40001 (UInt16)' } },
    })
    await click(q('submit-create-batch'))
    expect(q('create-batch-error')!.textContent).toContain('Whitelist violation: ROGUE-01 holding:40001 (UInt16)')
    expect(q('batch-detail')).toBeNull()
    unmount()
  })

  it('runs dry-run, approve, dispatch and rollback from the detail drawer', async () => {
    const { unmount } = await mountPage()

    await click(tableRows(document, 0)[0].querySelector('[data-testid="open-batch-detail"]'))
    expect(api.getDispatchBatch).toHaveBeenCalledWith('101')
    const detail = () => q('batch-detail')!
    expect(detail().textContent).toContain('holding:40001')
    expect(detail().textContent).toContain('50')
    expect(q<HTMLButtonElement>('btn-dispatch')!.disabled).toBe(true)
    expect(q<HTMLButtonElement>('btn-rollback')!.disabled).toBe(true)

    // dry-run
    await click(q('btn-dry-run'))
    expect(api.dryRunDispatchBatch).toHaveBeenCalledWith('101')
    expect(detail().textContent).toContain('已干跑')
    expect(detail().textContent).toContain('DRY_RUN')
    expect(q<HTMLButtonElement>('btn-approve')!.disabled).toBe(false)

    // approve via dialog
    await click(q('btn-approve'))
    await setInput('approver-input', 'alice')
    await click(q('confirm-approve'))
    expect(api.approveDispatchBatch).toHaveBeenCalledWith('101', 'alice')
    expect(detail().textContent).toContain('已审批')
    expect(detail().textContent).toContain('alice')
    expect(q<HTMLButtonElement>('btn-approve')!.disabled).toBe(true)
    expect(q<HTMLButtonElement>('btn-dispatch')!.disabled).toBe(false)

    // dispatch (confirmed)
    await click(q('btn-dispatch'))
    expect(ElMessageBox.confirm).toHaveBeenCalled()
    expect(api.dispatchDispatchBatch).toHaveBeenCalledWith('101')
    expect(detail().textContent).toContain('已完成')
    expect(detail().textContent).toContain('已确认')
    expect(detail().textContent).toContain('DISPATCH_COMPLETED')
    expect(q<HTMLButtonElement>('btn-rollback')!.disabled).toBe(false)

    // rollback (confirmed)
    await click(q('btn-rollback'))
    expect(api.rollbackDispatchBatch).toHaveBeenCalledWith('101')
    expect(detail().textContent).toContain('已回滚')
    expect(detail().textContent).toContain('ROLLBACK')
    expect(q<HTMLButtonElement>('btn-rollback')!.disabled).toBe(true)
    expect(q<HTMLButtonElement>('btn-dispatch')!.disabled).toBe(true)
    unmount()
  })

  it('does not dispatch when the confirmation is cancelled', async () => {
    currentBatch = makeBatch('APPROVED', { approvedBy: 'bob' })
    const { unmount } = await mountPage()
    await click(tableRows(document, 0)[0].querySelector('[data-testid="open-batch-detail"]'))

    vi.spyOn(ElMessageBox, 'confirm').mockRejectedValueOnce('cancel')
    await click(q('btn-dispatch'))
    expect(ElMessageBox.confirm).toHaveBeenCalled()
    expect(api.dispatchDispatchBatch).not.toHaveBeenCalled()
    expect(q('batch-detail')!.textContent).toContain('已审批')
    unmount()
  })

  it('surfaces backend action errors in the drawer without changing the batch status', async () => {
    currentBatch = makeBatch('FAILED', {
      commands: [makeCommand('ACKED'), makeCommand('FAILED', { id: '2', address: 'holding:40011', valueText: '300', errorMessage: 'timeout' })],
    })
    api.rollbackDispatchBatch.mockRejectedValueOnce(new Error('Device gateway unreachable'))
    const { unmount } = await mountPage()
    await click(tableRows(document, 0)[0].querySelector('[data-testid="open-batch-detail"]'))

    await click(q('btn-rollback'))
    expect(q('batch-action-error')!.textContent).toContain('Device gateway unreachable')
    expect(q('batch-detail')!.textContent).toContain('失败')
    unmount()
  })

  it('shows an action error when dry-run fails validation', async () => {
    api.dryRunDispatchBatch.mockRejectedValueOnce({ response: { data: { message: 'Whitelist violation: line-mes-01 holding:40001' } } })
    const { unmount } = await mountPage()
    await click(tableRows(document, 0)[0].querySelector('[data-testid="open-batch-detail"]'))
    await click(q('btn-dry-run'))
    expect(q('batch-action-error')!.textContent).toContain('Whitelist violation: line-mes-01 holding:40001')
    expect(q('batch-detail')!.textContent).toContain('草稿')
    unmount()
  })

  it('lists, validates, adds, toggles, edits and deletes whitelist entries', async () => {
    const { unmount } = await mountPage()

    const whitelistTab = Array.from(document.querySelectorAll('.el-tabs__item')).find((el) =>
      (el.textContent || '').includes('写点白名单'),
    ) as HTMLElement | undefined
    await click(whitelistTab || null)
    expect(api.listWhitelist).toHaveBeenCalledTimes(1)
    let rows = tableRows(document, 1)
    expect(rows).toHaveLength(2)
    expect(rows[0].textContent).toContain('line-mes-01')
    expect(rows[0].textContent).toContain('holding:*')

    // add: client validation first
    await click(q('whitelist-add'))
    await click(q('whitelist-save'))
    expect(q('whitelist-form-error')!.textContent).toContain('请输入设备 ID')
    expect(api.createWhitelist).not.toHaveBeenCalled()

    await setInput('whitelist-device-input', 'line-mes-01')
    await setInput('whitelist-pattern-input', 'coil:*')
    await click(q('whitelist-save'))
    expect(api.createWhitelist).toHaveBeenCalledWith({
      deviceId: 'line-mes-01',
      addressPattern: 'coil:*',
      dataType: '*',
      enabled: true,
      remark: undefined,
    })
    expect(api.listWhitelist).toHaveBeenCalledTimes(2)

    // toggle enabled
    rows = tableRows(document, 1)
    const toggle = rows[0].querySelector('[data-testid="whitelist-toggle"]') as HTMLElement
    await click(toggle)
    expect(api.setWhitelistEnabled).toHaveBeenCalledWith('1', false)

    // edit
    rows = tableRows(document, 1)
    await click(rows[0].querySelector('[data-testid="whitelist-edit"]'))
    await setInput('whitelist-pattern-input', 'holding:400*')
    await click(q('whitelist-save'))
    expect(api.updateWhitelist).toHaveBeenCalledWith('1', {
      deviceId: 'line-mes-01',
      addressPattern: 'holding:400*',
      dataType: '*',
      enabled: false, // the row was toggled off above and the list was refreshed with the updated entry
      remark: 'demo',
    })

    // delete (confirmed)
    rows = tableRows(document, 1)
    await click(rows[1].querySelector('[data-testid="whitelist-delete"]'))
    expect(ElMessageBox.confirm).toHaveBeenCalled()
    expect(api.deleteWhitelist).toHaveBeenCalledWith('2')

    // delete cancelled
    vi.spyOn(ElMessageBox, 'confirm').mockRejectedValueOnce('cancel')
    rows = tableRows(document, 1)
    await click(rows[0].querySelector('[data-testid="whitelist-delete"]'))
    expect(api.deleteWhitelist).toHaveBeenCalledTimes(1)
    unmount()
  })

  it('rejects an empty approver before calling the API', async () => {
    const { unmount } = await mountPage()
    await click(tableRows(document, 0)[0].querySelector('[data-testid="open-batch-detail"]'))
    await click(q('btn-approve'))
    await setInput('approver-input', '   ')
    await click(q('confirm-approve'))
    expect(api.approveDispatchBatch).not.toHaveBeenCalled()
    unmount()
  })
})
