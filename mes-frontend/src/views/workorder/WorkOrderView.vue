<template>
  <div class="page-wrapper">
    <div class="page-header">
      <div class="header-left">
        <div class="page-title">
          <el-icon><Document /></el-icon>
          <h1>{{ $t('工单管理') }}</h1>
        </div>
        <p class="page-desc">{{ $t('生产工单 · 进度跟踪 · 报工管理') }}</p>
      </div>
      <div class="header-right">
        <el-button v-if="settings.reportApproval" class="audit-btn" @click="openAudit">
          <el-icon><CircleCheck /></el-icon>
          {{ $t('报工审核') }}
          <span v-if="pendingReports.length" class="audit-count">{{ pendingReports.length }}</span>
        </el-button>
        <el-button class="ai-btn" @click="aiVisible = true">
          <el-icon><MagicStick /></el-icon>
          {{ $t('AI 助手') }}
        </el-button>
        <el-button type="primary" class="create-btn" @click="handleCreate">
          <el-icon><Plus /></el-icon>
          {{ $t('新建工单') }}
        </el-button>
      </div>
    </div>

    <div class="filter-bar">
      <el-input
        v-model="searchForm.keyword"
        :placeholder="$t('搜索工单编号 / 产品名称...')"
        clearable
        class="search-input"
        @keyup.enter="handleSearch"
        @clear="handleSearch"
      >
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
      <el-select
        v-model="searchForm.status"
        :placeholder="$t('全部状态')"
        clearable
        class="status-select"
        @change="handleSearch"
      >
        <el-option :label="$t('已创建')" value="CREATED" />
        <el-option :label="$t('已下发')" value="ISSUED" />
        <el-option :label="$t('生产中')" value="IN_PRODUCTION" />
        <el-option :label="$t('待质检')" value="PENDING_QC" />
        <el-option :label="$t('已完成')" value="COMPLETED" />
        <el-option :label="$t('已关闭')" value="CLOSED" />
      </el-select>
      <el-button type="primary" :loading="loading" @click="handleSearch">{{ $t('查询') }}</el-button>
      <el-button @click="handleReset">{{ $t('重置') }}</el-button>
    </div>

    <div v-if="loading" class="card-grid">
      <el-skeleton v-for="i in 6" :key="i" animated>
        <template #template>
          <el-skeleton-item variant="rect" style="height: 190px; border-radius: var(--radius-lg)" />
        </template>
      </el-skeleton>
    </div>

    <div v-else class="card-grid">
      <div 
        v-for="row in tableData" 
        :key="row.id" 
        class="order-card"
        @click="handleDetail(row)"
      >
        <div class="card-header">
          <span class="order-no">{{ row.orderNo }}</span>
          <span :class="['status-dot', `status-dot--${statusConfig[row.status]?.tag}`]"></span>
        </div>
        
        <div class="card-body">
          <div class="card-product-row">
            <div class="card-product">{{ row.productName }}</div>
            <span :class="['priority-tag', `priority-tag--${(row.priority || 'MEDIUM').toLowerCase()}`]">
              {{ priorityText(row.priority) }}
            </span>
          </div>
          <div class="card-model">{{ $t('型号：{model}', { model: row.productModel || '-' }) }}</div>
          <div class="card-meta">
            <span class="meta-item">
              <el-icon><Coin /></el-icon>
              <span>{{ $t('计划: {qty}', { qty: row.planQuantity }) }}</span>
            </span>
            <span class="meta-item">
              <el-icon><CircleCheck /></el-icon>
              <span>{{ $t('完成: {qty}', { qty: row.completedQuantity || 0 }) }}</span>
            </span>
          </div>
          
          <div class="card-progress">
            <div class="progress-info">
              <span class="progress-label">{{ $t('进度') }}</span>
              <span class="progress-value">{{ getProgress(row) }}%</span>
            </div>
            <div class="progress-bar">
              <div class="progress-fill" :style="{ width: getProgress(row) + '%' }"></div>
            </div>
          </div>

          <div class="card-time">
            <el-icon><Calendar /></el-icon>
            <span>{{ row.plannedStartTime ? row.plannedStartTime.substring(5, 16) : '--' }} ~ {{ row.plannedEndTime ? row.plannedEndTime.substring(5, 16) : '--' }}</span>
          </div>
        </div>
        
        <div class="card-footer">
          <span :class="['status-tag', `status-tag--${statusConfig[row.status]?.tag}`]">
            {{ statusConfig[row.status]?.text }}
          </span>
          <div class="card-actions" @click.stop>
            <el-button size="small" link @click="handleDetail(row)">{{ $t('详情') }}</el-button>
            <el-dropdown trigger="click" @command="(cmd: string) => handleCommand(cmd, row)">
              <el-button size="small" link>
                <el-icon><MoreFilled /></el-icon>
              </el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item v-if="row.status === 'CREATED'" command="issue">{{ $t('下发') }}</el-dropdown-item>
                  <el-dropdown-item v-if="canStart(row)" command="start">{{ $t('开始生产') }}</el-dropdown-item>
                  <el-dropdown-item v-if="canReport(row)" command="report">{{ $t('报工') }}</el-dropdown-item>
                  <el-dropdown-item v-if="canComplete(row)" command="complete">{{ $t('完成') }}</el-dropdown-item>
                  <el-dropdown-item v-if="canClose(row)" command="close">{{ $t('关闭') }}</el-dropdown-item>
                  <el-dropdown-item v-if="canEdit(row)" command="edit" divided>{{ $t('编辑') }}</el-dropdown-item>
                  <el-dropdown-item v-if="canDelete(row)" command="delete" :class="'danger-item'">{{ $t('删除') }}</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </div>
        </div>
      </div>
      
      <div v-if="tableData.length === 0 && !loading" class="empty-state">
        <el-icon size="48"><Document /></el-icon>
        <p>{{ $t('暂无工单数据') }}</p>
      </div>
    </div>

    <div class="pagination-wrapper">
      <el-pagination
        v-model:current-page="pagination.page"
        v-model:page-size="pagination.size"
        :total="pagination.total"
        :page-sizes="[12, 24, 48]"
        layout="total, sizes, prev, pager, next"
        @size-change="loadData"
        @current-change="loadData"
      />
    </div>

    <el-dialog v-model="dialogVisible" :title="$t(dialogTitle)" width="600px" :close-on-click-modal="false" @closed="resetFormValidation">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="88px">
        <el-form-item v-if="form.id" :label="$t('工单编号')">
          <el-input v-model="form.orderNo" disabled />
        </el-form-item>
        <el-form-item v-if="!settings.autoOrderNo && !form.id" :label="$t('工单编号')" prop="orderNo">
          <el-input v-model="form.orderNo" :placeholder="$t('请输入手动工单编号，如 WO-2026-001')" maxlength="50" clearable />
        </el-form-item>
        <el-form-item :label="$t('产品名称')" prop="productName">
          <el-input v-model="form.productName" :placeholder="$t('请输入产品名称')" maxlength="100" clearable />
        </el-form-item>
        <el-form-item :label="$t('产品型号')" prop="productModel">
          <el-input v-model="form.productModel" :placeholder="$t('请输入产品型号')" maxlength="100" clearable />
        </el-form-item>
        <div class="form-row-2">
          <el-form-item :label="$t('计划数量')" prop="planQuantity">
            <el-input-number v-model="form.planQuantity" :min="1" :step="1" controls-position="right" style="width: 100%" />
          </el-form-item>
          <el-form-item :label="$t('优先级')" prop="priority">
            <el-select v-model="form.priority" style="width: 100%">
              <el-option :label="$t('高优先级')" value="HIGH" />
              <el-option :label="$t('中优先级')" value="MEDIUM" />
              <el-option :label="$t('低优先级')" value="LOW" />
            </el-select>
          </el-form-item>
        </div>
        <div class="form-row-2">
          <el-form-item :label="$t('工位')" prop="workstationId">
            <el-select v-model="form.workstationId" filterable clearable :placeholder="$t('请选择工位')" style="width: 100%">
              <el-option v-for="ws in workstationOptions" :key="ws.id" :label="ws.workstationName || ws.name" :value="ws.id" />
            </el-select>
          </el-form-item>
          <el-form-item :label="$t('工艺模板')" prop="processTemplateId">
            <el-select v-model="form.processTemplateId" filterable clearable :placeholder="$t('请选择模板')" style="width: 100%">
              <el-option v-for="tpl in templateOptions" :key="tpl.id" :label="tpl.templateName" :value="tpl.id" />
            </el-select>
          </el-form-item>
        </div>
        <div class="form-row-2">
          <el-form-item :label="$t('计划开始')" prop="plannedStartTime">
            <el-date-picker
              v-model="form.plannedStartTime"
              type="datetime"
              :placeholder="$t('选择开始时间')"
              value-format="YYYY-MM-DDTHH:mm:ss"
              style="width: 100%"
              @change="onPlanStartChange"
            />
          </el-form-item>
          <el-form-item :label="$t('计划结束')" prop="plannedEndTime">
            <el-date-picker
              v-model="form.plannedEndTime"
              type="datetime"
              :placeholder="$t('选择结束时间')"
              value-format="YYYY-MM-DDTHH:mm:ss"
              style="width: 100%"
            />
          </el-form-item>
        </div>
        <el-form-item :label="$t('备注')" prop="remark">
          <el-input v-model="form.remark" type="textarea" :rows="3" maxlength="500" show-word-limit :placeholder="$t('可选，填写工单说明或注意事项')" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="formSubmitting" @click="dialogVisible = false">{{ $t('取消') }}</el-button>
        <el-button type="primary" :loading="formSubmitting" @click="handleSubmit">{{ $t('确定') }}</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="detailVisible" :title="$t('工单详情')" width="720px">
      <el-descriptions :column="2" border>
        <el-descriptions-item :label="$t('工单编号')">{{ detailData.orderNo }}</el-descriptions-item>
        <el-descriptions-item :label="$t('状态')">
          <span :class="['status-tag', `status-tag--${statusConfig[detailData.status]?.tag}`]">
            {{ statusConfig[detailData.status]?.text }}
          </span>
        </el-descriptions-item>
        <el-descriptions-item :label="$t('产品名称')">{{ detailData.productName }}</el-descriptions-item>
        <el-descriptions-item :label="$t('产品型号')">{{ detailData.productModel || '-' }}</el-descriptions-item>
        <el-descriptions-item :label="$t('计划数量')">{{ detailData.planQuantity }}</el-descriptions-item>
        <el-descriptions-item :label="$t('已完成')">{{ detailData.completedQuantity || 0 }}</el-descriptions-item>
        <el-descriptions-item :label="$t('优先级')">{{ priorityText(detailData.priority) }}</el-descriptions-item>
        <el-descriptions-item :label="$t('工位')">
          {{ workstationName(detailData.workstationId) }}
        </el-descriptions-item>
        <el-descriptions-item :label="$t('工艺模板')">
          {{ templateName(detailData.processTemplateId) }}
        </el-descriptions-item>
        <el-descriptions-item :label="$t('排产顺序')">{{ detailData.sortOrder ?? 0 }}</el-descriptions-item>
        <el-descriptions-item :label="$t('计划开始')">{{ fmtDateTime(detailData.plannedStartTime) }}</el-descriptions-item>
        <el-descriptions-item :label="$t('计划结束')">{{ fmtDateTime(detailData.plannedEndTime) }}</el-descriptions-item>
        <el-descriptions-item :label="$t('实际开始')">{{ fmtDateTime(detailData.actualStartTime) }}</el-descriptions-item>
        <el-descriptions-item :label="$t('实际结束')">{{ fmtDateTime(detailData.actualEndTime) }}</el-descriptions-item>
        <el-descriptions-item :label="$t('创建时间')">{{ fmtDateTime(detailData.createTime) }}</el-descriptions-item>
        <el-descriptions-item :label="$t('更新时间')">{{ fmtDateTime(detailData.updateTime) }}</el-descriptions-item>
        <el-descriptions-item :label="$t('备注')" :span="2">{{ detailData.remark || '-' }}</el-descriptions-item>
      </el-descriptions>

      <div class="detail-reports">
        <div class="detail-reports-head">
          <span class="detail-reports-title">{{ $t('报工记录') }}</span>
          <span class="detail-reports-count">{{ $t('{n} 条', { n: reportList.length }) }}</span>
        </div>
        <div v-if="reportsLoading" class="reports-empty">{{ $t('正在加载报工记录…') }}</div>
        <div v-else-if="!reportList.length" class="reports-empty">{{ $t('暂无报工记录') }}</div>
        <div v-else class="report-list">
          <div v-for="r in reportList" :key="r.id" class="report-item">
            <div class="report-item-top">
              <span class="report-time">{{ fmtReportTime(r.reportTime) }}</span>
              <span :class="['status-tag', `status-tag--${auditStatusOf(r).tag}`]">{{ auditStatusOf(r).text }}</span>
            </div>
            <div class="report-item-meta">
              <span>{{ $t('报工') }} <b>{{ r.reportQuantity }}</b></span>
              <span class="ok">{{ $t('良品') }} <b>{{ r.qualifiedQuantity ?? '-' }}</b></span>
              <span class="bad">{{ $t('不良') }} <b>{{ r.defectiveQuantity ?? 0 }}</b></span>
              <span v-if="r.snStart || r.snEnd">SN {{ r.snStart || '-' }}<template v-if="r.snEnd"> ~ {{ r.snEnd }}</template></span>
            </div>
            <div v-if="r.remark" class="report-remark">{{ $t('备注：{remark}', { remark: r.remark }) }}</div>
          </div>
        </div>
      </div>
      <template #footer>
        <el-button @click="detailVisible = false">{{ $t('关闭') }}</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="reportVisible" :title="$t('提交报工')" width="460px" :close-on-click-modal="false">
      <el-form :model="reportForm" label-width="84px">
        <div class="report-order-bar">
          <span class="report-order-no">{{ reportForm.orderNo }}</span>
          <span>{{ $t('计划 {plan} · 已完成 {completed} · 剩余', { plan: reportForm.planQuantity, completed: reportForm.completedQuantity }) }} <b>{{ reportForm.remaining }}</b></span>
        </div>
        <el-form-item :label="$t('报工数量')">
          <div class="report-qty-row">
            <el-input-number
              v-model="reportForm.reportQuantity"
              :min="1"
              :max="Math.max(1, reportForm.remaining)"
              controls-position="right"
              style="flex: 1"
              @change="onReportQuantityChange"
            />
            <el-button v-if="reportForm.remaining > 0" link type="primary" @click="fillRemaining">{{ $t('全部报工') }}</el-button>
          </div>
        </el-form-item>
        <div class="form-row-2">
          <el-form-item :label="$t('良品数量')">
            <el-input-number v-model="reportForm.qualifiedQuantity" :min="0" :max="reportForm.reportQuantity" controls-position="right" style="width: 100%" />
          </el-form-item>
          <el-form-item :label="$t('不良数量')">
            <el-input-number v-model="reportForm.defectiveQuantity" :min="0" :max="reportForm.reportQuantity" controls-position="right" style="width: 100%" @change="onDefectiveChange" />
          </el-form-item>
        </div>
        <el-form-item :label="$t('SN起始')">
          <el-input v-model="reportForm.sn" :placeholder="$t('可选，用于质量追溯')" maxlength="100" clearable />
        </el-form-item>
        <el-form-item :label="$t('SN结束')">
          <el-input v-model="reportForm.snEnd" :placeholder="$t('可选，批量报工序列号区间')" maxlength="100" clearable />
        </el-form-item>
        <el-form-item :label="$t('备注')">
          <el-input v-model="reportForm.remark" type="textarea" :rows="2" maxlength="500" :placeholder="$t('可选')" />
        </el-form-item>
        <div v-if="settings.reportApproval || (settings.autoMarkDefect && reportForm.defectiveQuantity > 0)" class="report-hint-box">
          <span v-if="settings.reportApproval">{{ $t('提交后进入待审核状态，审核通过后才计入完成数量') }}</span>
          <span v-if="settings.autoMarkDefect && reportForm.defectiveQuantity > 0">{{ $t('存在不良数量，提交后将自动生成一条不合格质检记录') }}</span>
        </div>
      </el-form>
      <template #footer>
        <el-button :disabled="reportSubmitting" @click="reportVisible = false">{{ $t('取消') }}</el-button>
        <el-button type="primary" :loading="reportSubmitting" @click="handleSubmitReport">{{ $t('提交') }}</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="auditVisible" :title="$t('报工审核')" width="720px">
      <div v-if="auditLoading" class="audit-loading">
        <el-icon class="is-loading"><Loading /></el-icon>
        {{ $t('加载待审核报工...') }}
      </div>
      <div v-else-if="!pendingReports.length" class="audit-empty">
        <el-icon :size="30"><CircleCheck /></el-icon>
        <p>{{ $t('暂无待审核的报工记录') }}</p>
      </div>
      <div v-else class="audit-list">
        <div v-for="r in pendingReports" :key="r.id" class="audit-item">
          <div class="audit-main">
            <div class="audit-top">
              <span class="audit-order">{{ r.orderNo || $t('工单 #{id}', { id: r.workOrderId }) }}</span>
              <span class="audit-time">{{ fmtReportTime(r.reportTime) }}</span>
            </div>
            <div class="audit-product">{{ r.productName || '-' }}</div>
            <div class="audit-meta">
              <span>{{ $t('报工') }} <b>{{ r.reportQuantity }}</b></span>
              <span class="ok">{{ $t('良品') }} <b>{{ r.qualifiedQuantity ?? '-' }}</b></span>
              <span class="bad">{{ $t('不良') }} <b>{{ r.defectiveQuantity ?? 0 }}</b></span>
              <span>{{ $t('进度 {done} / {plan}', { done: r.completedQuantity || 0, plan: r.planQuantity || 0 }) }}</span>
            </div>
            <div v-if="r.remark" class="audit-remark">{{ $t('备注：{remark}', { remark: r.remark }) }}</div>
          </div>
          <div class="audit-actions">
            <el-button size="small" type="success" plain :loading="auditSubmitting === r.id" @click="handleApproveReport(r)">{{ $t('通过') }}</el-button>
            <el-button size="small" type="danger" plain :disabled="auditSubmitting === r.id" @click="handleRejectReport(r)">{{ $t('驳回') }}</el-button>
          </div>
        </div>
      </div>
      <template #footer>
        <el-button @click="auditVisible = false">{{ $t('关闭') }}</el-button>
        <el-button :loading="auditLoading" @click="loadPendingReports">{{ $t('刷新') }}</el-button>
      </template>
    </el-dialog>

    <AiAssistant
      v-if="aiVisible"
      :visible="true"
      floating
      :context="aiContext"
      :scenarios="aiScenarios"
      auto-new
      @close="aiVisible = false"
    />
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted, onUnmounted, computed, watch, nextTick } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getWorkOrderPage, getWorkOrderDetail, getWorkOrderReports, createWorkOrder, updateWorkOrder, issueWorkOrder, startWorkOrder, completeWorkOrder, closeWorkOrder, deleteWorkOrder, submitReport, getTemplatePage, getPendingReports, approveReport, rejectReport } from '@/api/services'
import { createQualityRecord } from '@/api/services'
import { getWorkstationList } from '@/api/dashboard'
import { Document, Plus, Search, Coin, CircleCheck, Calendar, MoreFilled, MagicStick, DataAnalysis, Warning, TrendCharts, Loading } from '@element-plus/icons-vue'
import AiAssistant from '@/components/ai/AiAssistant.vue'
import { onDataChanged } from '@/utils/events'
import { useSettingsStore } from '@/stores/settings'
import { useNotificationStore } from '@/stores/notification'
import { useAutoRefresh } from '@/composables/useAutoRefresh'

