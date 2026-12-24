<template>
  <div class="operator-page" :class="`tone-${statusTone}`">
    <div class="operator-ambient" aria-hidden="true"></div>

    <header class="operator-topbar">
      <div class="brand">
        <div class="brand-mark"><el-icon :size="26"><Cellphone /></el-icon></div>
        <div class="brand-text">
          <h1>{{ $t('操作员模式') }}</h1>
          <p>{{ $t('触控报工 · 扫码选单 · 离线暂存') }}</p>
        </div>
      </div>

      <div class="topbar-tools">
        <div class="status-pill" :class="online ? 'is-online' : 'is-offline'" role="status" aria-live="polite">
          <span class="status-dot"></span>
          {{ online ? $t('在线') : $t('离线') }}
        </div>
        <el-badge :value="pendingQueue.length" :hidden="!pendingQueue.length" :max="99">
          <el-button
            class="tool-btn"
            :type="pendingQueue.length ? 'warning' : 'default'"
            :plain="!pendingQueue.length"
            :loading="syncing"
            :disabled="!pendingQueue.length || !online"
            @click="syncQueue"
          >
            <el-icon><Refresh /></el-icon>
            <span>{{ $t('同步离线报工') }}</span>
          </el-button>
        </el-badge>
        <el-button
          class="tool-btn icon-btn"
          circle
          :title="themeStore.isDark ? $t('切换浅色模式') : $t('切换深色模式')"
          :aria-label="themeStore.isDark ? $t('切换浅色模式') : $t('切换深色模式')"
          @click="themeStore.toggleTheme()"
        >
          <el-icon><Sunny v-if="themeStore.isDark" /><Moon v-else /></el-icon>
        </el-button>
        <el-button class="tool-btn" @click="toggleLocale">
          <el-icon><Switch /></el-icon>
          <span>{{ locale === 'en-US' ? '中文' : 'EN' }}</span>
        </el-button>
        <el-button class="tool-btn" type="primary" plain @click="router.push('/dashboard')">
          <el-icon><ArrowLeft /></el-icon>
          <span>{{ $t('返回主界面') }}</span>
        </el-button>
      </div>
    </header>

    <main class="operator-grid">
      <!-- Left: scan and select work order -->
      <section class="panel scan-panel">
        <header class="panel-head">
          <span class="panel-icon primary"><el-icon><Document /></el-icon></span>
          <div class="panel-head-text">
            <h2>{{ $t('扫描 / 输入工单') }}</h2>
            <p>{{ $t('扫码枪、摄像头或手动输入工单号') }}</p>
          </div>
        </header>

        <BarcodeScanner :placeholder="$t('扫描工单条码，或输入工单号 / 工单ID')" @scan="handleWorkOrderScan" />
        <div class="manual-row">
          <el-input v-model="workOrderKeyword" size="large" :placeholder="$t('工单号或关键字')" clearable @keyup.enter="searchWorkOrders" />
          <el-button size="large" type="primary" @click="searchWorkOrders">
            <el-icon><Search /></el-icon>
            <span>{{ $t('查询') }}</span>
          </el-button>
        </div>
        <div class="scan-tip">
          <el-icon><InfoFilled /></el-icon>
          <span>{{ $t('支持 MES-WO: 前缀条码；扫码后自动匹配并选中工单') }}</span>
        </div>

        <div v-if="searchResults.length" class="order-results">
          <button v-for="item in searchResults" :key="item.id" class="order-pick" type="button" @click="selectOrder(item)">
            <div class="order-pick-main">
              <span class="order-pick-no">{{ item.orderNo }}</span>
              <span class="order-pick-product">{{ item.productName }} · {{ item.productModel || '-' }}</span>
            </div>
            <el-tag size="small" :type="statusTag(item.status)" effect="plain">{{ statusText(item.status) }}</el-tag>
          </button>
        </div>
        <div v-else-if="searched" class="empty-inline">
          <el-icon><Search /></el-icon>
          <span>{{ $t('未找到匹配工单，请检查条码或工单号') }}</span>
        </div>
        <div v-else class="quick-steps">
          <div class="step"><b>01</b><span>{{ $t('扫描/输入工单') }}</span></div>
          <div class="step"><b>02</b><span>{{ $t('开始生产并报工') }}</span></div>
          <div class="step"><b>03</b><span>{{ $t('完成工单与追溯') }}</span></div>
        </div>

        <div class="queue-card">
          <header class="queue-header">
            <span class="queue-title">{{ $t('离线报工队列') }}</span>
            <el-tag size="small" :type="pendingQueue.length ? 'warning' : 'info'" effect="plain">{{ pendingQueue.length }}</el-tag>
          </header>
          <div v-if="pendingQueue.length" class="queue-list">
            <div v-for="(item, idx) in pendingQueue" :key="item.id" class="queue-item">
              <div class="queue-item-main">
                <b>{{ item.orderNo }}</b>
                <span>{{ $t('报工 {qty} 件 · 合格 {ok} · 不良 {ng}', { qty: item.reportQuantity, ok: item.qualifiedQuantity, ng: item.defectiveQuantity }) }}</span>
              </div>
              <el-button link type="danger" :title="$t('移除')" :aria-label="$t('移除')" @click="removeQueue(idx)">
                <el-icon><Delete /></el-icon>
              </el-button>
            </div>
          </div>
          <div v-else class="queue-empty">{{ $t('暂无离线报工，网络正常时提交会立即生效') }}</div>
        </div>
      </section>

      <!-- Center: current work order and actions -->
      <section class="panel order-panel">
        <header class="panel-head">
          <span class="panel-icon blue"><el-icon><Tickets /></el-icon></span>
          <div class="panel-head-text">
            <h2>{{ $t('当前工单') }}</h2>
            <p>{{ currentOrder ? $t('状态：{status}', { status: statusText(currentOrder.status) }) : $t('等待选择工单') }}</p>
          </div>
          <el-tag v-if="currentOrder" class="status-tag" :type="statusTag(currentOrder.status)" size="large" effect="dark" round>
            {{ statusText(currentOrder.status) }}
          </el-tag>
        </header>

        <div v-if="!currentOrder" class="empty-order">
          <div class="empty-icon"><el-icon :size="44"><Document /></el-icon></div>
          <h3>{{ $t('请先扫描或输入工单') }}</h3>
          <p>{{ $t('左侧扫描工单条码后，可在此查看进度并执行下达、报工、完成操作') }}</p>
        </div>

        <template v-else>
          <div class="order-hero">
            <div class="order-main">
              <span class="order-eyebrow">{{ $t('工单编号') }}</span>
              <div class="order-no">{{ currentOrder.orderNo }}</div>
              <div class="order-product">
                <el-icon><Box /></el-icon>
                <span>{{ currentOrder.productName }} · {{ currentOrder.productModel || '-' }}</span>
              </div>
              <div class="order-tags">
                <el-tag size="small" effect="plain">{{ $t('优先级') }}: {{ priorityLabel(currentOrder.priority) }}</el-tag>
                <el-tag v-if="currentOrder.plannedEndTime" size="small" effect="plain">
                  {{ $t('计划结束') }}: {{ formatDate(currentOrder.plannedEndTime) }}
                </el-tag>
              </div>
            </div>
            <div class="progress-ring" :style="{ '--progress': progressPct + '%' }" :aria-label="$t('进度') + ' ' + progressPct + '%'">
              <div class="progress-ring-inner">
                <b>{{ progressPct }}%</b>
                <span>{{ $t('进度') }}</span>
              </div>
            </div>
          </div>

          <div class="qty-grid">
            <div class="qty-box">
              <span class="qty-label">{{ $t('计划数量') }}</span>
              <b>{{ currentOrder.planQuantity }}</b>
            </div>
            <div class="qty-box is-success">
              <span class="qty-label">{{ $t('已完成') }}</span>
              <b>{{ currentOrder.completedQuantity || 0 }}</b>
            </div>
            <div class="qty-box is-accent">
              <span class="qty-label">{{ $t('剩余') }}</span>
              <b>{{ remainingQty }}</b>
            </div>
          </div>

          <div class="action-row">
            <el-button
              v-if="currentOrder.status === 'CREATED'"
              size="large"
              type="primary"
              class="big-btn"
              :loading="actionLoading"
              @click="runAction('issue')"
            >
              <el-icon><Promotion /></el-icon>{{ $t('下达工单') }}
            </el-button>
            <el-button
              v-if="currentOrder.status === 'ISSUED'"
              size="large"
              type="primary"
              class="big-btn"
              :loading="actionLoading"
              @click="runAction('start')"
            >
              <el-icon><VideoPlay /></el-icon>{{ $t('开始生产') }}
            </el-button>
            <el-button
              v-if="canComplete"
              size="large"
              type="success"
              class="big-btn"
              :loading="actionLoading"
              @click="runAction('complete')"
            >
              <el-icon><CircleCheck /></el-icon>{{ $t('完成工单') }}
            </el-button>
            <el-button size="large" class="big-btn ghost-btn" @click="refreshOrder">
              <el-icon><Refresh /></el-icon>{{ $t('刷新') }}
            </el-button>
          </div>

          <div v-if="currentOrder.status === 'IN_PRODUCTION'" class="report-box">
            <div class="report-head">
              <span class="panel-icon green"><el-icon><EditPen /></el-icon></span>
              <div class="panel-head-text">
                <h3>{{ $t('快速报工') }}</h3>
                <p>{{ $t('本期报工数量将计入工单完成进度') }}</p>
              </div>
            </div>
            <div class="qty-inputs">
              <label>
                <span>{{ $t('本次报工') }}</span>
                <el-input-number v-model="reportForm.reportQuantity" :min="1" size="large" controls-position="right" />
              </label>
              <label>
                <span>{{ $t('合格数量') }}</span>
                <el-input-number v-model="reportForm.qualifiedQuantity" :min="0" size="large" controls-position="right" />
              </label>
              <label>
                <span>{{ $t('不良数量') }}</span>
                <el-input-number v-model="reportForm.defectiveQuantity" :min="0" size="large" controls-position="right" />
              </label>
            </div>
            <div class="manual-row sn-row">
              <el-input v-model="reportForm.sn" size="large" :placeholder="$t('起始 SN（可选）')" clearable />
              <el-input v-model="reportForm.snEnd" size="large" :placeholder="$t('结束 SN（可选）')" clearable />
            </div>
            <el-button
              size="large"
              type="primary"
              class="big-btn report-submit"
              :loading="reportSubmitting"
              @click="submitCurrentReport"
            >
              <el-icon><Check /></el-icon>{{ $t('提交报工') }}
            </el-button>
            <p v-if="!online" class="hint is-warning">
              <el-icon><Warning /></el-icon>
              <span>{{ $t('当前离线：报工将暂存在本机，恢复网络后点击同步') }}</span>
            </p>
          </div>
          <div v-else class="order-next">
            <el-alert :title="nextStepHint" type="info" :closable="false" show-icon />
          </div>
        </template>
      </section>

      <!-- Right: traceability -->
      <section class="panel trace-panel">
        <header class="panel-head">
          <span class="panel-icon purple"><el-icon><Search /></el-icon></span>
          <div class="panel-head-text">
            <h2>{{ $t('质量追溯查询') }}</h2>
            <p>{{ $t('扫描或输入产品 SN 查询全链路追溯') }}</p>
          </div>
        </header>

        <BarcodeScanner :placeholder="$t('扫描 / 输入产品 SN 查询追溯链路')" @scan="handleTraceScan" />

        <div v-if="traceLoading" class="inline-loading">
          <el-icon class="is-loading"><Loading /></el-icon>
          <span>{{ $t('查询中...') }}</span>
        </div>
        <div v-else-if="traceResult" class="trace-result">
          <div class="trace-head">
            <div>
              <span class="trace-label">{{ $t('产品序列号') }}</span>
              <div class="cell-code trace-sn">{{ traceResult.sn || '-' }}</div>
            </div>
            <el-tag :type="traceResult.qualityResult === 'PASS' ? 'success' : 'danger'" effect="dark" round>
              {{ traceResult.qualityResult || '-' }}
            </el-tag>
          </div>
          <div class="trace-info-grid">
            <div>
              <span>{{ $t('工单编号') }}</span>
              <b>{{ traceResult.workOrderCode || '-' }}</b>
            </div>
            <div>
              <span>{{ $t('质检时间') }}</span>
              <b>{{ traceResult.qualityTime?.substring(0, 16) || '-' }}</b>
            </div>
          </div>
          <el-timeline v-if="traceResult.steps?.length" class="trace-timeline">
            <el-timeline-item
              v-for="(step, i) in traceResult.steps"
              :key="i"
              :timestamp="step.createTime?.substring(0, 16) || '-'"
              placement="top"
            >
              <div class="trace-step-title">{{ step.stepName || step.processStep || '-' }}</div>
              <div class="hint">{{ $t('检验结果：{result}', { result: step.qualityResult || '-' }) }}</div>
            </el-timeline-item>
          </el-timeline>
          <div v-else class="empty-inline"><span>{{ $t('暂无工序追溯记录') }}</span></div>
        </div>
        <div v-else-if="traceSearched" class="empty-inline">
          <el-icon><Search /></el-icon>
          <span>{{ $t('未查询到该 SN 的追溯记录') }}</span>
        </div>
        <div v-else class="trace-placeholder">
          <div class="placeholder-icon"><el-icon :size="30"><Aim /></el-icon></div>
          <p>{{ $t('等待扫描 SN') }}</p>
          <span>{{ $t('结果将展示质检结论与生产工序时间线') }}</span>
        </div>
      </section>
    </main>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import {
  Cellphone, Document, Search, Refresh, Delete, Check, VideoPlay, Promotion, CircleCheck,
  Box, Tickets, EditPen, Warning, Loading, Aim, ArrowLeft, Switch, Sunny, Moon, InfoFilled,
} from '@element-plus/icons-vue'
import BarcodeScanner from '@/components/BarcodeScanner.vue'
import { useThemeStore } from '@/stores/theme'
import {
  getWorkOrderPage,
  getWorkOrderDetail,
  issueWorkOrder,
  startWorkOrder,
  completeWorkOrder,
  submitReport,
  forwardTrace,
} from '@/api/services'

