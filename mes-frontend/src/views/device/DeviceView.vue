<template>
  <div class="dt-page">
    <!-- ===== TOP BAR ===== -->
    <header class="dt-topbar">
      <div class="dt-topbar-left">
        <span class="dt-logo"><el-icon><Monitor /></el-icon> {{ $t('设备监控') }}</span>
      </div>
      <div v-if="viewMode === 'list'" class="dt-topbar-stats">
        <span v-for="s in stats" :key="s.label" class="dt-stats-badge" :class="s.theme">
          <span class="dt-badge-num">{{ s.value }}</span>{{ s.label }}
        </span>
      </div>
      <div v-else class="dt-topbar-spacer"></div>
      <div class="dt-topbar-right">
        <div class="dt-view-switch">
          <button :class="{ on: viewMode === '3d' }" @click="viewMode = '3d'"><el-icon size="14"><Grid /></el-icon> {{ $t('数字孪生') }}</button>
          <button :class="{ on: viewMode === 'list' }" @click="viewMode = 'list'"><el-icon size="14"><View /></el-icon> {{ $t('设备列表') }}</button>
        </div>
        <div v-if="viewMode === 'list'" class="dt-topbar-actions">
          <el-button v-if="canManageDevice" size="small" type="primary" class="dt-btn-add" @click="openDeviceForm()">
            <el-icon><Plus /></el-icon> {{ $t('新增设备') }}
          </el-button>
          <el-input v-model="searchKeyword" size="small" :placeholder="$t('搜索...')" clearable :prefix-icon="Search" style="width:150px" />
          <span v-for="f in filterChips" :key="f.key" class="dt-fchip" :class="{ on: statusFilter === f.key }" @click="statusFilter = f.key">{{ f.label }}</span>
        </div>
        <el-button text size="small" class="dt-btn-ai" @click="aiVisible = true">
          <el-icon><MagicStick /></el-icon> {{ $t('AI 助手') }}
        </el-button>
        <el-tooltip v-if="!settings.deviceControl" :content="$t('远程启停已在系统设置 → 设备管理中关闭')" placement="bottom">
          <span class="dt-ctrl-lock"><el-icon><Lock /></el-icon>{{ $t('控制已禁用') }}</span>
        </el-tooltip>
        <el-button text size="small" class="dt-btn-refresh" :aria-label="$t('刷新')" :title="$t('刷新')" @click="refresh"><el-icon><Refresh /></el-icon></el-button>
      </div>
    </header>

    <!-- ===== MAIN CONTENT ===== -->
    <div class="dt-main">
      <!-- 3D Scene -->
      <div v-if="viewMode === '3d'" class="dt-scene-wrap">
        <DigitalTwinScene :devices="deviceList" @select="handleDeviceSelect" @action="handle3DAction" />

        <!-- HUD: alarms panel -->
        <transition name="hud-fade">
          <div v-if="hudPanels.alarms" class="dt-hud dt-hud-alarms">
            <div class="dt-hud-head" @click="hudPanels.alarms = false">
              <el-icon><Warning /></el-icon>{{ $t('告警') }}<span class="dt-hud-badge">{{ alarmList.length }}</span>
              <el-icon class="dt-hud-close"><Close /></el-icon>
            </div>
            <div class="dt-hud-list">
              <div v-for="(a,i) in alarmList.slice(0,6)" :key="i" class="dt-hud-row" :class="getAlarmClass(a.level)">
                <span class="dt-hud-dot"></span><span>{{ a.message || a.deviceName }}</span>
              </div>
              <div v-if="!alarmList.length" class="dt-hud-none"><el-icon><CircleCheck /></el-icon> {{ $t('系统运行正常，暂无告警') }}</div>
            </div>
          </div>
        </transition>

        <!-- HUD: charts panel (bottom) -->
        <transition name="hud-slide">
          <div v-if="hudPanels.charts" class="dt-hud dt-hud-charts">
            <div class="dt-hud-chart-head">
              <span class="dt-hud-title"><i class="dt-hud-live"></i>{{ $t('性能趋势') }}</span>
              <div class="dt-hud-head-right">
                <span class="dt-hud-updated">{{ updatedText }}</span>
                <el-button text size="small" :aria-label="$t('关闭图表面板')" :title="$t('关闭图表面板')" @click="hudPanels.charts = false"><el-icon><Close /></el-icon></el-button>
              </div>
            </div>
            <div class="dt-chart-kpis">
              <div class="dt-kpi-cell"><b style="color:var(--accent)">{{ kpis.total }}</b><span>{{ $t('设备') }}</span></div>
              <div class="dt-kpi-cell"><b style="color:var(--success)">{{ kpis.running }}</b><span>{{ $t('运行') }}</span></div>
              <div class="dt-kpi-cell"><b style="color:var(--danger)">{{ kpis.fault }}</b><span>{{ $t('故障') }}</span></div>
              <div class="dt-kpi-cell"><b style="color:var(--info)">{{ kpis.util }}</b><span>{{ $t('平均利用率') }}</span></div>
            </div>
            <div class="dt-hud-chart-grid">
              <div class="dt-chart-card"><em>{{ $t('设备状态分布') }}</em><v-chart :option="statusOption" autoresize style="height:150px" /></div>
              <div class="dt-chart-card"><em>{{ $t('利用率 TOP') }}</em><v-chart :option="utilizationOption" autoresize style="height:150px" /></div>
            </div>
          </div>
        </transition>

        <!-- HUD control buttons -->
        <div class="dt-hud-btns">
          <button :class="{ on: hudPanels.alarms }" :aria-label="$t('告警面板')" :title="$t('告警面板')" @click="hudPanels.alarms = !hudPanels.alarms">
            <el-icon><Warning /></el-icon><span v-if="alarmList.length" class="dt-hud-dot-badge">{{ alarmList.length }}</span>
          </button>
          <button :class="{ on: hudPanels.charts }" :aria-label="$t('图表面板')" :title="$t('图表面板')" @click="hudPanels.charts = !hudPanels.charts">
            <el-icon><TrendCharts /></el-icon>
          </button>
        </div>

      </div>

      <!-- List view -->
      <div v-if="viewMode === 'list'" class="dt-list-wrap">
        <div v-if="filteredDevices.length === 0" class="dt-empty"><el-empty :description="$t('暂无设备数据')" :image-size="80" /></div>
        <div v-else class="dt-list-grid">
          <div v-for="(d,i) in pagedDevices" :key="d.id || i" class="dc-card" :class="{ 'dc-card--live': d.status === 'running', 'dc-card--stale': d.heartbeatOverdue }" @click="handleDetail(d)">
            <div class="dc-card-top">
              <div class="dc-card-info">
                <span class="dc-card-name">{{ d.name }}</span>
                <span class="dc-card-code">{{ d.code }}</span>
                <span v-if="d.protocol" class="dc-protocol-badge">{{ protocolLabel(d.protocol) }}</span>
              </div>
              <div class="dc-card-top-right">
                <span class="status-tag" :class="'status-tag--' + d.status"><i class="dc-status-dot" :class="'dc-status-dot--' + d.status"></i>{{ getStatusText(d.status) }}</span>
              </div>
            </div>
            <div class="dc-card-metrics">
              <div class="dc-metric">
                <span class="dc-m-val" :class="{ warn: isTempWarn(d.temperature), hot: isTempHot(d.temperature), 'dc-flash': d.tempFlash }">{{ fmtTemp(d.temperature) }}</span>
                <span class="dc-m-unit">{{ $t('°C 温度') }}</span>
              </div>
              <div class="dc-metric">
                <span class="dc-m-val" :class="{ 'dc-flash': d.speedFlash }">{{ d.speed || 0 }}</span>
                <span class="dc-m-unit">{{ $t('rpm 转速') }}</span>
              </div>
              <div class="dc-metric">
                <span class="dc-m-val" :class="{ 'dc-flash': d.powerFlash }">{{ d.power ?? '--' }}</span>
                <span class="dc-m-unit">{{ $t('kW 功率') }}</span>
              </div>
              <div class="dc-metric">
                <span class="dc-m-val">{{ d.efficiency || '0%' }}</span>
                <span class="dc-m-unit">OEE</span>
              </div>
            </div>
            <div class="dc-card-progress">
              <div class="dc-progress-info">
                <span class="dc-progress-label">{{ $t('利用率') }}</span>
                <span class="dc-progress-value">{{ d.utilization || '0%' }}</span>
              </div>
              <div class="dc-progress-bar"><div class="dc-progress-fill" :style="{ width: (parseInt(d.utilization)||0)+'%' }"></div></div>
            </div>
            <div class="dc-card-spark">
              <span class="dc-spark-label">{{ $t('温度趋势') }}</span>
              <svg v-if="d.spark && d.spark.length > 1" :viewBox="`0 0 ${sparkW} ${sparkH}`" preserveAspectRatio="none" class="dc-spark-svg">
                <polyline :points="sparkPoints(d.spark)" fill="none" stroke="#f59e0b" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" />
              </svg>
              <span v-else class="dc-spark-empty">{{ $t('等待数据...') }}</span>
              <span class="dc-spark-time" :class="{ overdue: d.heartbeatOverdue }"><el-icon size="11"><Timer /></el-icon> {{ d.heartbeatText || '--' }}</span>
            </div>
            <div class="dc-card-foot" @click.stop>
              <el-tooltip v-if="settings.deviceControl && d.status==='running'" :content="$t('停止设备')" placement="top">
                <el-button size="small" circle type="danger" plain :aria-label="$t('停止设备')" :title="$t('停止设备')" @click="handleStop(d)"><el-icon><VideoPause /></el-icon></el-button>
              </el-tooltip>
              <el-tooltip v-if="settings.deviceControl && d.status==='idle'" :content="$t('启动设备')" placement="top">
                <el-button size="small" circle type="success" plain :aria-label="$t('启动设备')" :title="$t('启动设备')" @click="handleStart(d)"><el-icon><VideoPlay /></el-icon></el-button>
              </el-tooltip>
              <el-tooltip :content="$t('故障预测')" placement="top">
                <el-button size="small" circle type="primary" plain :aria-label="$t('故障预测')" :title="$t('故障预测')" @click="handleCardPredict(d)"><el-icon><Cpu /></el-icon></el-button>
              </el-tooltip>
              <el-tooltip :content="$t('SPC 过程能力分析')" placement="top">
                <el-button size="small" circle plain :aria-label="$t('SPC 过程能力分析')" :title="$t('SPC 过程能力分析')" @click="handleCardAI(d, 'spc')"><el-icon><Histogram /></el-icon></el-button>
              </el-tooltip>
              <el-tooltip :content="$t('能耗优化分析')" placement="top">
                <el-button size="small" circle plain :aria-label="$t('能耗优化分析')" :title="$t('能耗优化分析')" @click="handleCardAI(d, 'energy')"><el-icon><Lightning /></el-icon></el-button>
              </el-tooltip>
              <el-tooltip :content="$t('AI 智能建议')" placement="top">
                <el-button size="small" circle plain :aria-label="$t('AI 智能建议')" :title="$t('AI 智能建议')" @click="handleCardAI(d, 'llm')"><el-icon><ChatLineRound /></el-icon></el-button>
              </el-tooltip>
              <div class="dc-foot-spacer"></div>
              <template v-if="canManageDevice">
                <el-tooltip :content="$t('编辑设备')" placement="top">
                  <el-button size="small" circle plain :aria-label="$t('编辑设备')" :title="$t('编辑设备')" @click="openDeviceForm(d)"><el-icon><Edit /></el-icon></el-button>
                </el-tooltip>
                <el-tooltip :content="$t('删除设备')" placement="top">
                  <el-button size="small" circle type="danger" plain :aria-label="$t('删除设备')" :title="$t('删除设备')" @click="handleDeleteDevice(d)"><el-icon><Delete /></el-icon></el-button>
                </el-tooltip>
              </template>
              <el-tooltip :content="$t('查看详情')" placement="top">
                <el-button size="small" circle plain :aria-label="$t('查看详情')" :title="$t('查看详情')" @click="handleDetail(d)"><el-icon><View /></el-icon></el-button>
              </el-tooltip>
            </div>
          </div>
        </div>
        <div v-if="filteredDevices.length > pageSize" class="dt-list-pager">
          <el-pagination v-model:current-page="page" small :total="filteredDevices.length" :page-size="pageSize" layout="total, prev, pager, next" background />
        </div>
      </div>
    </div>

    <!-- DIALOGS -->
    <el-dialog v-model="detailVisible" :title="$t('设备详情')" width="860px" destroy-on-close class="device-detail-dlg" :close-on-click-modal="false">
      <div v-if="detailData" class="dt-dlg-det">
        <div class="dt-dlg-det-head">
          <div class="dt-dlg-det-avatar"><el-icon size="26"><Monitor /></el-icon></div>
          <div><strong>{{ detailData.name }}</strong><br><small>{{ detailData.code }}<template v-if="detailData.deviceType"> · {{ detailData.deviceType }}</template><template v-if="detailData.protocol"> · {{ protocolLabel(detailData.protocol) }}</template></small></div>
          <el-tag :type="getStatusType(detailData.status)" size="large">{{ getStatusText(detailData.status) }}</el-tag>
        </div>
        <div class="dt-dlg-det-kpis">
          <div v-for="kv in [[$t('利用率'), detailData.utilization + '%'], [$t('温度'), fmtTemp(detailData.temperature) + '°C'], [$t('功率'), detailData.power + 'kW'], ['OEE', (detailData.efficiency || 0) + '%']]" :key="kv[0]" class="dt-dlg-det-kpi">
            <strong>{{ kv[1] }}</strong><span>{{ kv[0] }}</span>
          </div>
        </div>

        <!-- 历史使用情况 -->
        <div class="dt-dlg-section">
          <div class="dt-dlg-sec-head">
            <span class="dt-dlg-sec-title"><el-icon><TrendCharts /></el-icon> {{ $t('历史使用情况') }}</span>
            <div class="dt-dlg-range">
              <button v-for="r in historyRanges" :key="r.hours" :class="{ on: historyHours === r.hours }" @click="switchHistoryRange(r.hours)">{{ r.label }}</button>
              <el-button size="small" text :icon="Refresh" @click="loadDeviceHistory(true)">{{ $t('刷新') }}</el-button>
            </div>
          </div>

          <div v-if="historyLoading" class="dt-dlg-hist-loading"><el-icon class="is-loading"><Loading /></el-icon> {{ $t('加载历史数据...') }}</div>
          <div v-else-if="!historyEnabled" class="dt-dlg-hist-empty">
            <el-empty :description="$t('InfluxDB 未配置，无法加载历史遥测（设置 INFLUXDB_URL/INFLUXDB_TOKEN 环境变量）')" :image-size="70" />
          </div>
          <div v-else-if="!hasHistorySeries" class="dt-dlg-hist-empty">
            <el-empty :description="$t('暂无历史数据（启动设备模拟后自动采集）')" :image-size="70" />
          </div>
          <template v-else>
            <div class="dt-dlg-chart-row">
              <div class="dt-dlg-chart">
                <em>{{ $t('温度趋势 °C') }}</em>
                <v-chart :option="tempTrendOption" autoresize style="height:150px" />
              </div>
              <div class="dt-dlg-chart">
                <em>{{ $t('转速趋势 rpm') }}</em>
                <v-chart :option="speedTrendOption" autoresize style="height:150px" />
              </div>
            </div>
            <div class="dt-dlg-chart-row">
              <div class="dt-dlg-chart">
                <em>{{ $t('功率趋势 kW') }}</em>
                <v-chart :option="powerTrendOption" autoresize style="height:140px" />
              </div>
              <div class="dt-dlg-chart">
                <em>{{ $t('历史状态分布') }}</em>
                <v-chart :option="statusDistOption" autoresize style="height:140px" />
              </div>
            </div>
            <div class="dt-dlg-hist-stats">
              <div v-for="s in historyStats" :key="s.label" class="dt-dlg-hist-stat">
                <strong>{{ s.value }}</strong><span>{{ s.label }}</span>
              </div>
            </div>
          </template>
        </div>

        <div class="dt-dlg-ai-btns">
          <el-button type="warning" @click="handlePredict(detailData)"><el-icon><Cpu /></el-icon> {{ $t('故障预测') }}</el-button>
          <el-button @click="handleCardAI(detailData, 'spc')"><el-icon><Histogram /></el-icon> {{ $t('SPC分析') }}</el-button>
          <el-button @click="handleCardAI(detailData, 'energy')"><el-icon><Lightning /></el-icon> {{ $t('能耗优化') }}</el-button>
          <el-button type="primary" @click="handleCardAI(detailData, 'llm')"><el-icon><ChatLineRound /></el-icon> {{ $t('AI建议') }}</el-button>
        </div>
      </div>
    </el-dialog>

    <el-dialog v-model="predictVisible" :title="$t('AI预测分析')" width="440px">
      <div v-if="predictData" style="text-align:center">
        <el-icon size="42" :color="predictData.faultLevel==='danger'?'var(--danger)':predictData.faultLevel==='warning'?'var(--warning)':'var(--success)'"><Cpu /></el-icon>
        <h3 style="margin:8px 0">{{ predictData.deviceName }}</h3>
        <el-result :icon="predictData.faultLevel==='danger'?'error':'success'" :title="$t('预测结果')" :sub-title="predictData.message">
          <template #extra><el-tag :type="predictData.faultLevel">{{ predictData.confidence }}</el-tag></template>
        </el-result>
        <div v-if="predictData.riskFactors?.length" style="margin-top:8px">
          <el-tag v-for="(f,i) in predictData.riskFactors" :key="i" type="warning" size="small" style="margin:2px">{{ f.description||f.factor }}</el-tag>
        </div>
      </div>
    </el-dialog>

    <el-dialog v-model="aiAnalysisVisible" :title="aiDialogTitle" width="680px" destroy-on-close class="ai-dlg" :close-on-click-modal="false">
      <div v-if="aiAnalysisLoading" class="dt-loading"><el-icon class="is-loading" size="32"><Loading /></el-icon><p>{{ $t('AI分析中...') }}</p></div>

      <!-- History list (shown when no active result) -->
      <div v-else-if="!aiAnalysisResult && !aiAnalysisLoading" class="ai-prompt-area">
        <div v-if="filteredHistory.length" class="ai-history-panel">
          <div class="ai-subtitle">{{ historySubtitle }}</div>
          <div
            v-for="(h, i) in filteredHistory.slice(0, 8)"
            :key="i"
            class="ai-hi-row"
            @click="aiAnalysisResult = h.data; currentAnalysisType = h.type"
          >
            <span class="ai-hi-tag" :class="h.type">{{ aiTypeLabel(String(h.type)) }}</span>
            <span class="ai-hi-name">{{ h.deviceName }}</span>
            <span class="ai-hi-time">{{ fmtTime(h.ts) }}</span>
            <button class="ai-hi-del" :title="$t('删除记录')" :aria-label="$t('删除记录')" @click="removeHistory(h, $event)"><el-icon :size="13"><Close /></el-icon></button>
          </div>
        </div>
        <div class="ai-device-card">
          <div class="ai-dc-head">
            <span class="ai-dc-icon"><el-icon :size="18"><Cpu /></el-icon></span>
            <div>
              <strong>{{ detailData?.name || $t('选择设备') }}</strong>
              <small>{{ getStatusText(detailData?.status || '') }}</small>
            </div>
          </div>
          <div class="ai-dc-metrics">
            <span>{{ $t('温度') }} {{ fmtTemp(detailData?.temperature) }}°C</span>
            <span>{{ $t('转速') }} {{ detailData?.speed ?? '--' }} rpm</span>
            <span>{{ $t('功率') }} {{ detailData?.power ?? '--' }} kW</span>
            <span>{{ $t('利用率') }} {{ detailData?.utilization || '0%' }}</span>
          </div>
          <div v-if="!quickType" class="ai-dc-actions">
            <el-button size="small" @click="handleSPCAnalysis"><el-icon><Histogram /></el-icon> {{ $t('SPC分析') }}</el-button>
            <el-button size="small" @click="handleEnergyOptimization"><el-icon><Lightning /></el-icon> {{ $t('能耗优化') }}</el-button>
            <el-button size="small" @click="handleCapacityPrediction"><el-icon><TrendCharts /></el-icon> {{ $t('产能预测') }}</el-button>
            <el-button size="small" type="primary" @click="handleLLMChat"><el-icon><ChatLineRound /></el-icon> {{ $t('AI建议') }}</el-button>
          </div>
          <div v-else class="ai-dc-actions">
            <el-button size="small" type="primary" @click="handleQuickAnalysis">{{ quickBtn.cta }}</el-button>
          </div>
        </div>
      </div>

      <!-- Result area -->
      <div v-if="!aiAnalysisLoading && aiAnalysisResult" class="ai-result-area">
        <button class="ai-back-btn" @click="aiAnalysisResult = null"><el-icon :size="14"><DArrowLeft /></el-icon> {{ $t('返回') }}</button>

        <template v-if="currentAnalysisType === 'spc'">
          <div class="ai-result-card">
            <div class="ai-rc-head accent">{{ $t('SPC 制程能力分析') }} <span class="ai-rc-src">· {{ aiAnalysisResult.parameter_name || aiAnalysisResult.parameter }}</span></div>
            <div class="ai-rc-body">
              <!-- KPI 行 -->
              <div class="ai-spc-kpis">
                <div class="ai-cpk-badge" :class="(aiAnalysisResult.capability?.level || aiAnalysisResult.process_capability || '').toLowerCase()">{{ (aiAnalysisResult.capability?.cpk || aiAnalysisResult.cpk)?.toFixed(2) }}</div>
                <div class="ai-spc-kpi">
                  <label>{{ $t('过程能力等级') }}</label><span class="ai-cpk-level" :class="(aiAnalysisResult.capability?.level || '').toLowerCase()">{{ capLevelLabel(aiAnalysisResult.capability?.level) }}</span>
                  <small>{{ $t('CPK 90%置信区间 [{min} ~ {max}]', { min: aiAnalysisResult.capability?.cpk_ci?.[0], max: aiAnalysisResult.capability?.cpk_ci?.[1] }) }}</small>
                </div>
              </div>
              <div class="ai-stats-row">
                <div><label>CP</label><span>{{ aiAnalysisResult.capability?.cp }}</span></div>
                <div><label>{{ $t('PPK(长期)') }}</label><span>{{ aiAnalysisResult.capability?.ppk }}</span></div>
                <div><label>{{ $t('CPM(目标)') }}</label><span>{{ aiAnalysisResult.capability?.cpm }}</span></div>
                <div><label>{{ $t('均值') }}</label><span>{{ aiAnalysisResult.statistics?.mean }}</span></div>
                <div><label>{{ $t('标准差') }}</label><span>{{ aiAnalysisResult.statistics?.std }}</span></div>
                <div><label>{{ $t('稳定性') }}</label><span>{{ ((aiAnalysisResult.stability || 0) * 100).toFixed(0) }}%</span></div>
              </div>
              <div v-if="aiAnalysisResult.specification" class="ai-spec-line">
                {{ $t('规格限') }} <b>LSL {{ aiAnalysisResult.specification.lsl }}</b> / {{ $t('目标') }} {{ aiAnalysisResult.specification.target }} / <b>USL {{ aiAnalysisResult.specification.usl }}</b>
                <em>{{ aiAnalysisResult.spec_source }}</em>
                <span v-if="aiAnalysisResult.statistics?.normal_distribution" class="ai-spec-normal">{{ $t('正态') }}</span>
                <span v-else class="ai-spec-nonormal">{{ $t('非正态 (偏度{skew})', { skew: aiAnalysisResult.statistics?.skewness }) }}</span>
              </div>

              <!-- SVG 控制图 -->
              <div class="ai-sec-title">{{ $t('控制图 (I-MR 单值图)') }}</div>
              <svg class="ai-chart" viewBox="0 0 340 150" preserveAspectRatio="none">
                <line x1="20" x2="320" y1="10" y2="10" class="ai-chart-limit"/>
                <line x1="20" x2="320" y1="25" y2="25" class="ai-chart-warn"/>
                <line x1="20" x2="320" y1="40" y2="40" class="ai-chart-zone"/>
                <line x1="20" x2="320" y1="55" y2="55" class="ai-chart-cl"/>
                <line x1="20" x2="320" y1="70" y2="70" class="ai-chart-zone"/>
                <line x1="20" x2="320" y1="85" y2="85" class="ai-chart-warn"/>
                <line x1="20" x2="320" y1="100" y2="100" class="ai-chart-limit"/>
                <polyline :points="spcChart.points" class="ai-chart-line" fill="none"/>
                <circle v-for="(p, i) in spcChart.dots" :key="i" :cx="p.x" :cy="p.y" r="2.6" :class="p.out ? 'ai-chart-dot-out' : 'ai-chart-dot'"/>
                <text x="14" y="13" class="ai-chart-txt">UCL {{ aiAnalysisResult.control_limits?.[0]?.value }}</text>
                <text x="14" y="58" class="ai-chart-txt">CL {{ aiAnalysisResult.control_limits?.[2]?.value }}</text>
                <text x="14" y="103" class="ai-chart-txt">LCL {{ aiAnalysisResult.control_limits?.[4]?.value }}</text>
              </svg>
              <div class="ai-chart-note">{{ aiAnalysisResult.chart_recommendation }}</div>

              <!-- 直方图 -->
              <div class="ai-sec-title">{{ $t('分布直方图') }}</div>
              <div v-if="aiAnalysisResult.histogram" class="ai-histogram">
                <div v-for="(b, i) in aiAnalysisResult.histogram" :key="i" class="ai-hist-bar" :title="$t('{range}: {count}个', { range: b.range, count: b.count })">
                  <div class="ai-hist-col" :style="{ height: Math.max(6, b.count / spcHistMax * 60) + 'px' }"></div>
                  <span>{{ b.count }}</span>
                </div>
              </div>

              <!-- Western Electric 规则检测 -->
              <div class="ai-sec-title">{{ $t('Western Electric 规则检测') }} <span class="ai-rule-count" :class="aiAnalysisResult.rules_violated?.length ? 'hit' : 'ok'">{{ $t('{n}/8 命中', { n: aiAnalysisResult.rules_violated?.length || 0 }) }}</span></div>
              <div class="ai-we-rules">
                <div v-for="r in aiAnalysisResult.we_rules" :key="r.id" class="ai-we-rule" :class="{ hit: isRuleViolated(r.id) }">
                  <span class="ai-we-id">{{ r.id }}</span>
                  <span class="ai-we-name">{{ r.name }}</span>
                  <span class="ai-we-desc">{{ r.desc }}</span>
                </div>
              </div>
              <div v-if="aiAnalysisResult.rules_violated?.length" class="ai-we-hit">
                <div v-for="h in aiAnalysisResult.rules_violated" :key="h.id" class="ai-we-hit-item"><el-icon><Warning /></el-icon><span>{{ h.id }} {{ h.name }} — {{ h.detail }}</span></div>
              </div>

              <!-- 5M1E 建议 -->
              <div class="ai-sec-title">{{ $t('5M1E 改进建议') }}</div>
              <ul class="ai-5m1e">
                <li v-for="(rc, i) in aiAnalysisResult.recommendations" :key="i">{{ rc }}</li>
              </ul>

              <!-- 抽样计划 -->
              <div v-if="aiAnalysisResult.sampling_plan" class="ai-sampling">
                <div class="ai-sec-title">{{ $t('监控抽样计划') }}</div>
                <el-tag v-for="(v, k) in aiAnalysisResult.sampling_plan" :key="k" size="small" effect="plain" style="margin:2px">{{ samplingLabel(k) }}: {{ v }}</el-tag>
              </div>
            </div>
          </div>
        </template>

        <template v-else-if="currentAnalysisType === 'energy'">
          <div class="ai-result-card">
            <div class="ai-rc-head warning">{{ $t('能耗优化分析') }} <span v-if="aiAnalysisResult.data_source === 'mysql_realtime'" class="ai-rc-src">{{ $t('· 实时遥测数据') }}</span><span v-else class="ai-rc-src">{{ $t('· 请求参数估算') }}</span></div>
            <div class="ai-rc-body">
              <!-- KPI 四宫格 -->
              <div class="ai-kpi-grid">
                <div class="ai-kpi-cell"><span class="kpi-val">{{ aiAnalysisResult.kpis?.savings_pct ?? aiAnalysisResult.estimated_energy_savings_pct }}%</span><small>{{ $t('节能潜力') }}</small></div>
                <div class="ai-kpi-cell"><span class="kpi-val">{{ aiAnalysisResult.kpis?.monthly_savings_kwh ?? aiAnalysisResult.estimated_monthly_savings_kwh }} kWh</span><small>{{ $t('月省电量') }}</small></div>
                <div class="ai-kpi-cell"><span class="kpi-val">¥{{ aiAnalysisResult.kpis?.monthly_savings_cost ?? aiAnalysisResult.estimated_monthly_savings_cost ?? '--' }}</span><small>{{ $t('月省成本') }}</small></div>
                <div class="ai-kpi-cell"><span class="kpi-val">{{ aiAnalysisResult.kpis?.co2_reduction_kg ?? '--' }} kg</span><small>{{ $t('CO₂减排/月') }}</small></div>
              </div>
              <div v-if="aiAnalysisResult.baseline" class="ai-kpi-sub">
                {{ $t('基线 {base} kWh/月 · 负载率 {load}% · 单位能耗 {before} → {after} kWh/件', { base: aiAnalysisResult.baseline.monthly_baseline_kwh, load: (aiAnalysisResult.baseline.load_factor * 100).toFixed(0), before: aiAnalysisResult.baseline.specific_energy_before, after: aiAnalysisResult.baseline.specific_energy_after }) }}
              </div>

              <!-- 优化策略构成 -->
              <div v-if="aiAnalysisResult.optimization_breakdown" class="ai-sec-title">{{ $t('优化策略构成') }}</div>
              <div v-if="aiAnalysisResult.optimization_breakdown" class="ai-breakdown">
                <div v-for="b in aiAnalysisResult.optimization_breakdown" :key="b.strategy" class="ai-bd-row">
                  <span class="ai-bd-name">{{ b.strategy }}<em>{{ b.phase }}</em></span>
                  <span class="ai-bd-bar"><i :style="{ width: breakdownPct(b) }"></i></span>
                  <span class="ai-bd-val">{{ b.savings_kwh > 0 ? b.savings_kwh + ' kWh' : '—' }}<small>{{ b.savings_cost > 0 ? '¥' + b.savings_cost : '' }}</small></span>
                </div>
              </div>

              <!-- 参数对比 -->
              <div class="ai-sec-title">{{ $t('参数调优建议') }}</div>
              <table class="ai-param-table">
                <thead><tr><th>{{ $t('参数') }}</th><th>{{ $t('当前值') }}</th><th>{{ $t('推荐值') }}</th><th>{{ $t('变化') }}</th></tr></thead>
                <tbody>
                  <tr><td>{{ $t('转速') }}</td><td>{{ aiAnalysisResult.current_parameters?.speed }} rpm</td><td>{{ aiAnalysisResult.recommended_parameters?.speed }} rpm</td><td class="ai-delta">{{ aiAnalysisResult.parameter_changes?.speed }}</td></tr>
                  <tr><td>{{ $t('温度') }}</td><td>{{ aiAnalysisResult.current_parameters?.temperature }}°C</td><td>{{ aiAnalysisResult.recommended_parameters?.temperature }}°C</td><td class="ai-delta">{{ aiAnalysisResult.parameter_changes?.temperature }}</td></tr>
                  <tr><td>{{ $t('功率') }}</td><td>{{ aiAnalysisResult.current_parameters?.power }} kW</td><td>{{ aiAnalysisResult.recommended_parameters?.power }} kW</td><td class="ai-delta">{{ aiAnalysisResult.parameter_changes?.power }}</td></tr>
                </tbody>
              </table>

              <!-- 削峰填谷 -->
              <div class="ai-sec-title">{{ $t('削峰填谷 · 分时电价策略') }}</div>
              <div v-if="aiAnalysisResult.tou_schedule" class="ai-tou-row">
                <div v-for="(cell, k) in aiAnalysisResult.tou_schedule" :key="k" class="ai-tou-cell" :class="String(k)">
                  <div class="ai-tou-head"><span class="ai-tou-tag" :class="String(k)">{{ touLabel(String(k)) }}</span><b>¥{{ cell.price }}/kWh</b></div>
                  <div class="ai-tou-hours">{{ cell.hours }}</div>
                  <div class="ai-tou-action">{{ cell.action }}</div>
                </div>
              </div>

              <!-- 实施路线图 -->
              <div class="ai-sec-title">{{ $t('实施路线图') }}</div>
              <div v-if="aiAnalysisResult.roadmap" class="ai-roadmap">
                <div v-for="(rp, i) in aiAnalysisResult.roadmap" :key="i" class="ai-rm-item">
                  <div class="ai-rm-phase">{{ rp.phase }}</div>
                  <div class="ai-rm-body">
                    <div class="ai-rm-head"><span class="ai-rm-duration">{{ rp.duration }}</span><span class="ai-rm-saving">{{ rp.expected_savings }} {{ $t('节能') }}</span></div>
                    <div class="ai-rm-actions"><el-tag v-for="a in rp.actions" :key="a" size="small" effect="plain">{{ a }}</el-tag></div>
                    <div class="ai-rm-kpis"><small>{{ $t('验收KPI') }}: {{ rp.kpis.join(' / ') }}</small></div>
                  </div>
                </div>
              </div>

              <!-- 风险提示 -->
              <div v-if="aiAnalysisResult.risk_and_notes" class="ai-risks">
                <div class="ai-sec-title">{{ $t('风险与注意事项') }}</div>
                <ul><li v-for="(n, i) in aiAnalysisResult.risk_and_notes" :key="i">{{ n }}</li></ul>
              </div>
            </div>
          </div>
        </template>

        <template v-else-if="currentAnalysisType === 'capacity'">
          <div class="ai-result-card">
            <div class="ai-rc-head success">{{ $t('产能预测') }}</div>
            <div class="ai-rc-body">
              <div class="ai-energy-kpis">
                <div><span class="kpi-val">{{ aiAnalysisResult.summary?.total || aiAnalysisResult.total_predicted }}</span><small>{{ $t('总产量') }}</small></div>
                <div><span class="kpi-val">{{ aiAnalysisResult.summary?.daily_avg || aiAnalysisResult.average_daily }}</span><small>{{ $t('日均') }}</small></div>
              </div>
            </div>
          </div>
        </template>

        <template v-else>
          <div class="ai-result-card">
            <div class="ai-rc-head accent">{{ $t('AI 智能建议') }} — {{ detailData?.name }}</div>
            <div class="ai-rc-body ai-llm-body" v-html="aiAdviceHtml(aiAnalysisResult)"></div>
          </div>
        </template>

        <div class="ai-result-meta">
          <el-tag size="small" :type="detailData?.status === 'running' ? 'success' : 'info'">{{ getStatusText(detailData?.status || '') }}</el-tag>
          <span>{{ detailData?.name }}</span>
          <span>{{ fmtTemp(detailData?.temperature) }}°C</span>
        </div>
      </div>  <!-- end ai-result-area -->

      <!-- Generic / Other Result -->
      <div v-else-if="aiAnalysisResult" class="dt-ai-result">
        <div v-if="aiAnalysisResult.success === false" class="dt-ai-warn">
          <el-icon><Warning /></el-icon> {{ aiAnalysisResult.message || $t('服务暂不可用') }}
        </div>
        <div v-else class="dt-ai-raw">{{ JSON.stringify(aiAnalysisResult, null, 2) }}</div>
      </div>
      <template #footer><el-button @click="aiAnalysisVisible=false">{{ $t('关闭') }}</el-button></template>
    </el-dialog>

    <el-dialog v-model="deviceFormVisible" :title="deviceForm.id ? $t('编辑设备') : $t('新增设备')" width="620px" append-to-body class="theme-dialog entity-dialog" :close-on-click-modal="false" @closed="resetDeviceForm">
      <el-form ref="deviceFormRef" :model="deviceForm" :rules="deviceFormRules" label-position="top" class="entity-form" @submit.prevent>
        <EntitySummaryBar :icon="Monitor" :title="deviceForm.id ? $t('编辑设备') : $t('新增设备')" :description="$t('维护设备主数据、所属工位与生产线，以及设备初始状态')" />
        <EntityFormSection :icon="Monitor" :title="$t('设备基础信息')" :description="$t('设备编码用于遥测与历史数据查询，保存后不可修改')">
          <div class="entity-grid">
            <el-form-item :label="$t('设备编码')" prop="deviceCode">
              <el-input v-model="deviceForm.deviceCode" :disabled="!!deviceForm.id" maxlength="50" clearable :placeholder="$t('如 DEV-013')" />
            </el-form-item>
            <el-form-item :label="$t('设备名称')" prop="deviceName">
              <el-input v-model="deviceForm.deviceName" maxlength="100" clearable :placeholder="$t('请输入设备名称')" />
            </el-form-item>
            <el-form-item :label="$t('设备类型')" prop="deviceType">
              <el-select v-model="deviceForm.deviceType" filterable allow-create clearable :placeholder="$t('请选择或输入设备类型')" style="width: 100%">
                <el-option :label="$t('CNC加工中心')" value="CNC" />
                <el-option :label="$t('组装设备')" value="ASSEMBLY" />
                <el-option :label="$t('检测设备')" value="INSPECTION" />
                <el-option :label="$t('包装设备')" value="PACKAGING" />
                <el-option :label="$t('其他设备')" value="OTHER" />
              </el-select>
            </el-form-item>
            <el-form-item :label="$t('设备状态')" prop="status">
              <el-select v-model="deviceForm.status" style="width: 100%">
                <el-option :label="$t('在线')" value="ONLINE" />
                <el-option :label="$t('离线')" value="OFFLINE" />
                <el-option :label="$t('告警')" value="ALARM" />
                <el-option :label="$t('维护中')" value="MAINTENANCE" />
              </el-select>
            </el-form-item>
            <el-form-item :label="$t('接入协议')" prop="protocol">
              <el-select v-model="deviceForm.protocol" filterable allow-create clearable :placeholder="$t('请选择或输入接入协议')" style="width: 100%">
                <el-option label="MQTT" value="MQTT" />
                <el-option :label="$t('Modbus TCP')" value="MODBUS_TCP" />
                <el-option label="OPC UA" value="OPC_UA" />
                <el-option label="SECS/GEM" value="SECS_GEM" />
                <el-option :label="$t('HTTP / 模拟器')" value="HTTP" />
              </el-select>
            </el-form-item>
            <el-form-item :label="$t('所属工位')" prop="workstationId">
              <el-select v-model="deviceForm.workstationId" filterable clearable :placeholder="$t('可选，选择所属工位')" style="width: 100%">
                <el-option v-for="ws in deviceWorkstations" :key="ws.id" :label="`${ws.workstationCode || ''} ${ws.workstationName || ''}`.trim()" :value="String(ws.id)" />
              </el-select>
            </el-form-item>
            <el-form-item :label="$t('所属生产线')" prop="productionLineId">
              <el-select v-model="deviceForm.productionLineId" filterable clearable :placeholder="$t('可选，选择所属生产线')" style="width: 100%">
                <el-option v-for="line in deviceLines" :key="line.id" :label="`${line.lineCode || ''} ${line.lineName || ''}`.trim()" :value="String(line.id)" />
              </el-select>
            </el-form-item>
          </div>
        </EntityFormSection>
        <EntityFormSection :icon="Cpu" :title="$t('初始运行参数')" :description="$t('可选，用于新接入设备或手动维护时的初始状态展示')">
          <div class="entity-grid">
            <el-form-item :label="$t('温度 (°C)')" prop="temperature">
              <el-input-number v-model="deviceForm.temperature" :min="-100" :max="500" :precision="1" controls-position="right" style="width: 100%" />
            </el-form-item>
            <el-form-item :label="$t('转速 (rpm)')" prop="speed">
              <el-input-number v-model="deviceForm.speed" :min="0" :max="100000" :precision="0" controls-position="right" style="width: 100%" />
            </el-form-item>
          </div>
        </EntityFormSection>
      </el-form>
      <template #footer>
        <EntityDialogFooter :tip="$t('保存后设备列表将立即刷新')" :loading="deviceFormSaving" @cancel="deviceFormVisible = false" @confirm="submitDeviceForm" />
      </template>
    </el-dialog>

    <AiAssistant
      v-if="aiVisible"
      :visible="true"
      floating
      auto-new
      :context="aiContext"
      :scenarios="aiScenarios"
      @close="aiVisible = false"
    />
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted, watch, onUnmounted, reactive, nextTick } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getDeviceStatus, getDeviceHistory, toList, getWorkstationList, getProductionLineList, createDevice, updateDevice, deleteDevice } from '@/api/dashboard'
import { getAlarmDevices, predictDeviceFault, predictCapacity, analyzeSPC, llmChat, optimizeEnergy, startDevice, stopDevice, getProductionReport } from '@/api/services'
import { listAnalyses, saveAnalysis, deleteAnalysis } from '@/api/agent'
import { useThemeStore } from '@/stores/theme'
import { usePermissionStore } from '@/stores/permission'
import { useChartTheme } from '@/composables/useChartTheme'
import { wsService } from '@/utils/websocket'
import { Monitor, Refresh, Search, TrendCharts, Warning, Grid, View, Cpu,
 VideoPlay, VideoPause, Loading, Histogram, Lightning, ChatLineRound, Close, DArrowLeft, Timer, MagicStick, DataAnalysis, Lock, Plus, Edit, Delete, CircleCheck } from '@element-plus/icons-vue'