const settingsStore = useSettingsStore()
const settings = settingsStore.settings
const noticeStore = useNotificationStore()
const { t } = useI18n()

const loading = ref(false)
const formSubmitting = ref(false)
const dialogVisible = ref(false)
const dialogTitle = ref('新建工单')
const detailVisible = ref(false)
const reportVisible = ref(false)
const detailData = ref<any>({})
const reportList = ref<any[]>([])
const reportsLoading = ref(false)
const tableData = ref<any[]>([])
const workstationOptions = ref<any[]>([])
const templateOptions = ref<any[]>([])

/* ===== 页面级 AI 助手（工单管理） ===== */
const aiVisible = ref(false)
const aiScenarios = computed(() => [
  { icon: DataAnalysis, text: t('分析当前工单的交期风险') },
  { icon: TrendCharts, text: t('生产进度总览与瓶颈分析') },
  { icon: Warning, text: t('排查异常或延期工单') },
  { icon: MagicStick, text: t('评估产线产能负荷') },
])
const aiContext = computed(() => ({
  page: t('工单管理'),
  filters: { status: searchForm.status || null, keyword: searchForm.keyword || null },
  summary: t('当前页面显示 {count} 个工单（筛选：{status}{keyword}）。工单列表：', {
    count: tableData.value.length,
    status: searchForm.status || t('全部状态'),
    keyword: searchForm.keyword ? t('，关键字 {keyword}', { keyword: searchForm.keyword }) : '',
  }) +
    tableData.value.map((r: any) => ({
      orderNo: r.orderNo,
      product: r.productName,
      status: r.status,
      priority: r.priority,
      plan: r.planQuantity,
      completed: r.completedQuantity || 0,
      progress: getProgress(r) + '%',
      window: `${r.plannedStartTime || '--'} ~ ${r.plannedEndTime || '--'}`,
    })),
}))

