<template>
  <el-dialog
    :model-value="modelValue"
    :title="$t('仿真结果')"
    width="780px"
    top="8vh"
    @update:model-value="onVisibleChange"
  >
    <div v-if="run" class="run-result">
      <div class="meta-grid">
        <div class="meta-item">
          <span class="meta-label">{{ $t('运行 ID') }}</span>
          <span class="meta-value cell-code">{{ run.runId || '-' }}</span>
        </div>
        <div class="meta-item">
          <span class="meta-label">{{ $t('所属方案') }}</span>
          <span class="meta-value">{{ run.scenarioId || '-' }}</span>
        </div>
        <div class="meta-item">
          <span class="meta-label">{{ $t('状态') }}</span>
          <span class="meta-value">
            <el-tag size="small" :type="statusTagType(run.status)">{{ run.status || '-' }}</el-tag>
          </span>
        </div>
        <div class="meta-item">
          <span class="meta-label">{{ $t('种子') }}</span>
          <span class="meta-value">{{ seedsText }}</span>
        </div>
        <div class="meta-item">
          <span class="meta-label">{{ $t('创建时间') }}</span>
          <span class="meta-value">{{ formatDateTime(run.createdAt) }}</span>
        </div>
      </div>

      <h4 class="section-title">{{ $t('KPI 指标') }}</h4>
      <KpiGrid :kpi="primaryKpi" />

      <template v-if="run.eventLogRefs && run.eventLogRefs.length">
        <h4 class="section-title">{{ $t('事件日志引用') }}</h4>
        <ul class="log-refs">
          <li v-for="ref in run.eventLogRefs" :key="ref"><code>{{ ref }}</code></li>
        </ul>
      </template>
    </div>
    <el-empty v-else :description="$t('暂无数据')" :image-size="64" />
    <template #footer>
      <el-button @click="onVisibleChange(false)">{{ $t('关闭') }}</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { SimRun } from '@/api/scenario'
import KpiGrid from './KpiGrid.vue'
import { formatDateTime, mergedRunKpi, statusTagType } from './helpers'

const props = withDefaults(
  defineProps<{
    modelValue: boolean
    run?: SimRun | null
  }>(),
  {
    run: null,
  },
)

const emit = defineEmits<{
  (event: 'update:modelValue', value: boolean): void
}>()

const primaryKpi = computed(() => mergedRunKpi(props.run))
const seedsText = computed(() => (props.run?.seeds?.length ? props.run.seeds.join(', ') : '-'))

const onVisibleChange = (value: boolean) => {
  emit('update:modelValue', value)
}
</script>

<style scoped>
.run-result {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.meta-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(180px, 1fr));
  gap: 10px 16px;
}
.meta-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}
.meta-label {
  font-size: 12px;
  color: var(--text-muted, #64748b);
}
.meta-value {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--text-primary, #0f172a);
  word-break: break-all;
}
.cell-code {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
}
.section-title {
  margin: 2px 0 0;
  font-size: 14px;
  font-weight: 600;
  color: var(--text-primary, #0f172a);
}
.log-refs {
  margin: 0;
  padding-left: 18px;
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 12.5px;
  color: var(--text-secondary, #475569);
}
.log-refs code {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  word-break: break-all;
}
</style>
