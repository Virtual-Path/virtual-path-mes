import { ref, onUnmounted } from 'vue'
import { getToken } from './auth'

/**
 * WebSocket 子协议前缀。
 *
 * 令牌不再放在 `?token=` 查询串里——查询串会被 nginx / 网关的 access log
 * 原样记录，等同于把 JWT 写进日志。改为放进 `Sec-WebSocket-Protocol` 请求头
 * （浏览器只能通过 protocols 数组设置该头）。
 *
 * 服务端约定：读取 `Sec-WebSocket-Protocol`，按逗号切分，取第二段作为令牌，
 * 若需要回包则原样回显其中一个子协议名。
 */
const WS_SUBPROTOCOL = 'mes-token'

/** 重连退避参数 */
const RECONNECT_BASE_MS = 1000
const RECONNECT_MAX_MS = 30_000
/** 连续失败达到该次数后停止重连，等待下一次 subscribe / 手动 connect */
const RECONNECT_MAX_ATTEMPTS = 8

/**
 * WebSocket 地址推导：
 * 1. 优先使用 VITE_WS_URL（生产环境显式配置）；
 * 2. 否则走网关同源 WebSocket 端点。
 *
 * 注意：这里**不**再拼接 token 查询参数，鉴权走 Sec-WebSocket-Protocol。
 */
function resolveWsUrl(): string {
  const configured = import.meta.env.VITE_WS_URL as string | undefined
  if (configured) return configured
  const proto = window.location.protocol === 'https:' ? 'wss' : 'ws'
  const host = window.location.host || 'localhost:9090'
  return `${proto}://${host}/api/ws/dashboard`
}

/** 带 ±20% 抖动的指数退避，避免后端重启后所有客户端同时涌上来 */
function backoffDelay(attempt: number): number {
  const base = Math.min(RECONNECT_MAX_MS, RECONNECT_BASE_MS * 2 ** attempt)
  const jitter = 0.8 + Math.random() * 0.4
  return Math.round(base * jitter)
}

class WebSocketService {
  private ws: WebSocket | null = null
  private reconnectTimer: number | null = null
  private reconnectAttempt = 0
  private messageHandlers: ((data: any) => void)[] = []
  private intentionalDisconnect = false
  /**
   * 订阅者引用计数：**只由 subscribe / unsubscribe 维护**。
   * 之前 connect() 也会 +1，而调用方普遍是 connect() + subscribe() 连着调，
   * 于是计数变成 2，组件卸载时只跑一次 unsubscribe 永远降不到 0，
   * socket 与重连循环会跨路由、甚至跨登出残留。
   */
  private refCount = 0
  private connected = ref(false)

  /** 建立连接（幂等）。不修改 refCount——引用计数只归订阅者管。 */
  connect() {
    if (this.ws?.readyState === WebSocket.OPEN || this.ws?.readyState === WebSocket.CONNECTING) return
    if (this.refCount <= 0) return

    // 没有令牌说明未登录/已登出，重连没有意义，也不该再空转
    const token = getToken()
    if (!token) {
      this.connected.value = false
      wsConnected.value = false
      return
    }

    this.cancelReconnect()
    this.intentionalDisconnect = false

    try {
      // 令牌经 Sec-WebSocket-Protocol 传递，避免落进网关 access log
      this.ws = new WebSocket(resolveWsUrl(), [WS_SUBPROTOCOL, token])

      this.ws.onopen = () => {
        this.connected.value = true
        wsConnected.value = true
        // 连接成功，重置退避
        this.reconnectAttempt = 0
      }

      this.ws.onmessage = (event) => {
        try {
          const data = JSON.parse(event.data)
          this.messageHandlers.forEach(handler => handler(data))
        } catch (e) {
          console.error('[WebSocket] Parse error:', e)
        }
      }

      this.ws.onclose = () => {
        this.connected.value = false
        wsConnected.value = false
        this.ws = null
        this.scheduleReconnect()
      }

      this.ws.onerror = () => {
        // 错误之后浏览器必定触发 close，这里不重复安排重连
      }
    } catch (e) {
      console.warn('[WebSocket] 建连失败：', e)
      this.scheduleReconnect()
    }
  }

  private scheduleReconnect() {
    this.cancelReconnect()
    // 主动断开 / 已无订阅者 / 未登录，都不再重连
    if (this.intentionalDisconnect || this.refCount <= 0 || !getToken()) return
    if (this.reconnectAttempt >= RECONNECT_MAX_ATTEMPTS) {
      console.warn(
        `[WebSocket] 连续重连 ${this.reconnectAttempt} 次仍失败，停止重连（可切回页面或刷新触发重连）`,
      )
      return
    }
    const delay = backoffDelay(this.reconnectAttempt)
    this.reconnectAttempt += 1
    this.reconnectTimer = window.setTimeout(() => {
      this.reconnectTimer = null
      this.connect()
    }, delay)
  }

  private cancelReconnect() {
    if (this.reconnectTimer !== null) {
      clearTimeout(this.reconnectTimer)
      this.reconnectTimer = null
    }
  }

  /** 注册消息处理器：引用计数 +1 并确保已连接 */
  subscribe(handler: (data: any) => void) {
    this.messageHandlers.push(handler)
    this.refCount += 1
    // 订阅即连接，调用方不需要（也不应该）再手动 connect()
    this.connect()

    let released = false
    return () => {
      if (released) return
      released = true
      const index = this.messageHandlers.indexOf(handler)
      if (index > -1) this.messageHandlers.splice(index, 1)
      this.refCount = Math.max(0, this.refCount - 1)
      if (this.refCount === 0) {
        this.disconnect()
      }
    }
  }

  send(message: string) {
    if (this.ws?.readyState === WebSocket.OPEN) {
      this.ws.send(message)
    }
  }

  /** 完全断开（登出时也可显式调用） */
  disconnect() {
    this.refCount = 0
    this.intentionalDisconnect = true
    this.reconnectAttempt = 0
    this.cancelReconnect()
    this.connected.value = false
    wsConnected.value = false
    this.ws?.close()
    this.ws = null
  }
}

export const wsService = new WebSocketService()
export const wsConnected = ref(false)

export function useWebSocket(onMessage: (data: any) => void) {
  const handler = (data: any) => {
    onMessage(data)
    wsConnected.value = true
  }

  const unsubscribe = wsService.subscribe(handler)

  onUnmounted(() => {
    unsubscribe()
  })

  return {
    connect: () => wsService.connect(),
    disconnect: () => {
      unsubscribe()
    },
  }
}