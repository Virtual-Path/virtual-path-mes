<template>
  <div class="profile-container">
    <div class="page-header">
      <div class="header-left">
        <div class="page-title">
          <el-icon><User /></el-icon>
          <h1>{{ $t('个人中心') }}</h1>
        </div>
        <p class="page-desc">{{ $t('查看和管理个人信息、账号安全与偏好设置') }}</p>
      </div>
    </div>

    <div class="profile-content">
      <!-- 用户信息卡片 -->
      <div class="profile-card">
        <div class="profile-bg"></div>
        <div class="profile-main">
          <div class="avatar-section">
            <div class="avatar-wrapper">
              <el-icon size="40"><User /></el-icon>
            </div>
            <div class="avatar-edit">
              <el-icon><Camera /></el-icon>
            </div>
          </div>
          <div class="user-info">
            <h2>{{ userInfo.realName || userInfo.username || $t('管理员') }}</h2>
            <p class="user-role">{{ userInfo.role === 'ADMIN' ? $t('系统管理员') : userInfo.role === 'MANAGER' ? $t('生产主管') : $t('生产员工') }}</p>
            <div class="user-tags">
              <el-tag type="primary" size="small">{{ userInfo.status === 1 ? $t('在职') : $t('离职') }}</el-tag>
              <el-tag size="small">{{ userInfo.department || $t('生产部') }}</el-tag>
            </div>
          </div>
          <div class="profile-stats">
            <div class="stat-item">
              <span class="stat-value">156</span>
              <span class="stat-label">{{ $t('累计工单') }}</span>
            </div>
            <div class="stat-item">
              <span class="stat-value">98%</span>
              <span class="stat-label">{{ $t('完成率') }}</span>
            </div>
            <div class="stat-item">
              <span class="stat-value">{{ userInfo.hireDate || '2025-01-15' }}</span>
              <span class="stat-label">{{ $t('入职时间') }}</span>
            </div>
          </div>
        </div>
      </div>

      <!-- 基本信息 -->
      <div class="info-section">
        <div class="section-header">
          <span class="section-title">
            <el-icon><Document /></el-icon>
            {{ $t('基本信息') }}
          </span>
          <el-button type="primary" link @click="editBasicInfo">
            <el-icon><Edit /></el-icon>
            {{ $t('编辑') }}
          </el-button>
        </div>
        <div class="info-grid">
          <div class="info-item">
            <span class="info-label">{{ $t('用户名') }}</span>
            <span class="info-value">{{ userInfo.username || '-' }}</span>
          </div>
          <div class="info-item">
            <span class="info-label">{{ $t('员工编号') }}</span>
            <span class="info-value">{{ userInfo.employeeNo || '-' }}</span>
          </div>
          <div class="info-item">
            <span class="info-label">{{ $t('所属部门') }}</span>
            <span class="info-value">{{ userInfo.department || '-' }}</span>
          </div>
          <div class="info-item">
            <span class="info-label">{{ $t('岗位') }}</span>
            <span class="info-value">{{ userInfo.position || '-' }}</span>
          </div>
          <div class="info-item">
            <span class="info-label">{{ $t('手机号码') }}</span>
            <span class="info-value">{{ userInfo.phone || '-' }}</span>
          </div>
          <div class="info-item">
            <span class="info-label">{{ $t('电子邮箱') }}</span>
            <span class="info-value">{{ userInfo.email || '-' }}</span>
          </div>
          <div class="info-item">
            <span class="info-label">{{ $t('办公地点') }}</span>
            <span class="info-value">{{ $t('总部工厂 - A栋3楼') }}</span>
          </div>
          <div class="info-item">
            <span class="info-label">{{ $t('直接上级') }}</span>
            <span class="info-value">{{ userInfo.managerId ? $t('张总监') : '-' }}</span>
          </div>
        </div>
      </div>

      <!-- 账号安全 -->
      <div class="info-section">
        <div class="section-header">
          <span class="section-title">
            <el-icon><Lock /></el-icon>
            {{ $t('账号安全') }}
          </span>
        </div>
        <div class="security-list">
          <div class="security-item">
            <div class="security-icon password">
              <el-icon><Lock /></el-icon>
            </div>
            <div class="security-info">
              <span class="security-title">{{ $t('登录密码') }}</span>
              <span class="security-desc">{{ $t('定期修改密码有助于账户安全') }}</span>
            </div>
            <el-button type="primary" size="small" @click="showPasswordDialog = true">{{ $t('修改') }}</el-button>
          </div>
          <div class="security-item">
            <div class="security-icon phone">
              <el-icon><Iphone /></el-icon>
            </div>
            <div class="security-info">
              <span class="security-title">{{ $t('手机绑定') }}</span>
              <span class="security-desc">{{ $t('已绑定 138****8888') }}</span>
            </div>
            <el-button type="primary" size="small">{{ $t('更换') }}</el-button>
          </div>
          <div class="security-item">
            <div class="security-icon email">
              <el-icon><Message /></el-icon>
            </div>
            <div class="security-info">
              <span class="security-title">{{ $t('邮箱绑定') }}</span>
              <span class="security-desc">{{ $t('已绑定 {email}', { email: 'admin@smartmes.com' }) }}</span>
            </div>
            <el-button type="primary" size="small">{{ $t('更换') }}</el-button>
          </div>
          <div class="security-item">
            <div class="security-icon token">
              <el-icon><Key /></el-icon>
            </div>
            <div class="security-info">
              <span class="security-title">{{ $t('登录令牌') }}</span>
              <span class="security-desc">{{ $t('当前登录状态，有效期至 2026-04-13') }}</span>
            </div>
            <el-button type="danger" size="small" @click="handleLogoutAll">{{ $t('退出登录') }}</el-button>
          </div>
        </div>
      </div>

      <!-- 快捷操作 -->
      <div class="info-section">
        <div class="section-header">
          <span class="section-title">
            <el-icon><Operation /></el-icon>
            {{ $t('快捷操作') }}
          </span>
        </div>
        <div class="quick-actions">
          <div class="action-item" @click="router.push('/workorder')">
            <div class="action-icon">
              <el-icon><Document /></el-icon>
            </div>
            <span class="action-text">{{ $t('我的工单') }}</span>
          </div>
          <div class="action-item" @click="router.push('/device')">
            <div class="action-icon">
              <el-icon><Monitor /></el-icon>
            </div>
            <span class="action-text">{{ $t('设备监控') }}</span>
          </div>
          <div class="action-item" @click="router.push('/settings')">
            <div class="action-icon">
              <el-icon><Setting /></el-icon>
            </div>
            <span class="action-text">{{ $t('系统设置') }}</span>
          </div>
          <div class="action-item" @click="handleExportData">
            <div class="action-icon">
              <el-icon><Download /></el-icon>
            </div>
            <span class="action-text">{{ $t('导出数据') }}</span>
          </div>
        </div>
      </div>
    </div>

    <!-- 编辑基本信息弹窗 -->
    <el-dialog v-model="showEditDialog" :title="$t('编辑基本信息')" width="480px">
      <el-form :model="editForm" label-width="80px">
        <el-form-item :label="$t('姓名')">
          <el-input v-model="editForm.realName" :placeholder="$t('请输入姓名')" />
        </el-form-item>
        <el-form-item :label="$t('昵称')">
          <el-input v-model="editForm.nickname" :placeholder="$t('请输入昵称')" />
        </el-form-item>
        <el-form-item :label="$t('部门')">
          <el-input v-model="editForm.department" :placeholder="$t('请输入所属部门')" />
        </el-form-item>
        <el-form-item :label="$t('岗位')">
          <el-input v-model="editForm.position" :placeholder="$t('请输入岗位')" />
        </el-form-item>
        <el-form-item :label="$t('手机号码')">
          <el-input v-model="editForm.phone" :placeholder="$t('请输入手机号码')" />
        </el-form-item>
        <el-form-item :label="$t('电子邮箱')">
          <el-input v-model="editForm.email" :placeholder="$t('请输入电子邮箱')" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="showEditDialog = false">{{ $t('取消') }}</el-button>
        <el-button type="primary" :loading="saving" @click="handleSaveBasicInfo">{{ $t('保存') }}</el-button>
      </template>
    </el-dialog>

    <!-- 修改密码弹窗 -->
    <el-dialog v-model="showPasswordDialog" :title="$t('修改密码')" width="450px">
      <el-form ref="passwordFormRef" :model="passwordForm" label-width="100px" :rules="passwordRules">
        <el-form-item :label="$t('当前密码')" prop="oldPassword">
          <el-input v-model="passwordForm.oldPassword" type="password" show-password :placeholder="$t('请输入当前密码')" />
        </el-form-item>
        <el-form-item :label="$t('新密码')" prop="newPassword">
          <el-input v-model="passwordForm.newPassword" type="password" show-password :placeholder="$t('请输入新密码')" />
        </el-form-item>
        <el-form-item :label="$t('确认密码')" prop="confirmPassword">
          <el-input v-model="passwordForm.confirmPassword" type="password" show-password :placeholder="$t('请确认新密码')" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="showPasswordDialog = false">{{ $t('取消') }}</el-button>
        <el-button type="primary" @click="handleChangePassword">{{ $t('确认修改') }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getUserInfo, updateProfile, changePassword } from '@/api/auth'
