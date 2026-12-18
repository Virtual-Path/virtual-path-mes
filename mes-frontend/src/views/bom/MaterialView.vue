<template>
  <div class="page-view">
    <div class="page-header">
      <div class="header-left">
        <div class="page-title">
          <el-icon size="24"><Box /></el-icon>
          <h1>物料管理</h1>
        </div>
        <p class="page-desc">物料主数据 · 库存查询 · BOM关联</p>
      </div>
      <div class="header-actions">
        <el-button type="primary" @click="handleCreate"><el-icon><Plus /></el-icon>新建物料</el-button>
      </div>
    </div>

    <div class="filter-bar">
      <el-input v-model="searchForm.keyword" placeholder="搜索物料名称或编码..." clearable class="search-input" prefix-icon="Search" @keyup.enter="handleSearch" @clear="handleSearch" />
      <el-select v-model="searchForm.materialType" placeholder="全部类型" clearable style="width:140px" @change="handleSearch">
        <el-option label="原材料" value="RAW" /><el-option label="半成品" value="SEMI" /><el-option label="成品" value="FINISHED" /><el-option label="辅助材料" value="SUPPLY" />
      </el-select>
      <el-button type="primary" :loading="loading" @click="handleSearch">查询</el-button>
      <el-button @click="handleReset">重置</el-button>
      <span class="result-count">共 <b>{{ pagination.total }}</b> 种物料</span>
    </div>

    <div class="table-wrapper">
      <div v-if="loading && !tableData.length" class="skeleton-wrap">
        <div v-for="i in 6" :key="i" class="skeleton-row">
          <el-skeleton animated>
            <template #template>
              <el-skeleton-item variant="rect" style="height: 44px; border-radius: 8px" />
            </template>
          </el-skeleton>
        </div>
      </div>
      <el-table v-else v-loading="loading" :data="tableData" stripe class="material-table" style="width:100%" empty-text="暂无物料数据">
        <el-table-column type="index" label="#" width="56" align="center" />
        <el-table-column prop="materialCode" label="物料编码" min-width="130">
          <template #default="{ row }"><span class="cell-code">{{ row.materialCode }}</span></template>
        </el-table-column>
        <el-table-column prop="materialName" label="物料名称" min-width="180" show-overflow-tooltip />
        <el-table-column label="类型" width="110" align="center">
          <template #default="{ row }"><el-tag :type="typeMap[row.materialType] || 'info'" size="small" effect="plain">{{ typeLabel(row.materialType) }}</el-tag></template>
        </el-table-column>
        <el-table-column prop="unit" label="单位" width="70" align="center"><template #default="{ row }">{{ unitLabel(row.unit) }}</template></el-table-column>
        <el-table-column prop="spec" label="规格" min-width="160" show-overflow-tooltip>
          <template #default="{ row }">{{ row.spec || '-' }}</template>
        </el-table-column>
        <el-table-column prop="defaultPrice" label="单价" width="110" align="right">
          <template #default="{ row }"><span class="price-text">{{ row.defaultPrice ? '¥' + Number(row.defaultPrice).toFixed(2) : '-' }}</span></template>
        </el-table-column>
        <el-table-column label="库存" width="120" align="center">
          <template #default="{ row }">
            <span class="stock-chip" :class="{ 'is-low': (row.inventory?.quantity || 0) <= (row.minStock || 0) }">
              {{ row.inventory?.quantity || 0 }}{{ unitLabel(row.unit) }}
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="108" align="center">
          <template #default="{ row }"><el-tag :type="row.status === 'ACTIVE' ? 'success' : 'info'" size="small" effect="plain">{{ row.status === 'ACTIVE' ? '启用' : '停用' }}</el-tag></template>
        </el-table-column>
        <el-table-column label="操作" width="200" fixed="right" align="center">
          <template #default="{ row }">
            <div class="action-group">
              <el-button text type="primary" size="small" @click="handleEdit(row)">编辑</el-button>
              <el-button text type="primary" size="small" @click="handleInventory(row)">库存</el-button>
              <el-button text type="danger" size="small" @click="handleDelete(row)">删除</el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>
      <div class="pagination-bar">
        <el-pagination v-model:current-page="pagination.page" v-model:page-size="pagination.size" small :total="pagination.total" :page-sizes="[10,20,50]" layout="total, sizes, prev, pager, next" background @size-change="loadData" @current-change="loadData" />
      </div>
    </div>

    <el-dialog v-model="dialogVisible" :title="form.id ? '编辑物料' : '新建物料'" width="620px" top="8vh" :close-on-click-modal="false" @closed="resetForm">
      <el-form ref="materialFormRef" :model="form" :rules="rules" label-width="84px" @submit.prevent>
        <el-row :gutter="16">
          <el-col :span="12"><el-form-item label="物料编码" prop="materialCode" required><el-input v-model="form.materialCode" placeholder="如 RAW-001" maxlength="50" clearable /></el-form-item></el-col>
          <el-col :span="12"><el-form-item label="物料名称" prop="materialName" required><el-input v-model="form.materialName" placeholder="请输入名称" maxlength="100" clearable /></el-form-item></el-col>
        </el-row>
        <el-row :gutter="16">
          <el-col :span="12"><el-form-item label="类型" prop="materialType" required><el-select v-model="form.materialType" style="width:100%"><el-option label="原材料" value="RAW" /><el-option label="半成品" value="SEMI" /><el-option label="成品" value="FINISHED" /><el-option label="辅助材料" value="SUPPLY" /></el-select></el-form-item></el-col>
          <el-col :span="12"><el-form-item label="单位" prop="unit" required><el-select v-model="form.unit" style="width:100%" allow-create filterable><el-option label="个" value="pcs" /><el-option label="张" value="sheet" /><el-option label="kg" value="kg" /><el-option label="米" value="m" /><el-option label="件" value="件" /><el-option label="桶" value="pail" /></el-select></el-form-item></el-col>
        </el-row>
        <el-form-item label="规格型号" prop="spec"><el-input v-model="form.spec" placeholder="如 1200x800x2mm" maxlength="100" clearable /></el-form-item>
        <el-row :gutter="16">
          <el-col :span="12"><el-form-item label="单价" prop="defaultPrice"><el-input-number v-model="form.defaultPrice" :precision="2" :min="0" controls-position="right" style="width:100%" /></el-form-item></el-col>
          <el-col :span="12"><el-form-item label="状态" prop="status"><el-select v-model="form.status" style="width:100%"><el-option label="启用" value="ACTIVE" /><el-option label="停用" value="INACTIVE" /></el-select></el-form-item></el-col>
        </el-row>
        <el-row :gutter="16">
          <el-col :span="12"><el-form-item label="最低库存" prop="minStock"><el-input-number v-model="form.minStock" :min="0" :precision="2" controls-position="right" style="width:100%" /></el-form-item></el-col>
          <el-col :span="12"><el-form-item label="最高库存" prop="maxStock"><el-input-number v-model="form.maxStock" :min="0" :precision="2" controls-position="right" style="width:100%" /></el-form-item></el-col>
        </el-row>
        <el-form-item label="备注" prop="description"><el-input v-model="form.description" type="textarea" :rows="2" maxlength="300" show-word-limit placeholder="可选，填写物料说明" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSubmit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Box, Plus } from '@element-plus/icons-vue'
