<template>
  <div class="page-wrapper exceptions-page">
    <div class="page-header">
      <div class="header-left">
        <div class="page-title">
          <el-icon><Bell /></el-icon>
          <h1>{{ $t('异常分级') }}</h1>
        </div>
        <p class="page-desc">{{ $t('异常分级规则 → 自动处置 / 降级运行 / 人工介入 → AI 诊断建议 → 升级与解决闭环') }}</p>
      </div>
      <div class="header-actions">
        <el-button :loading="casesLoading || rulesLoading" @click="refreshActive"><el-icon><Refresh /></el-icon>{{ $t('刷新') }}</el-button>
        <el-button type="primary" data-testid="open-evaluate" @click="openEvaluate"><el-icon><VideoPlay /></el-icon>{{ $t('触发评估') }}</el-button>
      </div>
    </div>

    <el-tabs v-model="activeTab" @tab-change="handleTabChange">
      <el-tab-pane :label="$t('异常案例')" name="cases">
        <div class="filter-bar">
          <el-select v-model="statusFilter" clearable :placeholder="$t('全部状态')" style="width: 140px" @change="loadCases">
            <el-option v-for="s in EXCEPTION_CASE_STATUSES" :key="s" :label="$t(caseStatusLabelKey(s))" :value="s" />
          </el-select>
          <el-select v-model="levelFilter" clearable :placeholder="$t('全部级别')" style="width: 140px" @change="loadCases">
            <el-option v-for="l in EXCEPTION_LEVELS" :key="l" :label="$t(levelLabelKey(l))" :value="l" />
          </el-select>
          <el-button :loading="casesLoading" @click="loadCases"><el-icon><Refresh /></el-icon>{{ $t('刷新') }}</el-button>
        </div>
        <div v-if="degraded.length" class="degraded-bar" data-testid="degraded-list">
          <span class="muted">{{ $t('当前降级设备：') }}</span>
          <el-tag v-for="d in degraded" :key="d.deviceId" size="small" type="warning">{{ d.deviceId }}{{ d.title ? ` · ${d.title}` : '' }}</el-tag>
        </div>
        <div class="table-panel">
          <el-table v-loading="casesLoading" :data="cases" row-key="id" style="width: 100%" :empty-text="$t('暂无异常案例')" data-testid="cases-table">
            <el-table-column prop="id" :label="$t('案例 ID')" width="90" />
            <el-table-column prop="title" :label="$t('异常标题')" min-width="180" show-overflow-tooltip />
            <el-table-column :label="$t('来源')" width="90" align="center">
              <template #default="{ row }"><el-tag size="small" type="info">{{ $t(sourceTypeLabelKey(row.sourceType)) }}</el-tag></template>
            </el-table-column>
            <el-table-column :label="$t('设备')" width="120">
              <template #default="{ row }">{{ row.deviceId || '-' }}</template>
            </el-table-column>
            <el-table-column :label="$t('级别')" width="100" align="center">
              <template #default="{ row }"><el-tag size="small" :type="levelTagType(row.level)">{{ $t(levelLabelKey(row.level)) }}</el-tag></template>
            </el-table-column>
            <el-table-column :label="$t('动作')" width="100" align="center">
              <template #default="{ row }"><el-tag size="small" effect="plain" :type="levelTagType(row.action)">{{ $t(levelLabelKey(row.action)) }}</el-tag></template>
            </el-table-column>
            <el-table-column :label="$t('状态')" width="100" align="center">
              <template #default="{ row }"><el-tag size="small" :type="caseStatusTagType(row.status)">{{ $t(caseStatusLabelKey(row.status)) }}</el-tag></template>
            </el-table-column>
            <el-table-column :label="$t('创建时间')" min-width="160">
              <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
            </el-table-column>
            <el-table-column :label="$t('操作')" width="90" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" size="small" data-testid="open-case-detail" @click="openCaseDetail(row)">{{ $t('详情') }}</el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </el-tab-pane>

      <el-tab-pane :label="$t('异常规则')" name="rules">
        <div class="filter-bar">
          <el-button type="primary" data-testid="rule-add" @click="openCreateRule"><el-icon><Plus /></el-icon>{{ $t('新增规则') }}</el-button>
          <el-button :loading="rulesLoading" @click="loadRules"><el-icon><Refresh /></el-icon>{{ $t('刷新') }}</el-button>
        </div>
        <div class="table-panel">
          <el-table v-loading="rulesLoading" :data="rules" row-key="id" style="width: 100%" :empty-text="$t('暂无异常规则')" data-testid="rules-table">
            <el-table-column prop="name" :label="$t('规则名称')" min-width="180" show-overflow-tooltip />
            <el-table-column prop="priority" :label="$t('优先级')" width="80" align="center" />
            <el-table-column :label="$t('处置级别')" width="110" align="center">
              <template #default="{ row }"><el-tag size="small" :type="levelTagType(row.level)">{{ $t(levelLabelKey(row.level)) }}</el-tag></template>
            </el-table-column>
            <el-table-column :label="$t('启用')" width="80" align="center">
              <template #default="{ row }"><el-tag size="small" :type="row.enabled ? 'success' : 'info'">{{ row.enabled ? $t('是') : $t('否') }}</el-tag></template>
            </el-table-column>
            <el-table-column :label="$t('条件 JSON')" min-width="220" show-overflow-tooltip>
              <template #default="{ row }"><code class="json-cell">{{ compactJson(row.conditionJson) }}</code></template>
            </el-table-column>
            <el-table-column :label="$t('动作配置')" min-width="190" show-overflow-tooltip>
              <template #default="{ row }"><code class="json-cell">{{ compactJson(row.actionConfig) }}</code></template>
            </el-table-column>
            <el-table-column :label="$t('操作')" width="130" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" size="small" data-testid="rule-edit" @click="openEditRule(row)">{{ $t('编辑') }}</el-button>
                <el-button link type="danger" size="small" data-testid="rule-delete" @click="removeRule(row)">{{ $t('删除') }}</el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </el-tab-pane>
    </el-tabs>

    <!-- Rule create / edit dialog -->
    <el-dialog v-model="ruleVisible" :title="ruleForm.id ? $t('编辑异常规则') : $t('新增异常规则')" width="640px" :close-on-click-modal="false">
      <el-alert v-if="ruleError" :title="ruleError" type="error" show-icon :closable="false" data-testid="rule-form-error" class="dialog-alert" />
      <el-form label-width="100px">
        <el-form-item :label="$t('规则名称')" required>
          <el-input v-model="ruleForm.name" maxlength="200" data-testid="rule-name-input" />
        </el-form-item>
        <el-form-item :label="$t('优先级')">
          <el-input-number v-model="ruleForm.priority" :min="0" :max="1000000" :step="10" data-testid="rule-priority-input" />
        </el-form-item>
        <el-form-item :label="$t('处置级别')">
          <el-select v-model="ruleForm.level" style="width: 100%" data-testid="rule-level-select">
            <el-option v-for="l in EXCEPTION_LEVELS" :key="l" :label="`${$t(levelLabelKey(l))} (${l})`" :value="l" />
          </el-select>
        </el-form-item>
        <el-form-item :label="$t('启用')">
          <el-switch v-model="ruleForm.enabled" />
        </el-form-item>
        <el-form-item :label="$t('条件 JSON')" required>
          <el-input
            v-model="ruleForm.conditionJson"
            type="textarea"
            :rows="4"
            data-testid="rule-condition-input"
            :placeholder="RULE_CONDITION_PLACEHOLDER"
          />
        </el-form-item>
        <el-form-item :label="$t('动作配置')">
          <el-input v-model="ruleForm.actionConfig" type="textarea" :rows="3" data-testid="rule-action-input" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="ruleVisible = false">{{ $t('取消') }}</el-button>
        <el-button type="primary" :loading="ruleSaving" data-testid="rule-save" @click="saveRule">{{ $t('保存') }}</el-button>
      </template>
    </el-dialog>

    <!-- Evaluate dialog -->
    <el-dialog v-model="evaluateVisible" :title="$t('触发异常评估')" width="640px" :close-on-click-modal="false">
      <el-alert v-if="evaluateError" :title="evaluateError" type="error" show-icon :closable="false" data-testid="evaluate-error" class="dialog-alert" />
      <el-form label-width="100px">
        <el-form-item :label="$t('示例场景')">
          <el-select v-model="selectedPreset" clearable :placeholder="$t('选择示例自动填充表单')" style="width: 100%" @change="applyPreset">
            <el-option v-for="p in EVALUATE_PRESETS" :key="p.key" :label="$t(p.labelKey)" :value="p.key" />
          </el-select>
        </el-form-item>
        <el-form-item :label="$t('来源类型')">
          <el-select v-model="evaluateForm.sourceType" style="width: 100%">
            <el-option v-for="s in EXCEPTION_SOURCE_TYPES" :key="s" :label="`${$t(sourceTypeLabelKey(s))} (${s})`" :value="s" />
          </el-select>
        </el-form-item>
        <el-form-item :label="$t('异常标题')" required>
          <el-input v-model="evaluateForm.title" maxlength="255" data-testid="evaluate-title-input" />
        </el-form-item>
        <el-form-item :label="$t('设备 ID')">
          <el-input v-model="evaluateForm.deviceId" maxlength="64" />
        </el-form-item>
        <el-form-item :label="$t('来源 ID')">
          <el-input v-model="evaluateForm.sourceId" maxlength="128" />
        </el-form-item>
        <el-form-item :label="$t('异常事实')" required>
          <el-input v-model="evaluateForm.factsJson" type="textarea" :rows="5" data-testid="evaluate-facts-input" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="evaluateVisible = false">{{ $t('取消') }}</el-button>
        <el-button type="primary" :loading="evaluating" data-testid="evaluate-submit" @click="submitEvaluate">{{ $t('开始评估') }}</el-button>
      </template>
    </el-dialog>

    <!-- Case detail drawer -->
    <el-drawer v-model="caseVisible" :title="$t('异常案例详情')" size="56%">
      <div v-if="currentCase" class="case-detail" data-testid="case-detail">
        <div class="detail-actions">
          <el-button size="small" type="danger" :disabled="!caseFlags.canEscalate || acting" :loading="acting" data-testid="btn-escalate" @click="handleEscalate">{{ $t('升级处理') }}</el-button>
          <el-button size="small" type="success" :disabled="!caseFlags.canResolve || acting" :loading="acting" data-testid="btn-resolve" @click="handleResolve">{{ $t('标记解决') }}</el-button>
          <el-button size="small" :loading="detailLoading" @click="refreshCase"><el-icon><Refresh /></el-icon>{{ $t('刷新') }}</el-button>
        </div>
        <el-alert v-if="caseError" :title="caseError" type="error" show-icon :closable="false" data-testid="case-action-error" class="dialog-alert" />
        <el-descriptions :column="3" border size="small">
          <el-descriptions-item :label="$t('案例 ID')">{{ currentCase.id }}</el-descriptions-item>
          <el-descriptions-item :label="$t('异常标题')" :span="2">{{ currentCase.title }}</el-descriptions-item>
          <el-descriptions-item :label="$t('级别')">
            <el-tag size="small" :type="levelTagType(currentCase.level)">{{ $t(levelLabelKey(currentCase.level)) }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item :label="$t('动作')">
            <el-tag size="small" effect="plain" :type="levelTagType(currentCase.action)">{{ $t(levelLabelKey(currentCase.action)) }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item :label="$t('状态')">
            <el-tag size="small" :type="caseStatusTagType(currentCase.status)">{{ $t(caseStatusLabelKey(currentCase.status)) }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item :label="$t('来源')">{{ $t(sourceTypeLabelKey(currentCase.sourceType)) }}{{ currentCase.sourceId ? ` / ${currentCase.sourceId}` : '' }}</el-descriptions-item>
          <el-descriptions-item :label="$t('设备')">{{ currentCase.deviceId || '-' }}</el-descriptions-item>
          <el-descriptions-item :label="$t('命中规则')">{{ currentCase.ruleId ? `#${currentCase.ruleId}` : $t('默认策略') }}</el-descriptions-item>
          <el-descriptions-item :label="$t('处理人')">{{ currentCase.handledBy || '-' }}</el-descriptions-item>
          <el-descriptions-item :label="$t('处理时间')">{{ formatDateTime(currentCase.handledAt) }}</el-descriptions-item>
          <el-descriptions-item :label="$t('创建时间')">{{ formatDateTime(currentCase.createdAt) }}</el-descriptions-item>
          <el-descriptions-item :label="$t('详情')" :span="3">{{ currentCase.detail || '-' }}</el-descriptions-item>
        </el-descriptions>

        <h4 class="section-title">{{ $t('AI 诊断建议') }}</h4>
        <div class="ai-suggestion" data-testid="case-ai-suggestion">{{ currentCase.aiSuggestion || $t('暂无诊断建议') }}</div>

        <h4 class="section-title">{{ $t('异常事实') }}</h4>
        <pre class="facts-json" data-testid="case-facts">{{ prettyJson(currentCase.facts) }}</pre>
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Bell, Plus, Refresh, VideoPlay } from '@element-plus/icons-vue'
import {
  EXCEPTION_CASE_STATUSES,
  EXCEPTION_LEVELS,
  EXCEPTION_SOURCE_TYPES,
  apiErrorMessage,
  createExceptionRule,
  deleteExceptionRule,
  escalateExceptionCase,
  evaluateException,
  getExceptionCase,
  listDegradedDevices,
  listExceptionCases,
  listExceptionRules,
  resolveExceptionCase,
  updateExceptionRule,
} from '@/api/exceptions'
import type { DegradedDevice, ExceptionCase, ExceptionRule } from '@/api/exceptions'
import { useUserStore } from '@/stores/user'
import {
  EVALUATE_PRESETS,
  RULE_CONDITION_PLACEHOLDER,
  caseActions,
  caseStatusLabelKey,
  caseStatusTagType,
  compactJson,
  emptyEvaluateForm,
  emptyRuleForm,
  evaluatePayload,
  formatDateTime,
  levelLabelKey,
  levelTagType,
  prettyJson,
  ruleFormPayload,
  ruleToForm,
  sourceTypeLabelKey,
  validateEvaluateForm,
  validateRuleForm,
} from './helpers'
import type { EvaluateForm, RuleForm } from './helpers'

const { t } = useI18n()
const userStore = useUserStore()
const currentUsername = () => String(userStore.userInfo?.username || 'operator')

/* ==================== Tabs / shared ==================== */
const activeTab = ref('cases')

/* ==================== Rules ==================== */
const rules = ref<ExceptionRule[]>([])
const rulesLoading = ref(false)
const ruleVisible = ref(false)
const ruleSaving = ref(false)
const ruleError = ref('')
const ruleForm = ref<RuleForm>(emptyRuleForm())

const loadRules = async () => {
  rulesLoading.value = true
  try {
    rules.value = await listExceptionRules()
  } catch (error) {
    ElMessage.error(apiErrorMessage(error, t('加载异常规则失败')))
  } finally {
    rulesLoading.value = false
  }
}

const openCreateRule = () => {
  ruleForm.value = emptyRuleForm()
  ruleError.value = ''
  ruleVisible.value = true
}

const openEditRule = (row: ExceptionRule) => {
  ruleForm.value = ruleToForm(row)
  ruleError.value = ''
  ruleVisible.value = true
}

const saveRule = async () => {
  ruleError.value = ''
  const validationKey = validateRuleForm(ruleForm.value)
  if (validationKey) {
    ruleError.value = t(validationKey)
    return
  }
  ruleSaving.value = true
  try {
    const payload = ruleFormPayload(ruleForm.value)
    if (ruleForm.value.id) {
      await updateExceptionRule(ruleForm.value.id, payload)
    } else {
      await createExceptionRule(payload)
    }
    ruleVisible.value = false
    ElMessage.success(t('规则已保存'))
    await loadRules()
  } catch (error) {
    ruleError.value = apiErrorMessage(error, t('保存规则失败'))
  } finally {
    ruleSaving.value = false
  }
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

const removeRule = async (row: ExceptionRule) => {
  const ok = await confirmBox(t('确认删除规则“{name}”？', { name: row.name }), t('删除规则'), t('删除'))
  if (!ok) return
  try {
    await deleteExceptionRule(row.id)
    ElMessage.success(t('规则已删除'))
    await loadRules()
  } catch (error) {
    ElMessage.error(apiErrorMessage(error, t('删除规则失败')))
  }
}

/* ==================== Cases ==================== */
const cases = ref<ExceptionCase[]>([])
const casesLoading = ref(false)
const degraded = ref<DegradedDevice[]>([])
const statusFilter = ref('')
const levelFilter = ref('')

const caseVisible = ref(false)
const detailLoading = ref(false)
const acting = ref(false)
const caseError = ref('')
const currentCase = ref<ExceptionCase | null>(null)
const caseFlags = computed(() => caseActions(currentCase.value?.status))

const loadCases = async () => {
  casesLoading.value = true
  try {
    cases.value = await listExceptionCases({
      status: statusFilter.value || undefined,
      level: levelFilter.value || undefined,
    })
  } catch (error) {
    ElMessage.error(apiErrorMessage(error, t('加载异常案例失败')))
  } finally {
    casesLoading.value = false
  }
}

const loadDegraded = async () => {
  try {
    degraded.value = await listDegradedDevices()
  } catch {
    degraded.value = []
  }
}

const refreshActive = () => {
  if (activeTab.value === 'rules') {
    void loadRules()
  } else {
    void loadCases()
    void loadDegraded()
  }
}

const handleTabChange = (name: string | number) => {
  if (name === 'rules') {
    void loadRules()
  } else {
    void loadCases()
    void loadDegraded()
  }
}

const replaceCase = (updated: ExceptionCase) => {
  currentCase.value = updated
  const index = cases.value.findIndex((item) => item.id === updated.id)
  if (index >= 0) {
    cases.value.splice(index, 1, { ...cases.value[index], ...updated })
  } else {
    cases.value.unshift(updated)
  }
}

const refreshCase = async () => {
  if (!currentCase.value?.id) return
  detailLoading.value = true
  try {
    const detail = await getExceptionCase(currentCase.value.id)
    replaceCase(detail)
  } catch (error) {
    caseError.value = apiErrorMessage(error, t('加载案例详情失败'))
  } finally {
    detailLoading.value = false
  }
}

const openCaseDetail = async (row: ExceptionCase) => {
  caseError.value = ''
  currentCase.value = row
  caseVisible.value = true
  await refreshCase()
}

const handleEscalate = async () => {
  if (!currentCase.value) return
  const ok = await confirmBox(t('确认升级该异常案例并通知人工介入？'), t('升级处理'), t('升级'))
  if (!ok) return
  acting.value = true
  caseError.value = ''
  try {
    const updated = await escalateExceptionCase(currentCase.value.id, { handledBy: currentUsername() })
    replaceCase(updated)
    ElMessage.success(t('已升级'))
  } catch (error) {
    caseError.value = apiErrorMessage(error, t('升级失败'))
  } finally {
    acting.value = false
  }
}

const handleResolve = async () => {
  if (!currentCase.value) return
  const ok = await confirmBox(t('确认将该异常案例标记为已解决？'), t('标记解决'), t('解决'))
  if (!ok) return
  acting.value = true
  caseError.value = ''
  try {
    const updated = await resolveExceptionCase(currentCase.value.id, { handledBy: currentUsername() })
    replaceCase(updated)
    ElMessage.success(t('已解决'))
    await loadDegraded()
  } catch (error) {
    caseError.value = apiErrorMessage(error, t('解决失败'))
  } finally {
    acting.value = false
  }
}

/* ==================== Evaluate ==================== */
const evaluateVisible = ref(false)
const evaluating = ref(false)
const evaluateError = ref('')
const selectedPreset = ref('')
const evaluateForm = ref<EvaluateForm>(emptyEvaluateForm())

const openEvaluate = () => {
  evaluateForm.value = emptyEvaluateForm()
  evaluateError.value = ''
  selectedPreset.value = ''
  evaluateVisible.value = true
}

const applyPreset = (key: string) => {
  const preset = EVALUATE_PRESETS.find((item) => item.key === key)
  if (!preset) return
  evaluateForm.value = { ...preset.form }
}

const submitEvaluate = async () => {
  evaluateError.value = ''
  const validationKey = validateEvaluateForm(evaluateForm.value)
  if (validationKey) {
    evaluateError.value = t(validationKey)
    return
  }
  evaluating.value = true
  try {
    const created = await evaluateException(evaluatePayload(evaluateForm.value))
    evaluateVisible.value = false
    ElMessage.success(t('评估完成：{level}', { level: t(levelLabelKey(created.level)) }))
    activeTab.value = 'cases'
    await loadCases()
    await loadDegraded()
    currentCase.value = created
    caseError.value = ''
    caseVisible.value = true
  } catch (error) {
    evaluateError.value = apiErrorMessage(error, t('评估失败'))
  } finally {
    evaluating.value = false
  }
}

onMounted(() => {
  void loadCases()
  void loadDegraded()
})
</script>

<style scoped>
.exceptions-page .page-header {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 16px;
  margin-bottom: 16px;
}
.exceptions-page .page-title {
  display: flex;
  align-items: center;
  gap: 8px;
}
.exceptions-page .page-title h1 {
  margin: 0;
  font-size: 20px;
}
.exceptions-page .page-desc {
  margin: 6px 0 0;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.exceptions-page .filter-bar {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
}
.degraded-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 12px;
}
.dialog-alert {
  margin-bottom: 12px;
}
.json-cell {
  font-size: 12px;
  color: var(--el-text-color-regular);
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
.ai-suggestion {
  padding: 10px 12px;
  border-radius: 6px;
  background: var(--el-fill-color-light);
  border-left: 3px solid var(--el-color-primary);
  font-size: 13px;
  line-height: 1.6;
  white-space: pre-wrap;
}
.facts-json {
  margin: 0;
  padding: 10px 12px;
  border-radius: 6px;
  background: var(--el-fill-color-lighter);
  font-size: 12px;
  line-height: 1.5;
  overflow: auto;
}
.muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
