<template>
  <el-dialog
    :model-value="modelValue"
    :title="$t('点位绑定配置')"
    width="1060px"
    top="5vh"
    :close-on-click-modal="false"
    @update:model-value="onVisibleChange"
  >
    <div class="bd-toolbar">
      <el-input
        v-model="filters.deviceId"
        class="bd-filter bd-filter-device"
        :placeholder="$t('按设备 ID 过滤')"
        clearable
        @keyup.enter="loadBindings"
        @clear="loadBindings"
      />
      <el-input
        v-model="filters.modelInstanceId"
        class="bd-filter bd-filter-model"
        :placeholder="$t('按模型实例过滤')"
        clearable
        @keyup.enter="loadBindings"
        @clear="loadBindings"
      />
      <el-button :loading="loading" @click="loadBindings">
        <el-icon><Search /></el-icon>{{ $t('查询') }}
      </el-button>
      <el-button type="primary" @click="openCreate">
        <el-icon><Plus /></el-icon>{{ $t('新增绑定') }}
      </el-button>
    </div>
    <p class="bd-tip">
      {{ $t('点位绑定把 PLC/遥测点位经映射（比例/偏移/枚举/位提取/限幅/类型转换）绑定到孪生模型实例属性；运行时由 Kafka 设备数据触发并经 WebSocket 推送 twin.point.update。') }}
    </p>

    <div v-if="error" class="bd-error">
      <span>{{ error }}</span>
      <el-button link type="primary" @click="loadBindings">{{ $t('重试') }}</el-button>
    </div>

    <el-table v-loading="loading" :data="bindings" row-key="id" style="width: 100%" :empty-text="$t('暂无点位绑定')">
      <el-table-column :label="$t('设备 ID')" min-width="110">
        <template #default="{ row }"><span class="mono">{{ row.deviceId }}</span></template>
      </el-table-column>
      <el-table-column :label="$t('点位键')" min-width="140">
        <template #default="{ row }"><span class="mono">{{ row.pointKey }}</span></template>
      </el-table-column>
      <el-table-column :label="$t('模型实例')" min-width="100">
        <template #default="{ row }"><span class="mono">{{ row.modelInstanceId }}</span></template>
      </el-table-column>
      <el-table-column :label="$t('属性')" min-width="100">
        <template #default="{ row }"><span class="mono">{{ row.property }}</span></template>
      </el-table-column>
      <el-table-column :label="$t('类型')" width="88" align="center">
        <template #default="{ row }"><el-tag size="small" effect="plain">{{ row.valueType }}</el-tag></template>
      </el-table-column>
      <el-table-column :label="$t('映射摘要')" min-width="190">
        <template #default="{ row }"><span class="bd-summary">{{ summarizeMapping(row.mapping) }}</span></template>
      </el-table-column>
      <el-table-column :label="$t('启用')" width="84" align="center">
        <template #default="{ row }">
          <el-tag size="small" :type="row.enabled ? 'success' : 'info'">{{ row.enabled ? $t('启用') : $t('禁用') }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column :label="$t('操作')" width="128" fixed="right">
        <template #default="{ row }">
          <div class="row-actions">
            <el-button link type="primary" size="small" @click="openEdit(row)">{{ $t('编辑') }}</el-button>
            <el-button link type="danger" size="small" @click="handleDelete(row)">{{ $t('删除') }}</el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog
      v-model="editorVisible"
      :title="editingId ? $t('编辑绑定') : $t('新增绑定')"
      width="660px"
      :close-on-click-modal="false"
    >
      <el-form label-width="112px" class="bd-form" @submit.prevent>
        <el-form-item :label="$t('设备 ID')" required>
          <el-input v-model="form.deviceId" class="bd-device-input" :placeholder="$t('设备编码，或 * 匹配任意设备')" />
        </el-form-item>
        <el-form-item :label="$t('点位键')" required>
          <el-input v-model="form.pointKey" class="bd-point-input" placeholder="holding:40001 / db:1:0 / mqtt:speed" />
        </el-form-item>
        <el-form-item :label="$t('模型实例')" required>
          <el-select
            v-model="form.modelInstanceId"
            filterable
            allow-create
            default-first-option
            style="width: 100%"
            :placeholder="$t('选择或输入工位/模型实例 ID')"
          >
            <el-option v-for="station in stations" :key="station.id" :label="`${station.name} (${station.id})`" :value="station.id" />
          </el-select>
        </el-form-item>
        <el-form-item :label="$t('属性')" required>
          <el-input v-model="form.property" class="bd-property-input" placeholder="state / runState / speed / temperature / utilization" />
        </el-form-item>
        <el-form-item :label="$t('值类型')">
          <el-select v-model="form.valueType" style="width: 100%">
            <el-option v-for="type in TWIN_VALUE_TYPES" :key="type" :label="type" :value="type" />
          </el-select>
        </el-form-item>
        <el-form-item :label="$t('启用')">
          <el-switch v-model="form.enabled" />
        </el-form-item>

        <div class="bd-section-title">{{ $t('映射配置（可选）') }}</div>
        <div class="bd-grid">
          <el-form-item label="scale"><el-input v-model="mappingForm.scale" class="bd-scale-input" placeholder="1" /></el-form-item>
          <el-form-item label="offset"><el-input v-model="mappingForm.offset" placeholder="0" /></el-form-item>
          <el-form-item label="min"><el-input v-model="mappingForm.min" placeholder="-" /></el-form-item>
          <el-form-item label="max"><el-input v-model="mappingForm.max" placeholder="-" /></el-form-item>
          <el-form-item label="bitIndex"><el-input v-model="mappingForm.bitIndex" placeholder="0~63" /></el-form-item>
          <el-form-item :label="$t('枚举默认值')"><el-input v-model="mappingForm.enumDefault" placeholder="UNKNOWN" /></el-form-item>
        </div>
        <el-form-item :label="$t('枚举映射')">
          <el-input
            v-model="mappingForm.enumMapText"
            type="textarea"
            :rows="3"
            class="bd-enum-input"
            :placeholder="$t('每行一项 key=value，例如 0=IDLE 1=RUNNING（也支持 JSON 对象）')"
          />
        </el-form-item>
        <div v-if="form.valueType === 'boolean'" class="bd-grid">
          <el-form-item label="trueValue"><el-input v-model="mappingForm.trueValue" placeholder="1" /></el-form-item>
          <el-form-item label="falseValue"><el-input v-model="mappingForm.falseValue" placeholder="0" /></el-form-item>
        </div>
        <el-form-item :label="$t('备注')">
          <el-input v-model="form.remark" class="bd-remark-input" />
        </el-form-item>

        <div class="bd-section-title">{{ $t('映射试算') }}</div>
        <div class="bd-dryrun">
          <el-input v-model="sampleText" class="bd-sample-input" :placeholder="$t('样例原始值，如 150 或 1 或 ON')" />
          <el-button :loading="testing" @click="handleTest">{{ $t('试算') }}</el-button>
          <span v-if="testResult !== null" class="bd-test-result">
            {{ $t('映射输出') }}: <b>{{ testResult }}</b>
          </span>
        </div>
        <p v-if="formError" class="bd-form-error">{{ formError }}</p>
      </el-form>
      <template #footer>
        <el-button @click="editorVisible = false">{{ $t('取消') }}</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">{{ $t('保存') }}</el-button>
      </template>
    </el-dialog>

    <template #footer>
      <el-button @click="onVisibleChange(false)">{{ $t('关闭') }}</el-button>
      <el-button :loading="loading" @click="loadBindings">{{ $t('刷新') }}</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Search } from '@element-plus/icons-vue'
