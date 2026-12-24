// @vitest-environment happy-dom
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import { i18n } from '@/i18n'
import OperatorView from './OperatorView.vue'
import { mountComponent, flushPromises } from '@/test/mount'

const getWorkOrderPage = vi.fn()
const getWorkOrderDetail = vi.fn()

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: vi.fn(), replace: vi.fn() }),
  useRoute: () => ({ params: {}, query: {}, path: '/operator' }),
}))

vi.mock('@/api/services', () => ({
  getWorkOrderPage: (...args: any[]) => getWorkOrderPage(...args),
  getWorkOrderDetail: (...args: any[]) => getWorkOrderDetail(...args),
  issueWorkOrder: vi.fn(),
  startWorkOrder: vi.fn(),
  completeWorkOrder: vi.fn(),
  submitReport: vi.fn(),
  forwardTrace: vi.fn(),
}))

describe('OperatorView', () => {
  beforeEach(() => {
    localStorage.clear()
    getWorkOrderPage.mockReset()
    getWorkOrderDetail.mockReset()
  })

  it('loads and displays a work order after scanning its barcode', async () => {
    getWorkOrderPage.mockResolvedValue({
      data: {
        records: [{ id: '1', orderNo: 'WO-001', productName: 'Phone Case', productModel: 'X1', status: 'IN_PRODUCTION', planQuantity: 100, completedQuantity: 20 }],
        total: 1,
      },
    })
    getWorkOrderDetail.mockResolvedValue({
      data: { id: '1', orderNo: 'WO-001', productName: 'Phone Case', productModel: 'X1', status: 'IN_PRODUCTION', planQuantity: 100, completedQuantity: 20 },
    })

    const { host, unmount } = mountComponent(OperatorView, {
      plugins: [createPinia(), ElementPlus, i18n],
    })

    const scannerInput = host.querySelector('.barcode-scanner input') as HTMLInputElement
    scannerInput.value = 'WO-001'
    scannerInput.dispatchEvent(new Event('input', { bubbles: true }))
    scannerInput.dispatchEvent(new KeyboardEvent('keyup', { key: 'Enter', code: 'Enter', bubbles: true }))
    await flushPromises()
    await flushPromises()

    expect(getWorkOrderPage).toHaveBeenCalledWith(expect.objectContaining({ keyword: 'WO-001' }))
    expect(getWorkOrderDetail).toHaveBeenCalledWith('1')
    expect(host.textContent).toContain('WO-001')
    expect(host.textContent).toContain('Phone Case')
    expect(host.textContent).toContain('80')
    unmount()
  })
})
