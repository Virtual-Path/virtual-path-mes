<template>
  <el-dialog
    :model-value="modelValue"
    :title="$t('方案 JSON')"
    width="840px"
    top="6vh"
    @update:model-value="onVisibleChange"
  >
    <div class="json-toolbar">
      <span class="meta-chip">{{ $t('方案 ID') }}: <b>{{ scenarioId || '-' }}</b></span>
      <el-button size="small" :disabled="!jsonText" @click="copyJson">
        <el-icon><CopyDocument /></el-icon>{{ $t('复制 JSON') }}
      </el-button>
    </div>
    <div v-if="loading" class="json-state">
      <el-icon class="is-loading"><Loading /></el-icon>
      <span>{{ $t('加载中...') }}</span>
    </div>
    <el-alert v-else-if="error" :title="error" type="error" :closable="false" show-icon />
    <pre v-else class="json-view">{{ jsonText || '-' }}</pre>
    <template #footer>
      <el-button @click="onVisibleChange(false)">{{ $t('关闭') }}</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { CopyDocument, Loading } from '@element-plus/icons-vue'
import { prettyJson } from './helpers'

const props = defineProps<{
  modelValue: boolean
  scenarioId?: string
  payload?: unknown
  loading?: boolean
  error?: string
}>()

const emit = defineEmits<{
  (event: 'update:modelValue', value: boolean): void
}>()

const { t } = useI18n()

const jsonText = computed(() => prettyJson(props.payload))

const onVisibleChange = (value: boolean) => {
  emit('update:modelValue', value)
}

const copyJson = async () => {
  try {
    if (!navigator.clipboard?.writeText) throw new Error('clipboard unavailable')
    await navigator.clipboard.writeText(jsonText.value)
    ElMessage.success(t('已复制 JSON'))
  } catch {
    ElMessage.error(t('复制失败'))
  }
}
</script>

<style scoped>
.json-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 12px;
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
.json-state {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 48px 0;
  color: var(--text-muted, #64748b);
  font-size: 13px;
}
.json-view {
  margin: 0;
  padding: 14px 16px;
  max-height: 62vh;
  overflow: auto;
  border-radius: 10px;
  border: 1px solid var(--border-light, #e5e7eb);
  background: var(--bg-hover, rgba(148, 163, 184, 0.08));
  color: var(--text-primary, #0f172a);
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12.5px;
  line-height: 1.6;
  white-space: pre;
  tab-size: 2;
}
</style>
