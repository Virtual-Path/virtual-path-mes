<template>
  <div class="page-wrapper webhook-page">
    <div class="page-header">
      <div class="header-left">
        <div class="page-title">
          <el-icon><Connection /></el-icon>
          <h1>{{ $t('Webhook 订阅') }}</h1>
        </div>
        <p class="page-desc">{{ $t('通过签名 Webhook 向外部系统推送工单等领域事件，支持重试、死信与重放') }}</p>
      </div>
      <div class="header-actions">
        <el-button :loading="loading" @click="refreshAll">
          <el-icon><Refresh /></el-icon>
          {{ $t('刷新') }}
        </el-button>
        <el-button type="primary" @click="openCreate">
          <el-icon><Plus /></el-icon>
          {{ $t('新建订阅') }}
        </el-button>
      </div>
    </div>

    <div class="table-panel">
      <el-table v-loading="loading" :data="subscriptions" row-key="id" style="width: 100%" :empty-text="$t('暂无 Webhook 订阅')">
        <el-table-column prop="name" :label="$t('订阅名称')" min-width="150" />
        <el-table-column prop="url" :label="$t('目标 URL')" min-width="260" show-overflow-tooltip />
        <el-table-column :label="$t('事件类型')" min-width="220">
          <template #default="{ row }">
            <div class="tag-list">
              <el-tag v-for="type in row.eventTypes || []" :key="type" size="small" effect="plain">{{ type }}</el-tag>
            </div>
          </template>
        </el-table-column>
        <el-table-column :label="$t('状态')" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="row.active ? 'success' : 'info'" size="small">{{ row.active ? $t('启用') : $t('停用') }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="description" :label="$t('描述')" min-width="160" show-overflow-tooltip>
          <template #default="{ row }">{{ row.description || '-' }}</template>
        </el-table-column>
        <el-table-column :label="$t('操作')" width="300" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="handleTest(row)">{{ $t('测试') }}</el-button>
            <el-button link type="primary" size="small" @click="openEdit(row)">{{ $t('编辑') }}</el-button>
            <el-button link type="warning" size="small" @click="handleRotate(row)">{{ $t('轮换密钥') }}</el-button>
            <el-button link type="danger" size="small" @click="handleDelete(row)">{{ $t('删除') }}</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <div class="table-panel">
      <div class="section-header">
        <h2>{{ $t('投递历史') }}</h2>
        <div class="delivery-filters">
          <el-select v-model="deliveryQuery.status" clearable :placeholder="$t('状态')" style="width: 140px" @change="handleDeliverySearch">
            <el-option label="PENDING" value="PENDING" />
            <el-option label="SUCCESS" value="SUCCESS" />
            <el-option label="FAILED" value="FAILED" />
            <el-option label="DEAD" value="DEAD" />
          </el-select>
          <el-select v-model="deliveryQuery.subscriptionId" clearable :placeholder="$t('订阅')" style="width: 180px" @change="handleDeliverySearch">
            <el-option v-for="sub in subscriptions" :key="sub.id" :label="sub.name" :value="sub.id" />
          </el-select>
          <el-button :loading="deliveryLoading" @click="loadDeliveries">{{ $t('刷新') }}</el-button>
        </div>
      </div>
      <el-table v-loading="deliveryLoading" :data="deliveries" row-key="id" style="width: 100%" :empty-text="$t('暂无投递记录')">
        <el-table-column prop="createTime" :label="$t('时间')" min-width="160">
          <template #default="{ row }">{{ fmtTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column prop="eventType" :label="$t('事件类型')" min-width="190">
          <template #default="{ row }"><span class="cell-code">{{ row.eventType }}</span></template>
        </el-table-column>
        <el-table-column prop="url" :label="$t('目标 URL')" min-width="220" show-overflow-tooltip />
        <el-table-column :label="$t('状态')" width="110" align="center">
          <template #default="{ row }">
            <el-tag :type="deliveryTagType(row.status)" size="small">{{ row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column :label="$t('尝试次数')" width="100" align="center">
          <template #default="{ row }">{{ row.attempt || 0 }} / {{ row.maxAttempts || 5 }}</template>
        </el-table-column>
        <el-table-column prop="httpStatus" :label="$t('HTTP 状态')" width="105" align="center">
          <template #default="{ row }">{{ row.httpStatus || '-' }}</template>
        </el-table-column>
        <el-table-column prop="errorMessage" :label="$t('错误信息')" min-width="190" show-overflow-tooltip>
          <template #default="{ row }">{{ row.errorMessage || '-' }}</template>
        </el-table-column>
        <el-table-column :label="$t('操作')" width="100" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="handleReplay(row)">{{ $t('重放') }}</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="pagination-bar">
        <el-pagination
          v-model:current-page="deliveryQuery.current"
          v-model:page-size="deliveryQuery.size"
          :page-sizes="[20, 50]"
          :total="deliveryTotal"
          layout="total, sizes, prev, pager, next"
          @size-change="loadDeliveries"
          @current-change="loadDeliveries"
        />
      </div>
    </div>

    <el-dialog v-model="formVisible" :title="editingId ? $t('编辑订阅') : $t('新建订阅')" width="600px" :close-on-click-modal="false">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="104px" @submit.prevent>
        <el-form-item :label="$t('订阅名称')" prop="name">
          <el-input v-model="form.name" :placeholder="$t('请输入订阅名称')" maxlength="100" clearable />
        </el-form-item>
        <el-form-item :label="$t('目标 URL')" prop="url">
          <el-input v-model="form.url" placeholder="https://example.com/mes/webhook" maxlength="500" clearable />
        </el-form-item>
        <el-form-item :label="$t('事件类型')">
          <el-select v-model="form.eventTypes" multiple filterable allow-create default-first-option :placeholder="$t('留空或选择 * 订阅全部事件')" style="width: 100%">
            <el-option v-for="item in eventTypeOptions" :key="item" :label="item" :value="item" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="!editingId" :label="$t('签名密钥')">
          <el-input v-model="form.secret" :placeholder="$t('留空自动生成（创建后仅显示一次）')" maxlength="255" clearable />
        </el-form-item>
        <el-form-item :label="$t('状态')">
          <el-switch v-model="form.active" :active-text="$t('启用')" :inactive-text="$t('停用')" />
        </el-form-item>
        <el-form-item :label="$t('描述')">
          <el-input v-model="form.description" :placeholder="$t('可选说明')" maxlength="255" clearable />
        </el-form-item>
        <el-alert :title="$t('密钥用于 HMAC-SHA256 签名，服务端不会再次显示明文密钥')" type="info" :closable="false" show-icon />
      </el-form>
      <template #footer>
        <el-button :disabled="submitting" @click="formVisible = false">{{ $t('取消') }}</el-button>
        <el-button type="primary" :loading="submitting" @click="handleSave">{{ $t('保存') }}</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="secretVisible" :title="$t('请保存 Webhook 签名密钥')" width="620px" :close-on-click-modal="false">
      <el-alert :title="$t('明文密钥仅显示一次；请配置到接收端用于验证 X-MES-Signature')" type="warning" :closable="false" show-icon style="margin-bottom: 14px" />
      <div class="secret-box">
        <code>{{ createdSecret }}</code>
        <el-button size="small" type="primary" @click="copySecret">{{ $t('复制密钥') }}</el-button>
      </div>
      <template #footer>
        <el-button type="primary" @click="secretVisible = false">{{ $t('关闭') }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Connection, Plus, Refresh } from '@element-plus/icons-vue'
import {
  getWebhookSubscriptions,
  createWebhookSubscription,
  updateWebhookSubscription,
  deleteWebhookSubscription,
  rotateWebhookSecret,
  testWebhookSubscription,
  getWebhookDeliveries,
  replayWebhookDelivery,
} from '@/api/system'

interface Subscription {
  id: string
  name: string
  url: string
  eventTypes: string[]
  active: boolean
  description?: string
  secret?: string
}

interface Delivery {
  id: string
  subscriptionId?: string
  eventType: string
  eventId: string
  url: string
  status: string
  attempt?: number
  maxAttempts?: number
  httpStatus?: number
  errorMessage?: string
  createTime?: string
}

const { t } = useI18n()
const loading = ref(false)
const deliveryLoading = ref(false)
const submitting = ref(false)
const subscriptions = ref<Subscription[]>([])
const deliveries = ref<Delivery[]>([])
const deliveryTotal = ref(0)
const formVisible = ref(false)
const secretVisible = ref(false)
const createdSecret = ref('')
const editingId = ref('')
const formRef = ref()
const eventTypeOptions = [
  '*',
  'workorder.created',
  'workorder.issued',
  'workorder.started',
  'workorder.completed',
  'workorder.closed',
  'workorder.report_submitted',
  'webhook.test',
]
const form = ref({ name: '', url: '', eventTypes: ['*'] as string[], secret: '', active: true, description: '' })
const deliveryQuery = ref({ subscriptionId: '', status: '', current: 1, size: 20 })
const rules = computed(() => ({
  name: [{ required: true, message: t('请输入订阅名称'), trigger: 'blur' }],
  url: [{ required: true, message: t('请输入目标 URL'), trigger: 'blur' }],
}))

const loadSubscriptions = async () => {
  loading.value = true
  try {
    const res: any = await getWebhookSubscriptions()
    subscriptions.value = res?.data || res || []
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('加载订阅失败'))
  } finally {
    loading.value = false
  }
}

const loadDeliveries = async () => {
  deliveryLoading.value = true
  try {
    const params: Record<string, any> = { current: deliveryQuery.value.current, size: deliveryQuery.value.size }
    if (deliveryQuery.value.status) params.status = deliveryQuery.value.status
    if (deliveryQuery.value.subscriptionId) params.subscriptionId = deliveryQuery.value.subscriptionId
    const res: any = await getWebhookDeliveries(params)
    const data = res?.data || res || {}
    deliveries.value = data.records || []
    deliveryTotal.value = Number(data.total || 0)
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('加载投递记录失败'))
  } finally {
    deliveryLoading.value = false
  }
}

const refreshAll = async () => {
  await loadSubscriptions()
  await loadDeliveries()
}

const handleDeliverySearch = () => {
  deliveryQuery.value.current = 1
  loadDeliveries()
}

const openCreate = () => {
  editingId.value = ''
  form.value = { name: '', url: '', eventTypes: ['*'], secret: '', active: true, description: '' }
  formVisible.value = true
}

const openEdit = (row: Subscription) => {
  editingId.value = row.id
  form.value = {
    name: row.name,
    url: row.url,
    eventTypes: [...(row.eventTypes || [])],
    secret: '',
    active: row.active,
    description: row.description || '',
  }
  formVisible.value = true
}

const handleSave = async () => {
  if (submitting.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (valid === false) return
  submitting.value = true
  try {
    const payload: Record<string, any> = {
      name: form.value.name.trim(),
      url: form.value.url.trim(),
      eventTypes: form.value.eventTypes?.length ? form.value.eventTypes : ['*'],
      active: form.value.active,
      description: form.value.description?.trim() || undefined,
    }
    if (form.value.secret.trim()) payload.secret = form.value.secret.trim()
    let res: any
    if (editingId.value) {
      res = await updateWebhookSubscription(editingId.value, payload)
      ElMessage.success(t('订阅已更新'))
    } else {
      res = await createWebhookSubscription(payload)
      ElMessage.success(t('订阅已创建'))
    }
    const created = res?.data || res
    if (!editingId.value && created?.secret) {
      createdSecret.value = created.secret
      secretVisible.value = true
    }
    formVisible.value = false
    await refreshAll()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('保存订阅失败'))
  } finally {
    submitting.value = false
  }
}

const handleDelete = (row: Subscription) => {
  ElMessageBox.confirm(t('确定删除订阅“{name}”吗？相关投递历史将保留。', { name: row.name }), t('删除订阅'), {
    type: 'warning', confirmButtonText: t('删除'), cancelButtonText: t('取消'),
  }).then(async () => {
    try {
      await deleteWebhookSubscription(row.id)
      ElMessage.success(t('订阅已删除'))
      await refreshAll()
    } catch (e: any) {
      ElMessage.error(e?.response?.data?.message || e?.message || t('删除订阅失败'))
    }
  }).catch(() => {})
}

const handleRotate = (row: Subscription) => {
  ElMessageBox.confirm(t('确定轮换订阅“{name}”的签名密钥吗？旧密钥将立即失效。', { name: row.name }), t('轮换密钥'), {
    type: 'warning', confirmButtonText: t('轮换密钥'), cancelButtonText: t('取消'),
  }).then(async () => {
    try {
      const res: any = await rotateWebhookSecret(row.id)
      const updated = res?.data || res
      createdSecret.value = updated?.secret || ''
      secretVisible.value = true
      ElMessage.success(t('密钥已轮换'))
    } catch (e: any) {
      ElMessage.error(e?.response?.data?.message || e?.message || t('轮换密钥失败'))
    }
  }).catch(() => {})
}

const handleTest = async (row: Subscription) => {
  try {
    await testWebhookSubscription(row.id)
    ElMessage.success(t('测试事件已排队'))
    await loadDeliveries()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('发送测试事件失败'))
  }
}