import {
  TWIN_VALUE_TYPES,
  createTwinBinding,
  deleteTwinBinding,
  listTwinBindings,
  summarizeMapping,
  testTwinBinding,
  updateTwinBinding,
  type TwinBinding,
} from '@/api/twin'
import {
  emptyMappingForm,
  formToMapping,
  mappingToForm,
  parseSampleRawValue,
  type MappingFormError,
  type MappingFormModel,
} from './bindingForm'

const props = defineProps<{
  modelValue: boolean
  stations?: Array<{ id: string; name: string }>
  initialModelInstanceId?: string
}>()

const emit = defineEmits<{
  (event: 'update:modelValue', value: boolean): void
  (event: 'changed'): void
}>()

const { t } = useI18n()

const bindings = ref<TwinBinding[]>([])
const loading = ref(false)
const error = ref('')
const filters = reactive({ deviceId: '', modelInstanceId: '' })

const errorMessage = (err: unknown, fallback: string): string =>
  err instanceof Error && err.message ? err.message : fallback

const loadBindings = async () => {
  loading.value = true
  error.value = ''
  try {
    bindings.value = await listTwinBindings({
      deviceId: filters.deviceId,
      modelInstanceId: filters.modelInstanceId,
    })
  } catch (err) {
    bindings.value = []
    error.value = errorMessage(err, t('加载点位绑定失败'))
  } finally {
    loading.value = false
  }
}

