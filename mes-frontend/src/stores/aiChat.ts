import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import { ElMessage } from 'element-plus'
import { notifyDataChanged, TOOL_DATA_DOMAIN, type DataDomain } from '@/utils/events'
import {
  type ConversationListItem,
  type ConversationDetail,
  type AgentStep,
  type AgentPlanStep,
  type AgentReport,
  type PendingConfirmation,
  listConversations,
  getConversation,
  createConversation,
  deleteConversation,
  addConversationMessage,
  runAgent,
} from '@/api/agent'
import { useUserStore } from '@/stores/user'
import { currentLocale, translate, withAiLanguage } from '@/i18n'

export const useAiChatStore = defineStore('aiChat', () => {
  const userStore = useUserStore()

  const userId = computed(() => userStore.userInfo?.username || 'default')
  const aiOnline = ref(true)
  let _pollTimer: ReturnType<typeof setInterval> | null = null
  const conversations = ref<ConversationListItem[]>([])
  const currentId = ref<string | null>(null)
  const messages = ref<MessageItem[]>([])
  const loading = ref(false)
  const loadingList = ref(false)

  /** 确保当前用户信息已加载（user_id 依赖 username，加载失败时回退 'default'） */
  async function ensureUser() {
    if (!userStore.userInfo && userStore.token) {
      try {
        await userStore.getUserInfo()
      } catch { /* 静默，回退 'default' */ }
    }
  }

  interface MessageItem {
    /** 本地稳定唯一标识：用于 v-for 的 :key，避免用数组下标导致的状态错位 */
    uid: string
    id?: number
    role: 'user' | 'assistant'
    content: string
    steps?: (AgentStep & { expanded?: boolean })[]
    plan?: AgentPlanStep[]
    report?: AgentReport | null
    pending?: PendingConfirmation[]
    intentLabel?: string
    timestamp: Date
    saved: boolean
  }

  /** 单调递增的消息序号，保证同一会话内的 uid 不重复 */
  let uidSeq = 0
  function nextUid(): string {
    uidSeq += 1
    return `m${uidSeq}`
  }

  const currentTitle = computed(() => {
    const c = conversations.value.find(c => c.id === currentId.value)
    return c?.title || ''
  })

  const isEmpty = computed(() => messages.value.length === 0)
  const messageCount = computed(() => messages.value.length)

  const aiBase = import.meta.env.VITE_AI_SERVICE_URL || '/ai'
  async function checkHealth(): Promise<boolean> {
    try {
      const { default: request } = await import('@/api')
      await request.get(`${aiBase}/api/v1/agent/tools`, { timeout: 3000 })
      aiOnline.value = true
      stopPolling()
      return true
    } catch {
      if (aiOnline.value) {
        aiOnline.value = false
        startPolling()
      }
      return false
    }
  }

  function startPolling() {
    stopPolling()
    _pollTimer = setInterval(checkHealth, 5000)
  }

  function stopPolling() {
    if (_pollTimer) { clearInterval(_pollTimer); _pollTimer = null }
  }

  async function loadList() {
    loadingList.value = true
    try {
      await ensureUser()
      conversations.value = await listConversations(userId.value)
    } catch { /* 静默 */ } finally {
      loadingList.value = false
    }
  }

  async function selectConversation(id: string) {
    if (id === currentId.value) return
    currentId.value = id
    messages.value = []
    try {
      const detail: ConversationDetail = await getConversation(id)
      messages.value = detail.messages.map(m => ({
        uid: nextUid(),
        id: m.id,
        role: m.role,
        content: m.content,
        steps: (m.steps || []).map(s => ({ ...s, expanded: false })),
        timestamp: new Date(m.created_at),
        saved: true,
      }))
    } catch {
      // 加载失败 — 保持空列表
    }
  }

  async function newChat(): Promise<string | null> {
    try {
      await ensureUser()
      const conv = await createConversation(userId.value, translate('新对话'))
      conversations.value.unshift(conv)
      await selectConversation(conv.id)
      return conv.id
    } catch {
      // 明确提示而非静默失败（AI 服务未启动时用户能看到原因）
      ElMessage.error(translate('AI 服务不可用，请确认 mes-ai-service 已启动'))
      return null
    }
  }

  async function sendMessage(text: string, context?: any): Promise<boolean> {
    if (!text.trim() || loading.value) return false

    const now = new Date()

    // 确保有当前对话
    if (!currentId.value) {
      const ok = await newChat()
      if (!ok) return false
    }

    const convId = currentId.value!

    // 添加用户消息
    const userMsg: MessageItem = { uid: nextUid(), role: 'user', content: text, timestamp: now, saved: false }
    messages.value.push(userMsg)

    // 保存用户消息到后端
    try {
      await addConversationMessage(convId, 'user', text, undefined, messages.value.length === 1)
      userMsg.saved = true
    } catch { /* 静默 */ }

    // 调用 Agent
    loading.value = true
    try {
      // 仅携带已持久化的历史消息（slice 已排除刚推送的当前用户消息）
      const history = messages.value
        .slice(0, -1)
        .filter(m => m.saved)
        .map(m => ({ role: m.role, content: m.content }))

      const res = await runAgent(withAiLanguage(text), history.slice(-10), context)

      aiOnline.value = true; stopPolling()

      const assistantMsg: MessageItem = {
        uid: nextUid(),
        role: 'assistant',
        content: res.success
          ? (res.content || translate('已完成'))
          : translate('执行失败：') + (res.content || translate('未知错误')),
        steps: (res.steps || []).map(s => ({ ...s, expanded: false })),
        plan: res.plan || [],
        report: res.report || null,
        pending: res.pending_confirmation || undefined,
        intentLabel: res.intent_label || undefined,
        timestamp: new Date(res.timestamp),
        saved: false,
      }
      messages.value.push(assistantMsg)

      // AI 写入型工具执行成功后广播数据变更，相关页面自动刷新
      const changedDomains = new Set<DataDomain>()
      ;(res.steps || []).forEach(s => {
        if (!s.result?.success) return
        const domain = TOOL_DATA_DOMAIN[s.tool]
        if (domain) changedDomains.add(domain)
      })
      changedDomains.forEach(d => notifyDataChanged(d, { source: 'ai' }))

      // 保存 AI 回复到后端
      try {
        await addConversationMessage(convId, 'assistant', assistantMsg.content, res.steps as AgentStep[])
        assistantMsg.saved = true
      } catch { /* 静默 */ }

      return true
    } catch (e: any) {
      // 区分“服务真的不可达”与“服务已响应但请求失败（如 4xx/5xx）”：
      // 只有无响应或网关 502/503/504 才提示未连接，其余错误透出真实原因，
      // 避免一次业务校验失败被误报为“AI 服务未连接”并错误置离线。
      const status: number | undefined = e?.response?.status
      const respData = e?.response?.data
      const unreachable = respData === undefined || status === 502 || status === 503 || status === 504
      if (unreachable) {
        aiOnline.value = false
        startPolling()
      } else {
        void checkHealth()
      }
      let detail = ''
      if (respData && typeof respData === 'object') {
        const d = (respData as any).detail
        if (typeof d === 'string') detail = d
        else if (Array.isArray(d)) {
          const sep = currentLocale() === 'en-US' ? '; ' : '；'
          detail = d.map((x: any) => (typeof x === 'string' ? x : x?.msg || '')).filter(Boolean).join(sep)
        }
        detail = detail || (respData as any).message || (respData as any).msg || ''
      }
      detail = detail || e?.message || ''
      const content = unreachable
        ? `**${translate('AI 服务未连接')}**\n\n${translate('请确认 mes-ai-service 已启动（默认端口 8087）后点击右上角重试。')}\n\n\`\`\`bash\ncd mes-ai-service && python -m src.main\n\`\`\``
        : `**${translate('AI 请求失败')}**${status ? translate('（HTTP {status}）', { status }) : ''}\n\n${detail || translate('AI 服务返回异常，请稍后重试。')}`
      const errorMsg: MessageItem = {
        uid: nextUid(),
        role: 'assistant',
        content,
        timestamp: new Date(),
        saved: false,
      }
      messages.value.push(errorMsg)
      return false
    } finally {
      loading.value = false
      // 刷新列表以更新标题/时间
      loadList()
    }
  }

  async function removeConversation(id: string) {
    try {
      await deleteConversation(id)
      conversations.value = conversations.value.filter(c => c.id !== id)
      if (currentId.value === id) {
        currentId.value = null
        messages.value = []
      }
    } catch { /* 静默 */ }
  }

  async function clearMessages() {
    // 清空消息但保留当前对话（继续发送会回到同一对话），避免每次清空都新建一条记录
    messages.value = []
    if (!currentId.value) {
      const ok = await newChat()
      if (!ok) {
        currentId.value = null
      }
    }
  }

  /** 用户点击确认待执行操作：携带待确认令牌，由服务端校验后执行 */
  async function confirmPending(actions: PendingConfirmation[]): Promise<boolean> {
    if (!actions?.length || loading.value) return false
    loading.value = true
    try {
      const history = messages.value
        .slice(-10)
        .filter(m => m.saved)
        .map(m => ({ role: m.role, content: m.content }))
      const res = await runAgent(withAiLanguage(translate('确认执行已审批操作')), history, undefined, actions)
      const assistantMsg: MessageItem = {
        uid: nextUid(),
        role: 'assistant',
        content: res.success
          ? (res.content || translate('操作已执行'))
          : translate('执行失败：') + (res.content || translate('未知错误')),
        steps: (res.steps || []).map(s => ({ ...s, expanded: false })),
        timestamp: new Date(res.timestamp || Date.now()),
        saved: false,
      }
      messages.value.push(assistantMsg)
      const changedDomains = new Set<DataDomain>()
      ;(res.steps || []).forEach(s => {
        const result = (s.result || {}) as Record<string, unknown>
        if (!result.success) return
        const domain = TOOL_DATA_DOMAIN[s.tool]
        if (domain) changedDomains.add(domain)
      })
      changedDomains.forEach(d => notifyDataChanged(d, { source: 'ai' }))
      if (currentId.value) {
        try {
          await addConversationMessage(currentId.value, 'assistant', assistantMsg.content, res.steps as AgentStep[])
          assistantMsg.saved = true
        } catch { /* 静默 */ }
      }
      return true
    } catch {
      ElMessage.error(translate('确认操作执行失败，请稍后重试'))
      return false
    } finally {
      loading.value = false
    }
  }

  /** 登出/切换用户时彻底清理 AI 会话状态，避免跨用户泄露对话内容 */
  function reset() {
    stopPolling()
    conversations.value = []
    currentId.value = null
    messages.value = []
    loading.value = false
    loadingList.value = false
    aiOnline.value = true
  }

  return {
    conversations,
    currentId,
    messages,
    loading,
    loadingList,
    aiOnline,
    currentTitle,
    isEmpty,
    messageCount,
    checkHealth,
    loadList,
    selectConversation,
    newChat,
    sendMessage,
    confirmPending,
    removeConversation,
    clearMessages,
    reset,
  }
})
