<template>
  <div class="kpi-grid" :class="{ compact }">
    <div v-for="entry in entries" :key="entry.key" class="kpi-item" :title="entry.key">
      <span class="kpi-label">{{ $t(kpiLabelKey(entry.key)) }}</span>
      <span class="kpi-value">{{ entry.formatted }}</span>
    </div>
    <div v-if="!entries.length" class="kpi-empty">{{ $t('暂无 KPI 数据') }}</div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { kpiEntries } from '@/api/scenario'
import type { SimKpi } from '@/api/scenario'
import { kpiLabelKey } from './helpers'

const props = withDefaults(
  defineProps<{
    kpi?: SimKpi | Record<string, unknown> | null
    compact?: boolean
  }>(),
  {
    kpi: null,
    compact: false,
  },
)

const entries = computed(() => kpiEntries(props.kpi || {}))
</script>

<style scoped>
.kpi-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(170px, 1fr));
  gap: 10px;
}
.kpi-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 10px 12px;
  border: 1px solid var(--border-light, #e5e7eb);
  border-radius: 10px;
  background: var(--bg-hover, rgba(148, 163, 184, 0.08));
  min-width: 0;
}
.kpi-label {
  font-size: 12px;
  color: var(--text-muted, #64748b);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.kpi-value {
  font-size: 18px;
  font-weight: 700;
  color: var(--text-primary, #0f172a);
  font-variant-numeric: tabular-nums;
  word-break: break-all;
}
.kpi-grid.compact {
  grid-template-columns: repeat(auto-fill, minmax(120px, 1fr));
  gap: 8px;
}
.kpi-grid.compact .kpi-item {
  padding: 6px 8px;
  border-radius: 8px;
}
.kpi-grid.compact .kpi-value {
  font-size: 14px;
}
.kpi-empty {
  grid-column: 1 / -1;
  font-size: 13px;
  color: var(--text-muted, #64748b);
  padding: 8px 0;
}
</style>