watch(
  () => props.modelValue,
  (open) => {
    if (!open) return
    filters.modelInstanceId = props.initialModelInstanceId || ''
    loadBindings()
  },
  { immediate: true },
)

const onVisibleChange = (value: boolean) => {
  emit('update:modelValue', value)
}

/* ---------- editor ---------- */

interface BindingFormState {
  deviceId: string
  pointKey: string
  modelInstanceId: string
  property: string
  valueType: string
  enabled: boolean
  remark: string
}

const editorVisible = ref(false)
const editingId = ref('')
const saving = ref(false)
const testing = ref(false)
const formError = ref('')
const form = reactive<BindingFormState>({
  deviceId: '',
  pointKey: '',
  modelInstanceId: '',
  property: '',
  valueType: 'number',
  enabled: true,
  remark: '',
})
const mappingForm = reactive<MappingFormModel>(emptyMappingForm())
const sampleText = ref('')
const testResult = ref<string | null>(null)

const formatMappingError = (mapError: MappingFormError): string =>
  t(mapError.key, { field: mapError.field ?? '', item: mapError.field ?? '' })

const openCreate = () => {
  editingId.value = ''
  Object.assign(form, {
    deviceId: '',
    pointKey: '',
    modelInstanceId: props.initialModelInstanceId || props.stations?.[0]?.id || '',
    property: '',
    valueType: 'number',
    enabled: true,
    remark: '',
  })
  Object.assign(mappingForm, emptyMappingForm())
  sampleText.value = ''
  testResult.value = null
  formError.value = ''
  editorVisible.value = true
}

const openEdit = (row: TwinBinding) => {
  editingId.value = row.id
  Object.assign(form, {
    deviceId: row.deviceId,
    pointKey: row.pointKey,
    modelInstanceId: row.modelInstanceId,
    property: row.property,
    valueType: row.valueType || 'number',
    enabled: row.enabled,
    remark: row.remark || '',
  })
  Object.assign(mappingForm, mappingToForm(row.mapping))
  sampleText.value = ''
  testResult.value = null
  formError.value = ''
  editorVisible.value = true
}

const formatOutput = (value: unknown): string => {
  if (typeof value === 'string') return value
  if (typeof value === 'boolean') return value ? 'true' : 'false'
  if (typeof value === 'number') return String(value)
  try {
    return JSON.stringify(value) ?? String(value)
  } catch {
    return String(value)
  }
}

