<template>
  <div class="page-view basic-list-page inventory-page">
    <PageHeader :title="$t('库存中心')" :description="$t('库存总览 · 低库存预警 · 库存流水')" :icon="Box">
      <template #actions>
        <el-button v-if="canManage" type="primary" class="create-btn" @click="openInitDialog()">
          <el-icon><Plus /></el-icon>{{ $t('新增库存') }}
        </el-button>
        <el-button :loading="overviewLoading" @click="refreshAll">
          <el-icon><Refresh /></el-icon>{{ $t('刷新') }}
        </el-button>
      </template>
    </PageHeader>

    <div class="stats-grid inventory-stats">
      <StatCard :icon="Box" :value="summary.totalMaterials ?? 0" :label="$t('物料总数')" tone="primary" />
      <StatCard :icon="Goods" :value="formatQty(summary.totalQuantity)" :label="$t('库存总量')" tone="info" />
      <StatCard :icon="Coin" :value="'¥' + formatMoney(summary.totalValue)" :label="$t('库存金额')" tone="success" />
      <StatCard
        :icon="Warning"
        :value="summary.lowStockCount ?? 0"
        :label="$t('低库存预警')"
        tone="warning"
        :active="filters.lowStock"
        @select="toggleLowStock"
      />
    </div>

    <div v-if="Number(summary.lowStockCount || 0) > 0" class="low-stock-banner" @click="showLowStock">
      <div class="banner-main">
        <el-icon><Warning /></el-icon>
        <span>{{ $t('有 {n} 种物料低于最低库存阈值', { n: summary.lowStockCount }) }}</span>
        <span v-if="Number(summary.outOfStockCount || 0) > 0" class="banner-sub">{{ $t('其中 {n} 种暂无库存', { n: summary.outOfStockCount }) }}</span>
      </div>
      <el-button link type="warning">{{ $t('查看低库存物料') }} →</el-button>
    </div>

    <div class="tabs-shell">
      <el-tabs v-model="activeTab" class="inventory-tabs">
        <el-tab-pane :label="$t('库存总览')" name="overview">
          <div class="tab-toolbar">
            <div class="toolbar-filters">
              <el-input
                v-model="filters.keyword"
                :placeholder="$t('搜索物料编码或名称...')"
                clearable
                class="search-input"
                :prefix-icon="Search"
                @keyup.enter="loadOverview"
                @clear="loadOverview"
              />
              <el-select v-model="filters.warehouse" :placeholder="$t('全部仓库')" clearable style="width: 150px" @change="loadOverview">
                <el-option v-for="w in warehouses" :key="w" :label="w" :value="w" />
              </el-select>
              <el-checkbox v-model="filters.lowStock" border @change="loadOverview">{{ $t('仅看低库存') }}</el-checkbox>
              <el-button type="primary" :loading="overviewLoading" @click="loadOverview">
                <el-icon><Search /></el-icon>{{ $t('查询') }}
              </el-button>
              <el-button @click="resetOverviewFilters">
                <el-icon><RefreshLeft /></el-icon>{{ $t('重置') }}
              </el-button>
            </div>
            <ResultCount :count="overviewRows.length" label-key="共 {n} 条库存记录" />
          </div>

          <DataTableCard variant="panel" :loading="overviewLoading" :empty="!overviewRows.length" :skeleton-rows="6">
            <el-table v-loading="overviewLoading" :data="overviewRows" stripe style="width:100%" :empty-text="$t('暂无库存数据')">
              <el-table-column :label="$t('物料')" min-width="220">
                <template #default="{ row }">
                  <div class="material-cell">
                    <span class="cell-code">{{ row.materialCode }}</span>
                    <span class="material-name">{{ row.materialName }}</span>
                  </div>
                </template>
              </el-table-column>
              <el-table-column :label="$t('类型')" width="100" align="center">
                <template #default="{ row }">
                  <el-tag :type="typeMap[row.materialType] || 'info'" size="small" effect="plain">{{ typeLabel(row.materialType) }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column :label="$t('仓库 / 批次')" min-width="170">
                <template #default="{ row }">
                  <template v-if="row.hasInventory">
                    <div class="warehouse-cell">
                      <span>{{ row.warehouse || '-' }}</span>
                      <small>{{ row.batchNo || '-' }}</small>
                    </div>
                  </template>
                  <span v-else class="muted-text">{{ $t('尚未建立库存') }}</span>
                </template>
              </el-table-column>
              <el-table-column :label="$t('库存数量')" width="120" align="right">
                <template #default="{ row }">
                  <span class="qty-strong">{{ formatQty(row.quantity) }}</span>
                  <span class="unit-text">{{ unitLabel(row.unit) }}</span>
                </template>
              </el-table-column>
              <el-table-column :label="$t('可用 / 锁定')" width="140" align="right">
                <template #default="{ row }">
                  <span :class="['qty-available', { 'is-zero': Number(row.availableQuantity || 0) <= 0 }]">{{ formatQty(row.availableQuantity) }}</span>
                  <span class="muted-inline"> / {{ formatQty(row.lockedQuantity) }}</span>
                </template>
              </el-table-column>
              <el-table-column :label="$t('安全库存')" width="145" align="center">
                <template #default="{ row }">
                  <span class="stock-threshold">{{ formatQty(row.minStock) }} ~ {{ formatQty(row.maxStock) }}</span>
                </template>
              </el-table-column>
              <el-table-column :label="$t('库存状态')" width="116" align="center">
                <template #default="{ row }">
                  <el-tag v-if="row.outOfStock" type="danger" size="small" effect="light">{{ $t('缺货') }}</el-tag>
                  <el-tag v-else-if="row.lowStock" type="warning" size="small" effect="light">{{ $t('低库存') }}</el-tag>
                  <el-tag v-else type="success" size="small" effect="plain">{{ $t('正常') }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column :label="$t('最近变动')" width="150" align="center">
                <template #default="{ row }">{{ formatDateTime(row.lastTransactionTime) }}</template>
              </el-table-column>
              <el-table-column v-if="canManage" :label="$t('操作')" width="150" align="center" fixed="right">
                <template #default="{ row }">
                  <div class="action-group">
                    <el-button v-if="row.hasInventory" text type="primary" size="small" @click="openAdjustDialog(row)">
                      <el-icon><Edit /></el-icon>{{ $t('调整库存') }}
                    </el-button>
                    <el-button v-else text type="primary" size="small" @click="openInitDialog(row)">
                      <el-icon><Plus /></el-icon>{{ $t('初始化库存') }}
                    </el-button>
                  </div>
                </template>
              </el-table-column>
            </el-table>
          </DataTableCard>
        </el-tab-pane>

        <el-tab-pane :label="$t('库存流水')" name="transactions">
          <div class="tab-toolbar">
            <div class="toolbar-filters">
              <el-select v-model="txFilters.materialId" filterable clearable :placeholder="$t('全部物料')" style="width: 210px" @change="searchTransactions">
                <el-option v-for="m in materialOptions" :key="m.id" :label="`${m.materialCode} - ${m.materialName}`" :value="String(m.id)" />
              </el-select>
              <el-select v-model="txFilters.transactionType" clearable :placeholder="$t('全部类型')" style="width: 130px" @change="searchTransactions">
                <el-option :label="$t('入库')" value="RECEIVE" />
                <el-option :label="$t('出库')" value="ISSUE" />
                <el-option :label="$t('退回')" value="RETURN" />
                <el-option :label="$t('调拨')" value="TRANSFER" />
                <el-option :label="$t('调整')" value="ADJUST" />
              </el-select>
              <el-input
                v-model="txFilters.keyword"
                :placeholder="$t('搜索单号、物料或备注...')"
                clearable
                style="width: 220px"
                :prefix-icon="Search"
                @keyup.enter="searchTransactions"
                @clear="searchTransactions"
              />
              <el-button type="primary" :loading="txLoading" @click="searchTransactions">
                <el-icon><Search /></el-icon>{{ $t('查询') }}
              </el-button>
              <el-button @click="resetTxFilters">
                <el-icon><RefreshLeft /></el-icon>{{ $t('重置') }}
              </el-button>
            </div>
            <ResultCount :count="txPagination.total" label-key="共 {n} 条流水" />
          </div>

          <DataTableCard variant="panel" :loading="txLoading" :empty="!txRows.length" :skeleton-rows="6">
            <el-table v-loading="txLoading" :data="txRows" stripe style="width:100%" :empty-text="$t('暂无库存流水')">
              <el-table-column :label="$t('时间')" width="150">
                <template #default="{ row }">{{ formatDateTime(row.createTime) }}</template>
              </el-table-column>
              <el-table-column :label="$t('单号')" min-width="170">
                <template #default="{ row }"><span class="mono-text">{{ row.transactionNo || '-' }}</span></template>
              </el-table-column>
              <el-table-column :label="$t('物料')" min-width="190">
                <template #default="{ row }">
                  <div class="material-cell">
                    <span class="cell-code">{{ row.materialCode || row.materialId || '-' }}</span>
                    <span class="material-name">{{ row.materialName || '' }}</span>
                  </div>
                </template>
              </el-table-column>
              <el-table-column :label="$t('交易类型')" width="100" align="center">
                <template #default="{ row }">
                  <el-tag size="small" effect="plain" :type="txTagType(row.transactionType)">{{ txTypeLabel(row.transactionType) }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column :label="$t('数量')" width="110" align="right">
                <template #default="{ row }">
                  <span :class="Number(row.quantity) >= 0 ? 'qty-positive' : 'qty-negative'">{{ formatSignedQty(row.quantity) }}</span>
                </template>
              </el-table-column>
              <el-table-column :label="$t('结存')" width="100" align="right">
                <template #default="{ row }">{{ formatQty(row.balanceAfter) }}</template>
              </el-table-column>
              <el-table-column :label="$t('批次')" width="120" show-overflow-tooltip>
                <template #default="{ row }">{{ row.batchNo || '-' }}</template>
              </el-table-column>
              <el-table-column :label="$t('关联单据')" width="150">
                <template #default="{ row }">
                  <span v-if="row.referenceType || row.referenceId" class="ref-text">
                    {{ referenceTypeLabel(row.referenceType) }}<template v-if="row.referenceId"> #{{ row.referenceId }}</template>
                  </span>
                  <span v-else>-</span>
                </template>
              </el-table-column>
              <el-table-column prop="remark" :label="$t('备注')" min-width="170" show-overflow-tooltip>
                <template #default="{ row }">{{ row.remark || '-' }}</template>
              </el-table-column>
            </el-table>
            <template #footer>
              <div class="pagination-bar">
                <el-pagination
                  v-model:current-page="txPagination.page"
                  v-model:page-size="txPagination.size"
                  small
                  :total="txPagination.total"
                  :page-sizes="[10, 20, 50]"
                  layout="total, sizes, prev, pager, next"
                  background
                  @size-change="handleTxSizeChange"
                  @current-change="loadTransactions"
                />
              </div>
            </template>
          </DataTableCard>
        </el-tab-pane>
      </el-tabs>
    </div>

    <el-dialog
      v-model="initVisible"
      :title="$t('新增库存')"
      width="560px"
      append-to-body
      class="theme-dialog entity-dialog entity-dialog--compact"
      :close-on-click-modal="false"
      @closed="resetInitForm"
    >
      <el-form ref="initFormRef" :model="initForm" :rules="initRules" label-position="top" class="entity-form" @submit.prevent>
        <EntitySummaryBar :icon="Box" :title="$t('新增库存')" :description="$t('为物料在指定仓库与批次下创建库存记录，并自动写入入库流水')" />
        <EntityFormSection :icon="Box" :title="$t('库存信息')" :description="$t('同一物料在同一仓库与批次下只能有一条库存记录')">
          <div class="entity-grid">
            <el-form-item class="span-2" :label="$t('物料')" prop="materialId">
              <el-select v-model="initForm.materialId" filterable :disabled="initMaterialLocked" :placeholder="$t('请选择物料')" style="width: 100%">
                <el-option v-for="m in materialOptions" :key="m.id" :label="`${m.materialCode} - ${m.materialName}`" :value="String(m.id)" />
              </el-select>
            </el-form-item>
            <el-form-item :label="$t('仓库')" prop="warehouse">
              <el-input v-model="initForm.warehouse" maxlength="50" clearable :placeholder="$t('如 主仓库')" />
            </el-form-item>
            <el-form-item :label="$t('批次')" prop="batchNo">
              <el-input v-model="initForm.batchNo" maxlength="100" clearable :placeholder="$t('如 INIT-BATCH')" />
            </el-form-item>
            <el-form-item class="span-2" :label="$t('库存数量')" prop="quantity">
              <el-input-number v-model="initForm.quantity" :min="0.01" :precision="2" :step="1" controls-position="right" style="width: 100%" />
            </el-form-item>
            <el-form-item class="span-2" :label="$t('备注')" prop="remark">
              <el-input v-model="initForm.remark" type="textarea" :rows="2" maxlength="200" show-word-limit :placeholder="$t('可选，填写初始化原因')" />
            </el-form-item>
          </div>
        </EntityFormSection>
      </el-form>
      <template #footer>
        <EntityDialogFooter :tip="$t('保存后将自动生成入库流水')" :loading="initSaving" @cancel="initVisible = false" @confirm="submitInit" />
      </template>
    </el-dialog>

    <el-dialog
      v-model="adjustVisible"
      :title="$t('调整库存')"
      width="560px"
      append-to-body
      class="theme-dialog entity-dialog entity-dialog--compact"
      :close-on-click-modal="false"
      @closed="resetAdjustForm"
    >
      <el-form ref="adjustFormRef" :model="adjustForm" :rules="adjustRules" label-position="top" class="entity-form" @submit.prevent>
        <EntitySummaryBar :icon="Edit" :title="$t('调整库存')" :description="$t('调整会同步更新库存数量并记录库存流水')" />
        <div v-if="adjustRow" class="adjust-summary">
          <div class="adjust-summary-row"><span>{{ $t('物料') }}</span><b>{{ adjustRow.materialCode }} {{ adjustRow.materialName }}</b></div>
          <div class="adjust-summary-row"><span>{{ $t('仓库 / 批次') }}</span><b>{{ adjustRow.warehouse || '-' }} / {{ adjustRow.batchNo || '-' }}</b></div>
          <div class="adjust-summary-row"><span>{{ $t('当前库存') }}</span><b>{{ formatQty(adjustRow.quantity) }} {{ unitLabel(adjustRow.unit) }}</b></div>
          <div class="adjust-summary-row"><span>{{ $t('可用库存') }}</span><b>{{ formatQty(adjustRow.availableQuantity) }} {{ unitLabel(adjustRow.unit) }}</b></div>
        </div>
        <EntityFormSection :icon="Edit" :title="$t('库存调整')" :description="$t('出库数量不能超过可用库存，锁定库存会自动保留')">
          <el-form-item :label="$t('调整方式')" prop="mode">
            <el-radio-group v-model="adjustForm.mode" class="status-choice">
              <el-radio-button value="in"><el-icon><Plus /></el-icon> {{ $t('入库') }}</el-radio-button>
              <el-radio-button value="out"><el-icon><Minus /></el-icon> {{ $t('出库') }}</el-radio-button>
            </el-radio-group>
          </el-form-item>
          <el-form-item :label="$t('调整数量')" prop="amount">
            <el-input-number v-model="adjustForm.amount" :min="0.01" :precision="2" :step="1" controls-position="right" style="width: 100%" />
          </el-form-item>
          <el-form-item :label="$t('调整原因')" prop="remark">
            <el-input v-model="adjustForm.remark" type="textarea" :rows="2" maxlength="200" show-word-limit :placeholder="$t('可选，填写调整原因')" />
          </el-form-item>
        </EntityFormSection>
      </el-form>
      <template #footer>
        <EntityDialogFooter :tip="$t('保存后不可撤销，请确认调整数量')" :loading="adjusting" @cancel="adjustVisible = false" @confirm="submitAdjust" />
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { Box, Plus, Edit, Search, Refresh, RefreshLeft, Goods, Coin, Warning, Minus } from '@element-plus/icons-vue'
import request from '@/api'
import { getInventoryOverview, getInventoryTransactionPage } from '@/api/dashboard'
import { getMaterialList } from '@/api/services'
import { useUserStore } from '@/stores/user'
import PageHeader from '@/components/common/PageHeader.vue'
import StatCard from '@/components/common/StatCard.vue'
import DataTableCard from '@/components/common/DataTableCard.vue'
import ResultCount from '@/components/common/ResultCount.vue'
import EntitySummaryBar from '@/components/common/EntitySummaryBar.vue'
import EntityFormSection from '@/components/common/EntityFormSection.vue'
import EntityDialogFooter from '@/components/common/EntityDialogFooter.vue'

const { t } = useI18n()
const userStore = useUserStore()
const canManage = computed(() => ['ADMIN', 'MANAGER'].includes(String(userStore.userInfo?.role || '')))
const activeTab = ref<'overview' | 'transactions'>('overview')

const summary = ref<Record<string, any>>({})
const warehouses = ref<string[]>([])
const overviewRows = ref<any[]>([])
const overviewLoading = ref(false)
const filters = reactive({ keyword: '', warehouse: '', lowStock: false })

const materialOptions = ref<any[]>([])

const txRows = ref<any[]>([])
const txLoading = ref(false)
const txFilters = reactive<{ materialId: string; transactionType: string; keyword: string }>({
  materialId: '',
  transactionType: '',
  keyword: '',
})
const txPagination = reactive({ page: 1, size: 20, total: 0 })

const typeMap: Record<string, string> = { RAW: 'warning', SEMI: 'primary', FINISHED: 'success', SUPPLY: 'info' }
function typeLabel(v: string) {
  const m: Record<string, string> = { RAW: t('原材料'), SEMI: t('半成品'), FINISHED: t('成品'), SUPPLY: t('辅助材料') }
  return m[v] || v || '-'
}
function unitLabel(v: string) {
  const m: Record<string, string> = {
    pcs: t('个'), sheet: t('张'), kg: 'kg', m: 'm', pail: t('桶'),
    '个': t('个'), '张': t('张'), '米': t('米'), '桶': t('桶'), '件': t('件'),
  }
  return m[v] || v || ''
}
function formatQty(value: any) {
  const n = Number(value)
  return Number.isFinite(n) ? String(Number(n.toFixed(4))) : '0'
}
function formatMoney(value: any) {
  const n = Number(value)
  return Number.isFinite(n) ? n.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 }) : '0.00'
}
function formatSignedQty(value: any) {
  const n = Number(value)
  if (!Number.isFinite(n)) return '0'
  return `${n > 0 ? '+' : ''}${formatQty(n)}`
}
function formatDateTime(value: any) {
  if (!value) return '-'
  return String(value).replace('T', ' ').substring(0, 16)
}
function txTypeLabel(type: string) {
  const map: Record<string, string> = {
    RECEIVE: t('入库'), ISSUE: t('出库'), TRANSFER: t('调拨'), ADJUST: t('调整'), RETURN: t('退回'),
  }
  return map[String(type || '').toUpperCase()] || type || '-'
}
function txTagType(type: string): 'success' | 'warning' | 'primary' | 'info' | 'danger' {
  const map: Record<string, 'success' | 'warning' | 'primary' | 'info' | 'danger'> = {
    RECEIVE: 'success', ISSUE: 'danger', TRANSFER: 'primary', ADJUST: 'warning', RETURN: 'info',
  }
  return map[String(type || '').toUpperCase()] || 'info'
}
function referenceTypeLabel(type: string) {
  const map: Record<string, string> = {
    WORK_ORDER: t('工单'), BOM: 'BOM', QC: t('质检'), ADJUST: t('库存调整'),
  }
  return map[String(type || '').toUpperCase()] || type || '-'
}

const loadOverview = async () => {
  overviewLoading.value = true
  try {
    const res: any = await getInventoryOverview({
      keyword: filters.keyword.trim() || undefined,
      warehouse: filters.warehouse || undefined,
      lowStock: filters.lowStock || undefined,
    })
    const data = res?.data || res || {}
    summary.value = data.summary || {}
    warehouses.value = Array.isArray(data.warehouses) ? data.warehouses : []
    overviewRows.value = Array.isArray(data.rows) ? data.rows : []
  } catch (e: any) {
    ElMessage.error(e?.message || t('加载库存总览失败'))
  } finally {
    overviewLoading.value = false
  }
}

const resetOverviewFilters = () => {
  filters.keyword = ''
  filters.warehouse = ''
  filters.lowStock = false
  loadOverview()
}
const toggleLowStock = () => {
  filters.lowStock = !filters.lowStock
  loadOverview()
}
const showLowStock = () => {
  filters.lowStock = true
  loadOverview()
}

const loadTransactions = async () => {
  txLoading.value = true
  try {
    const res: any = await getInventoryTransactionPage({
      materialId: txFilters.materialId || undefined,
      transactionType: txFilters.transactionType || undefined,
      keyword: txFilters.keyword.trim() || undefined,
      current: txPagination.page,
      size: txPagination.size,
    })
    const data = res?.data || res || {}
    txRows.value = Array.isArray(data.records) ? data.records : []
    txPagination.total = Number(data.total || 0)
    const maxPage = Math.max(1, Math.ceil(txPagination.total / txPagination.size))
    if (txPagination.page > maxPage) {
      txPagination.page = maxPage
      await loadTransactions()
    }
  } catch (e: any) {
    ElMessage.error(e?.message || t('加载库存流水失败'))
  } finally {
    txLoading.value = false
  }
}
const searchTransactions = () => {
  txPagination.page = 1
  loadTransactions()
}
const handleTxSizeChange = () => {
  txPagination.page = 1
  loadTransactions()
}
const resetTxFilters = () => {
  txFilters.materialId = ''
  txFilters.transactionType = ''
  txFilters.keyword = ''
  txPagination.page = 1
  loadTransactions()
}

const loadMaterialOptions = async () => {
  try {
    const res: any = await getMaterialList({ page: 1, size: 200 })
    const data = res?.data || res || {}
    materialOptions.value = Array.isArray(data.records) ? data.records : Array.isArray(data) ? data : []
  } catch {
    materialOptions.value = []
  }
}

const refreshAll = () => {
  loadOverview()
  loadTransactions()
  loadMaterialOptions()
}

/* ===== 初始化库存 ===== */
const initVisible = ref(false)
const initMaterialLocked = ref(false)
const initSaving = ref(false)
const initFormRef = ref()
const initForm = reactive<{ materialId: string; warehouse: string; batchNo: string; quantity: number; remark: string }>({
  materialId: '',
  warehouse: '主仓库',
  batchNo: 'INIT-BATCH',
  quantity: 1,
  remark: '',
})
const initRules = computed(() => ({
  materialId: [{ required: true, message: t('请选择物料'), trigger: 'change' }],
  quantity: [{
    validator: (_rule: any, value: any, callback: any) => {
      const qty = Number(value)
      if (!Number.isFinite(qty) || qty <= 0) callback(new Error(t('库存数量必须大于0')))
      else callback()
    },
    trigger: 'change',
  }],
}))

const openInitDialog = (row?: any) => {
  if (row) {
    initMaterialLocked.value = true
    initForm.materialId = String(row.materialId)
  } else {
    initMaterialLocked.value = false
    initForm.materialId = ''
  }
  initForm.warehouse = '主仓库'
  initForm.batchNo = 'INIT-BATCH'
  initForm.quantity = 1
  initForm.remark = ''
  initVisible.value = true
}
const resetInitForm = () => {
  initFormRef.value?.clearValidate?.()
  initSaving.value = false
  initMaterialLocked.value = false
}
const submitInit = async () => {
  if (initSaving.value) return
  const valid = await initFormRef.value?.validate().catch(() => false)
  if (valid === false) return
  initSaving.value = true
  try {
    await request({
      url: '/dashboard/inventory',
      method: 'post',
      data: {
        materialId: initForm.materialId,
        warehouse: initForm.warehouse.trim() || '主仓库',
        batchNo: initForm.batchNo.trim() || 'DEFAULT',
        quantity: Number(Number(initForm.quantity || 0).toFixed(2)),
        remark: initForm.remark.trim(),
      },
    })
    ElMessage.success(t('库存记录已创建'))
    initVisible.value = false
    await loadOverview()
    await loadTransactions()
  } catch (e: any) {
    ElMessage.error(e?.message || t('创建失败'))
  } finally {
    initSaving.value = false
  }
}

/* ===== 调整库存 ===== */
const adjustVisible = ref(false)
const adjusting = ref(false)
const adjustRow = ref<any>(null)
const adjustFormRef = ref()
const adjustForm = reactive<{ mode: 'in' | 'out'; amount: number; remark: string }>({ mode: 'in', amount: 1, remark: '' })
const adjustRules = computed(() => ({
  amount: [{
    validator: (_rule: any, value: any, callback: any) => {
      const amount = Number(value)
      if (!Number.isFinite(amount) || amount <= 0) {
        callback(new Error(t('调整数量必须大于0')))
        return
      }
      if (adjustForm.mode === 'out' && amount > Number(adjustRow.value?.availableQuantity || 0)) {
        callback(new Error(t('出库数量不能超过可用库存')))
        return
      }
      callback()
    },
    trigger: 'change',
  }],
}))
const openAdjustDialog = (row: any) => {
  adjustRow.value = row
  adjustForm.mode = 'in'
  adjustForm.amount = 1
  adjustForm.remark = ''
  adjustVisible.value = true
}
const resetAdjustForm = () => {
  adjustRow.value = null
  adjustFormRef.value?.clearValidate?.()
  adjusting.value = false
}
const submitAdjust = async () => {
  if (adjusting.value || !adjustRow.value) return
  const valid = await adjustFormRef.value?.validate().catch(() => false)
  if (valid === false) return
  adjusting.value = true
  try {
    const amount = Number(adjustForm.amount || 0)
    const signedQuantity = Number((adjustForm.mode === 'out' ? -amount : amount).toFixed(2))
    await request({
      url: '/dashboard/inventory/adjust',
      method: 'post',
      data: {
        inventoryId: adjustRow.value.id,
        quantity: signedQuantity,
        remark: adjustForm.remark.trim(),
      },
    })
    ElMessage.success(t('库存已调整'))
    adjustVisible.value = false
    await loadOverview()
    await loadTransactions()
  } catch (e: any) {
    ElMessage.error(e?.message || t('调整失败'))
  } finally {
    adjusting.value = false
  }
}

onMounted(() => {
  refreshAll()
})
</script>

<style scoped>
.inventory-stats { margin-bottom: 0; }
.low-stock-banner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 11px 16px;
  border-radius: 12px;
  border: 1px solid color-mix(in srgb, var(--warning) 38%, var(--border-light));
  background: var(--warning-light);
  color: var(--warning);
  cursor: pointer;
  transition: transform 0.18s ease, box-shadow 0.18s ease;
}
.low-stock-banner:hover { transform: translateY(-1px); box-shadow: var(--shadow-sm); }
.banner-main { display: flex; align-items: center; gap: 8px; font-size: 13px; font-weight: 600; flex-wrap: wrap; }
.banner-sub { font-weight: 500; opacity: 0.85; }
.tabs-shell {
  background: var(--surface-highlight), var(--bg-card);
  border: 1px solid var(--border-light);
  border-radius: 16px;
  padding: 4px 16px 16px;
  box-shadow: var(--shadow-sm);
}
.inventory-tabs :deep(.el-tabs__header) { margin-bottom: 12px; }
.tab-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding: 4px 0 12px;
}
.toolbar-filters { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.toolbar-filters :deep(.el-button) { height: 34px; padding: 0 14px; border-radius: 9px; margin-left: 0; }
.material-cell { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
.material-name { font-size: 12.5px; color: var(--text-secondary); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.warehouse-cell { display: flex; flex-direction: column; gap: 2px; }
.warehouse-cell small { color: var(--text-muted); font-size: 11.5px; }
.muted-text { color: var(--text-muted); font-size: 12px; }
.unit-text { margin-left: 3px; font-size: 11.5px; color: var(--text-muted); }
.muted-inline { color: var(--text-muted); font-size: 12px; }
.stock-threshold { font-variant-numeric: tabular-nums; color: var(--text-secondary); font-size: 12.5px; }
.ref-text { font-size: 12px; color: var(--text-secondary); }
.adjust-summary {
  display: flex;
  flex-direction: column;
  gap: 7px;
  padding: 12px 14px;
  border-radius: 12px;
  background: var(--bg-hover);
  border: 1px solid var(--border-light);
  margin-bottom: 14px;
}
.adjust-summary-row { display: flex; justify-content: space-between; gap: 12px; font-size: 12.5px; color: var(--text-muted); }
.adjust-summary-row b { color: var(--text-primary); font-weight: 600; text-align: right; }
@media (max-width: 760px) {
  .tab-toolbar { align-items: flex-start; }
  .toolbar-filters { width: 100%; }
}
</style>
