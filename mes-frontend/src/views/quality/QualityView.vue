<template>
  <div class="page-wrapper">
    <div class="page-header">
      <div class="header-left">
        <div class="page-title">
          <el-icon><CircleCheck /></el-icon>
          <h1>{{ $t('质量管理') }}</h1>
        </div>
        <p class="page-desc">{{ $t('质量检验 · 不良品追踪 · 全程追溯') }}</p>
      </div>
      <div class="header-right">
        <el-button class="ai-btn" @click="aiVisible = true">
          <el-icon><MagicStick /></el-icon>
          {{ $t('AI 助手') }}
        </el-button>
        <el-button @click="openReverseTrace">
          <el-icon><Search /></el-icon>
          {{ $t('反向追溯') }}
        </el-button>
        <el-button type="primary" class="create-btn" @click="handleCreate">
          <el-icon><Plus /></el-icon>
          {{ $t('新建质检') }}
        </el-button>
      </div>
    </div>

    <div class="filter-bar">
      <el-input
        v-model="searchForm.sn"
        :placeholder="$t('搜索产品序列号...')"
        clearable
        class="search-input"
        @keyup.enter="handleSearch"
        @clear="handleSearch"
      >
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
      <el-select v-model="searchForm.result" :placeholder="$t('全部结果')" clearable class="status-select" @change="handleSearch">
        <el-option :label="$t('待检')" value="PENDING" />
        <el-option :label="$t('合格')" value="PASSED" />
        <el-option :label="$t('不合格')" value="FAILED" />
        <el-option :label="$t('返工')" value="REWORK" />
      </el-select>
      <el-button type="primary" :loading="loading" @click="handleSearch">{{ $t('查询') }}</el-button>
      <el-button @click="handleReset">{{ $t('重置') }}</el-button>
    </div>

    <div v-if="loading" class="card-grid">
      <el-skeleton v-for="i in 6" :key="i" animated>
        <template #template>
          <el-skeleton-item variant="rect" style="height: 200px; border-radius: var(--radius-lg)" />
        </template>
      </el-skeleton>
    </div>

    <div v-else class="card-grid">
      <div 
        v-for="row in tableData" 
        :key="row.id" 
        class="quality-card"
      >
        <div class="card-header">
          <span class="sn-text">{{ row.sn }}</span>
          <span :class="['status-dot', `status-dot--${resultOf(row.checkResult).tag}`]"></span>
        </div>

        <div class="card-body">
          <div class="quality-info">
            <el-icon class="info-icon"><Document /></el-icon>
            <div class="info-content">
              <span class="info-label">{{ $t('工单') }}</span>
              <span class="info-value">{{ row.workOrderNo || '-' }}</span>
            </div>
          </div>
          <div class="quality-info">
            <el-icon class="info-icon"><Grid /></el-icon>
            <div class="info-content">
              <span class="info-label">{{ $t('检验类型') }}</span>
              <span class="info-value">{{ checkTypeText(row.checkType) }}</span>
            </div>
          </div>
          <div class="quality-info">
            <el-icon class="info-icon"><Clock /></el-icon>
            <div class="info-content">
              <span class="info-label">{{ $t('检验时间') }}</span>
              <span class="info-value mono">{{ row.checkTime?.replace('T', ' ').substring(0, 16) || '-' }}</span>
            </div>
          </div>
          <div v-if="row.defectDesc" class="quality-info defect-info">
            <el-icon class="info-icon danger"><Warning /></el-icon>
            <div class="info-content">
              <span class="info-label">{{ $t('缺陷描述') }}</span>
              <span class="info-value defect-text" :title="row.defectDesc">{{ row.defectDesc }}</span>
            </div>
          </div>
        </div>

        <div class="card-footer">
          <span :class="['status-tag', `status-tag--${resultOf(row.checkResult).tag}`]">
            {{ resultOf(row.checkResult).text }}
          </span>
          <div class="card-actions" @click.stop>
            <el-tooltip v-if="!settings.traceability" :content="$t('质量追溯已在系统设置中关闭')" placement="top">
              <span><el-button type="primary" size="small" link disabled>{{ $t('追溯') }}</el-button></span>
            </el-tooltip>
            <el-button v-else type="primary" size="small" link @click="handleDetail(row)">{{ $t('追溯') }}</el-button>
            <el-button v-if="String(row.checkResult).toUpperCase() === 'PENDING'" type="success" size="small" link @click="handlePass(row)">{{ $t('合格') }}</el-button>
            <el-button v-if="String(row.checkResult).toUpperCase() === 'PENDING'" type="danger" size="small" link @click="handleFail(row)">{{ $t('不合格') }}</el-button>
            <el-button v-if="canDelete(row)" type="danger" size="small" link @click="handleDelete(row)">{{ $t('删除') }}</el-button>
          </div>
        </div>
      </div>
      
      <div v-if="tableData.length === 0 && !loading" class="empty-state">
        <el-icon size="48"><CircleCheck /></el-icon>
        <p>{{ $t('暂无质检数据') }}</p>
      </div>
    </div>
    <div class="pagination-wrapper">
      <el-pagination
        v-model:current-page="pagination.page"
        v-model:page-size="pagination.size"
        :total="pagination.total"
        :page-sizes="[12, 24, 48]"
        layout="total, sizes, prev, pager, next"
        @size-change="loadData"
        @current-change="loadData"
      />
    </div>

    <el-dialog v-model="createVisible" :title="$t('新建质检')" width="480px" :close-on-click-modal="false">
      <el-form :model="createForm" label-width="84px">
        <el-form-item :label="$t('关联工单')" required>
          <el-select
            v-model="createForm.workOrderId"
            filterable
            :placeholder="$t('请选择关联工单')"
            :loading="workOrderLoading"
            style="width: 100%"
          >
            <el-option
              v-for="wo in workOrderOptions"
              :key="wo.id"
              :label="`${wo.orderNo || wo.id} · ${wo.productName || ''}`"
              :value="wo.id"
            >
              <div class="wo-option">
                <span class="wo-code">{{ wo.orderNo || wo.id }}</span>
                <span class="wo-name">{{ wo.productName || '-' }}</span>
                <span class="wo-status">{{ workOrderStatusText(wo.status) }}</span>
              </div>
            </el-option>
          </el-select>
          <div v-if="selectedWorkOrder" class="form-hint">
            {{ $t('产品型号：{model} · 状态：{status}', { model: selectedWorkOrder.productModel || '-', status: workOrderStatusText(selectedWorkOrder.status) }) }}
          </div>
          <div v-else-if="!workOrderLoading && workOrderOptions.length === 0 && createVisible" class="form-hint">
            {{ $t('暂无可关联工单，请先在工单管理中创建工单') }}
          </div>
        </el-form-item>
        <el-form-item :label="$t('产品SN')" required>
          <el-input v-model="createForm.sn" :placeholder="$t('请输入产品序列号')" maxlength="100" clearable @keyup.enter="submitCreate" />
        </el-form-item>
        <el-form-item :label="$t('检验类型')" required>
          <el-select v-model="createForm.checkType" :placeholder="$t('请选择')" style="width: 100%">
            <el-option :label="$t('IPQC · 制程检验')" value="IPQC" />
            <el-option :label="$t('FQC · 最终检验')" value="FQC" />
            <el-option :label="$t('OQC · 出货检验')" value="OQC" />
          </el-select>
        </el-form-item>
        <el-form-item :label="$t('检验结果')" required>
          <el-select v-model="createForm.checkResult" :placeholder="$t('请选择')" style="width: 100%">
            <el-option :label="$t('待检')" value="PENDING" />
            <el-option :label="$t('合格')" value="PASSED" />
            <el-option :label="$t('不合格')" value="FAILED" />
            <el-option :label="$t('返工')" value="REWORK" />
          </el-select>
        </el-form-item>
        <el-form-item :label="$t('缺陷描述')">
          <el-input v-model="createForm.defectDesc" type="textarea" :rows="2" :placeholder="$t('检验不合格或返工时建议填写')" maxlength="500" />
        </el-form-item>
        <div class="create-hint">{{ $t('默认检验类型取自系统设置：{type}', { type: settings.defaultQcType }) }}</div>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">{{ $t('取消') }}</el-button>
        <el-button type="primary" :loading="createLoading" @click="submitCreate">{{ $t('创建') }}</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="traceVisible" :title="$t('质量追溯')" width="680px">
      <el-descriptions :column="2" border>
        <el-descriptions-item :label="$t('产品SN')">{{ traceData.sn || '-' }}</el-descriptions-item>
        <el-descriptions-item :label="$t('工单编号')">{{ traceData.workOrderCode || '-' }}</el-descriptions-item>
        <el-descriptions-item :label="$t('质检结果')">
          <span v-if="traceData.qualityResult" :class="['status-tag', `status-tag--${resultOf(traceData.qualityResult).tag}`]">
            {{ resultOf(traceData.qualityResult).text }}
          </span>
          <span v-else>-</span>
        </el-descriptions-item>
        <el-descriptions-item :label="$t('质检时间')">{{ traceData.qualityTime?.substring(0, 16) || '-' }}</el-descriptions-item>
      </el-descriptions>
      <el-divider>{{ $t('生产工序链路（{count}）', { count: traceData.steps?.length || 0 }) }}</el-divider>
      <div class="timeline-wrap">
        <el-timeline v-if="traceData.steps?.length">
          <el-timeline-item v-for="(step, i) in traceData.steps" :key="i" :timestamp="step.createTime?.substring(0, 16) || '-'" placement="top">
            <div class="step-name">{{ step.processStep || $t('工序 {n}', { n: Number(i) + 1 }) }}</div>
            <div class="step-operator">{{ $t('操作员ID：{operator} 物料批次：{batch} 设备ID：{equipment}', { operator: step.operatorId ?? '-', batch: step.materialBatchNo || '-', equipment: step.equipmentId ?? '-' }) }}</div>
            <div v-if="step.paramSnapshot" class="step-param">{{ $t('参数快照：{snapshot}', { snapshot: step.paramSnapshot }) }}</div>
          </el-timeline-item>
        </el-timeline>
        <el-empty v-else :description="$t('暂无追溯数据（该SN未产生工艺链路记录）')" :image-size="60" />
      </div>
      <template #footer>
        <el-button @click="traceVisible = false">{{ $t('关闭') }}</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="reverseVisible" :title="$t('反向追溯')" width="780px" :close-on-click-modal="false">
      <div class="reverse-trace-bar">
        <el-select
          v-model="reverseWorkOrderId"
          filterable
          clearable
          :loading="workOrderLoading"
          :placeholder="$t('请选择工单')"
          style="flex: 1"
        >
          <el-option
            v-for="wo in workOrderOptions"
            :key="wo.id"
            :label="`${wo.orderNo || wo.id} · ${wo.productName || ''}`"
            :value="wo.id"
          />
        </el-select>
        <el-button type="primary" :loading="reverseLoading" @click="submitReverseTrace">
          {{ $t('查询') }}
        </el-button>
      </div>
      <div class="reverse-trace-hint">{{ $t('按工单查询该工单下全部产品 SN 的追溯记录') }}</div>
      <el-table v-loading="reverseLoading" :data="reverseRecords" size="small" max-height="420" :empty-text="$t('暂无反向追溯数据')">
        <el-table-column prop="sn" :label="$t('产品SN')" min-width="140" />
        <el-table-column prop="processStep" :label="$t('工序')" min-width="110" />
        <el-table-column prop="materialBatchNo" :label="$t('物料批次')" min-width="120" />
        <el-table-column prop="equipmentId" :label="$t('设备ID')" width="90" />
        <el-table-column prop="operatorId" :label="$t('操作员ID')" width="90" />
        <el-table-column :label="$t('质检结果')" width="100">
          <template #default="{ row }">
            <span :class="['status-tag', `status-tag--${resultOf(row.qualityResult).tag}`]">
              {{ resultOf(row.qualityResult).text }}
            </span>
          </template>
        </el-table-column>
        <el-table-column :label="$t('时间')" width="150">
          <template #default="{ row }">{{ row.createTime?.replace('T', ' ').substring(0, 16) || '-' }}</template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button @click="reverseVisible = false">{{ $t('关闭') }}</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="failVisible" :title="$t('质检不通过')" width="440px">
      <el-form label-width="80px">
        <el-form-item :label="$t('产品SN')">{{ failTarget?.sn }}</el-form-item>
        <el-form-item :label="$t('不合格原因')" required>
          <el-input v-model="failReason" type="textarea" :rows="3" :placeholder="$t('请填写不合格原因（必填）')" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="failVisible = false">{{ $t('取消') }}</el-button>
        <el-button type="danger" :loading="failLoading" @click="submitFail">{{ $t('确定') }}</el-button>
      </template>
    </el-dialog>

    <AiAssistant
      v-if="aiVisible"
      :visible="true"
      floating
      :context="aiContext"
      :scenarios="aiScenarios"
      auto-new
      @close="aiVisible = false"
    />
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted, computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getQualityPage, passQuality, failQuality, deleteQualityRecord, createQualityRecord, forwardTrace, reverseTrace, getQualityWorkOrderOptions } from '@/api/services'
import { CircleCheck, Plus, Search, Document, Grid, Clock, MagicStick, Warning, DataAnalysis } from '@element-plus/icons-vue'
import AiAssistant from '@/components/ai/AiAssistant.vue'
import { useSettingsStore } from '@/stores/settings'
import { useNotificationStore } from '@/stores/notification'
import { useAutoRefresh } from '@/composables/useAutoRefresh'

