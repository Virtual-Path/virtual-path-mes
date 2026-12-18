<template>
  <div class="page-wrapper">
    <div class="page-header">
      <div class="header-left">
        <div class="page-title">
          <el-icon><Lock /></el-icon>
          <h1>{{ $t('权限管理') }}</h1>
        </div>
        <p class="page-desc">{{ $t('系统权限与资源管理') }}</p>
      </div>
      <div class="header-actions">
        <el-button type="primary" class="create-btn" @click="handleCreate">
          <el-icon><Plus /></el-icon>
          {{ $t('新增权限') }}
        </el-button>
      </div>
    </div>

    <div class="table-panel">
      <div v-if="loading && !permissions.length" class="skeleton-wrap">
        <div v-for="i in 6" :key="i" class="skeleton-row">
          <el-skeleton animated>
            <template #template>
              <el-skeleton-item variant="rect" style="height: 44px; border-radius: 6px" />
            </template>
          </el-skeleton>
        </div>
      </div>
      <el-table v-else v-loading="loading" :data="permissions" row-key="id" :tree-props="{ children: 'children' }" default-expand-all style="width: 100%" :empty-text="$t('暂无权限数据')">
        <el-table-column prop="permissionName" :label="$t('权限名称')" min-width="180">
          <template #default="{ row }">
            <div class="perm-name">
              <el-icon class="perm-icon"><component :is="permIcon(row.permissionType)" /></el-icon>
              <span>{{ row.permissionName }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="permissionCode" :label="$t('权限编码')" min-width="160">
          <template #default="{ row }">
            <span class="cell-code">{{ row.permissionCode }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="permissionType" :label="$t('类型')" width="100" align="center">
          <template #default="{ row }">
            <span :class="['status-tag', `status-tag--${(row.permissionType || 'API').toLowerCase()}`]">
              {{ typeLabel(row.permissionType) }}
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="path" :label="$t('路径')" min-width="160">
          <template #default="{ row }">
            <span class="path-cell">{{ row.path || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="sort" :label="$t('排序')" width="70" align="center" />
        <el-table-column prop="status" :label="$t('状态')" width="100" align="center">
          <template #default="{ row }">
            <span :class="['status-tag', row.status === 1 ? 'status-tag--enabled' : 'status-tag--disabled']">
              {{ row.status === 1 ? $t('启用') : $t('禁用') }}
            </span>
          </template>
        </el-table-column>
        <el-table-column :label="$t('操作')" width="150" fixed="right">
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
    </div>

    <!-- 权限编辑弹窗 -->
    <el-dialog v-model="dialogVisible" :title="$t(dialogTitle)" width="520px" :close-on-click-modal="false" @closed="resetForm">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="88px" @submit.prevent>
        <el-form-item :label="$t('权限名称')" prop="permissionName">
          <el-input v-model="form.permissionName" :placeholder="$t('请输入权限名称')" maxlength="50" clearable @keyup.enter="handleSubmit" />
        </el-form-item>
        <el-form-item :label="$t('权限编码')" prop="permissionCode">
          <el-input v-model="form.permissionCode" :placeholder="$t('如: workorder:view')" maxlength="80" :disabled="!!form.id" clearable @keyup.enter="handleSubmit" />
        </el-form-item>
        <el-form-item :label="$t('权限类型')" prop="permissionType">
          <el-select v-model="form.permissionType" style="width: 100%">
            <el-option :label="$t('菜单')" value="MENU" />
            <el-option :label="$t('按钮')" value="BUTTON" />
            <el-option label="API" value="API" />
          </el-select>
        </el-form-item>
        <el-form-item :label="$t('父级权限')" prop="parentId">
          <el-select v-model="form.parentId" :placeholder="$t('顶级权限')" clearable filterable style="width: 100%">
            <el-option v-for="p in topPermissions" :key="p.id" :label="p.permissionName" :value="p.id" />
          </el-select>
        </el-form-item>
        <el-form-item :label="$t('路径')" prop="path">
          <el-input v-model="form.path" :placeholder="$t('请输入路径')" maxlength="100" clearable />
        </el-form-item>
        <el-form-item :label="$t('排序')" prop="sort">
          <el-input-number v-model="form.sort" :min="0" controls-position="right" style="width: 160px" />
        </el-form-item>
        <el-form-item :label="$t('状态')">
          <el-switch v-model="form.status" :active-value="1" :inactive-value="0" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="submitting" @click="dialogVisible = false">{{ $t('取消') }}</el-button>
        <el-button type="primary" :loading="submitting" @click="handleSubmit">{{ $t('确定') }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Lock, Menu, Grid, Connection, Edit, Delete } from '@element-plus/icons-vue'
import { getPermissionList, createPermission, updatePermission, deletePermission } from '@/api/system'

const { t } = useI18n()

interface Permission {
  id: number
  permissionName: string
  permissionCode: string
  permissionType: string
  parentId: number
  path: string
  sort: number
  status: number
  children?: Permission[]
}

const permissions = ref<Permission[]>([])
const loading = ref(false)
const dialogVisible = ref(false)
const dialogTitle = ref('新增权限')
const formRef = ref()
const submitting = ref(false)
const form = ref<Partial<Permission>>({})
const rules = computed(() => ({
  permissionName: [{ required: true, message: t('请输入权限名称'), trigger: 'blur' }],
  permissionCode: [{ required: true, message: t('请输入权限编码'), trigger: 'blur' }],
  permissionType: [{ required: true, message: t('请选择权限类型'), trigger: 'change' }]
}))
const resetForm = () => {
  formRef.value?.clearValidate?.()
  submitting.value = false
}

const topPermissions = computed(() => permissions.value.filter(p => !p.parentId || p.parentId === 0))

const typeLabel = (type: string) => {
  const map: Record<string, string> = { MENU: t('菜单'), BUTTON: t('按钮'), API: 'API' }
  return map[type] || type
}

const permIcon = (type: string) => {
  if (type === 'MENU') return Menu
  if (type === 'BUTTON') return Grid
  return Connection
}

const loadData = async () => {
  loading.value = true
  try {
    const res = await getPermissionList()
    permissions.value = res.data?.data || res?.data || []
  } catch (e) {
    console.error(e)
  } finally {
    loading.value = false
  }
}

const handleCreate = () => {
  form.value = { parentId: 0, sort: 0, status: 1, permissionType: 'MENU' }
  dialogTitle.value = '新增权限'
  dialogVisible.value = true
  formRef.value?.clearValidate?.()
}

const handleEdit = (row: Permission) => {
  form.value = {
    id: row.id,
    permissionName: row.permissionName || '',
    permissionCode: row.permissionCode || '',
    permissionType: row.permissionType || 'MENU',
    parentId: row.parentId ?? 0,
    path: row.path || '',
    sort: row.sort ?? 0,
    status: row.status ?? 1,
  }
  dialogTitle.value = '编辑权限'
  dialogVisible.value = true
  formRef.value?.clearValidate?.()
}

const handleSubmit = async () => {
  if (submitting.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (valid === false) return
  submitting.value = true
  try {
    const payload = {
      ...form.value,
      permissionName: form.value.permissionName?.trim(),
      permissionCode: form.value.permissionCode?.trim(),
    }
    if (form.value.id) {
      await updatePermission(payload)
      ElMessage.success(t('更新成功'))
    } else {
      await createPermission(payload)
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

const handleDelete = async (row: Permission) => {
  try {
    await ElMessageBox.confirm(t('确定删除权限 "{name}" 吗?', { name: row.permissionName }), t('提示'), { type: 'warning' })
    await deletePermission(row.id)
    ElMessage.success(t('删除成功'))
    loadData()
  } catch (e: any) {
    if (e !== 'cancel') {
      ElMessage.error(e.response?.data?.message || t('删除失败'))
    }
  }
}

onMounted(() => {
  loadData()
})
</script>

<style scoped>
.page-wrapper {
  background: var(--bg-app);
  min-height: 100%;
}

.create-btn { height: 36px; padding: 0 16px; border-radius: var(--radius-md); }

.table-panel {
  background: var(--bg-card);
  border: 1px solid var(--border-light);
  border-radius: var(--radius-lg);
  overflow: hidden;
}

.table-panel :deep(.el-table th) { font-weight: 600; color: var(--text-secondary); font-size: 13px; }

.skeleton-wrap { display: flex; flex-direction: column; gap: 8px; padding: 16px; }

.perm-name { display: flex; align-items: center; gap: 8px; color: var(--text-primary); }
.perm-icon { color: var(--accent); flex-shrink: 0; }

.cell-code { font-family: SF Mono, Consolas, monospace; color: var(--accent); font-weight: 500; }
.path-cell { font-family: SF Mono, Consolas, monospace; font-size: 12px; color: var(--text-secondary); }

.status-tag--menu { background: var(--accent-light); color: var(--accent); }
.status-tag--button { background: var(--success-light); color: var(--success); }
.status-tag--api { background: var(--warning-light); color: var(--warning); }
.status-tag--enabled { background: var(--success-light); color: var(--success); }
.status-tag--disabled { background: var(--danger-light); color: var(--danger); }

.action-buttons { display: flex; gap: 4px; }

html.light .table-panel { box-shadow: var(--shadow-sm); }
</style>
