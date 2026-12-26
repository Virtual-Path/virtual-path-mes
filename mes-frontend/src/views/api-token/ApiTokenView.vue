<template>
  <div class="page-wrapper api-token-page">
    <div class="page-header">
      <div class="header-left">
        <div class="page-title">
          <el-icon><Key /></el-icon>
          <h1>{{ $t('API 令牌') }}</h1>
        </div>
        <p class="page-desc">{{ $t('管理系统集成与外部调用使用的访问令牌') }}</p>
      </div>
      <div class="header-actions">
        <el-button type="primary" class="create-btn" @click="openCreate">
          <el-icon><Plus /></el-icon>
          {{ $t('新建令牌') }}
        </el-button>
      </div>
    </div>

    <div class="table-panel">
      <el-table v-loading="loading" :data="tokens" row-key="id" style="width: 100%" :empty-text="$t('暂无 API 令牌')">
        <el-table-column prop="name" :label="$t('令牌名称')" min-width="150" />
        <el-table-column prop="tokenPrefix" :label="$t('令牌前缀')" min-width="150">
          <template #default="{ row }">
            <span class="cell-code">{{ row.tokenPrefix }}...</span>
          </template>
        </el-table-column>
        <el-table-column :label="$t('权限范围')" min-width="260">
          <template #default="{ row }">
            <div class="scope-tags">
              <el-tag v-for="scope in row.scopes || []" :key="scope" size="small" effect="plain">{{ scope }}</el-tag>
            </div>
          </template>
        </el-table-column>
        <el-table-column :label="$t('状态')" width="110" align="center">
          <template #default="{ row }">
            <el-tag :type="statusType(row)" size="small">{{ statusLabel(row) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="expiresAt" :label="$t('过期时间')" min-width="160">
          <template #default="{ row }">{{ fmtTime(row.expiresAt) }}</template>
        </el-table-column>
        <el-table-column prop="lastUsedAt" :label="$t('最后使用')" min-width="160">
          <template #default="{ row }">{{ row.lastUsedAt ? fmtTime(row.lastUsedAt) : '-' }}</template>
        </el-table-column>
        <el-table-column prop="ownerUsername" :label="$t('创建人')" width="120">
          <template #default="{ row }">{{ row.ownerUsername || row.ownerUserId || '-' }}</template>
        </el-table-column>
        <el-table-column :label="$t('操作')" width="110" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.active" type="danger" link size="small" @click="handleRevoke(row)">
              <el-icon><Delete /></el-icon>{{ $t('吊销') }}
            </el-button>
            <span v-else class="muted">-</span>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-dialog v-model="createVisible" :title="$t('新建令牌')" width="560px" :close-on-click-modal="false" @closed="resetForm">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="96px" @submit.prevent>
        <el-form-item :label="$t('令牌名称')" prop="name">
          <el-input v-model="form.name" :placeholder="$t('请输入令牌名称')" maxlength="100" clearable @keyup.enter="handleCreate" />
        </el-form-item>
        <el-form-item :label="$t('权限范围')" prop="scopes">
          <el-select v-model="form.scopes" multiple filterable collapse-tags collapse-tags-tooltip :placeholder="$t('请选择权限范围')" style="width: 100%">
            <el-option
              v-for="permission in permissions"
              :key="permission.permissionCode"
              :label="`${permission.permissionName} (${permission.permissionCode})`"
              :value="permission.permissionCode"
            />
          </el-select>
        </el-form-item>
        <el-form-item :label="$t('有效期')" prop="expiresInDays">
          <el-select v-model="form.expiresInDays" style="width: 100%">
            <el-option v-for="days in expiryOptions" :key="days" :label="$t('{n} 天', { n: days })" :value="days" />
          </el-select>
        </el-form-item>
        <el-alert :title="$t('创建后请立即复制保存，明文令牌仅显示一次')" type="warning" :closable="false" show-icon />
      </el-form>
      <template #footer>
        <el-button :disabled="submitting" @click="createVisible = false">{{ $t('取消') }}</el-button>
        <el-button type="primary" :loading="submitting" @click="handleCreate">{{ $t('确定') }}</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="createdVisible" :title="$t('令牌已创建')" width="620px" :close-on-click-modal="false">
      <div v-if="createdToken" class="created-token">
        <el-alert :title="$t('创建后请立即复制保存，明文令牌仅显示一次')" type="warning" :closable="false" show-icon style="margin-bottom: 14px" />
        <div class="token-label">{{ $t('访问令牌') }}</div>
        <div class="token-box">
          <code ref="tokenCodeRef">{{ createdToken }}</code>
          <el-button size="small" type="primary" @click="copyToken">{{ $t('复制令牌') }}</el-button>
        </div>
      </div>
      <template #footer>
        <el-button type="primary" @click="createdVisible = false">{{ $t('关闭') }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Key, Plus, Delete } from '@element-plus/icons-vue'
import { getApiTokenList, createApiToken, revokeApiToken, getPermissionList } from '@/api/system'

const { t } = useI18n()

interface ApiToken {
  id: string
  name: string
  tokenPrefix: string
  scopes: string[]
  ownerUserId?: string
  ownerUsername?: string
  expiresAt?: string
  revokedAt?: string
  lastUsedAt?: string
  createTime?: string
  active: boolean
  expired: boolean
  revoked: boolean
}

interface PermissionItem {
  permissionName: string
  permissionCode: string
  status?: number
}

const tokens = ref<ApiToken[]>([])
const permissions = ref<PermissionItem[]>([])
const loading = ref(false)
const createVisible = ref(false)
const createdVisible = ref(false)
const createdToken = ref('')
const submitting = ref(false)
const formRef = ref()
const expiryOptions = [30, 90, 180, 365]
const form = ref({ name: '', scopes: [] as string[], expiresInDays: 90 })
const rules = computed(() => ({
  name: [{ required: true, message: t('请输入令牌名称'), trigger: 'blur' }],
  scopes: [{ required: true, message: t('请选择权限范围'), trigger: 'change' }],
}))

const fmtTime = (value?: string) => {
  if (!value) return '-'
  try {
    return new Date(value).toLocaleString()
  } catch {
    return value
  }
}

const statusLabel = (row: ApiToken) => {
  if (row.revoked) return t('已吊销')
  if (row.expired) return t('已过期')
  return row.active ? t('有效') : t('未知')
}

const statusType = (row: ApiToken) => {
  if (row.revoked) return 'danger'
  if (row.expired) return 'warning'
  return row.active ? 'success' : 'info'
}

const loadTokens = async () => {
  loading.value = true
  try {
    const res = await getApiTokenList()
    tokens.value = res?.data || res || []
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('加载令牌列表失败'))
  } finally {
    loading.value = false
  }
}

const loadPermissions = async () => {
  try {
    const res = await getPermissionList()
    const list = res?.data || res || []
    permissions.value = (Array.isArray(list) ? list : []).filter((p: PermissionItem) => !p.status || p.status === 1)
  } catch {
    permissions.value = []
  }
}

const openCreate = () => {
  form.value = { name: '', scopes: [], expiresInDays: 90 }
  createVisible.value = true
}

const resetForm = () => {
  formRef.value?.clearValidate?.()
}

const handleCreate = async () => {
  if (submitting.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (valid === false) return
  submitting.value = true
  try {
    const res = await createApiToken({
      name: form.value.name.trim(),
      scopes: form.value.scopes,
      expiresInDays: form.value.expiresInDays,
    })
    const created = res?.data || res
    createdToken.value = created?.token || ''
    createVisible.value = false
    createdVisible.value = true
    ElMessage.success(t('令牌已创建'))
    await loadTokens()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('创建令牌失败'))
  } finally {
    submitting.value = false
  }
}

const handleRevoke = (row: ApiToken) => {
  ElMessageBox.confirm(
    t('确定吊销令牌“{name}”吗？吊销后使用该令牌的集成将立即失效。', { name: row.name }),
    t('吊销令牌'),
    { type: 'warning', confirmButtonText: t('吊销'), cancelButtonText: t('取消') },
  ).then(async () => {
    try {
      await revokeApiToken(row.id)
      ElMessage.success(t('令牌已吊销'))
      await loadTokens()
    } catch (e: any) {
      ElMessage.error(e?.response?.data?.message || e?.message || t('吊销令牌失败'))
    }
  }).catch(() => {})
}

const copyToken = async () => {
  try {
    await navigator.clipboard.writeText(createdToken.value)
    ElMessage.success(t('复制成功'))
  } catch {
    ElMessage.warning(t('复制失败，请手动选择复制'))
  }
}

onMounted(() => {
  loadTokens()
  loadPermissions()
})
</script>

<style scoped>
.api-token-page { display: flex; flex-direction: column; gap: 16px; }
.scope-tags { display: flex; flex-wrap: wrap; gap: 4px; }
.muted { color: var(--text-muted); }
.created-token .token-label { font-size: 12px; color: var(--text-muted); margin-bottom: 6px; }
.token-box {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 14px;
  border-radius: 10px;
  border: 1px solid var(--border-color);
  background: var(--bg-hover);
}
.token-box code {
  flex: 1;
  min-width: 0;
  word-break: break-all;
  font-family: Consolas, monospace;
  font-size: 12.5px;
  color: var(--text-primary);
}
</style>
