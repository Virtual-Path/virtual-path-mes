<template>
  <div class="barcode-scanner">
    <el-input
      v-model="manualValue"
      :placeholder="placeholder || $t('扫描或输入条码 / 二维码内容后回车')"
      clearable
      size="large"
      @keyup.enter="submitManual"
    >
      <template #prefix><el-icon><Search /></el-icon></template>
    </el-input>
    <el-button size="large" type="primary" :disabled="!cameraSupported" @click="openCamera">
      <el-icon><Camera /></el-icon>
      {{ $t('扫码') }}
    </el-button>

    <el-dialog v-model="cameraVisible" :title="$t('摄像头扫码')" width="520px" @closed="closeCamera">
      <div class="camera-box">
        <video ref="videoRef" playsinline muted style="width: 100%; border-radius: 10px; background: #000" />
        <p v-if="cameraError" class="camera-error">{{ cameraError }}</p>
        <p v-else class="camera-hint">{{ $t('将条码 / 二维码对准摄像头') }}</p>
      </div>
      <template #footer>
        <el-button @click="closeCamera">{{ $t('关闭') }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onBeforeUnmount } from 'vue'
import { Search, Camera } from '@element-plus/icons-vue'
import { useI18n } from 'vue-i18n'

const props = defineProps<{ placeholder?: string }>()
const emit = defineEmits<{ (e: 'scan', value: string): void }>()
const { t } = useI18n()
const manualValue = ref('')
const cameraVisible = ref(false)
const cameraError = ref('')
const videoRef = ref<HTMLVideoElement | null>(null)
let stream: MediaStream | null = null
let timer: number | null = null

const cameraSupported = computed(() => {
  return typeof navigator !== 'undefined' && !!navigator.mediaDevices?.getUserMedia
})

const submitManual = () => {
  const value = manualValue.value.trim()
  if (!value) return
  emit('scan', value)
  manualValue.value = ''
}

const openCamera = async () => {
  cameraError.value = ''
  if (!cameraSupported.value) {
    cameraError.value = t('当前浏览器不支持摄像头扫码，请使用扫码枪或手动输入')
    cameraVisible.value = true
    return
  }
  cameraVisible.value = true
  await startCamera()
}

const startCamera = async () => {
  try {
    stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' }, audio: false })
    if (videoRef.value) {
      videoRef.value.srcObject = stream
      await videoRef.value.play()
    }
    const Detector = (window as any).BarcodeDetector
    if (!Detector) {
      cameraError.value = t('当前浏览器不支持摄像头识别，请使用扫码枪或手动输入')
      return
    }
    const detector = new Detector({
      formats: ['qr_code', 'code_128', 'code_39', 'ean_13', 'data_matrix', 'itf'],
    })
    const tick = async () => {
      if (!cameraVisible.value || !videoRef.value) return
      try {
        const codes = await detector.detect(videoRef.value)
        if (codes?.length) {
          const raw = String(codes[0].rawValue || '').trim()
          if (raw) {
            emit('scan', raw)
            closeCamera()
            return
          }
        }
      } catch {
        // ignore frame errors
      }
      timer = window.setTimeout(tick, 300)
    }
    tick()
  } catch (e: any) {
    cameraError.value = e?.message || t('无法访问摄像头，请检查权限或使用扫码枪')
  }
}

const closeCamera = () => {
  cameraVisible.value = false
  if (timer) {
    clearTimeout(timer)
    timer = null
  }
  if (stream) {
    stream.getTracks().forEach(track => track.stop())
    stream = null
  }
  if (videoRef.value) {
    videoRef.value.srcObject = null
  }
}

onBeforeUnmount(closeCamera)
</script>

<style scoped>
.barcode-scanner { display: flex; gap: 8px; width: 100%; align-items: stretch; }
.barcode-scanner :deep(.el-input) { flex: 1; min-width: 0; }
.barcode-scanner :deep(.el-input__wrapper) { border-radius: 12px !important; background: var(--bg-input) !important; border-color: var(--border-color) !important; }
.barcode-scanner :deep(.el-button) { border-radius: 12px; min-height: 40px; }
.camera-box { display: flex; flex-direction: column; gap: 10px; }
.camera-hint { margin: 0; font-size: 13px; color: var(--text-tertiary); text-align: center; }
.camera-error { margin: 0; font-size: 13px; color: var(--danger); text-align: center; }
</style>