const settingsStore = useSettingsStore()
const settings = settingsStore.settings
const noticeStore = useNotificationStore()
const { t } = useI18n()

/** 兼容历史数据中直接存入中文的检验类型，其余类型原样展示 */
function checkTypeText(v: string | null | undefined) {
  if (!v) return '-'
  const map: Record<string, string> = { '巡检': '巡检', '首检': '首检', '全检': '全检', '抽检': '抽检' }
  return map[v] ? t(map[v]) : v
}

/* ===== 页面级 AI 助手（质量管理） ===== */
const aiVisible = ref(false)
const aiScenarios = computed(() => [
  { icon: DataAnalysis, text: t('分析质检不良趋势与缺陷分布') },
  { icon: Warning, text: t('定位高频不合格SN与缺陷原因') },
  { icon: MagicStick, text: t('给出质量改善建议（PDCA）') },
  { icon: Search, text: t('根据当前筛选做质量总结') },
])
const aiContext = computed(() => ({
  page: t('质量管理'),
  filters: { sn: searchForm.sn || null, result: searchForm.result || null },
  summary: t('当前页面显示 {count} 条质检记录（筛选：{result}{sn}）。记录列表：', {
    count: tableData.value.length,
    result: searchForm.result || t('全部结果'),
    sn: searchForm.sn ? t('，SN {sn}', { sn: searchForm.sn }) : '',
  }) +
    tableData.value.map((r: any) => ({
      sn: r.sn,
      workOrderNo: r.workOrderNo,
      checkType: r.checkType,
      checkResult: r.checkResult,
      defectType: r.defectType,
      defectDesc: r.defectDesc,
      operatorId: r.operatorId,
      checkTime: r.checkTime,
    })),
}))

