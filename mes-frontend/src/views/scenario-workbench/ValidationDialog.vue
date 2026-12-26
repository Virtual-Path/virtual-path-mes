<template>
  <el-dialog
    :model-value="modelValue"
    :title="$t('方案校验')"
    width="900px"
    top="6vh"
    @update:model-value="onVisibleChange"
  >
    <div v-if="result" class="validate-body">
      <el-alert
        :type="result.valid ? 'success' : 'error'"
        :title="result.valid ? $t('方案校验通过') : $t('方案校验未通过')"
        :description="summaryText"
        :closable="false"
        show-icon
      />
      <div class="meta-row">
        <span class="meta-chip">{{ $t('方案 ID') }}: <b>{{ result.scenarioId || '-' }}</b></span>
        <span v-if="result.schemaVersion" class="meta-chip">{{ $t('Schema 版本') }}: <b>{{ result.schemaVersion }}</b></span>
        <span class="meta-chip">{{ $t('违规项') }}: <b>{{ result.violations.length }}</b></span>
      </div>

      <h4 class="section-title">{{ $t('违规明细') }}</h4>
      <el-table v-if="result.violations.length" :data="result.violations" size="small" border style="width: 100%">
        <el-table-column :label="$t('严重级别')" width="96" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="severityTagType(row.severity)">{{ $t(severityLabelKey(row.severity)) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column :label="$t('规则编码')" width="180">
          <template #default="{ row }"><span class="cell-code">{{ row.code }}</span></template>
        </el-table-column>
        <el-table-column :label="$t('关联实体')" width="170">
          <template #default="{ row }">
            <template v-if="row.entityIds && row.entityIds.length">
              <el-tag v-for="entity in row.entityIds" :key="entity" size="small" effect="plain" class="entity-tag">{{ entity }}</el-tag>
            </template>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column :label="$t('问题描述')" min-width="220">
          <template #default="{ row }">{{ row.message || '-' }}</template>
        </el-table-column>
        <el-table-column :label="$t('修复建议')" min-width="200">
          <template #default="{ row }">{{ row.fixHint || '-' }}</template>
        </el-table-column>
      </el-table>
      <el-empty v-else :description="$t('未发现违规项')" :image-size="64" />
    </div>
    <el-empty v-else :description="$t('暂无数据')" :image-size="64" />
    <template #footer>
      <el-button @click="onVisibleChange(false)">{{ $t('关闭') }}</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import type { ValidationResult } from '@/api/scenario'
import { severityLabelKey, severityTagType } from './helpers'

const props = withDefaults(
  defineProps<{
    modelValue: boolean
    result?: ValidationResult | null
  }>(),
  {
    result: null,
  },
)

const emit = defineEmits<{
  (event: 'update:modelValue', value: boolean): void
}>()

const { t } = useI18n()

const counts = computed(() => {
  const totals = { errors: 0, warnings: 0, infos: 0 }
  for (const violation of props.result?.violations || []) {
    if (violation.severity === 'error') totals.errors += 1
    else if (violation.severity === 'warning') totals.warnings += 1
    else totals.infos += 1
  }
  return totals
})

const summaryText = computed(() =>
  t('错误 {errors} / 警告 {warnings} / 信息 {infos}', {
    errors: counts.value.errors,
    warnings: counts.value.warnings,
    infos: counts.value.infos,
  }),
)

const onVisibleChange = (value: boolean) => {
  emit('update:modelValue', value)
}
</script>

<style scoped>
.validate-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.meta-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.meta-chip {
  font-size: 12px;
  color: var(--text-muted, #64748b);
  background: var(--bg-hover, rgba(148, 163, 184, 0.12));
  border-radius: 999px;
  padding: 4px 10px;
}
.meta-chip b {
  color: var(--text-primary, #0f172a);
  font-weight: 600;
}
.section-title {
  margin: 4px 0 0;
  font-size: 14px;
  font-weight: 600;
  color: var(--text-primary, #0f172a);
}
.cell-code {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
}
.entity-tag {
  margin: 2px 4px 2px 0;
}
</style>
