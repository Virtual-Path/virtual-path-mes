<template>
  <div class="page-wrapper plant-twin">
    <div class="page-header">
      <div class="header-left">
        <div class="page-title">
          <el-icon><Monitor /></el-icon>
          <h1>{{ $t('整厂孪生') }}</h1>
        </div>
        <p class="page-desc">{{ $t('整厂级 3D 数字孪生：加载方案布局、实时点位状态映射与仿真节拍校准') }}</p>
      </div>
      <div class="header-actions">
        <el-button :loading="loadingSimList || loadingScenario" @click="refreshAll">
          <el-icon><Refresh /></el-icon>{{ $t('刷新') }}
        </el-button>
        <el-button type="primary" @click="bindingsVisible = true">
          <el-icon><Link /></el-icon>{{ $t('点位绑定') }}
        </el-button>
      </div>
    </div>

    <!-- Scenario selector / live status / demo mode -->
    <section class="pt-card pt-toolbar">
      <div class="pt-toolbar-row">
        <span class="pt-label">{{ $t('孪生方案') }}</span>
        <el-select
          v-model="selectedScenarioId"
          class="pt-scenario-select"
          style="width: 300px"
          :loading="loadingScenario"
          @change="handleScenarioChange"
        >
          <el-option :label="$t('内置示例厂区')" value="" />
          <el-option
            v-for="item in simScenarios"
            :key="item.scenarioId"
            :label="`${item.name} (${item.scenarioId})`"
            :value="item.scenarioId"
          />
        </el-select>
        <el-tag v-if="selectedScenarioId" size="small" type="success" effect="plain">{{ $t('仿真方案') }}</el-tag>
        <el-tag v-else size="small" effect="plain">{{ $t('内置示例') }}</el-tag>

        <span class="pt-live" :class="{ on: liveConnected }">
          <i></i>{{ liveConnected ? $t('实时推送已连接') : $t('实时推送未连接（可开启演示模式）') }}
        </span>
        <span v-if="lastUpdated" class="pt-hint">· {{ $t('最近更新') }} {{ formatTime(lastUpdated) }}</span>

        <span class="pt-spacer"></span>
        <span class="pt-label">{{ $t('演示模式') }}</span>
        <el-switch v-model="demoMode" />
        <span class="pt-hint">{{ $t('每 2 秒本地模拟状态，用于无 WebSocket 时演示') }}</span>
      </div>
      <div v-if="scenarioError" class="inline-error">
        <span>{{ scenarioError }}</span>
        <el-button link type="primary" @click="handleScenarioChange(selectedScenarioId)">{{ $t('重试') }}</el-button>
      </div>
      <div v-if="simListError" class="pt-warn">{{ simListError }}</div>
    </section>

    <!-- 3D scene + station detail -->
    <div class="pt-main">
      <section class="pt-card pt-scene-card">
        <div class="pt-scene-head">
          <div class="pt-scene-title">
            <span class="pt-scene-name">{{ layout.name }}</span>
            <span class="pt-scene-id mono">{{ layout.scenarioId }}</span>
          </div>
          <div class="pt-legend">
            <span v-for="status in STATUS_ORDER" :key="status" class="pt-legend-item">
              <i :style="{ background: STATUS_COLORS[status] }"></i>{{ $t(STATUS_LABEL_KEYS[status]) }}
              <b>{{ statusCounts[status] }}</b>
            </span>
          </div>
        </div>
        <div class="pt-scene-wrap">
          <PlantTwinScene
            :layout="layout"
            :states="states"
            :selected-id="selectedStationId"
            @select="handleSelectStation"
          />
        </div>
      </section>

      <aside class="pt-card pt-detail">
        <template v-if="selectedStation">
          <div class="pt-detail-head">
            <div>
              <div class="pt-detail-name">{{ selectedStation.name }}</div>
              <div class="pt-detail-sub">{{ selectedStation.id }} · {{ selectedStation.modelId }}</div>
            </div>
            <span class="pt-status-pill" :style="{ background: STATUS_COLORS[detailStatus] }">
              {{ $t(STATUS_LABEL_KEYS[detailStatus]) }}
            </span>
          </div>
          <dl class="pt-detail-grid">
            <div><dt>{{ $t('区域 / 产线') }}</dt><dd>{{ selectedStation.zoneName }} / {{ selectedStation.lineName }}</dd></div>
            <div><dt>{{ $t('模型标识') }}</dt><dd class="mono">{{ selectedStation.modelId }}</dd></div>
            <div><dt>{{ $t('占地尺寸 (mm)') }}</dt><dd>{{ selectedStation.footprintMm[0] }} × {{ selectedStation.footprintMm[1] }}</dd></div>
            <div><dt>{{ $t('坐标 (mm)') }}</dt><dd>{{ selectedStation.posMm.map((v) => Math.round(v)).join(', ') }}</dd></div>
            <div><dt>{{ $t('场景尺寸 (m)') }}</dt><dd>{{ selectedStation.width }} × {{ selectedStation.depth }} × {{ selectedStation.height }}</dd></div>
            <div><dt>{{ $t('节拍分布') }}</dt><dd>{{ selectedStation.cycleTime ? formatDistribution(selectedStation.cycleTime) : '-' }}</dd></div>
            <div><dt>{{ $t('设备 ID') }}</dt><dd class="mono">{{ detailState?.deviceId || '-' }}</dd></div>
            <div><dt>{{ $t('更新时间') }}</dt><dd>{{ detailState?.updatedAt ? formatTime(detailState.updatedAt) : '-' }}</dd></div>
          </dl>
          <div class="pt-props-title">{{ $t('实时属性') }}</div>
          <div v-if="detailProperties.length" class="pt-props">
            <span v-for="[key, value] in detailProperties" :key="key" class="pt-prop-chip">
              <em>{{ key }}</em><b>{{ formatStationValue(value) }}</b>
            </span>
          </div>
          <div v-else class="pt-empty-hint">
            {{ $t('暂无实时数据；可通过点位绑定 + Kafka 遥测或演示模式驱动') }}
          </div>
        </template>
        <div v-else class="pt-empty-hint pt-empty-detail">{{ $t('点击 3D 场景中的工位或下方列表查看详情') }}</div>
      </aside>
    </div>

    <!-- Station live table -->
    <section class="pt-card">
      <div class="pt-section-head">
        <div class="pt-section-title"><el-icon><SetUp /></el-icon>{{ $t('工位实时状态') }}</div>
        <span class="pt-section-meta">{{ $t('共 {n} 个工位', { n: layout.stations.length }) }}</span>
      </div>
      <el-table
        :data="layout.stations"
        row-key="id"
        style="width: 100%"
        :empty-text="$t('暂无工位')"
        @row-click="handleRowClick"
      >
        <el-table-column :label="$t('工位')" min-width="160">
          <template #default="{ row }">
            <div class="pt-st-name">{{ row.name }}</div>
            <div class="pt-st-id mono">{{ row.id }}</div>
          </template>
        </el-table-column>
        <el-table-column :label="$t('区域 / 产线')" min-width="150">
          <template #default="{ row }">{{ row.zoneName }} / {{ row.lineName }}</template>
        </el-table-column>
        <el-table-column :label="$t('模型')" min-width="180">
          <template #default="{ row }"><span class="mono">{{ row.modelId }}</span></template>
        </el-table-column>
        <el-table-column :label="$t('状态')" width="110" align="center">
          <template #default="{ row }">
            <span class="pt-status-pill sm" :style="{ background: STATUS_COLORS[stateOf(row.id)] }">
              {{ $t(STATUS_LABEL_KEYS[stateOf(row.id)]) }}
            </span>
          </template>
        </el-table-column>
        <el-table-column :label="$t('实时属性')" min-width="240">
          <template #default="{ row }">
            <div v-if="propertyEntries(row.id).length" class="pt-row-props">
              <span v-for="[key, value] in propertyEntries(row.id)" :key="key" class="pt-prop-chip">
                <em>{{ key }}</em><b>{{ formatStationValue(value) }}</b>
              </span>
            </div>
            <span v-else class="pt-muted">-</span>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <!-- Cycle-time calibration: measured (InfluxDB) → fit → approved write-back to sim -->
    <section class="pt-card pt-calibration">
      <div class="pt-section-head">
        <div class="pt-section-title"><el-icon><DataAnalysis /></el-icon>{{ $t('节拍校准（实测 → 仿真）') }}</div>
        <span class="pt-section-meta">{{ $t('读取 InfluxDB 实测节拍并拟合分布，审批后回写仿真方案 cycleTime') }}</span>
      </div>

      <div class="pt-cal-form">
        <div class="pt-cal-field">
          <label>{{ $t('仿真方案') }}</label>
          <el-select
            v-model="calibrationScenarioId"
            class="pt-cal-scenario"
            style="width: 240px"
            :loading="calibrationLoading"
            :placeholder="$t('选择仿真方案')"
          >
            <el-option
              v-for="item in simScenarios"
              :key="item.scenarioId"
              :label="`${item.name} (${item.scenarioId})`"
              :value="item.scenarioId"
            />
          </el-select>
        </div>
        <div class="pt-cal-field">
          <label>{{ $t('工位') }}</label>
          <el-select
            v-model="calibrationStationId"
            class="pt-cal-station"
            style="width: 220px"
            :placeholder="$t('选择工位')"
            :disabled="!calibrationStations.length"
          >
            <el-option
              v-for="item in calibrationStations"
              :key="item.id"
              :label="`${item.name} (${item.id})`"
              :value="item.id"
            />
          </el-select>
        </div>
        <div class="pt-cal-field">
          <label>{{ $t('开始时间') }}</label>
          <el-date-picker
            v-model="calibrationFrom"
            class="pt-cal-from"
            type="datetime"
            value-format="YYYY-MM-DD[T]HH:mm:ss[Z]"
            :placeholder="$t('开始时间')"
            style="width: 205px"
          />
        </div>
        <div class="pt-cal-field">
          <label>{{ $t('结束时间') }}</label>
          <el-date-picker
            v-model="calibrationTo"
            class="pt-cal-to"
            type="datetime"
            value-format="YYYY-MM-DD[T]HH:mm:ss[Z]"
            :placeholder="$t('结束时间')"
            style="width: 205px"
          />
        </div>
        <div class="pt-cal-field">
          <label>{{ $t('聚合窗口') }}</label>
          <el-select v-model="calibrationWindow" class="pt-cal-window" style="width: 170px">
            <el-option :label="$t('不聚合（原始样本）')" value="" />
            <el-option label="60s" value="60s" />
            <el-option label="5m" value="5m" />
            <el-option label="15m" value="15m" />
            <el-option label="1h" value="1h" />
          </el-select>
        </div>
        <el-button type="primary" class="pt-cal-fit" :loading="fitting" :disabled="!canFit" @click="handleFit">
          <el-icon><DataAnalysis /></el-icon>{{ $t('拟合') }}
        </el-button>
      </div>
      <p v-if="!simScenarios.length" class="pt-warn">
        {{ $t('暂无可用仿真方案（需要仿真服务）；仍可使用内置示例查看孪生') }}
      </p>
      <div v-if="calibrationError" class="inline-error">
        <span>{{ calibrationError }}</span>
        <el-button v-if="calibrationScenarioId" link type="primary" @click="loadCalibrationScenario(calibrationScenarioId)">{{ $t('重试') }}</el-button>
      </div>
      <div v-if="fitError" class="inline-error"><span>{{ fitError }}</span></div>

      <div v-if="fitResult" class="pt-fit">
        <div class="pt-fit-meta">
          <span>{{ $t('方案') }}: <b class="mono">{{ fitResult.scenarioId }}</b></span>
          <span>
            {{ $t('工位') }}: <b class="mono">{{ fitResult.stationId }}</b>{{ fitResult.stationName ? ` (${fitResult.stationName})` : '' }}
          </span>
          <span>{{ $t('样本数') }}: <b>{{ fitResult.sampleCount }}</b></span>
          <span v-if="fitResult.window">{{ $t('聚合窗口') }}: <b>{{ fitResult.window }}</b></span>
          <el-tag size="small" :type="fitResult.influxEnabled ? 'success' : 'warning'" effect="plain">
            {{ fitResult.influxEnabled ? $t('InfluxDB 已启用') : $t('InfluxDB 未配置') }}
          </el-tag>
        </div>
        <div v-if="fitResult.note" class="pt-note">{{ fitResult.note }}</div>
        <div v-if="fitResult.simError" class="pt-warn">{{ fitResult.simError }}</div>

        <div v-if="fitResult.stats" class="pt-stats">
          <div class="pt-stat"><span>{{ $t('均值') }}</span><b>{{ fitResult.stats.mean }} s</b></div>
          <div class="pt-stat"><span>{{ $t('标准差') }}</span><b>{{ fitResult.stats.stdDev }} s</b></div>
          <div class="pt-stat"><span>{{ $t('最小值') }}</span><b>{{ fitResult.stats.min }} s</b></div>
          <div class="pt-stat"><span>{{ $t('最大值') }}</span><b>{{ fitResult.stats.max }} s</b></div>
          <div class="pt-stat"><span>P50</span><b>{{ fitResult.stats.p50 }} s</b></div>
          <div class="pt-stat"><span>P95</span><b>{{ fitResult.stats.p95 }} s</b></div>
        </div>

        <div class="pt-fit-compare">
          <div class="pt-fit-box">
            <span class="pt-fit-box-label">{{ $t('当前分布') }}</span>
            <b class="pt-current-dist">{{ fitResult.currentDistribution ? formatDistribution(fitResult.currentDistribution) : '-' }}</b>
            <em v-if="fitResult.currentMean !== null">{{ $t('当前中心值') }}: {{ fitResult.currentMean }} s</em>
          </div>
          <div class="pt-fit-box suggested">
            <span class="pt-fit-box-label">{{ $t('建议分布') }}</span>
            <b class="pt-suggested-dist">{{ fitResult.suggestedDistribution ? formatDistribution(fitResult.suggestedDistribution) : '-' }}</b>
            <em v-if="fitResult.suggestedMean !== null">{{ $t('建议均值') }}: {{ fitResult.suggestedMean }} s</em>
          </div>
          <div class="pt-fit-box">
            <span class="pt-fit-box-label">{{ $t('偏差（建议 - 当前）') }}</span>
            <b class="pt-deviation">{{ formatDeviation(fitResult.deviation) }}</b>
            <em>{{ fitResult.deviation ? `${$t('指标')}: ${fitResult.deviation.metric}` : $t('无可比数据') }}</em>
          </div>
        </div>

        <div v-if="fitResult.suggestedDistribution" class="pt-apply-row">
          <el-button type="success" class="pt-cal-apply" :loading="applying" :disabled="applying" @click="handleApply">
            <el-icon><Connection /></el-icon>{{ $t('应用校准') }}
          </el-button>
          <span class="pt-hint">{{ $t('需确认后才会回写仿真方案，并记录审计日志') }}</span>
        </div>
        <div v-else class="pt-empty-hint">{{ $t('所选时间范围内没有可用的实测节拍，无法给出建议分布') }}</div>

        <div v-if="applyError" class="inline-error"><span>{{ applyError }}</span></div>
        <div v-if="applyResult" class="pt-apply-result">
          <div class="pt-apply-ok">
            <el-icon><CircleCheck /></el-icon>
            {{ $t('校准已回写：{scenario} / {station} → {dist}', { scenario: applyResult.scenarioId, station: applyResult.stationId, dist: formatDistribution(applyResult.distribution) }) }}
          </div>
          <div class="pt-apply-meta">
            <span v-if="applyResult.scenario?.name">{{ $t('方案名称') }}: {{ applyResult.scenario.name }}</span>
            <span v-if="applyResult.appliedAt">{{ $t('回写时间') }}: {{ applyResult.appliedAt }}</span>
            <span>{{ $t('审计动作') }}: <code>{{ applyResult.auditAction || '-' }}</code></span>
            <span>{{ applyResult.auditRecorded ? $t('审计已记录') : $t('审计记录失败') }}</span>
          </div>
        </div>
      </div>
    </section>

    <BindingsDialog
      v-model="bindingsVisible"
      :stations="stationOptions"
      :initial-model-instance-id="selectedStationId"
      @changed="handleBindingsChanged"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  CircleCheck,
  Connection,
  DataAnalysis,
  Link,
  Monitor,
  Refresh,
  SetUp,
} from '@element-plus/icons-vue'
import { getScenario, listScenarios, type ScenarioDetail, type ScenarioSummary } from '@/api/scenario'
import {
  applySimCalibration,
  fitSimCalibration,
  formatDeviation,
  type CalibrationApplyResult,
  type CalibrationFitResult,
} from '@/api/twin'
import { useWebSocket, wsConnected } from '@/utils/websocket'
import BindingsDialog from './BindingsDialog.vue'
import PlantTwinScene from './PlantTwinScene.vue'
import demoPlant from './demoPlant.json'
import {
  STATUS_COLORS,
  STATUS_LABEL_KEYS,
  STATUS_ORDER,
  applyTwinPointMessage,
  buildPlantLayout,
  findStation,
  formatDistribution,
  formatStationValue,
  simulateDemoTick,
  summarizeStates,
  type PlantLayout,
  type StationStateMap,
  type StationStatus,
} from './plantTwinModel'