const loading = ref(false)
const createLoading = ref(false)
const failLoading = ref(false)
const createVisible = ref(false)
const traceVisible = ref(false)
const reverseVisible = ref(false)
const reverseLoading = ref(false)
const reverseWorkOrderId = ref<string | number>('')
const reverseRecords = ref<any[]>([])
const failVisible = ref(false)
const failTarget = ref<any>(null)
const failReason = ref('')
const tableData = ref<any[]>([])
const workOrderOptions = ref<any[]>([])
const workOrderLoading = ref(false)

const searchForm = reactive({ sn: '', result: '' })
const pagination = reactive({ page: 1, size: 12, total: 0 })

const createForm = reactive({ workOrderId: '' as string | number, sn: '', checkType: '', checkResult: 'PENDING', defectDesc: '' })
const selectedWorkOrder = computed(() =>
  workOrderOptions.value.find((wo: any) => String(wo.id) === String(createForm.workOrderId))
)

const workOrderStatusLabels = computed<Record<string, string>>(() => ({
  CREATED: t('已创建'),
  ISSUED: t('已下发'),
  IN_PRODUCTION: t('生产中'),
  PENDING_QC: t('待质检'),
  COMPLETED: t('已完成'),
  CLOSED: t('已关闭'),
}))
const workOrderStatusText = (status: string) =>
  workOrderStatusLabels.value[status] || status || '-'

