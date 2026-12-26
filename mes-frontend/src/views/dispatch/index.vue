<template>
  <div class="page-wrapper dispatch-page">
    <div class="page-header">
      <div class="header-left">
        <div class="page-title">
          <el-icon><Promotion /></el-icon>
          <h1>{{ $t('下发中心') }}</h1>
        </div>
        <p class="page-desc">{{ $t('场景参数集生成 → 白名单校验 → 干跑 → 审批 → 设备网关下发与回读核对 → 版本回滚') }}</p>
      </div>
      <div class="header-actions">
        <el-button :loading="loading" @click="loadBatches"><el-icon><Refresh /></el-icon>{{ $t('刷新') }}</el-button>
        <el-button type="primary" data-testid="open-create-batch" @click="openCreate"><el-icon><Plus /></el-icon>{{ $t('新建批次') }}</el-button>
      </div>
    </div>

    <el-tabs v-model="activeTab" @tab-change="handleTabChange">
      <el-tab-pane :label="$t('下发批次')" name="batches">
        <div class="filter-bar">
          <el-select v-model="statusFilter" clearable :placeholder="$t('全部状态')" style="width: 160px" @change="loadBatches">
            <el-option v-for="s in DISPATCH_STATUSES" :key="s" :label="$t(batchStatusLabelKey(s))" :value="s" />
          </el-select>
        </div>
        <div class="table-panel">
          <el-table v-loading="loading" :data="batches" row-key="id" style="width: 100%" :empty-text="$t('暂无下发批次')">
            <el-table-column prop="id" :label="$t('批次 ID')" width="100" />
            <el-table-column prop="scenarioId" :label="$t('方案 ID')" min-width="150" show-overflow-tooltip />
            <el-table-column prop="version" :label="$t('版本')" width="70" align="center" />
            <el-table-column :label="$t('状态')" width="110" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="batchStatusTagType(row.status)">{{ $t(batchStatusLabelKey(row.status)) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column :label="$t('命令数')" width="80" align="center">
              <template #default="{ row }">{{ (row.commands || []).length || '-' }}</template>
            </el-table-column>
            <el-table-column prop="createdBy" :label="$t('创建人')" width="110" />
            <el-table-column :label="$t('审批人')" width="110">
              <template #default="{ row }">{{ row.approvedBy || '-' }}</template>
            </el-table-column>
            <el-table-column :label="$t('备注')" min-width="140" show-overflow-tooltip>
              <template #default="{ row }">{{ row.note || '-' }}</template>
            </el-table-column>
            <el-table-column :label="$t('创建时间')" min-width="160">
              <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
            </el-table-column>
            <el-table-column :label="$t('操作')" width="90" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" size="small" data-testid="open-batch-detail" @click="openDetail(row)">{{ $t('详情') }}</el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </el-tab-pane>

      <el-tab-pane :label="$t('写点白名单')" name="whitelist">
        <div class="filter-bar">
          <el-button type="primary" data-testid="whitelist-add" @click="openAddWhitelist"><el-icon><Plus /></el-icon>{{ $t('新增白名单') }}</el-button>
          <el-button :loading="whitelistLoading" @click="loadWhitelist"><el-icon><Refresh /></el-icon>{{ $t('刷新') }}</el-button>
        </div>
        <div class="table-panel">
          <el-table v-loading="whitelistLoading" :data="whitelist" row-key="id" style="width: 100%" :empty-text="$t('暂无白名单')" data-testid="whitelist-table">
            <el-table-column prop="deviceId" :label="$t('设备 ID')" min-width="130" />
            <el-table-column prop="addressPattern" :label="$t('地址模式')" min-width="150" />
            <el-table-column prop="dataType" :label="$t('数据类型')" width="100" />
            <el-table-column :label="$t('启用')" width="90" align="center">
              <template #default="{ row }">
                <el-switch :model-value="row.enabled" data-testid="whitelist-toggle" @change="(val: string | number | boolean) => handleToggleWhitelist(row, Boolean(val))" />
              </template>
            </el-table-column>
            <el-table-column :label="$t('备注')" min-width="180" show-overflow-tooltip>
              <template #default="{ row }">{{ row.remark || '-' }}</template>
            </el-table-column>
            <el-table-column :label="$t('操作')" width="140" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" size="small" data-testid="whitelist-edit" @click="openEditWhitelist(row)">{{ $t('编辑') }}</el-button>
                <el-button link type="danger" size="small" data-testid="whitelist-delete" @click="removeWhitelist(row)">{{ $t('删除') }}</el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </el-tab-pane>
    </el-tabs>

    <!-- Create batch dialog -->
    <el-dialog v-model="createVisible" :title="$t('新建下发批次')" width="680px" :close-on-click-modal="false">
      <el-alert v-if="createError" :title="createError" type="error" show-icon :closable="false" data-testid="create-batch-error" class="dialog-alert" />
      <el-form label-position="top">
        <el-form-item :label="$t('从仿真方案加载（可选）')">
          <el-select
            v-model="selectedScenarioId"
            clearable
            filterable
            :loading="scenariosLoading"
            :placeholder="$t('选择方案后自动填充下方 JSON')"
            style="width: 100%"
            @change="loadScenarioIntoEditor"
          >
            <el-option v-for="s in scenarioOptions" :key="s.scenarioId" :label="`${s.name || s.scenarioId} (${s.scenarioId})`" :value="s.scenarioId" />
          </el-select>
        </el-form-item>
        <el-form-item :label="$t('Scenario JSON')" required>
          <el-input
            v-model="scenarioText"
            type="textarea"
            :rows="10"
            data-testid="scenario-json-input"
            :placeholder="$t('粘贴 Scenario v1 JSON，或选择 .json 文件')"
          />
          <div class="upload-row">
            <input type="file" accept=".json,application/json" data-testid="scenario-file-input" @change="onScenarioFileChange" />
          </div>
        </el-form-item>
        <el-form-item :label="$t('快照 ID（可选）')">
          <el-input v-model="createForm.snapshotId" maxlength="128" />
        </el-form-item>
        <el-form-item :label="$t('备注（可选）')">
          <el-input v-model="createForm.note" maxlength="500" data-testid="batch-note-input" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">{{ $t('取消') }}</el-button>
        <el-button type="primary" :loading="creating" data-testid="submit-create-batch" @click="submitCreate">{{ $t('创建批次') }}</el-button>
      </template>
    </el-dialog>

    <!-- Approve dialog -->
    <el-dialog v-model="approveVisible" :title="$t('审批下发批次')" width="420px" :close-on-click-modal="false">
      <el-form label-position="top">
        <el-form-item :label="$t('审批人')" required>
          <el-input v-model="approver" maxlength="100" data-testid="approver-input" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="approveVisible = false">{{ $t('取消') }}</el-button>
        <el-button type="primary" :loading="acting" data-testid="confirm-approve" @click="confirmApprove">{{ $t('确认审批') }}</el-button>
      </template>
    </el-dialog>

    <!-- Detail drawer -->
    <el-drawer v-model="detailVisible" :title="$t('批次详情')" size="62%">
      <div v-if="current" class="batch-detail" data-testid="batch-detail">
        <div class="detail-actions">
          <el-button size="small" :disabled="!actions.canDryRun || acting" :loading="acting" data-testid="btn-dry-run" @click="handleDryRun">{{ $t('干跑校验') }}</el-button>
          <el-button size="small" type="primary" :disabled="!actions.canApprove || acting" :loading="acting" data-testid="btn-approve" @click="openApprove">{{ $t('审批') }}</el-button>
          <el-button size="small" type="warning" :disabled="!actions.canDispatch || acting" :loading="acting" data-testid="btn-dispatch" @click="handleDispatch">{{ $t('下发') }}</el-button>
          <el-button size="small" type="danger" :disabled="!actions.canRollback || acting" :loading="acting" data-testid="btn-rollback" @click="handleRollback">{{ $t('回滚') }}</el-button>
          <el-button size="small" :loading="detailLoading" @click="refreshDetail"><el-icon><Refresh /></el-icon>{{ $t('刷新') }}</el-button>
        </div>
        <el-alert v-if="actionError" :title="actionError" type="error" show-icon :closable="false" data-testid="batch-action-error" class="dialog-alert" />
        <el-descriptions :column="3" border size="small">
          <el-descriptions-item :label="$t('批次 ID')">{{ current.id }}</el-descriptions-item>
          <el-descriptions-item :label="$t('方案 ID')">{{ current.scenarioId || '-' }}</el-descriptions-item>
          <el-descriptions-item :label="$t('版本')">{{ current.version }}</el-descriptions-item>
          <el-descriptions-item :label="$t('状态')">
            <el-tag size="small" :type="batchStatusTagType(current.status)">{{ $t(batchStatusLabelKey(current.status)) }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item :label="$t('创建人')">{{ current.createdBy || '-' }}</el-descriptions-item>
          <el-descriptions-item :label="$t('审批人')">{{ current.approvedBy || '-' }}</el-descriptions-item>
          <el-descriptions-item :label="$t('快照 ID')">{{ current.snapshotId || '-' }}</el-descriptions-item>
          <el-descriptions-item :label="$t('创建时间')" :span="2">{{ formatDateTime(current.createdAt) }}</el-descriptions-item>
          <el-descriptions-item :label="$t('备注')" :span="3">{{ current.note || '-' }}</el-descriptions-item>
        </el-descriptions>

        <h4 class="section-title">{{ $t('下发命令') }} ({{ current.commands.length }})</h4>
        <el-table :data="current.commands" size="small" border data-testid="commands-table" :empty-text="$t('暂无命令')">
          <el-table-column prop="address" :label="$t('地址')" min-width="130" />
          <el-table-column prop="deviceId" :label="$t('设备')" min-width="120" />
          <el-table-column prop="dataType" :label="$t('数据类型')" width="95" />
          <el-table-column prop="valueText" :label="$t('目标值')" width="85" />
          <el-table-column :label="$t('状态')" width="100" align="center">
            <template #default="{ row }">
              <el-tag size="small" :type="commandStatusTagType(row.status)">{{ $t(commandStatusLabelKey(row.status)) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column :label="$t('回读值')" width="85">
            <template #default="{ row }">{{ row.readbackValue || '-' }}</template>
          </el-table-column>
          <el-table-column :label="$t('错误信息')" min-width="170" show-overflow-tooltip>
            <template #default="{ row }">{{ row.errorMessage || '-' }}</template>
          </el-table-column>
        </el-table>

        <h4 class="section-title">{{ $t('事件记录') }}</h4>
        <div class="event-list" data-testid="batch-events">
          <div v-for="(ev, idx) in current.events" :key="idx" class="event-row">
            <el-tag size="small" type="info">{{ ev.type }}</el-tag>
            <span class="event-meta">{{ formatDateTime(ev.at) }} · {{ ev.actor || '-' }}</span>
            <span class="event-detail">{{ formatEventDetail(ev.detail) }}</span>
          </div>
          <div v-if="!current.events.length" class="muted">{{ $t('暂无事件') }}</div>
        </div>
      </div>
    </el-drawer>

    <!-- Whitelist dialog -->
    <el-dialog v-model="whitelistVisible" :title="whitelistForm.id ? $t('编辑白名单') : $t('新增白名单')" width="500px" :close-on-click-modal="false">
      <el-alert v-if="whitelistError" :title="whitelistError" type="error" show-icon :closable="false" data-testid="whitelist-form-error" class="dialog-alert" />
      <el-form label-width="110px">
        <el-form-item :label="$t('设备 ID')" required>
          <el-input v-model="whitelistForm.deviceId" maxlength="64" data-testid="whitelist-device-input" placeholder="line-mes-01" />
        </el-form-item>
        <el-form-item :label="$t('地址模式')" required>
          <el-input v-model="whitelistForm.addressPattern" maxlength="100" data-testid="whitelist-pattern-input" placeholder="holding:400*" />
        </el-form-item>
        <el-form-item :label="$t('数据类型')">
          <el-select v-model="whitelistForm.dataType" style="width: 100%">
            <el-option v-for="d in WHITELIST_DATA_TYPES" :key="d" :label="d === '*' ? $t('任意类型') : d" :value="d" />
          </el-select>
        </el-form-item>
        <el-form-item :label="$t('启用')">
          <el-switch v-model="whitelistForm.enabled" />
        </el-form-item>
        <el-form-item :label="$t('备注')">
          <el-input v-model="whitelistForm.remark" maxlength="255" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="whitelistVisible = false">{{ $t('取消') }}</el-button>
        <el-button type="primary" :loading="whitelistSaving" data-testid="whitelist-save" @click="saveWhitelist">{{ $t('保存') }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Promotion, Refresh } from '@element-plus/icons-vue'
import {
  DISPATCH_STATUSES,
  apiErrorMessage,
  approveDispatchBatch,
  createDispatchBatch,
  createWhitelist,
  deleteWhitelist,
  dispatchDispatchBatch,
  dryRunDispatchBatch,
  getDispatchBatch,
  listDispatchBatches,
  listWhitelist,
  rollbackDispatchBatch,
  setWhitelistEnabled,
  updateWhitelist,
} from '@/api/dispatch'
import type { DispatchBatch, DispatchWhitelist } from '@/api/dispatch'
import { getScenario, listScenarios } from '@/api/scenario'
import type { ScenarioSummary } from '@/api/scenario'
import { useUserStore } from '@/stores/user'
import {
  WHITELIST_DATA_TYPES,
  batchActions,
  batchStatusLabelKey,
  batchStatusTagType,
  commandStatusLabelKey,
  commandStatusTagType,
  emptyWhitelistForm,
  formatDateTime,
  formatEventDetail,
  parseScenarioJson,
  scenarioParseError,
  validateWhitelistForm,
  whitelistToForm,
} from './helpers'
import type { WhitelistForm } from './helpers'

const { t } = useI18n()
const userStore = useUserStore()

/* ==================== Batches ==================== */
const activeTab = ref('batches')
const loading = ref(false)
const statusFilter = ref('')
const batches = ref<DispatchBatch[]>([])

const detailVisible = ref(false)
const detailLoading = ref(false)
const acting = ref(false)
const actionError = ref('')
const current = ref<DispatchBatch | null>(null)
const actions = computed(() => batchActions(current.value?.status))

const createVisible = ref(false)
const creating = ref(false)
const createError = ref('')
const scenarioText = ref('')
const selectedScenarioId = ref('')
const scenarioOptions = ref<ScenarioSummary[]>([])
const scenariosLoading = ref(false)
const createForm = ref({ snapshotId: '', note: '' })

const approveVisible = ref(false)
const approver = ref('')

/* ==================== Whitelist ==================== */
const whitelist = ref<DispatchWhitelist[]>([])
const whitelistLoading = ref(false)
const whitelistVisible = ref(false)
const whitelistSaving = ref(false)
const whitelistError = ref('')
const whitelistForm = ref<WhitelistForm>(emptyWhitelistForm())

const loadBatches = async () => {
  loading.value = true
  try {
    batches.value = await listDispatchBatches(statusFilter.value || undefined)
  } catch (error) {
    ElMessage.error(apiErrorMessage(error, t('加载下发批次失败')))
  } finally {
    loading.value = false
  }
}

const replaceBatch = (updated: DispatchBatch) => {
  current.value = updated
  const index = batches.value.findIndex((item) => item.id === updated.id)
  if (index >= 0) {
    batches.value.splice(index, 1, { ...batches.value[index], ...updated })
  } else {
    batches.value.unshift(updated)
  }
}

const refreshDetail = async () => {
  if (!current.value?.id) return
  detailLoading.value = true
  try {
    const detail = await getDispatchBatch(current.value.id)
    replaceBatch(detail)
  } catch (error) {
    actionError.value = apiErrorMessage(error, t('加载批次详情失败'))
  } finally {
    detailLoading.value = false
  }
}

const openDetail = async (batch: DispatchBatch) => {
  actionError.value = ''
  current.value = batch
  detailVisible.value = true
  await refreshDetail()
}

const runAction = async (
  action: () => Promise<DispatchBatch>,
  onSuccess: (updated: DispatchBatch) => void,
  fallbackError: string,
) => {
  if (!current.value) return
  acting.value = true
  actionError.value = ''
  try {
    const updated = await action()
    replaceBatch(updated)
    onSuccess(updated)
  } catch (error) {
    actionError.value = apiErrorMessage(error, fallbackError)
  } finally {
    acting.value = false
  }
}

const handleDryRun = () =>
  runAction(
    () => dryRunDispatchBatch(current.value!.id),
    () => ElMessage.success(t('干跑校验通过')),
    t('干跑校验失败'),
  )

const openApprove = () => {
  approver.value = String(userStore.userInfo?.username || '')
  approveVisible.value = true
}

const confirmApprove = async () => {
  if (!current.value) return
  const name = approver.value.trim()
  if (!name) {
    ElMessage.warning(t('请输入审批人'))
    return
  }
  approveVisible.value = false
  await runAction(
    () => approveDispatchBatch(current.value!.id, name),
    () => ElMessage.success(t('审批通过')),
    t('审批失败'),
  )
}

const confirmBox = async (message: string, title: string, confirmButtonText: string) => {
  try {
    await ElMessageBox.confirm(message, title, {
      type: 'warning',
      confirmButtonText,
      cancelButtonText: t('取消'),
    })
    return true
  } catch {
    return false
  }
}

const handleDispatch = async () => {
  if (!current.value) return
  const ok = await confirmBox(t('确认下发该批次？系统将逐条写入设备并回读校验。'), t('确认下发'), t('下发'))
  if (!ok) return
  await runAction(
    () => dispatchDispatchBatch(current.value!.id),
    (updated) =>
      updated.status === 'COMPLETED'
        ? ElMessage.success(t('下发完成：全部命令已确认'))
        : ElMessage.warning(t('下发结束：存在失败命令')),
    t('下发失败'),
  )
}

const handleRollback = async () => {
  if (!current.value) return
  const ok = await confirmBox(t('确认回滚该批次？已确认的命令将写回原值或默认值 0。'), t('确认回滚'), t('回滚'))
  if (!ok) return
  await runAction(
    () => rollbackDispatchBatch(current.value!.id),
    (updated) => {
      if (updated.status === 'ROLLED_BACK') {
        ElMessage.success(t('回滚完成'))
      } else {
        actionError.value = t('部分命令回滚失败，请查看命令错误信息')
      }
    },
    t('回滚失败'),
  )
}

/* ==================== Create batch ==================== */
const loadScenarios = async () => {
  scenariosLoading.value = true
  try {
    scenarioOptions.value = await listScenarios()
  } catch {
    scenarioOptions.value = []
  } finally {
    scenariosLoading.value = false
  }
}

const openCreate = () => {
  createError.value = ''
  scenarioText.value = ''
  selectedScenarioId.value = ''
  createForm.value = { snapshotId: '', note: '' }
  createVisible.value = true
  void loadScenarios()
}

const loadScenarioIntoEditor = async (scenarioId: string) => {
  if (!scenarioId) return
  createError.value = ''
  try {
    const detail = await getScenario(scenarioId)
    scenarioText.value = JSON.stringify(detail.definition, null, 2)
  } catch (error) {
    createError.value = apiErrorMessage(error, t('加载方案失败'))
  }
}

const onScenarioFileChange = async (event: Event) => {
  const input = event.target as HTMLInputElement | null
  const file = input?.files?.[0]
  if (!file) return
  createError.value = ''
  try {
    scenarioText.value = await file.text()
    selectedScenarioId.value = ''
  } catch (error) {
    createError.value = apiErrorMessage(error, t('读取文件失败'))
  }
}

const submitCreate = async () => {
  createError.value = ''
  const parsed = parseScenarioJson(scenarioText.value)
  if (!parsed.ok) {
    createError.value = scenarioParseError(parsed, t)
    return
  }
  creating.value = true
  try {
    const scenarioId = typeof parsed.scenario.scenarioId === 'string' ? parsed.scenario.scenarioId.trim() : undefined
    const created = await createDispatchBatch({
      scenarioId: scenarioId || undefined,
      scenario: parsed.scenario,
      snapshotId: createForm.value.snapshotId.trim() || undefined,
      note: createForm.value.note.trim() || undefined,
    })
    createVisible.value = false
    ElMessage.success(t('批次已创建'))
    await loadBatches()
    await openDetail(created)
  } catch (error) {
    createError.value = apiErrorMessage(error, t('创建批次失败'))
  } finally {
    creating.value = false
  }
}

/* ==================== Whitelist ==================== */
const loadWhitelist = async () => {
  whitelistLoading.value = true
  try {
    whitelist.value = await listWhitelist()
  } catch (error) {
    ElMessage.error(apiErrorMessage(error, t('加载白名单失败')))
  } finally {
    whitelistLoading.value = false
  }
}

const handleTabChange = (name: string | number) => {
  if (name === 'whitelist') void loadWhitelist()
}

const openAddWhitelist = () => {
  whitelistForm.value = emptyWhitelistForm()
  whitelistError.value = ''
  whitelistVisible.value = true
}

const openEditWhitelist = (row: DispatchWhitelist) => {
  whitelistForm.value = whitelistToForm(row)
  whitelistError.value = ''
  whitelistVisible.value = true
}

const saveWhitelist = async () => {
  whitelistError.value = ''
  const validationKey = validateWhitelistForm(whitelistForm.value)
  if (validationKey) {
    whitelistError.value = t(validationKey)
    return
  }
  whitelistSaving.value = true
  try {
    const form = whitelistForm.value
    const payload = {
      deviceId: form.deviceId.trim(),
      addressPattern: form.addressPattern.trim(),
      dataType: form.dataType || '*',
      enabled: form.enabled,
      remark: form.remark.trim() || undefined,
    }
    if (form.id) {
      await updateWhitelist(form.id, payload)
    } else {
      await createWhitelist(payload)
    }
    whitelistVisible.value = false
    ElMessage.success(t('白名单已保存'))
    await loadWhitelist()
  } catch (error) {
    whitelistError.value = apiErrorMessage(error, t('保存白名单失败'))
  } finally {
    whitelistSaving.value = false
  }
}

const handleToggleWhitelist = async (row: DispatchWhitelist, enabled: boolean) => {
  try {
    const updated = await setWhitelistEnabled(row.id, enabled)
    const index = whitelist.value.findIndex((item) => item.id === row.id)
    if (index >= 0) whitelist.value.splice(index, 1, updated)
  } catch (error) {
    ElMessage.error(apiErrorMessage(error, t('更新白名单失败')))
    await loadWhitelist()
  }
}

const removeWhitelist = async (row: DispatchWhitelist) => {
  const ok = await confirmBox(
    t('确认删除白名单 {device} {pattern}？', { device: row.deviceId, pattern: row.addressPattern }),
    t('删除白名单'),
    t('删除'),
  )
  if (!ok) return
  try {
    await deleteWhitelist(row.id)
    ElMessage.success(t('白名单已删除'))
    await loadWhitelist()
  } catch (error) {
    ElMessage.error(apiErrorMessage(error, t('删除白名单失败')))
  }
}

onMounted(() => {
  void loadBatches()
})
</script>

<style scoped>
.dispatch-page .page-header {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 16px;
  margin-bottom: 16px;
}
.dispatch-page .page-title {
  display: flex;
  align-items: center;
  gap: 8px;
}
.dispatch-page .page-title h1 {
  margin: 0;
  font-size: 20px;
}
.dispatch-page .page-desc {
  margin: 6px 0 0;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.dispatch-page .filter-bar {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
}
.dialog-alert {
  margin-bottom: 12px;
}
.upload-row {
  margin-top: 6px;
  font-size: 12px;
}
.detail-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  margin-bottom: 12px;
}
.section-title {
  margin: 18px 0 8px;
  font-size: 14px;
}
.event-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.event-row {
  display: flex;
  align-items: baseline;
  gap: 8px;
  font-size: 12px;
  flex-wrap: wrap;
}
.event-meta,
.muted {
  color: var(--el-text-color-secondary);
}
.event-detail {
  color: var(--el-text-color-regular);
  word-break: break-all;
}
</style>
