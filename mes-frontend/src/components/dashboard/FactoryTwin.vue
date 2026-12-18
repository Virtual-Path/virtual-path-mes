<template>
  <div class="factory-twin">
    <div class="ft-head">
      <div class="ft-head-left">
        <span class="ft-title">
          <el-icon :size="16"><Cpu /></el-icon>
          {{ $t('3D 工厂总览') }}
        </span>
        <span class="ft-live"><i></i> {{ $t('实时孪生') }}</span>
      </div>
      <div class="ft-kpis">
        <div class="ft-kpi ft-kpi-rate">
          <span class="ft-kpi-label">{{ $t('在线率') }}</span>
          <div class="ft-kpi-row">
            <span class="ft-kpi-val ok">{{ devices.length ? onlineRate + '%' : '--' }}</span>
            <span class="ft-kpi-bar"><i :style="{ width: onlineRate + '%' }"></i></span>
          </div>
        </div>
        <div class="ft-kpi">
          <span class="ft-kpi-label">{{ $t('平均温度') }}</span>
          <span class="ft-kpi-val">{{ avgTemp }}<em v-if="hasTemp">°C</em></span>
        </div>
        <div class="ft-kpi">
          <span class="ft-kpi-label">{{ $t('最高温度') }}</span>
          <span class="ft-kpi-val" :class="{ warn: maxTempOver }">{{ maxTemp }}<em v-if="hasTemp">°C</em></span>
        </div>
        <div class="ft-kpi">
          <span class="ft-kpi-label">{{ $t('平均转速') }}</span>
          <span class="ft-kpi-val">{{ avgSpeedText }}</span>
        </div>
      </div>
    </div>

    <!-- 3D 场景（内置图例与操作提示） -->
    <div class="ft-body">
      <Factory3D :devices="devices" :loading="loading" class="ft-3d" />
      <div class="ft-overlay-card" :class="{ 'has-alert': hasAlerts }">
        <div class="ft-oc-head">
          <span class="ft-oc-title"><span class="ft-oc-dot"></span>{{ hasAlerts ? $t('异常设备') : $t('设备状态') }}</span>
          <span class="ft-oc-count">{{ hasAlerts ? $t('{n} 台需关注', { n: abnormalCount }) : $t('全部正常') }}</span>
        </div>
        <div v-if="hasAlerts" class="ft-oc-list">
          <button
            v-for="d in abnormalList"
            :key="d.deviceCode || d.id"
            type="button"
            class="ft-oc-row"
            :title="$t('{name} · {status} · 点击查看设备详情', { name: d.deviceName || d.deviceCode, status: statusLabel(d.status) })"
            @click="goDevice(d)"
          >
            <span class="ft-oc-tag" :class="(d.status || '').toLowerCase()">{{ statusLabel(d.status) }}</span>
            <span class="ft-oc-name">{{ d.deviceName || d.deviceCode }}</span>
            <span class="ft-oc-temp">{{ fmtTemp(d.temperature) }}</span>
          </button>
          <button v-if="abnormalCount > abnormalList.length" type="button" class="ft-oc-more" @click="router.push('/device')">
            {{ $t('还有 {n} 台异常 · 查看全部', { n: abnormalCount - abnormalList.length }) }}
          </button>
        </div>
        <div v-else class="ft-oc-ok">{{ loading && !devices.length ? $t('正在同步设备状态…') : $t('全部设备运行正常') }}</div>
      </div>
    </div>

    <!-- 底部图表行（实色主题卡片，不遮挡 3D） -->
    <div class="ft-charts">
      <div class="ft-chart-card">
        <div class="ft-chart-head">
          <div class="ft-chart-title">
            <el-icon :size="13"><TrendCharts /></el-icon>
            {{ $t('设备转速对比') }}
          </div>
          <span class="ft-chart-meta">{{ $t('均速 {value}', { value: avgSpeedText }) }}</span>
        </div>
        <ChartMini :option="trendOption" :height="'130px'" />
      </div>
      <div class="ft-chart-card ft-chart-card--status">
        <div class="ft-chart-head">
          <div class="ft-chart-title">
            <el-icon :size="13"><PieChart /></el-icon>
            {{ $t('设备状态分布') }}
          </div>
          <span class="ft-chart-meta">{{ $t('运行率 {value}', { value: devices.length ? onlineRate + '%' : '--' }) }}</span>
        </div>
        <div class="ft-status-wrap">
          <div class="ft-donut-chart">
            <ChartMini :option="statusOption" :height="'130px'" />
            <div class="ft-donut-center">
              <b>{{ devices.length }}</b>
              <span>{{ $t('设备总数') }}</span>
            </div>
          </div>
          <div class="ft-status-legend">
            <div
              v-for="s in statusBreakdown"
              :key="s.key"
              class="ft-legend-row"
              :title="$t('{label} {count} 台，占比 {pct}%', { label: s.label, count: s.count, pct: s.pct })"
            >
              <span class="ft-legend-dot" :style="{ background: s.color }"></span>
              <span class="ft-legend-name">{{ s.label }}</span>
              <span class="ft-legend-val">{{ $t('{n} 台', { n: s.count }) }}<em> · {{ s.pct }}%</em></span>
            </div>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { Cpu, TrendCharts, PieChart } from '@element-plus/icons-vue'
