<template>
  <div class="dashboard">
    <!-- ===== 欢迎栏（紧凑单行） ===== -->
    <div class="dashboard-header">
      <div class="welcome-section">
        <h1 class="welcome-title">
          <span class="welcome-greet">{{ $t(greeting) }}{{ locale === 'en-US' ? ', ' : '，' }}<span class="username">{{ userStore.userInfo?.username || $t('管理员') }}</span></span>
          <span class="welcome-time"><el-icon><Timer /></el-icon>{{ currentDate }} · {{ currentTime }}</span>
        </h1>
      </div>
      <div class="header-actions">
        <el-button class="ai-glow-btn" :loading="aiLoading" @click="generateInsight(true)">
          <el-icon><MagicStick /></el-icon>
          {{ aiLoading ? $t('AI 分析中') : $t('AI 洞察') }}
        </el-button>
        <el-tooltip :content="$t('刷新工作台数据')" placement="bottom">
          <el-button circle class="refresh-btn" :loading="loading" :aria-label="$t('刷新工作台数据')" @click="refresh">
            <el-icon><Refresh /></el-icon>
          </el-button>
        </el-tooltip>
      </div>
    </div>

    <el-alert v-if="error" :title="error" type="error" show-icon closable class="mb-4" @close="error = ''" />

    <!-- ===== 系统健康监控条（单行紧凑） ===== -->
    <div class="sys-health-panel">
      <span class="sys-health-title">
        <el-icon><Cpu /></el-icon>
        {{ $t('系统') }}
      </span>
      <div class="sys-health-grid">
        <div
          v-for="svc in services"
          :key="svc.key"
          class="svc-chip"
          :class="`svc-${svc.status}`"
          :title="`${$t(svc.name)} · ${svc.latency >= 0 ? svc.latency + 'ms' : $t(svc.note)}`"
        >
          <span class="svc-dot"></span>
          <span class="svc-name">{{ $t(svc.name) }}</span>
          <span class="svc-latency">{{ svc.latency >= 0 ? svc.latency + 'ms' : '--' }}</span>
        </div>
      </div>
      <span class="sys-health-meta">
        <span class="health-summary"><i class="hd-dot ok"></i>{{ onlineServices }}/{{ services.length }}</span>
        <span class="health-summary avg-latency">
          <el-icon><Timer /></el-icon>{{ avgLatency }}ms
        </span>
      </span>
    </div>

    <!-- ===== 主体：左列(统计+AI洞察) / 右列 3D 孪生 ===== -->
    <div class="main-grid">
      <div class="left-col">
        <!-- 统计卡片 2x2 -->
        <div class="stats-grid">
          <template v-if="loading && !devices.length">
            <div v-for="i in 4" :key="i" class="stat-skeleton">
              <el-skeleton animated>
                <template #template>
                  <el-skeleton-item variant="rect" style="height: 86px; border-radius: var(--radius-lg)" />
                </template>
              </el-skeleton>
            </div>
          </template>
          <template v-else>
            <div
              v-for="(stat, index) in stats"
              :key="stat.label"
              class="stat-card"
              :class="`stat-theme-${stat.theme}`"
              :title="stat.hint"
              :style="{ animationDelay: `${index * 0.06}s` }"
            >
              <div class="stat-glow"></div>
              <div class="stat-icon">
                <el-icon :size="17"><component :is="stat.iconComp" /></el-icon>
              </div>
              <div class="stat-content">
                <div class="stat-value">{{ displayValue(index) }}</div>
                <div class="stat-label">{{ stat.label }}</div>
                <div class="stat-hint">{{ stat.hint }}</div>
              </div>
            </div>
          </template>
        </div>

        <!-- AI 智能洞察 -->
        <div class="ai-insight-panel" :class="[`ai-status-${aiStatus}`, { 'is-loading': aiLoading, 'has-content': !!aiContent }]">
          <div class="ai-insight-head">
            <div class="ai-insight-brand">
              <span class="ai-mark"><el-icon :size="15"><MagicStick /></el-icon></span>
              <span class="ai-insight-title">{{ $t('AI 生产智能洞察') }}</span>
              <span class="ai-status-pill" :class="aiStatus" :title="aiMetaTitle"><i></i>{{ aiStatusLabel }}</span>
            </div>
            <div class="ai-insight-actions">
              <button
                type="button"
                class="ai-copy-btn"
                :disabled="aiLoading || typing || !insightItems.length"
                :aria-label="$t('复制 AI 洞察')"
                :title="$t('复制 AI 洞察')"
                @click="copyInsight"
              >
                <el-icon :size="13"><CopyDocument /></el-icon>
              </button>
              <span class="ai-auto-wrap" :title="$t('数据加载完成后自动生成 AI 洞察')">
                <span class="ai-auto-label">{{ $t('自动') }}</span>
                <el-switch v-model="autoInsight" size="small" :aria-label="$t('自动生成 AI 洞察')" />
              </span>
            </div>
          </div>
          <div class="ai-insight-body">
            <div v-if="aiLoading" class="ai-thinking">
              <div class="ai-thinking-head">
                <span class="ai-thinking-pulse"></span>
                <span>{{ $t('AI 正在分析实时生产数据…') }}</span>
              </div>
              <div class="ai-skeleton">
                <div v-for="i in 3" :key="i" class="ai-skeleton-row">
                  <span class="sk-line w35"></span>
                  <span class="sk-line w90"></span>
                </div>
              </div>
            </div>
            <template v-else-if="aiContent">
              <!-- 打字机阶段 -->
              <div v-if="typing" class="ai-insight-text">
                <span v-html="renderInsight"></span><span class="type-cursor">▍</span>
              </div>
              <!-- 完成阶段：简洁要点列表 -->
              <div v-else class="insight-list">
                <div
                  v-for="(item, i) in insightItems"
                  :key="i"
                  class="insight-row"
                  :title="item.text"
                >
                  <div class="ir-head">
                    <span class="ir-dot" :class="`tone-${item.theme}`"></span>
                    <span class="ir-title">{{ item.title }}</span>
                  </div>
                  <p class="ir-text">{{ item.text }}</p>
                </div>
              </div>
            </template>
            <div v-else class="ai-empty">
              <div class="ai-empty-head">
                <span class="ai-empty-title">{{ aiStatus === 'offline' ? $t('AI 服务暂不可用') : $t('选择分析方向，立即生成洞察') }}</span>
                <span class="ai-empty-sub">
                  {{ aiStatus === 'offline'
                    ? $t('请确认 AI 服务已启动，或稍后重新尝试')
                    : $t('基于当前 {devices} 台设备与 {online}/{total} 项系统服务实时数据', { devices: devices.length, online: onlineServices, total: services.length }) }}
                </span>
              </div>
              <div class="ai-suggest-list">
                <button
                  v-for="s in suggestionCards"
                  :key="s.title"
                  type="button"
                  class="ai-suggest"
                  :disabled="aiLoading"
                  @click="askInsight(s.prompt, true)"
                >
                  <span class="ai-suggest-icon" :class="s.theme"><el-icon><component :is="s.icon" /></el-icon></span>
                  <span class="ai-suggest-body">
                    <b>{{ s.title }}</b>
                    <small>{{ s.text }}</small>
                  </span>
                  <el-icon class="ai-suggest-go"><ArrowRight /></el-icon>
                </button>
              </div>
              <button v-if="aiStatus === 'offline'" type="button" class="ai-retry-btn" @click="generateInsight(true)">
                {{ $t('重新尝试连接') }}
              </button>
            </div>
          </div>

          <!-- 底部：快捷追问 + 自定义提问 -->
          <div class="ai-insight-foot">
            <div class="aif-row">
              <div v-if="aiContent && !aiLoading && !typing" class="aif-quick">
                <span class="aif-quick-label">{{ $t('追问') }}</span>
                <button
                  v-for="q in followUps"
                  :key="q.text"
                  type="button"
                  class="quick-chip"
                  @click="quickAsk(q.text)"
                >
                  {{ q.text }}
                </button>
              </div>
              <div class="aif-meta">
                <span class="aif-model">{{ AI_MODEL }}</span>
                <span v-if="lastInsightAt" class="aif-time">{{ lastInsightAt }}</span>
              </div>
            </div>
            <div class="ai-ask-bar">
              <el-icon class="ai-ask-icon"><ChatDotRound /></el-icon>
              <input
                v-model="askText"
                class="ai-ask-input"
                type="text"
                maxlength="80"
                :disabled="aiLoading || typing"
                :placeholder="$t('继续追问 AI，如：分析 DEV-003 温度异常')"
                @keydown.enter.prevent="submitAsk"
              />
              <button
                type="button"
                class="ai-ask-send"
                :disabled="aiLoading || typing || !askText.trim()"
                :aria-label="$t('发送问题')"
                @click="submitAsk"
              >
                <el-icon><Promotion /></el-icon>
              </button>
            </div>
          </div>
        </div>
      </div>

      <!-- 3D 工厂总览（孪生 + 趋势 + 状态分布三合一） -->
      <div class="right-col">
        <FactoryTwin :devices="devices" :trend-option="productionChart" :status-option="statusChart" :loading="loading" />
      </div>
    </div>

    <!-- ===== 设备状态监控（紧凑横排） ===== -->
    <div class="device-section">
      <div class="section-header">
        <span class="section-title">
          <el-icon><Monitor /></el-icon>
          {{ $t('设备状态监控') }}
        </span>
        <div class="section-actions">
          <div class="device-summary">
            <span class="summary-item online"><span class="summary-dot"></span>{{ $t('{n} 运行中', { n: onlineCount }) }}</span>
            <span class="summary-item idle"><span class="summary-dot"></span>{{ $t('{n} 空闲', { n: idleCount }) }}</span>
            <span class="summary-item alarm"><span class="summary-dot"></span>{{ $t('{n} 告警', { n: alarmCount }) }}</span>
            <span class="summary-item maintenance"><span class="summary-dot"></span>{{ $t('{n} 维护中', { n: maintenanceCount }) }}</span>
          </div>
          <router-link class="more-link" to="/device">
            {{ $t('查看全部') }} <el-icon :size="12"><ArrowRight /></el-icon>
          </router-link>
        </div>
      </div>
      <div class="device-strip-wrap" :class="{ 'can-left': stripCanLeft, 'can-right': stripCanRight }">
        <button
          v-if="stripCanLeft"
          type="button"
          class="strip-nav strip-nav--left"
          :aria-label="$t('向左滚动设备列表')"
          @click="scrollDeviceStrip(-1)"
        >
          <el-icon><ArrowLeft /></el-icon>
        </button>
        <div
          ref="deviceStripRef"
          class="device-strip"
          @scroll.passive="updateStripScrollState"
          @wheel="handleStripWheel"
        >
          <template v-if="loading && !devices.length">
            <div v-for="i in 8" :key="i" class="device-skeleton">
              <el-skeleton animated>
                <template #template>
                  <el-skeleton-item variant="rect" style="height: 64px; border-radius: var(--radius-md)" />
                </template>
              </el-skeleton>
            </div>
          </template>
          <template v-else-if="devices.length">
            <div
              v-for="(device, index) in devices.slice(0, 10)"
              :key="device.id || index"
              class="mini-device"
              :class="`md-${(device.status || 'offline').toLowerCase()}`"
              :title="$t('{name}（{code}）· {status} · 点击查看详情', { name: device.deviceName || device.deviceCode || $t('设备'), code: device.deviceCode || '-', status: statusText(device.status) })"
              :style="{ animationDelay: `${index * 0.04}s` }"
              @click="goDevice(device)"
            >
              <span class="md-dot"></span>
              <div class="md-body">
                <div class="md-name">{{ device.deviceName || device.deviceCode || $t('设备{n}', { n: index + 1 }) }}</div>
                <div class="md-meta">
                  <span class="md-temp" :class="{ over: isTempOver(device.temperature) }">{{ fmtTemp(device.temperature) }}</span>
                  <span class="md-util">{{ Math.round(device.speed || 0) }}rpm</span>
                </div>
              </div>
              <span class="md-status">{{ statusText(device.status) }}</span>
            </div>
          </template>
          <div v-else class="empty-state">
            <el-icon :size="40"><Monitor /></el-icon>
            <span>{{ $t('暂无设备数据') }}</span>
          </div>
        </div>
        <button
          v-if="stripCanRight"
          type="button"
          class="strip-nav strip-nav--right"
          :aria-label="$t('向右滚动设备列表')"
          @click="scrollDeviceStrip(1)"
        >
          <el-icon><ArrowRight /></el-icon>
        </button>
        <div v-if="stripScrollable" class="strip-progress" aria-hidden="true">
          <span class="strip-progress-thumb" :style="stripThumbStyle"></span>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted, onUnmounted, watch, nextTick } from 'vue'
import { useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { getDeviceStatus, toList } from '@/api/dashboard'
import { llmChat } from '@/api/services'
import { pickPrompt, withAiLanguage } from '@/i18n'
import { useUserStore } from '@/stores/user'
import { useThemeStore } from '@/stores/theme'
import { useSettingsStore } from '@/stores/settings'
import { useChartTheme } from '@/composables/useChartTheme'
import { wsService } from '@/utils/websocket'
import FactoryTwin from '@/components/dashboard/FactoryTwin.vue'
import { Refresh, Monitor, ArrowRight, ArrowLeft, MagicStick, Cpu, Timer, CircleCheck, VideoPause, Warning, WarningFilled, DataAnalysis, TrendCharts, ChatDotRound, Promotion, CopyDocument } from '@element-plus/icons-vue'
import { renderSafeMarkdown } from '@/utils/markdown'
import { ElMessage } from 'element-plus'

const router = useRouter()
const { t, locale } = useI18n()
const themeStore = useThemeStore()
const chartTheme = useChartTheme()
const userStore = useUserStore()
const settingsStore = useSettingsStore()
const settings = settingsStore.settings

const statusText = (s: string) =>
  ({
    ONLINE: t('运行中'),
    OFFLINE: t('空闲'),
    ALARM: t('告警'),
    MAINTENANCE: t('维护'),
  } as Record<string, string>)[s] || t('空闲')

const goDevice = (d: any) => {
  router.push({ path: '/device', query: { device: d.deviceCode || d.deviceName } })
}

const loading = ref(false)
const error = ref('')
const currentTime = ref('')
const currentDate = ref('')
const greeting = ref('你好')
const devices = ref<any[]>([])

/* ===== 设备横向滚动：隐藏原生滚动条，改用箭头按钮 + 细进度指示 ===== */
const deviceStripRef = ref<HTMLElement | null>(null)
const stripScrollable = ref(false)
const stripCanLeft = ref(false)
const stripCanRight = ref(false)
const stripThumb = ref({ width: 0, left: 0 })
const stripThumbStyle = computed(() => ({
  width: `${stripThumb.value.width}%`,
  left: `${stripThumb.value.left}%`,
}))

const updateStripScrollState = () => {
  const el = deviceStripRef.value
  if (!el) return
  const max = el.scrollWidth - el.clientWidth
  stripScrollable.value = max > 4
  stripCanLeft.value = el.scrollLeft > 4
  stripCanRight.value = el.scrollLeft < max - 4
  if (!stripScrollable.value) {
    stripThumb.value = { width: 0, left: 0 }
    return
  }
  const widthPct = Math.min(100, Math.max(14, (el.clientWidth / el.scrollWidth) * 100))
  const maxLeft = 100 - widthPct
  const ratio = max > 0 ? Math.min(1, Math.max(0, el.scrollLeft / max)) : 0
  stripThumb.value = { width: widthPct, left: ratio * maxLeft }
}

const scrollDeviceStrip = (direction: number) => {
  const el = deviceStripRef.value
  if (!el) return
  const step = Math.max(220, Math.round(el.clientWidth * 0.72))
  el.scrollBy({ left: direction * step, behavior: 'smooth' })
}

const handleStripWheel = (e: WheelEvent) => {
  const el = deviceStripRef.value
  if (!el || el.scrollWidth <= el.clientWidth + 4) return
  if (Math.abs(e.deltaX) > Math.abs(e.deltaY)) return
  e.preventDefault()
  el.scrollLeft += e.deltaY
}

watch(
  () => [devices.value.length, loading.value] as const,
  () => nextTick(updateStripScrollState),
  { immediate: true }
)

/* ===== 统计与图表 ===== */
const onlineCount = computed(() => devices.value.filter(d => d.status === 'ONLINE').length)
const idleCount = computed(() => devices.value.filter(d => d.status === 'OFFLINE').length)
const alarmCount = computed(() => devices.value.filter(d => d.status === 'ALARM').length)
const maintenanceCount = computed(() => devices.value.filter(d => d.status === 'MAINTENANCE').length)
const runRate = computed(() => (devices.value.length ? Math.round((onlineCount.value / devices.value.length) * 100) : 0))

/* ===== 数字滚动动画 ===== */
const animatedValues = ref<number[]>([0, 0, 0, 0])
const targetValues = computed<number[]>(() => [
  devices.value.length, onlineCount.value, idleCount.value, alarmCount.value + maintenanceCount.value,
])
let countTimer: number | null = null

const displayValue = (i: number) => Math.round(animatedValues.value[i])

/** 数字滚动动画：从当前显示值平滑过渡到目标值（setInterval 驱动，后台节流也不卡死） */
const runCountUp = () => {
  if (countTimer) clearInterval(countTimer)
  const start = [...animatedValues.value]
  const end = targetValues.value
  const t0 = performance.now()
  const dur = 500
  countTimer = window.setInterval(() => {
    const p = Math.min(1, (performance.now() - t0) / dur)
    const ease = 1 - Math.pow(1 - p, 3)
    animatedValues.value = start.map((s, i) => s + (end[i] - s) * ease)
    if (p >= 1) {
      animatedValues.value = [...end]
      if (countTimer) clearInterval(countTimer)
      countTimer = null
    }
  }, 16)
}

/* ===== 系统健康检查 ===== */
interface SvcStatus {
  key: string
  name: string
  port: string
  url: string
  status: 'up' | 'down' | 'unknown'
  latency: number
  note: string
}

const services = ref<SvcStatus[]>([
  { key: 'gateway', name: 'API 网关', port: '9090', url: '/actuator/health', status: 'unknown', latency: -1, note: '检测中' },
  { key: 'auth', name: '认证服务', port: '8081', url: '/actuator/health', status: 'unknown', latency: -1, note: '检测中' },
  { key: 'workorder', name: '工单服务', port: '8082', url: '/actuator/health', status: 'unknown', latency: -1, note: '检测中' },
  { key: 'process', name: '工艺服务', port: '8083', url: '/actuator/health', status: 'unknown', latency: -1, note: '检测中' },
  { key: 'quality', name: '质量服务', port: '8084', url: '/actuator/health', status: 'unknown', latency: -1, note: '检测中' },
  { key: 'dashboard', name: '看板服务', port: '8085', url: '/actuator/health', status: 'unknown', latency: -1, note: '检测中' },
  { key: 'ai', name: 'AI 服务', port: '8087', url: '/api/ai/api/v1/health', status: 'unknown', latency: -1, note: '检测中' },
])

const onlineServices = computed(() => services.value.filter(s => s.status === 'up').length)
const avgLatency = computed(() => {
  const up = services.value.filter(s => s.latency >= 0)
  if (!up.length) return '--'
  return Math.round(up.reduce((a, b) => a + b.latency, 0) / up.length)
})

const probeService = async (svc: SvcStatus) => {
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), 4000)
  const t0 = performance.now()
  try {
    const resp = await fetch(svc.url, { signal: controller.signal, cache: 'no-store' })
    const ms = Math.round(performance.now() - t0)
    if (resp.ok) {
      svc.status = 'up'
      svc.latency = ms
      svc.note = `${ms}ms`
    } else {
      svc.status = 'down'
      svc.latency = -1
      svc.note = `HTTP ${resp.status}`
    }
  } catch {
    svc.status = 'down'
    svc.latency = -1
    svc.note = '不可达'
  } finally {
    clearTimeout(timer)
  }
}

