<template>
  <div class="page-wrapper maintenance-page">
    <div class="page-header">
      <div class="header-left">
        <div class="page-title">
          <el-icon><Tools /></el-icon>
          <h1>{{ $t('预测性维护') }}</h1>
        </div>
        <p class="page-desc">{{ $t('AI 异常检测与剩余寿命分析 → 维护建议审批 → 自动创建维护工单') }}</p>
      </div>
      <div class="header-actions">
        <el-button :loading="loading" @click="loadProposals"><el-icon><Refresh /></el-icon>{{ $t('刷新') }}</el-button>
        <el-button type="primary" :disabled="!canEdit" @click="openCreate"><el-icon><Plus /></el-icon>{{ $t('新建建议') }}</el-button>
      </div>
    </div>

    <el-tabs v-model="activeTab">
      <el-tab-pane :label="$t('维护建议')" name="proposals">
        <div class="filter-bar">
          <el-select v-model="statusFilter" clearable :placeholder="$t('全部状态')" style="width: 150px" @change="loadProposals">
            <el-option :label="$t('待审批')" value="PENDING" />
            <el-option :label="$t('已通过')" value="APPROVED" />
            <el-option :label="$t('已驳回')" value="REJECTED" />
          </el-select>
        </div>
        <div class="table-panel">
          <el-table v-loading="loading" :data="proposals" row-key="id" style="width: 100%" :empty-text="$t('暂无维护建议')">
            <el-table-column prop="deviceCode" :label="$t('设备编码')" width="130" />
            <el-table-column prop="deviceName" :label="$t('设备名称')" min-width="130" />
            <el-table-column prop="title" :label="$t('建议标题')" min-width="200" show-overflow-tooltip />
            <el-table-column :label="$t('严重级别')" width="100" align="center">
              <template #default="{ row }"><el-tag size="small" :type="severityTag(row.severity)">{{ row.severity }}</el-tag></template>
            </el-table-column>
            <el-table-column :label="$t('状态')" width="110" align="center">
              <template #default="{ row }"><el-tag size="small" :type="statusTag(row.status)">{{ statusText(row.status) }}</el-tag></template>
            </el-table-column>
            <el-table-column :label="$t('关联工单')" width="120">
              <template #default="{ row }">
                <el-button v-if="row.workOrderId" link type="primary" size="small" @click="router.push('/workorder')">#{{ row.workOrderId }}</el-button>
                <span v-else>-</span>
              </template>
            </el-table-column>
            <el-table-column prop="suggestedAction" :label="$t('建议措施')" min-width="180" show-overflow-tooltip>
              <template #default="{ row }">{{ row.suggestedAction || '-' }}</template>
            </el-table-column>
            <el-table-column prop="createTime" :label="$t('创建时间')" min-width="160">
              <template #default="{ row }">{{ fmtTime(row.createTime) }}</template>
            </el-table-column>
            <el-table-column :label="$t('操作')" width="160" fixed="right">
              <template #default="{ row }">
                <template v-if="row.status === 'PENDING'">
                  <el-button link type="success" size="small" :disabled="!canEdit" @click="handleApprove(row)">{{ $t('通过') }}</el-button>
                  <el-button link type="danger" size="small" :disabled="!canEdit" @click="handleReject(row)">{{ $t('驳回') }}</el-button>
                </template>
                <span v-else class="muted">{{ row.decisionRemark || '-' }}</span>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </el-tab-pane>

      <el-tab-pane :label="$t('异常 / RUL 分析')" name="analysis">
        <div class="analysis-grid">
          <el-card shadow="never">
            <template #header><b>{{ $t('异常检测（MAD / Z-Score）') }}</b></template>
            <el-form label-position="top">
              <el-form-item :label="$t('设备编码')"><el-input v-model="anomalyForm.device_code" placeholder="DEV-001" /></el-form-item>
              <el-form-item :label="$t('指标名称')"><el-input v-model="anomalyForm.metric" placeholder="temperature" /></el-form-item>
              <el-form-item :label="$t('数值序列（逗号或换行分隔）')">
                <el-input v-model="anomalyForm.valuesText" type="textarea" :rows="4" placeholder="20, 20.1, 19.9, 20.2, 45.0, 20.0" />
              </el-form-item>
              <el-form-item :label="$t('Z-Score 阈值')"><el-input-number v-model="anomalyForm.z_threshold" :min="1" :max="20" :step="0.5" /></el-form-item>
              <el-button type="primary" :loading="anomalyLoading" @click="runAnomaly">{{ $t('开始检测') }}</el-button>
            </el-form>
            <div v-if="anomalyResult" class="result-box">
              <div class="result-summary">
                <el-tag :type="anomalyResult.summary?.status === 'ANOMALY' ? 'danger' : 'success'">{{ anomalyResult.summary?.status }}</el-tag>
                <span>{{ $t('异常点：{n} / {total}', { n: anomalyResult.summary?.anomaly_count || 0, total: anomalyResult.summary?.total_points || 0 }) }}</span>
                <span>{{ $t('方法') }}: {{ anomalyResult.method }} · {{ $t('阈值') }}: {{ anomalyResult.threshold_z }}</span>
              </div>
              <el-table :data="anomalyResult.anomalies || []" size="small" border>
                <el-table-column prop="index" label="#" width="60" />
                <el-table-column prop="value" :label="$t('数值')" />
                <el-table-column prop="z_score" label="Z-Score" />
                <el-table-column prop="severity" :label="$t('严重级别')" />
              </el-table>
            </div>
          </el-card>

          <el-card shadow="never">
            <template #header><b>{{ $t('剩余使用寿命（RUL）估算') }}</b></template>
            <el-form label-position="top">
              <el-form-item :label="$t('设备编码')"><el-input v-model="rulForm.device_code" placeholder="DEV-001" /></el-form-item>
              <el-form-item :label="$t('指标名称')"><el-input v-model="rulForm.metric" placeholder="vibration" /></el-form-item>
              <el-form-item :label="$t('历史数值序列（逗号或换行分隔）')">
                <el-input v-model="rulForm.valuesText" type="textarea" :rows="4" placeholder="10, 11, 12, 13, 14, 15" />
              </el-form-item>
              <el-form-item :label="$t('失效阈值')"><el-input-number v-model="rulForm.failure_threshold" :step="1" /></el-form-item>
              <el-form-item :label="$t('采样间隔（小时）')"><el-input-number v-model="rulForm.sample_interval_hours" :min="0.1" :step="1" /></el-form-item>
              <el-button type="primary" :loading="rulLoading" @click="runRul">{{ $t('估算 RUL') }}</el-button>
            </el-form>
            <div v-if="rulResult" class="result-box">
              <div class="result-summary">
                <el-tag :type="rulResult.summary?.status === 'CRITICAL' ? 'danger' : rulResult.summary?.status === 'HIGH' ? 'warning' : 'success'">{{ rulResult.risk_level }}</el-tag>
                <span>{{ $t('预计剩余') }}: {{ rulResult.estimated_rul_hours != null ? `${rulResult.estimated_rul_hours} h / ${rulResult.estimated_rul_days} d` : $t('大于一年或无退化') }}</span>
                <span>{{ $t('退化斜率') }}: {{ rulResult.slope_per_hour }}/h</span>
              </div>
              <div class="result-actions">
                <el-button size="small" :disabled="!canEdit" @click="createProposalFromRul">{{ $t('生成维护建议') }}</el-button>
              </div>
            </div>
          </el-card>
        </div>
      </el-tab-pane>

      <el-tab-pane :label="$t('AI 运行指标')" name="metrics">
        <div class="analysis-grid">
          <el-card shadow="never">
            <template #header><b>{{ $t('LLM 提供商') }}</b></template>
            <el-descriptions v-if="llmInfo" :column="1" border>
              <el-descriptions-item :label="$t('可用')">{{ llmInfo.available ? $t('是') : $t('否') }}</el-descriptions-item>
              <el-descriptions-item label="Provider">{{ llmInfo.provider }} ({{ llmInfo.providerId || '-' }})</el-descriptions-item>
              <el-descriptions-item :label="$t('模型')">{{ llmInfo.model }}</el-descriptions-item>
            </el-descriptions>
            <el-button style="margin-top: 12px" :loading="metricsLoading" @click="loadMetrics">{{ $t('刷新指标') }}</el-button>
          </el-card>
          <el-card shadow="never">
            <template #header><b>{{ $t('Token / 延迟 / 护栏指标') }}</b></template>
            <div v-if="aiMetrics" class="metrics-grid">
              <div class="metric-box"><span>{{ $t('总 Token') }}</span><b>{{ aiMetrics.tokens?.total || 0 }}</b></div>
              <div class="metric-box"><span>{{ $t('LLM 调用次数') }}</span><b>{{ (aiMetrics.llm_calls || []).reduce((s: number, v: any) => s + (v.count || 0), 0) }}</b></div>
              <div class="metric-box"><span>{{ $t('护栏拒绝') }}</span><b>{{ Object.values(aiMetrics.guardrail_rejections || {}).reduce((s: number, v: any) => s + Number(v), 0) }}</b></div>
            </div>
            <el-table v-if="aiMetrics" :data="metricsRows" size="small" border style="margin-top: 12px">
              <el-table-column prop="metric" :label="$t('指标')" />
              <el-table-column prop="value" :label="$t('数值')" />
            </el-table>
          </el-card>
        </div>
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="createVisible" :title="$t('新建维护建议')" width="560px" :close-on-click-modal="false">
      <el-form :model="createForm" label-width="98px">
        <el-form-item :label="$t('设备编码')" required><el-input v-model="createForm.deviceCode" maxlength="64" /></el-form-item>
        <el-form-item :label="$t('设备名称')"><el-input v-model="createForm.deviceName" maxlength="128" /></el-form-item>
        <el-form-item :label="$t('建议标题')" required><el-input v-model="createForm.title" maxlength="200" /></el-form-item>
        <el-form-item :label="$t('严重级别')">
          <el-select v-model="createForm.severity" style="width: 100%">
            <el-option label="LOW" value="LOW" /><el-option label="MEDIUM" value="MEDIUM" /><el-option label="HIGH" value="HIGH" />
          </el-select>
        </el-form-item>
        <el-form-item :label="$t('描述')"><el-input v-model="createForm.description" type="textarea" :rows="3" /></el-form-item>
        <el-form-item :label="$t('建议措施')"><el-input v-model="createForm.suggestedAction" maxlength="500" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">{{ $t('取消') }}</el-button>
        <el-button type="primary" :loading="creating" @click="submitCreate">{{ $t('保存') }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Tools, Plus, Refresh } from '@element-plus/icons-vue'