const { t } = useI18n()

const DEMO_TICK_MS = 2000

const errorText = (err: unknown, fallback: string): string =>
  err instanceof Error && err.message ? err.message : fallback

const pad2 = (value: number): string => String(value).padStart(2, '0')
const formatTime = (ms: number): string => {
  const date = new Date(ms)
  return `${pad2(date.getHours())}:${pad2(date.getMinutes())}:${pad2(date.getSeconds())}`
}
const toIsoUtc = (date: Date): string =>
  `${date.getUTCFullYear()}-${pad2(date.getUTCMonth() + 1)}-${pad2(date.getUTCDate())}T${pad2(date.getUTCHours())}:${pad2(date.getUTCMinutes())}:${pad2(date.getUTCSeconds())}Z`

/* ==================== scenario / layout ==================== */

const layout = ref<PlantLayout>(buildPlantLayout(demoPlant))
const selectedScenarioId = ref('')
const simScenarios = ref<ScenarioSummary[]>([])
const loadingSimList = ref(false)
const simListError = ref('')
const loadingScenario = ref(false)
const scenarioError = ref('')
const bindingsVisible = ref(false)

const stationIds = computed(() => layout.value.stations.map((station) => station.id))
const stationOptions = computed(() => layout.value.stations.map((station) => ({ id: station.id, name: station.name })))