interface OfflineReport {
  id: string
  orderId: string
  orderNo: string
  reportQuantity: number
  qualifiedQuantity: number
  defectiveQuantity: number
  sn?: string
  snEnd?: string
}

const OFFLINE_KEY = 'mes.operator.offlineReports'
const router = useRouter()
const { t, locale } = useI18n()
const themeStore = useThemeStore()
const online = ref(typeof navigator === 'undefined' ? true : navigator.onLine)
const workOrderKeyword = ref('')
const searched = ref(false)
const searchResults = ref<any[]>([])
const currentOrder = ref<any>(null)
const actionLoading = ref(false)
const reportSubmitting = ref(false)
const traceLoading = ref(false)
const traceResult = ref<any>(null)
const traceSearched = ref(false)
const pendingQueue = ref<OfflineReport[]>([])
const syncing = ref(false)
const reportForm = reactive({ reportQuantity: 1, qualifiedQuantity: 1, defectiveQuantity: 0, sn: '', snEnd: '' })

const remainingQty = computed(() => {
  if (!currentOrder.value) return 0
  return Math.max(0, Number(currentOrder.value.planQuantity || 0) - Number(currentOrder.value.completedQuantity || 0))
})
const progressPct = computed(() => {
  const plan = Number(currentOrder.value?.planQuantity || 0)
  const done = Number(currentOrder.value?.completedQuantity || 0)
  if (!plan) return 0
  return Math.min(100, Math.max(0, Math.round((done / plan) * 100)))
})
const canComplete = computed(() => ['IN_PRODUCTION', 'PENDING_QC'].includes(currentOrder.value?.status))

