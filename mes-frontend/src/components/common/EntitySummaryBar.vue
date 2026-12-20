<template>
  <div class="entity-summary-bar">
    <div class="entity-summary-bar__main">
      <span class="entity-summary-bar__icon">
        <el-icon v-if="icon"><component :is="icon" /></el-icon>
      </span>
      <div>
        <div class="entity-summary-bar__title">{{ title }}</div>
        <div v-if="description" class="entity-summary-bar__desc">{{ description }}</div>
      </div>
    </div>
    <div v-if="$slots.badge" class="entity-summary-bar__tags">
      <slot name="badge" />
    </div>
  </div>
</template>

<script setup lang="ts">
import type { Component } from 'vue'

defineProps<{
  title: string
  description?: string
  icon?: Component | string
}>()
</script>
