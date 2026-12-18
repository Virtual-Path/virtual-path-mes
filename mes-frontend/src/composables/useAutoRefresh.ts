import { onMounted, onUnmounted, watch } from 'vue'
import { useSettingsStore } from '@/stores/settings'

/**
 * 页面级自动刷新：跟随「系统设置 → 数据设置 → 数据自动刷新」。
 * autoRefresh 为 0（关闭）时不启动定时器；设置变化时自动重启定时器。
 */
export function useAutoRefresh(callback: () => void | Promise<void>) {
  const settingsStore = useSettingsStore()
  let timer: ReturnType<typeof setInterval> | null = null
  let running = false

  const stop = () => {
    if (timer) {
      clearInterval(timer)
      timer = null
    }
  }

  const start = () => {
    stop()
    const sec = Number(settingsStore.settings.autoRefresh)
    if (!Number.isFinite(sec) || sec <= 0) return
    timer = setInterval(() => {
      if (typeof document !== 'undefined' && document.hidden) return
      void callback()
    }, sec * 1000)
  }

  watch(() => settingsStore.settings.autoRefresh, start)
  onMounted(() => {
    running = true
    start()
  })
  onUnmounted(() => {
    running = false
    stop()
  })

  return {
    start,
    stop,
    refreshNow: () => {
      stop()
      if (running) start()
    },
  }
}