import DigitalTwinScene from '@/components/device/DigitalTwinScene.vue'
import AiAssistant from '@/components/ai/AiAssistant.vue'
import EntitySummaryBar from '@/components/common/EntitySummaryBar.vue'
import EntityFormSection from '@/components/common/EntityFormSection.vue'
import EntityDialogFooter from '@/components/common/EntityDialogFooter.vue'
import { renderSafeMarkdown } from '@/utils/markdown'
import { useUserStore } from '@/stores/user'
import { useSettingsStore } from '@/stores/settings'
import { withAiLanguage, pickPrompt } from '@/i18n'

const { t, locale } = useI18n()
const themeStore = useThemeStore()
const settingsStore = useSettingsStore()
const permissionStore = usePermissionStore()
const settings = settingsStore.settings
const chartTheme = useChartTheme()
const canManageDevice = computed(() => permissionStore.hasPermission('device:control'))
const deviceList = ref<any[]>([])
const alarmList = ref<any[]>([])
const searchKeyword = ref('')
const statusFilter = ref('')
const page = ref(1)

/* ===== 页面级 AI 助手（设备监控） ===== */
const aiVisible = ref(false)
const aiScenarios = computed(() => [
  { icon: DataAnalysis, text: t('分析全厂设备健康与故障风险') },
  { icon: Warning, text: t('定位告警设备并给出处置建议') },
  { icon: TrendCharts, text: t('预测设备趋势与维护窗口') },
  { icon: MagicStick, text: t('创建设备异常维修工单') },
])
const aiContext = computed(() => ({
  page: t('设备监控'),
  summary: {
    total: deviceList.value.length,
    alarms: alarmList.value.length,
    devices: deviceList.value.slice(0, 30).map((d: any) => ({
      code: d.deviceCode, name: d.deviceName, status: d.status,
      protocol: d.protocol || '', temperature: d.temperature, speed: d.speed, power: d.power,
      utilization: d.utilization, lastHeartbeat: d.lastHeartbeat,
    })),
    activeAlarms: alarmList.value.slice(0, 20).map((a: any) => ({
      deviceCode: a.deviceCode, level: a.level, message: a.message, time: a.alarmTime,
    })),
  },
}))
const pageSize = ref(50)
const detailVisible = ref(false)
const detailData = ref<any>({})
const route = useRoute()
const viewMode = ref<'list' | '3d'>('3d')
const predictVisible = ref(false)
const predictData = ref<any>({})
const aiAnalysisVisible = ref(false)
const aiAnalysisLoading = ref(false)
const aiAnalysisResult = ref<any>(null)
const currentAnalysisType = ref('')
const quickType = ref<string | null>(null) // null=多选, 'llm'/'spc'/'energy'/'capacity'=单选
const selectedDevice = ref<any>(null)
const aiHistory = ref<any[]>([])
const hudPanels = reactive({ alarms: true, charts: true })

