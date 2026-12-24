<template>
  <div class="operator-page">
    <header class="operator-header">
      <div class="brand">
        <el-icon size="28"><Cellphone /></el-icon>
        <div>
          <h1>{{ $t('操作员模式') }}</h1>
          <p>{{ $t('触控报工 · 扫码选单 · 离线暂存') }}</p>
        </div>
      </div>
      <div class="header-tools">
        <el-tag :type="online ? 'success' : 'danger'" effect="dark" round>
          {{ online ? $t('在线') : $t('离线') }}
        </el-tag>
        <el-button v-if="pendingQueue.length" type="warning" :loading="syncing" @click="syncQueue">
          {{ $t('同步离线报工（{n}）', { n: pendingQueue.length }) }}
        </el-button>
        <el-button @click="toggleLocale">{{ locale === 'en-US' ? '中文' : 'EN' }}</el-button>
        <el-button @click="router.push('/dashboard')">{{ $t('返回主界面') }}</el-button>
      </div>
    </header>

    <div class="operator-grid">
      <section class="panel scan-panel">
        <h2><el-icon><Document /></el-icon>{{ $t('扫描 / 输入工单') }}</h2>
        <BarcodeScanner :placeholder="$t('扫描工单条码，或输入工单号 / 工单ID')" @scan="handleWorkOrderScan" />
        <div v-if="showQuickInput" class="manual-row">
          <el-input v-model="workOrderKeyword" size="large" :placeholder="$t('工单号或关键字')" @keyup.enter="searchWorkOrders" />
          <el-button size="large" type="primary" @click="searchWorkOrders">{{ $t('查询') }}</el-button>
        </div>
        <div v-if="searchResults.length" class="order-results">
          <button v-for="item in searchResults" :key="item.id" class="order-pick" @click="selectOrder(item)">
            <span class="order-pick-no">{{ item.orderNo }}</span>
            <span class="order-pick-product">{{ item.productName }} · {{ item.productModel || '-' }}</span>
            <el-tag size="small" :type="statusTag(item.status)">{{ statusText(item.status) }}</el-tag>
          </button>
        </div>
        <p v-if="!searchResults.length && searched" class="hint">{{ $t('未找到匹配工单，请检查条码或工单号') }}</p>
      </section>

      <section class="panel order-panel">
        <h2><el-icon><CircleCheck /></el-icon>{{ $t('当前工单') }}</h2>
        <div v-if="!currentOrder" class="empty-order">
          <el-icon size="44"><Document /></el-icon>
          <p>{{ $t('请先扫描或输入工单') }}</p>
        </div>
        <template v-else>
          <div class="order-head">
            <div>
              <div class="order-no">{{ currentOrder.orderNo }}</div>
              <div class="order-product">{{ currentOrder.productName }} · {{ currentOrder.productModel || '-' }}</div>
            </div>
            <el-tag :type="statusTag(currentOrder.status)" size="large">{{ statusText(currentOrder.status) }}</el-tag>
          </div>
          <div class="qty-grid">
            <div class="qty-box"><span>{{ $t('计划数量') }}</span><b>{{ currentOrder.planQuantity }}</b></div>
            <div class="qty-box"><span>{{ $t('已完成') }}</span><b>{{ currentOrder.completedQuantity || 0 }}</b></div>
            <div class="qty-box"><span>{{ $t('剩余') }}</span><b>{{ remainingQty }}</b></div>
          </div>

          <div class="action-row">
            <el-button v-if="currentOrder.status === 'CREATED'" size="large" type="primary" class="big-btn" :loading="actionLoading" @click="runAction('issue')">{{ $t('下达工单') }}</el-button>
            <el-button v-if="currentOrder.status === 'ISSUED'" size="large" type="primary" class="big-btn" :loading="actionLoading" @click="runAction('start')">{{ $t('开始生产') }}</el-button>
            <el-button v-if="canComplete" size="large" type="success" class="big-btn" :loading="actionLoading" @click="runAction('complete')">{{ $t('完成工单') }}</el-button>
            <el-button size="large" @click="refreshOrder">{{ $t('刷新') }}</el-button>
          </div>

          <template v-if="currentOrder.status === 'IN_PRODUCTION'">
            <div class="report-box">
              <h3>{{ $t('快速报工') }}</h3>
              <div class="qty-inputs">
                <label>{{ $t('本次报工') }}<el-input-number v-model="reportForm.reportQuantity" :min="1" size="large" /></label>
                <label>{{ $t('合格数量') }}<el-input-number v-model="reportForm.qualifiedQuantity" :min="0" size="large" /></label>
                <label>{{ $t('不良数量') }}<el-input-number v-model="reportForm.defectiveQuantity" :min="0" size="large" /></label>
              </div>
              <div class="manual-row">
                <el-input v-model="reportForm.sn" size="large" :placeholder="$t('起始 SN（可选）')" clearable />
                <el-input v-model="reportForm.snEnd" size="large" :placeholder="$t('结束 SN（可选）')" clearable />
              </div>
              <el-button size="large" type="primary" class="big-btn report-submit" :loading="reportSubmitting" @click="submitCurrentReport">
                <el-icon><Check /></el-icon>{{ $t('提交报工') }}
              </el-button>
              <p v-if="!online" class="hint">{{ $t('当前离线：报工将暂存在本机，恢复网络后点击同步') }}</p>
            </div>
          </template>
        </template>
      </section>

      <section class="panel trace-panel">
        <h2><el-icon><Search /></el-icon>{{ $t('质量追溯查询') }}</h2>
        <BarcodeScanner :placeholder="$t('扫描 / 输入产品 SN 查询追溯链路')" @scan="handleTraceScan" />
        <div v-if="traceLoading" class="hint">{{ $t('查询中...') }}</div>
        <div v-else-if="traceResult" class="trace-result">
          <div class="trace-head">
            <span class="cell-code">{{ traceResult.sn }}</span>
            <el-tag :type="traceResult.qualityResult === 'PASS' ? 'success' : 'danger'">{{ traceResult.qualityResult || '-' }}</el-tag>
          </div>
          <div class="trace-meta">{{ $t('工单：{no}', { no: traceResult.workOrderCode || '-' }) }}</div>
          <el-timeline v-if="traceResult.steps?.length">
            <el-timeline-item v-for="(step, i) in traceResult.steps" :key="i" :timestamp="step.createTime?.substring(0, 16) || '-'" placement="top">
              <div>{{ step.stepName || step.processStep || '-' }}</div>
              <div class="hint">{{ $t('检验结果：{result}', { result: step.qualityResult || '-' }) }}</div>
            </el-timeline-item>
          </el-timeline>
          <p v-else class="hint">{{ $t('暂无工序追溯记录') }}</p>
        </div>
        <p v-else-if="traceSearched" class="hint">{{ $t('未查询到该 SN 的追溯记录') }}</p>
        <div v-if="pendingQueue.length" class="queue-box">
          <div class="queue-title">{{ $t('离线报工队列') }}</div>
          <div v-for="(item, idx) in pendingQueue" :key="item.id" class="queue-item">
            <span>{{ item.orderNo }} · {{ $t('报工 {qty}', { qty: item.reportQuantity }) }}</span>
            <el-button link type="danger" size="small" @click="removeQueue(idx)">{{ $t('移除') }}</el-button>
          </div>
        </div>
      </section>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { Cellphone, Document, CircleCheck, Search, Check } from '@element-plus/icons-vue'
