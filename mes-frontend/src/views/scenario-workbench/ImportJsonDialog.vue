<template>
  <el-dialog
    :model-value="modelValue"
    :title="$t('导入方案 JSON')"
    width="720px"
    top="6vh"
    :close-on-click-modal="false"
    @update:model-value="onVisibleChange"
  >
    <div class="import-body">
      <div class="import-toolbar">
        <el-button size="small" @click="chooseFile">
          <el-icon><Upload /></el-icon>{{ $t('选择 .json 文件') }}
        </el-button>
        <input ref="fileInput" class="hidden-file" type="file" accept=".json,application/json" @change="handleFileChange" />
        <span v-if="fileName" class="file-name">{{ fileName }}</span>
      </div>
      <el-input
        v-model="text"
        type="textarea"
        :rows="14"
        resize="vertical"
        spellcheck="false"
        :placeholder="$t('粘贴方案 JSON，或选择 .json 文件')"
        class="import-textarea"
      />
      <p v-if="error" class="form-error">{{ error }}</p>
    </div>
    <template #footer>
      <el-button @click="onVisibleChange(false)">{{ $t('取消') }}</el-button>
      <el-button type="primary" :loading="submitting" @click="handleSubmit">
        <el-icon><Upload /></el-icon>{{ $t('导入') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { Upload } from '@element-plus/icons-vue'
import { createScenario } from '@/api/scenario'
import type { ScenarioDetail } from '@/api/scenario'
import { extractErrorMessage, parseScenarioJsonInput } from './helpers'

const props = defineProps<{
  modelValue: boolean
}>()

const emit = defineEmits<{
  (event: 'update:modelValue', value: boolean): void
  (event: 'created', scenario: ScenarioDetail): void
}>()

const { t } = useI18n()

const text = ref('')
const error = ref('')
const fileName = ref('')
const submitting = ref(false)
const fileInput = ref<HTMLInputElement | null>(null)

const onVisibleChange = (value: boolean) => {
  emit('update:modelValue', value)
}

const chooseFile = () => {
  fileInput.value?.click()
}

const readFileText = (file: File): Promise<string> =>
  new Promise((resolve, reject) => {
    if (typeof file.text === 'function') {
      file.text().then(resolve).catch(reject)
      return
    }
    const reader = new FileReader()
    reader.onload = () => resolve(String(reader.result ?? ''))
    reader.onerror = () => reject(reader.error || new Error('read failed'))
    reader.readAsText(file)
  })

const handleFileChange = async (event: Event) => {
  const input = event.target as HTMLInputElement
  const file = input.files && input.files[0]
  if (!file) return
  try {
    text.value = await readFileText(file)
    fileName.value = file.name
    error.value = ''
  } catch {
    error.value = t('文件读取失败')
  } finally {
    input.value = ''
  }
}

const handleSubmit = async () => {
  const parsed = parseScenarioJsonInput(text.value)
  if (!parsed.ok) {
    if (parsed.kind === 'empty') error.value = t('请输入方案 JSON')
    else if (parsed.kind === 'not-object') error.value = t('方案 JSON 必须是对象')
    else error.value = t('JSON 格式错误：{message}', { message: parsed.detail || '' })
    return
  }
  submitting.value = true
  error.value = ''
  try {
    const created = await createScenario(parsed.value)
    ElMessage.success(t('方案已导入：{id}', { id: created.scenarioId }))
    emit('created', created)
    onVisibleChange(false)
  } catch (err) {
    error.value = extractErrorMessage(err, t('导入失败'))
  } finally {
    submitting.value = false
  }
}

watch(
  () => props.modelValue,
  (visible) => {
    if (visible) {
      text.value = ''
      error.value = ''
      fileName.value = ''
      submitting.value = false
    }
  },
  { immediate: true },
)
</script>

<style scoped>
.import-body {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.import-toolbar {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}
.hidden-file {
  display: none;
}
.file-name {
  font-size: 12.5px;
  color: var(--text-muted, #64748b);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.import-textarea :deep(textarea) {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12.5px;
  line-height: 1.55;
}
.form-error {
  margin: 0;
  font-size: 12.5px;
  color: var(--danger, #dc2626);
  word-break: break-word;
}
</style>
