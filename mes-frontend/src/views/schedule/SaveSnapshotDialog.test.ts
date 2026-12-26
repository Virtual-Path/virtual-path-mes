// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import ElementPlus from 'element-plus'
import { i18n } from '@/i18n'
import { mountComponent, flushPromises } from '@/test/mount'
import SaveSnapshotDialog from './SaveSnapshotDialog.vue'
import type { ScenarioSummary, SnapshotSummary } from '@/api/scenario'

const listScenarios = vi.fn()
const createSnapshot = vi.fn()

vi.mock('@/api/scenario', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/scenario')>()
  return {
    ...actual,
    listScenarios: (...args: unknown[]) => listScenarios(...args),
    createSnapshot: (...args: unknown[]) => createSnapshot(...args),
  }
})

const lineA: ScenarioSummary = { scenarioId: 'line-a', name: 'Line A', stationCount: 4, productCount: 2, orderCount: 9 }
const lineB: ScenarioSummary = { scenarioId: 'line-b', name: 'Line B', stationCount: 3, productCount: 1, orderCount: 5 }
const createdSnapshot: SnapshotSummary = {
  snapshotId: 'snap-9',
  scenarioId: 'line-a',
  label: '生产调度看板 2026-12-26',
  createdAt: '2026-12-26T08:00:00Z',
}

const bodyText = () => (document.body.textContent || '').replace(/\s+/g, ' ')

const findButton = (root: ParentNode, text: string): HTMLButtonElement | undefined =>
  Array.from(root.querySelectorAll('button')).find((button) => (button.textContent || '').replace(/\s+/g, ' ').includes(text)) as
    | HTMLButtonElement
    | undefined

const mountDialog = (defaultLabel = '生产调度看板 2026-12-26') => {
  const onCreated = vi.fn()
  const mounted = mountComponent(SaveSnapshotDialog, {
    props: { modelValue: true, defaultLabel, onCreated },
    plugins: [ElementPlus, i18n],
  })
  return { ...mounted, onCreated }
}

const labelInput = (host: HTMLElement) => host.querySelector('.snapshot-save-form textarea') as HTMLTextAreaElement

const setLabel = async (host: HTMLElement, value: string) => {
  const input = labelInput(host)
  input.value = value
  input.dispatchEvent(new Event('input', { bubbles: true }))
  await flushPromises()
}

const selectScenario = async (host: HTMLElement, scenarioId: string) => {
  const select = host.querySelector('.snapshot-scenario-select') as HTMLElement
  const wrapper = select.querySelector('.el-select__wrapper') as HTMLElement | null
  if (wrapper) wrapper.click()
  else select.click()
  await flushPromises()
  const options = Array.from(document.querySelectorAll('.el-select-dropdown__item')) as HTMLElement[]
  const target = options.find((option) => (option.textContent || '').includes(scenarioId))
  expect(target, `option ${scenarioId} not found`).toBeTruthy()
  target!.click()
  await flushPromises()
}

const settle = async () => {
  await flushPromises()
  await flushPromises()
  await flushPromises()
}

beforeEach(() => {
  i18n.global.locale.value = 'zh-CN'
  document.body.innerHTML = ''
  listScenarios.mockReset()
  createSnapshot.mockReset()
  listScenarios.mockResolvedValue([lineA])
  createSnapshot.mockResolvedValue(createdSnapshot)
})

afterEach(() => {
  document.body.innerHTML = ''
  i18n.global.locale.value = 'zh-CN'
})

