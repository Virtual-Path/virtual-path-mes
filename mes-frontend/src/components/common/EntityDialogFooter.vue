<template>
  <div class="entity-dialog-footer">
    <span v-if="tip" class="entity-dialog-footer__tip">
      <el-icon><MagicStick /></el-icon>{{ tip }}
    </span>
    <div class="entity-dialog-footer__actions">
      <el-button :disabled="loading" @click="$emit('cancel')">{{ cancelText || t('取消') }}</el-button>
      <el-button type="primary" :loading="loading" :disabled="confirmDisabled" @click="$emit('confirm')">
        {{ confirmText || t('确定') }}
      </el-button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import { MagicStick } from '@element-plus/icons-vue'

withDefaults(defineProps<{
  tip?: string
  loading?: boolean
  confirmDisabled?: boolean
  cancelText?: string
  confirmText?: string
}>(), {
  tip: '',
  loading: false,
  confirmDisabled: false,
  cancelText: '',
  confirmText: '',
})

defineEmits<{
  (e: 'cancel'): void
  (e: 'confirm'): void
}>()

const { t } = useI18n()
</script>
