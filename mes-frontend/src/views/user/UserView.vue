<template>
  <div class="page-wrapper">
    <div class="page-header">
      <div class="header-left">
        <div class="page-title">
          <el-icon><User /></el-icon>
          <h1>{{ $t('用户管理') }}</h1>
        </div>
        <p class="page-desc">{{ $t('系统用户与权限分配') }}</p>
      </div>
      <el-button type="primary" class="create-btn" @click="handleCreate">
        <el-icon><Plus /></el-icon>
        {{ $t('新增用户') }}
      </el-button>
    </div>

    <div class="filter-bar">
      <el-input v-model="keyword" :placeholder="$t('搜索用户名、昵称或部门...')" clearable class="search-input">
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
      <el-select v-model="statusFilter" :placeholder="$t('全部状态')" clearable class="status-select">
        <el-option :label="$t('正常')" :value="1" />
        <el-option :label="$t('禁用')" :value="0" />
      </el-select>
      <el-button @click="handleReset">{{ $t('重置') }}</el-button>
      <span class="filter-count">{{ $t('共 {n} 位用户', { n: filteredUsers.length }) }}</span>
    </div>

    <div class="user-list">
      <div v-for="user in filteredUsers" :key="user.id" class="user-card">
        <div class="user-header">
          <div class="user-avatar" :class="getAvatarClass(user.username)">
            {{ user.username?.charAt(0)?.toUpperCase() || 'U' }}
          </div>
          <div class="user-info">
            <span class="user-name">{{ user.nickname || user.username }}</span>
            <span class="user-username">@{{ user.username }}</span>
          </div>
          <el-tag :type="user.status === 1 ? 'success' : 'danger'" size="small">
            {{ user.status === 1 ? $t('正常') : $t('禁用') }}
          </el-tag>
        </div>
        <div class="user-details">
          <div class="detail-item">
            <span class="label">{{ $t('部门') }}</span>
            <span class="value">{{ user.department || '-' }}</span>
          </div>
          <div class="detail-item">
            <span class="label">{{ $t('职位') }}</span>
            <span class="value">{{ user.position || '-' }}</span>
          </div>
          <div class="detail-item">
            <span class="label">{{ $t('角色') }}</span>
            <span class="value">{{ roleLabel(user) }}</span>
          </div>
        </div>
        <div class="user-footer">
          <span class="user-email">{{ user.email || $t('暂无邮箱') }}</span>
          <div class="user-actions">
            <el-button type="primary" size="small" link @click="handleEdit(user)">{{ $t('编辑') }}</el-button>
            <el-button type="primary" size="small" link @click="handleRole(user)">{{ $t('角色') }}</el-button>
            <el-button type="primary" size="small" link @click="openPermissionPolicy(user)">{{ $t('权限策略') }}</el-button>
            <el-button v-if="user.username !== 'admin'" type="danger" size="small" link @click="handleDelete(user)">{{ $t('删除') }}</el-button>
          </div>
        </div>
      </div>
      <div v-if="!filteredUsers.length" class="empty-state">
        <el-icon :size="42"><User /></el-icon>
        <span>{{ $t('没有找到匹配的用户') }}</span>
      </div>
    </div>

    <el-dialog v-model="dialogVisible" :title="$t(dialogTitle)" width="500px" :close-on-click-modal="false" @closed="resetUserForm">
      <el-form ref="userFormRef" :model="form" :rules="userRules" label-width="84px" @submit.prevent>
        <el-form-item :label="$t('用户名')" prop="username">
          <el-input v-model="form.username" :placeholder="$t('请输入用户名')" maxlength="50" :disabled="!!form.id" clearable @keyup.enter="handleSubmit" />
        </el-form-item>
        <el-form-item :label="$t('密码')" prop="password">
          <el-input
            v-model="form.password"
            type="password"
            show-password
            :placeholder="form.id ? $t('留空则不修改密码') : $t('请输入密码')"
            maxlength="32"
            autocomplete="new-password"
            clearable
          />
        </el-form-item>
        <el-form-item :label="$t('角色')" prop="role">
          <el-select v-model="form.role" :placeholder="$t('请选择角色')" style="width: 100%">
            <el-option v-for="role in roles" :key="role.id" :label="role.roleName" :value="role.roleCode" />
          </el-select>
        </el-form-item>
        <el-form-item :label="$t('昵称')" prop="nickname">
          <el-input v-model="form.nickname" :placeholder="$t('请输入昵称')" maxlength="50" clearable @keyup.enter="handleSubmit" />
        </el-form-item>
        <el-form-item :label="$t('邮箱')" prop="email">
          <el-input v-model="form.email" :placeholder="$t('请输入邮箱')" maxlength="100" clearable @keyup.enter="handleSubmit" />
        </el-form-item>
        <el-form-item :label="$t('部门')" prop="department">
          <el-input v-model="form.department" :placeholder="$t('请输入部门')" maxlength="50" clearable />
        </el-form-item>
        <el-form-item :label="$t('职位')" prop="position">
          <el-input v-model="form.position" :placeholder="$t('请输入职位')" maxlength="50" clearable />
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

    <el-dialog v-model="roleVisible" :title="$t('分配角色')" width="420px" :close-on-click-modal="false">
      <el-form ref="roleFormRef" :model="roleForm" :rules="roleRules" label-width="64px" @submit.prevent>
        <el-form-item :label="$t('用户')">
          <span class="role-user-name">{{ currentUserName || '-' }}</span>
        </el-form-item>
        <el-form-item :label="$t('角色')" prop="roleId">
          <el-select v-model="roleForm.roleId" filterable :placeholder="$t('请选择角色')" style="width: 100%">
            <el-option v-for="role in roles" :key="role.id" :label="role.roleName" :value="role.id" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="roleSubmitting" @click="roleVisible = false">{{ $t('取消') }}</el-button>
        <el-button type="primary" :loading="roleSubmitting" @click="handleRoleSubmit">{{ $t('确定') }}</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="policyVisible" :title="$t('权限策略 - {name}', { name: policyUser?.username || '' })" width="760px" top="6vh">
      <el-alert :title="$t('在角色权限基础上按用户追加 ALLOW 或 DENY 覆盖；DENY 优先级高于角色权限')" type="info" :closable="false" show-icon style="margin-bottom: 12px" />
      <el-input v-model="policyKeyword" :placeholder="$t('搜索权限名称或编码')" clearable style="margin-bottom: 10px" />
      <el-table :data="filteredPolicyRows" border stripe size="small" max-height="420" style="width: 100%">
        <el-table-column prop="permissionName" :label="$t('权限名称')" min-width="150" />
        <el-table-column prop="permissionCode" :label="$t('权限编码')" min-width="170" />
        <el-table-column :label="$t('覆盖策略')" width="170">
          <template #default="{ row }">
            <el-select v-model="policyOverrides[row.permissionCode]" clearable :placeholder="$t('默认（继承角色）')" size="small" style="width: 100%">
              <el-option :label="$t('允许')" value="ALLOW" />
              <el-option :label="$t('拒绝')" value="DENY" />
            </el-select>
          </template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button :disabled="policySaving" @click="policyVisible = false">{{ $t('取消') }}</el-button>
        <el-button type="primary" :loading="policySaving" @click="savePermissionPolicy">{{ $t('保存') }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Search, User } from '@element-plus/icons-vue'