import { useUserStore } from '@/stores/user'
import { Camera, Document, Edit, Lock, Iphone, Message, Key, Operation, Monitor, Setting, Download, User } from '@element-plus/icons-vue'

const { t } = useI18n()
const router = useRouter()
const userStore = useUserStore()

const userInfo = ref<any>({
  username: '',
  realName: '',
  nickname: '',
  phone: '',
  email: '',
  employeeNo: '',
  department: '',
  position: '',
  managerId: null,
  hireDate: '',
  role: ''
})

const loading = ref(false)
const saving = ref(false)
const showPasswordDialog = ref(false)
const showEditDialog = ref(false)
const passwordFormRef = ref()

const passwordForm = reactive({
  oldPassword: '',
  newPassword: '',
  confirmPassword: ''
})

const passwordRules = computed(() => ({
  oldPassword: [{ required: true, message: t('请输入当前密码'), trigger: 'blur' }],
  newPassword: [
    { required: true, message: t('请输入新密码'), trigger: 'blur' },
    { min: 8, max: 32, message: t('密码长度至少8位'), trigger: 'blur' }
  ],
  confirmPassword: [
    { required: true, message: t('请确认新密码'), trigger: 'blur' },
    {
      validator: (_rule: any, value: string, callback: any) => {
        if (value !== passwordForm.newPassword) {
          callback(new Error(t('两次输入的密码不一致')))
        } else {
          callback()
        }
      },
      trigger: 'blur'
    }
  ]
}))

