<template>
  <div class="factory-twin">
    <div class="ft-head">
      <div class="ft-head-left">
        <span class="ft-title">
          <el-icon :size="16"><Cpu /></el-icon>
          3D 工厂总览
        </span>
        <span class="ft-live"><i></i> 实时孪生</span>
      </div>
      <div class="ft-head-stats">
        <span class="ft-stat"><em>{{ devices.length }}</em> 设备</span>
        <span class="ft-stat ok"><em>{{ online }}</em> 运行</span>
        <span class="ft-stat idle"><em>{{ idle }}</em> 空闲</span>
        <span class="ft-stat alarm"><em>{{ alarm }}</em> 告警</span>
      </div>
    </div>

    <!-- 3D 场景（纯净，内置图例与操作提示） -->
    <div class="ft-body">
      <Factory3D :devices="devices" class="ft-3d" />
    </div>

    <!-- 底部图表行（实色主题卡片，不遮挡 3D） -->
    <div class="ft-charts">
      <div class="ft-chart-card">
        <div class="ft-chart-title">
          <el-icon :size="13"><TrendCharts /></el-icon>
          生产趋势
        </div>
        <ChartMini :option="trendOption" :height="'130px'" />
      </div>
      <div class="ft-chart-card">
        <div class="ft-chart-title">
          <el-icon :size="13"><PieChart /></el-icon>
          设备状态分布
        </div>
        <ChartMini :option="statusOption" :height="'130px'" />
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { Cpu, TrendCharts, PieChart } from '@element-plus/icons-vue'
import Factory3D from './Factory3D.vue'
import ChartMini from '@/components/common/ChartMini.vue'

const props = defineProps<{
  devices: any[]
  trendOption: any
  statusOption: any
}>()

const online = computed(() => props.devices.filter(d => d.status === 'ONLINE').length)
const idle = computed(() => props.devices.filter(d => d.status === 'OFFLINE').length)
const alarm = computed(() => props.devices.filter(d => d.status === 'ALARM').length)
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
  gap: 14px;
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
.ft-head-stats {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-left: auto;
}
.ft-stat {
  display: inline-flex;
  align-items: baseline;
  gap: 4px;
  font-size: 12px;
  color: var(--text-muted);
}
.ft-stat em {
  font-style: normal;
  font-size: 17px;
  font-weight: 700;
  color: var(--text-primary);
  font-variant-numeric: tabular-nums;
}
.ft-stat.ok em { color: var(--success); }
.ft-stat.idle em { color: var(--info); }
.ft-stat.alarm em { color: var(--danger); }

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
.ft-chart-title {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  font-weight: 600;
  color: var(--text-primary);
  margin-bottom: 2px;
}
.ft-chart-title .el-icon { color: var(--accent); }

@keyframes pulse-green {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.4; }
}
@keyframes fadeIn {
  from { opacity: 0; transform: translateY(12px); }
  to { opacity: 1; transform: translateY(0); }
}
</style>
