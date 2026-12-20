<template>
  <section class="entity-section">
    <div class="entity-section__head">
      <span v-if="icon" class="entity-section__icon">
        <el-icon><component :is="icon" /></el-icon>
      </span>
      <div>
        <div class="entity-section__title">{{ title }}</div>
        <div v-if="description" class="entity-section__desc">{{ description }}</div>
      </div>
    </div>
    <div class="entity-section__body" :class="{ 'entity-section__body--flush': flush }">
      <slot />
    </div>
  </section>
</template>

<script setup lang="ts">
import type { Component } from 'vue'

withDefaults(defineProps<{
  title: string
  description?: string
  icon?: Component | string
  flush?: boolean
}>(), {
  description: '',
  icon: undefined,
  flush: false,
})
</script>
