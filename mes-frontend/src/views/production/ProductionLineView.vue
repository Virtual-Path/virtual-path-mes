<template>
  <div class="page-wrapper basic-list-page">
    <PageHeader :title="$t('生产线管理')" :description="$t('生产线配置与管理')" :icon="Connection">
      <template #actions>
        <el-button v-if="canManage" type="primary" class="create-btn" @click="handleCreate">
          <el-icon><Plus /></el-icon>
          {{ $t('新增生产线') }}
        </el-button>
      </template>
    </PageHeader>

    <div class="stats-grid stats-grid--3">
      <StatCard :active="statusFilter === ''" tone="info" :icon="Connection" :value="list.length" :label="$t('生产线总数')" @select="setFilter('')" />
      <StatCard :active="statusFilter === 'NORMAL'" tone="success" :icon="CircleCheck" :value="normalCount" :label="$t('正常')" @select="setFilter('NORMAL')" />
      <StatCard :active="statusFilter === 'STOPPED'" tone="warning" :icon="VideoPause" :value="stoppedCount" :label="$t('停用')" @select="setFilter('STOPPED')" />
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
      <ResultCount :count="filtered.length" label-key="共 {n} 条" />
    </div>

    <DataTableCard variant="panel" :loading="loading" :empty="!list.length" :skeleton-rows="5">
      <el-table v-loading="loading" :data="pagedData" style="width: 100%" :empty-text="$t('暂无生产线数据')">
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
      <template #footer>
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
      </template>
    </DataTableCard>

    <el-dialog v-model="dialogVisible" :title="$t(dialogTitle)" width="720px" class="theme-dialog entity-dialog" :close-on-click-modal="false" @closed="resetForm">
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top" class="entity-form" @submit.prevent>
        <EntitySummaryBar :icon="Connection" :title="$t(dialogTitle)" :description="$t('维护生产线编码、名称与运行状态')">
          <template #badge>
            <el-tag v-if="form.id" class="entity-summary-bar__badge" size="small" effect="plain">{{ form.lineCode || '-' }}</el-tag>
          </template>
        </EntitySummaryBar>

        <EntityFormSection :icon="Connection" :title="$t('基础信息')" :description="$t('用于列表展示、业务识别和上下游关联')">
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
        </EntityFormSection>

        <EntityFormSection :icon="VideoPause" :title="$t('运行状态')" :description="$t('停用后该生产线不再参与生产调度')">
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
        </EntityFormSection>

        <AiFormCheck ref="aiCheckRef" entity-type="productionLine" :payload="lineCheckPayload" />
      </el-form>
      <template #footer>
        <EntityDialogFooter :tip="$t('保存前可先运行 AI 输入检查')" :loading="submitting" @cancel="dialogVisible = false" @confirm="handleSubmit" />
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
import PageHeader from '@/components/common/PageHeader.vue'
import StatCard from '@/components/common/StatCard.vue'
import DataTableCard from '@/components/common/DataTableCard.vue'
import ResultCount from '@/components/common/ResultCount.vue'
import EntitySummaryBar from '@/components/common/EntitySummaryBar.vue'
import EntityFormSection from '@/components/common/EntityFormSection.vue'
import EntityDialogFooter from '@/components/common/EntityDialogFooter.vue'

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
.stats-grid--3 { grid-template-columns: repeat(3, 1fr); }
.status-select { width: 140px; }

.cell-code { font-family: SF Mono, Consolas, monospace; color: var(--accent); font-weight: 500; }

.line-name { display: flex; align-items: center; gap: 8px; color: var(--text-primary); }
.name-icon {
  width: 26px; height: 26px; display: flex; align-items: center; justify-content: center;
  background: var(--bg-hover); border-radius: var(--radius-sm); color: var(--accent); flex-shrink: 0;
}

.status-tag--normal { background: var(--success-light); color: var(--success); }
.status-tag--stopped { background: var(--warning-light); color: var(--warning); }

.time-cell { color: var(--text-muted); font-size: 13px; }
</style>