const traceData = ref<any>({ sn: '', workOrderCode: '', qualityResult: '', qualityTime: '', steps: [] })

const resultConfig = computed<Record<string, { tag: string; text: string }>>(() => ({
  PASSED: { tag: 'success', text: t('合格') },
  PASS: { tag: 'success', text: t('合格') },
  OK: { tag: 'success', text: t('合格') },
  FAILED: { tag: 'danger', text: t('不合格') },
  FAIL: { tag: 'danger', text: t('不合格') },
  REWORK: { tag: 'warning', text: t('返工') },
  PENDING: { tag: 'info', text: t('待检') }
}))

function resultOf(value: any) {
  const key = String(value || '').toUpperCase()
  return resultConfig.value[key] || { tag: 'info', text: value || t('未知') }
}

const canDelete = (row: any) => ['PASSED', 'PASS', 'FAILED', 'FAIL'].includes(String(row.checkResult || '').toUpperCase())

const loadData = async () => {
  loading.value = true
  try {
    const res = await getQualityPage({ current: pagination.page, size: pagination.size, keyword: searchForm.sn, result: searchForm.result })
    tableData.value = res?.data?.records || []
    pagination.total = res?.data?.total || 0
  } catch (error) { console.error('Failed to load:', error) }
  finally { loading.value = false }
}

