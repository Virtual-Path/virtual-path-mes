<template>
  <div :class="variant === 'panel' ? 'table-panel' : 'table-wrapper'">
    <div v-if="showSkeleton" class="skeleton-wrap">
      <div v-for="i in normalizedRows" :key="i" class="skeleton-row">
        <el-skeleton animated>
          <template #template>
            <el-skeleton-item variant="rect" style="height: 44px; border-radius: 6px" />
          </template>
        </el-skeleton>
      </div>
    </div>
    <slot v-else />
    <slot name="footer" />
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'

const props = withDefaults(defineProps<{
  variant?: 'wrapper' | 'panel'
  loading?: boolean
  empty?: boolean
  skeletonRows?: number
}>(), {
  variant: 'wrapper',
  loading: false,
  empty: false,
  skeletonRows: 6,
})

const normalizedRows = computed(() => Math.min(Math.max(Math.floor(props.skeletonRows || 1), 1), 12))
const showSkeleton = computed(() => props.loading && props.empty)
</script>

<style scoped>
.skeleton-wrap { display: flex; flex-direction: column; gap: 8px; padding: 16px; }
</style>
