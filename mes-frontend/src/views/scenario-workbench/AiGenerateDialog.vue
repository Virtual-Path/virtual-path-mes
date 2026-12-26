<template>
  <el-dialog
    :model-value="modelValue"
    :title="$t('AI 方案生成')"
    width="920px"
    top="5vh"
    :close-on-click-modal="false"
    @update:model-value="onVisibleChange"
  >
    <div class="ai-body">
      <el-form label-position="top" class="ai-form" @submit.prevent="handleGenerate">
        <el-form-item :label="$t('生成目标')" required>
          <el-input
            v-model="form.goal"
            type="textarea"
            :rows="3"
            maxlength="500"
            show-word-limit
            :placeholder="$t('如：在两周内将日产能提升 20%，并降低瓶颈工位等待时间')"
          />
        </el-form-item>
        <p class="form-hint">{{ $t('描述产能目标、瓶颈或优化方向，AI 将生成多个候选方案并自动仿真评估') }}</p>
        <div class="ai-form-row">
          <el-form-item :label="$t('基准方案（可选）')" class="ai-form-base">
            <el-select v-model="form.baseScenarioId" clearable :placeholder="$t('不使用基准方案')" style="width: 100%">
              <el-option
                v-for="item in scenarios"
                :key="item.scenarioId"
                :label="`${item.name} (${item.scenarioId})`"
                :value="item.scenarioId"
              />
            </el-select>
          </el-form-item>
          <el-form-item :label="$t('候选数量')">
            <el-input-number v-model="form.variants" :min="1" :max="4" :step="1" step-strictly />
          </el-form-item>
          <el-form-item :label="$t('生成后保存快照')">
            <el-switch v-model="form.saveSnapshot" />
          </el-form-item>
        </div>
      </el-form>

      <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon />

      <div class="ai-submit">
        <el-button type="primary" :loading="generating" @click="handleGenerate">
          <el-icon><MagicStick /></el-icon>{{ generating ? $t('生成中，请稍候...') : $t('开始生成') }}
        </el-button>
      </div>

      <div v-if="result" class="ai-result">
        <div class="result-head">
          <div class="result-title">
            <el-icon><Trophy /></el-icon>
            <b>{{ $t('AI 生成结果') }}</b>
          </div>
          <div class="result-meta">
            <span v-if="result.runId" class="meta-chip">{{ $t('编排运行 ID') }}: <b>{{ result.runId }}</b></span>
            <span v-if="result.traceRef" class="meta-chip">{{ $t('追踪引用') }}: <b>{{ result.traceRef }}</b></span>
          </div>
        </div>

        <div class="result-approval">
          <div class="approval-status">
            <span class="approval-label">{{ $t('审批状态') }}:</span>
            <el-tag size="small" effect="dark" :type="result.approved ? 'success' : 'info'" data-testid="approval-badge">
              {{ result.approved ? $t('已批准') : $t('未批准') }}
            </el-tag>
            <span v-if="result.approved" class="approval-meta">
              <span>{{ $t('批准人') }}: <b data-testid="approval-by">{{ result.approvedBy || '-' }}</b></span>
              <span>{{ $t('批准时间') }}: <b data-testid="approval-at">{{ formatDateTime(result.approvedAt) }}</b></span>
            </span>
          </div>
          <el-button
            type="success"
            size="small"
            data-testid="approve-run"
            :loading="approving"
            :disabled="approving || !result.runId || result.approved === true"
            @click="handleApprove"
          >
            <el-icon><CircleCheck /></el-icon>{{ result.approved ? $t('已批准') : $t('批准') }}
          </el-button>
        </div>
        <el-alert v-if="approveError" :title="approveError" type="error" :closable="false" show-icon data-testid="approve-error" />

        <el-alert v-if="result.recommended" type="success" :closable="false" show-icon>
          <template #title>
            <span>{{ $t('推荐方案') }}: <b>{{ result.recommended }}</b></span>
          </template>
        </el-alert>

        <h4 class="section-title">{{ $t('候选方案（{n}）', { n: result.candidates.length }) }}</h4>
        <div v-if="result.candidates.length" class="candidate-grid">
          <div
            v-for="(candidate, index) in result.candidates"
            :key="`${candidate.scenarioId || 'candidate'}-${index}`"
            class="candidate-card"
            :class="{ recommended: candidate.recommended }"
            :data-scenario-id="candidate.scenarioId"
          >
            <div class="cand-head">
              <span class="cand-rank">#{{ candidate.rank ?? index + 1 }}</span>
              <span class="cand-id" :title="candidate.scenarioId">{{ candidate.scenarioId || '-' }}</span>
              <el-tag v-if="candidate.recommended" size="small" type="success" effect="dark">{{ $t('推荐') }}</el-tag>
              <el-tag size="small" :type="candidate.valid ? 'success' : 'danger'" effect="plain">
                {{ candidate.valid ? $t('通过校验') : $t('未通过校验') }}
              </el-tag>
            </div>
            <div class="cand-meta">
              <span>{{ $t('评分') }}: <b>{{ formatScore(candidate.score) }}</b></span>
              <span v-if="candidate.name" class="cand-name">{{ candidate.name }}</span>
              <span v-if="candidate.runId">{{ $t('运行 ID') }}: <b>{{ candidate.runId }}</b></span>
            </div>
            <KpiGrid :kpi="candidate.kpis" compact />
            <div v-if="candidate.violations.length" class="cand-violations">
              <div class="violations-title">{{ $t('违规项（{n}）', { n: candidate.violations.length }) }}</div>
              <ul>
                <li v-for="(violation, vIndex) in candidate.violations" :key="`${violation.code}-${vIndex}`">
                  <el-tag size="small" :type="severityTagType(violation.severity)">{{ $t(severityLabelKey(violation.severity)) }}</el-tag>
                  <span class="violation-code">{{ violation.code }}</span>
                  <span class="violation-msg">{{ violation.message }}</span>
                  <span v-if="violation.entityIds && violation.entityIds.length" class="violation-entities">
                    <el-tag v-for="entity in violation.entityIds" :key="entity" size="small" effect="plain">{{ entity }}</el-tag>
                  </span>
                  <span v-if="violation.fixHint" class="violation-hint">{{ violation.fixHint }}</span>
                </li>
              </ul>
            </div>
          </div>
        </div>
        <el-empty v-else :description="$t('暂无候选方案')" :image-size="64" />
      </div>
    </div>
    <template #footer>
      <el-button @click="onVisibleChange(false)">{{ $t('关闭') }}</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { CircleCheck, MagicStick, Trophy } from '@element-plus/icons-vue'