/* ==================== live state ==================== */

const states = ref<StationStateMap>({})
const selectedStationId = ref('')
const lastUpdated = ref<number | null>(null)
const liveConnected = wsConnected

const resetStates = () => {
  states.value = {}
  lastUpdated.value = null
  if (selectedStationId.value && !findStation(layout.value, selectedStationId.value)) {
    selectedStationId.value = ''
  }
}

const { disconnect } = useWebSocket((data: unknown) => {
  if (!data || typeof data !== 'object') return
  if ((data as { type?: unknown }).type !== 'twin.point.update') return
  const next = applyTwinPointMessage(states.value, data)
  if (next !== states.value) {
    states.value = next
    lastUpdated.value = Date.now()
  }
})

const handleSelectStation = (stationId: string) => {
  selectedStationId.value = stationId
}

const handleRowClick = (row: { id?: string }) => {
  if (row?.id) handleSelectStation(row.id)
}

const stateOf = (stationId: string): StationStatus => states.value[stationId]?.status ?? 'unknown'

const statusCounts = computed(() => summarizeStates(states.value, stationIds.value))

const selectedStation = computed(() => findStation(layout.value, selectedStationId.value) ?? null)
const detailState = computed(() => (selectedStationId.value ? states.value[selectedStationId.value] : undefined))
const detailStatus = computed<StationStatus>(() => detailState.value?.status ?? 'unknown')