import {
  getMaintenanceProposals, createMaintenanceProposal, approveMaintenanceProposal, rejectMaintenanceProposal,
  detectAnomaly, estimateRul, getAiMetrics, getLlmInfo,
} from '@/api/services'
import { usePermissionStore } from '@/stores/permission'

const router = useRouter()
const { t } = useI18n()
const permissionStore = usePermissionStore()
const canEdit = computed(() => permissionStore.hasPermission('workorder:edit'))
const activeTab = ref('proposals')
const loading = ref(false)
const statusFilter = ref('')
const proposals = ref<any[]>([])
const createVisible = ref(false)
const creating = ref(false)
const createForm = ref({ deviceCode: '', deviceName: '', title: '', severity: 'MEDIUM', description: '', suggestedAction: '' })

const anomalyForm = ref({ device_code: 'DEV-001', metric: 'temperature', valuesText: '20, 20.1, 19.9, 20.2, 20.0, 20.1, 45.0, 20.0', z_threshold: 3 })
const anomalyLoading = ref(false)
const anomalyResult = ref<any>(null)
const rulForm = ref({ device_code: 'DEV-001', metric: 'vibration', valuesText: '10, 11, 12, 13, 14, 15', failure_threshold: 25, sample_interval_hours: 1 })
const rulLoading = ref(false)
const rulResult = ref<any>(null)
const metricsLoading = ref(false)
const aiMetrics = ref<any>(null)
const llmInfo = ref<any>(null)
const metricsRows = computed(() => {
  if (!aiMetrics.value) return []
  const rows: Array<{ metric: string; value: any }> = []
  Object.entries(aiMetrics.value.tokens || {}).forEach(([k, v]) => rows.push({ metric: `tokens.${k}`, value: v }))
  ;(aiMetrics.value.llm_calls || []).forEach((c: any) => rows.push({ metric: `llm.${c.provider}.${c.model}.${c.success ? 'success' : 'fail'}`, value: c.count }))
  ;(aiMetrics.value.llm_latency_seconds_sum || []).forEach((c: any) => rows.push({ metric: `latency.${c.provider}.${c.model}`, value: c.seconds }))
  Object.entries(aiMetrics.value.guardrail_rejections || {}).forEach(([k, v]) => rows.push({ metric: `guardrail.${k}`, value: v }))
  return rows
})