import Factory3D from './Factory3D.vue'
import ChartMini from '@/components/common/ChartMini.vue'
import { useSettingsStore } from '@/stores/settings'

const props = defineProps<{
  devices: any[]
  trendOption: any
  statusOption: any
  loading?: boolean
}>()

const router = useRouter()
const { t } = useI18n()
const settingsStore = useSettingsStore()

const numberOf = (v: any) => {
  const n = Number(v)
  return v !== null && v !== undefined && Number.isFinite(n) ? n : null
}
const speeds = computed(() =>
  props.devices.map((d) => numberOf(d.speed)).filter((n): n is number => n !== null)
)
const temps = computed(() =>
  props.devices.map((d) => numberOf(d.temperature)).filter((n): n is number => n !== null)
)
const hasTemp = computed(() => temps.value.length > 0)

const onlineRate = computed(() => {
  if (!props.devices.length) return 0
  const online = props.devices.filter((d) => d.status === 'ONLINE').length
  return Math.round((online / props.devices.length) * 100)
})
const avgTemp = computed(() => {
  if (!temps.value.length) return '--'
  return (temps.value.reduce((a, b) => a + b, 0) / temps.value.length).toFixed(1)
})
const maxTemp = computed(() =>
  temps.value.length ? `${Math.round(Math.max(...temps.value))}` : '--'
)
const maxTempOver = computed(() => {
  if (!temps.value.length) return false
  const limit = Number(settingsStore.settings.tempThreshold) || 70
  return Math.max(...temps.value) > limit
})
const avgSpeed = computed(() =>
  speeds.value.length
    ? Math.round(speeds.value.reduce((a, b) => a + b, 0) / speeds.value.length)
    : 0
)
const avgSpeedText = computed(() =>
  props.devices.length ? `${avgSpeed.value} rpm` : '--'
)

const STATUS_META = [
  { key: 'ONLINE', label: '运行中', color: '#10b981' },
  { key: 'OFFLINE', label: '空闲', color: '#06b6d4' },
  { key: 'ALARM', label: '告警', color: '#ef4444' },
  { key: 'MAINTENANCE', label: '维护中', color: '#f59e0b' },
]
const statusBreakdown = computed(() => {
  const total = props.devices.length
  const counts: Record<string, number> = {}
  props.devices.forEach((d) => {
    counts[d.status] = (counts[d.status] || 0) + 1
  })
  return STATUS_META.map((m) => {
    const count = counts[m.key] || 0
    return { ...m, label: t(m.label), count, pct: total ? Math.round((count / total) * 100) : 0 }
  })
})