const statusMap = computed<Record<string, { text: string; tag: any }>>(() => ({
  CREATED: { text: t('已创建'), tag: 'info' },
  ISSUED: { text: t('已下达'), tag: 'warning' },
  IN_PRODUCTION: { text: t('生产中'), tag: 'primary' },
  PENDING_QC: { text: t('待质检'), tag: 'warning' },
  COMPLETED: { text: t('已完成'), tag: 'success' },
  CLOSED: { text: t('已关闭'), tag: 'info' },
}))
const statusText = (status: string) => statusMap.value[status]?.text || status
const statusTag = (status: string) => statusMap.value[status]?.tag || 'info'
const statusTone = computed(() => (currentOrder.value?.status || 'idle').toLowerCase().replace(/_/g, '-'))

const priorityLabel = (priority?: string) => {
  const map: Record<string, string> = { HIGH: t('高'), MEDIUM: t('中'), LOW: t('低') }
  return priority ? (map[String(priority).toUpperCase()] || priority) : '-'
}
const formatDate = (value?: string) => (value ? String(value).replace('T', ' ').substring(0, 16) : '-')

const nextStepHint = computed(() => {
  switch (currentOrder.value?.status) {
    case 'CREATED':
      return t('工单已创建，请点击“下达工单”进入待生产状态')
    case 'ISSUED':
      return t('工单已下达，请点击“开始生产”后提交报工')
    case 'PENDING_QC':
      return t('待质检：确认报工与质检后点击“完成工单”')
    case 'COMPLETED':
      return t('工单已完成，可在右侧扫码查询产品 SN 追溯链路')
    case 'CLOSED':
      return t('工单已关闭，如需继续生产请返回主界面创建新工单')
    default:
      return ''
  }
})