const PROPERTY_PRIORITY = ['state', 'runState', 'status']
const propertyEntries = (stationId: string): Array<[string, unknown]> => {
  const properties = states.value[stationId]?.properties
  if (!properties) return []
  const keys = Object.keys(properties).sort((a, b) => {
    const ia = PROPERTY_PRIORITY.indexOf(a)
    const ib = PROPERTY_PRIORITY.indexOf(b)
    if (ia !== -1 || ib !== -1) return (ia === -1 ? 99 : ia) - (ib === -1 ? 99 : ib)
    return a.localeCompare(b)
  })
  return keys.map((key) => [key, properties[key]] as [string, unknown])
}
const detailProperties = computed(() => propertyEntries(selectedStationId.value))

/* ==================== demo mode ==================== */

const demoMode = ref(false)
let demoTimer: number | null = null

const runDemoTick = () => {
  states.value = simulateDemoTick(states.value, stationIds.value, Math.random, Date.now())
  lastUpdated.value = Date.now()
}
const stopDemo = () => {
  if (demoTimer !== null) {
    window.clearInterval(demoTimer)
    demoTimer = null
  }
}
const startDemo = () => {
  stopDemo()
  runDemoTick()
  demoTimer = window.setInterval(runDemoTick, DEMO_TICK_MS)
}
watch(demoMode, (on) => {
  if (on) startDemo()
  else stopDemo()
})