const handleReplay = async (row: Delivery) => {
  try {
    await replayWebhookDelivery(row.id)
    ElMessage.success(t('投递已重新排队'))
    await loadDeliveries()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('重放失败'))
  }
}

const copySecret = async () => {
  try {
    await navigator.clipboard.writeText(createdSecret.value)
    ElMessage.success(t('复制成功'))
  } catch {
    ElMessage.warning(t('复制失败，请手动选择复制'))
  }
}

const fmtTime = (value?: string) => {
  if (!value) return '-'
  try {
    return new Date(value).toLocaleString()
  } catch {
    return value
  }
}

const deliveryTagType = (status?: string) => {
  if (status === 'SUCCESS') return 'success'
  if (status === 'DEAD') return 'danger'
  if (status === 'FAILED') return 'warning'
  return 'info'
}

onMounted(refreshAll)
</script>

<style scoped>
.webhook-page { display: flex; flex-direction: column; gap: 16px; }
.table-panel { display: flex; flex-direction: column; gap: 12px; }
.section-header { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
.section-header h2 { margin: 0; font-size: 16px; color: var(--text-primary); }
.delivery-filters { display: flex; gap: 8px; flex-wrap: wrap; }
.tag-list { display: flex; flex-wrap: wrap; gap: 4px; }
.pagination-bar { display: flex; justify-content: flex-end; }
.secret-box {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 14px;
  border-radius: 10px;
  border: 1px solid var(--border-color);
  background: var(--bg-hover);
}
.secret-box code { flex: 1; min-width: 0; word-break: break-all; font-family: Consolas, monospace; font-size: 12.5px; }
</style>
