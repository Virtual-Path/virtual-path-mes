<template>
  <el-dialog
    :model-value="modelValue"
    :title="$t('方案对比')"
    width="980px"
    top="5vh"
    @update:model-value="onVisibleChange"
  >
    <div v-if="comparison && runs.length" class="compare-body">
      <div class="compare-runs">
        <span v-if="runs[0]" class="meta-chip base-chip">{{ $t('基准') }}: <b>{{ runTitle(runs[0]) }}</b></span>
        <span v-for="run in runs.slice(1)" :key="run.runId" class="meta-chip">
          <b>{{ runTitle(run) }}</b><template v-if="run.scenarioId"> · {{ run.scenarioId }}</template>
        </span>
      </div>

      <h4 class="section-title">{{ $t('KPI 对比') }}</h4>
      <el-table v-if="rows.length" :data="rows" size="small" border row-key="key" class="compare-table" style="width: 100%">
        <el-table-column :label="$t('指标')" min-width="160" fixed>
          <template #default="{ row }">
            <div class="metric-cell">
              <span class="metric-label">{{ $t(kpiLabelKey(row.key)) }}</span>
              <span v-if="kpiLabelKey(row.key) !== row.key" class="metric-key">{{ row.key }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column v-for="(run, runIndex) in runs" :key="run.runId || runIndex" :label="run.runId || `#${runIndex + 1}`">
          <el-table-column :label="runIndex === 0 ? $t('基准值') : $t('数值')" min-width="100" align="right">
            <template #default="{ row }">
              <span class="metric-value">{{ row.values[runIndex] ? row.values[runIndex].formatted : '-' }}</span>
            </template>
          </el-table-column>
          <el-table-column v-if="runIndex > 0" :label="$t('较基准变化')" min-width="160" align="right">
            <template #default="{ row }">
              <span class="delta" :class="deltaClass(row.deltas[runIndex])">
                <template v-if="row.deltas[runIndex] && row.deltas[runIndex].direction !== 'none'">
                  <span class="delta-abs">{{ deltaArrow(row.deltas[runIndex]) }} {{ formatDeltaAbsolute(row.deltas[runIndex].absolute) }}</span>
                  <span v-if="row.deltas[runIndex].percent !== null" class="delta-pct">({{ formatDeltaPercent(row.deltas[runIndex].percent) }})</span>
                </template>
                <template v-else>-</template>
              </span>
            </template>
          </el-table-column>
        </el-table-column>
      </el-table>
      <el-empty v-else :description="$t('对比数据为空')" :image-size="64" />

      <template v-if="stations.length">
        <h4 class="section-title">{{ $t('工位利用率对比') }}</h4>
        <el-table :data="stations" size="small" border row-key="stationId" style="width: 100%">
          <el-table-column :label="$t('工位')" min-width="160">
            <template #default="{ row }">
              <b>{{ row.stationId }}</b><span v-if="row.name" class="station-name"> · {{ row.name }}</span>
            </template>
          </el-table-column>
          <el-table-column v-for="(run, runIndex) in runs" :key="run.runId || runIndex" :label="run.runId || `#${runIndex + 1}`" min-width="110" align="right">
            <template #default="{ row }">
              <span class="metric-value">{{ stationValue(row, runIndex) }}</span>
            </template>
          </el-table-column>
        </el-table>
      </template>
    </div>
    <el-empty v-else :description="$t('对比数据为空')" :image-size="64" />
    <template #footer>
      <el-button @click="onVisibleChange(false)">{{ $t('关闭') }}</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import {
  computeComparisonRows,
  formatDeltaAbsolute,
  formatDeltaPercent,
  formatKpiValue,
} from '@/api/scenario'
import type { ComparisonDelta, ComparisonResult, ComparisonRun, StationUtilization } from '@/api/scenario'
import { kpiLabelKey } from './helpers'

const props = withDefaults(
  defineProps<{
    modelValue: boolean
    comparison?: ComparisonResult | null
  }>(),
  {
    comparison: null,
  },
)

const emit = defineEmits<{
  (event: 'update:modelValue', value: boolean): void
}>()

const runs = computed<ComparisonRun[]>(() => props.comparison?.runs || [])
const stations = computed<StationUtilization[]>(() => props.comparison?.stations || [])
const rows = computed(() =>
  computeComparisonRows(runs.value.map((run) => ({ runId: run.runId, kpis: run.kpis }))),
)

const onVisibleChange = (value: boolean) => {
  emit('update:modelValue', value)
}

const runTitle = (run: ComparisonRun): string => (run.label ? `${run.label} (${run.runId})` : run.runId || '-')

const deltaClass = (delta: ComparisonDelta | null | undefined): string => {
  if (!delta || delta.direction === 'none') return 'delta--none'
  return `delta--${delta.direction}`
}

const deltaArrow = (delta: ComparisonDelta | null | undefined): string => {
  if (!delta) return ''
  if (delta.direction === 'up') return '↑'
  if (delta.direction === 'down') return '↓'
  if (delta.direction === 'flat') return '='
  return ''
}

const stationValue = (station: StationUtilization, runIndex: number): string => {
  const value = station.values?.[runIndex]
  return value === null || value === undefined ? '-' : formatKpiValue(value)
}
</script>

<style scoped>
.compare-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.compare-runs {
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
.base-chip {
  background: rgba(59, 130, 246, 0.12);
  color: var(--accent, #3b82f6);
}
.base-chip b {
  color: var(--accent, #3b82f6);
}
.section-title {
  margin: 4px 0 0;
  font-size: 14px;
  font-weight: 600;
  color: var(--text-primary, #0f172a);
}
.metric-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}
.metric-label {
  font-weight: 600;
  color: var(--text-primary, #0f172a);
  word-break: break-word;
}
.metric-key {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 11.5px;
  color: var(--text-muted, #64748b);
  word-break: break-all;
}
.metric-value {
  font-variant-numeric: tabular-nums;
  color: var(--text-primary, #0f172a);
}
.station-name {
  color: var(--text-muted, #64748b);
  font-weight: 400;
}
.delta {
  display: inline-flex;
  align-items: baseline;
  justify-content: flex-end;
  gap: 4px;
  flex-wrap: wrap;
  font-variant-numeric: tabular-nums;
  font-weight: 600;
}
.delta-abs {
  white-space: nowrap;
}
.delta-pct {
  font-weight: 500;
  font-size: 12px;
  opacity: 0.9;
  white-space: nowrap;
}
.delta--up {
  color: var(--success, #16a34a);
}
.delta--down {
  color: var(--danger, #dc2626);
}
.delta--flat,
.delta--none {
  color: var(--text-muted, #64748b);
}
</style>