const loadQueue = () => {
  try {
    const raw = localStorage.getItem(OFFLINE_KEY)
    pendingQueue.value = raw ? JSON.parse(raw) : []
  } catch {
    pendingQueue.value = []
  }
}
const saveQueue = () => {
  localStorage.setItem(OFFLINE_KEY, JSON.stringify(pendingQueue.value))
}

const handleWorkOrderScan = async (value: string) => {
  workOrderKeyword.value = value.replace(/^MES-WO:/i, '').trim()
  await searchWorkOrders(true)
}

const searchWorkOrders = async (autoSelect = false) => {
  const keyword = workOrderKeyword.value.trim()
  if (!keyword) return
  searched.value = true
  try {
    const res: any = await getWorkOrderPage({ current: 1, size: 8, keyword })
    const rows = res?.data?.records || []
    searchResults.value = rows
    if (rows.length) {
      const exact = rows.find((r: any) => String(r.orderNo) === keyword || String(r.id) === keyword)
      if (exact && (autoSelect || rows.length === 1)) {
        await selectOrder(exact)
      } else if (autoSelect) {
        await selectOrder(rows[0])
      }
    }
  } catch (e: any) {
    ElMessage.error(e?.message || t('查询工单失败'))
  }
}

const selectOrder = async (row: any) => {
  try {
    const res: any = await getWorkOrderDetail(row.id)
    currentOrder.value = res?.data || row
    searchResults.value = []
    reportForm.reportQuantity = 1
    reportForm.qualifiedQuantity = 1
    reportForm.defectiveQuantity = 0
    reportForm.sn = ''
    reportForm.snEnd = ''
  } catch (e: any) {
    ElMessage.error(e?.message || t('加载工单失败'))
  }
}

const refreshOrder = async () => {
  if (!currentOrder.value?.id) return
  await selectOrder(currentOrder.value)
}