const searchForm = reactive({ keyword: '', status: '' })
const pagination = reactive({ page: 1, size: 12, total: 0 })
const formRef = ref()

const form = reactive({
  id: null as number | null,
  orderNo: '',
  productName: '',
  productModel: '',
  planQuantity: 100,
  workstationId: null as number | null,
  processTemplateId: null as number | null,
  priority: 'MEDIUM',
  plannedStartTime: '',
  plannedEndTime: '',
  remark: ''
})

const reportForm = reactive({
  workOrderId: null as number | null,
  orderNo: '',
  reportQuantity: 1,
  qualifiedQuantity: 1,
  defectiveQuantity: 0,
  sn: '',
  snEnd: '',
  remark: '',
  remaining: 0,
  planQuantity: 0,
  completedQuantity: 0
})
const reportSubmitting = ref(false)

/* ===== 报工审核 ===== */
const pendingReports = ref<any[]>([])
const auditVisible = ref(false)
const auditLoading = ref(false)
const auditSubmitting = ref<string | number | null>(null)
const fmtReportTime = (t: any) => String(t || '').replace('T', ' ').substring(0, 16)

const statusConfig = computed<Record<string, { tag: string; text: string }>>(() => ({
  CREATED: { tag: 'info', text: t('已创建') },
  ISSUED: { tag: 'warning', text: t('已下发') },
  IN_PRODUCTION: { tag: 'primary', text: t('生产中') },
  PENDING_QC: { tag: 'warning', text: t('待质检') },
  COMPLETED: { tag: 'success', text: t('已完成') },
  CLOSED: { tag: 'info', text: t('已关闭') }
}))