const handleSave = async () => {
  const { mapping, error: mapError } = formToMapping(mappingForm, form.valueType)
  if (mapError) {
    formError.value = formatMappingError(mapError)
    return
  }
  if (!form.deviceId.trim() || !form.pointKey.trim() || !form.modelInstanceId.trim() || !form.property.trim()) {
    formError.value = t('请填写设备 ID、点位键、模型实例与属性')
    return
  }
  saving.value = true
  formError.value = ''
  const payload = {
    deviceId: form.deviceId,
    pointKey: form.pointKey,
    modelInstanceId: form.modelInstanceId,
    property: form.property,
    valueType: form.valueType,
    mapping,
    enabled: form.enabled,
    remark: form.remark,
  }
  try {
    if (editingId.value) {
      await updateTwinBinding(editingId.value, payload)
      ElMessage.success(t('点位绑定已更新'))
    } else {
      await createTwinBinding(payload)
      ElMessage.success(t('点位绑定已创建'))
    }
    editorVisible.value = false
    emit('changed')
    await loadBindings()
  } catch (err) {
    formError.value = errorMessage(err, t('保存点位绑定失败'))
  } finally {
    saving.value = false
  }
}

const handleTest = async () => {
  const { mapping, error: mapError } = formToMapping(mappingForm, form.valueType)
  if (mapError) {
    formError.value = formatMappingError(mapError)
    return
  }
  if (sampleText.value.trim() === '') {
    formError.value = t('请输入样例原始值')
    return
  }
  testing.value = true
  formError.value = ''
  try {
    const result = await testTwinBinding({
      rawValue: parseSampleRawValue(sampleText.value),
      valueType: form.valueType,
      mapping,
    })
    testResult.value = formatOutput(result.value)
  } catch (err) {
    testResult.value = null
    formError.value = errorMessage(err, t('试算失败'))
  } finally {
    testing.value = false
  }
}

const handleDelete = async (row: TwinBinding) => {
  try {
    await ElMessageBox.confirm(
      t('确定删除点位绑定 {device} / {point} → {model}.{property} ？', {
        device: row.deviceId,
        point: row.pointKey,
        model: row.modelInstanceId,
        property: row.property,
      }),
      t('提示'),
      { type: 'warning', confirmButtonText: t('删除'), cancelButtonText: t('取消') },
    )
  } catch {
    return
  }
  try {
    await deleteTwinBinding(row.id)
    ElMessage.success(t('点位绑定已删除'))
    emit('changed')
    await loadBindings()
  } catch (err) {
    ElMessage.error(errorMessage(err, t('删除点位绑定失败')))
  }
}
</script>

<style scoped>
.bd-toolbar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.bd-filter {
  width: 200px;
}
.bd-tip {
  margin: 8px 0 10px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--text-muted, #64748b);
}
.bd-error {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 8px;
  padding: 7px 10px;
  border-radius: 8px;
  background: var(--danger-light, rgba(239, 68, 68, 0.1));
  color: var(--danger, #dc2626);
  font-size: 12.5px;
}
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12.5px;
}
.bd-summary {
  font-size: 12.5px;
  color: var(--text-secondary, #475569);
}
.row-actions {
  display: flex;
  align-items: center;
  gap: 2px;
}
.row-actions .el-button + .el-button {
  margin-left: 0;
}
.bd-section-title {
  margin: 6px 0 10px;
  padding-left: 8px;
  border-left: 3px solid var(--accent, #3b82f6);
  font-size: 13px;
  font-weight: 600;
  color: var(--text-primary, #0f172a);
}
.bd-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 0 12px;
}
.bd-grid :deep(.el-form-item__label) {
  width: 84px !important;
}
.bd-grid :deep(.el-form-item) {
  margin-bottom: 12px;
  margin-right: 0;
}
.bd-dryrun {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.bd-sample-input {
  width: 220px;
}
.bd-test-result {
  font-size: 12.5px;
  color: var(--text-secondary, #475569);
}
.bd-test-result b {
  color: var(--accent, #2563eb);
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
}
.bd-form-error {
  margin: 10px 0 0;
  font-size: 12.5px;
  color: var(--danger, #dc2626);
  word-break: break-word;
}
@media (max-width: 720px) {
  .bd-grid {
    grid-template-columns: 1fr;
  }
  .bd-filter {
    width: 100%;
  }
}
</style>