/** 展示用文案映射：AI 分析类型 / 过程能力等级 / 分时电价档位 */
const aiTypeLabel = (type: string) => {
  const map: Record<string, string> = { spc: 'SPC', energy: '能耗', capacity: '产能', llm: 'AI建议' }
  return t(map[type] || type)
}
const capLevelLabel = (level: any) => {
  const map: Record<string, string> = { EXCELLENT: '优秀', GOOD: '良好', FAIR: '一般', POOR: '不足' }
  return map[level] ? t(map[level]) : level
}
const touLabel = (key: string) => {
  const map: Record<string, string> = { peak: '峰', flat: '平', valley: '谷' }
  return map[key] ? t(map[key]) : key
}
const samplingLabel = (key: string | number) => {
  const map: Record<string, string> = { frequency: '频率', subgroup_size: '子组', trigger: '触发条件' }
  const k = map[String(key)]
  return k ? t(k) : String(key)
}
const historySubtitle = computed(() => {
  if (!quickType.value) return t('分析记录')
  return t('{label}记录', { label: aiTypeLabel(quickType.value) })
})
const aiDialogTitle = computed(() => {
  if (currentAnalysisType.value === 'spc') return t('SPC统计分析')
  if (currentAnalysisType.value === 'energy') return t('能耗优化')
  if (currentAnalysisType.value === 'capacity') return t('产能预测')
  return t('AI建议')
})

/** 某条 Western Electric 规则是否被本次分析命中 */
function isRuleViolated(ruleId: string | number): boolean {
  const violated = aiAnalysisResult.value?.rules_violated as { id?: string | number }[] | undefined
  return Array.isArray(violated) && violated.some(x => x?.id === ruleId)
}

/** 削峰填谷策略条形图宽度：占该组最大节省量的百分比 */
function breakdownPct(item: { savings_kwh?: number }): string {
  const list = (aiAnalysisResult.value?.optimization_breakdown as { savings_kwh?: number }[] | undefined) ?? []
  const max = Math.max(...list.map(x => Number(x?.savings_kwh) || 0), 1)
  const pct = ((Number(item?.savings_kwh) || 0) / max) * 100
  return Math.min(100, pct) + '%'
}

const lastUpdated = ref(0)
const updatedText = computed(() => lastUpdated.value ? t('更新于 {time}', { time: new Date(lastUpdated.value).toTimeString().slice(0, 8) }) : t('实时'))
const kpis = computed(() => {
  const total = deviceList.value.length
  const running = deviceList.value.filter(d => d.status === 'running').length
  const fault = deviceList.value.filter(d => d.status === 'fault').length
  const utils = deviceList.value.map(d => parseInt(d.utilization) || 0)
  const avg = utils.length ? Math.round(utils.reduce((s, v) => s + v, 0) / utils.length) : 0
  return { total, running, fault, util: avg + '%' }
})

