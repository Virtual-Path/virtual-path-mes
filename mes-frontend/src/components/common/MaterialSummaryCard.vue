<template>
  <div v-if="material" class="material-option-card">
    <span class="cell-code">{{ material.materialCode }}</span>
    <strong>{{ material.materialName }}</strong>
    <span class="material-option-card__meta">
      <span v-if="typeLabel">{{ $t('物料类型') }}: {{ typeLabel }}</span>
      <span>{{ $t('单位') }}: {{ material.unit || '-' }}</span>
      <span v-if="material.spec">{{ $t('规格') }}: {{ material.spec }}</span>
    </span>
  </div>
</template>

<script setup lang="ts">
defineProps<{
  material?: Record<string, any> | null
  typeLabel?: string
}>()
</script>

<style scoped>
.cell-code {
  font-family: 'SF Mono', Consolas, monospace;
  color: var(--accent);
  font-weight: 600;
  font-size: 12.5px;
  letter-spacing: 0.2px;
  padding: 3px 8px;
  border-radius: 7px;
  background: var(--accent-light);
  border: 1px solid rgba(59, 130, 246, 0.2);
  display: inline-block;
  white-space: nowrap;
}
</style>