const handleSearch = () => {
  pagination.page = 1
  loadData()
}

const handleReset = () => { searchForm.sn = ''; searchForm.result = ''; pagination.page = 1; loadData() }

const loadWorkOrderOptions = async () => {
  workOrderLoading.value = true
  try {
    const res: any = await getQualityWorkOrderOptions()
    workOrderOptions.value = Array.isArray(res?.data) ? res.data : []
  } catch (e: any) {
    ElMessage.warning(e?.message || t('关联工单列表加载失败'))
  } finally {
    workOrderLoading.value = false
  }
}

const handleCreate = () => {
  Object.assign(createForm, {
    workOrderId: '',
    sn: '',
    checkType: settings.defaultQcType || 'IPQC',
    checkResult: 'PENDING',
    defectDesc: '',
  })
  createVisible.value = true
  loadWorkOrderOptions()
}

const submitCreate = async () => {
  if (!createForm.workOrderId) { ElMessage.warning(t('请选择关联工单')); return }
  if (!createForm.sn.trim()) { ElMessage.warning(t('请输入产品序列号')); return }
  if (!createForm.checkType) { ElMessage.warning(t('请选择检验类型')); return }
  if (!createForm.checkResult) { ElMessage.warning(t('请选择检验结果')); return }
  createLoading.value = true
  try {
    await createQualityRecord({
      workOrderId: createForm.workOrderId,
      workOrderNo: selectedWorkOrder.value?.orderNo || '',
      sn: createForm.sn.trim(),
      checkType: createForm.checkType,
      checkResult: createForm.checkResult,
      defectDesc: createForm.defectDesc,
    })
    ElMessage.success(t('创建成功'))
    if (String(createForm.checkResult).toUpperCase() === 'FAILED') {
      noticeStore.notifyQuality(
        t('质检不合格'),
        t('产品 {sn}（{type}）质检不合格{remark}', {
          sn: createForm.sn,
          type: createForm.checkType,
          remark: createForm.defectDesc ? t('：{remark}', { remark: createForm.defectDesc }) : '',
        }),
        { toast: true }
      )
    }
    createVisible.value = false
    loadData()
  } catch (e: any) { ElMessage.error(e?.message || t('创建失败')) }
  finally { createLoading.value = false }
}