const parseSeries = (text: string): number[] => text.split(/[\s,，;；]+/).map(v => Number(v)).filter(v => Number.isFinite(v))

const loadProposals = async () => {
  loading.value = true
  try {
    const res: any = await getMaintenanceProposals(statusFilter.value || undefined)
    proposals.value = res?.data || res || []
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('加载维护建议失败'))
  } finally {
    loading.value = false
  }
}

const openCreate = () => {
  createForm.value = { deviceCode: '', deviceName: '', title: '', severity: 'MEDIUM', description: '', suggestedAction: '' }
  createVisible.value = true
}

const submitCreate = async () => {
  if (!createForm.value.deviceCode.trim() || !createForm.value.title.trim()) {
    ElMessage.warning(t('请填写设备编码和建议标题'))
    return
  }
  creating.value = true
  try {
    await createMaintenanceProposal(createForm.value)
    ElMessage.success(t('维护建议已创建'))
    createVisible.value = false
    await loadProposals()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('创建维护建议失败'))
  } finally {
    creating.value = false
  }
}

const handleApprove = (row: any) => {
  ElMessageBox.prompt(t('确认通过该建议并自动创建维护工单？可填写审批备注'), t('通过建议'), {
    confirmButtonText: t('通过'), cancelButtonText: t('取消'), inputPlaceholder: t('审批备注（可选）'),
  }).then(async ({ value }) => {
    try {
      await approveMaintenanceProposal(row.id, value)
      ElMessage.success(t('已通过并创建维护工单'))
      await loadProposals()
    } catch (e: any) {
      ElMessage.error(e?.response?.data?.message || e?.message || t('审批失败'))
    }
  }).catch(() => {})
}

