// @vitest-environment happy-dom
import { describe, it, expect } from 'vitest'
import { nextTick } from 'vue'
import ElementPlus from 'element-plus'
import { i18n } from '@/i18n'
import BarcodeScanner from './BarcodeScanner.vue'
import { mountComponent } from '@/test/mount'

function enterInput(input: HTMLInputElement, value: string) {
  input.value = value
  input.dispatchEvent(new Event('input', { bubbles: true }))
  input.dispatchEvent(new KeyboardEvent('keyup', { key: 'Enter', code: 'Enter', bubbles: true }))
}

describe('BarcodeScanner', () => {
  it('emits scan event with trimmed manual input on Enter', async () => {
    const scans: string[] = []
    const { host, unmount } = mountComponent(BarcodeScanner, {
      props: { onScan: (value: string) => scans.push(value) },
      plugins: [ElementPlus, i18n],
    })
    const input = host.querySelector('input') as HTMLInputElement
    enterInput(input, '  WO-2026-001  ')
    await nextTick()
    expect(scans).toEqual(['WO-2026-001'])
    unmount()
  })

  it('ignores empty manual input', async () => {
    const scans: string[] = []
    const { host, unmount } = mountComponent(BarcodeScanner, {
      props: { onScan: (value: string) => scans.push(value) },
      plugins: [ElementPlus, i18n],
    })
    const input = host.querySelector('input') as HTMLInputElement
    enterInput(input, '   ')
    await nextTick()
    expect(scans).toEqual([])
    unmount()
  })
})