import BarcodeScanner from '@/components/BarcodeScanner.vue'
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
const online = ref(typeof navigator === 'undefined' ? true : navigator.onLine)
const showQuickInput = ref(true)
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
.operator-page { min-height: 100vh; padding: 20px; background: var(--bg-page, var(--bg-body, #f5f7fa)); display: flex; flex-direction: column; gap: 18px; }
.operator-header { display: flex; align-items: center; justify-content: space-between; gap: 16px; flex-wrap: wrap; }
.brand { display: flex; align-items: center; gap: 12px; }
.brand h1 { margin: 0; font-size: 24px; color: var(--text-primary); }
.brand p { margin: 2px 0 0; font-size: 13px; color: var(--text-muted); }
.header-tools { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.operator-grid { display: grid; grid-template-columns: 1.1fr 1.3fr 1fr; gap: 18px; align-items: start; }
.panel { background: var(--bg-card); border: 1px solid var(--border-light); border-radius: 16px; padding: 18px; display: flex; flex-direction: column; gap: 14px; min-height: 320px; }
.panel h2 { margin: 0; display: flex; align-items: center; gap: 8px; font-size: 18px; color: var(--text-primary); }
.manual-row { display: flex; gap: 8px; }
.manual-row :deep(.el-input) { flex: 1; }
.order-results { display: flex; flex-direction: column; gap: 8px; }
.order-pick { display: flex; flex-direction: column; align-items: flex-start; gap: 4px; padding: 12px 14px; border-radius: 12px; border: 1px solid var(--border-color); background: var(--bg-hover); cursor: pointer; text-align: left; color: var(--text-primary); }
.order-pick:hover { border-color: var(--accent); }
.order-pick-no { font-weight: 700; font-size: 16px; }
.order-pick-product { font-size: 13px; color: var(--text-muted); }
.order-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; }
.order-no { font-size: 22px; font-weight: 800; color: var(--text-primary); }
.order-product { font-size: 14px; color: var(--text-muted); margin-top: 4px; }
.qty-grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 10px; }
.qty-box { padding: 12px; border-radius: 12px; background: var(--bg-hover); display: flex; flex-direction: column; gap: 6px; }
.qty-box span { font-size: 12px; color: var(--text-muted); }
.qty-box b { font-size: 20px; color: var(--text-primary); }
.action-row { display: flex; gap: 10px; flex-wrap: wrap; }
.big-btn { min-height: 48px; font-size: 16px; padding: 0 22px; }
.report-box { border-top: 1px dashed var(--border-color); padding-top: 12px; display: flex; flex-direction: column; gap: 12px; }
.report-box h3 { margin: 0; font-size: 16px; color: var(--text-primary); }
.qty-inputs { display: grid; grid-template-columns: repeat(3, 1fr); gap: 10px; }
.qty-inputs label { display: flex; flex-direction: column; gap: 4px; font-size: 12px; color: var(--text-muted); }
.qty-inputs :deep(.el-input-number) { width: 100%; }
.report-submit { width: 100%; }
.empty-order { flex: 1; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 8px; color: var(--text-muted); }
.hint { font-size: 13px; color: var(--text-muted); margin: 0; }
.trace-result { display: flex; flex-direction: column; gap: 10px; }
.trace-head { display: flex; justify-content: space-between; align-items: center; gap: 8px; }
.trace-meta { font-size: 13px; color: var(--text-muted); }
.queue-box { border-top: 1px dashed var(--border-color); padding-top: 10px; display: flex; flex-direction: column; gap: 6px; }
.queue-title { font-size: 13px; font-weight: 600; color: var(--text-secondary); }
.queue-item { display: flex; justify-content: space-between; align-items: center; font-size: 13px; gap: 8px; }
.cell-code { font-family: Consolas, monospace; font-weight: 600; }
@media (max-width: 1100px) { .operator-grid { grid-template-columns: 1fr; } }
@media (max-width: 640px) { .operator-page { padding: 12px; } .qty-grid, .qty-inputs { grid-template-columns: 1fr; } }
</style>
