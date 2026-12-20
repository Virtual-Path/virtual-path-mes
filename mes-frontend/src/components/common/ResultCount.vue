<template>
  <i18n-t :keypath="labelKey" tag="span" class="result-count">
    <template #n><b>{{ count }}</b></template>
  </i18n-t>
</template>

<script setup lang="ts">
defineProps<{
  count: number
  labelKey: string
}>()
</script>
