import { createI18n } from 'vue-i18n'
import enUS from './locales/en-US'

export type AppLocale = 'zh-CN' | 'en-US'

export interface LocaleOption {
  value: AppLocale
  label: string
  englishLabel: string
}

export const LOCALE_STORAGE_KEY = 'mes-locale'
export const SETTINGS_CACHE_KEY = 'mes-settings'

export const SUPPORTED_LOCALES: LocaleOption[] = [
  { value: 'zh-CN', label: '简体中文', englishLabel: 'Chinese (Simplified)' },
  { value: 'en-US', label: 'English', englishLabel: 'English (US)' },
]

/**
 * 中文为源语言：以中文原文作为消息 Key，中文环境直接回显 Key 本身；
 * 英文环境使用扁平字典查表，缺失时自动回退中文，避免出现裸 Key。
 */
const zhCN: Record<string, string> = {}
for (const key of Object.keys(enUS)) zhCN[key] = key

export const i18n = createI18n({
  legacy: false,
  globalInjection: true,
  locale: 'zh-CN',
  fallbackLocale: 'zh-CN',
  messages: {
    'zh-CN': zhCN,
    'en-US': enUS,
  },
  missingWarn: false,
  fallbackWarn: false,
  warnHtmlMessage: false,
})

export function normalizeLocale(locale?: string | null): AppLocale {
  const value = String(locale || '').trim().toLowerCase()
  return value.startsWith('en') ? 'en-US' : 'zh-CN'
}

export function readStoredLocale(): AppLocale | null {
  try {
    const direct = localStorage.getItem(LOCALE_STORAGE_KEY)
    if (direct) return normalizeLocale(direct)
  } catch {
    /* ignore */
  }
  try {
    const raw = localStorage.getItem(SETTINGS_CACHE_KEY)
    if (raw) {
      const parsed = JSON.parse(raw)
      if (parsed?.language) return normalizeLocale(parsed.language)
    }
  } catch {
    /* ignore */
  }
  return null
}

export function currentLocale(): AppLocale {
  return normalizeLocale(i18n.global.locale.value as string)
}

/** 切换界面语言（同步生效，无需刷新页面） */
export function setLocale(locale: AppLocale | string, options: { persist?: boolean } = {}): AppLocale {
  const target = normalizeLocale(locale)
  if (currentLocale() !== target) {
    i18n.global.locale.value = target
  }
  if (typeof document !== 'undefined') {
    document.documentElement.lang = target
    document.title = translate('虚拟路径MES系统')
  }
  if (options.persist !== false) {
    try {
      localStorage.setItem(LOCALE_STORAGE_KEY, target)
    } catch {
      /* ignore */
    }
  }
  return target
}

/** 应用启动时初始化语言（读取本地缓存，默认简体中文） */
export function initI18n(): AppLocale {
  const initial = readStoredLocale() || 'zh-CN'
  i18n.global.locale.value = initial
  if (typeof document !== 'undefined') {
    document.documentElement.lang = initial
    document.title = translate('虚拟路径MES系统')
  }
  return initial
}

/** 非组件模块（store / api / 工具函数）中使用的翻译函数 */
export function translate(key: string, params?: Record<string, unknown>): string {
  return String(i18n.global.t(key, (params || {}) as any))
}

export function hasTranslation(key: string): boolean {
  return Object.prototype.hasOwnProperty.call(enUS, key)
}

/* ===== AI 翻译兼容：将当前界面语言注入 AI 提示词，保证回复语言与 UI 一致 ===== */
export function aiLanguageName(locale: AppLocale = currentLocale()): string {
  return locale === 'en-US' ? 'English' : 'Simplified Chinese'
}

export function aiLanguageInstruction(locale: AppLocale = currentLocale()): string {
  return locale === 'en-US'
    ? 'Always respond in English. Keep device codes, order numbers, product codes and numeric values unchanged.'
    : '请始终使用简体中文回答，保留设备编码、工单编号、物料编码与数值不变。'
}

/** 给 AI 请求的 message 追加语言指令（兼容 Agent / LLM 对话） */
export function withAiLanguage(message: string, locale: AppLocale = currentLocale()): string {
  return `${message}\n\n[Language requirement: ${aiLanguageInstruction(locale)}]`
}

/** 按当前语言挑选 AI 提示词模板 */
export function pickPrompt(zh: string, en: string, locale: AppLocale = currentLocale()): string {
  return locale === 'en-US' ? en : zh
}

export default i18n