const handleReject = (row: any) => {
  ElMessageBox.prompt(t('请输入驳回原因'), t('驳回建议'), {
    confirmButtonText: t('驳回'), cancelButtonText: t('取消'),
  }).then(async ({ value }) => {
    try {
      await rejectMaintenanceProposal(row.id, value)
      ElMessage.success(t('建议已驳回'))
      await loadProposals()
    } catch (e: any) {
      ElMessage.error(e?.response?.data?.message || e?.message || t('驳回失败'))
    }
  }).catch(() => {})
}

const runAnomaly = async () => {
  const values = parseSeries(anomalyForm.value.valuesText)
  if (values.length < 3) {
    ElMessage.warning(t('请至少输入 3 个有效数值'))
    return
  }
  anomalyLoading.value = true
  try {
    const res: any = await detectAnomaly({
      device_code: anomalyForm.value.device_code,
      metric: anomalyForm.value.metric,
      values,
      z_threshold: anomalyForm.value.z_threshold,
    })
    const data = res?.data || res
    anomalyResult.value = data?.data
    if (!anomalyResult.value?.success) ElMessage.warning(anomalyResult.value?.error || t('检测失败'))
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('异常检测失败'))
  } finally {
    anomalyLoading.value = false
  }
}

const runRul = async () => {
  const values = parseSeries(rulForm.value.valuesText)
  if (values.length < 3) {
    ElMessage.warning(t('请至少输入 3 个有效数值'))
    return
  }
  rulLoading.value = true
  try {
    const res: any = await estimateRul({
      device_code: rulForm.value.device_code,
      metric: rulForm.value.metric,
      values,
      failure_threshold: rulForm.value.failure_threshold,
      sample_interval_hours: rulForm.value.sample_interval_hours,
    })
    const data = res?.data || res
    rulResult.value = data?.data
    if (!rulResult.value?.success) ElMessage.warning(rulResult.value?.error || t('估算失败'))
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('RUL 估算失败'))
  } finally {
    rulLoading.value = false
  }
}