import { approveOrchestratorRun, generateScenario } from '@/api/scenario'
import type { OrchestratorResult, ScenarioSummary } from '@/api/scenario'
import KpiGrid from './KpiGrid.vue'
import { extractErrorMessage, formatDateTime, formatScore, severityLabelKey, severityTagType } from './helpers'

const props = withDefaults(
  defineProps<{
    modelValue: boolean
    scenarios?: ScenarioSummary[]
  }>(),
  {
    scenarios: () => [],
  },
)

const emit = defineEmits<{
  (event: 'update:modelValue', value: boolean): void
  (event: 'generated', result: OrchestratorResult): void
}>()

const { t } = useI18n()

const form = reactive({
  goal: '',
  baseScenarioId: '',
  variants: 2,
  saveSnapshot: true,
})

const generating = ref(false)
const error = ref('')
const result = ref<OrchestratorResult | null>(null)
const approving = ref(false)
const approveError = ref('')

const onVisibleChange = (value: boolean) => {
  emit('update:modelValue', value)
}

watch(
  () => props.modelValue,
  (visible) => {
    if (visible) {
      error.value = ''
      approveError.value = ''
    }
  },
)

const clampVariants = (value: unknown): number => {
  const numeric = Math.round(Number(value))
  if (!Number.isFinite(numeric)) return 1
  return Math.min(4, Math.max(1, numeric))
}

const handleGenerate = async () => {
  const goal = form.goal.trim()
  if (!goal) {
    error.value = t('请输入生成目标')
    return
  }
  generating.value = true
  error.value = ''
  approveError.value = ''
  try {
    const response = await generateScenario({
      goal,
      baseScenarioId: form.baseScenarioId || undefined,
      variants: clampVariants(form.variants),
      saveSnapshot: form.saveSnapshot,
    })
    result.value = response
    ElMessage.success(t('生成完成：共 {n} 个候选方案', { n: response.candidates.length }))
    emit('generated', response)
  } catch (err) {
    error.value = extractErrorMessage(err, t('生成失败'))
  } finally {
    generating.value = false
  }
}