/* ==================== scenario loading ==================== */

const applyDemoScenario = () => {
  layout.value = buildPlantLayout(demoPlant)
  resetStates()
}

const handleScenarioChange = async (value: string) => {
  scenarioError.value = ''
  if (!value) {
    applyDemoScenario()
    return
  }
  loadingScenario.value = true
  try {
    const detail = await getScenario(value)
    const definition = detail.definition && Object.keys(detail.definition).length ? detail.definition : detail
    const next = buildPlantLayout(definition)
    if (!next.stations.length) throw new Error(t('方案不包含可渲染的工位'))
    layout.value = next
    resetStates()
  } catch (err) {
    scenarioError.value = errorText(err, t('加载方案失败'))
  } finally {
    loadingScenario.value = false
  }
}

/* ==================== calibration ==================== */

const calibrationScenarioId = ref('')
const calibrationStationId = ref('')
const calibrationDetail = ref<ScenarioDetail | null>(null)
const calibrationLoading = ref(false)
const calibrationError = ref('')
const now = new Date()
const calibrationFrom = ref(toIsoUtc(new Date(now.getTime() - 24 * 3600 * 1000)))
const calibrationTo = ref(toIsoUtc(now))
const calibrationWindow = ref('')

const calibrationScenarioDoc = computed(() => {
  const detail = calibrationDetail.value
  if (!detail) return null
  return detail.definition && Object.keys(detail.definition).length ? detail.definition : detail
})
const calibrationStations = computed(() =>
  calibrationScenarioDoc.value ? buildPlantLayout(calibrationScenarioDoc.value).stations.map((s) => ({ id: s.id, name: s.name })) : [],
)

