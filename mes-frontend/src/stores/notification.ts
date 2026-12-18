import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { ElNotification } from 'element-plus'
import { useSettingsStore } from './settings'

export type NoticeType = 'device' | 'order' | 'quality' | 'system'
export type NoticeTone = 'info' | 'success' | 'warning' | 'error'

export interface NoticeItem {
  id: string
  type: NoticeType
  title: string
  message: string
  time: number
  read: boolean
}

interface PushOptions {
  toast?: boolean
  tone?: NoticeTone
  dedupeKey?: string
  dedupeWindow?: number
}

const STORAGE_KEY = 'mes-notifications'
const DEDUPE_KEY = 'mes-notice-dedupe'
const MAX_ITEMS = 50
const DEFAULT_DEDUPE_WINDOW = 5 * 60 * 1000

const TYPE_SETTING: Record<NoticeType, 'deviceAlarmNotify' | 'orderNotify' | 'qualityNotify' | 'systemNotify'> = {
  device: 'deviceAlarmNotify',
  order: 'orderNotify',
  quality: 'qualityNotify',
  system: 'systemNotify',
}

const TYPE_TONE: Record<NoticeType, NoticeTone> = {
  device: 'warning',
  order: 'info',
  quality: 'error',
  system: 'info',
}

export const NOTICE_TYPE_LABEL: Record<NoticeType, string> = {
  device: '设备告警',
  order: '工单动态',
  quality: '质量异常',
  system: '系统公告',
}

export const useNotificationStore = defineStore('notification', () => {
  const notifications = ref<NoticeItem[]>([])
  const hydrated = ref(false)
  const unread = computed(() => notifications.value.filter((n) => !n.read).length)
  let dedupe: Record<string, number> = {}
  let hydratedAt = 0

  function persist() {
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(notifications.value))
    } catch {
      /* ignore */
    }
  }

  function persistDedupe() {
    try {
      localStorage.setItem(DEDUPE_KEY, JSON.stringify(dedupe))
    } catch {
      /* ignore */
    }
  }

  function retentionDays() {
    try {
      const s = useSettingsStore()
      return Number(s.settings.dataRetention) > 0 ? Number(s.settings.dataRetention) : 90
    } catch {
      return 90
    }
  }

  function cleanupExpired() {
    const cutoff = Date.now() - retentionDays() * 86400000
    const before = notifications.value.length
    notifications.value = notifications.value.filter((n) => n.time >= cutoff).slice(0, MAX_ITEMS)
    if (notifications.value.length !== before) persist()
  }

  /** 读取本地通知历史（登录后调用一次） */
  function hydrate() {
    if (hydrated.value) return
    hydrated.value = true
    hydratedAt = Date.now()
    try {
      const raw = localStorage.getItem(STORAGE_KEY)
      const parsed = raw ? JSON.parse(raw) : []
      if (Array.isArray(parsed)) {
        notifications.value = parsed.filter(
          (n) => n && typeof n === 'object' && typeof n.title === 'string' && typeof n.time === 'number'
        )
      }
    } catch {
      notifications.value = []
    }
    try {
      const raw = localStorage.getItem(DEDUPE_KEY)
      if (raw) {
        const parsed = JSON.parse(raw)
        if (parsed && typeof parsed === 'object') dedupe = parsed
      }
    } catch {
      dedupe = {}
    }
    cleanupExpired()
  }

  function isAllowed(type: NoticeType): boolean {
    try {
      const s = useSettingsStore()
      return Boolean(s.settings[TYPE_SETTING[type]])
    } catch {
      return true
    }
  }

  /**
   * 推送一条通知：受对应「通知设置」开关控制；支持节流去重与全局弹窗。
   * 返回是否成功记录。
   */
  function push(type: NoticeType, title: string, message: string, options: PushOptions = {}): boolean {
    if (!isAllowed(type)) return false

    const now = Date.now()
    if (options.dedupeKey) {
      const key = options.dedupeKey
      const windowMs = options.dedupeWindow ?? DEFAULT_DEDUPE_WINDOW
      const last = dedupe[key]
      if (last && now - last < windowMs) return false
      dedupe[key] = now
      // 清理过期去重键
      for (const [k, t] of Object.entries(dedupe)) {
        if (now - t > 24 * 3600 * 1000) delete dedupe[k]
      }
      persistDedupe()
    }

    const item: NoticeItem = {
      id: `${now}-${Math.random().toString(36).slice(2, 8)}`,
      type,
      title,
      message,
      time: now,
      read: false,
    }
    notifications.value.unshift(item)
    if (notifications.value.length > MAX_ITEMS) {
      notifications.value = notifications.value.slice(0, MAX_ITEMS)
    }
    persist()

    if (options.toast !== false) {
      try {
        ElNotification({
          title,
          message,
          type: options.tone || TYPE_TONE[type],
          duration: 4800,
          position: 'bottom-right',
          customClass: 'mes-notice-toast',
        })
      } catch {
        /* ignore */
      }
    }
    return true
  }

  function notifyDevice(title: string, message: string, options?: PushOptions) {
    return push('device', title, message, { tone: 'warning', ...options })
  }
  function notifyOrder(title: string, message: string, options?: PushOptions) {
    return push('order', title, message, { toast: false, tone: 'info', ...options })
  }
  function notifyQuality(title: string, message: string, options?: PushOptions) {
    return push('quality', title, message, { tone: 'error', ...options })
  }
  function notifySystem(title: string, message: string, options?: PushOptions) {
    return push('system', title, message, { toast: false, tone: 'info', ...options })
  }

  function markRead(id: string) {
    const target = notifications.value.find((n) => n.id === id)
    if (target && !target.read) {
      target.read = true
      persist()
    }
  }

  function markAllRead() {
    let changed = false
    notifications.value.forEach((n) => {
      if (!n.read) {
        n.read = true
        changed = true
      }
    })
    if (changed) persist()
  }

  function remove(id: string) {
    notifications.value = notifications.value.filter((n) => n.id !== id)
    persist()
  }

  function clearAll() {
    notifications.value = []
    persist()
  }

  /** 登出时清理内存态（保留已读的本地历史给下次登录） */
  function reset() {
    notifications.value = []
    hydrated.value = false
    hydratedAt = 0
    try {
      localStorage.removeItem(STORAGE_KEY)
      localStorage.removeItem(DEDUPE_KEY)
    } catch {
      /* ignore */
    }
    dedupe = {}
  }

  return {
    notifications,
    unread,
    hydratedAt,
    hydrate,
    cleanupExpired,
    push,
    notifyDevice,
    notifyOrder,
    notifyQuality,
    notifySystem,
    isAllowed,
    markRead,
    markAllRead,
    remove,
    clearAll,
    reset,
  }
})