import { getUserList, createUser, updateUser, deleteUser, assignUserRole, getRoleList, getPermissionList, getUserPermissionPolicy, saveUserPermissionPolicy } from '@/api/system'

const { t } = useI18n()

interface UserItem {
  id?: number
  username: string
  nickname?: string
  email?: string
  department?: string
  position?: string
  role?: string
  roleName?: string
  status?: number
  roleId?: number
}

interface Role {
  id: number
  roleName: string
  roleCode: string
}

const users = ref<UserItem[]>([])
const roles = ref<Role[]>([])
const keyword = ref('')
const statusFilter = ref<number | ''>('')

const dialogVisible = ref(false)
const dialogTitle = ref('新增用户')
const roleVisible = ref(false)
const currentUserId = ref<number | null>(null)
const currentUserName = ref('')
const submitting = ref(false)
const roleSubmitting = ref(false)
const userFormRef = ref()
const roleFormRef = ref()

const form = reactive({
  id: null as number | null,
  username: '',
  password: '',
  role: 'USER',
  nickname: '',
  email: '',
  department: '',
  position: '',
  status: 1
})

const roleForm = reactive({ roleId: null as number | null })

const policyVisible = ref(false)
const policySaving = ref(false)
const policyKeyword = ref('')
const policyUser = ref<UserItem | null>(null)
const policyPermissions = ref<Array<{ permissionName: string; permissionCode: string }>>([])
const policyOverrides = reactive<Record<string, string>>({})
const filteredPolicyRows = computed(() => {
  const kw = policyKeyword.value.trim().toLowerCase()
  return policyPermissions.value.filter(p => !kw
    || String(p.permissionName || '').toLowerCase().includes(kw)
    || String(p.permissionCode || '').toLowerCase().includes(kw))
})
const openPermissionPolicy = async (user: UserItem) => {
  policyUser.value = user
  policyKeyword.value = ''
  Object.keys(policyOverrides).forEach(k => delete policyOverrides[k])
  policyVisible.value = true
  try {
    const permRes: any = await getPermissionList()
    policyPermissions.value = permRes?.data || permRes || []
  } catch {
    policyPermissions.value = []
  }
  try {
    const res: any = await getUserPermissionPolicy(user.id!)
    const list = res?.data || res || []
    if (Array.isArray(list)) {
      list.forEach((item: any) => {
        if (item.permissionCode && (item.effect === 'ALLOW' || item.effect === 'DENY')) {
          policyOverrides[item.permissionCode] = item.effect
        }
      })
    }
  } catch {
    // ignore policy load errors; user can still save
  }
}
const savePermissionPolicy = async () => {
  if (!policyUser.value?.id || policySaving.value) return
  policySaving.value = true
  try {
    const overrides = Object.entries(policyOverrides)
      .filter(([, effect]) => effect === 'ALLOW' || effect === 'DENY')
      .map(([permissionCode, effect]) => ({ permissionCode, effect }))
    await saveUserPermissionPolicy(policyUser.value.id, overrides)
    ElMessage.success(t('权限策略已保存'))
    policyVisible.value = false
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('保存权限策略失败'))
  } finally {
    policySaving.value = false
  }
}

