<template>
  <div class="entity-ai-check" :class="{ 'has-result': !!result }">
    <div class="entity-ai-check__head">
      <div class="entity-ai-check__intro">
        <span class="entity-ai-check__icon"><el-icon><MagicStick /></el-icon></span>
        <div>
          <div class="entity-ai-check__title">{{ $t('AI 输入检查') }}</div>
          <div class="entity-ai-check__desc">{{ $t('保存前检查必填项、格式、取值范围与字段一致性') }}</div>
        </div>
      </div>
      <el-button class="entity-ai-check__btn" :loading="loading" @click="runCheck">
        <el-icon v-if="!loading"><MagicStick /></el-icon>
        {{ loading ? $t('AI 检查中...') : (result ? $t('重新检查') : $t('AI 检查')) }}
      </el-button>
    </div>

    <div v-if="result" class="entity-ai-check__result" :class="`is-${result.status}`">
      <div class="entity-ai-check__overview">
        <div class="entity-ai-check__score" :class="`is-${result.status}`">
          <strong>{{ result.score }}</strong><span>{{ $t('准确度') }}</span>
        </div>
        <div class="entity-ai-check__summary">
          <div class="entity-ai-check__summary-title">{{ statusTitle }}</div>
          <div class="entity-ai-check__summary-desc">{{ result.summary }}</div>
        </div>
        <el-tag class="entity-ai-check__source" size="small" effect="plain" :type="sourceTagType">{{ sourceLabel }}</el-tag>
      </div>

      <ul v-if="result.issues.length" class="entity-ai-check__issues">
        <li v-for="(issue, idx) in result.issues" :key="idx" class="entity-ai-issue" :class="`is-${issue.level}`">
          <span class="entity-ai-issue__badge">{{ levelLabel(issue.level) }}</span>
          <div class="entity-ai-issue__body">
            <div class="entity-ai-issue__message">{{ issue.message }}</div>
            <div v-if="issue.suggestion" class="entity-ai-issue__suggestion">{{ $t('建议') }}：{{ issue.suggestion }}</div>
          </div>
        </li>
      </ul>
      <div v-else class="entity-ai-check__clean">
        <el-icon><CircleCheck /></el-icon>{{ $t('未发现明显问题') }}
      </div>

      <div v-if="result.ai_review" class="entity-ai-review">
        <div class="entity-ai-review__label"><el-icon><MagicStick /></el-icon>{{ $t('AI 综合建议') }}</div>
        <p>{{ result.ai_review }}</p>
      </div>
      <div v-if="fallbackNote" class="entity-ai-check__fallback">{{ fallbackNote }}</div>
    </div>
    <div v-else-if="errorNote" class="entity-ai-check__fallback">{{ errorNote }}</div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { checkFormWithAi } from '@/api/formCheck'
import { currentLocale } from '@/i18n'
import {
  normalizeFormCheckResult,
  runLocalFormCheck,
  type FormCheckIssue,
  type FormCheckResult,
} from '@/utils/formCheck'

const props = defineProps<{
  entityType: string
  payload: Record<string, any>
  context?: Record<string, any>
}>()

const { t } = useI18n()
const loading = ref(false)
const result = ref<FormCheckResult | null>(null)
const fallbackNote = ref('')
const errorNote = ref('')
let requestSeq = 0

const statusTitle = computed(() => {
  const map: Record<string, string> = {
    pass: t('AI 检查通过'),
    warning: t('发现可优化项'),
    error: t('发现输入错误'),
  }
  return result.value ? map[result.value.status] || t('AI 检查完成') : ''
})
const sourceLabel = computed(() => {
  if (result.value?.source === 'local') return t('本地规则检查')
  if (result.value?.llm_used) return t('AI + 规则检查')
  return t('规则检查')
})
const sourceTagType = computed<'success' | 'primary' | 'info' | 'warning' | 'danger'>(() => {
  if (result.value?.source === 'local') return 'info'
  return result.value?.llm_used ? 'primary' : 'success'
})

function levelLabel(level: FormCheckIssue['level']) {
  const map: Record<string, string> = { error: t('错误'), warning: t('提醒'), info: t('提示') }
  return map[level] || level
}

function cleanPayload(value: Record<string, any> | undefined): Record<string, any> {
  try {
    return JSON.parse(JSON.stringify(value || {}))
  } catch {
    return {}
  }
}

async function runCheck() {
  if (loading.value) return
  loading.value = true
  fallbackNote.value = ''
  errorNote.value = ''
  const seq = ++requestSeq
  try {
    const raw = await checkFormWithAi({
      entity_type: props.entityType,
      data: cleanPayload(props.payload),
      context: cleanPayload(props.context),
      locale: currentLocale(),
    })
    if (seq !== requestSeq) return
    const normalized = normalizeFormCheckResult(raw)
    if (!normalized.success) throw new Error('form check failed')
    result.value = normalized
  } catch {
    if (seq !== requestSeq) return
    result.value = runLocalFormCheck(props.entityType, props.payload || {}, props.context || {})
    fallbackNote.value = t('AI 服务暂不可用，已使用本地规则完成检查')
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

function reset() {
  requestSeq += 1
  loading.value = false
  result.value = null
  fallbackNote.value = ''
  errorNote.value = ''
}

watch(
  () => props.payload,
  () => {
    if (result.value) {
      result.value = null
      fallbackNote.value = ''
    }
    errorNote.value = ''
  },
  { deep: true },
)

defineExpose({ runCheck, reset })
</script>