const rules = computed(() => ({
  orderNo: [{
    validator: (_rule: any, value: string, callback: any) => {
      if (!settings.autoOrderNo && !form.id && !String(value || '').trim()) {
        callback(new Error(t('请输入工单编号')))
      } else {
        callback()
      }
    },
    trigger: 'blur'
  }],
  productName: [{ required: true, message: t('请输入产品名称'), trigger: 'blur' }],
  productModel: [{ required: true, message: t('请输入产品型号'), trigger: 'blur' }],
  planQuantity: [{ required: true, message: t('请输入计划数量'), trigger: 'blur' }],
  workstationId: [{ required: true, message: t('请选择工位'), trigger: 'change' }],
  processTemplateId: [{ required: true, message: t('请选择工艺模板'), trigger: 'change' }],
  plannedEndTime: [{
    validator: (_rule: any, value: string, callback: any) => {
      if (value && form.plannedStartTime && new Date(value).getTime() <= new Date(form.plannedStartTime).getTime()) {
        callback(new Error(t('计划结束时间必须晚于计划开始时间')))
      } else {
        callback()
      }
    },
    trigger: 'change'
  }]
}))

const getProgress = (row: any) => {
  if (!row.planQuantity) return 0
  return Math.round(((row.completedQuantity || 0) / row.planQuantity) * 100)
}
const priorityMap = computed<Record<string, string>>(() => ({ HIGH: t('高优先级'), MEDIUM: t('中优先级'), LOW: t('低优先级') }))
const priorityText = (p: string) => priorityMap.value[p] || t('中优先级')
const canStart = (row: any) => row.status === 'ISSUED'
const canDelete = (row: any) => row.status === 'CREATED' || row.status === 'CLOSED'
const canEdit = (row: any) => row.status === 'CREATED'
const canReport = (row: any) => row.status === 'IN_PRODUCTION'
const canComplete = (row: any) => row.status === 'IN_PRODUCTION' || row.status === 'PENDING_QC'
const canClose = (row: any) => row.status !== 'CLOSED'