const userRules = computed(() => ({
  username: [
    { required: true, message: t('请输入用户名'), trigger: 'blur' },
    { min: 3, max: 50, message: t('用户名长度必须在3-50位之间'), trigger: 'blur' },
  ],
  password: [{
    validator: (_r: any, value: string, cb: any) => {
      const pwd = String(value || '')
      if (!form.id && !pwd) {
        cb(new Error(t('请输入密码')))
        return
      }
      if (pwd && (pwd.length < 8 || pwd.length > 32)) {
        cb(new Error(t('密码长度必须在8-32位之间')))
        return
      }
      cb()
    },
    trigger: 'blur'
  }],
  role: [{ required: true, message: t('请选择角色'), trigger: 'change' }],
  nickname: [{ required: true, message: t('请输入昵称'), trigger: 'blur' }],
  email: [{
    validator: (_r: any, value: string, cb: any) => {
      if (!value || /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value)) cb()
      else cb(new Error(t('邮箱格式不正确')))
    },
    trigger: 'blur'
  }]
}))
const roleRules = computed(() => ({
  roleId: [{ required: true, message: t('请选择角色'), trigger: 'change' }]
}))

const filteredUsers = computed(() => {
  let arr = users.value
  if (statusFilter.value !== '') arr = arr.filter((u) => u.status === statusFilter.value)
  const kw = keyword.value.trim().toLowerCase()
  if (kw) {
    arr = arr.filter((u) =>
      `${u.username || ''} ${u.nickname || ''} ${u.department || ''} ${u.position || ''} ${u.email || ''}`
        .toLowerCase()
        .includes(kw)
    )
  }
  return arr
})

const handleReset = () => {
  keyword.value = ''
  statusFilter.value = ''
}

const resetUserForm = () => {
  userFormRef.value?.clearValidate?.()
  submitting.value = false
}

const loadUsers = async () => {
  try {
    const res = await getUserList()
    users.value = res.data || res || []
  } catch {
    ElMessage.error(t('获取用户列表失败，请检查后端服务'))
    users.value = []
  }
}

const loadRoles = async () => {
  try {
    const res = await getRoleList()
    roles.value = res.data || res || []
  } catch {
    ElMessage.error(t('获取角色列表失败，请检查后端服务'))
    roles.value = []
  }
}

const getAvatarClass = (username: string) => {
  const colors = ['admin', 'manager', 'user', 'qc', 'engineer']
  const index = username?.charCodeAt(0) % 5 || 0
  return colors[index]
}

const roleLabel = (user: UserItem) => {
  const code = user.role || ''
  const matched = roles.value.find((r) => r.roleCode === code)
  if (matched) return matched.roleName
  return code || t('普通用户')
}

const handleCreate = () => {
  Object.assign(form, { id: null, username: '', password: '', role: 'USER', nickname: '', email: '', department: '', position: '', status: 1 })
  dialogTitle.value = '新增用户'
  dialogVisible.value = true
  userFormRef.value?.clearValidate?.()
}

const handleEdit = (user: UserItem) => {
  Object.assign(form, {
    id: user.id ?? null,
    username: user.username || '',
    password: '',
    role: user.role || 'USER',
    nickname: user.nickname || '',
    email: user.email || '',
    department: user.department || '',
    position: user.position || '',
    status: user.status ?? 1,
  })
  dialogTitle.value = '编辑用户'
  dialogVisible.value = true
  userFormRef.value?.clearValidate?.()
}