const createProposalFromRul = () => {
  if (!rulResult.value) return
  createForm.value = {
    deviceCode: rulForm.value.device_code,
    deviceName: '',
    title: t('{metric} 退化预警：预计剩余 {hours} 小时', {
      metric: rulForm.value.metric,
      hours: rulResult.value.estimated_rul_hours ?? '>8760',
    }),
    severity: rulResult.value.risk_level === 'CRITICAL' ? 'HIGH' : rulResult.value.risk_level === 'HIGH' ? 'MEDIUM' : 'LOW',
    description: t('RUL 估算结果：{json}', { json: JSON.stringify(rulResult.value) }),
    suggestedAction: t('安排预防性维护并检查相关部件'),
  }
  createVisible.value = true
}

const loadMetrics = async () => {
  metricsLoading.value = true
  try {
    const [metricsRes, infoRes]: any[] = await Promise.all([getAiMetrics(), getLlmInfo()])
    aiMetrics.value = metricsRes?.data?.data || metricsRes?.data || metricsRes
    llmInfo.value = infoRes?.data || infoRes
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('加载 AI 指标失败'))
  } finally {
    metricsLoading.value = false
  }
}

const fmtTime = (value?: string) => (value ? String(value).replace('T', ' ').substring(0, 19) : '-')
const severityTag = (v?: string) => (v === 'HIGH' ? 'danger' : v === 'MEDIUM' ? 'warning' : 'info')
const statusTag = (v?: string) => (v === 'APPROVED' ? 'success' : v === 'REJECTED' ? 'danger' : 'warning')
const statusText = (v?: string) => {
  const map: Record<string, string> = { PENDING: t('待审批'), APPROVED: t('已通过'), REJECTED: t('已驳回') }
  return v ? (map[v] || v) : '-'
}

onMounted(() => {
  loadProposals()
  loadMetrics()
})
</script>

<style scoped>
.maintenance-page { display: flex; flex-direction: column; gap: 16px; }
.filter-bar { display: flex; gap: 10px; align-items: center; margin-bottom: 12px; flex-wrap: wrap; }
.table-panel { display: flex; flex-direction: column; gap: 12px; }
.analysis-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 16px; align-items: start; }
.result-box { margin-top: 14px; display: flex; flex-direction: column; gap: 10px; }
.result-summary { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; font-size: 13px; color: var(--text-secondary); }
.result-actions { display: flex; gap: 8px; }
.metrics-grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 12px; }
.metric-box { padding: 14px; border-radius: 12px; background: var(--bg-hover); display: flex; flex-direction: column; gap: 6px; }
.metric-box span { font-size: 12px; color: var(--text-muted); }
.metric-box b { font-size: 22px; color: var(--text-primary); }
.muted { color: var(--text-muted); }
@media (max-width: 1000px) { .analysis-grid { grid-template-columns: 1fr; } }
</style>