const openReverseTrace = () => {
  if (!settings.traceability) {
    ElMessage.warning(t('质量追溯已在系统设置中关闭'))
    return
  }
  reverseWorkOrderId.value = ''
  reverseRecords.value = []
  reverseVisible.value = true
  loadWorkOrderOptions()
}

const submitReverseTrace = async () => {
  if (!reverseWorkOrderId.value) {
    ElMessage.warning(t('请选择工单'))
    return
  }
  reverseLoading.value = true
  try {
    const res: any = await reverseTrace(reverseWorkOrderId.value)
    reverseRecords.value = Array.isArray(res?.data) ? res.data : []
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('加载追溯信息失败'))
  } finally {
    reverseLoading.value = false
  }
}

const handleDetail = async (row: any) => {
  if (!settings.traceability) {
    ElMessage.warning(t('质量追溯已在系统设置中关闭'))
    return
  }
  try {
    const res = await forwardTrace(row.sn)
    const d = res.data || {}
    traceData.value = {
      sn: d.sn || row.sn,
      workOrderCode: d.workOrderCode || row.workOrderNo || '-',
      qualityResult: d.qualityResult || row.checkResult || '',
      qualityTime: d.qualityTime || row.checkTime || '',
      steps: d.steps || []
    }
    traceVisible.value = true
  } catch { ElMessage.error(t('加载追溯信息失败')) }
}

const handlePass = async (row: any) => {
  try { await passQuality(row.id); ElMessage.success(t('已标记为合格')); loadData() }
  catch { ElMessage.error(t('操作失败')) }
}

const handleFail = (row: any) => {
  failTarget.value = row
  failReason.value = ''
  failVisible.value = true
}

const submitFail = async () => {
  if (!failReason.value.trim()) { ElMessage.warning(t('请填写不合格原因')); return }
  failLoading.value = true
  try {
    await failQuality(failTarget.value.id, failReason.value.trim())
    ElMessage.success(t('已标记为不合格'))
    noticeStore.notifyQuality(
      t('质检不合格'),
      t('产品 {sn} 被标记为不合格：{reason}', { sn: failTarget.value?.sn || '', reason: failReason.value.trim() }),
      { toast: true }
    )
    failVisible.value = false
    loadData()
  } catch (e: any) { ElMessage.error(e?.message || t('操作失败')) }
  finally { failLoading.value = false }
}

const handleDelete = (row: any) => {
  ElMessageBox.confirm(t('确定删除质检记录 "{sn}" 吗？', { sn: row.sn }), t('删除确认'), { type: 'warning' })
    .then(async () => {
      try { await deleteQualityRecord(String(row.id)); ElMessage.success(t('删除成功')); loadData() }
      catch (e: any) { if (e !== 'cancel') ElMessage.error(e?.message || t('删除失败')) }
    }).catch(() => {})
}

useAutoRefresh(loadData)

onMounted(() => { loadData() })
</script>

<style scoped>
.page-wrapper { background: transparent; min-height: 100%; padding: 0 !important; }

.create-btn { height: 36px; padding: 0 16px; border-radius: var(--radius-md); }

.search-input { width: 220px; }
.status-select { width: 130px; }