const loadCalibrationScenario = async (scenarioId: string) => {
  if (!scenarioId) {
    calibrationDetail.value = null
    calibrationStationId.value = ''
    return
  }
  calibrationLoading.value = true
  calibrationError.value = ''
  try {
    const detail = await getScenario(scenarioId)
    calibrationDetail.value = detail
    const stations = calibrationStations.value
    if (!stations.some((station) => station.id === calibrationStationId.value)) {
      const preferred =
        stations.find((station) => station.id === selectedStationId.value)?.id || stations[0]?.id || ''
      calibrationStationId.value = preferred
    }
  } catch (err) {
    calibrationError.value = errorText(err, t('加载校准方案失败'))
  } finally {
    calibrationLoading.value = false
  }
}

watch(calibrationScenarioId, (id) => {
  loadCalibrationScenario(id)
})

const loadSimScenarios = async () => {
  loadingSimList.value = true
  simListError.value = ''
  try {
    simScenarios.value = await listScenarios()
  } catch (err) {
    simScenarios.value = []
    simListError.value = errorText(err, t('加载仿真方案列表失败（不影响内置示例）'))
  } finally {
    loadingSimList.value = false
  }
  const ids = simScenarios.value.map((item) => item.scenarioId)
  if (ids.length && !ids.includes(calibrationScenarioId.value)) {
    calibrationScenarioId.value = ids[0]
  } else if (!ids.length && calibrationScenarioId.value) {
    calibrationScenarioId.value = ''
  }
}

const refreshAll = async () => {
  await Promise.all([loadSimScenarios(), handleScenarioChange(selectedScenarioId.value)])
}

const fitting = ref(false)
const fitError = ref('')
const fitResult = ref<CalibrationFitResult | null>(null)
const applying = ref(false)
const applyError = ref('')
const applyResult = ref<CalibrationApplyResult | null>(null)

const canFit = computed(
  () =>
    !!calibrationScenarioId.value &&
    !!calibrationStationId.value &&
    !!calibrationFrom.value &&
    !!calibrationTo.value &&
    !fitting.value,
)

const handleFit = async () => {
  if (!calibrationScenarioId.value || !calibrationStationId.value) {
    ElMessage.warning(t('请选择仿真方案与工位'))
    return
  }
  fitting.value = true
  fitError.value = ''
  applyResult.value = null
  applyError.value = ''
  try {
    fitResult.value = await fitSimCalibration({
      scenarioId: calibrationScenarioId.value,
      stationId: calibrationStationId.value,
      from: calibrationFrom.value || '',
      to: calibrationTo.value || '',
      window: calibrationWindow.value || undefined,
    })
  } catch (err) {
    fitResult.value = null
    fitError.value = errorText(err, t('节拍拟合失败'))
  } finally {
    fitting.value = false
  }
}