const fmtDateTime = (t: any) => (t ? String(t).replace('T', ' ').substring(0, 19) : '-')
const auditStatusConfig = computed<Record<string, { text: string; tag: string }>>(() => ({
  PENDING: { text: t('待审核'), tag: 'warning' },
  APPROVED: { text: t('已通过'), tag: 'success' },
  REJECTED: { text: t('已驳回'), tag: 'danger' }
}))
const auditStatusOf = (r: any) => {
  const key = String(r?.auditStatus || 'APPROVED').toUpperCase()
  return auditStatusConfig.value[key] || auditStatusConfig.value.APPROVED
}

const workstationName = (id: any) => {
  if (!id) return '-'
  const ws = workstationOptions.value.find((w: any) => w.id === id)
  return ws ? (ws.workstationName || ws.name) : t('工位#{id}', { id })
}
const templateName = (id: any) => {
  if (!id) return '-'
  const tpl = templateOptions.value.find((item: any) => item.id === id)
  return tpl ? tpl.templateName : t('模板#{id}', { id })
}

const loadOptions = async () => {
  try {
    const ws = await getWorkstationList()
    workstationOptions.value = ws?.data || []
  } catch { /* 静默 */ }
  try {
    const tpl = await getTemplatePage({ current: 1, size: 200 })
    // Long 类型 id 经后端序列化为字符串，这里统一为数字以匹配表单/设置中的模板 id
    templateOptions.value = (tpl?.data?.records || []).map((t: any) => ({ ...t, id: Number(t.id) }))
  } catch { /* 静默 */ }
}

const loadData = async () => {
  loading.value = true
  try {
    const res = await getWorkOrderPage({ current: pagination.page, size: pagination.size, status: searchForm.status, keyword: searchForm.keyword })
    tableData.value = res?.data?.records || []
    pagination.total = res?.data?.total || 0
  } catch (error) { console.error('Failed to load:', error) }
  finally { loading.value = false }
}

const handleSearch = () => {
  pagination.page = 1
  loadData()
}

const handleReset = () => {
  searchForm.keyword = ''
  searchForm.status = ''
  pagination.page = 1
  loadData()
}

const resetFormValidation = () => {
  formRef.value?.clearValidate?.()
  formSubmitting.value = false
}

const onPlanStartChange = () => {
  if (form.plannedEndTime) formRef.value?.validateField?.('plannedEndTime').catch(() => {})
}

const defaultTemplateId = () => {
  const id = settings.defaultTemplate
  if (id === null || id === undefined || Number(id) <= 0) return null
  const found = templateOptions.value.find((t: any) => Number(t.id) === Number(id))
  return found ? Number(found.id) : null
}

const handleCreate = () => {
  form.id = null
  Object.assign(form, {
    orderNo: '',
    productName: '',
    productModel: '',
    planQuantity: 100,
    workstationId: null,
    processTemplateId: defaultTemplateId(),
    priority: 'MEDIUM',
    plannedStartTime: '',
    plannedEndTime: '',
    remark: ''
  })
  dialogTitle.value = '新建工单'
  dialogVisible.value = true
  nextTick(() => formRef.value?.clearValidate?.())
}

const handleEdit = (row: any) => {
  form.id = row.id
  Object.assign(form, {
    orderNo: row.orderNo || '',
    productName: row.productName,
    productModel: row.productModel,
    planQuantity: row.planQuantity,
    workstationId: row.workstationId ?? null,
    processTemplateId: row.processTemplateId ?? null,
    priority: row.priority || 'MEDIUM',
    plannedStartTime: row.plannedStartTime || '',
    plannedEndTime: row.plannedEndTime || '',
    remark: row.remark || ''
  })
  dialogTitle.value = '编辑工单'
  dialogVisible.value = true
  nextTick(() => formRef.value?.clearValidate?.())
}