const runAction = async (action: 'issue' | 'start' | 'complete') => {
  if (!currentOrder.value?.id || actionLoading.value) return
  actionLoading.value = true
  try {
    const id = currentOrder.value.id
    if (action === 'issue') await issueWorkOrder(Number(id))
    else if (action === 'start') await startWorkOrder(Number(id))
    else await completeWorkOrder(Number(id))
    ElMessage.success(t('操作成功'))
    await refreshOrder()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('操作失败'))
  } finally {
    actionLoading.value = false
  }
}

const buildReportPayload = (order: any, form: any) => ({
  workOrderId: Number(order.id),
  reportQuantity: form.reportQuantity,
  qualifiedQuantity: form.qualifiedQuantity,
  defectiveQuantity: form.defectiveQuantity,
  snStart: form.sn || undefined,
  snEnd: form.snEnd || undefined,
})

const submitCurrentReport = async () => {
  if (!currentOrder.value?.id || reportSubmitting.value) return
  if (reportForm.qualifiedQuantity + reportForm.defectiveQuantity > reportForm.reportQuantity) {
    ElMessage.warning(t('合格数量与不良数量之和不能超过报工数量'))
    return
  }
  reportSubmitting.value = true
  try {
    if (!navigator.onLine) throw new Error('offline')
    await submitReport(buildReportPayload(currentOrder.value, reportForm))
    ElMessage.success(t('报工成功'))
    await refreshOrder()
  } catch (e: any) {
    const offline = !navigator.onLine || e?.message === 'offline' || e?.code === 'ERR_NETWORK'
    if (offline) {
      pendingQueue.value.push({
        id: `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
        orderId: String(currentOrder.value.id),
        orderNo: currentOrder.value.orderNo,
        reportQuantity: reportForm.reportQuantity,
        qualifiedQuantity: reportForm.qualifiedQuantity,
        defectiveQuantity: reportForm.defectiveQuantity,
        sn: reportForm.sn,
        snEnd: reportForm.snEnd,
      })
      saveQueue()
      ElMessage.warning(t('网络不可用，报工已加入离线队列'))
    } else {
      ElMessage.error(e?.response?.data?.message || e?.message || t('报工失败'))
    }
  } finally {
    reportSubmitting.value = false
  }
}

const syncQueue = async () => {
  if (!pendingQueue.value.length || syncing.value) return
  syncing.value = true
  let success = 0
  const remaining: OfflineReport[] = []
  for (const item of pendingQueue.value) {
    try {
      await submitReport({
        workOrderId: Number(item.orderId),
        reportQuantity: item.reportQuantity,
        qualifiedQuantity: item.qualifiedQuantity,
        defectiveQuantity: item.defectiveQuantity,
        snStart: item.sn || undefined,
        snEnd: item.snEnd || undefined,
      })
      success++
    } catch {
      remaining.push(item)
    }
  }
  pendingQueue.value = remaining
  saveQueue()
  syncing.value = false
  if (success) ElMessage.success(t('已同步 {n} 条离线报工', { n: success }))
  if (currentOrder.value) refreshOrder()
}

const removeQueue = (index: number) => {
  pendingQueue.value.splice(index, 1)
  saveQueue()
}

const handleTraceScan = async (sn: string) => {
  const value = sn.trim()
  if (!value) return
  traceLoading.value = true
  traceSearched.value = true
  try {
    const res: any = await forwardTrace(value)
    const data = res?.data || res
    traceResult.value = data && (data.sn || data.workOrderCode || data.steps) ? data : null
    if (!traceResult.value) ElMessage.warning(t('未查询到该 SN 的追溯记录'))
  } catch (e: any) {
    traceResult.value = null
    ElMessage.error(e?.response?.data?.message || e?.message || t('追溯查询失败'))
  } finally {
    traceLoading.value = false
  }
}

const toggleLocale = () => {
  locale.value = locale.value === 'en-US' ? 'zh-CN' : 'en-US'
  localStorage.setItem('locale', locale.value)
}

const handleOnline = () => { online.value = true; if (pendingQueue.value.length) syncQueue() }
const handleOffline = () => { online.value = false }

onMounted(() => {
  loadQueue()
  window.addEventListener('online', handleOnline)
  window.addEventListener('offline', handleOffline)
})
onUnmounted(() => {
  window.removeEventListener('online', handleOnline)
  window.removeEventListener('offline', handleOffline)
})
</script>

<style scoped>
.operator-page {
  position: relative;
  min-height: 100vh;
  padding: 22px;
  background: var(--bg-app);
  color: var(--text-primary);
  display: flex;
  flex-direction: column;
  gap: 18px;
  overflow: hidden;
}
.operator-ambient {
  position: fixed;
  inset: 0;
  pointer-events: none;
  background: var(--layout-ambient);
  z-index: 0;
}
.operator-page > *:not(.operator-ambient) {
  position: relative;
  z-index: 1;
}

/* Top bar */
.operator-topbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
  width: 100%;
  max-width: 1680px;
  margin: 0 auto;
  padding: 14px 18px;
  background: var(--bg-card);
  border: 1px solid var(--border-color);
  border-radius: var(--radius-xl, 20px);
  box-shadow: var(--shadow-sm);
}
.brand { display: flex; align-items: center; gap: 14px; min-width: 0; }
.brand-mark {
  width: 48px;
  height: 48px;
  border-radius: 14px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  background: var(--gradient-primary);
  box-shadow: 0 10px 24px -10px rgba(59, 130, 246, 0.8);
  flex-shrink: 0;
}
.brand-text h1 { margin: 0; font-size: 22px; font-weight: 800; letter-spacing: 0.2px; color: var(--text-primary); }
.brand-text p { margin: 2px 0 0; font-size: 12.5px; color: var(--text-tertiary); }
.topbar-tools { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.tool-btn { min-height: 38px; border-radius: var(--radius-md, 10px); }
.tool-btn :deep(.el-icon + span) { margin-left: 6px; }
.icon-btn { width: 38px; padding: 0; }
.status-pill {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: 38px;
  padding: 0 14px;
  border-radius: 999px;
  font-size: 13px;
  font-weight: 600;
  border: 1px solid var(--border-color);
  background: var(--bg-elevated);
  color: var(--text-secondary);
}
.status-dot { width: 8px; height: 8px; border-radius: 50%; background: var(--text-muted); }
.status-pill.is-online { color: var(--success); border-color: rgba(16, 185, 129, 0.35); background: var(--success-light); }
.status-pill.is-online .status-dot { background: var(--success); box-shadow: 0 0 0 4px rgba(16, 185, 129, 0.16); }
.status-pill.is-offline { color: var(--danger); border-color: rgba(239, 68, 68, 0.35); background: var(--danger-light); }
.status-pill.is-offline .status-dot { background: var(--danger); box-shadow: 0 0 0 4px rgba(239, 68, 68, 0.16); }

/* Grid and panels */
.operator-grid {
  display: grid;
  grid-template-columns: minmax(300px, 0.95fr) minmax(430px, 1.35fr) minmax(290px, 0.85fr);
  gap: 18px;
  align-items: start;
  width: 100%;
  max-width: 1680px;
  margin: 0 auto;
}
.panel {
  background: var(--bg-card);
  border: 1px solid var(--border-color);
  border-radius: var(--radius-xl, 20px);
  padding: 20px;
  display: flex;
  flex-direction: column;
  gap: 16px;
  box-shadow: var(--shadow-sm);
  min-height: 560px;
  transition: border-color 0.2s ease, box-shadow 0.2s ease;
}
.order-panel { border-color: rgba(59, 130, 246, 0.28); box-shadow: var(--shadow-md); }
.tone-in-production .order-panel { border-color: rgba(59, 130, 246, 0.5); }
.tone-completed .order-panel, .tone-closed .order-panel { border-color: rgba(16, 185, 129, 0.35); }
.tone-pending-qc .order-panel { border-color: rgba(245, 158, 11, 0.45); }

.panel-head { display: flex; align-items: center; gap: 12px; }
.panel-head-text { flex: 1; min-width: 0; }
.panel-head-text h2 { margin: 0; font-size: 17px; font-weight: 700; color: var(--text-primary); }
.panel-head-text p { margin: 2px 0 0; font-size: 12.5px; color: var(--text-tertiary); }
.panel-icon {
  width: 38px;
  height: 38px;
  border-radius: 12px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  background: var(--accent-light);
  color: var(--accent);
}
.panel-icon.blue { background: rgba(59, 130, 246, 0.14); color: #60a5fa; }
.panel-icon.green { background: var(--success-light); color: var(--success); }
.panel-icon.purple { background: rgba(139, 92, 246, 0.14); color: #8b5cf6; }
html.light .panel-icon.blue { color: var(--accent); }
html.light .panel-icon.purple { color: #7c3aed; }

.status-tag { flex-shrink: 0; font-weight: 700; }

/* Scan panel */
.manual-row { display: flex; gap: 8px; width: 100%; }
.manual-row :deep(.el-input) { flex: 1; min-width: 0; }
.manual-row :deep(.el-button) { border-radius: var(--radius-md, 10px); }
.scan-tip {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 10px 12px;
  border-radius: 12px;
  background: var(--bg-elevated);
  border: 1px dashed var(--border-color);
  color: var(--text-tertiary);
  font-size: 12px;
  line-height: 1.5;
}
.scan-tip .el-icon { color: var(--accent); margin-top: 1px; flex-shrink: 0; }
.order-results { display: flex; flex-direction: column; gap: 8px; }
.order-pick {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  width: 100%;
  padding: 12px 14px;
  border-radius: 13px;
  border: 1px solid var(--border-color);
  background: var(--bg-elevated);
  color: var(--text-primary);
  cursor: pointer;
  text-align: left;
  transition: border-color 0.2s ease, transform 0.2s ease, background 0.2s ease;
}
.order-pick:hover { border-color: var(--accent); background: var(--accent-light); transform: translateY(-1px); }
.order-pick-main { display: flex; flex-direction: column; gap: 3px; min-width: 0; }
.order-pick-no { font-weight: 700; font-size: 15px; }
.order-pick-product { font-size: 12px; color: var(--text-tertiary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.quick-steps { display: grid; grid-template-columns: repeat(3, 1fr); gap: 8px; }
.quick-steps .step {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 12px 10px;
  border-radius: 13px;
  background: var(--bg-elevated);
  border: 1px solid var(--border-light);
  font-size: 11.5px;
  color: var(--text-tertiary);
  text-align: center;
  line-height: 1.4;
}
.quick-steps b { color: var(--accent); font-size: 13px; letter-spacing: 0.5px; }
.queue-card {
  margin-top: auto;
  padding: 14px;
  border-radius: 14px;
  background: var(--bg-elevated);
  border: 1px solid var(--border-light);
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.queue-header { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.queue-title { font-size: 13px; font-weight: 600; color: var(--text-secondary); }
.queue-list { display: flex; flex-direction: column; gap: 8px; max-height: 180px; overflow: auto; }
.queue-item { display: flex; justify-content: space-between; align-items: center; gap: 8px; padding: 8px 10px; border-radius: 10px; background: var(--bg-hover); }
.queue-item-main { display: flex; flex-direction: column; gap: 2px; font-size: 12px; color: var(--text-tertiary); }
.queue-item-main b { font-size: 13px; color: var(--text-primary); }
.queue-empty { font-size: 12px; color: var(--text-muted); line-height: 1.6; }

/* Current order */
.empty-order {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  text-align: center;
  padding: 30px 20px;
  color: var(--text-tertiary);
}
.empty-icon {
  width: 86px;
  height: 86px;
  border-radius: 26px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: var(--accent);
  background: var(--accent-light);
  border: 1px dashed rgba(59, 130, 246, 0.4);
  margin-bottom: 4px;
}
.empty-order h3 { margin: 0; font-size: 18px; color: var(--text-primary); }
.empty-order p { margin: 0; max-width: 380px; font-size: 13px; line-height: 1.7; color: var(--text-tertiary); }

.order-hero {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
  padding: 18px;
  border-radius: 16px;
  background: linear-gradient(135deg, var(--accent-light), transparent 68%), var(--bg-elevated);
  border: 1px solid var(--border-light);
}
.order-main { min-width: 0; display: flex; flex-direction: column; gap: 6px; }
.order-eyebrow { font-size: 11px; letter-spacing: 0.8px; text-transform: uppercase; color: var(--text-tertiary); font-weight: 600; }
.order-no { font-size: 26px; font-weight: 800; letter-spacing: 0.2px; color: var(--text-primary); word-break: break-all; }
.order-product { display: flex; align-items: center; gap: 6px; font-size: 13.5px; color: var(--text-secondary); }
.order-product .el-icon { color: var(--accent); flex-shrink: 0; }
.order-tags { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 4px; }
.progress-ring {
  --progress: 0%;
  width: 94px;
  height: 94px;
  border-radius: 50%;
  background: conic-gradient(var(--accent) var(--progress), var(--bg-hover) 0);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  box-shadow: inset 0 0 0 1px var(--border-light);
}
.progress-ring-inner {
  width: 72px;
  height: 72px;
  border-radius: 50%;
  background: var(--bg-card);
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 1px;
}
.progress-ring-inner b { font-size: 19px; font-weight: 800; color: var(--text-primary); line-height: 1; }
.progress-ring-inner span { font-size: 10.5px; color: var(--text-tertiary); }

.qty-grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 10px; }
.qty-box {
  padding: 14px 12px;
  border-radius: 14px;
  background: var(--bg-elevated);
  border: 1px solid var(--border-light);
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.qty-label { font-size: 11.5px; font-weight: 600; color: var(--text-tertiary); }
.qty-box b { font-size: 24px; font-weight: 800; line-height: 1.1; color: var(--text-primary); font-variant-numeric: tabular-nums; }
.qty-box.is-success { border-color: rgba(16, 185, 129, 0.25); background: linear-gradient(160deg, var(--success-light), var(--bg-elevated) 65%); }
.qty-box.is-success b { color: var(--success); }
.qty-box.is-accent { border-color: rgba(59, 130, 246, 0.25); background: linear-gradient(160deg, var(--accent-light), var(--bg-elevated) 65%); }
.qty-box.is-accent b { color: var(--accent); }

.action-row { display: flex; gap: 10px; flex-wrap: wrap; }
.big-btn { min-height: 48px; font-size: 15px; font-weight: 600; padding: 0 20px; border-radius: 12px; }
.big-btn :deep(.el-icon + span) { margin-left: 7px; }
.ghost-btn { background: var(--bg-elevated); border-color: var(--border-color); color: var(--text-secondary); }
.report-box {
  margin-top: 2px;
  padding: 16px;
  border-radius: 16px;
  background: var(--bg-elevated);
  border: 1px solid var(--border-light);
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.report-head { display: flex; align-items: center; gap: 10px; }
.report-head h3 { margin: 0; font-size: 15px; color: var(--text-primary); }
.qty-inputs { display: grid; grid-template-columns: repeat(3, 1fr); gap: 10px; }
.qty-inputs label { display: flex; flex-direction: column; gap: 6px; font-size: 12px; font-weight: 600; color: var(--text-tertiary); }
.qty-inputs :deep(.el-input-number) { width: 100%; }
.qty-inputs :deep(.el-input__inner) { text-align: left; font-weight: 700; }
.sn-row :deep(.el-input) { flex: 1; }
.report-submit { width: 100%; margin-top: 2px; }
.order-next { margin-top: auto; }
.hint { display: flex; align-items: center; gap: 6px; font-size: 12.5px; color: var(--text-tertiary); margin: 0; }
.hint.is-warning { color: var(--warning); }
.empty-inline {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 18px 12px;
  border-radius: 12px;
  background: var(--bg-elevated);
  border: 1px dashed var(--border-color);
  color: var(--text-tertiary);
  font-size: 12.5px;
  text-align: center;
}

/* Traceability */
.inline-loading { display: flex; align-items: center; justify-content: center; gap: 8px; padding: 24px; color: var(--text-tertiary); font-size: 13px; }
.trace-result { display: flex; flex-direction: column; gap: 12px; }
.trace-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  padding: 14px;
  border-radius: 14px;
  background: var(--bg-elevated);
  border: 1px solid var(--border-light);
}
.trace-label { font-size: 11.5px; color: var(--text-tertiary); }
.trace-sn { margin-top: 3px; font-size: 16px; font-weight: 700; color: var(--text-primary); word-break: break-all; }
.trace-info-grid { display: grid; grid-template-columns: repeat(2, 1fr); gap: 8px; }
.trace-info-grid > div { padding: 10px 12px; border-radius: 12px; background: var(--bg-elevated); border: 1px solid var(--border-light); display: flex; flex-direction: column; gap: 3px; min-width: 0; }
.trace-info-grid span { font-size: 11px; color: var(--text-tertiary); }
.trace-info-grid b { font-size: 12.5px; color: var(--text-primary); font-weight: 600; word-break: break-all; }
.trace-timeline { padding-left: 4px; margin-top: 4px; }
.trace-step-title { font-size: 13px; font-weight: 600; color: var(--text-primary); }
.trace-placeholder {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  text-align: center;
  padding: 26px 12px;
  color: var(--text-tertiary);
  border: 1px dashed var(--border-color);
  border-radius: 14px;
  background: var(--bg-elevated);
}
.placeholder-icon {
  width: 68px;
  height: 68px;
  border-radius: 20px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: #8b5cf6;
  background: rgba(139, 92, 246, 0.12);
  margin-bottom: 2px;
}
.trace-placeholder p { margin: 0; font-size: 14px; font-weight: 600; color: var(--text-secondary); }
.trace-placeholder span { font-size: 12px; color: var(--text-muted); line-height: 1.6; max-width: 240px; }
.cell-code { font-family: Consolas, 'SFMono-Regular', monospace; }
.trace-loading { font-size: 12px; color: var(--text-tertiary); }

/* Responsive */
@media (max-width: 1280px) {
  .operator-grid { grid-template-columns: minmax(300px, 0.95fr) minmax(420px, 1.35fr); }
  .trace-panel { grid-column: 1 / -1; min-height: 0; }
  .trace-panel .trace-placeholder { min-height: 150px; }
}
@media (max-width: 900px) {
  .operator-page { padding: 14px; }
  .operator-grid { grid-template-columns: 1fr; }
  .panel { min-height: 0; padding: 16px; }
  .trace-panel { grid-column: auto; }
  .order-hero { padding: 14px; }
}
@media (max-width: 560px) {
  .operator-topbar { padding: 12px; }
  .brand-text h1 { font-size: 19px; }
  .topbar-tools { width: 100%; }
  .topbar-tools .tool-btn { flex: 1; }
  .qty-grid, .qty-inputs, .quick-steps { grid-template-columns: 1fr; }
  .qty-grid { grid-template-columns: repeat(3, 1fr); }
  .qty-box b { font-size: 20px; }
  .progress-ring { width: 78px; height: 78px; }
  .progress-ring-inner { width: 60px; height: 60px; }
  .progress-ring-inner b { font-size: 16px; }
  .order-no { font-size: 21px; }
  .sn-row { flex-direction: column; }
}
@media (prefers-reduced-motion: reduce) {
  .order-pick, .panel { transition: none; }
}
</style>