describe('SaveSnapshotDialog', () => {
  it('loads sim scenarios, prefills the board-context label and saves a snapshot', async () => {
    const { host, unmount, onCreated } = mountDialog()
    await settle()

    expect(listScenarios).toHaveBeenCalledTimes(1)
    expect(bodyText()).toContain('保存方案快照')
    expect(bodyText()).toContain('Line A (line-a)')
    expect(labelInput(host).value).toBe('生产调度看板 2026-12-26')

    // A single scenario is auto-selected; the submitted label is trimmed.
    await setLabel(host, '  生产调度看板 2026-12-26  ')
    host.querySelector<HTMLButtonElement>('[data-testid="snapshot-save-submit"]')!.click()
    await settle()

    expect(createSnapshot).toHaveBeenCalledTimes(1)
    expect(createSnapshot).toHaveBeenCalledWith('line-a', '生产调度看板 2026-12-26')
    expect(onCreated).toHaveBeenCalledWith(createdSnapshot)
    expect(host.querySelector('[data-testid="snapshot-save-success"]')?.textContent).toContain('快照已保存：snap-9')
    expect(host.querySelector('[data-testid="snapshot-save-error"]')).toBeNull()
    unmount()
  })

  it('validates scenario selection and label before calling the API', async () => {
    listScenarios.mockResolvedValue([lineA, lineB])
    const { host, unmount, onCreated } = mountDialog('看板快照')
    await settle()

    // Two scenarios → nothing is auto-selected.
    findButton(host, '保存快照')!.click()
    await settle()
    expect(createSnapshot).not.toHaveBeenCalled()
    expect(host.querySelector('[data-testid="snapshot-save-error"]')?.textContent).toContain('请选择仿真方案')

    await selectScenario(host, 'line-b')
    await setLabel(host, '   ')
    findButton(host, '保存快照')!.click()
    await settle()
    expect(createSnapshot).not.toHaveBeenCalled()
    expect(host.querySelector('[data-testid="snapshot-save-error"]')?.textContent).toContain('请输入快照标签')

    await setLabel(host, '排产方案 v2')
    createSnapshot.mockResolvedValueOnce({ snapshotId: 'snap-10', scenarioId: 'line-b', label: '排产方案 v2' })
    findButton(host, '保存快照')!.click()
    await settle()

    expect(createSnapshot).toHaveBeenCalledWith('line-b', '排产方案 v2')
    expect(onCreated).toHaveBeenCalledWith({ snapshotId: 'snap-10', scenarioId: 'line-b', label: '排产方案 v2' })
    expect(host.querySelector('[data-testid="snapshot-save-error"]')).toBeNull()
    expect(host.querySelector('[data-testid="snapshot-save-success"]')?.textContent).toContain('snap-10')
    unmount()
  })

  it('shows scenario load failures and retries', async () => {
    listScenarios.mockReset()
    listScenarios.mockRejectedValueOnce(new Error('scenario service unavailable')).mockResolvedValueOnce([lineA])
    const { host, unmount } = mountDialog()
    await settle()

    expect(host.querySelector('[data-testid="snapshot-load-error"]')?.textContent).toContain('scenario service unavailable')
    expect(bodyText()).not.toContain('Line A (line-a)')

    host.querySelector<HTMLButtonElement>('[data-testid="snapshot-load-retry"]')!.click()
    await settle()

    expect(listScenarios).toHaveBeenCalledTimes(2)
    expect(host.querySelector('[data-testid="snapshot-load-error"]')).toBeNull()
    expect(bodyText()).toContain('Line A (line-a)')
    unmount()
  })

  it('reports save failures, keeps inputs and recovers on retry', async () => {
    createSnapshot.mockRejectedValueOnce(new Error('snapshot limit reached')).mockResolvedValueOnce(createdSnapshot)
    const { host, unmount, onCreated } = mountDialog()
    await settle()

    await setLabel(host, 'v3')
    findButton(host, '保存快照')!.click()
    await settle()

    expect(onCreated).not.toHaveBeenCalled()
    expect(host.querySelector('[data-testid="snapshot-save-error"]')?.textContent).toContain('snapshot limit reached')
    expect(host.querySelector('[data-testid="snapshot-save-success"]')).toBeNull()
    expect(labelInput(host).value).toBe('v3')

    findButton(host, '保存快照')!.click()
    await settle()

    expect(createSnapshot).toHaveBeenCalledTimes(2)
    expect(onCreated).toHaveBeenCalledWith(createdSnapshot)
    expect(host.querySelector('[data-testid="snapshot-save-error"]')).toBeNull()
    expect(host.querySelector('[data-testid="snapshot-save-success"]')?.textContent).toContain('snap-9')
    unmount()
  })
})
