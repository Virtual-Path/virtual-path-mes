<template>
  <div class="page-view">
    <div class="page-header">
      <div class="header-left">
        <div class="page-title">
          <el-icon size="24"><List /></el-icon>
          <h1>{{ $t('BOM管理') }}</h1>
        </div>
        <p class="page-desc">{{ $t('物料清单 · 产品结构 · BOM维护') }}</p>
      </div>
      <div class="header-actions">
        <el-button v-if="canManage" type="primary" @click="handleCreate"><el-icon><Plus /></el-icon>{{ $t('新建BOM') }}</el-button>
      </div>
    </div>

    <div class="filter-bar">
      <el-input v-model="searchForm.keyword" :placeholder="$t('搜索BOM编号或名称...')" clearable class="search-input" prefix-icon="Search" @keyup.enter="handleSearch" @clear="handleSearch" />
      <el-select v-model="searchForm.status" :placeholder="$t('全部状态')" clearable style="width:140px" @change="handleSearch">
        <el-option :label="$t('草稿')" value="DRAFT" />
        <el-option :label="$t('已验证')" value="VALIDATED" />
        <el-option :label="$t('已发布')" value="PUBLISHED" />
        <el-option :label="$t('已发布(旧)')" value="RELEASED" />
      </el-select>
      <el-button type="primary" :loading="loading" @click="handleSearch">{{ $t('查询') }}</el-button>
      <el-button @click="handleReset">{{ $t('重置') }}</el-button>
      <i18n-t keypath="共 {n} 条 BOM" tag="span" class="result-count">
        <template #n><b>{{ pagination.total }}</b></template>
      </i18n-t>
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
      <el-table v-else v-loading="loading" :data="pagedTableData" stripe class="bom-table" style="width:100%" :empty-text="$t('暂无BOM数据')">
        <el-table-column type="index" label="#" width="56" align="center" />
        <el-table-column prop="bomCode" :label="$t('BOM编号')" min-width="150">
          <template #default="{ row }"><span class="cell-code">{{ row.bomCode }}</span></template>
        </el-table-column>
        <el-table-column prop="bomName" :label="$t('BOM名称')" min-width="230" show-overflow-tooltip />
        <el-table-column prop="productId" :label="$t('产品')" width="110" align="center">
          <template #default="{ row }">
            <span class="product-chip">{{ row.productId ? $t('产品#{id}', { id: row.productId }) : '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="productQuantity" :label="$t('产出数量')" width="100" align="right">
          <template #default="{ row }"><span class="num-text">{{ row.productQuantity ?? '-' }}</span></template>
        </el-table-column>
        <el-table-column prop="version" :label="$t('版本')" width="88" align="center">
          <template #default="{ row }"><span class="version-chip">{{ row.version || 'V1.0' }}</span></template>
        </el-table-column>
        <el-table-column prop="status" :label="$t('状态')" width="110" align="center">
          <template #default="{ row }">
            <el-tag :type="statusTag(row.status)" size="small" effect="plain">{{ statusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column :label="$t('操作')" width="230" fixed="right" align="center">
          <template #default="{ row }">
            <div class="action-group">
              <el-button v-if="canManage" text type="primary" size="small" @click="handleEdit(row)">{{ $t('编辑') }}</el-button>
              <el-button text type="primary" size="small" @click="handleItems(row)">{{ $t('物料') }}</el-button>
              <el-button v-if="canManage && row.status === 'DRAFT'" text type="success" size="small" @click="handleValidate(row)">{{ $t('验证') }}</el-button>
              <el-button v-if="canManage" text type="danger" size="small" @click="handleDelete(row)">{{ $t('删除') }}</el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>
      <div class="pagination-bar">
        <el-pagination v-model:current-page="pagination.page" v-model:page-size="pagination.size" small :total="pagination.total" :page-sizes="[10,20,50]" layout="total, sizes, prev, pager, next" background @size-change="handleSizeChange" />
      </div>
    </div>

    <el-dialog v-model="dialogVisible" :title="form.id ? $t('编辑BOM') : $t('新建BOM')" width="600px" top="10vh" :close-on-click-modal="false" @closed="resetBomForm">
      <el-form ref="bomFormRef" :model="form" :rules="bomRules" label-width="96px" @submit.prevent>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item :label="$t('BOM编号')" prop="bomCode" required>
              <el-input v-model="form.bomCode" :placeholder="$t('如 BOM-001')" maxlength="50" clearable />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item :label="$t('BOM名称')" prop="bomName" required>
              <el-input v-model="form.bomName" :placeholder="$t('请输入{label}', { label: $t('名称') })" maxlength="100" clearable />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item :label="$t('产品ID')" prop="productId" required>
              <el-input-number v-model="form.productId" :min="1" :step="1" controls-position="right" style="width:100%" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item :label="$t('产出数量')" prop="productQuantity">
              <el-input-number v-model="form.productQuantity" :min="0" :precision="2" controls-position="right" style="width:100%" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item :label="$t('版本')" prop="version">
              <el-input v-model="form.version" :placeholder="$t('如 V1.0')" maxlength="20" clearable />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item :label="$t('状态')" prop="status">
              <el-select v-model="form.status" style="width:100%">
                <el-option :label="$t('草稿')" value="DRAFT" />
                <el-option :label="$t('已验证')" value="VALIDATED" />
                <el-option :label="$t('已发布')" value="PUBLISHED" />
                <el-option :label="$t('已发布(旧)')" value="RELEASED" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item :label="$t('描述')" prop="description">
          <el-input v-model="form.description" type="textarea" :rows="3" maxlength="500" show-word-limit :placeholder="$t('可选，填写 BOM 说明')" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="dialogVisible = false">{{ $t('取消') }}</el-button>
        <el-button type="primary" :loading="saving" @click="handleSubmit">{{ $t('保存') }}</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="itemVisible" :title="$t('BOM物料清单 - {code}', { code: currentBom?.bomCode || '' })" width="700px" top="8vh">
      <div v-if="canManage" class="item-toolbar">
        <el-button type="primary" size="small" @click="handleAddItem"><el-icon><Plus /></el-icon>{{ $t('添加物料') }}</el-button>
      </div>
      <el-table :data="items" border stripe size="small" style="width:100%">
        <el-table-column type="index" label="#" width="40" align="center" />
        <el-table-column :label="$t('物料')" min-width="200">
          <template #default="{ row }">
            <span class="cell-code">{{ row.materialCode || row.materialId }}</span>
            <span v-if="row.materialName" class="mat-name">{{ row.materialName }}</span>
          </template>
        </el-table-column>
        <el-table-column :label="$t('数量')" width="100" align="right">
          <template #default="{ row }">{{ row.quantity ?? '-' }}</template>
        </el-table-column>
        <el-table-column :label="$t('单位')" width="70" align="center">
          <template #default="{ row }">{{ row.unit || '-' }}</template>
        </el-table-column>
        <el-table-column :label="$t('损耗率(%)')" width="100" align="right">
          <template #default="{ row }">{{ row.scrapRate != null ? Number(row.scrapRate).toFixed(1) + '%' : '-' }}</template>
        </el-table-column>
        <el-table-column prop="sequence" :label="$t('工序序号')" width="80" align="center" />
        <el-table-column prop="remark" :label="$t('备注')" min-width="120" />
        <el-table-column v-if="canManage" :label="$t('操作')" width="140" fixed="right" align="center">
          <template #default="{ row, $index }">
            <el-button text type="primary" size="small" @click="handleEditItem(row, $index)">{{ $t('编辑') }}</el-button>
            <el-button text type="danger" size="small" @click="handleDeleteItem(row, $index)">{{ $t('删除') }}</el-button>
          </template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button @click="itemVisible = false">{{ $t('关闭') }}</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="itemFormVisible" :title="editingItemIndex >= 0 ? $t('编辑物料行项') : $t('添加物料行项')" width="500px" top="12vh" :close-on-click-modal="false" @closed="itemFormRef?.clearValidate?.()">
      <el-form ref="itemFormRef" :model="itemForm" :rules="itemRules" label-width="90px" @submit.prevent>
        <el-form-item :label="$t('物料')" prop="materialId" required>
          <el-select v-model="itemForm.materialId" filterable :placeholder="$t('搜索选择物料')" style="width:100%" @change="onMaterialChange">
            <el-option v-for="m in materials" :key="m.id" :label="`${m.materialCode} - ${m.materialName}`" :value="m.id" />
          </el-select>
        </el-form-item>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item :label="$t('数量')" prop="quantity" required>
              <el-input-number v-model="itemForm.quantity" :min="0.01" :precision="2" controls-position="right" style="width:100%" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item :label="$t('单位')" prop="unit">
              <el-input v-model="itemForm.unit" :placeholder="$t('个/kg/m')" maxlength="20" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item :label="$t('损耗率(%)')" prop="scrapRate">
              <el-input-number v-model="itemForm.scrapRate" :min="0" :max="100" :step="0.1" :precision="2" controls-position="right" style="width:100%" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item :label="$t('工序序号')" prop="sequence">
              <el-input-number v-model="itemForm.sequence" :min="0" :step="1" controls-position="right" style="width:100%" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item :label="$t('备注')" prop="remark">
          <el-input v-model="itemForm.remark" type="textarea" :rows="2" maxlength="200" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="itemSaving" @click="itemFormVisible = false">{{ $t('取消') }}</el-button>
        <el-button type="primary" :loading="itemSaving" @click="handleItemSubmit">{{ $t('保存') }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, List } from '@element-plus/icons-vue'
import { getBomList, createBom, updateBom, deleteBom, validateBom, getBomItems, createBomItem, updateBomItem, deleteBomItem } from '@/api/services'
import request from '@/api'
import { useUserStore } from '@/stores/user'

const { t } = useI18n()
const userStore = useUserStore()
const canManage = computed(() => ['ADMIN', 'MANAGER'].includes(String(userStore.userInfo?.role || '')))
const idKey = (value: unknown) => (value === null || value === undefined ? '' : String(value))

const loading = ref(false)
const saving = ref(false)
const tableData = ref<any[]>([])
const dialogVisible = ref(false)
const searchForm = reactive({ keyword: '', status: '' })
const pagination = reactive({ page: 1, size: 20, total: 0 })
const form = reactive<any>({})

const itemVisible = ref(false)
const itemFormVisible = ref(false)
const itemSaving = ref(false)
const items = ref<any[]>([])
const materials = ref<any[]>([])
const currentBom = ref<any>(null)
const itemForm = reactive<any>({})
const editingItemIndex = ref(-1)

const bomFormRef = ref()
const itemFormRef = ref()
const itemRules = computed(() => ({
  materialId: [{ required: true, message: t('请选择{label}', { label: t('物料') }), trigger: 'change' }],
  quantity: [{
    validator: (_r: any, value: any, cb: any) => {
      if (value === null || value === undefined || Number(value) <= 0) cb(new Error(t('数量必须大于 0')))
      else cb()
    },
    trigger: 'change'
  }],
  scrapRate: [{
    validator: (_r: any, value: any, cb: any) => {
      const n = Number(value ?? 0)
      if (Number.isNaN(n) || n < 0 || n > 100) cb(new Error(t('损耗率必须在0到100之间')))
      else cb()
    },
    trigger: 'change'
  }]
}))
const resetBomForm = () => {
  bomFormRef.value?.clearValidate?.()
  saving.value = false
}
const handleSearch = () => {
  pagination.page = 1
  loadData()
}
const handleReset = () => {
  searchForm.keyword = ''
  searchForm.status = ''
  pagination.page = 1
  loadData()
}
const handleSizeChange = () => {
  pagination.page = 1
}
const bomRules = computed(() => ({
  bomCode: [
    { required: true, message: t('请输入{label}', { label: t('BOM编号') }), trigger: 'blur' },
    { pattern: /^[A-Za-z0-9-_]+$/, message: t('编号只能包含字母、数字、横线和下划线'), trigger: 'blur' },
    { min: 3, max: 50, message: t('编号长度 3-50 字符'), trigger: 'blur' }
  ],
  bomName: [
    { required: true, message: t('请输入{label}', { label: t('BOM名称') }), trigger: 'blur' },
    { min: 2, max: 100, message: t('名称长度 2-100 字符'), trigger: 'blur' }
  ],
  productId: [
    { required: true, message: t('请选择{label}', { label: t('产品') }), trigger: 'change' },
    { type: 'number', message: t('产品ID必须为数字'), trigger: 'change' }
  ]
}))

const materialMap = computed(() => new Map(materials.value.map(m => [idKey(m.id), m])))
const pagedTableData = computed(() => {
  const start = (pagination.page - 1) * pagination.size
  return tableData.value.slice(start, start + pagination.size)
})

function enrichItems(list: any[]) {
  return (list || []).map(it => {
    const m = materialMap.value.get(idKey(it.materialId))
    return m ? { ...it, materialCode: m.materialCode, materialName: m.materialName, unit: it.unit || m.unit } : it
  })
}

async function loadMaterials() {
  try {
    const res = await request({ url: '/dashboard/material/list', method: 'get', params: { page: 1, size: 100 } })
    const d = res?.data || res || []
    materials.value = Array.isArray(d) ? d : d.records || []
  } catch {
    materials.value = []
  }
}

function statusTag(v: string) {
  const m: Record<string, string> = { DRAFT: 'info', VALIDATED: 'success', PUBLISHED: 'primary', RELEASED: 'primary' }
  return m[v] || 'info'
}
function statusLabel(v: string) {
  const m: Record<string, string> = { DRAFT: t('草稿'), VALIDATED: t('已验证'), PUBLISHED: t('已发布'), RELEASED: t('已发布') }
  return m[v] || v || t('未知')
}

async function loadData() {
  loading.value = true
  try {
    const res = await getBomList({ ...searchForm })
    const d = res?.data || res || []
    const list = Array.isArray(d) ? d : d.records || []
    tableData.value = list
    pagination.total = Array.isArray(d) ? list.length : (d.total || list.length)
    const maxPage = Math.max(1, Math.ceil(pagination.total / pagination.size))
    if (pagination.page > maxPage) pagination.page = maxPage
  } catch {
    ElMessage.error(t('加载BOM列表失败'))
  } finally {
    loading.value = false
  }
}

function handleCreate() {
  Object.assign(form, { id: undefined, bomCode: '', bomName: '', productId: null, productQuantity: 1, status: 'DRAFT', description: '', version: 'V1.0' })
  dialogVisible.value = true
  bomFormRef.value?.clearValidate?.()
}

function handleEdit(row: any) {
  Object.assign(form, {
    id: row.id,
    bomCode: row.bomCode || '',
    bomName: row.bomName || '',
    productId: row.productId ?? null,
    productQuantity: row.productQuantity ?? 1,
    status: row.status || 'DRAFT',
    description: row.description || '',
    version: row.version || 'V1.0',
  })
  dialogVisible.value = true
  bomFormRef.value?.clearValidate?.()
}

async function handleSubmit() {
  if (saving.value) return
  if (!bomFormRef.value) return
  try {
    await bomFormRef.value.validate()
  } catch {
    return // 验证失败，不关闭弹窗
  }
  if (!form.bomCode || !form.bomName) {
    ElMessage.warning(t('请填写BOM编号和名称'))
    return
  }
  saving.value = true
  try {
    const payload = {
      ...(form.id ? { id: form.id } : {}),
      bomCode: form.bomCode?.trim(),
      bomName: form.bomName?.trim(),
      productId: form.productId,
      productQuantity: Number(form.productQuantity || 1),
      version: form.version?.trim() || 'V1.0',
      status: form.status || 'DRAFT',
      description: form.description?.trim() || '',
    }
    if (form.id) {
      await updateBom(payload)
      ElMessage.success(t('更新成功'))
    } else {
      await createBom(payload)
      ElMessage.success(t('创建成功'))
    }
    dialogVisible.value = false
    loadData()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('保存失败'))
  } finally {
    saving.value = false
  }
}

async function handleValidate(row: any) {
  try {
    await validateBom(row.id)
    ElMessage.success(t('BOM验证成功'))
    loadData()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('验证失败'))
  }
}

function handleDelete(row: any) {
  ElMessageBox.confirm(t('确认删除BOM「{name}」？', { name: row.bomName }), t('删除确认'), { type: 'warning', confirmButtonText: t('删除'), cancelButtonText: t('取消') })
    .then(async () => {
      try {
        await deleteBom(row.id)
        ElMessage.success(t('已删除'))
        loadData()
      } catch (e: any) {
        ElMessage.error(e?.response?.data?.message || e?.message || t('删除失败'))
      }
    }).catch(() => {})
}

async function handleItems(row: any) {
  currentBom.value = row
  items.value = []
  itemVisible.value = true
  await loadMaterials()
  try {
    const res = await getBomItems(row.id)
    items.value = enrichItems(res?.data)
  } catch {
    ElMessage.error(t('获取物料清单失败'))
  }
}

function onMaterialChange(id: number | string) {
  const m = materials.value.find(x => idKey(x.id) === idKey(id))
  if (m) itemForm.unit = m.unit || ''
}

function handleAddItem() {
  Object.assign(itemForm, { id: undefined, materialId: undefined, quantity: 1, unit: '', scrapRate: 0, sequence: 0, remark: '' })
  editingItemIndex.value = -1
  itemFormVisible.value = true
  itemFormRef.value?.clearValidate?.()
}

function handleEditItem(row: any, index: number) {
  const material = materials.value.find(m => idKey(m.id) === idKey(row.materialId))
  Object.assign(itemForm, {
    id: row.id,
    materialId: material ? material.id : undefined,
    quantity: Number(row.quantity ?? 1),
    unit: row.unit || material?.unit || '',
    scrapRate: Number(row.scrapRate ?? 0),
    sequence: Number(row.sequence ?? 0),
    remark: row.remark || '',
  })
  editingItemIndex.value = index
  itemFormVisible.value = true
  itemFormRef.value?.clearValidate?.()
}

async function handleItemSubmit() {
  if (!currentBom.value?.id || itemSaving.value) return
  const valid = await itemFormRef.value?.validate().catch(() => false)
  if (valid === false) return
  itemSaving.value = true
  try {
    if (editingItemIndex.value >= 0) {
      await updateBomItem(currentBom.value.id, itemForm)
      ElMessage.success(t('更新成功'))
    } else {
      await createBomItem(currentBom.value.id, itemForm)
      ElMessage.success(t('添加成功'))
    }
    itemFormVisible.value = false
    const res = await getBomItems(currentBom.value.id)
    items.value = enrichItems(res?.data)
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('操作失败'))
  } finally {
    itemSaving.value = false
  }
}

async function handleDeleteItem(row: any, index: number) {
  if (!currentBom.value?.id || !row.id) return
  try {
    await deleteBomItem(currentBom.value.id, row.id)
    ElMessage.success(t('已删除'))
    items.value.splice(index, 1)
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('删除失败'))
  }
}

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

