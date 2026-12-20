<template>
  <div class="page-wrapper basic-list-page">
    <div class="page-header">
      <div class="header-left">
        <div class="page-title">
          <el-icon><Connection /></el-icon>
          <h1>{{ $t('生产线管理') }}</h1>
        </div>
        <p class="page-desc">{{ $t('生产线配置与管理') }}</p>
      </div>
      <div class="header-actions">
        <el-button v-if="canManage" type="primary" class="create-btn" @click="handleCreate">
          <el-icon><Plus /></el-icon>
          {{ $t('新增生产线') }}
        </el-button>
      </div>
    </div>

    <div class="stats-grid stats-grid--3">
      <div class="stat-card" :class="{ active: statusFilter === '' }" @click="setFilter('')">
        <div class="stat-icon-wrap info">
          <el-icon size="22"><Connection /></el-icon>
        </div>
        <div class="stat-content">
          <div class="stat-value">{{ list.length }}</div>
          <div class="stat-label">{{ $t('生产线总数') }}</div>
        </div>
      </div>
      <div class="stat-card" :class="{ active: statusFilter === 'NORMAL' }" @click="setFilter('NORMAL')">
        <div class="stat-icon-wrap success">
          <el-icon size="22"><CircleCheck /></el-icon>
        </div>
        <div class="stat-content">
          <div class="stat-value">{{ normalCount }}</div>
          <div class="stat-label">{{ $t('正常') }}</div>
        </div>
      </div>
      <div class="stat-card" :class="{ active: statusFilter === 'STOPPED' }" @click="setFilter('STOPPED')">
        <div class="stat-icon-wrap warning">
          <el-icon size="22"><VideoPause /></el-icon>
        </div>
        <div class="stat-content">
          <div class="stat-value">{{ stoppedCount }}</div>
          <div class="stat-label">{{ $t('停用') }}</div>
        </div>
      </div>
    </div>

    <div class="filter-bar">
      <el-input v-model="keyword" :placeholder="$t('搜索编码或名称...')" clearable class="search-input">
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
      <el-select v-model="statusFilter" :placeholder="$t('状态')" clearable class="status-select">
        <el-option :label="$t('正常')" value="NORMAL" />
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
      <el-table v-else v-loading="loading" :data="pagedData" style="width: 100%" :empty-text="$t('暂无生产线数据')">
        <el-table-column prop="lineCode" :label="$t('生产线编码')" width="170">
          <template #default="{ row }">
            <span class="cell-code">{{ row.lineCode }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="lineName" :label="$t('生产线名称')" min-width="180">
          <template #default="{ row }">
            <div class="line-name">
              <span class="name-icon"><el-icon :size="14"><Connection /></el-icon></span>
              {{ row.lineName }}
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="status" :label="$t('状态')" width="120">
          <template #default="{ row }">
            <span :class="['status-tag', `status-tag--${row.status === 'NORMAL' ? 'normal' : 'stopped'}`]">
              {{ row.status === 'NORMAL' ? $t('正常') : $t('停用') }}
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

    <el-dialog v-model="dialogVisible" :title="$t(dialogTitle)" width="720px" class="theme-dialog entity-dialog" :close-on-click-modal="false" @closed="resetForm">
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top" class="entity-form" @submit.prevent>
        <div class="entity-summary-bar">
          <div class="entity-summary-bar__main">
            <span class="entity-summary-bar__icon"><el-icon><Connection /></el-icon></span>
            <div>
              <div class="entity-summary-bar__title">{{ $t(dialogTitle) }}</div>
              <div class="entity-summary-bar__desc">{{ $t('维护生产线编码、名称与运行状态') }}</div>
            </div>
          </div>
          <el-tag v-if="form.id" class="entity-summary-bar__badge" size="small" effect="plain">{{ form.lineCode || '-' }}</el-tag>
        </div>

        <section class="entity-section">
          <div class="entity-section__head">
            <span class="entity-section__icon"><el-icon><Connection /></el-icon></span>
            <div>
              <div class="entity-section__title">{{ $t('基础信息') }}</div>
              <div class="entity-section__desc">{{ $t('用于列表展示、业务识别和上下游关联') }}</div>
            </div>
          </div>
          <div class="entity-section__body">
            <div class="entity-grid">
              <el-form-item :label="$t('生产线编码')" prop="lineCode">
                <el-input v-model="form.lineCode" :placeholder="$t('如: LINE-001')" maxlength="50" clearable @keyup.enter="handleSubmit" />
                <div class="field-hint">{{ $t('建议使用字母、数字和横线组合，如 LINE-001') }}</div>
              </el-form-item>
              <el-form-item :label="$t('生产线名称')" prop="lineName">
                <el-input v-model="form.lineName" :placeholder="$t('如: 总装生产线')" maxlength="100" clearable @keyup.enter="handleSubmit" />
                <div class="field-hint">{{ $t('建议填写清晰的生产线名称，便于排产与报工选择') }}</div>
              </el-form-item>
            </div>
          </div>
        </section>

        <section class="entity-section">
          <div class="entity-section__head">
            <span class="entity-section__icon"><el-icon><VideoPause /></el-icon></span>
            <div>
              <div class="entity-section__title">{{ $t('运行状态') }}</div>
              <div class="entity-section__desc">{{ $t('停用后该生产线不再参与生产调度') }}</div>
            </div>
          </div>
          <div class="entity-section__body">
            <el-form-item :label="$t('状态')" prop="status">
              <el-radio-group v-model="form.status" class="status-choice">
                <el-radio-button value="NORMAL">
                  <el-icon><CircleCheck /></el-icon> {{ $t('正常') }}
                </el-radio-button>
                <el-radio-button value="STOPPED">
                  <el-icon><VideoPause /></el-icon> {{ $t('停用') }}
                </el-radio-button>
              </el-radio-group>
              <div class="field-hint">{{ $t('停用后该生产线不再参与生产调度') }}</div>
            </el-form-item>
          </div>
        </section>

        <AiFormCheck ref="aiCheckRef" entity-type="productionLine" :payload="lineCheckPayload" />
      </el-form>
      <template #footer>
        <div class="entity-dialog-footer">
          <span class="entity-dialog-footer__tip"><el-icon><MagicStick /></el-icon>{{ $t('保存前可先运行 AI 输入检查') }}</span>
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
import { Plus, Connection, CircleCheck, VideoPause, Search, Edit, Delete, RefreshLeft } from '@element-plus/icons-vue'
import { getProductionLineList, createProductionLine, updateProductionLine, deleteProductionLine } from '@/api/dashboard'
import { useUserStore } from '@/stores/user'
import AiFormCheck from '@/components/common/AiFormCheck.vue'

const { t } = useI18n()
const userStore = useUserStore()
const canManage = computed(() => ['ADMIN', 'MANAGER'].includes(String(userStore.userInfo?.role || '')))

interface ProductionLine {
  id: number
  lineCode: string
  lineName: string
  status: string
  createTime: string
}

const list = ref<ProductionLine[]>([])
const loading = ref(false)
const keyword = ref('')
const statusFilter = ref('')
const currentPage = ref(1)
const pageSize = ref(10)
const dialogVisible = ref(false)
const dialogTitle = ref('新增生产线')
const formRef = ref()
const aiCheckRef = ref()
const submitting = ref(false)
const form = ref<Partial<ProductionLine>>({ id: 0, lineCode: '', lineName: '', status: 'NORMAL' })
const lineCheckPayload = computed(() => ({
  lineCode: form.value.lineCode?.trim() || '',
  lineName: form.value.lineName?.trim() || '',
  status: form.value.status || 'NORMAL',
}))
const rules = computed(() => ({
  lineCode: [{ required: true, message: t('请输入生产线编码'), trigger: 'blur' }],
  lineName: [{ required: true, message: t('请输入生产线名称'), trigger: 'blur' }],
  status: [{ required: true, message: t('请选择{label}', { label: t('状态') }), trigger: 'change' }]
}))
const resetForm = () => {
  formRef.value?.clearValidate?.()
  submitting.value = false
  aiCheckRef.value?.reset?.()
}

const normalCount = computed(() => list.value.filter(r => r.status === 'NORMAL').length)
const stoppedCount = computed(() => list.value.filter(r => r.status === 'STOPPED').length)

const filtered = computed(() => {
  let arr = list.value
  if (statusFilter.value) {
    arr = arr.filter(r => r.status === statusFilter.value)
  }
  if (keyword.value) {
    const kw = keyword.value.toLowerCase()
    arr = arr.filter(r => `${r.lineCode} ${r.lineName}`.toLowerCase().includes(kw))
  }
  return arr
})

const pagedData = computed(() => {
  const start = (currentPage.value - 1) * pageSize.value
  return filtered.value.slice(start, start + pageSize.value)
})

watch([keyword, statusFilter], () => { currentPage.value = 1 })
watch(() => filtered.value.length, (len) => {
  const maxPage = Math.max(1, Math.ceil(len / pageSize.value))
  if (currentPage.value > maxPage) currentPage.value = maxPage
})

const setFilter = (status: string) => { statusFilter.value = status; currentPage.value = 1 }

const handleSearch = () => { currentPage.value = 1 }

const handleReset = () => { keyword.value = ''; statusFilter.value = ''; currentPage.value = 1 }

const formatTime = (time: string) => {
  if (!time) return '-'
  return String(time).replace('T', ' ').substring(0, 19)
}

const loadData = async () => {
  loading.value = true
  try {
    const res = await getProductionLineList()
    list.value = res.data?.data || res.data || []
  } catch (e) {
    console.error(e)
  } finally {
    loading.value = false
  }
}

const handleCreate = () => {
  form.value = { lineCode: '', lineName: '', status: 'NORMAL' }
  dialogTitle.value = '新增生产线'
  dialogVisible.value = true
  aiCheckRef.value?.reset?.()
  formRef.value?.clearValidate?.()
}

const handleEdit = (row: ProductionLine) => {
  form.value = {
    id: row.id,
    lineCode: row.lineCode || '',
    lineName: row.lineName || '',
    status: row.status || 'NORMAL',
  }
  dialogTitle.value = '编辑生产线'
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
      lineCode: form.value.lineCode?.trim(),
      lineName: form.value.lineName?.trim(),
      status: form.value.status || 'NORMAL',
    }
    if (form.value.id) {
      await updateProductionLine(payload)
      ElMessage.success(t('更新成功'))
    } else {
      await createProductionLine(payload)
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

const handleDelete = async (row: ProductionLine) => {
  try {
    await ElMessageBox.confirm(t('确定删除生产线 "{name}" 吗?', { name: row.lineName }), t('提示'), { type: 'warning' })
    await deleteProductionLine(row.id)
    ElMessage.success(t('删除成功'))
    loadData()
  } catch (e: any) {
    if (e !== 'cancel') {
      ElMessage.error(e?.response?.data?.message || e?.message || t('删除失败'))
    }
  }
}

onMounted(() => {
  loadData()
})
</script>

<style scoped>
.page-wrapper { background: var(--bg-app); min-height: 100%; }

.create-btn { height: 36px; padding: 0 16px; border-radius: var(--radius-md); }

.stats-grid--3 { grid-template-columns: repeat(3, 1fr); }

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
.stat-icon-wrap.warning { background: var(--warning-light); color: var(--warning); }

.stat-content { flex: 1; }
.stat-value { font-size: 26px; font-weight: 700; color: var(--text-primary); line-height: 1.2; }
.stat-label { font-size: 13px; color: var(--text-muted); margin-top: 3px; }

.search-input { width: 240px; }
.status-select { width: 140px; }

.table-panel {
  background: var(--bg-card);
  border: 1px solid var(--border-light);
  border-radius: var(--radius-lg);
  overflow: hidden;
}

.table-panel :deep(.el-table th) { font-weight: 600; color: var(--text-secondary); font-size: 13px; }

.skeleton-wrap { display: flex; flex-direction: column; gap: 8px; padding: 16px; }

.cell-code { font-family: SF Mono, Consolas, monospace; color: var(--accent); font-weight: 500; }

.line-name { display: flex; align-items: center; gap: 8px; color: var(--text-primary); }
.name-icon {
  width: 26px; height: 26px; display: flex; align-items: center; justify-content: center;
  background: var(--bg-hover); border-radius: var(--radius-sm); color: var(--accent); flex-shrink: 0;
}

.status-tag--normal { background: var(--success-light); color: var(--success); }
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