let refreshInterval: number | null = null
let wsUnsubscribe: (() => void) | null = null

const stats = computed(() => [
  { label: t('设备总数'), value: deviceList.value.length, icon: 'Monitor', theme: 'primary' },
  { label: t('运行中'), value: deviceList.value.filter(d => d.status === 'running').length, icon: 'CircleCheck', theme: 'success' },
  { label: t('空闲'), value: deviceList.value.filter(d => d.status === 'idle').length, icon: 'VideoPause', theme: 'info' },
  { label: t('故障'), value: deviceList.value.filter(d => d.status === 'fault').length, icon: 'Warning', theme: 'warning' },
])
const filterChips = computed(() => [
  { key: '', label: t('全部') },
  { key: 'running', label: t('运行') },
  { key: 'idle', label: t('空闲') },
  { key: 'fault', label: t('故障') },
])

const utilizationOption = ref({})
const statusOption = ref({})

// ===== 实时动态辅助（闪烁 / sparkline / 心跳） =====
const sparkW = 130
const sparkH = 22
const sparkBuffer = new Map<string, number[]>()
const prevValues = new Map<string, { t: number, s: number, p: number }>()

const sparkPoints = (arr: number[]) => {
  if (arr.length < 2) return ''
  const min = Math.min(...arr), max = Math.max(...arr)
  const span = max - min || 1
  return arr.map((v, i) => {
    const x = (i / (arr.length - 1)) * sparkW
    const y = sparkH - 2 - ((v - min) / span) * (sparkH - 4)
    return `${x.toFixed(1)},${y.toFixed(1)}`
  }).join(' ')
}

const heartbeatText = (lastHeartbeat?: string) => {
  if (!lastHeartbeat) return '--'
  try {
    const diff = Date.now() - new Date(lastHeartbeat).getTime()
    if (diff < 0) return t('刚刚')
    if (diff < 10000) return t('刚刚')
    if (diff < 60000) return t('{n}s前', { n: Math.floor(diff / 1000) })
    return t('{n}m前', { n: Math.floor(diff / 60000) })
  } catch { return '--' }
}

const threshold = () => {
  const v = Number(settings.tempThreshold)
  return Number.isFinite(v) && v > 0 ? v : 70
}
const isTempWarn = (t: any) => {
  const n = Number(t)
  return t !== null && t !== undefined && Number.isFinite(n) && n > threshold()
}
const isTempHot = (t: any) => {
  const n = Number(t)
  return t !== null && t !== undefined && Number.isFinite(n) && n > threshold() + 15
}

/** 心跳状态：超过「设备心跳超时」设置后标记为心跳超时 */
const heartbeatState = (lastHeartbeat?: string) => {
  if (!lastHeartbeat) return { text: '--', overdue: false }
  try {
    const diff = Date.now() - new Date(lastHeartbeat).getTime()
    const timeoutMs = Math.max(10, Number(settings.heartbeatTimeout) || 60) * 1000
    if (diff > timeoutMs) {
      const mins = Math.floor(diff / 60000)
      return {
        text: mins >= 1 ? t('心跳超时 {n}m', { n: mins }) : t('心跳超时 {n}s', { n: Math.floor(diff / 1000) }),
        overdue: true
      }
    }
    return { text: heartbeatText(lastHeartbeat), overdue: false }
  } catch {
    return { text: '--', overdue: false }
  }
}

const applyLiveFx = (devices: any[]) => {
  const now = Date.now()
  devices.forEach(d => {
    // 心跳相对时间 / 超时判定
    const hb = heartbeatState(d.heartbeatRaw ?? d.lastHeartbeat)
    d.heartbeatText = hb.text
    d.heartbeatOverdue = hb.overdue
    // 数值闪烁：与上次取值比较
    const prev = prevValues.get(d.code)
    if (prev) {
      d.tempFlash = Math.abs((d.temperature ?? 0) - prev.t) > 0.05
      d.speedFlash = Math.abs((d.speed ?? 0) - prev.s) > 0.5
      d.powerFlash = Math.abs((d.power ?? 0) - prev.p) > 0.05
    } else {
      d.tempFlash = d.speedFlash = d.powerFlash = false
    }
    prevValues.set(d.code, { t: d.temperature ?? 0, s: d.speed ?? 0, p: d.power ?? 0 })
    // sparkline 滚动缓冲（最多 24 点）
    const buf = sparkBuffer.get(d.code) ?? []
    const tv = d.temperature ?? 0
    if (buf.length === 0 || buf[buf.length - 1] !== tv) {
      buf.push(tv)
      if (buf.length > 24) buf.shift()
      sparkBuffer.set(d.code, buf)
    }
    d.spark = [...buf]
    d._ts = now
  })
  return devices
}

const filteredDevices = computed(() => {
  let result = deviceList.value
  if (searchKeyword.value) {
    const kw = searchKeyword.value.toLowerCase()
    result = result.filter(d => d.name?.toLowerCase().includes(kw) || d.code?.toLowerCase().includes(kw)
      || protocolLabel(d.protocol || '').toLowerCase().includes(kw))
  }
  if (statusFilter.value) result = result.filter(d => d.status === statusFilter.value)
  return result
})

const pagedDevices = computed(() => {
  const start = (page.value - 1) * pageSize.value
  return filteredDevices.value.slice(start, start + pageSize.value)
})

const getStatusType = (s: string) => ({ running: 'success', idle: 'info', maintenance: 'warning', fault: 'danger' } as any)[s] || 'info'
const getStatusText = (s: string) => ({ running: t('运行中'), idle: t('空闲'), maintenance: t('维护中'), fault: t('故障') } as any)[s] || t('未知')
const protocolLabel = (p: string) => {
  const key = String(p || '').toUpperCase()
  const map: Record<string, string> = {
    MQTT: 'MQTT',
    MODBUS_TCP: 'Modbus TCP',
    OPC_UA: 'OPC UA',
    SECS_GEM: 'SECS/GEM',
    HTTP: 'HTTP / 模拟器',
  }
  return map[key] ? t(map[key]) : p
}
const getAlarmClass = (l: string) => ({ high: 'danger', medium: 'warning', low: 'info' } as any)[l] || 'info'

const calculateRuntime = (lastHeartbeat: string) => {
  if (!lastHeartbeat) return '0h'
  try { const h = Math.floor((Date.now() - new Date(lastHeartbeat).getTime()) / 3600000); return h < 1 ? '<1h' : `${h}h` } catch { return '0h' }
}

const mapDeviceItem = (item: any, i: number) => ({
  id: item.id, name: item.deviceName || item.deviceCode || t('设备{n}', { n: i + 1 }), code: item.deviceCode || '',
  status: item.status === 'ONLINE' ? 'running' : item.status === 'OFFLINE' ? 'idle' : item.status === 'ALARM' ? 'fault' : 'maintenance',
  utilization: item.speed && item.speed > 0 ? Math.round(item.speed / 15) + '%' : '0%',
  runtime: item.lastHeartbeat ? calculateRuntime(item.lastHeartbeat) : '0h',
  temperature: item.temperature ?? null,
  speed: item.speed ?? 0, power: item.speed && item.speed > 0 ? Math.round(item.speed * 0.02 + 5) : 0,
  efficiency: item.efficiency ?? 0,
  heartbeatRaw: item.lastHeartbeat,
  rawStatus: item.status || 'OFFLINE',
  deviceType: item.deviceType || '',
  protocol: item.protocol || '',
  workstationId: item.workstationId != null ? String(item.workstationId) : '',
  productionLineId: item.productionLineId != null ? String(item.productionLineId) : '',
})

const applyDevicePayload = (items: any[]) => {
  deviceList.value = items.map(mapDeviceItem)
  applyLiveFx(deviceList.value)
  updateCharts()
}

const fetchDeviceData = async () => {
  try {
    const [deviceRes, alarmRes] = await Promise.all([getDeviceStatus(), getAlarmDevices()])
    const devices = toList<any>(deviceRes)
    const alarms = toList<any>(alarmRes)

    applyDevicePayload(devices)

    alarmList.value = alarms

    updateCharts()
    lastUpdated.value = Date.now()
  } catch (e) { console.error(e) }
}

const updateCharts = () => {
  const isDark = themeStore.isDark
  const tc = isDark ? '#aaa' : '#666'

  utilizationOption.value = {
    ...chartTheme.value,
    tooltip: { trigger: 'axis' },
    grid: { left: 5, right: 5, top: 5, bottom: 5, containLabel: true },
    xAxis: { type: 'category', data: deviceList.value.map(d => d.name).slice(0, 6), axisLabel: { color: tc, fontSize: 10 } },
    yAxis: { type: 'value', max: 100, axisLabel: { color: tc, fontSize: 10 } },
    series: [{ type: 'bar', data: deviceList.value.map(d => parseInt(d.utilization) || 0).slice(0, 10), itemStyle: { borderRadius: [4, 4, 0, 0], color: '#3b82f6' }, barWidth: 12 }]
  }

  const st: any = { running: 0, idle: 0, fault: 0, maintenance: 0 }
  deviceList.value.forEach(d => { if (st[d.status] !== undefined) st[d.status]++ })
  statusOption.value = {
    ...chartTheme.value,
    tooltip: { trigger: 'item' },
    series: [{ type: 'pie', radius: ['50%', '75%'], center: ['50%', '50%'], label: { color: tc, fontSize: 10 },
      data: [{ value: st.running, name: t('运行中'), itemStyle: { color: '#34c759' } }, { value: st.idle, name: t('空闲'), itemStyle: { color: '#8e8e93' } },
             { value: st.fault, name: t('故障'), itemStyle: { color: '#ff3b30' } }, { value: st.maintenance, name: t('维护'), itemStyle: { color: '#ff9500' } }] }]
  }
}

const handleDeviceSelect = (d: any) => { selectedDevice.value = d; detailData.value = d }
const handle3DAction = (payload: { type: string; device: any }) => {
  detailData.value = payload.device
  if (payload.type === 'predict') { handlePredict(payload.device) }
  else { openAiDialog(payload.type) }
}
const refresh = () => { fetchDeviceData() }

// ===== 设备历史使用情况 =====
const historyRanges = computed(() => [
  { hours: 6, label: t('6小时') },
  { hours: 24, label: t('24小时') },
  { hours: 72, label: t('3天') },
  { hours: 168, label: t('7天') },
])
const historyHours = ref(24)
const historyLoading = ref(false)
const historyEnabled = ref(true)
const historyData = ref<any>({ times: [], temperature: [], speed: [], pressure: [], power: [] })
const historyRefreshTimer = ref<number | null>(null)

const tempTrendOption = ref({})
const speedTrendOption = ref({})
const powerTrendOption = ref({})
const statusDistOption = ref({})
const historyStats = ref<any[]>([])

/** 图表是否真的画出了曲线（series 可能是单条对象或数组，这里统一成数组判断） */
const hasHistorySeries = computed(() => {
  const s = (tempTrendOption.value as { series?: unknown } | undefined)?.series
  return Array.isArray(s) && s.length > 0
})

const clearHistoryCharts = () => {
  tempTrendOption.value = {}
  speedTrendOption.value = {}
  powerTrendOption.value = {}
  statusDistOption.value = {}
  historyStats.value = []
}

const loadDeviceHistory = async (_force = false) => {
  if (!detailData.value?.code) return
  historyLoading.value = true
  try {
    const res = await getDeviceHistory(detailData.value.code, historyHours.value, historyHours.value > 24 ? 600 : 60)
    const raw: any = res?.data ?? res
    const d = raw?.data ?? raw ?? {}
    historyData.value = d
    historyEnabled.value = d.enabled !== false
    if (!d.times?.length) {
      clearHistoryCharts()
      historyLoading.value = false
      return
    }
    buildHistoryCharts()
  } catch (e) {
    historyEnabled.value = false
    historyData.value = { times: [], temperature: [], speed: [], pressure: [], power: [] }
    clearHistoryCharts()
    console.error('[History]', e)
  } finally {
    historyLoading.value = false
  }
}

const switchHistoryRange = (hours: number) => {
  historyHours.value = hours
  loadDeviceHistory()
}

const buildHistoryCharts = () => {
  const d = historyData.value
  const isDark = themeStore.isDark
  const tc = isDark ? '#aaa' : '#666'
  const grid = { left: 40, right: 16, top: 24, bottom: 22 }
  const tooltip = { trigger: 'axis' as const }
  const line = (name: string, color: string, data: number[], area = false) => ({
    name, type: 'line' as const, smooth: true, symbol: 'none', data,
    lineStyle: { width: 2, color },
    itemStyle: { color },
    areaStyle: area ? { opacity: 0.12, color } : undefined,
  })

  tempTrendOption.value = {
    ...chartTheme.value, tooltip, grid,
    xAxis: { type: 'category', data: d.times, axisLabel: { color: tc, fontSize: 10 } },
    yAxis: { type: 'value', scale: true, axisLabel: { color: tc, fontSize: 10 } },
    series: [line(t('温度'), '#f59e0b', d.temperature, true)],
  }
  speedTrendOption.value = {
    ...chartTheme.value, tooltip, grid,
    xAxis: { type: 'category', data: d.times, axisLabel: { color: tc, fontSize: 10 } },
    yAxis: { type: 'value', scale: true, axisLabel: { color: tc, fontSize: 10 } },
    series: [line(t('转速'), '#06b6d4', d.speed, true)],
  }
  powerTrendOption.value = {
    ...chartTheme.value, tooltip, grid,
    xAxis: { type: 'category', data: d.times, axisLabel: { color: tc, fontSize: 10 } },
    yAxis: { type: 'value', scale: true, axisLabel: { color: tc, fontSize: 10 } },
    series: [line(t('功率'), '#0a84ff', d.power, true)],
  }

  const nums = (arr: number[]) => arr.map((v: any) => Number(v) || 0)
  const temp = nums(d.temperature)
  const speed = nums(d.speed)
  const avg = (a: number[]) => a.length ? (a.reduce((s, v) => s + v, 0) / a.length).toFixed(1) : '--'
  const max = (a: number[]) => a.length ? Math.max(...a).toFixed(1) : '--'
  const avgUti = speed.length ? Math.round(nums(d.speed).filter(s => s > 0).length / speed.length * 100) + '%' : '--'

  historyStats.value = [
    { label: t('平均温度'), value: avg(temp) + '°C' },
    { label: t('最高温度'), value: max(temp) + '°C' },
    { label: t('平均转速'), value: avg(speed) },
    { label: t('运行占比'), value: avgUti },
  ]

  // 状态分布：以"有遥测=运行"估算 + 当前状态
  const running = nums(d.speed).filter(s => s > 0).length
  const idle = nums(d.speed).length - running
  const st: any[] = []
  if (running > 0) st.push({ value: running, name: t('运行中'), itemStyle: { color: '#34c759' } })
  if (idle > 0) st.push({ value: idle, name: t('空闲'), itemStyle: { color: '#8e8e93' } })
  statusDistOption.value = {
    ...chartTheme.value, tooltip: { trigger: 'item' },
    series: [{
      type: 'pie', radius: ['42%', '68%'], center: ['50%', '50%'],
      label: { color: tc, fontSize: 10 },
      data: st.length ? st : [{ value: 1, name: t('暂无数据'), itemStyle: { color: '#d1d5db' } }],
    }],
  }
}

watch(detailVisible, (v) => {
  if (v) {
    clearHistoryCharts()
    loadDeviceHistory()
    historyRefreshTimer.value = window.setInterval(() => { if (detailVisible.value) loadDeviceHistory() }, 30000)
  } else {
    if (historyRefreshTimer.value) { clearInterval(historyRefreshTimer.value); historyRefreshTimer.value = null }
  }
})

