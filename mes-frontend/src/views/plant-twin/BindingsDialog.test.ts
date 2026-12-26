// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import ElementPlus, { ElMessageBox } from 'element-plus'
import { i18n } from '@/i18n'
import { flushPromises, mountComponent } from '@/test/mount'
import BindingsDialog from './BindingsDialog.vue'
import type { TwinBinding } from '@/api/twin'

const listTwinBindings = vi.fn()
const createTwinBinding = vi.fn()
const updateTwinBinding = vi.fn()
const deleteTwinBinding = vi.fn()
const testTwinBinding = vi.fn()

vi.mock('@/api/twin', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/twin')>()
  return {
    ...actual,
    listTwinBindings: (...args: unknown[]) => listTwinBindings(...args),
    createTwinBinding: (...args: unknown[]) => createTwinBinding(...args),
    updateTwinBinding: (...args: unknown[]) => updateTwinBinding(...args),
    deleteTwinBinding: (...args: unknown[]) => deleteTwinBinding(...args),
    testTwinBinding: (...args: unknown[]) => testTwinBinding(...args),
  }
})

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

const setValue = async (root: ParentNode, selector: string, value: string) => {
  const el = root.querySelector(selector) as HTMLInputElement | HTMLTextAreaElement | null
  if (!el) throw new Error(`input not found: ${selector}`)
  el.value = value
  el.dispatchEvent(new Event('input', { bubbles: true }))
  await flushPromises()
}

const binding = (overrides: Partial<TwinBinding> = {}): TwinBinding => ({
  id: '1',
  deviceId: 'DEV-001',
  pointKey: 'holding:40001',
  modelInstanceId: 'st_20',
  property: 'state',
  valueType: 'enum',
  mapping: { enumMap: { '0': 'IDLE', '1': 'RUNNING' }, enumDefault: 'IDLE' },
  enabled: true,
  remark: 'main gate',
  ...overrides,
})

const mountDialog = (props: Record<string, unknown> = {}) => {
  const onVisible = vi.fn()
  const onChanged = vi.fn()
  const mounted = mountComponent(BindingsDialog, {
    props: {
      modelValue: true,
      stations: [
        { id: 'st_20', name: '视觉检测' },
        { id: 'st_30', name: '分拣' },
      ],
      initialModelInstanceId: 'st_20',
      'onUpdate:modelValue': onVisible,
      onChanged,
      ...props,
    },
    plugins: [ElementPlus, i18n],
  })
  return { ...mounted, onVisible, onChanged }
}

beforeEach(() => {
  i18n.global.locale.value = 'zh-CN'
  document.body.innerHTML = ''
  vi.restoreAllMocks()
  listTwinBindings.mockReset()
  createTwinBinding.mockReset()
  updateTwinBinding.mockReset()
  deleteTwinBinding.mockReset()
  testTwinBinding.mockReset()
  listTwinBindings.mockResolvedValue([])
})

afterEach(() => {
  document.body.innerHTML = ''
})