/** Approve the current orchestration run after confirmation, then refresh its trace approval fields. */
const handleApprove = async () => {
  const current = result.value
  if (!current || !current.runId || current.approved === true || approving.value) return
  try {
    await ElMessageBox.confirm(
      t('确认批准编排运行 {runId}？批准后将记录审批人与批准时间。', { runId: current.runId }),
      t('批准运行'),
      {
        confirmButtonText: t('确认批准'),
        cancelButtonText: t('取消'),
        type: 'success',
      },
    )
  } catch {
    return
  }
  approving.value = true
  approveError.value = ''
  try {
    const approved = await approveOrchestratorRun(current.runId)
    if (result.value && result.value.runId === current.runId) {
      result.value = {
        ...result.value,
        approved: approved.approved,
        approvedAt: approved.approvedAt,
        approvedBy: approved.approvedBy,
        traceRef: approved.traceRef || result.value.traceRef,
        status: approved.status || result.value.status,
      }
    }
    ElMessage.success(t('方案运行已批准'))
  } catch (err) {
    approveError.value = extractErrorMessage(err, t('批准失败'))
    ElMessage.error(approveError.value)
  } finally {
    approving.value = false
  }
}
</script>

<style scoped>
.ai-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.form-hint {
  margin: -8px 0 12px;
  font-size: 12.5px;
  color: var(--text-muted, #64748b);
}
.ai-form-row {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  align-items: flex-start;
}
.ai-form-base {
  flex: 1 1 280px;
  min-width: 220px;
}
.ai-submit {
  display: flex;
  justify-content: flex-end;
}
.ai-result {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding-top: 12px;
  border-top: 1px solid var(--border-light, #e5e7eb);
}
.result-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
}
.result-title {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 14.5px;
  color: var(--text-primary, #0f172a);
}
.result-title .el-icon {
  color: var(--accent, #3b82f6);
}
.result-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.meta-chip {
  font-size: 12px;
  color: var(--text-muted, #64748b);
  background: var(--bg-hover, rgba(148, 163, 184, 0.12));
  border-radius: 999px;
  padding: 4px 10px;
}
.meta-chip b {
  color: var(--text-primary, #0f172a);
  font-weight: 600;
}
.result-approval {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px 12px;
  padding: 8px 10px;
  border-radius: 10px;
  border: 1px solid var(--border-light, #e5e7eb);
  background: var(--bg-hover, rgba(148, 163, 184, 0.08));
}
.approval-status {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px 10px;
  font-size: 12.5px;
  color: var(--text-muted, #64748b);
}
.approval-label {
  font-weight: 600;
  color: var(--text-secondary, #475569);
}
.approval-meta {
  display: inline-flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px 12px;
}
.approval-meta b {
  color: var(--text-primary, #0f172a);
  font-weight: 600;
}
.section-title {
  margin: 2px 0 0;
  font-size: 14px;
  font-weight: 600;
  color: var(--text-primary, #0f172a);
}
.candidate-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(360px, 1fr));
  gap: 12px;
}
.candidate-card {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 12px;
  border-radius: 12px;
  border: 1px solid var(--border-light, #e5e7eb);
  background: var(--bg-card, #fff);
  min-width: 0;
}
.candidate-card.recommended {
  border-color: var(--success, #16a34a);
  box-shadow: 0 0 0 2px rgba(22, 163, 74, 0.12);
}
.cand-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}
.cand-rank {
  font-size: 12px;
  font-weight: 700;
  color: var(--accent, #3b82f6);
  background: var(--bg-hover, rgba(59, 130, 246, 0.12));
  border-radius: 6px;
  padding: 2px 6px;
}
.cand-id {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 13px;
  font-weight: 700;
  color: var(--text-primary, #0f172a);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 190px;
  margin-right: auto;
}
.cand-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 14px;
  font-size: 12.5px;
  color: var(--text-muted, #64748b);
}
.cand-meta b {
  color: var(--text-primary, #0f172a);
  font-weight: 600;
}
.cand-name {
  color: var(--text-secondary, #475569);
}
.cand-violations {
  border-top: 1px dashed var(--border-light, #e5e7eb);
  padding-top: 8px;
}
.violations-title {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--text-secondary, #475569);
  margin-bottom: 6px;
}
.cand-violations ul {
  margin: 0;
  padding: 0;
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.cand-violations li {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
  line-height: 1.5;
}
.violation-code {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
  color: var(--text-primary, #0f172a);
}
.violation-msg {
  color: var(--text-secondary, #475569);
}
.violation-entities {
  display: inline-flex;
  flex-wrap: wrap;
  gap: 4px;
}
.violation-hint {
  flex-basis: 100%;
  color: var(--text-muted, #64748b);
  padding-left: 4px;
}
@media (max-width: 640px) {
  .candidate-grid {
    grid-template-columns: 1fr;
  }
}
</style>
