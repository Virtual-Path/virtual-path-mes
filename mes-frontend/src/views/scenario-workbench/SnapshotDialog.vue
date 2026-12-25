<template>
  <el-dialog
    :model-value="modelValue"
    :title="$t('场景快照')"
    width="740px"
    @update:model-value="onVisibleChange"
  >
    <div class="snapshot-body">
      <div class="snapshot-meta">
        <span class="meta-chip">{{ $t('方案 ID') }}: <b>{{ scenarioId || '-' }}</b></span>
        <span v-if="scenarioName" class="meta-chip">{{ scenarioName }}</span>
      </div>

      <div class="snapshot-form">
        <el-input
          v-model="label"
          :placeholder="$t('请输入快照标签')"
          maxlength="80"
          clearable
          @keyup.enter="handleCreate"
        />
        <el-button type="primary" :loading="creating" :disabled="!scenarioId" @click="handleCreate">
          <el-icon><Camera /></el-icon>{{ $t('创建快照') }}
        </el-button>
      </div>

      <div v-if="loadError" class="inline-error">
        <span>{{ loadError }}</span>
        <el-button link type="primary" @click="loadSnapshots">{{ $t('重试') }}</el-button>
      </div>

      <el-table v-loading="loading" :data="snapshots" row-key="snapshotId" size="small" border :empty-text="$t('暂无快照')" style="width: 100%">
        <el-table-column :label="$t('快照 ID')" min-width="170">
          <template #default="{ row }"><span class="cell-code">{{ row.snapshotId }}</span></template>
        </el-table-column>
        <el-table-column :label="$t('标签')" min-width="180">
          <template #default="{ row }">{{ row.label || '-' }}</template>
        </el-table-column>
        <el-table-column :label="$t('创建时间')" min-width="150">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
      </el-table>
    </div>
    <template #footer>
      <el-button @click="onVisibleChange(false)">{{ $t('关闭') }}</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { Camera } from '@element-plus/icons-vue'
import { createSnapshot, listSnapshots } from '@/api/scenario'
import type { SnapshotSummary } from '@/api/scenario'
import { extractErrorMessage, formatDateTime } from './helpers'

const props = withDefaults(
  defineProps<{
    modelValue: boolean
    scenarioId: string
    scenarioName?: string
  }>(),
  {
    scenarioName: '',
  },
)

const emit = defineEmits<{
  (event: 'update:modelValue', value: boolean): void
  (event: 'created', snapshot: SnapshotSummary): void
}>()

const { t } = useI18n()

const snapshots = ref<SnapshotSummary[]>([])
const loading = ref(false)
const loadError = ref('')
const label = ref('')
const creating = ref(false)

const onVisibleChange = (value: boolean) => {
  emit('update:modelValue', value)
}

const loadSnapshots = async () => {
  if (!props.scenarioId) {
    snapshots.value = []
    return
  }
  loading.value = true
  loadError.value = ''
  try {
    snapshots.value = await listSnapshots(props.scenarioId)
  } catch (error) {
    snapshots.value = []
    loadError.value = extractErrorMessage(error, t('加载快照失败'))
  } finally {
    loading.value = false
  }
}

const handleCreate = async () => {
  const value = label.value.trim()
  if (!value) {
    ElMessage.warning(t('请输入快照标签'))
    return
  }
  if (!props.scenarioId) return
  creating.value = true
  loadError.value = ''
  try {
    const created = await createSnapshot(props.scenarioId, value)
    ElMessage.success(t('快照创建成功'))
    label.value = ''
    emit('created', created)
    await loadSnapshots()
  } catch (error) {
    ElMessage.error(extractErrorMessage(error, t('快照创建失败')))
  } finally {
    creating.value = false
  }
}

watch(
  () => props.modelValue,
  (visible) => {
    if (visible) {
      label.value = ''
      loadError.value = ''
      loadSnapshots()
    }
  },
  { immediate: true },
)
</script>

<style scoped>
.snapshot-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.snapshot-meta {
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
.snapshot-form {
  display: flex;
  gap: 10px;
  align-items: center;
}
.inline-error {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 8px 12px;
  border-radius: 8px;
  background: var(--danger-light, rgba(239, 68, 68, 0.1));
  color: var(--danger, #dc2626);
  font-size: 13px;
}
.cell-code {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
}
</style>
