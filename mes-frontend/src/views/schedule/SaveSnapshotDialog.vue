<template>
  <el-dialog
    :model-value="modelValue"
    :title="$t('保存方案快照')"
    width="580px"
    :close-on-click-modal="false"
    @update:model-value="onVisibleChange"
  >
    <div class="snapshot-save-body">
      <p class="snapshot-hint">{{ $t('将当前排产方案对应仿真方案的快照保存到仿真场景，用于后续对比与回溯') }}</p>

      <el-alert v-if="loadError" type="error" :closable="false" show-icon data-testid="snapshot-load-error">
        <template #title>
          <span>{{ loadError }}</span>
          <el-button link type="primary" size="small" data-testid="snapshot-load-retry" @click="loadScenarios">
            {{ $t('重试') }}
          </el-button>
        </template>
      </el-alert>

      <el-form label-position="top" class="snapshot-save-form" @submit.prevent="handleSave">
        <el-form-item :label="$t('仿真方案')" required>
          <el-select
            v-model="scenarioId"
            class="snapshot-scenario-select"
            :loading="scenariosLoading"
            :placeholder="$t('请选择仿真方案')"
            style="width: 100%"
          >
            <el-option
              v-for="item in scenarios"
              :key="item.scenarioId"
              :label="`${item.name} (${item.scenarioId})`"
              :value="item.scenarioId"
            />
          </el-select>
          <div v-if="!scenariosLoading && !loadError && !scenarios.length" class="field-hint">
            {{ $t('暂无可选仿真方案') }}
          </div>
        </el-form-item>
        <el-form-item :label="$t('快照标签 / 备注')" required>
          <el-input
            v-model="label"
            type="textarea"
            :rows="3"
            maxlength="200"
            show-word-limit
            :placeholder="$t('请输入快照标签 / 备注')"
          />
        </el-form-item>
      </el-form>

      <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon data-testid="snapshot-save-error" />
      <el-alert v-if="created" type="success" :closable="false" show-icon data-testid="snapshot-save-success">
        <template #title>
          <span>{{ $t('快照已保存：{id}', { id: created.snapshotId }) }}</span>
        </template>
      </el-alert>
    </div>
    <template #footer>
      <el-button :disabled="saving" @click="onVisibleChange(false)">{{ $t('关闭') }}</el-button>
      <el-button type="primary" :loading="saving" data-testid="snapshot-save-submit" @click="handleSave">
        <el-icon><Camera /></el-icon>{{ $t('保存快照') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { Camera } from '@element-plus/icons-vue'
import { createSnapshot, listScenarios } from '@/api/scenario'
import type { ScenarioSummary, SnapshotSummary } from '@/api/scenario'
import { extractErrorMessage } from '@/views/scenario-workbench/helpers'

const props = withDefaults(
  defineProps<{
    modelValue: boolean
    defaultLabel?: string
  }>(),
  {
    defaultLabel: '',
  },
)

const emit = defineEmits<{
  (event: 'update:modelValue', value: boolean): void
  (event: 'created', snapshot: SnapshotSummary): void
}>()

const { t } = useI18n()

const scenarios = ref<ScenarioSummary[]>([])
const scenariosLoading = ref(false)
const loadError = ref('')
const scenarioId = ref('')
const label = ref('')
const saving = ref(false)
const error = ref('')
const created = ref<SnapshotSummary | null>(null)

const onVisibleChange = (value: boolean) => {
  emit('update:modelValue', value)
}

const loadScenarios = async () => {
  scenariosLoading.value = true
  loadError.value = ''
  try {
    const list = await listScenarios()
    scenarios.value = list
    if (!list.some((item) => item.scenarioId === scenarioId.value)) {
      scenarioId.value = list.length === 1 ? list[0].scenarioId : ''
    }
  } catch (err) {
    scenarios.value = []
    loadError.value = extractErrorMessage(err, t('加载仿真方案失败'))
  } finally {
    scenariosLoading.value = false
  }
}

const handleSave = async () => {
  error.value = ''
  created.value = null
  if (!scenarioId.value) {
    error.value = t('请选择仿真方案')
    return
  }
  const note = label.value.trim()
  if (!note) {
    error.value = t('请输入快照标签')
    return
  }
  saving.value = true
  try {
    const snapshot = await createSnapshot(scenarioId.value, note)
    created.value = snapshot
    ElMessage.success(t('快照已保存：{id}', { id: snapshot.snapshotId }))
    emit('created', snapshot)
  } catch (err) {
    error.value = extractErrorMessage(err, t('快照保存失败'))
    ElMessage.error(error.value)
  } finally {
    saving.value = false
  }
}

watch(
  () => props.modelValue,
  (visible) => {
    if (visible) {
      label.value = props.defaultLabel || ''
      error.value = ''
      created.value = null
      loadError.value = ''
      loadScenarios()
    }
  },
  { immediate: true },
)
</script>

<style scoped>
.snapshot-save-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.snapshot-hint {
  margin: 0;
  font-size: 12.5px;
  color: var(--text-muted, #64748b);
}
.snapshot-save-form {
  display: flex;
  flex-direction: column;
}
.field-hint {
  margin-top: 4px;
  font-size: 12px;
  color: var(--text-muted, #64748b);
}
</style>