async function loadAnalysisHistory(deviceCode?: string) {
  try {
    const userStore = useUserStore()
    // 确保用户信息已加载（user_id 依赖 username），避免查成 'default' 导致历史为空
    if (!userStore.userInfo && userStore.token) {
      try { await userStore.getUserInfo() } catch { /* 静默 */ }
    }
    const uid = userStore.userInfo?.username || 'default'
    const records = await listAnalyses(uid, undefined, deviceCode)
    aiHistory.value = records.map(r => ({
      id: r.id, type: r.analysis_type, deviceName: r.device_name, deviceCode: r.device_code,
      ts: new Date(r.created_at).getTime(), data: r.result_data,
    }))
  } catch {
    // MySQL 不可用 → 降级到 localStorage
    const userStore = useUserStore()
    const uid = userStore.userInfo?.username || 'default'
    try {
      const key = `ai_history_${uid}`
      aiHistory.value = JSON.parse(localStorage.getItem(key) || '[]')
    } catch { /* 都没有就空 */ }
  }
}
const removeHistory = async (h: any, e: Event) => {
  e.stopPropagation()
  const userStore = useUserStore()
  const uid = userStore.userInfo?.username || 'default'
  // 1. 内存移除
  const idx = aiHistory.value.indexOf(h)
  if (idx > -1) aiHistory.value.splice(idx, 1)
  // 2. MySQL 删除（localStorage 降级记录没有 id，跳过）
  if (h.id) {
    try { await deleteAnalysis(h.id, uid) } catch { /* AI服务离线，仅本地移除 */ }
  }
  // 3. localStorage 同步删除
  try {
    const key = `ai_history_${uid}`
    const local: any[] = JSON.parse(localStorage.getItem(key) || '[]')
    const kept = local.filter(x => x.id !== h.id && (x.ts !== h.ts || x.deviceCode !== h.deviceCode))
    localStorage.setItem(key, JSON.stringify(kept))
  } catch { /* ignore */ }
}
const handleDetail = (d: any) => { detailData.value = d; detailVisible.value = true }
const handleStart = async (d: any) => {
  if (!settings.deviceControl) { ElMessage.warning(t('远程设备控制已在系统设置中关闭')); return }
  try { await startDevice(d.id || d.code); ElMessage.success(t('启动成功')); fetchDeviceData() } catch { ElMessage.error(t('启动失败')) }
}
const handleStop = async (d: any) => {
  if (!settings.deviceControl) { ElMessage.warning(t('远程设备控制已在系统设置中关闭')); return }
  try { await stopDevice(d.id || d.code); ElMessage.success(t('停止成功')); fetchDeviceData() } catch { ElMessage.error(t('停止失败')) }
}

/* ===== 设备主数据维护 ===== */
const deviceWorkstations = ref<any[]>([])
const deviceLines = ref<any[]>([])
const deviceFormVisible = ref(false)
const deviceFormSaving = ref(false)
const deviceFormRef = ref()
const deviceForm = reactive<{
  id: string | null
  deviceCode: string
  deviceName: string
  deviceType: string
  protocol: string
  status: string
  workstationId: string
  productionLineId: string
  temperature: number | null
  speed: number | null
}>({
  id: null,
  deviceCode: '',
  deviceName: '',
  deviceType: '',
  protocol: '',
  status: 'OFFLINE',
  workstationId: '',
  productionLineId: '',
  temperature: null,
  speed: null,
})
const deviceFormRules = computed(() => ({
  deviceCode: [
    { required: true, message: t('请输入设备编码'), trigger: 'blur' },
    { pattern: /^[A-Za-z0-9_-]+$/, message: t('设备编码仅允许字母、数字、下划线与连字符'), trigger: 'blur' },
  ],
  deviceName: [{ required: true, message: t('请输入设备名称'), trigger: 'blur' }],
  status: [{ required: true, message: t('请选择设备状态'), trigger: 'change' }],
}))

const loadDeviceFormOptions = async () => {
  const [wsRes, lineRes] = await Promise.allSettled([getWorkstationList(), getProductionLineList()])
  if (wsRes.status === 'fulfilled') {
    const d: any = wsRes.value?.data ?? wsRes.value
    deviceWorkstations.value = Array.isArray(d) ? d : Array.isArray(d?.records) ? d.records : []
  }
  if (lineRes.status === 'fulfilled') {
    const d: any = lineRes.value?.data ?? lineRes.value
    deviceLines.value = Array.isArray(d) ? d : Array.isArray(d?.records) ? d.records : []
  }
}

const openDeviceForm = (d?: any) => {
  if (d) {
    const raw = String(d.rawStatus || '').toUpperCase()
    const status = ['ONLINE', 'OFFLINE', 'ALARM', 'MAINTENANCE'].includes(raw)
      ? raw
      : d.status === 'running' ? 'ONLINE' : d.status === 'fault' ? 'ALARM' : d.status === 'maintenance' ? 'MAINTENANCE' : 'OFFLINE'
    Object.assign(deviceForm, {
      id: d.id != null ? String(d.id) : null,
      deviceCode: d.code || '',
      deviceName: d.name || '',
      deviceType: d.deviceType || '',
      protocol: d.protocol || '',
      status,
      workstationId: d.workstationId || '',
      productionLineId: d.productionLineId || '',
      temperature: typeof d.temperature === 'number' ? d.temperature : null,
      speed: typeof d.speed === 'number' ? d.speed : null,
    })
  } else {
    Object.assign(deviceForm, {
      id: null,
      deviceCode: '',
      deviceName: '',
      deviceType: '',
      protocol: '',
      status: 'OFFLINE',
      workstationId: '',
      productionLineId: '',
      temperature: 25,
      speed: 0,
    })
  }
  deviceFormVisible.value = true
  loadDeviceFormOptions()
}

const resetDeviceForm = () => {
  deviceFormRef.value?.clearValidate?.()
  deviceFormSaving.value = false
}

const submitDeviceForm = async () => {
  if (deviceFormSaving.value) return
  const valid = await deviceFormRef.value?.validate().catch(() => false)
  if (valid === false) return
  deviceFormSaving.value = true
  try {
    const payload: Record<string, any> = {
      deviceCode: deviceForm.deviceCode.trim(),
      deviceName: deviceForm.deviceName.trim(),
      deviceType: deviceForm.deviceType?.trim() || null,
      protocol: deviceForm.protocol?.trim() || null,
      status: deviceForm.status,
      workstationId: deviceForm.workstationId || null,
      productionLineId: deviceForm.productionLineId || null,
      temperature: deviceForm.temperature,
      speed: deviceForm.speed,
    }
    if (deviceForm.id) {
      payload.id = deviceForm.id
      await updateDevice(payload)
      ElMessage.success(t('设备已更新'))
    } else {
      await createDevice(payload)
      ElMessage.success(t('设备已创建'))
    }
    deviceFormVisible.value = false
    await fetchDeviceData()
  } catch (e: any) {
    ElMessage.error(e?.message || t('保存失败'))
  } finally {
    deviceFormSaving.value = false
  }
}

const handleDeleteDevice = (d: any) => {
  ElMessageBox.confirm(
    t('确定删除设备“{name}”（{code}）吗？删除后其设备状态将不再显示。', { name: d.name || d.code, code: d.code }),
    t('确认删除'),
    { type: 'warning', confirmButtonText: t('删除'), cancelButtonText: t('取消') },
  ).then(async () => {
    try {
      await deleteDevice(d.code)
      ElMessage.success(t('设备已删除'))
      await fetchDeviceData()
    } catch (e: any) {
      ElMessage.error(e?.message || t('删除失败'))
    }
  }).catch(() => {})
}

const handleCardPredict = (d: any) => { detailData.value = d; handlePredict(d) }
const handleCardAI = (d: any, type: string) => { detailData.value = d; openAiDialog(type) }
const fetchHistorySeries = async (d: any) => {
  const code = d?.code || d?.id
  if (!code) return null
  try {
    const res: any = await getDeviceHistory(String(code), 24, 60)
    const raw = res?.data?.data || res?.data || res
    if (!raw || typeof raw !== 'object') return null
    const toNumbers = (arr: any) => Array.isArray(arr)
      ? arr.map((v: any) => Number(v)).filter((v: number) => Number.isFinite(v))
      : []
    return {
      temperature: toNumbers(raw.temperature),
      speed: toNumbers(raw.speed),
    }
  } catch {
    return null
  }
}

const handlePredict = async (d: any) => {
  try {
    const series = await fetchHistorySeries(d)
    const temps = series?.temperature || []
    const speeds = series?.speed || []
    const points = temps.length && speeds.length
      ? temps.slice(-24).map((temperature, i) => ({
          temperature,
          speed: speeds[Math.min(i, speeds.length - 1)] ?? (Number(d.speed) || 0),
        }))
      : [{ temperature: Number(d.temperature) || 80, speed: Number(d.speed) || 50 }]
    const payload = { device_code: d.code || d.id, history_data: points, hours_ahead: 24 }
    const res = await predictDeviceFault(payload)
    const raw = res?.data || res
    const inner = raw?.data || raw
    predictData.value = {
      deviceName: d.name || d.deviceName,
      faultLevel: inner.prediction === 'FAULT' ? 'danger' : inner.prediction === 'WARNING' ? 'warning' : 'success',
      message: inner.prediction === 'FAULT' ? t('预测可能发生故障，建议安排检修') : inner.prediction === 'WARNING' ? t('存在潜在风险，建议加强监控') : t('设备运行状态良好，无需维护'),
      confidence: `${((inner.confidence || 0.85) * 100).toFixed(0)}%`,
      riskFactors: inner.risk_factors || inner.riskFactors || []
    }
    predictVisible.value = true
  } catch { ElMessage.error(t('预测失败，请确认AI服务已启动')) }
}

const showAIResult = (type: string, data: any) => {
  const result = data?.data || data
  currentAnalysisType.value = type
  aiAnalysisResult.value = result
  aiAnalysisLoading.value = false
  const d = detailData.value || {}
  const entry: any = {
    type, deviceName: d.name || d.code || '', deviceCode: d.code || '',
    ts: Date.now(), data: result,
  }
  aiHistory.value.unshift(entry)
  if (aiHistory.value.length > 20) aiHistory.value.length = 20
  // 持久化到 MySQL + localStorage 降级
  const userStore = useUserStore()
  const uid = userStore.userInfo?.username || 'default'
  saveAnalysis(uid, d.code || '', d.name || '', type, result).then((id) => {
    entry.id = id
  }).catch((e) => {
    console.warn('分析保存MySQL失败，降级到localStorage:', e)
  })
  // localStorage 降级 — 确保离线也能存
  try {
    const key = `ai_history_${uid}`
    const local: any[] = JSON.parse(localStorage.getItem(key) || '[]')
    local.unshift({ ...entry })
    localStorage.setItem(key, JSON.stringify(local.slice(0, 50)))
  } catch {
    /* 存储失败时忽略，不影响主流程 */
  }
}
const filteredHistory = computed(() => {
  const curCode = detailData.value?.code
  let list = aiHistory.value
  // 每台设备只显示该设备的历史记录
  if (curCode) list = list.filter(h => h.deviceCode === curCode)
  if (quickType.value) list = list.filter(h => h.type === quickType.value)
  return list
})
const spcChart = computed(() => {
  const r = aiAnalysisResult.value
  const vals: number[] = r?.data_series || []
  const ucl = r?.control_limits?.[0]?.value
  const cl = r?.control_limits?.[2]?.value
  const lcl = r?.control_limits?.[4]?.value
  if (!vals.length || cl == null || ucl == null || lcl == null) return { points: '', dots: [] }
  const span = (ucl - lcl) || 1
  const stepX = 300 / Math.max(vals.length - 1, 1)
  const Y = (v: number) => 55 + (cl - v) / span * 90
  const dots = vals.map((v, i) => ({ x: 20 + i * stepX, y: Math.max(4, Math.min(106, Y(v))), out: v > ucl || v < lcl }))
  return { points: dots.map(d => `${d.x.toFixed(1)},${d.y.toFixed(1)}`).join(' '), dots }
})
const spcHistMax = computed(() => Math.max(...(aiAnalysisResult.value?.histogram || []).map((b: any) => b.count), 1))
const quickBtn = computed(() => {
  const map: Record<string, string> = { llm: '开始 AI 建议分析', spc: '开始 SPC 分析', energy: '开始能耗优化分析', capacity: '开始产能预测分析' }
  return { cta: t(map[quickType.value || 'llm'] || '开始分析') }
})
function handleQuickAnalysis() {
  const t = quickType.value || 'llm'
  if (t === 'spc') handleSPCAnalysis()
  else if (t === 'energy') handleEnergyOptimization()
  else if (t === 'capacity') handleCapacityPrediction()
  else handleLLMChat()
}
function fmtTime(ts: number): string {
  const diff = Date.now() - ts
  if (diff < 60000) return t('刚刚')
  if (diff < 3600000) return t('{n}分钟前', { n: Math.floor(diff / 60000) })
  return new Date(ts).toLocaleTimeString(locale.value === 'en-US' ? 'en-US' : 'zh-CN', { hour: '2-digit', minute: '2-digit' })
}
function fmtTemp(t: any): string {
  if (t == null || isNaN(Number(t))) return '--'
  return Number(t).toFixed(1)
}
function aiAdviceHtml(result: any): string {
  const text = result?.content || result?.response || ''
  // marked 自 v5 起不再过滤 XSS，正则黑名单可被 `javascript:`、无引号事件属性、
  // `<iframe srcdoc>` 等绕过，必须统一走 DOMPurify 消毒。
  return renderSafeMarkdown(text)
}
const openAiDialog = (type?: string) => {
  aiAnalysisVisible.value = true; aiAnalysisResult.value = null
  aiAnalysisLoading.value = false; quickType.value = type || null
  // 标题跟随入口类型（修复3D点击后标题始终为"AI建议"）
  currentAnalysisType.value = type || currentAnalysisType.value
  // 打开时按当前设备重新加载历史
  loadAnalysisHistory(detailData.value?.code)
}
const handleSPCAnalysis = async () => { aiAnalysisLoading.value = true; currentAnalysisType.value = 'spc'
  try {
    const d = detailData.value || {}
    const series = await fetchHistorySeries(d)
    const measurements = (series?.temperature || []).slice(-60)
    if (measurements.length < 5) {
      aiAnalysisVisible.value = false
      aiAnalysisLoading.value = false
      ElMessage.warning(t('历史遥测数据不足，无法进行 SPC 分析'))
      return
    }
    const res = await analyzeSPC({
      device_code: d.code || d.id,
      parameter: 'temperature',
      measurements
    })
    showAIResult('spc', res?.data || res)
  } catch { aiAnalysisLoading.value = false; ElMessage.error(t('SPC分析失败，请确认AI服务已启动')) }
}
const handleEnergyOptimization = async () => {
  aiAnalysisVisible.value = true; aiAnalysisLoading.value = true
  try {
    const d = detailData.value || {}
    const res = await optimizeEnergy({
      device_code: d.code || d.id || 'DEV0001',
      current_params: { speed: Number(d.speed) || 0, temperature: Number(d.temperature) || 0, power: Number(d.power) || 0 },
      target_output: 5000
    })
    showAIResult('energy', res)
  } catch (e: any) { aiAnalysisLoading.value = false; console.error('能耗分析失败:', e); ElMessage.error(t('能耗分析失败，请确认AI服务已启动')) }
}
const handleCapacityPrediction = async () => {
  aiAnalysisVisible.value = true; aiAnalysisLoading.value = true
  try {
    const report: any = await getProductionReport({ dimension: 'day' })
    const reportData = report?.data?.data || report?.data || report || {}
    const rows = Array.isArray(reportData.dailyData) ? reportData.dailyData : []
    const dataPoints = rows
      .slice()
      .sort((a: any, b: any) => String(a.date || '').localeCompare(String(b.date || '')))
      .map((r: any) => Number(r.output || 0))
      .filter((v: number) => Number.isFinite(v))
      .slice(-30)
    if (dataPoints.length < 3) {
      aiAnalysisVisible.value = false
      aiAnalysisLoading.value = false
      ElMessage.warning(t('历史产量数据不足，无法进行产能预测'))
      return
    }
    const res = await predictCapacity({
      production_line_id: 'line-1',
      product_type: 'standard',
      start_date: new Date().toISOString().slice(0, 10),
      historical_outputs: dataPoints,
      days_ahead: 7
    })
    showAIResult('capacity', res?.data || res)
  } catch { aiAnalysisLoading.value = false; ElMessage.error(t('产能预测失败')) }
}
const handleLLMChat = async () => {
  aiAnalysisVisible.value = true; aiAnalysisLoading.value = true; currentAnalysisType.value = 'llm'
  try {
    const d = detailData.value || {}
    const zhMsg = [
      `请分析设备运行状态并给出优化建议：`,
      `- 设备名称: ${d.name || d.code || '未知设备'}`,
      `- 运行状态: ${getStatusText(d.status || 'unknown')}`,
      `- 温度: ${typeof d.temperature === 'number' ? d.temperature + '°C' : '--'}`,
      `- 转速: ${typeof d.speed === 'number' ? d.speed + ' rpm' : '--'}`,
      `- 功率: ${typeof d.power === 'number' ? d.power + ' kW' : '--'}`,
      `- 利用率: ${d.utilization || '0%'}`,
    ].join('\n')
    const enMsg = [
      `Please analyze the device operating status and provide optimization suggestions:`,
      `- Device name: ${d.name || d.code || 'Unknown device'}`,
      `- Status: ${getStatusText(d.status || 'unknown')}`,
      `- Temperature: ${typeof d.temperature === 'number' ? d.temperature + '°C' : '--'}`,
      `- Speed: ${typeof d.speed === 'number' ? d.speed + ' rpm' : '--'}`,
      `- Power: ${typeof d.power === 'number' ? d.power + ' kW' : '--'}`,
      `- Utilization: ${d.utilization || '0%'}`,
    ].join('\n')
    const msg = withAiLanguage(pickPrompt(zhMsg, enMsg))
    const res = await llmChat({ message: msg, context: { device_code: d.code, status: d.status, temperature: d.temperature, speed: d.speed, power: d.power } })
    showAIResult('llm', res?.data || res)
  } catch { aiAnalysisLoading.value = false; ElMessage.info(t('AI建议暂不可用，请配置API Key')) }
}