const handleSubmit = async () => {
  if (submitting.value) return
  const valid = await userFormRef.value?.validate().catch(() => false)
  if (valid === false) return
  submitting.value = true
  try {
    const payload: Record<string, any> = {
      username: form.username.trim(),
      role: form.role,
      nickname: form.nickname.trim(),
      email: form.email.trim(),
      department: form.department,
      position: form.position,
      status: form.status,
    }
    if (form.password) payload.password = form.password
    if (form.id) {
      await updateUser(form.id, payload)
      ElMessage.success(t('更新成功'))
    } else {
      await createUser(payload)
      ElMessage.success(t('创建成功'))
    }
    dialogVisible.value = false
    loadUsers()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('操作失败'))
  } finally {
    submitting.value = false
  }
}

const handleRole = (user: UserItem) => {
  currentUserId.value = user.id || null
  currentUserName.value = user.nickname || user.username || ''
  const matched = roles.value.find((r) => r.roleCode === user.role)
  roleForm.roleId = user.roleId ?? matched?.id ?? null
  roleVisible.value = true
  roleFormRef.value?.clearValidate?.()
}

const handleRoleSubmit = async () => {
  if (roleSubmitting.value) return
  const valid = await roleFormRef.value?.validate().catch(() => false)
  if (valid === false) return
  const role = roles.value.find((r) => r.id === roleForm.roleId)
  if (!role) {
    ElMessage.error(t('请选择角色'))
    return
  }
  roleSubmitting.value = true
  try {
    await assignUserRole(currentUserId.value!, { role: role.roleCode })
    ElMessage.success(t('角色分配成功'))
    roleVisible.value = false
    loadUsers()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('角色分配失败'))
  } finally {
    roleSubmitting.value = false
  }
}

const handleDelete = (user: UserItem) => {
  ElMessageBox.confirm(t('确定删除用户 "{name}" 吗？', { name: user.nickname || user.username }), t('删除确认'), { type: 'warning' })
    .then(async () => {
      try {
        await deleteUser(user.id!)
        ElMessage.success(t('删除成功'))
        loadUsers()
      } catch (e: any) {
        ElMessage.error(e?.response?.data?.message || e?.message || t('删除失败'))
      }
    }).catch(() => {})
}

onMounted(() => {
  loadUsers()
  loadRoles()
})
</script>

<style scoped>
.page-wrapper {
  background: var(--bg-app);
  min-height: 100%;
}


.create-btn { height: 36px; padding: 0 16px; border-radius: var(--radius-md); }
.filter-count { margin-left: auto; font-size: 12px; color: var(--text-tertiary); white-space: nowrap; }
.search-input { width: 250px; }
.status-select { width: 130px; }
.empty-state {
  grid-column: 1 / -1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 48px 0;
  color: var(--text-tertiary);
  font-size: 13px;
}
.role-user-name { font-size: 13px; font-weight: 600; color: var(--text-primary); }

.user-list {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(320px, 1fr));
  gap: 16px;
}

.user-card {
  background: var(--bg-card);
  border: 1px solid var(--border-light);
  border-radius: 12px;
  padding: 20px;
  transition: all 0.2s ease;
}

.user-card:hover {
  border-color: var(--accent);
  box-shadow: var(--shadow-md);
}

.user-header {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 16px;
}

.user-avatar {
  width: 48px;
  height: 48px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 12px;
  font-size: 20px;
  font-weight: 600;
}

.user-avatar.admin { background: var(--accent-light); color: var(--accent); }
.user-avatar.manager { background: var(--success-light); color: var(--success); }
.user-avatar.user { background: var(--info-light); color: var(--info); }
.user-avatar.qc { background: var(--warning-light); color: var(--warning); }
.user-avatar.engineer { background: var(--danger-light); color: var(--danger); }

.user-info { flex: 1; display: flex; flex-direction: column; }
.user-name { font-size: 16px; font-weight: 600; color: var(--text-primary); }
.user-username { font-size: 12px; color: var(--text-muted); }

.user-details {
  display: flex;
  gap: 16px;
  padding: 12px 0;
  border-top: 1px solid var(--border-light);
  border-bottom: 1px solid var(--border-light);
}

.detail-item { display: flex; flex-direction: column; gap: 2px; }
.detail-item .label { font-size: 11px; color: var(--text-muted); }
.detail-item .value { font-size: 13px; color: var(--text-secondary); }

.user-footer {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-top: 12px;
}

.user-email { font-size: 12px; color: var(--text-muted); }
.user-actions { display: flex; gap: 8px; }

html.light .user-card { box-shadow: 0 2px 8px rgba(0, 0, 0, 0.05); }
</style>