import request from '@/api'

const loading = ref(false)
const saving = ref(false)
const tableData = ref<any[]>([])
const dialogVisible = ref(false)
const materialFormRef = ref()
const searchForm = reactive({ keyword: '', materialType: '' })
const pagination = reactive({ page: 1, size: 20, total: 0 })
const form = reactive<any>({})
const rules = {
  materialCode: [{ required: true, message: '请输入物料编码', trigger: 'blur' }],
  materialName: [{ required: true, message: '请输入物料名称', trigger: 'blur' }],
  materialType: [{ required: true, message: '请选择物料类型', trigger: 'change' }],
  unit: [{ required: true, message: '请选择单位', trigger: 'change' }]
}
const resetForm = () => {
  materialFormRef.value?.clearValidate?.()
  saving.value = false
}
const handleSearch = () => {
  pagination.page = 1
  loadData()
}
const handleReset = () => {
  searchForm.keyword = ''
  searchForm.materialType = ''
  pagination.page = 1
  loadData()
}

const typeMap: Record<string, string> = { RAW: 'warning', SEMI: 'primary', FINISHED: 'success', SUPPLY: 'info' }
function typeLabel(v: string) { const m: Record<string, string> = { RAW: '原材料', SEMI: '半成品', FINISHED: '成品', SUPPLY: '辅助材料' }; return m[v] || v }
function unitLabel(v: string) { const m: Record<string, string> = { pcs: '个', sheet: '张', kg: 'kg', m: 'm', pail: '桶' }; return m[v] || v || '' }

async function loadData() {
  loading.value = true
  try {
    const res = await request({ url: '/dashboard/material/list', method: 'get', params: { ...searchForm, page: pagination.page, size: pagination.size } })
    const d = res?.data || res || []
    tableData.value = d.records || d || []
    pagination.total = d.total || 0
  } catch { ElMessage.error('加载失败') }
  finally { loading.value = false }
}