const handleApply = async () => {
  const result = fitResult.value
  if (!result || !result.suggestedDistribution) return
  try {
    await ElMessageBox.confirm(
      t('确认将建议分布 {dist} 回写到方案 {scenario} 的工位 {station}？', {
        dist: formatDistribution(result.suggestedDistribution),
        scenario: result.scenarioId,
        station: result.stationId,
      }),
      t('应用校准'),
      { type: 'warning', confirmButtonText: t('确认回写'), cancelButtonText: t('取消') },
    )
  } catch {
    return
  }
  applying.value = true
  applyError.value = ''
  try {
    applyResult.value = await applySimCalibration({
      scenarioId: result.scenarioId,
      stationId: result.stationId,
      distribution: result.suggestedDistribution,
      approved: true,
    })
    ElMessage.success(t('校准已回写到仿真方案'))
    if (calibrationScenarioId.value === result.scenarioId) {
      await loadCalibrationScenario(result.scenarioId)
    }
  } catch (err) {
    applyError.value = errorText(err, t('应用校准失败'))
  } finally {
    applying.value = false
  }
}

/* ==================== misc ==================== */

const handleBindingsChanged = () => {
  // New/updated bindings take effect on the next telemetry record (backend snapshot cache is invalidated on CRUD).
}

onMounted(() => {
  loadSimScenarios()
})

onUnmounted(() => {
  stopDemo()
  disconnect()
})
</script>