const probeAllServices = () => Promise.all(services.value.map(probeService))

/* ===== AI 智能洞察 ===== */
const aiContent = ref('')
const aiLoading = ref(false)
const aiStatus = ref<'idle' | 'loading' | 'online' | 'offline'>('idle')
const aiStatusLabel = computed(() => {
  const map: Record<'idle' | 'loading' | 'online' | 'offline', string> = {
    idle: '待分析',
    loading: '分析中',
    online: '在线',
    offline: '未连接',
  }
  return t(map[aiStatus.value])
})
const autoInsight = ref(true)
const typing = ref(false)
const typedLen = ref(0)
const askText = ref('')
let typeTimer: number | null = null

const submitAsk = () => {
  const text = askText.value.trim()
  if (!text || aiLoading.value || typing.value) return
  askText.value = ''
  const prompt = pickPrompt(
    `请基于当前数据回答：${text}。回答简洁明了，控制在 120 字以内。`,
    `Answer based on the current data: ${text}. Be concise, within 80 words.`,
  )
  askInsight(prompt, true)
}

const suggestionCards = computed(() => [
  {
    title: t('生产状态总览'),
    text: t('分析设备运行、空闲与异常分布'),
    prompt: pickPrompt(
      '请分析当前生产状态，指出需要重点关注的设备与问题',
      'Analyze the current production status and point out devices and issues that need attention.',
    ),
    icon: DataAnalysis,
    theme: 'primary',
  },
  {
    title: t('告警与维护处置'),
    text: t('梳理告警及维护设备，给出处置优先级'),
    prompt: pickPrompt(
      '请分析当前告警与维护设备，按优先级给出处置建议',
      'Analyze current alarming and maintenance devices and suggest handling priorities.',
    ),
    icon: WarningFilled,
    theme: 'warning',
  },
  {
    title: t('产能与效率洞察'),
    text: t('评估设备利用率并定位瓶颈'),
    prompt: pickPrompt(
      '请评估当前产线设备利用率与产能瓶颈，并给出改进建议',
      'Evaluate current equipment utilization and capacity bottlenecks, and give improvement suggestions.',
    ),
    icon: TrendCharts,
    theme: 'cyan',
  },
])

const renderedContent = computed(() => renderSafeMarkdown(aiContent.value || ''))
const renderInsight = computed(() => {
  // 打字机：按字符截断渲染（不破坏已渲染 markdown 的稳定性，超过已打字数后整体渲染）
  if (typedLen.value < aiContent.value.length) {
    const slice = aiContent.value.slice(0, typedLen.value)
    return renderSafeMarkdown(slice)
  }
  return renderedContent.value
})

const startTyping = (text: string) => {
  typedLen.value = 0
  typing.value = true
  if (typeTimer) clearInterval(typeTimer)
  typeTimer = window.setInterval(() => {
    typedLen.value += 3
    if (typedLen.value >= text.length) {
      typedLen.value = text.length
      typing.value = false
      if (typeTimer) clearInterval(typeTimer)
      typeTimer = null
    }
  }, 24)
}

/* ===== 洞察要点解析（按风险程度着色，中性为主） ===== */
const INSIGHT_STYLE: { match: RegExp; theme: string; label: string }[] = [
  { match: /健康|风险|温度|过热|故障|health|risk|temperature|overheat|fault/i, theme: 'danger', label: '设备健康风险' },
  { match: /告警|异常|alarm|anomaly|alert/i, theme: 'warning', label: '告警与异常' },
  { match: /产能|瓶颈|效率|利用|产量|速度|capacity|bottleneck|efficiency|utilization|speed/i, theme: 'neutral', label: '产能与效率' },
  { match: /维护|趋势|预测|改进|maintenance|trend|forecast|improve/i, theme: 'neutral', label: '维护与改进建议' },
]

const cleanInsightText = (text: string) =>
  text
    .replace(/\r/g, '')
    .replace(/^\s{0,3}#{1,6}\s+/gm, '')
    .replace(/\*\*/g, '')
    .replace(/^\s*[-*•]\s+/gm, '')
    .replace(/^\s*\d+[.)、]\s+/gm, '')
    .replace(/^\s*[/:：]\s*/, '')
    .trim()