function selectDeviceFromQuery() {
  const code = route.query.device
  if (!code || typeof code !== 'string') return
  viewMode.value = '3d'
  const target = deviceList.value.find((d: any) => d.code === code || d.name === code)
  if (target) handleDeviceSelect(target)
}

watch(() => route.query.device, () => {
  if (route.query.device) selectDeviceFromQuery()
})

/* ===== 设置联动：WebSocket 推送 / 自动刷新 / 告警阈值 ===== */
const setupDeviceWs = () => {
  if (wsUnsubscribe) {
    wsUnsubscribe()
    wsUnsubscribe = null
  }
  if (!settings.wsPush) return
  wsUnsubscribe = wsService.subscribe((data: any) => {
    if (data.devices) applyDevicePayload(data.devices)
  })
}

const setupDevicePolling = () => {
  if (refreshInterval) {
    clearInterval(refreshInterval)
    refreshInterval = null
  }
  const sec = Number(settings.autoRefresh)
  if (sec > 0) {
    refreshInterval = window.setInterval(() => {
      if (!document.hidden) fetchDeviceData()
    }, sec * 1000)
  }
}

watch(
  () => [settings.wsPush, settings.autoRefresh],
  () => {
    setupDeviceWs()
    setupDevicePolling()
  }
)

watch(
  () => [settings.heartbeatTimeout, settings.tempThreshold],
  () => {
    if (deviceList.value.length) {
      applyLiveFx(deviceList.value)
    }
  }
)

onMounted(() => {
  fetchDeviceData()
  loadDeviceFormOptions()
  loadAnalysisHistory()
  if (route.query.device) {
    const stopWatch = watch(deviceList, (list) => {
      if (!list.length) return
      const target = list.find((d: any) => d.code === route.query.device || d.name === route.query.device)
      if (target) {
        selectDeviceFromQuery()
        nextTick(() => stopWatch())
      }
    })
  }
  setupDevicePolling()
  setupDeviceWs()
})

onUnmounted(() => {
  if (refreshInterval) clearInterval(refreshInterval)
  if (historyRefreshTimer.value) {
    clearInterval(historyRefreshTimer.value)
    historyRefreshTimer.value = null
  }
  if (wsUnsubscribe) {
    wsUnsubscribe()
    wsUnsubscribe = null
  }
})
watch(() => themeStore.isDark, () => updateCharts())
watch(deviceList, () => { if (deviceList.value.length > 0) updateCharts() })
watch(locale, () => {
  updateCharts()
  if (historyData.value?.times?.length) buildHistoryCharts()
  if (deviceList.value.length) {
    deviceList.value.forEach((d: any) => {
      const hb = heartbeatState(d.heartbeatRaw ?? d.lastHeartbeat)
      d.heartbeatText = hb.text
      d.heartbeatOverdue = hb.overdue
    })
  }
})
</script>

<style scoped>
/* ===== ROOT ===== */
.dt-page { display: flex; flex-direction: column; height: 100%; margin: -20px; overflow: hidden; background: var(--bg-app); color: var(--text-primary); font-size: 13px; }

/* ===== TOP BAR ===== */
.dt-topbar { display: flex; align-items: center; height: 40px; padding: 0 16px; background: var(--bg-sidebar); border-bottom: 1px solid var(--border-color); flex-shrink: 0; gap: 12px; }
.dt-topbar-left { flex-shrink: 0; }
.dt-logo { display: flex; align-items: center; gap: 6px; font-size: 14px; font-weight: 700; color: var(--accent); }
.dt-topbar-stats { flex: 1; display: flex; justify-content: center; gap: 14px; }
.dt-stats-badge { display: flex; align-items: center; gap: 6px; font-size: 12px; color: var(--text-secondary); }
.dt-badge-num { font-size: 18px; font-weight: 700; }
.dt-stats-badge.primary .dt-badge-num { color: var(--accent); }
.dt-stats-badge.success .dt-badge-num { color: var(--success); }
.dt-stats-badge.info .dt-badge-num { color: var(--info); }
.dt-stats-badge.warning .dt-badge-num { color: var(--warning); }
.dt-stats-badge.danger .dt-badge-num { color: var(--warning); }
.dt-topbar-spacer { flex: 1; }
.dt-topbar-right { display: flex; align-items: center; gap: 8px; flex-shrink: 0; }
.dt-view-switch { display: flex; background: var(--bg-hover); border-radius: 6px; padding: 2px; }
.dt-view-switch button { display: flex; align-items: center; gap: 4px; padding: 4px 10px; border: none; border-radius: 5px; background: transparent; color: var(--text-secondary); font-size: 12px; cursor: pointer; transition: all .12s; }
.dt-view-switch button.on { background: var(--bg-card); color: var(--accent); font-weight: 600; box-shadow: 0 1px 3px rgba(0,0,0,.1); }
.dt-topbar-actions { display: flex; align-items: center; gap: 4px; }
.dt-fchip { padding: 3px 10px; border-radius: 5px; font-size: 11px; cursor: pointer; color: var(--text-muted); transition: all .12s; }
.dt-fchip:hover { background: var(--bg-hover); color: var(--text-primary); }
.dt-fchip.on { background: var(--accent-light); color: var(--accent); font-weight: 600; }
.dt-btn-refresh { color: var(--text-muted); font-size: 18px; }

/* ===== MAIN ===== */
.dt-main { flex: 1; min-height: 0; overflow: hidden; }

/* 3D */
.dt-scene-wrap { width: 100%; height: 100%; position: relative; }