const abnormalList = computed(() =>
  props.devices.filter((d) => d.status === 'ALARM' || d.status === 'MAINTENANCE').slice(0, 2)
)
const abnormalCount = computed(
  () => props.devices.filter((d) => d.status === 'ALARM' || d.status === 'MAINTENANCE').length
)
const hasAlerts = computed(() => abnormalCount.value > 0)
const statusLabel = (s: string) =>
  t(({ ONLINE: '运行', OFFLINE: '空闲', ALARM: '告警', MAINTENANCE: '维护' } as Record<string, string>)[s] || '未知')
const fmtTemp = (t: any) => {
  const n = numberOf(t)
  return n === null ? '-' : `${Math.round(n)}°C`
}
const goDevice = (d: any) => {
  router.push({ path: '/device', query: { device: d.deviceCode || d.deviceName } })
}
</script>

<style scoped>
.factory-twin {
  position: relative;
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  background: var(--bg-card);
  border: 1px solid var(--border-light);
  border-radius: var(--radius-lg);
  overflow: hidden;
  animation: fadeIn 0.6s ease 0.15s both;
}
.factory-twin::before {
  content: '';
  position: absolute;
  inset: 0 0 auto 0;
  height: 1px;
  z-index: 5;
  background: linear-gradient(90deg, transparent, rgba(59, 130, 246, 0.7), rgba(34, 211, 238, 0.7), transparent);
}

.ft-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px 14px;
  padding: 9px 16px;
  border-bottom: 1px solid var(--border-light);
  position: relative;
  z-index: 6;
  flex-shrink: 0;
}
.ft-head-left { display: flex; align-items: center; gap: 10px; }
.ft-title {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-size: 15px;
  font-weight: 600;
  color: var(--text-primary);
}
.ft-title .el-icon { color: var(--accent); }
.ft-live {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 1px;
  color: var(--success);
  padding: 2px 8px;
  border: 1px solid var(--success);
  border-radius: 20px;
}
.ft-live i {
  width: 6px; height: 6px; border-radius: 50%;
  background: var(--success);
  animation: pulse-green 1.6s ease-in-out infinite;
}
.ft-kpis {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 6px 16px;
  margin-left: auto;
}
.ft-kpi {
  display: flex;
  flex-direction: column;
  gap: 1px;
  min-width: 0;
}
.ft-kpi-label {
  font-size: 10px;
  color: var(--text-muted);
  line-height: 1.2;
  letter-spacing: 0.2px;
  white-space: nowrap;
}
.ft-kpi-val {
  font-size: 13px;
  font-weight: 700;
  color: var(--text-primary);
  line-height: 1.3;
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}
.ft-kpi-val em {
  font-style: normal;
  font-size: 10px;
  font-weight: 500;
  color: var(--text-tertiary);
  margin-left: 2px;
}
.ft-kpi-val.ok { color: var(--success); }
.ft-kpi-val.warn { color: var(--warning); }
.ft-kpi-row {
  display: flex;
  align-items: center;
  gap: 7px;
}
.ft-kpi-bar {
  width: 56px;
  height: 4px;
  border-radius: 999px;
  background: var(--border-light);
  overflow: hidden;
}
.ft-kpi-bar i {
  display: block;
  height: 100%;
  border-radius: 999px;
  background: var(--accent);
  transition: width 0.3s ease;
}

