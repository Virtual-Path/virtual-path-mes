<template>
  <div class="page-wrapper">
    <div class="page-header">
      <div class="header-left">
        <div class="page-title">
          <el-icon><Menu /></el-icon>
          <h1>{{ $t('菜单管理') }}</h1>
        </div>
        <p class="page-desc">{{ $t('系统菜单与权限配置') }}</p>
      </div>
      <div class="header-actions">
        <el-button type="primary" class="create-btn" @click="handleCreate">
          <el-icon><Plus /></el-icon>
          {{ $t('新增菜单') }}
        </el-button>
      </div>
    </div>

    <div class="table-panel">
      <div v-if="loading && !menus.length" class="skeleton-wrap">
        <div v-for="i in 6" :key="i" class="skeleton-row">
          <el-skeleton animated>
            <template #template>
              <el-skeleton-item variant="rect" style="height: 44px; border-radius: 6px" />
            </template>
          </el-skeleton>
        </div>
      </div>
      <el-table v-else v-loading="loading" :data="menus" row-key="id" :tree-props="{ children: 'children' }" default-expand-all style="width: 100%" :empty-text="$t('暂无菜单数据')">
        <el-table-column prop="menuName" :label="$t('菜单名称')" min-width="180">
          <template #default="{ row }">
            <div class="menu-name">
              <el-icon v-if="row.icon" class="menu-icon"><component :is="row.icon" /></el-icon>
              <span>{{ row.menuName }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="menuCode" :label="$t('菜单编码')" min-width="140">
          <template #default="{ row }">
            <span class="cell-code">{{ row.menuCode }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="path" :label="$t('路由路径')" min-width="140">
          <template #default="{ row }">
            <span class="path-cell">{{ row.path || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="component" :label="$t('组件')" min-width="160">
          <template #default="{ row }">
            <span class="path-cell">{{ row.component || '-' }}</span>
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

    <!-- 菜单编辑弹窗 -->
    <el-dialog v-model="dialogVisible" :title="$t(dialogTitle)" width="520px" :close-on-click-modal="false" @closed="resetForm">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="88px" @submit.prevent>
        <el-form-item :label="$t('菜单名称')" prop="menuName">
          <el-input v-model="form.menuName" :placeholder="$t('请输入菜单名称')" maxlength="50" clearable @keyup.enter="handleSubmit" />
        </el-form-item>
        <el-form-item :label="$t('菜单编码')" prop="menuCode">
          <el-input v-model="form.menuCode" :placeholder="$t('如: workorder')" maxlength="50" :disabled="!!form.id" clearable @keyup.enter="handleSubmit" />
        </el-form-item>
        <el-form-item :label="$t('路由路径')" prop="path">
          <el-input v-model="form.path" :placeholder="$t('如: /workorder')" maxlength="100" clearable />
        </el-form-item>
        <el-form-item :label="$t('组件')" prop="component">
          <el-input v-model="form.component" :placeholder="$t('如: views/workorder/WorkOrderView')" maxlength="120" clearable />
        </el-form-item>
        <el-form-item :label="$t('图标')" prop="icon">
          <el-input v-model="form.icon" :placeholder="$t('如: Monitor / Connection')" maxlength="50" clearable />
        </el-form-item>
        <el-form-item :label="$t('父级菜单')" prop="parentId">
          <el-select v-model="form.parentId" :placeholder="$t('顶级菜单')" clearable filterable style="width: 100%">
            <el-option v-for="m in topMenus" :key="m.id" :label="m.menuName" :value="m.id" />
          </el-select>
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
import { Plus, Menu, Edit, Delete } from '@element-plus/icons-vue'
import { getMenuList, createMenu, updateMenu, deleteMenu } from '@/api/system'

const { t } = useI18n()

interface MenuItem {
  id: number
  menuName: string
  menuCode: string
  path: string
  component: string
  parentId: number
  icon: string
  sort: number
  status: number
  children?: MenuItem[]
}

const menus = ref<MenuItem[]>([])
const loading = ref(false)
const dialogVisible = ref(false)
const dialogTitle = ref('新增菜单')
const formRef = ref()
const submitting = ref(false)
const form = ref<Partial<MenuItem>>({})
const rules = computed(() => ({
  menuName: [{ required: true, message: t('请输入菜单名称'), trigger: 'blur' }],
  menuCode: [{ required: true, message: t('请输入菜单编码'), trigger: 'blur' }]
}))
const resetForm = () => {
  formRef.value?.clearValidate?.()
  submitting.value = false
}

const topMenus = computed(() => menus.value.filter(m => !m.parentId || m.parentId === 0))

const loadData = async () => {
  loading.value = true
  try {
    const res = await getMenuList()
    const list = res.data?.data
    if (list) {
      menus.value = list
    } else {
      menus.value = res.data || res || []
    }
  } catch (e) {
    console.error('Load menu error:', e)
  } finally {
    loading.value = false
  }
}

const handleCreate = () => {
  form.value = { parentId: 0, sort: 0, status: 1 }
  dialogTitle.value = '新增菜单'
  dialogVisible.value = true
  formRef.value?.clearValidate?.()
}

const handleEdit = (row: MenuItem) => {
  form.value = {
    id: row.id,
    menuName: row.menuName || '',
    menuCode: row.menuCode || '',
    path: row.path || '',
    component: row.component || '',
    icon: row.icon || '',
    parentId: row.parentId ?? 0,
    sort: row.sort ?? 0,
    status: row.status ?? 1,
  }
  dialogTitle.value = '编辑菜单'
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
      menuName: form.value.menuName?.trim(),
      menuCode: form.value.menuCode?.trim(),
    }
    if (form.value.id) {
      await updateMenu(payload)
      ElMessage.success(t('更新成功'))
    } else {
      await createMenu(payload)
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

const handleDelete = async (row: MenuItem) => {
  try {
    await ElMessageBox.confirm(t('确定删除菜单 "{name}" 吗?', { name: row.menuName }), t('提示'), { type: 'warning' })
    await deleteMenu(row.id)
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

.menu-name { display: flex; align-items: center; gap: 8px; color: var(--text-primary); }
.menu-icon { color: var(--accent); flex-shrink: 0; }

.cell-code { font-family: SF Mono, Consolas, monospace; color: var(--accent); font-weight: 500; }
.path-cell { font-family: SF Mono, Consolas, monospace; font-size: 12px; color: var(--text-secondary); }

.status-tag--enabled { background: var(--success-light); color: var(--success); }
.status-tag--disabled { background: var(--danger-light); color: var(--danger); }

.action-buttons { display: flex; gap: 4px; }

html.light .table-panel { box-shadow: var(--shadow-sm); }
</style>