/* HUD panels（玻璃质感，主题感知） */
.dt-hud-btns { position: absolute; top: 14px; right: 14px; z-index: 20; display: flex; flex-direction: column; gap: 8px; }
.dt-hud-btns button {
  width: 34px; height: 34px; display: flex; align-items: center; justify-content: center; position: relative;
  background: var(--bg-card);
  border: 1px solid var(--border-color); border-radius: 11px;
  color: var(--text-secondary); cursor: pointer; font-size: 15px;
  box-shadow: 0 2px 8px rgba(0,0,0,.08);
  transition: all .15s;
}
.dt-hud-btns button:hover { transform: translateY(-1px); border-color: var(--accent); color: var(--accent); }
.dt-hud-btns button.on { background: var(--accent); border-color: transparent; color: #fff; box-shadow: 0 4px 14px color-mix(in srgb, var(--accent) 40%, transparent); }
.dt-hud-dot-badge { position: absolute; top: -4px; right: -6px; min-width: 15px; height: 15px; padding: 0 4px; border-radius: 8px; background: var(--danger); color: #fff; font-size: 9px; font-weight: 700; line-height: 15px; text-align: center; box-shadow: 0 0 0 2px var(--bg-app); }

.dt-hud { position: absolute; z-index: 10; }
.dt-hud-alarms {
  top: 98px; right: 14px; width: 244px; max-height: 280px;
  display: flex; flex-direction: column; overflow: hidden;
  background: var(--bg-card);
  border: 1px solid var(--border-color); border-radius: 16px;
  box-shadow: 0 12px 32px rgba(0,0,0,.16), 0 2px 8px rgba(0,0,0,.08);
}
.dt-hud-head { display: flex; align-items: center; gap: 7px; padding: 10px 14px; font-size: 11.5px; font-weight: 600; color: var(--text-primary); background: transparent; border-bottom: 1px solid var(--border-color); cursor: pointer; user-select: none; flex-shrink: 0; }
.dt-hud-head > .el-icon:first-child { color: var(--danger); }
.dt-hud-badge { margin-left: 4px; font-size: 10px; font-weight: 700; background: color-mix(in srgb, var(--danger) 14%, transparent); color: var(--danger); padding: 1.5px 9px; border-radius: 999px; }
.dt-hud-close { margin-left: auto; opacity: .5; transition: opacity .12s; }
.dt-hud-head:hover .dt-hud-close { opacity: .9; }
.dt-hud-list { flex: 1; overflow-y: auto; padding: 6px 0 8px; }
.dt-hud-row { display: flex; align-items: center; gap: 8px; margin: 0 8px; padding: 6px 10px; border-radius: 8px; font-size: 11.5px; color: var(--text-secondary); transition: background .12s; }
.dt-hud-row:hover { background: var(--bg-hover); }
.dt-hud-dot { width: 7px; height: 7px; border-radius: 50%; flex-shrink: 0; background: var(--border-color); }
.dt-hud-row.danger .dt-hud-dot { background: var(--danger); box-shadow: 0 0 6px var(--danger); }
.dt-hud-row.warning .dt-hud-dot { background: var(--warning); box-shadow: 0 0 6px var(--warning); }
.dt-hud-none { display: flex; align-items: center; justify-content: center; gap: 5px; padding: 18px 12px; font-size: 11.5px; color: var(--text-muted); text-align: center; }

.dt-hud-charts {
  bottom: 14px; left: 14px; width: 464px;
  background: var(--bg-card);
  border: 1px solid var(--border-color); border-radius: 16px;
  box-shadow: 0 12px 32px rgba(0,0,0,.16), 0 2px 8px rgba(0,0,0,.08);
  overflow: hidden;
}
.dt-hud-chart-head { display: flex; justify-content: space-between; align-items: center; padding: 10px 14px 8px; font-size: 12.5px; }
.dt-hud-title { display: flex; align-items: center; gap: 7px; font-weight: 700; color: var(--text-primary); }
.dt-hud-live { width: 7px; height: 7px; border-radius: 50%; background: var(--success); animation: hudLive 2s ease-out infinite; }
@keyframes hudLive { 0% { box-shadow: 0 0 0 0 color-mix(in srgb, var(--success) 55%, transparent); } 70% { box-shadow: 0 0 0 7px transparent; } 100% { box-shadow: 0 0 0 0 transparent; } }
.dt-hud-head-right { display: flex; align-items: center; gap: 4px; }
.dt-hud-updated { font-size: 10px; color: var(--text-muted); font-variant-numeric: tabular-nums; }
.dt-chart-kpis { display: grid; grid-template-columns: repeat(4, 1fr); gap: 8px; padding: 0 12px 10px; }
.dt-kpi-cell { background: var(--bg-hover); border: 1px solid var(--border-light); border-radius: 10px; padding: 7px 4px 6px; text-align: center; transition: border-color .15s; }
.dt-kpi-cell:hover { border-color: var(--accent-light); }
.dt-kpi-cell b { display: block; font-size: 17px; font-weight: 700; color: var(--text-primary); font-variant-numeric: tabular-nums; line-height: 1.2; }
.dt-kpi-cell span { font-size: 10px; color: var(--text-muted); }
.dt-hud-chart-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; padding: 0 12px 12px; }
.dt-chart-card { background: var(--bg-hover); border: 1px solid var(--border-light); border-radius: 12px; padding: 6px 8px 2px; }
.dt-hud-chart-grid em { display: block; font-size: 10px; color: var(--text-muted); text-align: center; font-style: normal; text-transform: uppercase; letter-spacing: .5px; padding: 3px 0 1px; }

.hud-fade-enter-active, .hud-fade-leave-active { transition: opacity .12s; }
.hud-fade-enter-from, .hud-fade-leave-to { opacity: 0; }
.hud-slide-enter-active, .hud-slide-leave-active { transition: all .18s ease; }
.hud-slide-enter-from, .hud-slide-leave-to { opacity: 0; transform: translateY(8px); }

/* ===== LIST VIEW ===== */
.dt-list-wrap { height: 100%; display: flex; flex-direction: column; overflow: hidden; }
.dt-empty { flex: 1; display: flex; align-items: center; justify-content: center; }
.dt-list-grid { flex: 1; overflow-y: auto; display: grid; grid-template-columns: repeat(auto-fill, minmax(280px, 1fr)); gap: 14px; padding: 16px; align-content: start; }

.dc-card {
  background: var(--bg-card);
  border: 1px solid var(--border-light);
  border-radius: var(--radius-lg);
  padding: 18px;
  cursor: pointer;
  transition: all var(--transition-normal);
}
.dc-card:hover {
  border-color: var(--accent);
  transform: translateY(-3px);
  box-shadow: var(--shadow-md);
}
.dc-card-top {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  margin-bottom: 14px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--border-light);
}
.dc-card-info { flex: 1; min-width: 0; }
.dc-card-name { display: block; font-size: 15px; font-weight: 600; color: var(--text-primary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.dc-card-code { font-size: 12px; color: var(--accent); font-family: monospace; }
.dc-protocol-badge {
  display: inline-flex;
  align-items: center;
  margin-left: 8px;
  padding: 1px 7px;
  border-radius: 999px;
  border: 1px solid var(--border-color);
  background: var(--bg-hover);
  color: var(--text-secondary);
  font-size: 10.5px;
  font-weight: 600;
  line-height: 1.5;
  vertical-align: 1px;
}

.dc-card-metrics { display: grid; grid-template-columns: repeat(4, 1fr); gap: 4px; margin-bottom: 14px; }
.dc-metric { text-align: center; }
.dc-m-val { display: block; font-size: 20px; font-weight: 700; color: var(--text-primary); line-height: 1.2; }
.dc-m-val.warn { color: var(--warning); }
.dc-m-val.hot { color: var(--danger); }
.dc-m-unit { display: block; font-size: 11px; color: var(--text-muted); margin-top: 2px; }

.dc-card-progress { display: flex; flex-direction: column; gap: 6px; margin-bottom: 8px; }
.dc-progress-info { display: flex; justify-content: space-between; align-items: center; }
.dc-progress-label { font-size: 12px; color: var(--text-muted); }
.dc-progress-value { font-size: 12px; font-weight: 600; color: var(--text-secondary); }
.dc-progress-bar { height: 6px; background: var(--border-color); border-radius: 3px; overflow: hidden; }
.dc-progress-fill { height: 100%; background: var(--gradient-primary); border-radius: 3px; transition: width .3s ease; min-width: 2px; }

/* ===== 实时动态 ===== */
.dc-status-dot { display: inline-block; width: 7px; height: 7px; border-radius: 50%; margin-right: 5px; vertical-align: 1px; }
.dc-status-dot--running { background: #34c759; animation: dcPulse 1.6s ease-out infinite; }
.dc-status-dot--fault { background: #ff3b30; animation: dcPulse 1s ease-out infinite; }
.dc-status-dot--maintenance { background: #ff9500; }
.dc-status-dot--idle { background: #8e8e93; }
@keyframes dcPulse {
  0% { box-shadow: 0 0 0 0 rgba(52,199,89,.55); }
  70% { box-shadow: 0 0 0 6px rgba(52,199,89,0); }
  100% { box-shadow: 0 0 0 0 rgba(52,199,89,0); }
}
.dc-status-dot--fault { animation-name: dcPulseRed; }
@keyframes dcPulseRed {
  0% { box-shadow: 0 0 0 0 rgba(255,59,48,.5); }
  70% { box-shadow: 0 0 0 6px rgba(255,59,48,0); }
  100% { box-shadow: 0 0 0 0 rgba(255,59,48,0); }
}
.dc-flash { animation: dcFlash .9s ease; }
@keyframes dcFlash {
  0% { color: var(--accent); transform: scale(1.12); }
  100% { color: var(--text-primary); transform: scale(1); }
}
.dc-m-val.warn.dc-flash { animation-name: dcFlashWarn; }
@keyframes dcFlashWarn {
  0% { color: var(--warning); transform: scale(1.12); }
  100% { color: var(--warning); transform: scale(1); }
}
.dc-m-val.hot.dc-flash { animation-name: dcFlashHot; }
@keyframes dcFlashHot {
  0% { color: var(--danger); transform: scale(1.15); }
  100% { color: var(--danger); transform: scale(1); }
}
.dc-card-spark { display: flex; align-items: center; gap: 8px; padding: 4px 2px 10px; }
.dc-spark-label { font-size: 10px; color: var(--text-muted); flex-shrink: 0; }
.dc-spark-svg { flex: 1; height: 22px; display: block; }
.dc-spark-empty { flex: 1; font-size: 10px; color: var(--text-muted); opacity: .6; }
.dc-spark-time { display: flex; align-items: center; gap: 3px; font-size: 10px; color: var(--text-muted); flex-shrink: 0; }
.dc-spark-time.overdue { color: var(--warning); font-weight: 600; }
.dc-card-top-right { display: flex; align-items: center; gap: 6px; }
.dc-card--live { border-color: var(--accent-light); }
.dc-card--stale { border-color: rgba(245, 158, 11, 0.34); }
.dt-ctrl-lock {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 11px;
  color: var(--warning);
  background: var(--warning-light);
  border: 1px solid rgba(245, 158, 11, 0.24);
  border-radius: 999px;
  padding: 3px 8px;
  white-space: nowrap;
}

.dc-card-foot {
  display: flex;
  align-items: center;
  gap: 4px;
  padding-top: 12px;
  border-top: 1px solid var(--border-light);
}
.dc-card-foot .el-button { margin-left: 0; }
.dc-foot-spacer { flex: 1; }
.dc-card-foot .el-button + .el-button { margin-left: 4px; }
.dt-list-pager { display: flex; justify-content: center; padding: 6px; flex-shrink: 0; }

/* ===== DIALOGS ===== */
.dt-dlg-det-head { display: flex; align-items: center; gap: 14px; padding: 16px; background: linear-gradient(135deg, var(--accent-light), transparent); border-radius: 8px; border: 1px solid var(--border-color); margin-bottom: 14px; }
.dt-dlg-det-head strong { font-size: 17px; }
.dt-dlg-det-head small { color: var(--text-secondary); font-size: 12px; }
.dt-dlg-det-avatar { width: 48px; height: 48px; display: flex; align-items: center; justify-content: center; background: var(--accent); color: #fff; border-radius: 10px; flex-shrink: 0; }
.dt-dlg-det-kpis { display: grid; grid-template-columns: repeat(4, 1fr); gap: 8px; margin-bottom: 14px; }
.dt-dlg-det-kpi { background: var(--bg-hover); border-radius: 8px; padding: 10px; text-align: center; }
.dt-dlg-det-kpi strong { display: block; font-size: 20px; font-weight: 700; color: var(--accent); }
.dt-dlg-det-kpi span { font-size: 11px; color: var(--text-muted); }
.dt-dlg-ai-badge { display: flex; align-items: center; gap: 6px; padding: 10px 14px; background: linear-gradient(135deg, var(--success-light), transparent); border: 1px solid var(--success); border-radius: 8px; margin-bottom: 14px; font-size: 13px; color: var(--success); }
.dt-dlg-ai-btns { display: flex; gap: 6px; flex-wrap: wrap; }

/* Device History Section */
.dt-dlg-section { margin: 14px 0; border: 1px solid var(--border-color); border-radius: 10px; overflow: hidden; }
.dt-dlg-sec-head { display: flex; align-items: center; justify-content: space-between; padding: 8px 12px; background: var(--bg-hover); border-bottom: 1px solid var(--border-color); }
.dt-dlg-sec-title { display: flex; align-items: center; gap: 6px; font-size: 13px; font-weight: 700; color: var(--text-primary); }
.dt-dlg-range { display: flex; align-items: center; gap: 2px; }
.dt-dlg-range button { border: none; background: transparent; font-size: 11px; color: var(--text-muted); padding: 3px 8px; border-radius: 4px; cursor: pointer; }
.dt-dlg-range button.on { background: var(--accent); color: #fff; font-weight: 600; }
.dt-dlg-hist-loading { display: flex; align-items: center; justify-content: center; gap: 8px; padding: 30px; color: var(--text-muted); font-size: 13px; }
.dt-dlg-hist-empty { padding: 10px; }
.dt-dlg-chart-row { display: grid; grid-template-columns: 1fr 1fr; gap: 1px; background: var(--border-color); }
.dt-dlg-chart { background: var(--bg-card); padding: 8px 10px; }
.dt-dlg-chart em { display: block; font-style: normal; font-size: 11px; font-weight: 700; color: var(--text-muted); margin-bottom: 4px; }
.dt-dlg-hist-stats { display: grid; grid-template-columns: repeat(4, 1fr); border-top: 1px solid var(--border-color); background: var(--bg-hover); }
.dt-dlg-hist-stat { padding: 8px 12px; text-align: center; border-right: 1px solid var(--border-color); }
.dt-dlg-hist-stat:last-child { border-right: none; }
.dt-dlg-hist-stat strong { display: block; font-size: 15px; color: var(--accent); }
.dt-dlg-hist-stat span { font-size: 11px; color: var(--text-muted); }
.device-detail-dlg { max-width: 900px; }


.dt-loading { text-align: center; padding: 40px; color: var(--text-muted); }

/* AI Analysis Result */
.dt-ai-result { font-size: 13px; }
.dt-ai-section { margin-bottom: 16px; }
.dt-ai-section-title { font-size: 12px; font-weight: 700; color: var(--accent); margin-bottom: 10px; display: flex; align-items: center; gap: 6px; }
.dt-ai-section-title::before { content: ''; display: block; width: 3px; height: 14px; background: var(--accent); border-radius: 2px; }
.dt-ai-cpk { display: flex; align-items: center; gap: 14px; margin-bottom: 12px; }
.dt-ai-cpk-ring { width: 56px; height: 56px; border-radius: 50%; display: flex; align-items: center; justify-content: center; font-size: 20px; font-weight: 800; color: #fff; background: var(--success); }
.dt-ai-cpk-ring.FAIR, .dt-ai-cpk-ring.POOR { background: var(--danger); }
.dt-ai-cpk span { display: block; font-size: 11px; color: var(--text-muted); }
.dt-ai-cpk em { display: block; font-size: 15px; font-weight: 700; color: var(--text-primary); font-style: normal; }
.dt-ai-stats { display: grid; grid-template-columns: repeat(4, 1fr); gap: 8px; }
.dt-ai-stats div { text-align: center; padding: 8px 4px; background: var(--bg-hover); border-radius: 6px; }
.dt-ai-stats label { display: block; font-size: 10px; color: var(--text-muted); margin-bottom: 2px; }
.dt-ai-stats span { font-size: 15px; font-weight: 700; color: var(--text-primary); }
.dt-ai-limits { display: flex; gap: 4px; }
.dt-ai-limits div { flex: 1; text-align: center; padding: 6px 2px; background: var(--bg-hover); border-radius: 6px; }
.dt-ai-limits em { display: block; font-size: 14px; font-weight: 700; color: var(--text-primary); font-style: normal; }
.dt-ai-limits em.danger { color: var(--danger); }
.dt-ai-limits span { font-size: 9px; color: var(--text-muted); }
.dt-ai-warn { display: flex; align-items: flex-start; gap: 8px; padding: 10px; background: var(--warning-light); border-radius: 6px; color: var(--warning); font-size: 12px; }
.dt-ai-recs { display: flex; flex-direction: column; gap: 4px; }
.dt-ai-recs div { padding: 6px 10px; background: var(--bg-hover); border-radius: 6px; font-size: 12px; color: var(--text-secondary); }
.dt-ai-energy-delta { display: flex; gap: 12px; }
.dt-ai-energy-delta div { flex: 1; text-align: center; padding: 10px; background: var(--bg-hover); border-radius: 8px; font-size: 11px; color: var(--text-muted); }
.dt-ai-energy-delta .val { display: block; font-size: 22px; font-weight: 800; color: var(--accent); margin-top: 2px; }
.dt-ai-params { display: flex; flex-direction: column; gap: 6px; }
.dt-ai-param-row { display: flex; align-items: center; gap: 8px; padding: 8px 10px; background: var(--bg-hover); border-radius: 6px; }
.dt-ai-param-row label { font-size: 12px; color: var(--text-muted); width: 36px; }
.dt-ai-param-row .old { font-size: 14px; font-weight: 600; color: var(--text-muted); text-decoration: line-through; }
.dt-ai-param-row .new { font-size: 15px; font-weight: 700; color: var(--accent); }
.dt-ai-param-row .chg { margin-left: auto; font-size: 11px; padding: 1px 6px; border-radius: 4px; }
.dt-ai-param-row .chg.down { background: var(--success-light); color: var(--success); }
.dt-ai-param-row .chg.up { background: var(--warning-light); color: var(--warning); }
.dt-ai-alt { display: flex; flex-direction: column; gap: 4px; }
.dt-ai-alt-row { display: flex; align-items: center; gap: 8px; padding: 6px 10px; background: var(--bg-hover); border-radius: 6px; font-size: 11px; color: var(--text-secondary); }
.dt-ai-alt-row span:first-child { font-weight: 600; min-width: 36px; color: var(--text-primary); }
.dt-ai-table { font-size: 12px; }
.dt-ai-table-head { display: grid; grid-template-columns: 1fr 1fr 1fr; gap: 4px; padding: 4px 8px; font-weight: 600; color: var(--text-muted); font-size: 10px; text-transform: uppercase; }
.dt-ai-table-row { display: grid; grid-template-columns: 1fr 1fr 1fr; gap: 4px; padding: 4px 8px; border-radius: 4px; }
.dt-ai-table-row:nth-child(even) { background: var(--bg-hover); }
.dt-ai-table-row .muted { color: var(--text-muted); font-size: 10px; }
.dt-ai-llm { padding: 14px; background: var(--bg-hover); border-radius: 8px; line-height: 1.6; white-space: pre-wrap; }
.dt-ai-raw { padding: 12px; background: var(--bg-hover); border-radius: 8px; font-family: monospace; font-size: 11px; white-space: pre-wrap; color: var(--text-secondary); max-height: 400px; overflow-y: auto; }

/* AI 建议 */
.dt-ai-advice { }
.dt-ai-advice-header { display: flex; align-items: center; gap: 12px; padding: 14px; background: linear-gradient(135deg, var(--accent-light), transparent); border: 1px solid var(--accent-light); border-radius: 10px; margin-bottom: 14px; }
.dt-ai-advice-header strong { display: block; font-size: 15px; color: var(--text-primary); }
.dt-ai-advice-header span { font-size: 11px; color: var(--text-muted); }
.dt-ai-advice-icon { width: 42px; height: 42px; display: flex; align-items: center; justify-content: center; background: var(--accent); color: #fff; border-radius: 10px; }
.dt-ai-advice-body { padding: 14px; background: var(--bg-hover); border-radius: 8px; line-height: 1.8; font-size: 13px; color: var(--text-primary); }
.dt-ai-advice-body :deep(h2) { font-size: 16px; margin: 12px 0 6px; color: var(--text-primary); }
.dt-ai-advice-body :deep(h3) { font-size: 14px; margin: 10px 0 4px; color: var(--accent); }
.dt-ai-advice-body :deep(h4) { font-size: 13px; margin: 8px 0 4px; color: var(--text-primary); }
.dt-ai-advice-body :deep(p) { margin: 0 0 6px; }
.dt-ai-advice-body :deep(strong) { font-weight: 700; color: var(--text-primary); }
.dt-ai-advice-body :deep(li) { margin-left: 16px; margin-bottom: 2px; }
.dt-ai-advice-body :deep(code) { background: var(--accent-light); color: var(--accent); padding: 1px 5px; border-radius: 3px; font-size: 12px; }
.dt-ai-advice-body :deep(hr) { border: none; border-top: 1px solid var(--border-color); margin: 10px 0; }
.dt-ai-advice-item { margin-bottom: 12px; }
.dt-ai-advice-item strong { display: block; font-size: 12px; color: var(--accent); margin-bottom: 4px; text-transform: capitalize; }
.dt-ai-advice-item p { margin: 0; font-size: 13px; color: var(--text-secondary); }
.dt-ai-advice-status { margin-top: 12px; }
.dt-ai-status-row { display: flex; align-items: center; gap: 10px; padding: 8px 12px; background: var(--bg-hover); border-radius: 8px; font-size: 11px; color: var(--text-muted); }

/* ===== AI Panel Redesign ===== */
.ai-dlg :deep(.el-dialog__body) { padding: 16px 20px; }

.ai-subtitle { font-size: 11px; font-weight: 600; color: var(--text-muted); text-transform: uppercase; letter-spacing: 0.5px; margin-bottom: 8px; }

/* history */
.ai-history-panel { margin-bottom: 16px; }
.ai-hi-row {
  display: flex; align-items: center; gap: 10px; padding: 9px 12px;
  border-radius: 8px; cursor: pointer; transition: all 0.15s;
  border: 1px solid var(--border-color); margin-bottom: 4px;
}
.ai-hi-row:hover { background: var(--bg-hover); border-color: var(--accent); }
.ai-hi-tag {
  font-size: 10px; font-weight: 600; padding: 2px 7px; border-radius: 4px;
  color: #fff; flex-shrink: 0;
}
.ai-hi-tag.spc { background: var(--accent, #3b82f6); }
.ai-hi-tag.energy { background: var(--warning, #f59e0b); }
.ai-hi-tag.capacity { background: var(--success, #10b981); }
.ai-hi-tag.llm { background: var(--accent-secondary, #22d3ee); }
.ai-hi-name { font-size: 13px; color: var(--text-primary); flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.ai-hi-time { font-size: 11px; color: var(--text-muted); flex-shrink: 0; }
.ai-hi-del {
  flex-shrink: 0; width: 22px; height: 22px; border: none; border-radius: 5px;
  background: transparent; color: var(--text-muted); cursor: pointer;
  display: flex; align-items: center; justify-content: center; opacity: 0; transition: all 0.15s;
}
.ai-hi-row:hover .ai-hi-del { opacity: 1; }
.ai-hi-del:hover { background: #fef2f2; color: var(--danger, #ef4444); }

/* device card */
.ai-device-card {
  border: 1px solid var(--border-color); border-radius: var(--radius-lg, 14px);
  padding: 18px 20px; background: var(--bg-card);
}
.ai-dc-head { display: flex; align-items: center; gap: 12px; margin-bottom: 12px; }
.ai-dc-icon {
  width: 40px; height: 40px; border-radius: 10px;
  background: var(--accent-light); color: var(--accent);
  display: flex; align-items: center; justify-content: center;
}
.ai-dc-head strong { font-size: 15px; color: var(--text-primary); }
.ai-dc-head small { display: block; font-size: 11px; color: var(--text-muted); }
.ai-dc-metrics { display: flex; gap: 16px; margin-bottom: 14px; padding: 10px 14px; background: var(--bg-hover); border-radius: 8px; font-size: 13px; color: var(--text-secondary); }
.ai-dc-metrics span { display: flex; align-items: center; gap: 4px; }
.ai-dc-actions { display: flex; gap: 8px; flex-wrap: wrap; }

/* loading */
.ai-loading {
  display: flex; flex-direction: column; align-items: center; justify-content: center;
  padding: 48px 0; gap: 16px; color: var(--text-muted); font-size: 13px;
}
.ai-loading-spin {
  width: 36px; height: 36px; border: 3px solid var(--border-color);
  border-top-color: var(--accent); border-radius: 50%; animation: spin 0.7s linear infinite;
}
@keyframes spin { to { transform: rotate(360deg); } }

/* result */
.ai-result-area { animation: fadeIn 0.25s ease; }
@keyframes fadeIn { from { opacity: 0; transform: translateY(6px); } to { opacity: 1; transform: translateY(0); } }
.ai-back-btn {
  display: inline-flex; align-items: center; gap: 4px; padding: 5px 12px;
  border-radius: 6px; border: 1px solid var(--border-color); background: transparent;
  color: var(--text-muted); font-size: 12px; cursor: pointer; margin-bottom: 14px;
  font-family: inherit; transition: all 0.15s;
}
.ai-back-btn:hover { border-color: var(--accent); color: var(--accent); }
.ai-result-card { border: 1px solid var(--border-color); border-radius: var(--radius-lg, 14px); overflow: hidden; }
.ai-rc-head {
  padding: 10px 16px; font-size: 13px; font-weight: 600; color: #fff;
}
.ai-rc-head.accent { background: var(--accent, #3b82f6); }
.ai-rc-head.success { background: var(--success, #10b981); }
.ai-rc-head.warning { background: var(--warning, #f59e0b); }
.ai-rc-body { padding: 16px; }
.ai-cpk-badge {
  width: 72px; height: 72px; border-radius: 50%; display: flex; align-items: center;
  justify-content: center; font-size: 22px; font-weight: 700; color: #fff; margin: 0 auto 12px;
}
.ai-cpk-badge.acceptable, .ai-cpk-badge.good { background: var(--success, #10b981); }
.ai-cpk-badge.marginal { background: var(--warning, #f59e0b); }
.ai-cpk-badge.poor { background: var(--danger, #ef4444); }
.ai-stats-row { display: flex; gap: 12px; justify-content: center; }
.ai-stats-row div { text-align: center; }
.ai-stats-row label { display: block; font-size: 10px; color: var(--text-muted); }
.ai-stats-row span { font-size: 14px; font-weight: 600; color: var(--text-primary); }
.ai-energy-kpis { display: flex; gap: 16px; justify-content: center; }
.ai-energy-kpis div { text-align: center; }
.kpi-val { display: block; font-size: 24px; font-weight: 700; color: var(--accent); }
.ai-energy-kpis small { font-size: 11px; color: var(--text-muted); }
.ai-llm-body { line-height: 1.85; font-size: 13px; color: var(--text-primary); }
.ai-llm-body :deep(h2) { font-size: 16px; font-weight: 700; color: var(--text-primary); margin: 18px 0 8px; padding-bottom: 6px; border-bottom: 1px solid var(--border-color); }
.ai-llm-body :deep(h3) { font-size: 14px; font-weight: 600; color: var(--accent); margin: 14px 0 6px; }
.ai-llm-body :deep(h4) { font-size: 13px; font-weight: 600; color: var(--text-primary); margin: 10px 0 4px; }
.ai-llm-body :deep(p) { margin: 0 0 8px; }
.ai-llm-body :deep(strong) { font-weight: 700; color: var(--accent); }
.ai-llm-body :deep(em) { color: var(--text-secondary); font-style: italic; }
.ai-llm-body :deep(ul), .ai-llm-body :deep(ol) { padding-left: 20px; margin: 6px 0 10px; }
.ai-llm-body :deep(li) { margin-bottom: 4px; }
.ai-llm-body :deep(li::marker) { color: var(--accent); }
.ai-llm-body :deep(code) { background: var(--accent-light); color: var(--accent); padding: 2px 6px; border-radius: 4px; font-size: 12px; font-family: monospace; }
.ai-llm-body :deep(pre) { background: var(--bg-app); padding: 12px 16px; border-radius: 8px; overflow-x: auto; margin: 10px 0; border: 1px solid var(--border-light); font-size: 12px; line-height: 1.6; }
.ai-llm-body :deep(pre code) { background: transparent; padding: 0; color: var(--text-secondary); }
.ai-llm-body :deep(blockquote) { border-left: 3px solid var(--accent); margin: 10px 0; padding: 6px 14px; color: var(--text-secondary); background: var(--bg-hover); border-radius: 0 6px 6px 0; }
.ai-llm-body :deep(hr) { border: none; border-top: 1px solid var(--border-color); margin: 16px 0; }
.ai-llm-body :deep(table) { width: 100%; border-collapse: collapse; margin: 10px 0; font-size: 12px; }
.ai-llm-body :deep(th) { background: var(--bg-hover); color: var(--accent); padding: 8px 10px; text-align: left; font-weight: 600; border-bottom: 1px solid var(--border-color); }
.ai-llm-body :deep(td) { padding: 7px 10px; border-bottom: 1px solid var(--border-light); color: var(--text-primary); }
.ai-llm-body :deep(tr:last-child td) { border-bottom: none; }
.ai-rc-src { font-size: 11px; font-weight: 400; opacity: .85; }
.ai-kpi-grid { display: grid; grid-template-columns: repeat(4, 1fr); gap: 10px; margin-bottom: 8px; }
.ai-kpi-cell { text-align: center; padding: 10px 4px; background: var(--bg-hover); border-radius: 10px; }
.ai-kpi-cell .kpi-val { font-size: 18px; }
.ai-kpi-sub { text-align: center; font-size: 11px; color: var(--text-muted); margin-bottom: 10px; }
.ai-sec-title { font-size: 12px; font-weight: 700; color: var(--text-primary); margin: 16px 0 8px; padding-left: 8px; border-left: 3px solid var(--warning); }
.ai-breakdown { display: flex; flex-direction: column; gap: 6px; margin-bottom: 4px; }
.ai-bd-row { display: flex; align-items: center; gap: 10px; font-size: 12px; }
.ai-bd-name { width: 76px; color: var(--text-primary); white-space: nowrap; }
.ai-bd-name em { font-style: normal; font-size: 10px; color: var(--text-muted); margin-left: 3px; }
.ai-bd-bar { flex: 1; height: 8px; background: var(--bg-hover); border-radius: 4px; overflow: hidden; }
.ai-bd-bar i { display: block; height: 100%; background: linear-gradient(90deg, var(--warning), #fbbf24); border-radius: 4px; }
.ai-bd-val { width: 108px; text-align: right; color: var(--warning); font-weight: 600; white-space: nowrap; }
.ai-bd-val small { display: block; font-size: 10px; color: var(--text-muted); font-weight: 400; }
.ai-param-table { width: 100%; border-collapse: collapse; font-size: 12px; }
.ai-param-table th { background: var(--bg-hover); color: var(--text-muted); padding: 7px 10px; text-align: left; font-weight: 600; }
.ai-param-table td { padding: 7px 10px; border-bottom: 1px solid var(--border-light); color: var(--text-primary); }
.ai-delta { color: var(--warning); font-weight: 600; }
.ai-tou-row { display: grid; grid-template-columns: repeat(3, 1fr); gap: 8px; }
.ai-tou-cell { border: 1px solid var(--border-light); border-radius: 10px; padding: 10px; background: var(--bg-app); }
.ai-tou-cell.peak { border-color: #fca5a5; }
.ai-tou-cell.flat { border-color: #93c5fd; }
.ai-tou-cell.valley { border-color: #6ee7b7; }
.ai-tou-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 6px; }
.ai-tou-tag { font-size: 11px; font-weight: 700; color: #fff; padding: 2px 8px; border-radius: 4px; }
.ai-tou-tag.peak { background: var(--danger, #ef4444); }
.ai-tou-tag.flat { background: #3b82f6; }
.ai-tou-tag.valley { background: var(--success, #10b981); }
.ai-tou-head b { font-size: 12px; color: var(--text-primary); }
.ai-tou-hours { font-size: 10px; color: var(--text-muted); margin-bottom: 4px; }
.ai-tou-action { font-size: 10px; color: var(--text-secondary); line-height: 1.5; }
.ai-roadmap { display: flex; flex-direction: column; gap: 8px; }
.ai-rm-item { display: flex; gap: 10px; }
.ai-rm-phase { flex-shrink: 0; width: 78px; font-size: 10px; font-weight: 700; color: #fff; background: var(--warning); border-radius: 6px; text-align: center; padding: 6px 2px; align-self: flex-start; }
.ai-rm-body { flex: 1; border-left: 2px dashed var(--border-color); padding: 0 0 2px 12px; }
.ai-rm-head { display: flex; justify-content: space-between; font-size: 11px; margin-bottom: 4px; }
.ai-rm-duration { color: var(--text-muted); }
.ai-rm-saving { color: var(--success); font-weight: 600; }
.ai-rm-actions .el-tag { margin: 0 4px 4px 0; }
.ai-rm-kpis { font-size: 10px; color: var(--text-muted); }
.ai-risks ul { padding-left: 18px; margin: 0; }
.ai-risks li { font-size: 11px; color: var(--text-secondary); margin-bottom: 4px; }
.ai-risks li::marker { color: var(--warning); }
.ai-spc-kpis { display: flex; align-items: center; gap: 14px; margin-bottom: 12px; }
.ai-spc-kpi { flex: 1; text-align: center; }
.ai-spc-kpi label { display: block; font-size: 10px; color: var(--text-muted); margin-bottom: 2px; }
.ai-cpk-level { display: block; font-size: 16px; font-weight: 700; }
.ai-cpk-level.excellent { color: var(--success); }
.ai-cpk-level.good { color: #22c55e; }
.ai-cpk-level.fair { color: var(--warning); }
.ai-cpk-level.poor { color: var(--danger); }
.ai-cpk-level.marginal { color: var(--warning); }
.ai-cpk-level.acceptable { color: var(--success); }
.ai-spc-kpi small { font-size: 10px; color: var(--text-muted); }
.ai-spec-line { text-align: center; font-size: 11px; color: var(--text-secondary); margin: 8px 0 4px; background: var(--bg-hover); padding: 6px 10px; border-radius: 8px; }
.ai-spec-line b { color: var(--text-primary); }
.ai-spec-line em { font-style: normal; color: var(--text-muted); font-size: 10px; }
.ai-spec-normal { color: var(--success); margin-left: 6px; font-weight: 600; }
.ai-spec-nonormal { color: var(--danger); margin-left: 6px; font-weight: 600; }
.ai-chart { width: 100%; height: 150px; display: block; background: var(--bg-app); border: 1px solid var(--border-light); border-radius: 8px; }
.ai-chart-limit { stroke: #f87171; stroke-width: 1.2; stroke-dasharray: 4 3; }
.ai-chart-warn { stroke: #fbbf24; stroke-width: 0.8; stroke-dasharray: 2 3; }
.ai-chart-zone { stroke: var(--border-color); stroke-width: 0.6; }
.ai-chart-cl { stroke: var(--success); stroke-width: 1.2; }
.ai-chart-line { stroke: #3b82f6; stroke-width: 1.4; }
.ai-chart-dot { fill: #3b82f6; }
.ai-chart-dot-out { fill: #ef4444; stroke: #b91c1c; stroke-width: 1.2; }
.ai-chart-txt { font-size: 8px; fill: var(--text-muted); }
.ai-chart-note { font-size: 10px; color: var(--text-muted); margin-top: 4px; text-align: center; }
.ai-histogram { display: flex; align-items: flex-end; gap: 6px; justify-content: center; height: 86px; padding: 8px 4px 0; background: var(--bg-app); border: 1px solid var(--border-light); border-radius: 8px; }
.ai-hist-bar { display: flex; flex-direction: column; align-items: center; gap: 2px; width: 30px; }
.ai-hist-bar span { font-size: 9px; color: var(--text-muted); }
.ai-hist-col { width: 100%; background: linear-gradient(180deg, #3b82f6, #60a5fa); border-radius: 4px 4px 0 0; min-height: 2px; }
.ai-rule-count { font-size: 11px; font-weight: 600; margin-left: 6px; }
.ai-rule-count.hit { color: var(--danger); }
.ai-rule-count.ok { color: var(--success); }
.ai-we-rules { display: grid; grid-template-columns: 1fr 1fr; gap: 6px; }
.ai-we-rule { display: flex; align-items: center; gap: 6px; font-size: 11px; padding: 5px 8px; border: 1px solid var(--border-light); border-radius: 8px; background: var(--bg-app); color: var(--text-muted); }
.ai-we-rule.hit { border-color: #fca5a5; background: #fef2f2; color: var(--danger); }
.ai-we-id { font-weight: 700; color: var(--accent); }
.ai-we-rule.hit .ai-we-id { color: var(--danger); }
.ai-we-name { font-weight: 600; color: var(--text-primary); white-space: nowrap; }
.ai-we-rule.hit .ai-we-name { color: var(--danger); }
.ai-we-desc { flex: 1; text-align: right; font-size: 10px; }
.ai-we-hit { margin-top: 6px; }
.ai-we-hit-item { display: flex; align-items: flex-start; gap: 5px; font-size: 11px; color: var(--danger); background: #fef2f2; border: 1px solid #fecaca; border-radius: 6px; padding: 5px 8px; margin-bottom: 4px; }
.ai-we-hit-item .el-icon { flex-shrink: 0; margin-top: 1px; }
.ai-5m1e { padding-left: 18px; margin: 4px 0 0; }
.ai-5m1e li { font-size: 11px; color: var(--text-secondary); margin-bottom: 4px; line-height: 1.6; }
.ai-5m1e li::marker { color: var(--accent); }
.ai-sampling { margin-top: 4px; }
.ai-sampling .el-tag { font-size: 10px; }
.ai-llm-body :deep(a) { color: var(--accent); text-decoration: none; }
.ai-llm-body :deep(a:hover) { text-decoration: underline; }
.ai-result-meta { display: flex; align-items: center; gap: 10px; margin-top: 12px; padding: 8px 12px; background: var(--bg-hover); border-radius: 8px; font-size: 11px; color: var(--text-muted); }
</style>