const makeInsightItem = (title: string, text: string) => {
  const raw = cleanInsightText(text)
  // 识别「标题：正文」结构，生成语义化标题；否则按内容归类为业务要点标题
  let displayTitle = t(title.replace(/^[\s:：]+/, '').trim())
  let body = raw
  let hasCustomTitle = false
  const m = raw.match(/^([^：:\n]{2,40})[：:]\s*([\s\S]+)$/)
  if (m) {
    const head = m[1].replace(/^洞察[一二三四五六七八九十]+[\s：:]*/, '').replace(/^[\s\-*•]+/, '').trim()
    const rest = m[2].trim()
    if (head && rest) {
      displayTitle = head
      body = rest
      hasCustomTitle = true
    }
  }
  const found = INSIGHT_STYLE.find(x => x.match.test(displayTitle + ' ' + body))
  if (!hasCustomTitle && (!displayTitle || /^洞察[一二三四五六七八九十]+$/.test(displayTitle))) {
    displayTitle = t(found?.label || '生产要点')
  }
  return {
    title: displayTitle,
    text: body,
    theme: found?.theme ?? 'neutral',
  }
}

const insightItems = computed(() => {
  const text = aiContent.value || ''
  const items: { title: string; text: string; theme: string }[] = []
  const pushItem = (title: string, seg: string) => {
    if (!seg.trim()) return
    const item = makeInsightItem(title, seg)
    // 过滤模型输出中仅含标点/换行的空段落（避免出现空白洞察卡片）
    if (!item.text || !/[\u4e00-\u9fa5A-Za-z0-9]/.test(item.text)) return
    items.push(item)
  }
  const re = /洞察[一二三四五六七八九十]+/g
  let lastIdx = 0
  let lastTitle = '智能洞察'
  let m: RegExpExecArray | null
  let matchedMarker = false
  while ((m = re.exec(text)) !== null) {
    matchedMarker = true
    if (m.index > lastIdx) pushItem(lastTitle, text.slice(lastIdx, m.index))
    lastTitle = m[0]
    lastIdx = re.lastIndex
  }
  if (matchedMarker) {
    if (lastIdx < text.length) pushItem(lastTitle, text.slice(lastIdx))
    return items
  }
  // 英文 / 无中文小标题输出：按行解析为要点（支持 "1. Title: text" 编号列表）
  const cleaned = cleanInsightText(text)
  if (cleaned) {
    const lines = cleaned
      .split(/\n+/)
      .map((line) => line.trim())
      .filter((line) => /[\u4e00-\u9fa5A-Za-z0-9]/.test(line))
    if (lines.length > 1) {
      lines.forEach((line) => pushItem('', line))
    } else {
      pushItem('智能洞察', text)
    }
  }
  return items
})

/* ===== AI 洞察请求（共享上下文构建 + 耗时记录） ===== */
const lastInsightAt = ref('')
const insightMs = ref(0)
const AI_MODEL = 'glm-4-flash'
const aiMetaTitle = computed(() => {
  const parts = [t('模型 {model}', { model: AI_MODEL })]
  if (lastInsightAt.value) parts.push(t('最近洞察 {time}', { time: lastInsightAt.value }))
  if (insightMs.value) parts.push(t('耗时 {n}ms', { n: insightMs.value }))
  return parts.join(' · ')
})

const buildInsightContext = () => {
  const svcSummary = services.value
    .map((s) => `${t(s.name)}(${s.status === 'up' ? t('在线') : s.status === 'down' ? t('离线') : t('未知')}${s.latency >= 0 ? '/' + s.latency + 'ms' : ''})`)
    .join(', ')
  return {
    page: t('工作台'),
    services: svcSummary,
    counts: {
      total: devices.value.length,
      online: onlineCount.value,
      idle: idleCount.value,
      alarm: alarmCount.value,
      maintenance: maintenanceCount.value,
    },
    devices: devices.value.slice(0, 8).map(d => ({
      code: d.deviceCode,
      status: d.status,
      temperature: d.temperature,
      speed: d.speed,
    })),
  }
}

const askInsight = async (message: string, manual = false) => {
  if (aiLoading.value) return
  aiLoading.value = true
  aiStatus.value = 'loading'
  const t0 = performance.now()
  try {
    const res = await llmChat({
      message: withAiLanguage(message),
      context: buildInsightContext(),
      history: [],
    })
    if (res && res.success && res.content) {
      aiContent.value = res.content
      aiStatus.value = 'online'
      lastInsightAt.value = new Date().toLocaleTimeString(locale.value === 'en-US' ? 'en-US' : 'zh-CN', { hour: '2-digit', minute: '2-digit' })
      insightMs.value = Math.round(performance.now() - t0)
      startTyping(res.content)
    } else {
      aiStatus.value = 'offline'
      aiContent.value = ''
    }
  } catch (e: any) {
    aiStatus.value = 'offline'
    aiContent.value = ''
    if (manual) {
      error.value = t('AI 洞察生成失败：{msg}', { msg: e?.message || t('AI 服务未连接') })
    }
  } finally {
    aiLoading.value = false
  }
}

const DEFAULT_INSIGHT_PROMPT_ZH = '你是虚拟路径的生产总监 AI。请基于上方数据生成 3 条简短的生产洞察（每条不超过 45 字），用「洞察一 / 洞察二 / 洞察三」开头，关注：设备健康风险、产能利用瓶颈、告警处置优先级。直接输出结论，不要客套。'
const DEFAULT_INSIGHT_PROMPT_EN = 'You are the AI production director for Virtual Path MES. Based on the data above, generate 3 concise production insights (each within 28 words), one per line in the format "Number. Title: Insight text", focusing on: equipment health risks, capacity bottlenecks, and alarm handling priorities. Output only the conclusions, no pleasantries.'

const generateInsight = (manual = false) =>
  askInsight(pickPrompt(DEFAULT_INSIGHT_PROMPT_ZH, DEFAULT_INSIGHT_PROMPT_EN), manual)

const copyInsight = async () => {
  if (aiLoading.value || typing.value || !insightItems.value.length) return
  const plain = insightItems.value
    .map((item) => (item.title ? `${item.title}: ${item.text}` : item.text))
    .join('\n')
  try {
    await navigator.clipboard.writeText(plain)
    ElMessage.success(t('已复制 AI 洞察'))
  } catch {
    ElMessage.error(t('复制失败'))
  }
}

/** 快捷追问（基于当前实时数据动态生成） */
const followUps = computed(() => {
  const list: { text: string }[] = []
  const alarmDevs = devices.value.filter(d => d.status === 'ALARM').slice(0, 2)
  if (alarmDevs.length) {
    list.push({ text: t('深入分析 {code}', { code: alarmDevs[0].deviceCode }) })
  }
  const hot = devices.value.filter(d => (d.temperature ?? 0) > 80).slice(0, 2)
  if (hot.length) {
    list.push({ text: t('{code} 温度过高怎么办', { code: hot[0].deviceCode }) })
  }
  if (!list.length) {
    list.push({ text: t('生成本周生产总结') })
    list.push({ text: t('分析产线产能瓶颈') })
  }
  return list.slice(0, 2)
})

const quickAsk = (text: string) => {
  const prompt = pickPrompt(
    `请基于当前数据回答：${text}。回答简洁，不超过 80 字。`,
    `Answer based on the current data: ${text}. Be concise, within 60 words.`,
  )
  askInsight(prompt, true)
}

/* ===== 统计与图表 ===== */
interface Stat {
  label: string
  value: number
  hint: string
  iconComp: any
  theme: 'primary' | 'success' | 'warning' | 'info'
}

const stats = computed<Stat[]>(() => [
  { label: t('设备总数'), value: devices.value.length, hint: t('状态实时同步'), iconComp: Monitor, theme: 'primary' },
  { label: t('运行中'), value: onlineCount.value, hint: t('运行率 {n}%', { n: runRate.value }), iconComp: CircleCheck, theme: 'success' },
  { label: t('空闲待机'), value: idleCount.value, hint: t('可随时安排排产'), iconComp: VideoPause, theme: 'info' },
  {
    label: t('异常设备'),
    value: alarmCount.value + maintenanceCount.value,
    hint: t('告警 {alarm} · 维护 {maintenance}', { alarm: alarmCount.value, maintenance: maintenanceCount.value }),
    iconComp: Warning,
    theme: 'warning',
  },
])

const productionChart = ref({})
const statusChart = ref({})