.create-hint {
  margin: -4px 0 0 84px;
  font-size: 12px;
  color: var(--text-muted);
}
.form-hint {
  width: 100%;
  margin-top: 5px;
  font-size: 11.5px;
  color: var(--text-tertiary);
  line-height: 1.5;
}
.wo-option {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.wo-code {
  font-family: 'SF Mono', Consolas, monospace;
  font-size: 12px;
  font-weight: 600;
  color: var(--accent);
  flex-shrink: 0;
}
.wo-name {
  flex: 1;
  min-width: 0;
  font-size: 12.5px;
  color: var(--text-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.wo-status {
  font-size: 10.5px;
  color: var(--text-tertiary);
  background: var(--bg-hover);
  border: 1px solid var(--border-light);
  border-radius: 999px;
  padding: 0 6px;
  line-height: 1.6;
  white-space: nowrap;
  flex-shrink: 0;
}

.quality-card {
  display: flex;
  flex-direction: column;
  background: var(--surface-highlight), var(--bg-card);
  border: 1px solid var(--border-light);
  border-radius: 16px;
  padding: 18px;
  cursor: pointer;
  box-shadow: var(--shadow-sm);
  transition: transform 0.24s var(--ease-out, cubic-bezier(0.22, 1, 0.36, 1)), border-color 0.2s ease, box-shadow 0.24s ease;
}
.quality-card:hover {
  border-color: rgba(59, 130, 246, 0.55);
  transform: translateY(-3px);
  box-shadow: var(--shadow-md), 0 18px 40px -24px rgba(59, 130, 246, 0.55);
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 14px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--border-light);
}

.sn-text {
  font-size: 13px;
  font-weight: 700;
  font-family: 'SF Mono', Consolas, monospace;
  color: var(--accent);
  letter-spacing: 0.3px;
  padding: 3px 9px;
  border-radius: 8px;
  background: var(--accent-light);
  border: 1px solid rgba(59, 130, 246, 0.2);
  max-width: calc(100% - 20px);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.status-dot { width: 8px; height: 8px; border-radius: 50%; flex-shrink: 0; }
.status-dot--success { background: var(--success); box-shadow: 0 0 9px var(--success); }
.status-dot--danger { background: var(--danger); box-shadow: 0 0 9px var(--danger); }
.status-dot--warning { background: var(--warning); box-shadow: 0 0 8px var(--warning); }
.status-dot--info { background: var(--info); box-shadow: 0 0 8px var(--info); }

.card-body { margin-bottom: 14px; flex: 1; }

.quality-info {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
}
.quality-info:last-child { margin-bottom: 0; }

.info-icon {
  width: 30px;
  height: 30px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--bg-hover);
  border: 1px solid var(--border-light);
  border-radius: 9px;
  color: var(--text-tertiary);
  font-size: 14px;
  flex-shrink: 0;
  transition: all 0.2s ease;
}
.quality-card:hover .info-icon {
  color: var(--accent);
  border-color: rgba(59, 130, 246, 0.28);
  background: var(--accent-light);
}
.info-icon.danger {
  color: var(--danger);
  background: var(--danger-light);
  border-color: rgba(239, 68, 68, 0.22);
}

.info-content { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
.info-label { font-size: 11px; color: var(--text-tertiary); }
.info-value { font-size: 13px; color: var(--text-primary); font-weight: 500; }
.info-value.mono { font-family: 'SF Mono', Consolas, monospace; font-size: 12.5px; }
.defect-text {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 240px;
  color: var(--danger);
}

.card-footer {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  padding-top: 12px;
  border-top: 1px solid var(--border-light);
}
.card-actions { display: flex; align-items: center; gap: 2px; }
.card-actions :deep(.el-button) { margin: 0 !important; }

.timeline-wrap { max-height: 250px; overflow-y: auto }
.step-name { font-weight: 500; color: var(--text-primary); }
.step-operator { font-size: 12px; color: var(--text-muted); margin-top: 2px; }
.step-param { font-size: 12px; color: var(--accent); font-family: monospace; margin-top: 2px; word-break: break-all; }
.reverse-trace-bar { display: flex; gap: 8px; align-items: center; margin-bottom: 8px; }
.reverse-trace-hint { font-size: 12px; color: var(--text-muted); margin-bottom: 12px; }
</style>