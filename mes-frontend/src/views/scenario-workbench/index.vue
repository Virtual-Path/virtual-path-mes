<template>
  <div class="page-wrapper scenario-workbench">
    <div class="page-header">
      <div class="header-left">
        <div class="page-title">
          <el-icon><DataBoard /></el-icon>
          <h1>{{ $t('方案工作台') }}</h1>
        </div>
        <p class="page-desc">{{ $t('基于离散事件仿真评估产能方案，支持方案校验、快照、仿真对比与 AI 方案生成') }}</p>
      </div>
      <div class="header-actions">
        <el-button :loading="refreshing" @click="refreshAll">
          <el-icon><Refresh /></el-icon>{{ $t('刷新') }}
        </el-button>
        <el-button @click="importVisible = true">
          <el-icon><Upload /></el-icon>{{ $t('JSON 导入') }}
        </el-button>
        <el-button type="primary" @click="aiVisible = true">
          <el-icon><MagicStick /></el-icon>{{ $t('AI 生成方案') }}
        </el-button>
      </div>
    </div>

    <!-- Scenario list -->
    <section class="wb-section">
      <div class="section-head">
        <div class="section-title">
          <el-icon><Files /></el-icon>
          <span>{{ $t('方案列表') }}</span>
          <span class="count-chip">{{ scenarios.length }}</span>
        </div>
      </div>

      <div v-if="scenariosError" class="inline-error">
        <span>{{ scenariosError }}</span>
        <el-button link type="primary" @click="loadScenarios">{{ $t('重试') }}</el-button>
      </div>

      <div class="table-panel">
        <el-table
          v-loading="scenariosLoading"
          :data="scenarios"
          row-key="scenarioId"
          style="width: 100%"
          :empty-text="$t('暂无方案，点击“JSON 导入”创建或使用“AI 生成方案”')"
        >
          <el-table-column :label="$t('方案 ID')" min-width="170">
            <template #default="{ row }">
              <span class="cell-code">{{ row.scenarioId }}</span>
            </template>
          </el-table-column>
          <el-table-column :label="$t('方案名称')" min-width="190">
            <template #default="{ row }">
              <div class="scenario-name">{{ row.name || '-' }}</div>
              <div v-if="row.description" class="scenario-desc">{{ row.description }}</div>
            </template>
          </el-table-column>
          <el-table-column prop="stationCount" :label="$t('工位数')" width="90" align="center" />
          <el-table-column prop="productCount" :label="$t('产品数')" width="90" align="center" />
          <el-table-column prop="orderCount" :label="$t('订单数')" width="90" align="center" />
          <el-table-column :label="$t('更新时间')" min-width="150">
            <template #default="{ row }">{{ formatDateTime(row.updatedAt || row.createdAt) }}</template>
          </el-table-column>
          <el-table-column :label="$t('操作')" width="330" fixed="right">
            <template #default="{ row }">
              <div class="row-actions">
                <el-button link type="primary" size="small" :loading="validatingId === row.scenarioId" @click="handleValidate(row)">
                  {{ $t('校验') }}
                </el-button>
                <el-button link type="primary" size="small" @click="handleViewJson(row)">{{ $t('查看 JSON') }}</el-button>
                <el-button link type="primary" size="small" :loading="runningId === row.scenarioId" @click="handleRunSimulation(row)">
                  {{ $t('运行仿真') }}
                </el-button>
                <el-button link type="primary" size="small" @click="openSnapshots(row)">{{ $t('快照') }}</el-button>
              </div>
            </template>
          </el-table-column>
        </el-table>
      </div>
    </section>

    <!-- Runs & comparison -->
    <section class="wb-section">
      <div class="section-head">
        <div class="section-title">
          <el-icon><TrendCharts /></el-icon>
          <span>{{ $t('仿真运行与对比') }}</span>
          <span class="count-chip">{{ runs.length }}</span>
        </div>
        <div class="section-tools">
          <el-select
            v-model="runScenarioFilter"
            clearable
            :placeholder="$t('全部方案')"
            style="width: 230px"
            @change="handleRunFilterChange"
          >
            <el-option
              v-for="item in scenarios"
              :key="item.scenarioId"
              :label="`${item.name} (${item.scenarioId})`"
              :value="item.scenarioId"
            />
          </el-select>
          <span v-if="selectedRunIds.length" class="selected-hint">{{ $t('已选择 {n} 个运行', { n: selectedRunIds.length }) }}</span>
          <el-button type="primary" :loading="comparing" :disabled="selectedRunIds.length < 2" @click="handleCompare">
            <el-icon><DataAnalysis /></el-icon>{{ $t('对比所选 ({n})', { n: selectedRunIds.length }) }}
          </el-button>
        </div>
      </div>

      <div v-if="runsError" class="inline-error">
        <span>{{ runsError }}</span>
        <el-button link type="primary" @click="loadRuns">{{ $t('重试') }}</el-button>
      </div>

      <div class="table-panel">
        <el-table
          v-loading="runsLoading"
          :data="runs"
          row-key="runId"
          style="width: 100%"
          :empty-text="$t('暂无仿真运行记录')"
          @selection-change="handleSelectionChange"
        >
          <el-table-column type="selection" width="46" />
          <el-table-column :label="$t('运行 ID')" min-width="150">
            <template #default="{ row }">
              <span class="cell-code">{{ row.runId }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="scenarioId" :label="$t('所属方案')" min-width="140" />
          <el-table-column :label="$t('状态')" width="120" align="center">
            <template #default="{ row }">
              <el-tag size="small" :type="statusTagType(row.status)">{{ row.status || '-' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column :label="$t('种子')" width="110">
            <template #default="{ row }">{{ row.seeds && row.seeds.length ? row.seeds.join(', ') : '-' }}</template>
          </el-table-column>
          <el-table-column :label="$t('KPI 摘要')" min-width="260">
            <template #default="{ row }">
              <div v-if="runKpiPreview(row).length" class="kpi-preview">
                <span v-for="entry in runKpiPreview(row)" :key="entry.key" class="kpi-chip">
                  {{ $t(kpiLabelKey(entry.key)) }}: <b>{{ entry.formatted }}</b>
                </span>
              </div>
              <span v-else class="muted">-</span>
            </template>
          </el-table-column>
          <el-table-column :label="$t('创建时间')" min-width="150">
            <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column :label="$t('操作')" width="110" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="openRunResult(row)">{{ $t('查看结果') }}</el-button>
            </template>
          </el-table-column>
        </el-table>
      </div>
    </section>

    <ValidationDialog v-model="validateVisible" :result="validationResult" />
    <JsonViewDialog
      v-model="jsonVisible"
      :scenario-id="jsonScenarioId"
      :payload="jsonPayload"
      :loading="jsonLoading"
      :error="jsonError"
    />
    <RunResultDialog v-model="runResultVisible" :run="activeRun" />
    <SnapshotDialog
      v-model="snapshotVisible"
      :scenario-id="snapshotScenario?.scenarioId || ''"
      :scenario-name="snapshotScenario?.name || ''"
    />
    <ImportJsonDialog v-model="importVisible" @created="handleScenarioCreated" />
    <AiGenerateDialog v-model="aiVisible" :scenarios="scenarios" @generated="handleGenerated" />
    <CompareDialog v-model="compareVisible" :comparison="comparison" />
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { DataAnalysis, DataBoard, Files, MagicStick, Refresh, TrendCharts, Upload } from '@element-plus/icons-vue'
import {
  compareRuns,
  getScenario,
  listScenarios,
  listSimRuns,
  submitSimRun,
  validateScenario,
} from '@/api/scenario'
import type {
  ComparisonResult,
  OrchestratorResult,
  ScenarioDetail,
  ScenarioSummary,
  SimRun,
  ValidationResult,
} from '@/api/scenario'
import AiGenerateDialog from './AiGenerateDialog.vue'
import CompareDialog from './CompareDialog.vue'
import ImportJsonDialog from './ImportJsonDialog.vue'
import JsonViewDialog from './JsonViewDialog.vue'
import RunResultDialog from './RunResultDialog.vue'
import SnapshotDialog from './SnapshotDialog.vue'
import ValidationDialog from './ValidationDialog.vue'
import { extractErrorMessage, formatDateTime, kpiLabelKey, runKpiPreview, statusTagType } from './helpers'

const { t } = useI18n()

/* ---------- Scenarios ---------- */
const scenarios = ref<ScenarioSummary[]>([])
const scenariosLoading = ref(false)
const scenariosError = ref('')

const loadScenarios = async () => {
  scenariosLoading.value = true
  scenariosError.value = ''
  try {
    scenarios.value = await listScenarios()
  } catch (error) {
    scenarios.value = []
    scenariosError.value = extractErrorMessage(error, t('加载方案列表失败'))
  } finally {
    scenariosLoading.value = false
  }
}

/* ---------- Runs ---------- */
const runs = ref<SimRun[]>([])
const runsLoading = ref(false)
const runsError = ref('')
const runScenarioFilter = ref('')
const selectedRuns = ref<SimRun[]>([])
const selectedRunIds = computed(() => selectedRuns.value.map((run) => run.runId))

const loadRuns = async () => {
  runsLoading.value = true
  runsError.value = ''
  selectedRuns.value = []
  try {
    runs.value = await listSimRuns(runScenarioFilter.value || undefined)
  } catch (error) {
    runs.value = []
    runsError.value = extractErrorMessage(error, t('加载仿真运行记录失败'))
  } finally {
    runsLoading.value = false
  }
}

const handleRunFilterChange = () => {
  loadRuns()
}

const handleSelectionChange = (selection: SimRun[]) => {
  selectedRuns.value = selection
}

const refreshing = ref(false)
const refreshAll = async () => {
  refreshing.value = true
  try {
    await Promise.all([loadScenarios(), loadRuns()])
  } finally {
    refreshing.value = false
  }
}

/* ---------- Validate ---------- */
const validatingId = ref('')
const validateVisible = ref(false)
const validationResult = ref<ValidationResult | null>(null)

const handleValidate = async (row: ScenarioSummary) => {
  validatingId.value = row.scenarioId
  try {
    validationResult.value = await validateScenario(row.scenarioId)
    validateVisible.value = true
  } catch (error) {
    ElMessage.error(extractErrorMessage(error, t('校验请求失败')))
  } finally {
    validatingId.value = ''
  }
}

/* ---------- JSON viewer ---------- */
const jsonVisible = ref(false)
const jsonLoading = ref(false)
const jsonError = ref('')
const jsonPayload = ref<unknown>(null)
const jsonScenarioId = ref('')

const handleViewJson = async (row: ScenarioSummary) => {
  jsonScenarioId.value = row.scenarioId
  jsonPayload.value = null
  jsonError.value = ''
  jsonVisible.value = true
  jsonLoading.value = true
  try {
    const detail = await getScenario(row.scenarioId)
    jsonPayload.value = detail.definition && Object.keys(detail.definition).length ? detail.definition : detail
  } catch (error) {
    jsonError.value = extractErrorMessage(error, t('加载方案 JSON 失败'))
  } finally {
    jsonLoading.value = false
  }
}

/* ---------- Run simulation ---------- */
const runningId = ref('')
const runResultVisible = ref(false)
const activeRun = ref<SimRun | null>(null)

const handleRunSimulation = async (row: ScenarioSummary) => {
  runningId.value = row.scenarioId
  try {
    const run = await submitSimRun({ scenarioId: row.scenarioId })
    activeRun.value = run
    runResultVisible.value = true
    await loadRuns()
  } catch (error) {
    ElMessage.error(extractErrorMessage(error, t('提交仿真运行失败')))
  } finally {
    runningId.value = ''
  }
}

const openRunResult = (run: SimRun) => {
  activeRun.value = run
  runResultVisible.value = true
}

/* ---------- Snapshots ---------- */
const snapshotVisible = ref(false)
const snapshotScenario = ref<ScenarioSummary | null>(null)

const openSnapshots = (row: ScenarioSummary) => {
  snapshotScenario.value = row
  snapshotVisible.value = true
}

/* ---------- Comparison ---------- */
const comparing = ref(false)
const compareVisible = ref(false)
const comparison = ref<ComparisonResult | null>(null)

const handleCompare = async () => {
  const runIds = selectedRunIds.value
  if (runIds.length < 2) {
    ElMessage.warning(t('请至少选择两个运行进行对比'))
    return
  }
  comparing.value = true
  try {
    comparison.value = await compareRuns(runIds)
    compareVisible.value = true
  } catch (error) {
    ElMessage.error(extractErrorMessage(error, t('对比失败')))
  } finally {
    comparing.value = false
  }
}

/* ---------- Import / AI generation ---------- */
const importVisible = ref(false)
const aiVisible = ref(false)

const handleScenarioCreated = async (_scenario: ScenarioDetail) => {
  await refreshAll()
}

const handleGenerated = async (_result: OrchestratorResult) => {
  await refreshAll()
}

onMounted(() => {
  refreshAll()
})
</script>

<style scoped>
.scenario-workbench {
  display: flex;
  flex-direction: column;
  gap: 18px;
}
.wb-section {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 16px;
  border-radius: 14px;
  border: 1px solid var(--border-light, #e5e7eb);
  background: var(--bg-card, #fff);
  box-shadow: var(--shadow-sm, 0 1px 2px rgba(15, 23, 42, 0.04));
}
.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
}
.section-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 15px;
  font-weight: 600;
  color: var(--text-primary, #0f172a);
}
.section-title .el-icon {
  color: var(--accent, #3b82f6);
}
.count-chip {
  font-size: 12px;
  font-weight: 600;
  color: var(--accent, #3b82f6);
  background: rgba(59, 130, 246, 0.12);
  border-radius: 999px;
  padding: 1px 8px;
}
.section-tools {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}
.selected-hint {
  font-size: 12.5px;
  color: var(--text-muted, #64748b);
}
.inline-error {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 8px 12px;
  border-radius: 8px;
  background: var(--danger-light, rgba(239, 68, 68, 0.1));
  color: var(--danger, #dc2626);
  font-size: 13px;
}
.table-panel {
  width: 100%;
  min-width: 0;
}
.row-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 2px 6px;
}
.row-actions .el-button + .el-button {
  margin-left: 0;
}
.scenario-name {
  font-weight: 600;
  color: var(--text-primary, #0f172a);
}
.scenario-desc {
  font-size: 12px;
  color: var(--text-muted, #64748b);
  margin-top: 2px;
}
.cell-code {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12.5px;
}
.kpi-preview {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 6px;
}
.kpi-chip {
  font-size: 12px;
  color: var(--text-muted, #64748b);
  background: var(--bg-hover, rgba(148, 163, 184, 0.12));
  border-radius: 6px;
  padding: 2px 6px;
  white-space: nowrap;
}
.kpi-chip b {
  color: var(--text-primary, #0f172a);
  font-weight: 600;
}
.muted {
  color: var(--text-muted, #64748b);
}
</style>