const statusMap: Record<string, string> = {
  ONLINE: '运行中', OFFLINE: '空闲', ALARM: '告警', MAINTENANCE: '维护中'
}
const chartColors: Record<string, string> = {
  ONLINE: '#10b981', OFFLINE: '#06b6d4', ALARM: '#ef4444', MAINTENANCE: '#f59e0b'
}


const fmtTemp = (t: any) => {
  if (t === null || t === undefined || Number.isNaN(Number(t))) return '--'
  return `${Math.round(Number(t))}°C`
}
const isTempOver = (t: any) => {
  const n = Number(t)
  const limit = Number(settings.tempThreshold) || 70
  return t !== null && t !== undefined && Number.isFinite(n) && n > limit
}

const updateTime = () => {
  const now = new Date()
  const hour = now.getHours()
  greeting.value =
    hour < 6 ? '夜深了' : hour < 12 ? '早上好' : hour < 14 ? '中午好' : hour < 18 ? '下午好' : hour < 23 ? '晚上好' : '夜深了'
  const loc = locale.value === 'en-US' ? 'en-US' : 'zh-CN'
  currentTime.value = now.toLocaleTimeString(loc, { hour: '2-digit', minute: '2-digit', second: '2-digit' })
  currentDate.value = now.toLocaleDateString(loc, { year: 'numeric', month: 'long', day: 'numeric', weekday: 'long' })
}

const getChartTheme = () => {
  const t = chartTheme.value
  const bgColor = t.isDark ? 'rgba(19, 20, 23, 0.96)' : 'rgba(255, 255, 255, 0.96)'
  return { ...t, bgColor, borderColor: t.lineColor }
}

const escChartText = (value: any) =>
  String(value ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' } as Record<string, string>)[c] || c)

const updateCharts = () => {
  const { isDark, bgColor, borderColor, textColor, lineColor, labelColor, splitLineColor } = getChartTheme()
  const total = devices.value.length

  /* ===== 设备转速对比：柱状图（按状态着色 + 均值参考线） ===== */
  const speedRows = devices.value
    .map((d, i) => {
      const code = String(d.deviceCode || '')
      return {
        code,
        shortLabel: code ? code.replace(/^DEV-?/i, '') : t('设备{n}', { n: i + 1 }),
        name: d.deviceName || code || t('设备{n}', { n: i + 1 }),
        speed: Math.max(0, Number(d.speed) || 0),
        temperature: d.temperature,
        status: d.status,
      }
    })
    .sort((a, b) => b.speed - a.speed)

  productionChart.value = {
    title: total === 0
      ? {
          text: t('暂无设备数据'),
          left: 'center',
          top: 'middle',
          textAlign: 'center',
          textStyle: { color: labelColor, fontSize: 12, fontWeight: 400 },
        }
      : { text: '' },
    tooltip: {
      trigger: 'axis',
      axisPointer: {
        type: 'shadow',
        shadowStyle: { color: isDark ? 'rgba(255, 255, 255, 0.04)' : 'rgba(0, 0, 0, 0.03)' },
      },
      backgroundColor: bgColor,
      borderColor,
      textStyle: { color: textColor },
      formatter: (params: any) => {
        const p = Array.isArray(params) ? params[0] : params
        const meta = p?.data || {}
        const statusName = t(statusMap[meta.status] || '空闲')
        const lines = [
          `<div style="font-weight:600;margin-bottom:2px">${escChartText(meta.deviceName || p?.name || '')}${meta.code ? ` <span style="opacity:.65">${escChartText(meta.code)}</span>` : ''}</div>`,
          `<div>${t('转速')} <b>${p?.value ?? 0}</b> rpm<span style="opacity:.7;margin-left:8px">${escChartText(statusName)}</span></div>`,
        ]
        const temp = Number(meta.temperature)
        if (meta.temperature != null && Number.isFinite(temp)) {
          lines.push(`<div style="margin-top:2px">${t('温度')} ${Math.round(temp)}°C</div>`)
        }
        return lines.join('')
      },
    },
    grid: { left: '2%', right: '4%', bottom: '2%', top: '14%', containLabel: true },
    xAxis: {
      type: 'category',
      data: speedRows.map((r) => r.shortLabel),
      axisLine: { lineStyle: { color: lineColor } },
      axisTick: { show: false },
      axisLabel: { color: labelColor, fontSize: 9, interval: 0, margin: 5 },
    },
    yAxis: {
      type: 'value',
      splitNumber: 3,
      axisLine: { show: false },
      axisTick: { show: false },
      axisLabel: { color: labelColor, fontSize: 9 },
      splitLine: { lineStyle: { color: splitLineColor } },
    },
    series: [{
      name: t('转速'),
      type: 'bar',
      barMaxWidth: 16,
      data: speedRows.map((r) => ({
        value: r.speed,
        deviceName: r.name,
        code: r.code,
        temperature: r.temperature,
        status: r.status,
        itemStyle: {
          color: chartColors[r.status] || '#3b82f6',
          borderRadius: [3, 3, 0, 0],
        },
      })),
      emphasis: { itemStyle: { opacity: 0.82 } },
      markLine: {
        silent: true,
        symbol: 'none',
        data: [{ type: 'average', name: t('均值') }],
        lineStyle: { color: labelColor, type: 'dashed', width: 1, opacity: 0.55 },
        label: { show: true, position: 'insideEndTop', formatter: t('均值'), color: labelColor, fontSize: 8 },
      },
    }],
  }

  /* ===== 设备状态分布：无标签环形图（外部图例 + 中心总数由组件渲染） ===== */
  const counts: Record<string, number> = {}
  devices.value.forEach((d) => {
    const key = statusMap[d.status] ? d.status : 'OFFLINE'
    counts[key] = (counts[key] || 0) + 1
  })
  const statusOrder = ['ONLINE', 'OFFLINE', 'ALARM', 'MAINTENANCE']
  const pieData = statusOrder
    .filter((key) => (counts[key] || 0) > 0)
    .map((key) => ({ name: t(statusMap[key]), value: counts[key], itemStyle: { color: chartColors[key] } }))

  statusChart.value = {
    tooltip: {
      trigger: 'item',
      backgroundColor: bgColor,
      borderColor,
      textStyle: { color: textColor },
      formatter: (p: any) => `${p.name}: ${p.value} ${t('台')} (${p.percent}%)`,
    },
    series: [{
      type: 'pie',
      radius: ['58%', '82%'],
      center: ['50%', '50%'],
      startAngle: 90,
      minAngle: 8,
      avoidLabelOverlap: false,
      label: { show: false },
      labelLine: { show: false },
      itemStyle: {
        borderColor: isDark ? '#1e2024' : '#eff0f2',
        borderWidth: 2,
      },
      emphasis: { scale: true, scaleSize: 3 },
      data: pieData,
    }],
  }
}

const refresh = async () => {
  loading.value = true
  error.value = ''
  try {
    const res = await getDeviceStatus()
    const raw = toList(res)
    devices.value = Array.isArray(raw) ? raw : []
    updateCharts()
    runCountUp()
  } catch (e: any) {
    error.value = e?.message || t('无法连接到后端服务')
    console.error(e)
  } finally {
    loading.value = false
  }
}

/* ===== 生命周期 ===== */
let timeInterval: ReturnType<typeof setInterval>
let healthInterval: ReturnType<typeof setInterval>
let wsUnsubscribe: (() => void) | null = null
let dashPollTimer: number | null = null
let stripResizeObserver: ResizeObserver | null = null

const setupDashboardWs = () => {
  if (wsUnsubscribe) {
    wsUnsubscribe()
    wsUnsubscribe = null
  }
  if (!settings.wsPush) return
  wsUnsubscribe = wsService.subscribe((data: any) => {
    if (data.devices) {
      devices.value = data.devices
      updateCharts()
      runCountUp()
    }
  })
}

const setupDashboardPolling = () => {
  if (dashPollTimer) {
    clearInterval(dashPollTimer)
    dashPollTimer = null
  }
  const sec = Number(settings.autoRefresh)
  if (sec > 0) {
    dashPollTimer = window.setInterval(() => {
      if (!document.hidden) refresh()
    }, sec * 1000)
  }
}

watch(
  () => [settings.wsPush, settings.autoRefresh],
  () => {
    setupDashboardWs()
    setupDashboardPolling()
  }
)

onMounted(async () => {
  updateTime()
  timeInterval = setInterval(updateTime, 1000)
  healthInterval = setInterval(probeAllServices, 15000)

  setupDashboardWs()
  setupDashboardPolling()

  nextTick(updateStripScrollState)
  if (typeof ResizeObserver !== 'undefined' && deviceStripRef.value) {
    stripResizeObserver = new ResizeObserver(() => updateStripScrollState())
    stripResizeObserver.observe(deviceStripRef.value)
  }

  // 数据与系统健康检查就绪后再触发 AI 洞察，避免初始误报「AI 服务未连接」
  await Promise.allSettled([refresh(), probeAllServices()])
  if (autoInsight.value) generateInsight()
})

onUnmounted(() => {
  clearInterval(timeInterval)
  clearInterval(healthInterval)
  if (dashPollTimer) clearInterval(dashPollTimer)
  if (typeTimer) clearInterval(typeTimer)
  if (countTimer) clearInterval(countTimer)
  stripResizeObserver?.disconnect()
  stripResizeObserver = null
  wsUnsubscribe?.()
})

watch(() => themeStore.isDark, () => {
  if (devices.value.length) updateCharts()
})

watch(locale, () => {
  updateTime()
  if (devices.value.length) updateCharts()
})
</script>

<style scoped>
.dashboard {
  display: flex;
  flex-direction: column;
  gap: 12px;
  height: 100%;
  min-height: 0;
}

/* ===== 欢迎栏（紧凑单行） ===== */
.dashboard-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-shrink: 0;
}
.welcome-section { animation: fadeIn 0.4s ease; min-width: 0; }
.welcome-title {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px 10px;
  margin: 0;
  color: var(--text-primary);
  font-size: 22px;
  font-weight: 600;
  line-height: 1.25;
}
.welcome-greet { white-space: nowrap; }
.username {
  color: var(--accent);
}
.welcome-time {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 4px 11px;
  border: 1px solid var(--border-light);
  border-radius: 999px;
  background: var(--bg-card);
  font-size: 12px;
  font-weight: 500;
  color: var(--text-tertiary);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}
