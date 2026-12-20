<template>
  <div class="page-header">
    <div class="header-left">
      <div class="page-title">
        <el-icon v-if="icon"><component :is="icon" /></el-icon>
        <h1>{{ title }}</h1>
      </div>
      <p v-if="description" class="page-desc">{{ description }}</p>
    </div>
    <div v-if="$slots.actions" class="header-actions">
      <slot name="actions" />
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
