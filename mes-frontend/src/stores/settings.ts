import { defineStore } from 'pinia'
import { reactive, ref } from 'vue'
import request from '@/api'
import { setLogLevel, type LogLevel } from '@/utils/logger'
import { normalizeLocale, readStoredLocale, setLocale, type AppLocale } from '@/i18n'

export interface AppSettings {
  /** 界面语言 */
  language: AppLocale
  /** 外观 */
  compactMode: boolean
  animation: boolean
  /** 生产管理 */
  autoOrderNo: boolean
  defaultTemplate: number | null
  reportApproval: boolean
  autoCompleteOrder: boolean
  /** 设备管理 */
  heartbeatTimeout: number
  tempThreshold: number
  wsPush: boolean
  deviceControl: boolean
  /** 质量管理 */
  defaultQcType: string
  autoMarkDefect: boolean
  traceability: boolean
  /** 通知设置 */
  deviceAlarmNotify: boolean
  orderNotify: boolean
  qualityNotify: boolean
  systemNotify: boolean
  /** 数据设置 */
  autoRefresh: number
  dataRetention: number
  logLevel: LogLevel
}

export const DEFAULT_SETTINGS: AppSettings = {
  language: 'zh-CN',
  compactMode: false,
  animation: true,
  autoOrderNo: true,
  defaultTemplate: null,
  reportApproval: false,
  autoCompleteOrder: false,
  heartbeatTimeout: 60,
  tempThreshold: 70,
  wsPush: true,
  deviceControl: true,
  defaultQcType: 'IPQC',
  autoMarkDefect: true,
  traceability: true,
  deviceAlarmNotify: true,
  orderNotify: true,
  qualityNotify: true,
  systemNotify: true,
  autoRefresh: 30,
  dataRetention: 90,
  logLevel: 'INFO',
}

const STORAGE_KEY = 'mes-settings'

function normalize(raw: Record<string, any>): Partial<AppSettings> {
  const out: Record<string, any> = {}
  if (!raw || typeof raw !== 'object') return out
  for (const key of Object.keys(DEFAULT_SETTINGS) as (keyof AppSettings)[]) {
    if (raw[key] === undefined || raw[key] === null) continue
    const def = DEFAULT_SETTINGS[key]
    if (typeof def === 'boolean') {
      out[key] = raw[key] === true || raw[key] === 'true' || raw[key] === 1 || raw[key] === '1'
    } else if (typeof def === 'number') {
      const n = Number(raw[key])
      if (Number.isFinite(n)) out[key] = n
    } else {
      out[key] = String(raw[key])
    }
  }
  // 兼容旧版硬编码默认工艺模板 id 的存储
  if (out.defaultTemplate !== undefined && out.defaultTemplate !== null) {
    const n = Number(out.defaultTemplate)
    out.defaultTemplate = Number.isFinite(n) && n > 0 ? n : null
  } else if (out.defaultTemplate === '') {
    out.defaultTemplate = null
  }
  if (out.defaultQcType && !['IPQC', 'FQC', 'OQC'].includes(String(out.defaultQcType))) {
    out.defaultQcType = 'IPQC'
  }
  if (out.logLevel && !['DEBUG', 'INFO', 'WARN', 'ERROR'].includes(String(out.logLevel))) {
    out.logLevel = 'INFO'
  }
  if (out.language !== undefined) {
    out.language = normalizeLocale(out.language)
  }
  return out as Partial<AppSettings>
}

export const useSettingsStore = defineStore('settings', () => {
  const settings = reactive<AppSettings>({ ...DEFAULT_SETTINGS })
  const loaded = ref(false)
  const saving = ref(false)
  const savedAt = ref(0)
  let loadingPromise: Promise<void> | null = null

  function persistLocal() {
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(settings))
    } catch {
      /* 本地缓存不可用时忽略 */
    }
  }

  function readLocal() {
    try {
      const raw = localStorage.getItem(STORAGE_KEY)
      if (!raw) return
      Object.assign(settings, normalize(JSON.parse(raw)))
    } catch {
      /* 解析失败使用默认值 */
    }
  }

  /** 将外观 / 语言 / 日志类设置应用到应用层 */
  function applyVisualSettings() {
    const root = document.documentElement
    root.classList.toggle('compact-mode', Boolean(settings.compactMode))
    root.classList.toggle('no-animation', !settings.animation)
    setLogLevel(settings.logLevel)
    setLocale(settings.language)
  }

  /** 切换界面语言（即时生效并写入本地缓存） */
  function setLanguage(language: AppLocale | string) {
    settings.language = normalizeLocale(language)
    applyVisualSettings()
    persistLocal()
  }

  /** 应用启动时调用：先同步本地缓存，避免闪烁 */
  function initSettings() {
    readLocal()
    const storedLocale = readStoredLocale()
    if (storedLocale) settings.language = storedLocale
    applyVisualSettings()
  }

  /** 从服务端加载个人设置（MainLayout 登录后调用） */
  async function loadSettings(force = false) {
    if (loaded.value && !force) return
    if (loadingPromise && !force) return loadingPromise
    loadingPromise = (async () => {
      try {
        const res: any = await request({ url: '/auth/settings', method: 'get' })
        const data = res?.data ?? res
        if (data && typeof data === 'object') {
          Object.assign(settings, normalize(data))
          // 本地已显式选择语言时保持本地选择（例如登录页切换语言后首次登录）
          const localLocale = readStoredLocale()
          if (localLocale) settings.language = localLocale
          persistLocal()
        }
        loaded.value = true
      } catch {
        // 网络失败时保留本地缓存（已加载）与默认值
        loaded.value = true
      } finally {
        applyVisualSettings()
        loadingPromise = null
      }
    })()
    return loadingPromise
  }

  /** 保存到服务端并立即应用 */
  async function saveSettings() {
    saving.value = true
    try {
      await request({ url: '/auth/settings', method: 'put', data: { ...settings } })
      persistLocal()
      applyVisualSettings()
      savedAt.value = Date.now()
    } finally {
      saving.value = false
    }
  }

  function resetLocal() {
    Object.assign(settings, DEFAULT_SETTINGS)
    applyVisualSettings()
  }

  return {
    settings,
    loaded,
    saving,
    savedAt,
    initSettings,
    loadSettings,
    saveSettings,
    applyVisualSettings,
    setLanguage,
    persistLocal,
    resetLocal,
  }
})