.welcome-time .el-icon { font-size: 13px; color: var(--text-muted); }
.header-actions { display: flex; gap: 8px; align-items: center; flex-shrink: 0; }
.header-actions :deep(.el-button) { height: 38px; border-radius: 10px; }

.ai-glow-btn {
  background: var(--accent) !important;
  border: none !important;
  color: #fff !important;
  font-weight: 600;
  padding: 0 16px;
  box-shadow: none;
  transition: filter var(--transition-normal);
}
.ai-glow-btn:hover {
  background: var(--accent-hover) !important;
}

.refresh-btn {
  width: 38px;
  height: 38px;
  padding: 0;
  background: var(--bg-card) !important;
  border: 1px solid var(--border-light) !important;
  color: var(--text-secondary) !important;
  transition: all var(--transition-normal);
}
.refresh-btn:hover {
  transform: rotate(180deg);
  border-color: var(--accent) !important;
  color: var(--accent) !important;
}

/* ===== 系统健康条（单行紧凑） ===== */
.sys-health-panel {
  display: flex;
  align-items: center;
  gap: 14px;
  background: var(--bg-card);
  border: 1px solid var(--border-light);
  border-radius: var(--radius-md);
  padding: 8px 16px;
  flex-shrink: 0;
  position: relative;
  overflow: hidden;
  animation: fadeIn 0.4s ease 0.03s both;
}
.sys-health-panel::before { display: none; }
.sys-health-title {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 600;
  color: var(--text-primary);
  flex-shrink: 0;
}
.sys-health-title .el-icon { color: var(--accent); }
.sys-health-grid {
  display: flex;
  align-items: center;
  gap: 8px;
  flex: 1;
  min-width: 0;
  overflow-x: auto;
  scrollbar-width: none;
}
.sys-health-grid::-webkit-scrollbar { display: none; }
.svc-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 5px 10px;
  border-radius: 8px;
  border: 1px solid var(--border-light);
  background: var(--bg-hover);
  white-space: nowrap;
  flex-shrink: 0;
  transition: all var(--transition-fast);
}
.svc-chip:hover { border-color: var(--accent); }
.svc-dot { width: 7px; height: 7px; border-radius: 50%; flex-shrink: 0; }
.svc-up .svc-dot { background: var(--success); }
.svc-down .svc-dot { background: var(--danger); animation: pulse-red 1.2s ease-in-out infinite; }
.svc-unknown .svc-dot { background: var(--warning); }
.svc-name { font-size: 12px; font-weight: 500; color: var(--text-primary); }
.svc-latency { font-size: 10px; font-family: Consolas, monospace; }
.svc-up .svc-latency { color: var(--success); }
.svc-down .svc-latency { color: var(--danger); }
.svc-unknown .svc-latency { color: var(--text-muted); }
.sys-health-meta {
  display: flex;
  align-items: center;
  gap: 12px;
  font-size: 12px;
  color: var(--text-muted);
  flex-shrink: 0;
}
.health-summary { display: inline-flex; align-items: center; gap: 5px; }
.hd-dot { width: 7px; height: 7px; border-radius: 50%; background: var(--success); }
.avg-latency { display: inline-flex; align-items: center; gap: 4px; }

@keyframes pulse-green {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.4; }
}
@keyframes pulse-red {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.3; }
}

/* ===== 主体网格 ===== */
.main-grid {
  display: grid;
  grid-template-columns: 340px 1fr;
  gap: 12px;
  flex: 1;
  min-height: 0;
}
.left-col {
  display: flex;
  flex-direction: column;
  gap: 12px;
  min-height: 0;
  overflow-y: auto;
  scrollbar-width: thin;
}
.right-col {
  min-height: 0;
  min-width: 0;
}

