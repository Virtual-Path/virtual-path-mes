// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import ElementPlus, { ElMessageBox } from 'element-plus'
import { createPinia } from 'pinia'
import { i18n } from '@/i18n'
import { mountComponent, flushPromises } from '@/test/mount'
import ExceptionsPage from './index.vue'
import type { ExceptionCase, ExceptionRule } from '@/api/exceptions'

const api = vi.hoisted(() => ({
  listExceptionRules: vi.fn(),
  createExceptionRule: vi.fn(),
  updateExceptionRule: vi.fn(),
  deleteExceptionRule: vi.fn(),
  evaluateException: vi.fn(),
  listExceptionCases: vi.fn(),
  getExceptionCase: vi.fn(),
  resolveExceptionCase: vi.fn(),
  escalateExceptionCase: vi.fn(),
  listDegradedDevices: vi.fn(),
}))

vi.mock('@/api/exceptions', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/exceptions')>()
  return { ...actual, ...api }
})

const makeRule = (overrides: Partial<ExceptionRule> = {}): ExceptionRule => ({
  id: '1',
  name: 'Critical device alarm',
  priority: 100,
  enabled: true,
  conditionJson: '{"alarmLevel":"CRITICAL","source":"device"}',
  level: 'AUTO_RESOLVE',
  actionConfig: '{"notify":true,"markDegraded":false,"createMaintenanceProposal":false}',
  createdAt: '2026-12-20T10:00:00',
  updatedAt: '2026-12-20T10:00:00',
  ...overrides,
})