.mat-name { margin-left: 6px; color: var(--text-primary); font-size: 12px; }

.table-wrapper {
  background: var(--bg-card);
  border: 1px solid var(--border-color);
  border-radius: 16px;
  overflow: hidden;
  box-shadow: var(--shadow-sm);
}
.table-wrapper :deep(.bom-table) { background: transparent; }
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
.product-chip {
  display: inline-block;
  padding: 3px 10px;
  border-radius: 999px;
  background: var(--bg-hover);
  border: 1px solid var(--border-light);
  color: var(--text-secondary);
  font-size: 12px;
  white-space: nowrap;
}
.version-chip {
  font-family: 'SF Mono', Consolas, monospace;
  font-size: 12px;
  color: var(--text-secondary);
  background: var(--bg-hover);
  border: 1px solid var(--border-light);
  padding: 2px 8px;
  border-radius: 7px;
  white-space: nowrap;
}
.num-text { font-family: 'SF Mono', Consolas, monospace; font-weight: 600; color: var(--text-primary); }
.action-group { display: inline-flex; align-items: center; justify-content: center; gap: 2px; white-space: nowrap; }
.action-group :deep(.el-button) { margin: 0 !important; padding: 4px 7px !important; }

.pagination-bar {
  display: flex;
  justify-content: flex-end;
  padding: 12px 16px;
  border-top: 1px solid var(--border-light);
  background: var(--bg-card);
}

.item-toolbar { margin-bottom: 12px; }
</style>