describe('BindingsDialog', () => {
  it('loads bindings when opened and renders mapping summaries', async () => {
    listTwinBindings.mockResolvedValue([
      binding(),
      binding({
        id: '2',
        deviceId: 'DEV-002',
        pointKey: 'mqtt:speed',
        modelInstanceId: 'st_30',
        property: 'speed',
        valueType: 'number',
        mapping: { scale: 0.1, offset: 2, min: 0, max: 10 },
        enabled: false,
        remark: undefined,
      }),
    ])
    const { host, unmount } = mountDialog()
    await flushPromises()
    await flushPromises()

    expect(listTwinBindings).toHaveBeenCalledWith({ deviceId: '', modelInstanceId: 'st_20' })
    const rows = tableRows(host)
    expect(rows).toHaveLength(2)
    expect(rows[0].textContent).toContain('DEV-001')
    expect(rows[0].textContent).toContain('holding:40001')
    expect(rows[0].textContent).toContain('st_20')
    expect(rows[0].textContent).toContain('state')
    expect(rows[0].textContent).toContain('enum')
    expect(rows[0].textContent).toContain('enum 2 项 · 默认 IDLE')
    expect(rows[0].textContent).toContain('启用')
    expect(rows[1].textContent).toContain('mqtt:speed')
    expect(rows[1].textContent).toContain('×0.1 · +2 · [0, 10]')
    expect(rows[1].textContent).toContain('禁用')
    unmount()
  })

  it('reloads with filters and shows a retryable error state', async () => {
    listTwinBindings.mockRejectedValueOnce(new Error('gateway down')).mockResolvedValueOnce([binding()])
    const { host, unmount } = mountDialog()
    await flushPromises()
    await flushPromises()

    expect(tableRows(host)).toHaveLength(0)
    expect(bodyText()).toContain('gateway down')
    expect(bodyText()).toContain('暂无点位绑定')

    findButton(host, '重试')!.click()
    await flushPromises()
    await flushPromises()
    expect(tableRows(host)).toHaveLength(1)
    expect(bodyText()).not.toContain('gateway down')

    await setValue(host, '.bd-filter-device input', ' DEV-001 ')
    await setValue(host, '.bd-filter-model input', 'st_30')
    listTwinBindings.mockResolvedValueOnce([])
    findButton(host, '查询')!.click()
    await flushPromises()
    await flushPromises()
    expect(listTwinBindings).toHaveBeenLastCalledWith({ deviceId: ' DEV-001 ', modelInstanceId: 'st_30' })
    expect(tableRows(host)).toHaveLength(0)
    unmount()
  })

  it('creates a binding from the editor, validates input and reloads', async () => {
    const created = binding({ id: '9', property: 'runState', valueType: 'number', mapping: { scale: 0.1, enumMap: { '0': 'IDLE', '1': 'RUNNING' } }, remark: 'note' })
    createTwinBinding.mockResolvedValue(created)
    listTwinBindings.mockResolvedValueOnce([]).mockResolvedValueOnce([created])
    const { host, unmount, onChanged } = mountDialog()
    await flushPromises()

    findButton(host, '新增绑定')!.click()
    await flushPromises()
    await flushPromises()
    expect(bodyText()).toContain('映射配置（可选）')
    expect(bodyText()).toContain('映射试算')

    // Validation: missing required fields.
    findButton(host, '保存')!.click()
    await flushPromises()
    expect(createTwinBinding).not.toHaveBeenCalled()
    expect(bodyText()).toContain('请填写设备 ID、点位键、模型实例与属性')

    // Validation: non-numeric mapping field.
    await setValue(host, '.bd-device-input input', 'DEV-001')
    await setValue(host, '.bd-point-input input', 'holding:40001')
    await setValue(host, '.bd-property-input input', 'runState')
    await setValue(host, '.bd-scale-input input', 'abc')
    findButton(host, '保存')!.click()
    await flushPromises()
    expect(createTwinBinding).not.toHaveBeenCalled()
    expect(bodyText()).toContain('映射字段必须是数值：scale')

    await setValue(host, '.bd-scale-input input', '0.1')
    await setValue(host, '.bd-enum-input textarea', '0=IDLE\n1=RUNNING')
    await setValue(host, '.bd-remark-input input', 'note')
    findButton(host, '保存')!.click()
    await flushPromises()
    await flushPromises()
    await flushPromises()

    expect(createTwinBinding).toHaveBeenCalledWith({
      deviceId: 'DEV-001',
      pointKey: 'holding:40001',
      modelInstanceId: 'st_20',
      property: 'runState',
      valueType: 'number',
      mapping: { scale: 0.1, enumMap: { '0': 'IDLE', '1': 'RUNNING' } },
      enabled: true,
      remark: 'note',
    })
    expect(onChanged).toHaveBeenCalledTimes(1)
    expect(listTwinBindings).toHaveBeenCalledTimes(2)
    expect(bodyText()).toContain('点位绑定已创建')
    expect(tableRows(host)).toHaveLength(1)
    unmount()
  })

  it('edits a binding with prefilled values and updates it', async () => {
    updateTwinBinding.mockResolvedValue(binding({ property: 'runState' }))
    listTwinBindings.mockResolvedValueOnce([binding()]).mockResolvedValue([binding({ property: 'runState' })])
    const { host, unmount, onChanged } = mountDialog()
    await flushPromises()
    await flushPromises()

    findButton(tableRows(host)[0], '编辑')!.click()
    await flushPromises()
    await flushPromises()

    const propertyInput = host.querySelector('.bd-property-input input') as HTMLInputElement
    expect(propertyInput.value).toBe('state')
    expect((host.querySelector('.bd-point-input input') as HTMLInputElement).value).toBe('holding:40001')
    const enumTextarea = host.querySelector('.bd-enum-input textarea') as HTMLTextAreaElement
    expect(enumTextarea.value).toContain('0=IDLE')
    expect(enumTextarea.value).toContain('1=RUNNING')

    await setValue(host, '.bd-property-input input', 'runState')
    findButton(host, '保存')!.click()
    await flushPromises()
    await flushPromises()
    await flushPromises()

    expect(updateTwinBinding).toHaveBeenCalledWith('1', {
      deviceId: 'DEV-001',
      pointKey: 'holding:40001',
      modelInstanceId: 'st_20',
      property: 'runState',
      valueType: 'enum',
      mapping: { enumMap: { '0': 'IDLE', '1': 'RUNNING' }, enumDefault: 'IDLE' },
      enabled: true,
      remark: 'main gate',
    })
    expect(onChanged).toHaveBeenCalledTimes(1)
    expect(bodyText()).toContain('点位绑定已更新')
    unmount()
  })

  it('dry-runs a sample raw value against the mapping being edited', async () => {
    testTwinBinding.mockResolvedValue({ rawValue: 150, value: 10, valueType: 'number' })
    const { host, unmount } = mountDialog()
    await flushPromises()

    findButton(host, '新增绑定')!.click()
    await flushPromises()
    await flushPromises()

    // Empty sample is rejected locally.
    findButton(host, '试算')!.click()
    await flushPromises()
    expect(testTwinBinding).not.toHaveBeenCalled()
    expect(bodyText()).toContain('请输入样例原始值')

    // Invalid mapping is rejected before calling the API.
    await setValue(host, '.bd-scale-input input', 'abc')
    await setValue(host, '.bd-sample-input input', '150')
    findButton(host, '试算')!.click()
    await flushPromises()
    expect(testTwinBinding).not.toHaveBeenCalled()
    expect(bodyText()).toContain('映射字段必须是数值：scale')

    await setValue(host, '.bd-scale-input input', '0.1')
    findButton(host, '试算')!.click()
    await flushPromises()
    await flushPromises()
    expect(testTwinBinding).toHaveBeenCalledWith({ rawValue: 150, valueType: 'number', mapping: { scale: 0.1 } })
    expect(bodyText()).toContain('映射输出')
    expect(host.querySelector('.bd-test-result')?.textContent).toContain('10')
    unmount()
  })

  it('deletes a binding only after confirmation', async () => {
    listTwinBindings.mockResolvedValueOnce([binding()]).mockResolvedValue([])
    deleteTwinBinding.mockResolvedValue(undefined)
    const confirmSpy = vi.spyOn(ElMessageBox, 'confirm').mockRejectedValueOnce('cancel')
    const { host, unmount, onChanged } = mountDialog()
    await flushPromises()
    await flushPromises()

    findButton(tableRows(host)[0], '删除')!.click()
    await flushPromises()
    expect(confirmSpy).toHaveBeenCalledTimes(1)
    expect(deleteTwinBinding).not.toHaveBeenCalled()

    confirmSpy.mockResolvedValueOnce('confirm' as never)
    findButton(tableRows(host)[0], '删除')!.click()
    await flushPromises()
    await flushPromises()
    await flushPromises()

    expect(deleteTwinBinding).toHaveBeenCalledWith('1')
    expect(onChanged).toHaveBeenCalledTimes(1)
    expect(bodyText()).toContain('点位绑定已删除')
    expect(tableRows(host)).toHaveLength(0)
    unmount()
  })

  it('emits update:modelValue when closing', async () => {
    const { host, unmount, onVisible } = mountDialog()
    await flushPromises()

    findButton(host, '关闭')!.click()
    await flushPromises()
    expect(onVisible).toHaveBeenCalledWith(false)
    unmount()
  })
})