const makeCase = (status: string, overrides: Partial<ExceptionCase> = {}): ExceptionCase => ({
  id: '55',
  sourceType: 'DEVICE',
  sourceId: 'evt-1',
  deviceId: 'PLC-01',
  title: 'Axis fault',
  detail: 'servo alarm',
  facts: { deviceStatus: 'FAULT' },
  ruleId: '2',
  level: 'DEGRADE',
  action: 'DEGRADE',
  status,
  aiSuggestion: '规则「Device fault degrade」判定为降级运行（DEGRADE）：Axis fault（设备 PLC-01）。已标记降级状态。',
  createdAt: '2026-12-25T10:00:00',
  ...overrides,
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
  const mounted = mountComponent(ExceptionsPage, { plugins: [createPinia(), ElementPlus, i18n] })
  await flushPromises()
  await flushPromises()
  return mounted
}

const openTab = async (label: string) => {
  const tab = Array.from(document.querySelectorAll('.el-tabs__item')).find((el) => (el.textContent || '').includes(label)) as
    | HTMLElement
    | undefined
  await click(tab || null)
}

let casesState: ExceptionCase[]

beforeEach(() => {
  i18n.global.locale.value = 'zh-CN'
  document.body.innerHTML = ''
  vi.clearAllMocks()
  casesState = [makeCase('DEGRADED')]
  api.listExceptionCases.mockImplementation(async () => casesState)
  api.getExceptionCase.mockImplementation(async (id: string) => casesState.find((c) => c.id === id) || casesState[0])
  api.listDegradedDevices.mockResolvedValue([{ deviceId: 'PLC-01', caseId: '55', title: 'Axis fault', degradedAt: '2026-12-25T10:00:01' }])
  api.listExceptionRules.mockResolvedValue([
    makeRule(),
    makeRule({ id: '2', name: 'Delay manual', priority: 40, level: 'MANUAL', conditionJson: '{"delayMinutesGt":30}', actionConfig: '{"notify":true}' }),
  ])
  api.createExceptionRule.mockResolvedValue(makeRule({ id: '9', name: 'New rule', level: 'MANUAL' }))
  api.updateExceptionRule.mockResolvedValue(makeRule({ name: 'Updated rule' }))
  api.deleteExceptionRule.mockResolvedValue(undefined)
  api.resolveExceptionCase.mockImplementation(async (id: string, payload: { handledBy?: string }) => {
    const updated = makeCase('RESOLVED', { id, handledBy: payload?.handledBy, handledAt: '2026-12-25T10:05:00' })
    casesState = [updated]
    return updated
  })
  api.escalateExceptionCase.mockImplementation(async (id: string, payload: { handledBy?: string }) => {
    const updated = makeCase('ESCALATED', { id, handledBy: payload?.handledBy, handledAt: '2026-12-25T10:04:00' })
    casesState = [updated]
    return updated
  })
  api.evaluateException.mockResolvedValue(makeCase('DEGRADED', { id: '77', title: 'Axis fault', sourceType: 'ALARM', sourceId: undefined }))
  vi.spyOn(ElMessageBox, 'confirm').mockResolvedValue('confirm' as never)
})

afterEach(() => {
  document.body.innerHTML = ''
  vi.restoreAllMocks()
})

describe('Exception Grading page', () => {
  it('loads cases and degraded devices on mount', async () => {
    const { host, unmount } = await mountPage()
    await flushPromises()

    expect(api.listExceptionCases).toHaveBeenCalledWith({ status: undefined, level: undefined })
    expect(api.listDegradedDevices).toHaveBeenCalledTimes(1)
    const rows = tableRows(document, 0)
    expect(rows).toHaveLength(1)
    expect(rows[0].textContent).toContain('Axis fault')
    expect(rows[0].textContent).toContain('PLC-01')
    expect(rows[0].textContent).toContain('降级运行')
    expect(rows[0].textContent).toContain('已降级')
    expect(q('degraded-list')!.textContent).toContain('PLC-01')
    expect(host.textContent).toContain('异常分级')
    unmount()
  })

  it('opens the detail drawer with AI suggestion and facts and resolves a degraded case', async () => {
    const { unmount } = await mountPage()

    await click(tableRows(document, 0)[0].querySelector('[data-testid="open-case-detail"]'))
    expect(api.getExceptionCase).toHaveBeenCalledWith('55')
    const detail = () => q('case-detail')!
    expect(detail().textContent).toContain('Axis fault')
    expect(q('case-ai-suggestion')!.textContent).toContain('判定为降级运行')
    expect(q('case-facts')!.textContent).toContain('"deviceStatus": "FAULT"')
    expect(q<HTMLButtonElement>('btn-escalate')!.disabled).toBe(true)
    expect(q<HTMLButtonElement>('btn-resolve')!.disabled).toBe(false)

    await click(q('btn-resolve'))
    expect(ElMessageBox.confirm).toHaveBeenCalled()
    expect(api.resolveExceptionCase).toHaveBeenCalledWith('55', { handledBy: 'operator' })
    expect(detail().textContent).toContain('已解决')
    expect(q<HTMLButtonElement>('btn-resolve')!.disabled).toBe(true)
    expect(q<HTMLButtonElement>('btn-escalate')!.disabled).toBe(true)
    expect(api.listDegradedDevices.mock.calls.length).toBeGreaterThanOrEqual(2)
    unmount()
  })

  it('escalates an OPEN case and then allows resolving it', async () => {
    casesState = [makeCase('OPEN')]
    api.getExceptionCase.mockResolvedValue(makeCase('OPEN'))
    const { unmount } = await mountPage()

    await click(tableRows(document, 0)[0].querySelector('[data-testid="open-case-detail"]'))
    expect(q<HTMLButtonElement>('btn-escalate')!.disabled).toBe(false)
    expect(q<HTMLButtonElement>('btn-resolve')!.disabled).toBe(false)

    await click(q('btn-escalate'))
    expect(api.escalateExceptionCase).toHaveBeenCalledWith('55', { handledBy: 'operator' })
    expect(q('case-detail')!.textContent).toContain('已升级')
    expect(q<HTMLButtonElement>('btn-escalate')!.disabled).toBe(true)
    expect(q<HTMLButtonElement>('btn-resolve')!.disabled).toBe(false)

    await click(q('btn-resolve'))
    expect(api.resolveExceptionCase).toHaveBeenCalledWith('55', { handledBy: 'operator' })
    expect(q('case-detail')!.textContent).toContain('已解决')
    unmount()
  })

  it('shows an error when a case action fails and keeps the drawer state', async () => {
    api.resolveExceptionCase.mockRejectedValueOnce({ response: { data: { message: 'Cannot resolve exception case in status AUTO_RESOLVED' } } })
    const { unmount } = await mountPage()
    await click(tableRows(document, 0)[0].querySelector('[data-testid="open-case-detail"]'))
    await click(q('btn-resolve'))
    expect(q('case-action-error')!.textContent).toContain('Cannot resolve exception case in status AUTO_RESOLVED')
    expect(q('case-detail')!.textContent).toContain('已降级')
    unmount()
  })

  it('lists rules, validates the rule form, creates, edits and deletes a rule', async () => {
    const { unmount } = await mountPage()
    await openTab('异常规则')

    expect(api.listExceptionRules).toHaveBeenCalledTimes(1)
    let rows = tableRows(document, 1)
    expect(rows).toHaveLength(2)
    expect(rows[0].textContent).toContain('Critical device alarm')
    expect(rows[0].textContent).toContain('100')
    expect(rows[0].textContent).toContain('自动处置')
    expect(rows[0].textContent).toContain('"alarmLevel":"CRITICAL"')

    // add: empty name -> validation error
    await click(q('rule-add'))
    await click(q('rule-save'))
    expect(q('rule-form-error')!.textContent).toContain('请输入规则名称')
    expect(api.createExceptionRule).not.toHaveBeenCalled()

    // invalid condition JSON -> validation error
    await setInput('rule-name-input', 'New rule')
    await setInput('rule-condition-input', '{bad')
    await click(q('rule-save'))
    expect(q('rule-form-error')!.textContent).toContain('JSON 格式不合法')
    expect(api.createExceptionRule).not.toHaveBeenCalled()

    // valid save
    await setInput('rule-condition-input', '{"delayMinutesGt":30}')
    await click(q('rule-save'))
    expect(api.createExceptionRule).toHaveBeenCalledWith({
      name: 'New rule',
      priority: 100,
      enabled: true,
      conditionJson: '{"delayMinutesGt":30}',
      level: 'MANUAL',
      actionConfig: '{"notify":true,"markDegraded":false,"createMaintenanceProposal":false}',
    })
    expect(api.listExceptionRules).toHaveBeenCalledTimes(2)

    // edit first rule
    rows = tableRows(document, 1)
    await click(rows[0].querySelector('[data-testid="rule-edit"]'))
    await setInput('rule-name-input', 'Updated rule')
    await click(q('rule-save'))
    expect(api.updateExceptionRule).toHaveBeenCalledWith('1', {
      name: 'Updated rule',
      priority: 100,
      enabled: true,
      conditionJson: '{"alarmLevel":"CRITICAL","source":"device"}',
      level: 'AUTO_RESOLVE',
      actionConfig: '{"notify":true,"markDegraded":false,"createMaintenanceProposal":false}',
    })

    // delete second rule (confirmed)
    rows = tableRows(document, 1)
    await click(rows[1].querySelector('[data-testid="rule-delete"]'))
    expect(ElMessageBox.confirm).toHaveBeenCalled()
    expect(api.deleteExceptionRule).toHaveBeenCalledWith('2')

    // cancel delete
    vi.spyOn(ElMessageBox, 'confirm').mockRejectedValueOnce('cancel')
    rows = tableRows(document, 1)
    await click(rows[0].querySelector('[data-testid="rule-delete"]'))
    expect(api.deleteExceptionRule).toHaveBeenCalledTimes(1)
    unmount()
  })

  it('validates and submits an exception evaluation, then opens the created case', async () => {
    const { unmount } = await mountPage()

    await click(q('open-evaluate'))
    await click(q('evaluate-submit'))
    expect(q('evaluate-error')!.textContent).toContain('请输入异常标题')
    expect(api.evaluateException).not.toHaveBeenCalled()

    await setInput('evaluate-title-input', 'Axis fault')
    await setInput('evaluate-facts-input', '{"deviceStatus":"FAULT"}')
    await click(q('evaluate-submit'))

    expect(api.evaluateException).toHaveBeenCalledWith({
      sourceType: 'ALARM',
      sourceId: undefined,
      deviceId: undefined,
      title: 'Axis fault',
      detail: undefined,
      facts: { deviceStatus: 'FAULT' },
    })
    expect(api.listExceptionCases.mock.calls.length).toBeGreaterThanOrEqual(2)
    expect(api.listDegradedDevices.mock.calls.length).toBeGreaterThanOrEqual(2)
    expect(q('case-detail')).toBeTruthy()
    expect(q('case-detail')!.textContent).toContain('Axis fault')
    expect(q('case-ai-suggestion')!.textContent).toContain('判定为降级运行')
    unmount()
  })

  it('shows an evaluation error from the backend in the dialog', async () => {
    api.evaluateException.mockRejectedValueOnce({ response: { data: { message: 'title is required' } } })
    const { unmount } = await mountPage()
    await click(q('open-evaluate'))
    await setInput('evaluate-title-input', 'Broken payload')
    await setInput('evaluate-facts-input', '{"a":1}')
    await click(q('evaluate-submit'))
    expect(q('evaluate-error')!.textContent).toContain('title is required')
    expect(q('case-detail')).toBeNull()
    unmount()
  })
})
