// @vitest-environment happy-dom
import { describe, it, expect } from 'vitest'
import { mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { i18n } from '@/i18n'
import BarcodeScanner from './BarcodeScanner.vue'

describe('BarcodeScanner', () => {
  it('emits scan event with trimmed manual input on Enter', async () => {
    const wrapper = mount(BarcodeScanner, {
      global: { plugins: [ElementPlus, i18n] },
    })
    const input = wrapper.find('input')
    await input.setValue('  WO-2026-001  ')
    await input.trigger('keyup', { key: 'Enter' })
    expect(wrapper.emitted('scan')?.[0]).toEqual(['WO-2026-001'])
  })

  it('ignores empty manual input', async () => {
    const wrapper = mount(BarcodeScanner, {
      global: { plugins: [ElementPlus, i18n] },
    })
    const input = wrapper.find('input')
    await input.setValue('   ')
    await input.trigger('keyup', { key: 'Enter' })
    expect(wrapper.emitted('scan')).toBeUndefined()
  })
})
