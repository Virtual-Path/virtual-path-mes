// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import {
  i18n,
  LOCALE_STORAGE_KEY,
  normalizeLocale,
  pickPrompt,
  readStoredLocale,
  SETTINGS_CACHE_KEY,
  withAiLanguage,
} from '@/i18n'

describe('normalizeLocale', () => {
  it.each(['en', 'en-US', 'EN-gb', ' en '])('normalizes %s to en-US', (locale) => {
    expect(normalizeLocale(locale)).toBe('en-US')
  })
  it.each(['zh', 'zh-CN', 'fr-FR', '', '   '])('normalizes %s to zh-CN', (locale) => {
    expect(normalizeLocale(locale)).toBe('zh-CN')
  })
  it('defaults missing locales to zh-CN', () => {
    expect(normalizeLocale()).toBe('zh-CN')
    expect(normalizeLocale(null)).toBe('zh-CN')
    expect(normalizeLocale(undefined)).toBe('zh-CN')
  })
})

describe('readStoredLocale', () => {
  beforeEach(() => localStorage.clear())
  afterEach(() => {
    localStorage.clear()
    vi.restoreAllMocks()
  })
  it('returns null when no locale is stored', () => {
    expect(readStoredLocale()).toBeNull()
  })
  it('reads and normalizes the direct locale value', () => {
    localStorage.setItem(LOCALE_STORAGE_KEY, 'EN-gb')
    expect(readStoredLocale()).toBe('en-US')
  })
  it('prefers the direct locale over the settings cache', () => {
    localStorage.setItem(LOCALE_STORAGE_KEY, 'zh-CN')
    localStorage.setItem(SETTINGS_CACHE_KEY, JSON.stringify({ language: 'en-US' }))
    expect(readStoredLocale()).toBe('zh-CN')
  })
  it('falls back to the language in the settings cache', () => {
    localStorage.setItem(SETTINGS_CACHE_KEY, JSON.stringify({ language: 'en' }))
    expect(readStoredLocale()).toBe('en-US')
  })
  it('returns null for malformed settings JSON', () => {
    localStorage.setItem(SETTINGS_CACHE_KEY, '{not-json')
    expect(readStoredLocale()).toBeNull()
  })
  it('returns null when storage access throws', () => {
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
      throw new Error('storage unavailable')
    })
    expect(readStoredLocale()).toBeNull()
  })
})

describe('pickPrompt', () => {
  afterEach(() => {
    i18n.global.locale.value = 'zh-CN'
  })
  it('picks the prompt for the requested locale', () => {
    expect(pickPrompt('中文提示', 'English prompt', 'zh-CN')).toBe('中文提示')
    expect(pickPrompt('中文提示', 'English prompt', 'en-US')).toBe('English prompt')
  })
  it('uses the current locale by default', () => {
    i18n.global.locale.value = 'en-US'
    expect(pickPrompt('中文提示', 'English prompt')).toBe('English prompt')
  })
})

describe('withAiLanguage', () => {
  afterEach(() => {
    i18n.global.locale.value = 'zh-CN'
  })
  it('appends the English language requirement', () => {
    expect(withAiLanguage('Summarize this order', 'en-US')).toContain(
      'Always respond in English.',
    )
  })
  it('appends the Simplified Chinese language requirement', () => {
    expect(withAiLanguage('总结这个工单', 'zh-CN')).toContain('请始终使用简体中文回答')
  })
  it('uses the current locale by default', () => {
    i18n.global.locale.value = 'en-US'
    expect(withAiLanguage('Summarize this order')).toContain('Always respond in English.')
  })
})