const loadUserInfo = async () => {
  try {
    loading.value = true
    const res = await getUserInfo()
    userInfo.value = res.data?.data || res.data || res || {}
  } catch (e) {
    console.error('获取用户信息失败', e)
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  loadUserInfo()
})

const editForm = ref<any>({})

const editBasicInfo = () => {
  editForm.value = { ...userInfo.value }
  showEditDialog.value = true
}

const handleSaveBasicInfo = async () => {
  saving.value = true
  try {
    const payload: any = {}
    const fields = ['realName', 'nickname', 'phone', 'email', 'department', 'position']
    for (const f of fields) {
      if (editForm.value[f] !== undefined) payload[f] = editForm.value[f]
    }
    await updateProfile(payload)
    ElMessage.success(t('个人信息已更新'))
    showEditDialog.value = false
    loadUserInfo()
  } catch (e: any) {
    ElMessage.error(e.response?.data?.message || t('更新失败'))
  } finally {
    saving.value = false
  }
}

const handleChangePassword = async () => {
  try {
    await passwordFormRef.value?.validate()
    await changePassword(passwordForm)
    ElMessage.success(t('密码修改成功'))
    showPasswordDialog.value = false
    passwordForm.oldPassword = ''
    passwordForm.newPassword = ''
    passwordForm.confirmPassword = ''
  } catch (e: any) {
    ElMessage.error(e?.message || t('修改失败'))
  }
}

const handleLogoutAll = async () => {
  ElMessageBox.confirm(t('确定退出当前登录账号吗？'), t('提示'), { type: 'warning' })
    .then(async () => {
      await userStore.logout()
      router.push('/login')
    })
    .catch(() => {})
}

