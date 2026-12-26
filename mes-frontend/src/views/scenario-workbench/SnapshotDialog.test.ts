// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import ElementPlus from 'element-plus'
import { i18n } from '@/i18n'
import { mountComponent, flushPromises } from '@/test/mount'
import SnapshotDialog from './SnapshotDialog.vue'
import type { SnapshotSummary } from '@/api/scenario'

const listSnapshots = vi.fn()
const createSnapshot = vi.fn()

vi.mock('@/api/scenario', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/scenario')>()
  return {
    ...actual,
    listSnapshots: (...args: unknown[]) => listSnapshots(...args),
    createSnapshot: (...args: unknown[]) => createSnapshot(...args),
  }
})

const initialSnapshots: SnapshotSummary[] = [
  { snapshotId: 'snap-1', scenarioId: 'line-a', label: 'Baseline', createdAt: '2026-12-01T00:00:00Z' },
  { snapshotId: 'snap-2', scenarioId: 'line-a', label: 'After tuning', createdAt: '2026-12-02T00:00:00Z' },
]

const bodyText = () => (document.body.textContent || '').replace(/\s+/g, ' ')

const findButton = (root: ParentNode, text: string): HTMLButtonElement | undefined =>
  Array.from(root.querySelectorAll('button')).find((button) => (button.textContent || '').replace(/\s+/g, ' ').includes(text)) as
    | HTMLButtonElement
    | undefined

const mountDialog = (onCreated = vi.fn()) => {
  const mounted = mountComponent(SnapshotDialog, {
    props: { modelValue: true, scenarioId: 'line-a', scenarioName: 'Line A', onCreated },
    plugins: [ElementPlus, i18n],
  })
  return { ...mounted, onCreated }
}

const setLabel = async (host: HTMLElement, value: string) => {
  const input = host.querySelector<HTMLInputElement>('.snapshot-form input')!
  input.value = value
  input.dispatchEvent(new Event('input', { bubbles: true }))
  await flushPromises()
}

beforeEach(() => {
  i18n.global.locale.value = 'zh-CN'
  document.body.innerHTML = ''
  listSnapshots.mockReset()
  createSnapshot.mockReset()
  listSnapshots.mockResolvedValue(initialSnapshots)
})

afterEach(() => {
  document.body.innerHTML = ''
})

describe('SnapshotDialog', () => {
  it('lists snapshots and creates a new one with a label', async () => {
    const created: SnapshotSummary = { snapshotId: 'snap-3', scenarioId: 'line-a', label: 'v2', createdAt: '2026-12-03T00:00:00Z' }
    createSnapshot.mockResolvedValue(created)
    const { host, unmount, onCreated } = mountDialog()
    await flushPromises()
    await flushPromises()

    expect(listSnapshots).toHaveBeenCalledWith('line-a')
    const text = bodyText()
    expect(text).toContain('场景快照')
    expect(text).toContain('snap-1')
    expect(text).toContain('Baseline')
    expect(text).toContain('snap-2')
    expect(text).toContain('After tuning')

    // Empty labels never hit the API.
    findButton(host, '创建快照')!.click()
    await flushPromises()
    expect(createSnapshot).not.toHaveBeenCalled()
    expect(bodyText()).toContain('请输入快照标签')

    listSnapshots.mockResolvedValue([created, ...initialSnapshots])
    await setLabel(host, '  v2  ')
    findButton(host, '创建快照')!.click()
    await flushPromises()
    await flushPromises()
    await flushPromises()

    expect(createSnapshot).toHaveBeenCalledWith('line-a', 'v2')
    expect(onCreated).toHaveBeenCalledWith(created)
    expect(listSnapshots).toHaveBeenCalledTimes(2)
    expect(bodyText()).toContain('快照创建成功')
    expect(bodyText()).toContain('snap-3')
    expect((host.querySelector('.snapshot-form input') as HTMLInputElement).value).toBe('')
    unmount()
  })

  it('shows a load error and reloads on retry', async () => {
    listSnapshots.mockReset()
    listSnapshots.mockRejectedValueOnce(new Error('snapshots unavailable')).mockResolvedValueOnce(initialSnapshots)
    const { host, unmount } = mountDialog()
    await flushPromises()
    await flushPromises()

    expect(bodyText()).toContain('snapshots unavailable')
    expect(bodyText()).not.toContain('After tuning')

    findButton(host, '重试')!.click()
    await flushPromises()
    await flushPromises()

    expect(bodyText()).not.toContain('snapshots unavailable')
    expect(bodyText()).toContain('After tuning')
    unmount()
  })

  it('reports creation failures without clearing the label', async () => {
    createSnapshot.mockRejectedValueOnce(new Error('snapshot limit reached'))
    const { host, unmount, onCreated } = mountDialog()
    await flushPromises()
    await flushPromises()

    await setLabel(host, 'v3')
    findButton(host, '创建快照')!.click()
    await flushPromises()
    await flushPromises()

    expect(onCreated).not.toHaveBeenCalled()
    expect(bodyText()).toContain('snapshot limit reached')
    expect((host.querySelector('.snapshot-form input') as HTMLInputElement).value).toBe('v3')
    unmount()
  })
})