const handleSubmit = async () => {
  if (formSubmitting.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (valid === false) return
  formSubmitting.value = true
  try {
    if (form.id) {
      await updateWorkOrder(form.id, {
        productName: form.productName.trim(),
        productModel: form.productModel.trim(),
        planQuantity: form.planQuantity,
        workstationId: form.workstationId,
        processTemplateId: form.processTemplateId,
        priority: form.priority,
        plannedStartTime: form.plannedStartTime || null,
        plannedEndTime: form.plannedEndTime || null,
        remark: form.remark,
      })
      ElMessage.success(t('更新成功'))
    } else {
      await createWorkOrder({
        ...form,
        productName: form.productName.trim(),
        productModel: form.productModel.trim(),
        orderNo: settings.autoOrderNo ? undefined : form.orderNo.trim(),
        plannedStartTime: form.plannedStartTime || null,
        plannedEndTime: form.plannedEndTime || null,
      })
      ElMessage.success(t('创建成功'))
      noticeStore.notifyOrder(
        t('新建工单'),
        t('已创建工单：{product}（计划 {qty} 件）', { product: form.productName, qty: form.planQuantity })
      )
    }
    dialogVisible.value = false
    loadData()
  } catch (error: any) { ElMessage.error(error?.message || t('保存失败')) }
  finally { formSubmitting.value = false }
}

const handleDetail = async (row: any) => {
  detailData.value = row
  reportList.value = []
  detailVisible.value = true
  reportsLoading.value = true
  try {
    const [detailRes, reportsRes] = await Promise.allSettled([
      getWorkOrderDetail(row.id),
      getWorkOrderReports(row.id),
    ])
    if (detailRes.status === 'fulfilled') {
      detailData.value = detailRes.value?.data || row
    }
    if (reportsRes.status === 'fulfilled') {
      const list = reportsRes.value?.data
      reportList.value = Array.isArray(list) ? list : []
    }
  } catch {
    detailData.value = row
  } finally {
    reportsLoading.value = false
  }
}

const handleStart = async (row: any) => {
  try {
    await startWorkOrder(row.id)
    ElMessage.success(t('工单已开始'))
    noticeStore.notifyOrder(t('工单开始生产'), t('工单 {orderNo} 已开始生产', { orderNo: row.orderNo }))
    loadData()
  } catch (e: any) {
    ElMessage.error(e?.message || t('操作失败，请先下发工单'))
  }
}

const handleIssue = async (row: any) => {
  try {
    await issueWorkOrder(row.id)
    ElMessage.success(t('工单已下发'))
    noticeStore.notifyOrder(t('工单已下发'), t('工单 {orderNo}（{product}）已下发至工位', { orderNo: row.orderNo, product: row.productName }))
    loadData()
  } catch (e: any) {
    ElMessage.error(e?.message || t('下发失败'))
  }
}

const handleClose = async (row: any) => {
  try {
    await ElMessageBox.confirm(t('确定关闭工单 "{orderNo}" 吗？关闭后不可再操作', { orderNo: row.orderNo }), t('确认关闭'), { type: 'warning' })
    await closeWorkOrder(row.id)
    ElMessage.success(t('工单已关闭'))
    noticeStore.notifyOrder(t('工单已关闭'), t('工单 {orderNo} 已关闭', { orderNo: row.orderNo }))
    loadData()
  } catch (e: any) { if (e !== 'cancel') ElMessage.error(e?.message || t('关闭失败')) }
}

const handleDelete = async (row: any) => {
  try {
    await ElMessageBox.confirm(t('确定删除工单 "{orderNo}" 吗？', { orderNo: row.orderNo }), t('确认删除'), { type: 'warning' })
    await deleteWorkOrder(row.id)
    ElMessage.success(t('删除成功'))
    loadData()
  } catch (e: any) { if (e !== 'cancel') ElMessage.error(e?.message || t('删除失败')) }
}

const handleComplete = async (row: any) => {
  try {
    await ElMessageBox.confirm(t('确定完成工单 "{orderNo}" 吗？', { orderNo: row.orderNo }), t('确认'), { type: 'warning' })
    await completeWorkOrder(row.id)
    ElMessage.success(t('工单已完成'))
    noticeStore.notifyOrder(t('工单已完成'), t('工单 {orderNo}（{product}）已完成', { orderNo: row.orderNo, product: row.productName }))
    loadData()
  } catch (e: any) { if (e !== 'cancel') ElMessage.error(e?.message || t('操作失败')) }
}

const handleReport = (row: any) => {
  const remaining = (row.planQuantity || 0) - (row.completedQuantity || 0)
  if (remaining <= 0) {
    ElMessage.warning(t('该工单已达到计划数量，无需继续报工'))
    return
  }
  Object.assign(reportForm, {
    workOrderId: row.id,
    orderNo: row.orderNo,
    reportQuantity: 1,
    qualifiedQuantity: 1,
    defectiveQuantity: 0,
    sn: '',
    snEnd: '',
    remark: '',
    remaining,
    planQuantity: row.planQuantity || 0,
    completedQuantity: row.completedQuantity || 0
  })
  reportVisible.value = true
}

const onReportQuantityChange = (val: number | undefined) => {
  const qty = Math.max(0, Number(val) || 0)
  if (reportForm.defectiveQuantity > qty) reportForm.defectiveQuantity = qty
  reportForm.qualifiedQuantity = Math.max(0, qty - reportForm.defectiveQuantity)
}

const onDefectiveChange = (val: number | undefined) => {
  const defective = Math.max(0, Math.min(reportForm.reportQuantity, Number(val) || 0))
  reportForm.defectiveQuantity = defective
  reportForm.qualifiedQuantity = Math.max(0, reportForm.reportQuantity - defective)
}

const fillRemaining = () => {
  const qty = Math.max(0, reportForm.remaining)
  if (!qty) return
  reportForm.reportQuantity = qty
  reportForm.defectiveQuantity = Math.min(reportForm.defectiveQuantity, qty)
  reportForm.qualifiedQuantity = qty - reportForm.defectiveQuantity
}

const handleCommand = (cmd: string, row: any) => {
  if (cmd === 'issue') handleIssue(row)
  else if (cmd === 'start') handleStart(row)
  else if (cmd === 'report') handleReport(row)
  else if (cmd === 'complete') handleComplete(row)
  else if (cmd === 'close') handleClose(row)
  else if (cmd === 'edit') handleEdit(row)
  else if (cmd === 'delete') handleDelete(row)
}

/** 不良品自动标记：报工存在不良数量时，按设置自动生成一条不合格质检记录 */
const autoCreateDefectRecord = async (payload: {
  workOrderId: any
  orderNo: string
  sn?: string
  defectiveQuantity: number
  remark?: string
}) => {
  if (!settings.autoMarkDefect || !payload.defectiveQuantity || payload.defectiveQuantity <= 0) return
  try {
    const sn = payload.sn && payload.sn.trim()
      ? payload.sn.trim()
      : `${payload.orderNo || 'WO'}-${Date.now().toString().slice(-6)}`
    await createQualityRecord({
      workOrderId: payload.workOrderId,
      workOrderNo: payload.orderNo,
      sn,
      checkType: settings.defaultQcType || 'IPQC',
      checkResult: 'FAILED',
      defectType: t('报工不良'),
      defectDesc: t('工单 {orderNo} 报工发现 {count} 件不良{remark}', {
        orderNo: payload.orderNo || payload.workOrderId,
        count: payload.defectiveQuantity,
        remark: payload.remark ? t('：{remark}', { remark: payload.remark }) : '',
      })
    })
    ElMessage.warning(t('已自动生成不良质检记录（SN: {sn}）', { sn }))
    noticeStore.notifyQuality(
      t('自动标记不良品'),
      t('工单 {orderNo} 发现 {count} 件不良，已生成质检记录 {sn}', {
        orderNo: payload.orderNo || payload.workOrderId,
        count: payload.defectiveQuantity,
        sn,
      }),
      { toast: true }
    )
  } catch (e: any) {
    console.error('自动生成质检记录失败:', e)
  }
}

/** 报工自动结单：累计完成数量达到计划数量后自动完成工单 */
const tryAutoComplete = async (workOrderId: any, orderNo?: string) => {
  if (!settings.autoCompleteOrder) return
  try {
    const res: any = await getWorkOrderDetail(workOrderId)
    const latest = res?.data || res
    if (!latest) return
    const plan = Number(latest.planQuantity || 0)
    const completed = Number(latest.completedQuantity || 0)
    const status = String(latest.status || '')
    if (plan > 0 && completed >= plan && (status === 'IN_PRODUCTION' || status === 'PENDING_QC')) {
      await completeWorkOrder(workOrderId)
      ElMessage.success(t('已达到计划数量，工单自动结单'))
      noticeStore.notifyOrder(
        t('工单自动结单'),
        t('工单 {orderNo} 达到计划数量，已自动完成', { orderNo: latest.orderNo || orderNo || workOrderId })
      )
    }
  } catch (e: any) {
    ElMessage.warning(e?.message || t('自动结单失败，请手动完成工单'))
  }
}

const handleSubmitReport = async () => {
  if (!reportForm.reportQuantity || reportForm.reportQuantity <= 0) {
    ElMessage.warning(t('请输入报工数量')); return
  }
  if (reportForm.reportQuantity > reportForm.remaining) {
    ElMessage.warning(t('报工数量不能超过剩余量 {remaining}', { remaining: reportForm.remaining })); return
  }
  if (reportForm.qualifiedQuantity + reportForm.defectiveQuantity !== reportForm.reportQuantity) {
    ElMessage.warning(t('良品数量 + 不良数量 必须等于报工数量')); return
  }
  reportSubmitting.value = true
  try {
    await submitReport({
      workOrderId: reportForm.workOrderId,
      reportQuantity: reportForm.reportQuantity,
      qualifiedQuantity: reportForm.qualifiedQuantity,
      defectiveQuantity: reportForm.defectiveQuantity,
      snStart: reportForm.sn.trim() || undefined,
      snEnd: reportForm.snEnd.trim() || undefined,
      remark: reportForm.remark,
      auditRequired: settings.reportApproval
    })
    const orderNo = reportForm.orderNo
    const workOrderId = reportForm.workOrderId
    if (settings.reportApproval) {
      ElMessage.success(t('报工已提交，等待主管审核'))
      noticeStore.notifyOrder(
        t('报工待审核'),
        t('工单 {orderNo} 提交报工 {qty} 件（良品 {good}，不良 {bad}），等待审核', {
          orderNo,
          qty: reportForm.reportQuantity,
          good: reportForm.qualifiedQuantity,
          bad: reportForm.defectiveQuantity,
        })
      )
    } else {
      ElMessage.success(t('报工成功'))
      noticeStore.notifyOrder(
        t('报工完成'),
        t('工单 {orderNo} 报工 {qty} 件（良品 {good}，不良 {bad}）', {
          orderNo,
          qty: reportForm.reportQuantity,
          good: reportForm.qualifiedQuantity,
          bad: reportForm.defectiveQuantity,
        })
      )
      await autoCreateDefectRecord({
        workOrderId,
        orderNo,
        sn: reportForm.sn,
        defectiveQuantity: reportForm.defectiveQuantity,
        remark: reportForm.remark
      })
      await tryAutoComplete(workOrderId, orderNo)
    }
    reportVisible.value = false
    loadData()
    if (settings.reportApproval) loadPendingReports()
  } catch (e: any) { ElMessage.error(e?.message || t('报工失败')) }
  finally { reportSubmitting.value = false }
}

/* ===== 报工审核队列 ===== */
const loadPendingReports = async () => {
  if (!settings.reportApproval) {
    pendingReports.value = []
    return
  }
  auditLoading.value = true
  try {
    const res: any = await getPendingReports()
    pendingReports.value = res?.data || []
  } catch {
    pendingReports.value = []
  } finally {
    auditLoading.value = false
  }
}

const openAudit = () => {
  auditVisible.value = true
  loadPendingReports()
}

const handleApproveReport = async (r: any) => {
  auditSubmitting.value = r.id
  try {
    await approveReport(r.id)
    ElMessage.success(t('工单 {orderNo} 报工审核已通过', { orderNo: r.orderNo || '' }))
    noticeStore.notifyOrder(
      t('报工审核通过'),
      t('工单 {orderNo} 报工 {qty} 件已通过审核，计入完成数量', { orderNo: r.orderNo || r.workOrderId, qty: r.reportQuantity })
    )
    await loadPendingReports()
    await loadData()
    await tryAutoComplete(r.workOrderId, r.orderNo)
    await autoCreateDefectRecord({
      workOrderId: r.workOrderId,
      orderNo: r.orderNo,
      defectiveQuantity: Number(r.defectiveQuantity || 0),
      remark: r.remark
    })
    loadData()
  } catch (e: any) {
    ElMessage.error(e?.message || t('审核失败'))
  } finally {
    auditSubmitting.value = null
  }
}

const handleRejectReport = async (r: any) => {
  try {
    const { value } = await ElMessageBox.prompt(t('请输入驳回原因（可选）'), t('驳回报工 - {orderNo}', { orderNo: r.orderNo || '' }), {
      confirmButtonText: t('确认驳回'),
      cancelButtonText: t('取消'),
      inputType: 'textarea',
      inputPlaceholder: t('如：数量与实际不符')
    })
    auditSubmitting.value = r.id
    await rejectReport(r.id, { remark: value || '' })
    ElMessage.success(t('已驳回报工'))
    noticeStore.notifyOrder(
      t('报工审核驳回'),
      t('工单 {orderNo} 的报工 {qty} 件被驳回{reason}', {
        orderNo: r.orderNo || r.workOrderId,
        qty: r.reportQuantity,
        reason: value ? t('：{remark}', { remark: value }) : '',
      })
    )
    await loadPendingReports()
  } catch (e: any) {
    if (e !== 'cancel' && e !== 'close') ElMessage.error(e?.message || t('驳回失败'))
  } finally {
    auditSubmitting.value = null
  }
}

let offDataChanged: (() => void) | null = null

watch(
  () => settings.reportApproval,
  (enabled) => {
    if (enabled) loadPendingReports()
    else {
      pendingReports.value = []
      auditVisible.value = false
    }
  }
)

useAutoRefresh(() => {
  loadData()
  if (settings.reportApproval) loadPendingReports()
})

onMounted(() => {
  loadData()
  loadOptions()
  if (settings.reportApproval) loadPendingReports()
  // AI 助手创建工单等操作后自动刷新列表
  offDataChanged = onDataChanged('workorder', () => loadData())
})

onUnmounted(() => {
  offDataChanged?.()
})
</script>

<style scoped>
.page-wrapper {
  background: var(--bg-app);
  min-height: 100%;
}

.create-btn { height: 36px; padding: 0 16px; border-radius: var(--radius-md); }

.search-input { width: 200px; }
.status-select { width: 120px; }

.order-card {
  background: var(--bg-card);
  border: 1px solid var(--border-light);
  border-radius: var(--radius-lg);
  padding: 18px;
  cursor: pointer;
  transition: all var(--transition-normal);
}

.order-card:hover {
  border-color: var(--accent);
  transform: translateY(-3px);
  box-shadow: var(--shadow-md);
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 14px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--border-light);
}