const handleExportData = () => {
  const blob = new Blob([JSON.stringify(userInfo.value, null, 2)], { type: 'application/json' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = `user_${userInfo.value?.username || 'profile'}_${new Date().toISOString().slice(0,10)}.json`
  a.click()
  URL.revokeObjectURL(url)
  ElMessage.success(t('用户数据已导出'))
}
</script>

<style scoped>
.profile-container {
  background: var(--bg-app);
  min-height: 100%;
}

.page-header {
  margin-bottom: 24px;
}

.profile-content {
  display: flex;
  flex-direction: column;
  gap: 20px;
  max-width: 1000px;
}

.profile-card {
  background: var(--bg-card);
  border: 1px solid var(--border-light);
  border-radius: 16px;
  overflow: hidden;
  position: relative;
}

.profile-bg {
  height: 120px;
  background: linear-gradient(135deg, var(--accent) 0%, var(--accent-secondary) 100%);
  opacity: 0.8;
}

.profile-main {
  display: flex;
  align-items: flex-start;
  gap: 24px;
  padding: 0 24px 24px;
  margin-top: -60px;
  position: relative;
}

.avatar-section {
  position: relative;
}

.avatar-wrapper {
  width: 100px;
  height: 100px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--bg-card);
  border: 4px solid var(--bg-card);
  border-radius: 50%;
  color: var(--accent);
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.15);
}

.avatar-edit {
  position: absolute;
  bottom: 4px;
  right: 4px;
  width: 28px;
  height: 28px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--accent);
  border-radius: 50%;
  color: var(--text-inverse, #fff);
  cursor: pointer;
  font-size: 14px;
}

.user-info {
  flex: 1;
  padding-top: 50px;
}

.user-info h2 {
  font-size: 22px;
  font-weight: 600;
  color: var(--text-primary);
  margin-bottom: 4px;
}

.user-role {
  color: var(--text-muted);
  font-size: 14px;
  margin-bottom: 12px;
}

.user-tags {
  display: flex;
  gap: 8px;
}

.profile-stats {
  display: flex;
  gap: 32px;
  padding-top: 60px;
}

.stat-item {
  display: flex;
  flex-direction: column;
  align-items: center;
}

.stat-value {
  font-size: 20px;
  font-weight: 700;
  color: var(--text-primary);
}

.stat-label {
  font-size: 12px;
  color: var(--text-muted);
}

.info-section {
  background: var(--bg-card);
  border: 1px solid var(--border-light);
  border-radius: 12px;
  padding: 20px;
}

.section-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--border-light);
}

.section-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 16px;
  font-weight: 600;
  color: var(--text-primary);
}

.section-title .el-icon {
  color: var(--accent);
}

.info-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 20px;
}

.info-item {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.info-label {
  font-size: 12px;
  color: var(--text-muted);
}

.info-value {
  font-size: 14px;
  color: var(--text-primary);
  font-weight: 500;
}

.security-list {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.security-item {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 16px;
  background: var(--bg-hover);
  border-radius: 10px;
}

.security-icon {
  width: 44px;
  height: 44px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 10px;
  font-size: 20px;
}

.security-icon.password {
  background: var(--accent-light);
  color: var(--accent);
}

.security-icon.phone {
  background: var(--success-light);
  color: var(--success);
}

.security-icon.email {
  background: var(--info-light);
  color: var(--info);
}

.security-icon.token {
  background: var(--warning-light);
  color: var(--warning);
}

.security-info {
  flex: 1;
}

.security-title {
  display: block;
  font-size: 14px;
  font-weight: 600;
  color: var(--text-primary);
  margin-bottom: 4px;
}

.security-desc {
  font-size: 12px;
  color: var(--text-muted);
}

.quick-actions {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 16px;
}

.action-item {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
  padding: 20px;
  background: var(--bg-hover);
  border-radius: 12px;
  cursor: pointer;
  transition: all 0.2s ease;
}

.action-item:hover {
  background: var(--accent-light);
  transform: translateY(-2px);
}

.action-icon {
  width: 48px;
  height: 48px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--bg-card);
  border-radius: 12px;
  font-size: 24px;
  color: var(--accent);
}

.action-text {
  font-size: 13px;
  color: var(--text-secondary);
}

html.light .profile-card,
html.light .info-section {
  box-shadow: var(--shadow-sm);
}

@media (max-width: 900px) {
  .info-grid {
    grid-template-columns: repeat(2, 1fr);
  }
  .quick-actions {
    grid-template-columns: repeat(2, 1fr);
  }
}

@media (max-width: 600px) {
  .profile-main {
    flex-direction: column;
    align-items: center;
    text-align: center;
  }
  .profile-stats {
    padding-top: 20px;
  }
  .user-tags {
    justify-content: center;
  }
}
</style>