function handleCreate() {
  Object.assign(form, { materialCode: '', materialName: '', materialType: 'RAW', unit: 'pcs', spec: '', defaultPrice: 0, minStock: 0, maxStock: 0, status: 'ACTIVE', description: '' })
  dialogVisible.value = true
  materialFormRef.value?.clearValidate?.()
}

function handleEdit(row: any) {
  Object.assign(form, {
    id: row.id,
    materialCode: row.materialCode || '',
    materialName: row.materialName || '',
    materialType: row.materialType || 'RAW',
    unit: row.unit || 'pcs',
    spec: row.spec || '',
    defaultPrice: row.defaultPrice ?? 0,
    minStock: row.minStock ?? 0,
    maxStock: row.maxStock ?? 0,
    status: row.status || 'ACTIVE',
    description: row.description || '',
  })
  dialogVisible.value = true
  materialFormRef.value?.clearValidate?.()
}

async function handleSubmit() {
  if (saving.value) return
  const valid = await materialFormRef.value?.validate().catch(() => false)
  if (valid === false) return
  saving.value = true
  try {
    const payload = {
      ...form,
      materialCode: form.materialCode?.trim(),
      materialName: form.materialName?.trim(),
    }
    if (form.id) { await request({ url: `/dashboard/material/${form.id}`, method: 'put', data: payload }); ElMessage.success('更新成功') }
    else { await request({ url: '/dashboard/material', method: 'post', data: payload }); ElMessage.success('创建成功') }
    dialogVisible.value = false; loadData()
  } catch (e: any) { ElMessage.error(e?.response?.data?.message || e?.message || '保存失败') }
  finally { saving.value = false }
}

function handleDelete(row: any) {
  ElMessageBox.confirm('确认删除「' + row.materialName + '」？', '删除确认', { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' })
    .then(async () => { try { await request({ url: `/dashboard/material/${row.id}`, method: 'delete' }); ElMessage.success('已删除'); loadData() } catch { ElMessage.error('删除失败') } }).catch(() => {})
}

function handleInventory(row: { materialName?: string }) { ElMessage.info(`「${row.materialName ?? ''}」库存管理功能开发中`) }

onMounted(() => loadData())
</script>

<style scoped>
.page-view { display: flex; flex-direction: column; gap: 16px; min-height: 100%; }

.search-input { width: 260px; }

.result-count {
  margin-left: auto;
  font-size: 12px;
  color: var(--text-tertiary);
  padding: 5px 12px;
  border-radius: 999px;
  background: var(--bg-hover);
  border: 1px solid var(--border-light);
  white-space: nowrap;
}
.result-count b { color: var(--accent); font-weight: 700; margin: 0 2px; }

.skeleton-wrap { display: flex; flex-direction: column; gap: 8px; padding: 16px; }

.table-wrapper {
  background: var(--bg-card);
  border: 1px solid var(--border-color);
  border-radius: 16px;
  overflow: hidden;
  box-shadow: var(--shadow-sm);
}
.table-wrapper :deep(.material-table) { background: transparent; }
.table-wrapper :deep(.el-table__header-wrapper th.el-table__cell) {
  background: var(--bg-hover) !important;
  border-bottom: 1px solid var(--border-color) !important;
}
.cell-code {
  font-family: 'SF Mono', Consolas, monospace;
  color: var(--accent);
  font-weight: 600;
  font-size: 12.5px;
  letter-spacing: .2px;
  padding: 3px 8px;
  border-radius: 7px;
  background: var(--accent-light);
  border: 1px solid rgba(59, 130, 246, 0.2);
  display: inline-block;
  white-space: nowrap;
}
.price-text { font-family: 'SF Mono', Consolas, monospace; font-weight: 600; color: var(--text-primary); white-space: nowrap; }
.stock-chip {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 64px;
  padding: 2px 9px;
  border-radius: 999px;
  font-family: 'SF Mono', Consolas, monospace;
  font-size: 12px;
  font-weight: 600;
  color: var(--success);
  background: var(--success-light);
  border: 1px solid rgba(16, 185, 129, 0.22);
  white-space: nowrap;
}
.stock-chip.is-low {
  color: var(--danger);
  background: var(--danger-light);
  border-color: rgba(239, 68, 68, 0.28);
}
.action-group { display: inline-flex; align-items: center; justify-content: center; gap: 2px; white-space: nowrap; }
.action-group :deep(.el-button) { margin: 0 !important; padding: 4px 7px !important; }

.pagination-bar {
  display: flex;
  justify-content: flex-end;
  padding: 12px 16px;
  border-top: 1px solid var(--border-light);
  background: var(--bg-card);
}
</style>