/* ===== 统计卡片（2x2 紧凑） ===== */
.stats-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
  flex-shrink: 0;
}
.stat-card {
  position: relative;
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 10px 12px;
  background: var(--bg-card);
  border: 1px solid var(--border-light);
  border-radius: var(--radius-md);
  overflow: hidden;
  animation: fadeInUp 0.4s ease both;
  transition: transform var(--transition-normal), border-color var(--transition-normal), box-shadow var(--transition-normal);
}
.stat-card:hover {
  transform: translateY(-2px);
  border-color: var(--accent);
  box-shadow: var(--shadow-md);
}
.stat-glow { display: none; }
.stat-theme-primary .stat-glow { background: #3b82f6; }
.stat-theme-success .stat-glow { background: #10b981; }
.stat-theme-warning .stat-glow { background: #f59e0b; }
.stat-theme-info .stat-glow { background: #06b6d4; }
.stat-icon {
  width: 34px; height: 34px;
  display: flex; align-items: center; justify-content: center;
  border-radius: 9px;
  flex-shrink: 0;
}
.stat-theme-primary .stat-icon { background: var(--accent-light); color: var(--accent); }
.stat-theme-success .stat-icon { background: var(--success-light); color: var(--success); }
.stat-theme-warning .stat-icon { background: var(--warning-light); color: var(--warning); }
.stat-theme-info .stat-icon { background: var(--info-light); color: var(--info); }
.stat-content { min-width: 0; flex: 1; }
.stat-value {
  font-size: 23px;
  font-weight: 700;
  line-height: 1.1;
  color: var(--text-primary);
  font-variant-numeric: tabular-nums;
}
.stat-label { font-size: 12px; color: var(--text-tertiary); margin-top: 2px; }
.stat-hint {
  font-size: 10.5px;
  color: var(--text-muted);
  line-height: 1.45;
  margin-top: 1px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.stat-skeleton { width: 100%; }

/* ===== AI 洞察面板（紧凑） ===== */
.ai-insight-panel {
  position: relative;
  background: var(--bg-card);
  border: 1px solid var(--border-light);
  border-radius: var(--radius-md);
  padding: 12px 14px;
  overflow: hidden;
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  animation: fadeIn 0.5s ease 0.08s both;
}
.ai-insight-panel::before { display: none; }
.ai-insight-panel.is-loading { border-color: var(--border-color); }
.ai-insight-panel.has-content { border-color: var(--border-color); }
.ai-insight-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  margin-bottom: 6px;
  position: relative;
  flex-shrink: 0;
}
.ai-insight-brand { display: flex; align-items: center; gap: 8px; min-width: 0; }
.ai-mark {
  width: 26px; height: 26px;
  display: flex; align-items: center; justify-content: center;
  border-radius: 8px;
  background: var(--bg-hover);
  border: 1px solid var(--border-light);
  color: var(--accent);
  flex-shrink: 0;
}
.ai-insight-title { font-size: 13px; font-weight: 700; color: var(--text-primary); white-space: nowrap; letter-spacing: 0.1px; }
.ai-status-pill {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 1px 7px;
  border-radius: 999px;
  font-size: 9.5px;
  font-weight: 600;
  line-height: 1.6;
  color: var(--text-tertiary);
  background: var(--bg-hover);
  border: 1px solid var(--border-light);
  flex-shrink: 0;
  white-space: nowrap;
}
.ai-status-pill i { width: 5px; height: 5px; border-radius: 50%; background: currentColor; flex-shrink: 0; }
.ai-status-pill.online { color: var(--success); background: var(--success-light); border-color: rgba(16, 185, 129, 0.24); }
.ai-status-pill.online i { animation: pulse-green 1.8s ease-in-out infinite; }
.ai-status-pill.loading { color: var(--accent); background: var(--accent-light); border-color: rgba(59, 130, 246, 0.26); }
.ai-status-pill.loading i { animation: pulse-green 1s ease-in-out infinite; }
.ai-status-pill.offline { color: var(--danger); background: var(--danger-light); border-color: rgba(239, 68, 68, 0.24); }
.ai-insight-actions { display: flex; align-items: center; gap: 6px; flex-shrink: 0; }
.ai-copy-btn {
  width: 24px; height: 24px; padding: 0;
  display: inline-flex; align-items: center; justify-content: center;
  border-radius: 6px; border: 1px solid var(--border-light);
  background: transparent; color: var(--text-tertiary); cursor: pointer;
  transition: color .15s ease, border-color .15s ease, background .15s ease;
}
.ai-copy-btn:hover:not(:disabled) { color: var(--accent); border-color: var(--accent); background: var(--bg-hover); }
.ai-copy-btn:disabled { opacity: .4; cursor: not-allowed; }
.ai-auto-wrap { display: inline-flex; align-items: center; gap: 5px; cursor: help; }
.ai-auto-label { font-size: 10.5px; color: var(--text-tertiary); white-space: nowrap; }

.ai-insight-body {
  position: relative;
  overflow-y: auto;
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
.ai-thinking {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.ai-thinking-head {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 11.5px;
  color: var(--text-secondary);
}
.ai-thinking-pulse {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--accent);
  animation: pulse-green 1.2s ease-in-out infinite;
  flex-shrink: 0;
}
.ai-skeleton {
  display: flex;
  flex-direction: column;
  gap: 7px;
}
.ai-skeleton-row {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 10px 11px;
  border-radius: 10px;
  border: 1px solid var(--border-light);
  background: var(--bg-input);
}
.sk-line {
  height: 7px;
  border-radius: 4px;
  background: var(--border-light);
  animation: skPulse 1.4s ease-in-out infinite;
}
.sk-line.w35 { width: 34%; height: 8px; }
.sk-line.w90 { width: 88%; }
@keyframes skPulse {
  0%, 100% { opacity: 0.45; }
  50% { opacity: 0.95; }
}
.ai-insight-text {
  font-size: 12.5px;
  line-height: 1.75;
  color: var(--text-secondary);
}
.ai-insight-text :deep(strong) { color: var(--text-primary); }
.ai-insight-text :deep(ol), .ai-insight-text :deep(ul) { padding-left: 18px; margin: 2px 0; }
.type-cursor { color: var(--accent); animation: blink 0.9s step-end infinite; }

/* ===== 洞察要点列表（克制的中性信息条） ===== */
.insight-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.insight-row {
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding: 6px 10px;
  border-radius: 10px;
  background: var(--bg-input);
  border: 1px solid var(--border-light);
  transition: border-color 0.16s ease;
}
.insight-row:hover {
  border-color: var(--border-color);
}
.ir-head {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}
.ir-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--text-muted);
  flex-shrink: 0;
}
.ir-dot.tone-danger { background: var(--danger); }
.ir-dot.tone-warning { background: var(--warning); }
.ir-title {
  flex: 1;
  min-width: 0;
  font-size: 11.5px;
  font-weight: 600;
  color: var(--text-primary);
  line-height: 1.35;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.ir-text {
  margin: 0;
  font-size: 11px;
  line-height: 1.45;
  color: var(--text-secondary);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

/* ===== 洞察底部信息栏 ===== */
.ai-insight-foot {
  margin-top: auto;
  padding-top: 6px;
  border-top: 1px dashed var(--border-light);
  display: flex;
  flex-direction: column;
  gap: 5px;
  flex-shrink: 0;
}
.aif-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  min-height: 18px;
}
.aif-meta {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 10px;
  color: var(--text-muted);
  margin-left: auto;
  flex-shrink: 0;
  white-space: nowrap;
}
.aif-model {
  display: inline-flex;
  align-items: center;
  padding: 1px 7px;
  border-radius: 999px;
  font-family: Consolas, monospace;
  font-size: 9.5px;
  font-weight: 600;
  color: var(--text-secondary);
  background: var(--bg-hover);
  border: 1px solid var(--border-light);
  letter-spacing: 0.2px;
}

.aif-quick {
  display: flex;
  align-items: center;
  gap: 5px;
  flex-wrap: wrap;
  flex: 1;
  min-width: 0;
}
.aif-quick-label {
  font-size: 10px;
  color: var(--text-tertiary);
  white-space: nowrap;
  flex-shrink: 0;
}
.quick-chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 10px;
  font-weight: 500;
  font-family: inherit;
  line-height: 1.5;
  color: var(--text-secondary);
  background: var(--bg-input);
  border: 1px solid var(--border-light);
  cursor: pointer;
  transition: color 0.16s ease, border-color 0.16s ease, background 0.16s ease;
  user-select: none;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 130px;
}
.quick-chip:hover {
  color: var(--accent);
  border-color: rgba(59, 130, 246, 0.4);
  background: var(--accent-light);
}

.ai-ask-bar {
  display: flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 5px 0 10px;
  border-radius: 10px;
  background: var(--bg-input);
  border: 1px solid var(--border-color);
  transition: border-color 0.16s ease, box-shadow 0.16s ease;
}
.ai-ask-bar:focus-within {
  border-color: var(--accent);
  box-shadow: 0 0 0 3px var(--accent-light);
}
.ai-ask-icon { font-size: 13px; color: var(--text-muted); flex-shrink: 0; }
.ai-ask-input {
  flex: 1;
  min-width: 0;
  height: 100%;
  border: none;
  outline: none;
  background: transparent;
  color: var(--text-primary);
  font: inherit;
  font-size: 11.5px;
  padding: 0;
}
.ai-ask-input::placeholder { color: var(--text-muted); }
.ai-ask-input:disabled { opacity: 0.55; cursor: not-allowed; }
.ai-ask-send {
  width: 24px;
  height: 24px;
  padding: 0;
  border: none;
  border-radius: 7px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--accent);
  color: #fff;
  cursor: pointer;
  flex-shrink: 0;
  transition: background 0.16s ease, opacity 0.16s ease;
}
.ai-ask-send:hover:not(:disabled) { background: var(--accent-hover); }
.ai-ask-send:disabled { opacity: 0.35; cursor: not-allowed; }
.ai-ask-send .el-icon { font-size: 12px; }
.ai-empty {
  display: flex;
  flex-direction: column;
  gap: 9px;
  flex: 1;
  justify-content: center;
  min-height: 0;
}
.ai-empty-head {
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.ai-empty-title {
  font-size: 12px;
  font-weight: 600;
  color: var(--text-primary);
}
.ai-empty-sub {
  font-size: 11px;
  color: var(--text-tertiary);
  line-height: 1.5;
}
.ai-suggest-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.ai-suggest {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  padding: 8px 9px;
  border: 1px solid var(--border-light);
  border-radius: 10px;
  background: var(--bg-hover);
  color: inherit;
  font: inherit;
  text-align: left;
  cursor: pointer;
  transition: border-color 0.16s ease, background 0.16s ease, transform 0.16s ease;
}
.ai-suggest:hover:not(:disabled) {
  border-color: var(--accent);
  background: var(--accent-light);
  transform: translateX(2px);
}
.ai-suggest:disabled { opacity: 0.5; cursor: not-allowed; }
.ai-suggest-icon {
  width: 26px;
  height: 26px;
  border-radius: 8px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  font-size: 13px;
  background: var(--bg-card);
  color: var(--accent);
  border: 1px solid var(--border-light);
}
.ai-suggest-icon.warning { color: var(--warning); }
.ai-suggest-icon.cyan { color: var(--info); }
.ai-suggest-icon.danger { color: var(--danger); }
.ai-suggest-body {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 1px;
}
.ai-suggest-body b {
  font-size: 11.5px;
  font-weight: 600;
  color: var(--text-primary);
}
.ai-suggest-body small {
  font-size: 10.5px;
  color: var(--text-tertiary);
  line-height: 1.4;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.ai-suggest-go {
  font-size: 12px;
  color: var(--text-muted);
  opacity: 0.7;
  flex-shrink: 0;
}
.ai-suggest:hover .ai-suggest-go { color: var(--accent); opacity: 1; }
.ai-retry-btn {
  align-self: flex-start;
  border: 1px solid var(--border-color);
  background: var(--bg-hover);
  color: var(--text-secondary);
  font-size: 11px;
  padding: 4px 10px;
  border-radius: 8px;
  cursor: pointer;
  transition: border-color 0.16s ease, color 0.16s ease;
}
.ai-retry-btn:hover { border-color: var(--accent); color: var(--accent); }

@keyframes blink {
  0%, 100% { opacity: 1; }
  50% { opacity: 0; }
}

/* ===== 设备状态监控（紧凑横排） ===== */
.device-section {
  flex-shrink: 0;
  background: var(--bg-card);
  border: 1px solid var(--border-light);
  border-radius: var(--radius-lg);
  padding: 10px 16px 12px;
  animation: fadeIn 0.5s ease 0.12s both;
}
.section-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
}
.section-title {
  display: flex; align-items: center; gap: 7px;
  color: var(--text-primary);
  font-size: 14px; font-weight: 600;
}
.device-summary { display: flex; gap: 16px; }
.section-actions { display: flex; align-items: center; gap: 14px; }
.more-link {
  display: inline-flex; align-items: center; gap: 4px;
  font-size: 12px; color: var(--text-muted);
  text-decoration: none;
  transition: color var(--transition-normal);
}
.more-link:hover { color: var(--accent); }
.summary-item {
  display: flex; align-items: center; gap: 5px;
  font-size: 12px; color: var(--text-secondary);
}
.summary-dot { width: 7px; height: 7px; border-radius: 50%; }
.summary-item.online .summary-dot { background: var(--success); }
.summary-item.idle .summary-dot { background: var(--info); }
.summary-item.alarm .summary-dot { background: var(--danger); }
.summary-item.maintenance .summary-dot { background: var(--warning); }

.device-strip-wrap { position: relative; }
.device-strip-wrap::before,
.device-strip-wrap::after {
  content: '';
  position: absolute;
  top: 0;
  bottom: 9px;
  width: 44px;
  z-index: 2;
  pointer-events: none;
  opacity: 0;
  transition: opacity 0.18s ease;
}
.device-strip-wrap::before {
  left: 0;
  background: linear-gradient(to right, var(--bg-card), transparent);
}
.device-strip-wrap::after {
  right: 0;
  background: linear-gradient(to left, var(--bg-card), transparent);
}
.device-strip-wrap.can-left::before,
.device-strip-wrap.can-right::after { opacity: 1; }

.device-strip {
  display: flex;
  gap: 8px;
  overflow-x: auto;
  padding-bottom: 0;
  scrollbar-width: none;
  -ms-overflow-style: none;
}
.device-strip::-webkit-scrollbar { display: none; }

.strip-nav {
  position: absolute;
  top: calc((100% - 9px) / 2);
  transform: translateY(-50%);
  z-index: 4;
  width: 28px;
  height: 28px;
  padding: 0;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  border: 1px solid var(--border-color);
  background: var(--bg-card);
  color: var(--text-secondary);
  cursor: pointer;
  box-shadow: var(--shadow-sm);
  transition: color 0.16s ease, border-color 0.16s ease, background 0.16s ease;
}
.strip-nav:hover {
  color: var(--accent);
  border-color: var(--accent);
  background: var(--bg-hover);
}
.strip-nav .el-icon { font-size: 13px; }
.strip-nav--left { left: -6px; }
.strip-nav--right { right: -6px; }

.strip-progress {
  position: relative;
  height: 3px;
  margin-top: 6px;
  border-radius: 999px;
  background: var(--border-light);
  overflow: hidden;
}
.strip-progress-thumb {
  position: absolute;
  top: 0;
  bottom: 0;
  border-radius: 999px;
  background: var(--accent);
  opacity: 0.45;
  transition: left 0.12s ease, width 0.18s ease;
}
.mini-device {
  flex: 0 0 186px;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  background: var(--bg-hover);
  border: 1px solid var(--border-light);
  border-radius: var(--radius-md);
  cursor: pointer;
  transition: all var(--transition-fast);
  animation: fadeInUp 0.35s ease both;
  overflow: hidden;
}
.mini-device:hover {
  transform: translateY(-2px);
  border-color: var(--accent);
  box-shadow: var(--shadow-sm);
}
.md-dot {
  width: 9px; height: 9px;
  border-radius: 50%;
  flex-shrink: 0;
}
.md-online .md-dot { background: var(--success); box-shadow: 0 0 7px var(--success); }
.md-offline .md-dot { background: var(--info); }
.md-alarm .md-dot { background: var(--danger); box-shadow: 0 0 7px var(--danger); animation: pulse-red 1.2s ease-in-out infinite; }
.md-maintenance .md-dot { background: var(--warning); }
.md-body { flex: 1; min-width: 0; }
.md-name {
  font-size: 12px;
  font-weight: 600;
  color: var(--text-primary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.md-meta {
  display: flex;
  gap: 6px;
  font-size: 10.5px;
  color: var(--text-muted);
  margin-top: 1px;
  font-variant-numeric: tabular-nums;
}
.md-temp.over { color: var(--warning); font-weight: 700; }
.md-status {
  font-size: 10px;
  color: var(--text-muted);
  flex-shrink: 0;
}
.md-online .md-status { color: var(--success); }
.md-offline .md-status { color: var(--info); }
.md-alarm .md-status { color: var(--danger); font-weight: 600; }
.md-maintenance .md-status { color: var(--warning); }

.device-skeleton { flex: 0 0 186px; width: 186px; }
.empty-state {
  width: 100%;
  display: flex; flex-direction: column; align-items: center; gap: 8px;
  padding: 20px 0;
  color: var(--text-muted);
}

@keyframes fadeIn {
  from { opacity: 0; transform: translateY(8px); }
  to { opacity: 1; transform: translateY(0); }
}
@keyframes fadeInUp {
  from { opacity: 0; transform: translateY(10px); }
  to { opacity: 1; transform: translateY(0); }
}

/* 响应式 */
@media (max-width: 1280px) {
  .main-grid { grid-template-columns: 300px 1fr; }
  .sys-health-panel { flex-wrap: wrap; row-gap: 8px; }
  .sys-health-grid { flex-wrap: wrap; overflow-x: visible; }
}
@media (max-width: 1024px) {
  .dashboard { height: auto; }
  .main-grid { grid-template-columns: 1fr; flex: none; }
  .left-col { overflow: visible; }
  .right-col { height: 520px; min-height: 520px; }
  .ai-insight-panel { min-height: 260px; }
}
@media (max-width: 640px) {
  .dashboard-header { flex-wrap: wrap; align-items: flex-start; gap: 10px; }
  .right-col { height: 600px; min-height: 600px; }
  .section-header { flex-wrap: wrap; gap: 6px; }
  .device-summary { flex-wrap: wrap; }
}
</style>