.order-no {
  font-size: 14px;
  font-weight: 600;
  color: var(--accent);
  font-family: monospace;
}

.status-dot { width: 8px; height: 8px; border-radius: 50%; }
.status-dot--info { background: var(--info); }
.status-dot--warning { background: var(--warning); box-shadow: 0 0 6px var(--warning); }
.status-dot--primary { background: var(--accent); box-shadow: 0 0 6px var(--accent); }
.status-dot--success { background: var(--success); box-shadow: 0 0 6px var(--success); }

.card-body { margin-bottom: 14px; }

.card-product-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  margin-bottom: 4px;
}
.card-model {
  font-size: 11.5px;
  color: var(--text-tertiary);
  margin-bottom: 12px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.card-product {
  font-size: 16px;
  font-weight: 600;
  color: var(--text-primary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.priority-tag {
  flex-shrink: 0;
  font-size: 11px;
  font-weight: 500;
  padding: 2px 8px;
  border-radius: 10px;
}
.priority-tag--high { background: var(--danger-light); color: var(--danger); }
.priority-tag--medium { background: var(--warning-light); color: var(--warning); }
.priority-tag--low { background: var(--info-light); color: var(--info); }

.card-meta {
  display: flex;
  gap: 16px;
  margin-bottom: 14px;
}

.meta-item {
  display: flex;
  align-items: center;
  gap: 4px;
  font-size: 12px;
  color: var(--text-muted);
}

.meta-item .el-icon { font-size: 14px; }

.card-progress {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.progress-info {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.progress-label { font-size: 12px; color: var(--text-muted); }
.progress-value { font-size: 13px; font-weight: 600; color: var(--text-secondary); }

.progress-bar {
  height: 6px;
  background: var(--border-color);
  border-radius: 3px;
  overflow: hidden;
}

.progress-fill {
  height: 100%;
  background: var(--gradient-primary);
  border-radius: 3px;
  transition: width 0.3s ease;
}

.card-time {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--text-muted);
  margin-top: 10px;
}
.card-time .el-icon { font-size: 13px; }

.card-footer {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding-top: 12px;
  border-top: 1px solid var(--border-light);
}

.card-actions { display: flex; align-items: center; gap: 2px; }
.card-actions :deep(.danger-item) { color: var(--danger); }

.form-hint {
  font-size: 12px;
  color: var(--text-muted);
  line-height: 1.6;
  margin-top: 4px;
}

.audit-btn { position: relative; }
.audit-count {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  margin-left: 4px;
  border-radius: 999px;
  background: var(--accent);
  color: #fff;
  font-size: 11px;
  font-weight: 700;
  line-height: 1;
}

.report-hint-box {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin: 2px 0 0 80px;
  padding: 9px 11px;
  border-radius: 10px;
  background: var(--bg-hover);
  border: 1px solid var(--border-light);
  font-size: 12px;
  color: var(--text-tertiary);
  line-height: 1.55;
}

.audit-loading,
.audit-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  padding: 40px 16px;
  color: var(--text-tertiary);
  font-size: 13px;
}
.audit-empty .el-icon { color: var(--success); }
.audit-empty p { margin: 0; }

.audit-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  max-height: 420px;
  overflow-y: auto;
}
.audit-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 14px 16px;
  border-radius: 12px;
  border: 1px solid var(--border-light);
  background: var(--bg-input);
}
.audit-main { min-width: 0; flex: 1; display: flex; flex-direction: column; gap: 6px; }
.audit-top { display: flex; align-items: center; justify-content: space-between; gap: 10px; }
.audit-order {
  font-size: 13.5px;
  font-weight: 700;
  color: var(--accent);
  font-family: 'SF Mono', Consolas, monospace;
}
.audit-time { font-size: 11.5px; color: var(--text-muted); white-space: nowrap; }
.audit-product { font-size: 13px; font-weight: 600; color: var(--text-primary); }
.audit-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 16px;
  font-size: 12px;
  color: var(--text-tertiary);
}
.audit-meta b { color: var(--text-primary); font-weight: 600; }
.audit-meta .ok b { color: var(--success); }
.audit-meta .bad b { color: var(--danger); }
.audit-remark { font-size: 12px; color: var(--text-tertiary); line-height: 1.5; word-break: break-word; }
.audit-actions { display: flex; align-items: center; gap: 6px; flex-shrink: 0; }

