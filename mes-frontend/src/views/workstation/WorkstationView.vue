<template>
  <div class="page-wrapper basic-list-page">
    <div class="page-header">
      <div class="header-left">
        <div class="page-title">
          <el-icon><Location /></el-icon>
          <h1>{{ $t('工位管理') }}</h1>
        </div>
        <p class="page-desc">{{ $t('工位配置与管理') }}</p>
      </div>
      <div class="header-actions">
        <el-button v-if="canManage" type="primary" class="create-btn" @click="handleCreate">
          <el-icon><Plus /></el-icon>
          {{ $t('新增工位') }}
        </el-button>
      </div>
    </div>

    <div class="stats-grid">
      <div class="stat-card" :class="{ active: statusFilter === '' }" @click="setFilter('')">
        <div class="stat-icon-wrap info">
          <el-icon size="22"><Location /></el-icon>
        </div>
        <div class="stat-content">
          <div class="stat-value">{{ list.length }}</div>
          <div class="stat-label">{{ $t('工位总数') }}</div>
        </div>
      </div>
      <div class="stat-card" :class="{ active: statusFilter === 'IDLE' }" @click="setFilter('IDLE')">
        <div class="stat-icon-wrap success">
          <el-icon size="22"><VideoPause /></el-icon>
        </div>
        <div class="stat-content">
          <div class="stat-value">{{ idleCount }}</div>
          <div class="stat-label">{{ $t('空闲') }}</div>
        </div>
      </div>
      <div class="stat-card" :class="{ active: statusFilter === 'RUNNING' }" @click="setFilter('RUNNING')">
        <div class="stat-icon-wrap primary">
          <el-icon size="22"><Odometer /></el-icon>
        </div>
        <div class="stat-content">
          <div class="stat-value">{{ runningCount }}</div>
          <div class="stat-label">{{ $t('运行中') }}</div>
        </div>
      </div>
      <div class="stat-card" :class="{ active: statusFilter === 'STOPPED' }" @click="setFilter('STOPPED')">
        <div class="stat-icon-wrap warning">
          <el-icon size="22"><CircleClose /></el-icon>
        </div>
        <div class="stat-content">
          <div class="stat-value">{{ stoppedCount }}</div>
          <div class="stat-label">{{ $t('停用') }}</div>
        </div>
      </div>
    </div>

    <div class="filter-bar">
      <el-input v-model="keyword" :placeholder="$t('搜索工位编码或名称...')" clearable class="search-input">
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
      <el-select v-model="lineFilter" :placeholder="$t('所属生产线')" clearable class="line-select">
        <el-option v-for="line in productionLines" :key="line.id" :label="line.lineName" :value="line.id" />
      </el-select>
      <el-select v-model="statusFilter" :placeholder="$t('状态')" clearable class="status-select">
        <el-option :label="$t('空闲')" value="IDLE" />
        <el-option :label="$t('运行中')" value="RUNNING" />
        <el-option :label="$t('停用')" value="STOPPED" />
      </el-select>
      <el-button type="primary" @click="handleSearch"><el-icon><Search /></el-icon>{{ $t('查询') }}</el-button>
      <el-button @click="handleReset"><el-icon><RefreshLeft /></el-icon>{{ $t('重置') }}</el-button>
      <i18n-t keypath="共 {n} 条" tag="span" class="result-count">
        <template #n><b>{{ filtered.length }}</b></template>
      </i18n-t>
    </div>

    <div class="table-panel">
      <div v-if="loading && !list.length" class="skeleton-wrap">
        <div v-for="i in 5" :key="i" class="skeleton-row">
          <el-skeleton animated>
            <template #template>
              <el-skeleton-item variant="rect" style="height: 44px; border-radius: 6px" />
            </template>
          </el-skeleton>
        </div>
      </div>
      <el-table v-else v-loading="loading" :data="pagedData" style="width: 100%" :empty-text="$t('暂无工位数据')">
        <el-table-column prop="workstationCode" :label="$t('工位编码')" width="150">
          <template #default="{ row }">
            <span class="cell-code">{{ row.workstationCode }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="workstationName" :label="$t('工位名称')" min-width="160">
          <template #default="{ row }">
            <div class="ws-name">
              <span class="name-icon"><el-icon :size="14"><Location /></el-icon></span>
              {{ row.workstationName }}
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="productionLineName" :label="$t('所属生产线')" width="160">
          <template #default="{ row }">
            <span class="line-cell">{{ row.productionLineName || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="status" :label="$t('状态')" width="110">
          <template #default="{ row }">
            <span :class="['status-tag', `status-tag--${(row.status || '').toLowerCase()}`]">
              {{ statusMap[row.status] || row.status }}
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" :label="$t('创建时间')" width="190">
          <template #default="{ row }">
            <span class="time-cell">{{ formatTime(row.createTime) }}</span>
          </template>
        </el-table-column>
        <el-table-column v-if="canManage" :label="$t('操作')" width="176" fixed="right">
          <template #default="{ row }">
            <div class="action-buttons">
              <el-button type="primary" link size="small" @click="handleEdit(row)">
                <el-icon><Edit /></el-icon>{{ $t('编辑') }}
              </el-button>
              <el-button type="danger" link size="small" @click="handleDelete(row)">
                <el-icon><Delete /></el-icon>{{ $t('删除') }}
              </el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>
      <div v-if="filtered.length" class="pagination-wrapper">
        <el-pagination
          v-model:current-page="currentPage"
          v-model:page-size="pageSize"
          small
          background
          layout="total, prev, pager, next"
          :total="filtered.length"
        />
      </div>
    </div>

    <el-dialog v-model="dialogVisible" :title="$t(dialogTitle)" width="820px" class="theme-dialog entity-dialog" :close-on-click-modal="false" @closed="resetForm">
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top" class="entity-form" @submit.prevent>
        <div class="entity-summary-bar">
          <div class="entity-summary-bar__main">
            <span class="entity-summary-bar__icon"><el-icon><Location /></el-icon></span>
            <div>
              <div class="entity-summary-bar__title">{{ $t(dialogTitle) }}</div>
              <div class="entity-summary-bar__desc">{{ $t('维护工位编码、所属生产线、状态与产能参数') }}</div>
            </div>
          </div>
          <el-tag v-if="form.id" class="entity-summary-bar__badge" size="small" effect="plain">{{ form.workstationCode || '-' }}</el-tag>
        </div>

        <section class="entity-section">
          <div class="entity-section__head">
            <span class="entity-section__icon"><el-icon><Location /></el-icon></span>
            <div>
              <div class="entity-section__title">{{ $t('基础信息') }}</div>
              <div class="entity-section__desc">{{ $t('基础标识与所属生产线') }}</div>
            </div>
          </div>
          <div class="entity-section__body">
            <div class="entity-grid">
              <el-form-item :label="$t('工位编码')" prop="workstationCode">
                <el-input v-model="form.workstationCode" :placeholder="$t('如: WS-001')" maxlength="50" clearable @keyup.enter="handleSubmit" />
                <div class="field-hint">{{ $t('建议使用字母、数字和横线组合，如 WS-001') }}</div>
              </el-form-item>
              <el-form-item :label="$t('工位名称')" prop="workstationName">
                <el-input v-model="form.workstationName" :placeholder="$t('如: 加工工位1')" maxlength="100" clearable @keyup.enter="handleSubmit" />
                <div class="field-hint">{{ $t('建议填写清晰工位名称，如 1 号加工工位') }}</div>
              </el-form-item>
              <el-form-item class="span-2" :label="$t('所属生产线')" prop="productionLineId">
                <el-select v-model="form.productionLineId" filterable :placeholder="$t('请选择生产线')" style="width: 100%">
                  <el-option v-for="line in productionLines" :key="line.id" :label="line.lineName" :value="line.id" />
                </el-select>
                <div class="field-hint">{{ $t('工位将继承所属生产线的组织归属，并参与该产线排产') }}</div>
              </el-form-item>
            </div>
          </div>
        </section>

        <section class="entity-section">
          <div class="entity-section__head">
            <span class="entity-section__icon"><el-icon><Odometer /></el-icon></span>
            <div>
              <div class="entity-section__title">{{ $t('状态与产能') }}</div>
              <div class="entity-section__desc">{{ $t('产能与瓶颈标记会参与 APS 自动排产计算') }}</div>
            </div>
          </div>
          <div class="entity-section__body">
            <div class="entity-grid">
              <el-form-item class="span-2" :label="$t('状态')" prop="status">
                <el-radio-group v-model="form.status" class="status-choice status-choice--3">
                  <el-radio-button value="IDLE">
                    <el-icon><VideoPause /></el-icon> {{ $t('空闲') }}
                  </el-radio-button>
                  <el-radio-button value="RUNNING">
                    <el-icon><Odometer /></el-icon> {{ $t('运行中') }}
                  </el-radio-button>
                  <el-radio-button value="STOPPED">
                    <el-icon><CircleClose /></el-icon> {{ $t('停用') }}
                  </el-radio-button>
                </el-radio-group>
              </el-form-item>
              <el-form-item :label="$t('每小时产能')" prop="capacityPerHour">
                <el-input-number v-model="form.capacityPerHour" :min="0" :max="1000000" :step="10" controls-position="right" style="width: 100%" />
                <div class="field-hint">{{ $t('0 表示未配置有效产能，可能影响自动排产') }}</div>
              </el-form-item>
              <el-form-item :label="$t('瓶颈设备')" prop="isBottleneck">
                <div class="entity-switch-card" style="width: 100%">
                  <div class="entity-switch-card__text">
                    <div class="entity-switch-card__title">{{ form.isBottleneck === 1 ? $t('是') : $t('否') }}</div>
                    <div class="entity-switch-card__desc">{{ $t('标记为瓶颈设备后，排产会优先关注该工位产能') }}</div>
                  </div>
                  <el-switch v-model="form.isBottleneck" :active-value="1" :inactive-value="0" />
                </div>
              </el-form-item>
            </div>
          </div>
        </section>

        <AiFormCheck ref="aiCheckRef" entity-type="workstation" :payload="workstationCheckPayload" />
      </el-form>
      <template #footer>
        <div class="entity-dialog-footer">
          <span class="entity-dialog-footer__tip"><el-icon><MagicStick /></el-icon>{{ $t('保存前可先运行 AI 检查校验产能与关联关系') }}</span>
          <div class="entity-dialog-footer__actions">
            <el-button :disabled="submitting" @click="dialogVisible = false">{{ $t('取消') }}</el-button>
            <el-button type="primary" :loading="submitting" @click="handleSubmit">{{ $t('确定') }}</el-button>
          </div>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Location, VideoPause, Odometer, CircleClose, Search, Edit, Delete, RefreshLeft } from '@element-plus/icons-vue'
import { getProductionLineList, getWorkstationList, createWorkstation, updateWorkstation, deleteWorkstation } from '@/api/dashboard'
import { useUserStore } from '@/stores/user'
import AiFormCheck from '@/components/common/AiFormCheck.vue'

const { t } = useI18n()
const userStore = useUserStore()
const canManage = computed(() => ['ADMIN', 'MANAGER'].includes(String(userStore.userInfo?.role || '')))

interface Workstation {
  id: number | string
  workstationCode: string
  workstationName: string
  productionLineId: number | string
  productionLineName?: string
  status: string
  capacityPerHour?: number
  isBottleneck?: number
  createTime: string
}

interface ProductionLine {
  id: number | string
  lineName: string
}

const list = ref<Workstation[]>([])
const productionLines = ref<ProductionLine[]>([])
const loading = ref(false)
const keyword = ref('')
const statusFilter = ref('')
const lineFilter = ref<number | string | undefined>(undefined)
const currentPage = ref(1)
const pageSize = ref(10)
const dialogVisible = ref(false)
const dialogTitle = ref('新增工位')
const formRef = ref()
const aiCheckRef = ref()
const submitting = ref(false)
const form = ref<Partial<Workstation>>({ workstationCode: '', workstationName: '', productionLineId: undefined, status: 'IDLE', capacityPerHour: 100, isBottleneck: 0 })
const workstationCheckPayload = computed(() => ({
  workstationCode: form.value.workstationCode?.trim() || '',
  workstationName: form.value.workstationName?.trim() || '',
  productionLineId: form.value.productionLineId,
  status: form.value.status || 'IDLE',
  capacityPerHour: Number(form.value.capacityPerHour ?? 100),
  isBottleneck: Number(form.value.isBottleneck ?? 0),
}))
const rules = computed(() => ({
  workstationCode: [{ required: true, message: t('请输入工位编码'), trigger: 'blur' }],
  workstationName: [{ required: true, message: t('请输入工位名称'), trigger: 'blur' }],
  productionLineId: [{
    validator: (_r: any, value: any, cb: any) => {
      if (!value) cb(new Error(t('请选择所属生产线')))
      else cb()
    },
    trigger: 'change'
  }],
  status: [{ required: true, message: t('请选择{label}', { label: t('状态') }), trigger: 'change' }]
}))
const resetForm = () => {
  formRef.value?.clearValidate?.()
  submitting.value = false
  aiCheckRef.value?.reset?.()
}

const statusMap = computed<Record<string, string>>(() => ({
  IDLE: t('空闲'),
  RUNNING: t('运行中'),
  STOPPED: t('停用')
}))

const idleCount = computed(() => list.value.filter(r => r.status === 'IDLE').length)
const runningCount = computed(() => list.value.filter(r => r.status === 'RUNNING').length)
const stoppedCount = computed(() => list.value.filter(r => r.status === 'STOPPED').length)

const idKey = (value: unknown) => (value === null || value === undefined ? '' : String(value))

const filtered = computed(() => {
  let arr = list.value
  if (statusFilter.value) {
    arr = arr.filter(r => r.status === statusFilter.value)
  }
  if (lineFilter.value !== undefined && lineFilter.value !== null && lineFilter.value !== '') {
    arr = arr.filter(r => idKey(r.productionLineId) === idKey(lineFilter.value))
  }
  if (keyword.value) {
    const kw = keyword.value.toLowerCase()
    arr = arr.filter(r => `${r.workstationCode} ${r.workstationName}`.toLowerCase().includes(kw))
  }
  return arr
})

const pagedData = computed(() => {
  const start = (currentPage.value - 1) * pageSize.value
  return filtered.value.slice(start, start + pageSize.value)
})

watch([keyword, statusFilter, lineFilter], () => { currentPage.value = 1 })
watch(() => filtered.value.length, (len) => {
  const maxPage = Math.max(1, Math.ceil(len / pageSize.value))
  if (currentPage.value > maxPage) currentPage.value = maxPage
})

const setFilter = (status: string) => { statusFilter.value = status; currentPage.value = 1 }

const handleSearch = () => { currentPage.value = 1 }

const handleReset = () => { keyword.value = ''; statusFilter.value = ''; lineFilter.value = undefined; currentPage.value = 1 }

const formatTime = (time: string) => {
  if (!time) return '-'
  return String(time).replace('T', ' ').substring(0, 19)
}

const loadProductionLines = async () => {
  try {
    const res = await getProductionLineList()
    productionLines.value = res.data?.data || res.data || []
  } catch (e) {
    console.error(e)
  }
}

const loadData = async () => {
  loading.value = true
  try {
    const res = await getWorkstationList()
    const stations = res.data?.data || res.data || []
    list.value = stations.map((s: Workstation) => {
      const line = productionLines.value.find(p => idKey(p.id) === idKey(s.productionLineId))
      return { ...s, productionLineName: line?.lineName || '-' }
    })
  } catch (e) {
    console.error(e)
  } finally {
    loading.value = false
  }
}

const handleCreate = () => {
  form.value = { workstationCode: '', workstationName: '', productionLineId: undefined, status: 'IDLE', capacityPerHour: 100, isBottleneck: 0 }
  dialogTitle.value = '新增工位'
  dialogVisible.value = true
  aiCheckRef.value?.reset?.()
  formRef.value?.clearValidate?.()
}

const handleEdit = (row: Workstation) => {
  const line = productionLines.value.find(p => idKey(p.id) === idKey(row.productionLineId))
  form.value = {
    id: row.id,
    workstationCode: row.workstationCode || '',
    workstationName: row.workstationName || '',
    productionLineId: line ? line.id : row.productionLineId,
    status: row.status || 'IDLE',
    capacityPerHour: row.capacityPerHour ?? 100,
    isBottleneck: row.isBottleneck ?? 0,
  }
  dialogTitle.value = '编辑工位'
  dialogVisible.value = true
  aiCheckRef.value?.reset?.()
  formRef.value?.clearValidate?.()
}

const handleSubmit = async () => {
  if (submitting.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (valid === false) return
  submitting.value = true
  try {
    const payload = {
      ...(form.value.id ? { id: form.value.id } : {}),
      workstationCode: form.value.workstationCode?.trim(),
      workstationName: form.value.workstationName?.trim(),
      productionLineId: form.value.productionLineId,
      status: form.value.status || 'IDLE',
      capacityPerHour: Number(form.value.capacityPerHour ?? 100),
      isBottleneck: Number(form.value.isBottleneck ?? 0),
    }
    if (form.value.id) {
      await updateWorkstation(payload)
      ElMessage.success(t('更新成功'))
    } else {
      await createWorkstation(payload)
      ElMessage.success(t('创建成功'))
    }
    dialogVisible.value = false
    loadData()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('操作失败'))
  } finally {
    submitting.value = false
  }
}

const handleDelete = async (row: Workstation) => {
  try {
    await ElMessageBox.confirm(t('确定删除工位 "{name}" 吗?', { name: row.workstationName }), t('提示'), { type: 'warning' })
    await deleteWorkstation(row.id)
    ElMessage.success(t('删除成功'))
    loadData()
  } catch (e: any) {
    if (e !== 'cancel') {
      ElMessage.error(e?.response?.data?.message || e?.message || t('删除失败'))
    }
  }
}

onMounted(async () => {
  await loadProductionLines()
  loadData()
})
</script>

<style scoped>
.page-wrapper { background: var(--bg-app); min-height: 100%; }

.create-btn { height: 36px; padding: 0 16px; border-radius: var(--radius-md); }

.stat-card {
  position: relative;
  background: var(--bg-card);
  border: 1px solid var(--border-light);
  border-radius: var(--radius-lg);
  padding: 18px 20px;
  display: flex;
  align-items: center;
  gap: 14px;
  cursor: pointer;
  overflow: hidden;
  transition: all var(--transition-normal);
  animation: fadeInUp 0.4s ease both;
}

.stat-card:hover {
  transform: translateY(-3px);
  border-color: var(--accent);
  box-shadow: var(--shadow-md);
}

.stat-card.active {
  border-color: var(--accent);
  background: var(--accent-light);
}

.stat-icon-wrap {
  width: 44px;
  height: 44px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 12px;
  flex-shrink: 0;
}

.stat-icon-wrap.info { background: var(--info-light); color: var(--info); }
.stat-icon-wrap.success { background: var(--success-light); color: var(--success); }
.stat-icon-wrap.primary { background: var(--accent-light); color: var(--accent); }
.stat-icon-wrap.warning { background: var(--warning-light); color: var(--warning); }

.stat-content { flex: 1; }
.stat-value { font-size: 26px; font-weight: 700; color: var(--text-primary); line-height: 1.2; }
.stat-label { font-size: 13px; color: var(--text-muted); margin-top: 3px; }

.search-input { width: 220px; }
.line-select { width: 170px; }
.status-select { width: 130px; }

.table-panel {
  background: var(--bg-card);
  border: 1px solid var(--border-light);
  border-radius: var(--radius-lg);
  overflow: hidden;
}

.table-panel :deep(.el-table th) { font-weight: 600; color: var(--text-secondary); font-size: 13px; }

.skeleton-wrap { display: flex; flex-direction: column; gap: 8px; padding: 16px; }

.cell-code { font-family: SF Mono, Consolas, monospace; color: var(--accent); font-weight: 500; }

.ws-name { display: flex; align-items: center; gap: 8px; color: var(--text-primary); }
.name-icon {
  width: 26px; height: 26px; display: flex; align-items: center; justify-content: center;
  background: var(--bg-hover); border-radius: var(--radius-sm); color: var(--accent); flex-shrink: 0;
}

.line-cell { color: var(--text-secondary); }

.status-tag--idle { background: var(--success-light); color: var(--success); }
.status-tag--running { background: var(--accent-light); color: var(--accent); }
.status-tag--stopped { background: var(--warning-light); color: var(--warning); }

.time-cell { color: var(--text-muted); font-size: 13px; }
.action-buttons { display: flex; gap: 4px; }

html.light .stat-card, html.light .table-panel { box-shadow: var(--shadow-sm); }
html.light .stat-card:hover { box-shadow: var(--shadow-md); }

@keyframes fadeInUp {
  from { opacity: 0; transform: translateY(15px); }
  to { opacity: 1; transform: translateY(0); }
}
</style>