<style scoped>
.plant-twin {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.pt-card {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 14px 16px;
  border-radius: 14px;
  border: 1px solid var(--border-light, #e5e7eb);
  background: var(--bg-card, #fff);
  box-shadow: var(--shadow-sm, 0 1px 2px rgba(15, 23, 42, 0.04));
}
.pt-toolbar-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px 10px;
}
.pt-label {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--text-secondary, #475569);
}
.pt-hint {
  font-size: 12px;
  color: var(--text-muted, #64748b);
}
.pt-spacer {
  flex: 1 1 auto;
}
.pt-live {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--text-muted, #64748b);
}
.pt-live i {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #94a3b8;
}
.pt-live.on {
  color: var(--success, #059669);
}
.pt-live.on i {
  background: #10b981;
  box-shadow: 0 0 0 3px rgba(16, 185, 129, 0.2);
}
.inline-error {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 7px 10px;
  border-radius: 8px;
  background: var(--danger-light, rgba(239, 68, 68, 0.1));
  color: var(--danger, #dc2626);
  font-size: 12.5px;
}
.pt-warn {
  margin: 0;
  padding: 7px 10px;
  border-radius: 8px;
  background: var(--warning-light, rgba(245, 158, 11, 0.12));
  color: var(--warning, #b45309);
  font-size: 12.5px;
}
.pt-main {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 330px;
  gap: 16px;
  align-items: stretch;
}
.pt-scene-card {
  min-width: 0;
  padding: 0;
  overflow: hidden;
  gap: 0;
}
.pt-scene-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px 14px;
  padding: 12px 16px;
  border-bottom: 1px solid var(--border-light, #e5e7eb);
}
.pt-scene-title {
  display: flex;
  align-items: baseline;
  gap: 8px;
  min-width: 0;
}
.pt-scene-name {
  font-size: 14.5px;
  font-weight: 600;
  color: var(--text-primary, #0f172a);
}
.pt-scene-id {
  font-size: 12px;
  color: var(--text-muted, #64748b);
}
.pt-legend {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px 12px;
}
.pt-legend-item {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 12px;
  color: var(--text-secondary, #475569);
  white-space: nowrap;
}
.pt-legend-item i {
  width: 8px;
  height: 8px;
  border-radius: 2px;
}
.pt-legend-item b {
  font-variant-numeric: tabular-nums;
  color: var(--text-primary, #0f172a);
}
.pt-scene-wrap {
  height: 480px;
  min-height: 360px;
}
.pt-scene-wrap > * {
  position: absolute;
  inset: 0;
}
.pt-scene-wrap {
  position: relative;
}
.pt-detail {
  gap: 10px;
  min-width: 0;
}
.pt-detail-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
}
.pt-detail-name {
  font-size: 16px;
  font-weight: 700;
  color: var(--text-primary, #0f172a);
}
.pt-detail-sub {
  margin-top: 2px;
  font-size: 12px;
  color: var(--text-muted, #64748b);
  word-break: break-all;
}
.pt-status-pill {
  display: inline-flex;
  align-items: center;
  padding: 2px 10px;
  border-radius: 999px;
  color: #fff;
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
  flex-shrink: 0;
}
.pt-status-pill.sm {
  padding: 1px 8px;
  font-size: 11px;
}
.pt-detail-grid {
  display: grid;
  grid-template-columns: 1fr;
  gap: 6px;
  margin: 0;
}
.pt-detail-grid > div {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 10px;
  padding-bottom: 5px;
  border-bottom: 1px dashed var(--border-light, #e5e7eb);
}
.pt-detail-grid dt {
  font-size: 12px;
  color: var(--text-muted, #64748b);
  white-space: nowrap;
}
.pt-detail-grid dd {
  margin: 0;
  font-size: 12.5px;
  color: var(--text-primary, #0f172a);
  text-align: right;
  word-break: break-word;
}
.pt-props-title {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--text-secondary, #475569);
}
.pt-props,
.pt-row-props {
  display: flex;
  flex-wrap: wrap;
  gap: 5px 6px;
}
.pt-prop-chip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 2px 7px;
  border-radius: 7px;
  background: var(--bg-hover, rgba(148, 163, 184, 0.14));
  font-size: 11.5px;
  white-space: nowrap;
}
.pt-prop-chip em {
  font-style: normal;
  color: var(--text-muted, #64748b);
}
.pt-prop-chip b {
  color: var(--text-primary, #0f172a);
  font-variant-numeric: tabular-nums;
}
.pt-empty-hint {
  font-size: 12.5px;
  line-height: 1.6;
  color: var(--text-muted, #64748b);
}
.pt-empty-detail {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 200px;
  text-align: center;
}
.pt-section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
}
.pt-section-title {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-size: 14.5px;
  font-weight: 600;
  color: var(--text-primary, #0f172a);
}
.pt-section-title .el-icon {
  color: var(--accent, #3b82f6);
}
.pt-section-meta {
  font-size: 12px;
  color: var(--text-muted, #64748b);
}
.pt-st-name {
  font-weight: 600;
  color: var(--text-primary, #0f172a);
}
.pt-st-id {
  font-size: 11.5px;
  color: var(--text-muted, #64748b);
}
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
}
.pt-muted {
  color: var(--text-muted, #64748b);
}
.pt-cal-form {
  display: flex;
  align-items: flex-end;
  flex-wrap: wrap;
  gap: 10px 12px;
}
.pt-cal-field {
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.pt-cal-field label {
  font-size: 12px;
  color: var(--text-muted, #64748b);
}
.pt-fit {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 12px;
  border-radius: 12px;
  background: var(--bg-hover, rgba(148, 163, 184, 0.1));
}
.pt-fit-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px 14px;
  font-size: 12.5px;
  color: var(--text-secondary, #475569);
}
.pt-fit-meta b {
  color: var(--text-primary, #0f172a);
}
.pt-note {
  font-size: 12.5px;
  color: var(--text-secondary, #475569);
}
.pt-stats {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 8px;
}
.pt-stat {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 8px 10px;
  border-radius: 10px;
  background: var(--bg-card, #fff);
  border: 1px solid var(--border-light, #e5e7eb);
}
.pt-stat span {
  font-size: 11.5px;
  color: var(--text-muted, #64748b);
}
.pt-stat b {
  font-size: 15px;
  color: var(--text-primary, #0f172a);
  font-variant-numeric: tabular-nums;
}
.pt-fit-compare {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
}
.pt-fit-box {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 9px 11px;
  border-radius: 10px;
  background: var(--bg-card, #fff);
  border: 1px solid var(--border-light, #e5e7eb);
  min-width: 0;
}
.pt-fit-box.suggested {
  border-color: rgba(16, 185, 129, 0.45);
}
.pt-fit-box-label {
  font-size: 11.5px;
  color: var(--text-muted, #64748b);
}
.pt-fit-box b {
  font-size: 13px;
  color: var(--text-primary, #0f172a);
  word-break: break-word;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
}
.pt-fit-box em {
  font-style: normal;
  font-size: 11.5px;
  color: var(--text-muted, #64748b);
}
.pt-apply-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}
.pt-apply-result {
  display: flex;
  flex-direction: column;
  gap: 5px;
  padding: 10px 12px;
  border-radius: 10px;
  background: rgba(16, 185, 129, 0.1);
  border: 1px solid rgba(16, 185, 129, 0.35);
}
.pt-apply-ok {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 600;
  color: #047857;
  word-break: break-word;
}
.pt-apply-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px 14px;
  font-size: 12px;
  color: var(--text-secondary, #475569);
}
.pt-apply-meta code {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
}
@media (max-width: 1100px) {
  .pt-main {
    grid-template-columns: 1fr;
  }
  .pt-stats {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
  .pt-fit-compare {
    grid-template-columns: 1fr;
  }
}
@media (max-width: 640px) {
  .pt-stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