/* ===== 表单 UX ===== */
.form-row-2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0 12px;
}
.detail-reports {
  margin-top: 16px;
  padding-top: 14px;
  border-top: 1px solid var(--border-light);
}
.detail-reports-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
}
.detail-reports-title { font-size: 13px; font-weight: 600; color: var(--text-primary); }
.detail-reports-count {
  font-size: 10.5px;
  color: var(--text-tertiary);
  background: var(--bg-hover);
  border-radius: 999px;
  padding: 1px 7px;
}
.reports-empty {
  padding: 16px 0;
  text-align: center;
  font-size: 12px;
  color: var(--text-tertiary);
  border: 1px dashed var(--border-light);
  border-radius: 10px;
}
.report-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  max-height: 240px;
  overflow-y: auto;
}
.report-item {
  padding: 9px 11px;
  border-radius: 10px;
  background: var(--bg-input);
  border: 1px solid var(--border-light);
  display: flex;
  flex-direction: column;
  gap: 5px;
}
.report-item-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.report-time { font-size: 11px; color: var(--text-muted); font-family: 'SF Mono', Consolas, monospace; }
.report-item-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 14px;
  font-size: 12px;
  color: var(--text-secondary);
}
.report-item-meta b { color: var(--text-primary); }
.report-item-meta .ok b { color: var(--success); }
.report-item-meta .bad b { color: var(--danger); }
.report-remark { font-size: 11.5px; color: var(--text-tertiary); line-height: 1.5; }

.report-order-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 6px 12px;
  padding: 8px 11px;
  margin-bottom: 14px;
  border-radius: 10px;
  background: var(--bg-hover);
  border: 1px solid var(--border-light);
  font-size: 11.5px;
  color: var(--text-tertiary);
}
.report-order-no {
  font-family: 'SF Mono', Consolas, monospace;
  font-size: 12.5px;
  font-weight: 600;
  color: var(--accent);
}
.report-order-bar b { color: var(--text-primary); }
.report-qty-row { display: flex; align-items: center; gap: 8px; width: 100%; }
.report-hint-box { margin-left: 84px; }

@media (max-width: 640px) {
  .form-row-2 { grid-template-columns: 1fr; }
  .report-hint-box { margin-left: 0; }
}
</style>