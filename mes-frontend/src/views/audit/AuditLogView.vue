<template>
  <div class="page-wrapper audit-log-page">
    <div class="page-header">
      <div class="header-left">
        <div class="page-title">
          <el-icon><Tickets /></el-icon>
          <h1>{{ $t('审计日志') }}</h1>
        </div>
        <p class="page-desc">{{ $t('跟踪登录、令牌、权限与 AI 写操作等敏感操作，不记录明文密钥') }}</p>
      </div>
      <div class="header-actions">
        <el-button :loading="exporting" @click="handleExport">
          <el-icon><Download /></el-icon>
          {{ $t('导出 CSV') }}
        </el-button>
        <el-button :loading="loading" @click="loadPage">
          <el-icon><Refresh /></el-icon>
          {{ $t('刷新') }}
        </el-button>
      </div>
    </div>

    <el-card shadow="never" class="filter-card">
      <el-form :inline="true" :model="filters" @submit.prevent="handleSearch">
        <el-form-item :label="$t('动作')">
          <el-input v-model="filters.action" :placeholder="$t('如 auth.login')" clearable style="width: 180px" @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item :label="$t('操作者')">
          <el-input v-model="filters.keyword" :placeholder="$t('用户名 / 资源 / 详情')" clearable style="width: 210px" @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item :label="$t('操作者类型')">
          <el-select v-model="filters.actorType" clearable style="width: 150px">
            <el-option v-for="item in actorTypes" :key="item" :label="item" :value="item" />
          </el-select>
        </el-form-item>
        <el-form-item :label="$t('结果')">
          <el-select v-model="filters.result" clearable style="width: 130px">
            <el-option label="SUCCESS" value="SUCCESS" />
            <el-option label="FAILURE" value="FAILURE" />
            <el-option label="DENIED" value="DENIED" />
            <el-option label="PENDING" value="PENDING" />
          </el-select>
        </el-form-item>
        <el-form-item :label="$t('时间范围')">
          <el-date-picker
            v-model="dateRange"
            type="datetimerange"
            value-format="YYYY-MM-DDTHH:mm:ss"
            :start-placeholder="$t('开始时间')"
            :end-placeholder="$t('结束时间')"
            style="width: 340px"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">{{ $t('查询') }}</el-button>
          <el-button @click="handleReset">{{ $t('重置') }}</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <div class="table-panel">
      <el-table v-loading="loading" :data="rows" row-key="id" style="width: 100%" :empty-text="$t('暂无审计日志')">
        <el-table-column prop="createTime" :label="$t('时间')" min-width="170">
          <template #default="{ row }">{{ fmtTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column prop="actorType" :label="$t('操作者类型')" width="120">
          <template #default="{ row }">
            <el-tag size="small" effect="plain" :type="actorTagType(row.actorType)">{{ row.actorType || '-' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column :label="$t('操作者')" min-width="150">
          <template #default="{ row }">{{ row.actorName || row.actorUserId || '-' }}</template>
        </el-table-column>
        <el-table-column prop="action" :label="$t('动作')" min-width="180">
          <template #default="{ row }"><span class="cell-code">{{ row.action }}</span></template>
        </el-table-column>
        <el-table-column :label="$t('资源')" min-width="180">
          <template #default="{ row }">
            <span>{{ row.resourceType || '-' }}</span>
            <span v-if="row.resourceId" class="muted"> #{{ row.resourceId }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="result" :label="$t('结果')" width="110" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="resultTagType(row.result)">{{ row.result }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="detail" :label="$t('详情')" min-width="220" show-overflow-tooltip>
          <template #default="{ row }">{{ row.detail || '-' }}</template>
        </el-table-column>
        <el-table-column :label="$t('操作')" width="90" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openDetail(row)">{{ $t('查看') }}</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="pagination-bar">
        <el-pagination
          v-model:current-page="page.current"
          v-model:page-size="page.size"
          :page-sizes="[20, 50, 100]"
          :total="page.total"
          layout="total, sizes, prev, pager, next"
          @size-change="loadPage"
          @current-change="loadPage"
        />
      </div>
    </div>

    <el-dialog v-model="detailVisible" :title="$t('审计日志详情')" width="640px">
      <el-descriptions v-if="currentRow" :column="2" border>
        <el-descriptions-item :label="$t('时间')" :span="2">{{ fmtTime(currentRow.createTime) }}</el-descriptions-item>
        <el-descriptions-item :label="$t('操作者类型')">{{ currentRow.actorType || '-' }}</el-descriptions-item>
        <el-descriptions-item :label="$t('操作者')">{{ currentRow.actorName || '-' }}</el-descriptions-item>
        <el-descriptions-item :label="$t('动作')" :span="2">{{ currentRow.action }}</el-descriptions-item>
        <el-descriptions-item :label="$t('资源')">{{ currentRow.resourceType || '-' }}</el-descriptions-item>
        <el-descriptions-item :label="$t('资源 ID')">{{ currentRow.resourceId || '-' }}</el-descriptions-item>
        <el-descriptions-item :label="$t('结果')">{{ currentRow.result }}</el-descriptions-item>
        <el-descriptions-item :label="$t('IP 地址')">{{ currentRow.ipAddress || '-' }}</el-descriptions-item>
        <el-descriptions-item :label="$t('关联 ID')" :span="2">{{ currentRow.correlationId || '-' }}</el-descriptions-item>
        <el-descriptions-item :label="$t('详情')" :span="2">
          <pre class="detail-json">{{ prettyDetail(currentRow.detail) }}</pre>
        </el-descriptions-item>
      </el-descriptions>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { Tickets, Download, Refresh } from '@element-plus/icons-vue'
import { getAuditLogPage, exportAuditLogs } from '@/api/system'

interface AuditLogRow {
  id: string
  createTime?: string
  actorType?: string
  actorUserId?: string
  actorName?: string
  action: string
  resourceType?: string
  resourceId?: string
  result: string
  correlationId?: string
  ipAddress?: string
  detail?: string
}

const { t } = useI18n()
const loading = ref(false)
const exporting = ref(false)
const rows = ref<AuditLogRow[]>([])
const detailVisible = ref(false)
const currentRow = ref<AuditLogRow | null>(null)
const dateRange = ref<[string, string] | null>(null)
const actorTypes = ['USER', 'API_TOKEN', 'SYSTEM', 'ANONYMOUS']
const filters = ref({ action: '', keyword: '', actorType: '', result: '' })
const page = ref({ current: 1, size: 20, total: 0 })

const buildParams = () => {
  const params: Record<string, any> = { current: page.value.current, size: page.value.size }
  if (filters.value.action.trim()) params.action = filters.value.action.trim()
  if (filters.value.keyword.trim()) params.keyword = filters.value.keyword.trim()
  if (filters.value.actorType) params.actorType = filters.value.actorType
  if (filters.value.result) params.result = filters.value.result
  if (dateRange.value?.length === 2) {
    params.startTime = dateRange.value[0]
    params.endTime = dateRange.value[1]
  }
  return params
}

const loadPage = async () => {
  loading.value = true
  try {
    const res: any = await getAuditLogPage(buildParams())
    const data = res?.data || res || {}
    rows.value = data.records || []
    page.value.total = Number(data.total || 0)
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('加载审计日志失败'))
  } finally {
    loading.value = false
  }
}

const handleSearch = () => {
  page.value.current = 1
  loadPage()
}

const handleReset = () => {
  filters.value = { action: '', keyword: '', actorType: '', result: '' }
  dateRange.value = null
  handleSearch()
}

const handleExport = async () => {
  exporting.value = true
  try {
    const res: any = await exportAuditLogs(buildParams())
    const blob = res instanceof Blob ? res : new Blob([res], { type: 'text/csv;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = `audit-log-${new Date().toISOString().slice(0, 19).replace(/[:T]/g, '')}.csv`
    document.body.appendChild(link)
    link.click()
    document.body.removeChild(link)
    URL.revokeObjectURL(url)
    ElMessage.success(t('导出成功'))
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('导出失败'))
  } finally {
    exporting.value = false
  }
}

const openDetail = (row: AuditLogRow) => {
  currentRow.value = row
  detailVisible.value = true
}

const fmtTime = (value?: string) => {
  if (!value) return '-'
  try {
    return new Date(value).toLocaleString()
  } catch {
    return value
  }
}

const prettyDetail = (value?: string) => {
  if (!value) return '-'
  try {
    return JSON.stringify(JSON.parse(value), null, 2)
  } catch {
    return value
  }
}

const actorTagType = (type?: string) => {
  if (type === 'API_TOKEN') return 'warning'
  if (type === 'SYSTEM') return 'info'
  if (type === 'ANONYMOUS') return 'danger'
  return 'primary'
}

const resultTagType = (result?: string) => {
  if (result === 'SUCCESS') return 'success'
  if (result === 'DENIED') return 'danger'
  if (result === 'FAILURE') return 'warning'
  return 'info'
}

onMounted(loadPage)
</script>

<style scoped>
.audit-log-page { display: flex; flex-direction: column; gap: 16px; }
.filter-card :deep(.el-card__body) { padding: 16px 16px 0; }
.filter-card :deep(.el-form-item) { margin-bottom: 16px; }
.pagination-bar { display: flex; justify-content: flex-end; margin-top: 16px; }
.detail-json {
  margin: 0;
  max-height: 280px;
  overflow: auto;
  white-space: pre-wrap;
  word-break: break-all;
  font-family: Consolas, monospace;
  font-size: 12px;
}
.muted { color: var(--text-muted); }
</style>