/* 3D 场景区 */
.ft-body {
  position: relative;
  flex: 1;
  min-height: 140px;
}
.ft-3d {
  position: absolute;
  inset: 0;
}
.ft-overlay-card {
  position: absolute;
  top: 12px;
  left: 12px;
  z-index: 4;
  width: 224px;
  max-width: calc(100% - 96px);
  padding: 9px 10px;
  border-radius: 12px;
  background: var(--bg-card);
  border: 1px solid var(--border-color);
  box-shadow: var(--shadow-sm);
}
.ft-oc-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 6px;
}
.ft-oc-title {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 11.5px;
  font-weight: 700;
  color: var(--text-primary);
  white-space: nowrap;
}
.ft-oc-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--success);
  flex-shrink: 0;
}
.ft-overlay-card.has-alert .ft-oc-dot { background: var(--warning); }
.ft-oc-count {
  font-size: 10.5px;
  color: var(--text-tertiary);
  white-space: nowrap;
}
.ft-oc-list {
  display: flex;
  flex-direction: column;
  gap: 3px;
}
.ft-oc-row {
  display: flex;
  align-items: center;
  gap: 6px;
  width: 100%;
  padding: 4px 5px;
  border: 1px solid transparent;
  border-radius: 8px;
  background: transparent;
  color: inherit;
  font: inherit;
  text-align: left;
  cursor: pointer;
  transition: background 0.15s ease, border-color 0.15s ease;
}
.ft-oc-row:hover {
  background: var(--bg-hover);
  border-color: var(--border-light);
}
.ft-oc-tag {
  font-size: 10px;
  font-weight: 600;
  padding: 1px 6px;
  border-radius: 999px;
  flex-shrink: 0;
}
.ft-oc-tag.alarm { color: var(--danger); background: var(--danger-light); }
.ft-oc-tag.maintenance { color: var(--warning); background: var(--warning-light); }
.ft-oc-name {
  flex: 1;
  min-width: 0;
  font-size: 11.5px;
  color: var(--text-secondary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.ft-oc-temp {
  font-size: 10.5px;
  color: var(--text-tertiary);
  font-variant-numeric: tabular-nums;
  flex-shrink: 0;
}
.ft-oc-more {
  border: none;
  background: transparent;
  color: var(--accent);
  font-size: 10.5px;
  text-align: left;
  padding: 3px 5px 0;
  cursor: pointer;
}
.ft-oc-more:hover { text-decoration: underline; }
.ft-oc-ok {
  font-size: 11px;
  color: var(--text-tertiary);
  padding: 2px 0 1px;
  line-height: 1.5;
}

/* 底部图表行：实色主题卡片 */
.ft-charts {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
  padding: 10px 12px;
  border-top: 1px solid var(--border-light);
  flex-shrink: 0;
  background: var(--bg-card);
}
.ft-chart-card {
  background: var(--bg-hover);
  border: 1px solid var(--border-light);
  border-radius: var(--radius-md);
  padding: 8px 10px 4px;
  transition: border-color var(--transition-normal);
}
.ft-chart-card:hover { border-color: var(--accent); }
.ft-chart-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 2px;
}
.ft-chart-title {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  font-weight: 600;
  color: var(--text-primary);
}
.ft-chart-title .el-icon { color: var(--accent); }
.ft-chart-meta {
  font-size: 10px;
  color: var(--text-tertiary);
  white-space: nowrap;
  font-variant-numeric: tabular-nums;
}

/* 设备状态分布：环形图 + 外部图例 */
.ft-status-wrap {
  display: flex;
  align-items: center;
  gap: 2px;
  height: 130px;
}
.ft-donut-chart {
  position: relative;
  flex: 0 0 46%;
  min-width: 0;
  height: 130px;
}
.ft-donut-center {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  pointer-events: none;
  line-height: 1.1;
}
.ft-donut-center b {
  font-size: 18px;
  font-weight: 700;
  color: var(--text-primary);
  font-variant-numeric: tabular-nums;
}
.ft-donut-center span {
  font-size: 9px;
  color: var(--text-tertiary);
  margin-top: 3px;
}
.ft-status-legend {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding-left: 4px;
}
.ft-legend-row {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
  font-size: 11px;
}
.ft-legend-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  flex-shrink: 0;
}
.ft-legend-name {
  flex: 1;
  min-width: 0;
  color: var(--text-secondary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.ft-legend-val {
  color: var(--text-secondary);
  font-size: 10.5px;
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
  flex-shrink: 0;
}
.ft-legend-val em {
  font-style: normal;
  color: var(--text-muted);
}

@media (max-width: 640px) {
  .ft-kpis { gap: 6px 12px; }
  .ft-kpi-bar { width: 40px; }
  .ft-overlay-card {
    width: 196px;
    max-width: calc(100% - 96px);
  }
  .ft-charts { grid-template-columns: 1fr; }
}

@keyframes pulse-green {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.4; }
}
@keyframes fadeIn {
  from { opacity: 0; transform: translateY(12px); }
  to { opacity: 1; transform: translateY(0); }
}
</style>
