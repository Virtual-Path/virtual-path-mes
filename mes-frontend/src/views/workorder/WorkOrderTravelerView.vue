<template>
  <div class="traveler-page">
    <div class="traveler-toolbar no-print">
      <el-button @click="router.push('/workorder')">{{ $t('返回工单列表') }}</el-button>
      <el-button type="primary" :disabled="!order" @click="printSheet">{{ $t('打印') }}</el-button>
    </div>

    <div v-if="loading" class="traveler-loading">{{ $t('加载中...') }}</div>
    <div v-else-if="!order" class="traveler-loading">{{ $t('加载流转单失败') }}</div>
    <div v-else class="traveler-sheet">
      <header class="sheet-header">
        <div>
          <h1>{{ $t('流转单') }}</h1>
          <p class="sheet-subtitle">Virtual Path MES</p>
        </div>
        <div class="sheet-barcode">
          <div class="barcode-text">MES-WO:{{ order.orderNo }}</div>
          <div class="barcode-bars" aria-hidden="true"></div>
        </div>
      </header>

      <section>
        <h2>{{ $t('工单信息') }}</h2>
        <table class="sheet-table">
          <tbody>
            <tr>
              <th>{{ $t('工单编号') }}</th><td>{{ order.orderNo }}</td>
              <th>{{ $t('工单状态') }}</th><td>{{ statusText(order.status) }}</td>
            </tr>
            <tr>
              <th>{{ $t('产品名称') }}</th><td>{{ order.productName || '-' }}</td>
              <th>{{ $t('产品型号') }}</th><td>{{ order.productModel || '-' }}</td>
            </tr>
            <tr>
              <th>{{ $t('计划数量') }}</th><td>{{ order.planQuantity }}</td>
              <th>{{ $t('已完成') }}</th><td>{{ order.completedQuantity || 0 }}</td>
            </tr>
            <tr>
              <th>{{ $t('优先级') }}</th><td>{{ order.priority || '-' }}</td>
              <th>{{ $t('创建时间') }}</th><td>{{ fmt(order.createTime) }}</td>
            </tr>
            <tr>
              <th>{{ $t('计划开始') }}</th><td>{{ fmt(order.plannedStartTime) }}</td>
              <th>{{ $t('计划结束') }}</th><td>{{ fmt(order.plannedEndTime) }}</td>
            </tr>
          </tbody>
        </table>
      </section>

      <section>
        <h2>{{ $t('工艺步骤') }}</h2>
        <table class="sheet-table">
          <thead>
            <tr>
              <th>{{ $t('工序号') }}</th>
              <th>{{ $t('工序名称') }}</th>
              <th>{{ $t('标准工时（分钟）') }}</th>
              <th>{{ $t('操作员') }}</th>
              <th>{{ $t('日期') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="step in steps" :key="step.id || step.stepNo">
              <td>{{ step.stepNo || step.sequence || '-' }}</td>
              <td>{{ step.stepName || '-' }}</td>
              <td>{{ step.durationMin ?? '-' }}</td>
              <td></td>
              <td></td>
            </tr>
            <tr v-if="!steps.length"><td colspan="5" class="empty-cell">-</td></tr>
          </tbody>
        </table>
      </section>

      <section>
        <h2>{{ $t('物料需求') }}</h2>
        <table class="sheet-table">
          <thead>
            <tr>
              <th>{{ $t('物料编码') }}</th>
              <th>{{ $t('物料名称') }}</th>
              <th>{{ $t('需求数量') }}</th>
              <th>{{ $t('已领数量') }}</th>
              <th>{{ $t('单位') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in materialItems" :key="item.materialId">
              <td>{{ item.materialCode || item.materialId || '-' }}</td>
              <td>{{ item.materialName || '-' }}</td>
              <td>{{ fmtQty(item.requiredQuantity ?? item.quantity) }}</td>
              <td>{{ fmtQty(item.issuedQuantity ?? 0) }}</td>
              <td>{{ item.unit || '-' }}</td>
            </tr>
            <tr v-if="!materialItems.length"><td colspan="5" class="empty-cell">-</td></tr>
          </tbody>
        </table>
      </section>

      <section>
        <h2>{{ $t('报工记录') }}</h2>
        <table class="sheet-table">
          <thead>
            <tr>
              <th>{{ $t('报工时间') }}</th>
              <th>{{ $t('报工数量') }}</th>
              <th>{{ $t('合格数量') }}</th>
              <th>{{ $t('不良数量') }}</th>
              <th>{{ $t('审核状态') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="report in reports" :key="report.id">
              <td>{{ fmt(report.reportTime) }}</td>
              <td>{{ report.reportQuantity }}</td>
              <td>{{ report.qualifiedQuantity }}</td>
              <td>{{ report.defectiveQuantity }}</td>
              <td>{{ report.auditStatus || '-' }}</td>
            </tr>
            <tr v-if="!reports.length"><td colspan="5" class="empty-cell">-</td></tr>
          </tbody>
        </table>
      </section>

      <footer class="sheet-sign">
        <div>{{ $t('签名确认') }}</div>
        <div class="sign-grid">
          <span>{{ $t('操作员') }}: ____________________</span>
          <span>{{ $t('日期') }}: ____________________</span>
        </div>
      </footer>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { getWorkOrderDetail, getWorkOrderReports, getWorkOrderMaterials, getTemplateDetailInfo } from '@/api/services'

const route = useRoute()
const router = useRouter()
const { t } = useI18n()
const loading = ref(true)
const order = ref<any>(null)
const steps = ref<any[]>([])
const materialItems = ref<any[]>([])
const reports = ref<any[]>([])

const statusText = (status?: string) => {
  const map: Record<string, string> = {
    CREATED: t('已创建'), ISSUED: t('已下达'), IN_PRODUCTION: t('生产中'),
    PENDING_QC: t('待质检'), COMPLETED: t('已完成'), CLOSED: t('已关闭'),
  }
  return status ? (map[status] || status) : '-'
}

const fmt = (value?: string) => (value ? String(value).replace('T', ' ').substring(0, 19) : '-')
const fmtQty = (value: any) => {
  const n = Number(value)
  return Number.isFinite(n) ? String(Number(n.toFixed(4))) : '0'
}

const load = async () => {
  loading.value = true
  try {
    const id = route.params.id as string
    const detailRes: any = await getWorkOrderDetail(id)
    order.value = detailRes?.data || detailRes
    const tasks: Promise<any>[] = []
    if (order.value?.processTemplateId) {
      tasks.push(getTemplateDetailInfo(Number(order.value.processTemplateId))
        .then((res: any) => { steps.value = (res?.data || res)?.steps || [] })
        .catch(() => { steps.value = [] }))
    }
    tasks.push(getWorkOrderMaterials(id)
      .then((res: any) => { materialItems.value = (res?.data || res)?.items || [] })
      .catch(() => { materialItems.value = [] }))
    tasks.push(getWorkOrderReports(id)
      .then((res: any) => { reports.value = res?.data || res || [] })
      .catch(() => { reports.value = [] }))
    await Promise.all(tasks)
  } catch {
    order.value = null
  } finally {
    loading.value = false
  }
}

const printSheet = () => window.print()

onMounted(load)
</script>

<style scoped>
.traveler-page { min-height: 100vh; background: #eef1f5; padding: 20px; color: #111827; }
.traveler-toolbar { max-width: 900px; margin: 0 auto 12px; display: flex; justify-content: space-between; }
.traveler-sheet { max-width: 900px; margin: 0 auto; background: #fff; padding: 32px 36px; box-shadow: 0 4px 20px rgba(0,0,0,.08); border-radius: 10px; }
.sheet-header { display: flex; justify-content: space-between; align-items: flex-start; border-bottom: 2px solid #111827; padding-bottom: 14px; margin-bottom: 18px; }
.sheet-header h1 { margin: 0; font-size: 26px; }
.sheet-subtitle { margin: 4px 0 0; font-size: 12px; color: #6b7280; letter-spacing: 1px; }
.sheet-barcode { text-align: center; }
.barcode-text { font-family: Consolas, monospace; font-weight: 700; font-size: 14px; margin-bottom: 4px; }
.barcode-bars { height: 34px; width: 190px; background: repeating-linear-gradient(90deg, #111 0 2px, transparent 2px 4px, #111 4px 5px, transparent 5px 8px, #111 8px 11px, transparent 11px 13px); }
section { margin-bottom: 18px; }
section h2 { font-size: 15px; margin: 0 0 8px; padding-bottom: 4px; border-bottom: 1px solid #d1d5db; }
.sheet-table { width: 100%; border-collapse: collapse; font-size: 12.5px; }
.sheet-table th, .sheet-table td { border: 1px solid #9ca3af; padding: 6px 8px; text-align: left; vertical-align: top; }
.sheet-table th { background: #f3f4f6; font-weight: 600; }
.sheet-table tbody th { width: 130px; }
.empty-cell { text-align: center; color: #9ca3af; }
.sheet-sign { margin-top: 24px; border-top: 1px solid #d1d5db; padding-top: 14px; font-size: 13px; }
.sign-grid { display: flex; justify-content: space-between; margin-top: 16px; gap: 20px; }
.traveler-loading { text-align: center; padding: 60px; color: #6b7280; }
@media print {
  .no-print { display: none !important; }
  .traveler-page { background: #fff; padding: 0; }
  .traveler-sheet { box-shadow: none; padding: 0; max-width: none; border-radius: 0; }
  @page { margin: 12mm; }
}
</style>
