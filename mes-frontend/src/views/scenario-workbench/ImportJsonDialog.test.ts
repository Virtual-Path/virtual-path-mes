// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import ElementPlus from 'element-plus'
import { i18n } from '@/i18n'
import { mountComponent, flushPromises } from '@/test/mount'
import ImportJsonDialog from './ImportJsonDialog.vue'
import type { ScenarioDetail } from '@/api/scenario'

const createScenario = vi.fn()

vi.mock('@/api/scenario', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/scenario')>()
  return {
    ...actual,
    createScenario: (...args: unknown[]) => createScenario(...args),
  }
})

const bodyText = () => (document.body.textContent || '').replace(/\s+/g, ' ')

const findButton = (root: ParentNode, text: string): HTMLButtonElement | undefined =>
  Array.from(root.querySelectorAll('button')).find((button) => (button.textContent || '').replace(/\s+/g, ' ').includes(text)) as
    | HTMLButtonElement
    | undefined

const setJsonText = async (host: HTMLElement, value: string) => {
  const textarea = host.querySelector('textarea') as HTMLTextAreaElement
  textarea.value = value
  textarea.dispatchEvent(new Event('input', { bubbles: true }))
  await flushPromises()
}

const mountDialog = (onCreated = vi.fn(), onVisibleChange = vi.fn()) => {
  const mounted = mountComponent(ImportJsonDialog, {
    props: { modelValue: true, onCreated, 'onUpdate:modelValue': onVisibleChange },
    plugins: [ElementPlus, i18n],
  })
  return { ...mounted, onCreated, onVisibleChange }
}

beforeEach(() => {
  i18n.global.locale.value = 'zh-CN'
  document.body.innerHTML = ''
  createScenario.mockReset()
})

afterEach(() => {
  document.body.innerHTML = ''
})

describe('ImportJsonDialog', () => {
  it('validates empty, malformed and non-object input before calling the API', async () => {
    const { host, unmount } = mountDialog()
    await flushPromises()

    findButton(host, '导入')!.click()
    await flushPromises()
    expect(createScenario).not.toHaveBeenCalled()
    expect(bodyText()).toContain('请输入方案 JSON')

    await setJsonText(host, '{not-json')
    findButton(host, '导入')!.click()
    await flushPromises()
    expect(createScenario).not.toHaveBeenCalled()
    expect(bodyText()).toContain('JSON 格式错误：')

    await setJsonText(host, '[1, 2, 3]')
    findButton(host, '导入')!.click()
    await flushPromises()
    expect(createScenario).not.toHaveBeenCalled()
    expect(bodyText()).toContain('方案 JSON 必须是对象')
    unmount()
  })

  it('creates a scenario from pasted JSON and closes the dialog', async () => {
    const created: ScenarioDetail = {
      scenarioId: 'imp-1',
      name: 'Imported',
      stationCount: 2,
      productCount: 1,
      orderCount: 0,
      definition: { scenarioId: 'imp-1', name: 'Imported', stations: [{ id: 'st-1' }, { id: 'st-2' }] },
    }
    createScenario.mockResolvedValue(created)
    const { host, unmount, onCreated, onVisibleChange } = mountDialog()
    await flushPromises()

    await setJsonText(host, '{"scenarioId":"imp-1","name":"Imported","stations":[{"id":"st-1"},{"id":"st-2"}]}')
    findButton(host, '导入')!.click()
    await flushPromises()
    await flushPromises()

    expect(createScenario).toHaveBeenCalledWith({
      scenarioId: 'imp-1',
      name: 'Imported',
      stations: [{ id: 'st-1' }, { id: 'st-2' }],
    })
    expect(onCreated).toHaveBeenCalledWith(created)
    expect(onVisibleChange).toHaveBeenCalledWith(false)
    expect(bodyText()).toContain('方案已导入：imp-1')
    unmount()
  })

  it('shows an inline error and stays open when the API rejects', async () => {
    createScenario.mockRejectedValueOnce(new Error('scenario already exists'))
    const { host, unmount, onCreated } = mountDialog()
    await flushPromises()

    await setJsonText(host, '{"scenarioId":"dup"}')
    findButton(host, '导入')!.click()
    await flushPromises()
    await flushPromises()

    expect(onCreated).not.toHaveBeenCalled()
    expect(bodyText()).toContain('scenario already exists')
    unmount()
  })

  it('reads a chosen .json file into the textarea', async () => {
    const { host, unmount } = mountDialog()
    await flushPromises()

    const input = host.querySelector<HTMLInputElement>('input[type="file"]')!
    const file = new File(['{"scenarioId":"file-1","name":"From file"}'], 'scenario.json', { type: 'application/json' })
    Object.defineProperty(input, 'files', { value: [file], configurable: true })
    input.dispatchEvent(new Event('change'))
    await flushPromises()
    await flushPromises()

    const textarea = host.querySelector('textarea') as HTMLTextAreaElement
    expect(textarea.value).toContain('"scenarioId":"file-1"')
    expect(host.querySelector('.file-name')?.textContent).toContain('scenario.json')
    unmount()
  })
})
