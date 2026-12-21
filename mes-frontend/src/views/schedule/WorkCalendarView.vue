<template>
  <div class="page-view basic-list-page calendar-page">
    <PageHeader :title="$t('班次与工作日历')" :description="$t('排产班次维护 · 工作日历与节假日设置')" :icon="Calendar">
      <template #actions>
        <el-button v-if="canManage" type="primary" class="create-btn" @click="openShiftDialog()">
          <el-icon><Plus /></el-icon>{{ $t('新增班次') }}
        </el-button>
        <el-button v-if="canManage" class="create-btn" plain @click="openCalendarDialog()">
          <el-icon><Plus /></el-icon>{{ $t('新增日历') }}
        </el-button>
      </template>
    </PageHeader>

    <div class="stats-grid calendar-stats">
      <StatCard :icon="Clock" :value="shifts.length" :label="$t('班次总数')" tone="primary" />
      <StatCard :icon="CircleCheck" :value="workShiftCount" :label="$t('可用排产班次')" tone="success" />
      <StatCard :icon="Calendar" :value="workdayCount" :label="$t('本月工作日')" tone="info" />
      <StatCard :icon="MoonNight" :value="restdayCount" :label="$t('本月休息日')" tone="warning" />
    </div>

    <div class="tabs-shell">
      <el-tabs v-model="activeTab" class="calendar-tabs">
        <el-tab-pane :label="$t('班次管理')" name="shift">
          <div class="tab-toolbar">
            <span class="tab-hint">{{ $t('班次时间支持跨午夜，例如 20:00 至次日 06:00；至少保留一个可用排产班次') }}</span>
            <el-button :loading="shiftLoading" @click="loadShifts">
              <el-icon><Refresh /></el-icon>{{ $t('刷新') }}
            </el-button>
          </div>
          <DataTableCard variant="panel" :loading="shiftLoading" :empty="!shifts.length" :skeleton-rows="4">
            <el-table v-loading="shiftLoading" :data="shifts" stripe style="width:100%" :empty-text="$t('暂无班次数据')">
              <el-table-column type="index" label="#" width="56" align="center" />
              <el-table-column prop="shiftCode" :label="$t('班次编码')" min-width="130">
                <template #default="{ row }"><span class="cell-code">{{ row.shiftCode }}</span></template>
              </el-table-column>
              <el-table-column prop="shiftName" :label="$t('班次名称')" min-width="160" show-overflow-tooltip />
              <el-table-column :label="$t('工作时间')" min-width="200">
                <template #default="{ row }">
                  <span class="time-range">
                    <el-icon><Timer /></el-icon>
                    {{ formatTime(row.startTime) }} – {{ formatTime(row.endTime) }}
                    <el-tag v-if="isOvernight(row)" size="small" effect="plain" type="warning">{{ $t('跨日') }}</el-tag>
                  </span>
                </template>
              </el-table-column>
              <el-table-column :label="$t('排产可用')" width="120" align="center">
                <template #default="{ row }">
                  <el-tag :type="row.isWork === 1 ? 'success' : 'info'" size="small" effect="plain">
                    {{ row.isWork === 1 ? $t('可用') : $t('停用') }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column :label="$t('更新时间')" width="170" align="center">
                <template #default="{ row }">{{ formatDateTime(row.updateTime) }}</template>
              </el-table-column>
              <el-table-column v-if="canManage" :label="$t('操作')" width="170" align="center" fixed="right">
                <template #default="{ row }">
                  <div class="action-group">
                    <el-button text type="primary" size="small" @click="openShiftDialog(row)">
                      <el-icon><Edit /></el-icon>{{ $t('编辑') }}
                    </el-button>
                    <el-button text type="danger" size="small" @click="handleDeleteShift(row)">
                      <el-icon><Delete /></el-icon>{{ $t('删除') }}
                    </el-button>
                  </div>
                </template>
              </el-table-column>
            </el-table>
          </DataTableCard>
        </el-tab-pane>

        <el-tab-pane :label="$t('工作日历')" name="calendar">
          <div class="tab-toolbar">
            <div class="toolbar-group">
              <el-date-picker
                v-model="calendarMonth"
                type="month"
                value-format="YYYY-MM"
                :placeholder="$t('选择月份')"
                style="width: 160px"
                @change="loadCalendar"
              />
              <span class="tab-hint">{{ $t('未维护的日期默认视为工作日；休息日不参与排产计算') }}</span>
            </div>
            <ResultCount :count="calendarRows.length" label-key="共 {n} 条日历记录" />
          </div>
          <DataTableCard variant="panel" :loading="calendarLoading" :empty="!calendarRows.length" :skeleton-rows="5">
            <el-table v-loading="calendarLoading" :data="calendarRows" stripe style="width:100%" :empty-text="$t('当前月份暂无日历记录')">
              <el-table-column prop="workDate" :label="$t('日期')" min-width="140">
                <template #default="{ row }"><span class="cell-code">{{ row.workDate }}</span></template>
              </el-table-column>
              <el-table-column :label="$t('星期')" width="110" align="center">
                <template #default="{ row }">{{ weekdayLabel(row.workDate) }}</template>
              </el-table-column>
              <el-table-column :label="$t('日期类型')" width="120" align="center">
                <template #default="{ row }">
                  <el-tag :type="row.isWorkday === 1 ? 'success' : 'info'" size="small" effect="plain">
                    {{ row.isWorkday === 1 ? $t('工作日') : $t('休息日') }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column prop="remark" :label="$t('备注')" min-width="220" show-overflow-tooltip>
                <template #default="{ row }">{{ row.remark || '-' }}</template>
              </el-table-column>
              <el-table-column :label="$t('创建时间')" width="170" align="center">
                <template #default="{ row }">{{ formatDateTime(row.createTime) }}</template>
              </el-table-column>
              <el-table-column v-if="canManage" :label="$t('操作')" width="170" align="center" fixed="right">
                <template #default="{ row }">
                  <div class="action-group">
                    <el-button text type="primary" size="small" @click="openCalendarDialog(row)">
                      <el-icon><Edit /></el-icon>{{ $t('编辑') }}
                    </el-button>
                    <el-button text type="danger" size="small" @click="handleDeleteCalendar(row)">
                      <el-icon><Delete /></el-icon>{{ $t('删除') }}
                    </el-button>
                  </div>
                </template>
              </el-table-column>
            </el-table>
          </DataTableCard>
        </el-tab-pane>
      </el-tabs>
    </div>

    <el-dialog
      v-model="shiftVisible"
      :title="shiftForm.id ? $t('编辑班次') : $t('新增班次')"
      width="560px"
      append-to-body
      class="theme-dialog entity-dialog entity-dialog--compact"
      :close-on-click-modal="false"
      @closed="resetShiftForm"
    >
      <el-form ref="shiftFormRef" :model="shiftForm" :rules="shiftRules" label-position="top" class="entity-form" @submit.prevent>
        <EntitySummaryBar :icon="Clock" :title="shiftForm.id ? $t('编辑班次') : $t('新增班次')" :description="$t('维护班次时间窗口，供生产调度看板自动排程与工作日历计算使用')" />
        <EntityFormSection :icon="Calendar" :title="$t('班次信息')" :description="$t('班次编码全局唯一，结束时间早于开始时间表示跨午夜班次')">
          <div class="entity-grid">
            <el-form-item :label="$t('班次编码')" prop="shiftCode">
              <el-input v-model="shiftForm.shiftCode" maxlength="20" clearable :placeholder="$t('如 DAY / NIGHT')" />
            </el-form-item>
            <el-form-item :label="$t('班次名称')" prop="shiftName">
              <el-input v-model="shiftForm.shiftName" maxlength="50" clearable :placeholder="$t('如 白班')" />
            </el-form-item>
            <el-form-item :label="$t('开始时间')" prop="startTime">
              <el-time-picker v-model="shiftForm.startTime" value-format="HH:mm:ss" format="HH:mm" :placeholder="$t('选择开始时间')" style="width: 100%" />
            </el-form-item>
            <el-form-item :label="$t('结束时间')" prop="endTime">
              <el-time-picker v-model="shiftForm.endTime" value-format="HH:mm:ss" format="HH:mm" :placeholder="$t('选择结束时间')" style="width: 100%" />
            </el-form-item>
            <el-form-item class="span-2" :label="$t('排产可用')" prop="isWork">
              <div class="switch-row">
                <el-switch v-model="shiftForm.isWork" :active-value="1" :inactive-value="0" />
                <span class="switch-hint">{{ shiftForm.isWork === 1 ? $t('参与自动排程的工作时间计算') : $t('仅保留班次定义，不参与排产计算') }}</span>
              </div>
            </el-form-item>
          </div>
          <div v-if="overnightPreview" class="cross-midnight-hint">
            <el-icon><MoonNight /></el-icon>{{ $t('该班次将跨越午夜，自动排程会拆分为当晚与次日凌晨两段工作时间') }}
          </div>
        </EntityFormSection>
      </el-form>
      <template #footer>
        <EntityDialogFooter :tip="$t('保存前请确认班次编码与时间窗口')" :loading="shiftSaving" @cancel="shiftVisible = false" @confirm="submitShift" />
      </template>
    </el-dialog>

    <el-dialog
      v-model="calendarVisible"
      :title="calendarForm.id ? $t('编辑工作日历') : $t('新增工作日历')"
      width="560px"
      append-to-body
      class="theme-dialog entity-dialog entity-dialog--compact"
      :close-on-click-modal="false"
      @closed="resetCalendarForm"
    >
      <el-form ref="calendarFormRef" :model="calendarForm" :rules="calendarRules" label-position="top" class="entity-form" @submit.prevent>
        <EntitySummaryBar :icon="Calendar" :title="calendarForm.id ? $t('编辑工作日历') : $t('新增工作日历')" :description="$t('将节假日、停机日等特殊日期标记为休息日，排程会自动跳过')" />
        <EntityFormSection :icon="Timer" :title="$t('日期设置')" :description="$t('每个日期只能维护一条工作日历记录')">
          <div class="entity-grid">
            <el-form-item :label="$t('日期')" prop="workDate">
              <el-date-picker v-model="calendarForm.workDate" type="date" value-format="YYYY-MM-DD" :placeholder="$t('选择日期')" style="width: 100%" />
            </el-form-item>
            <el-form-item :label="$t('日期类型')" prop="isWorkday">
              <el-radio-group v-model="calendarForm.isWorkday" class="status-choice">
                <el-radio-button :value="1"><el-icon><CircleCheck /></el-icon> {{ $t('工作日') }}</el-radio-button>
                <el-radio-button :value="0"><el-icon><MoonNight /></el-icon> {{ $t('休息日') }}</el-radio-button>
              </el-radio-group>
            </el-form-item>
            <el-form-item class="span-2" :label="$t('备注')" prop="remark">
              <el-input v-model="calendarForm.remark" type="textarea" :rows="3" maxlength="200" show-word-limit :placeholder="$t('可选，例如：国庆节、设备年度检修')" />
            </el-form-item>
          </div>
        </EntityFormSection>
      </el-form>
      <template #footer>
        <EntityDialogFooter :tip="$t('保存后将用于排产看板的可用工时计算')" :loading="calendarSaving" @cancel="calendarVisible = false" @confirm="submitCalendar" />
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Calendar, Plus, Edit, Delete, Refresh, Timer, CircleCheck, MoonNight, Clock } from '@element-plus/icons-vue'
import {
  getShiftList, createShift, updateShift, deleteShift,
  getWorkCalendarList, createWorkCalendarDay, updateWorkCalendarDay, deleteWorkCalendarDay,
} from '@/api/services'
import { useUserStore } from '@/stores/user'
import PageHeader from '@/components/common/PageHeader.vue'
import StatCard from '@/components/common/StatCard.vue'
import DataTableCard from '@/components/common/DataTableCard.vue'
import ResultCount from '@/components/common/ResultCount.vue'
import EntitySummaryBar from '@/components/common/EntitySummaryBar.vue'
import EntityFormSection from '@/components/common/EntityFormSection.vue'
import EntityDialogFooter from '@/components/common/EntityDialogFooter.vue'

const { t, locale } = useI18n()
const userStore = useUserStore()
const canManage = computed(() => ['ADMIN', 'MANAGER'].includes(String(userStore.userInfo?.role || '')))
const activeTab = ref<'shift' | 'calendar'>('shift')

const listFrom = (res: any): any[] => {
  const payload = res?.data ?? res
  if (Array.isArray(payload)) return payload
  if (Array.isArray(payload?.records)) return payload.records
  return []
}

const formatDateTime = (value: any) => (value ? String(value).replace('T', ' ').substring(0, 16) : '-')
const formatTime = (value: any) => {
  if (!value) return '--:--'
  const str = String(value).replace('T', ' ')
  return str.length >= 5 ? str.substring(0, 5) : str
}
const isOvernight = (row: any) => {
  if (!row?.startTime || !row?.endTime) return false
  return String(row.endTime) <= String(row.startTime)
}
const weekdayLabel = (dateStr: string) => {
  if (!dateStr) return '-'
  const [y, m, d] = dateStr.split('-').map(Number)
  if (!y || !m || !d) return '-'
  return new Intl.DateTimeFormat(locale.value === 'en-US' ? 'en-US' : 'zh-CN', { weekday: 'short' }).format(new Date(y, m - 1, d))
}

/* ===== 班次 ===== */
const shifts = ref<any[]>([])
const shiftLoading = ref(false)
const shiftVisible = ref(false)
const shiftSaving = ref(false)
const shiftFormRef = ref()
const shiftForm = reactive<{
  id: string | null
  shiftCode: string
  shiftName: string
  startTime: string
  endTime: string
  isWork: number
}>({ id: null, shiftCode: '', shiftName: '', startTime: '08:00:00', endTime: '18:00:00', isWork: 1 })

const workShiftCount = computed(() => shifts.value.filter(s => Number(s.isWork) === 1).length)
const overnightPreview = computed(() => {
  if (!shiftForm.startTime || !shiftForm.endTime) return false
  return shiftForm.endTime <= shiftForm.startTime
})

const shiftRules = computed(() => ({
  shiftCode: [
    { required: true, message: t('请输入班次编码'), trigger: 'blur' },
    { pattern: /^[A-Za-z0-9_-]+$/, message: t('班次编码仅允许字母、数字、下划线与连字符'), trigger: 'blur' },
  ],
  shiftName: [{ required: true, message: t('请输入班次名称'), trigger: 'blur' }],
  startTime: [{ required: true, message: t('请选择开始时间'), trigger: 'change' }],
  endTime: [
    { required: true, message: t('请选择结束时间'), trigger: 'change' },
    {
      validator: (_rule: any, value: any, callback: any) => {
        if (value && shiftForm.startTime && value === shiftForm.startTime) callback(new Error(t('开始时间与结束时间不能相同')))
        else callback()
      },
      trigger: 'change',
    },
  ],
}))

const loadShifts = async () => {
  shiftLoading.value = true
  try {
    const res = await getShiftList()
    shifts.value = listFrom(res)
  } catch (e: any) {
    ElMessage.error(e?.message || t('加载班次失败'))
  } finally {
    shiftLoading.value = false
  }
}

const openShiftDialog = (row?: any) => {
  if (row) {
    Object.assign(shiftForm, {
      id: row.id,
      shiftCode: row.shiftCode || '',
      shiftName: row.shiftName || '',
      startTime: row.startTime || '08:00:00',
      endTime: row.endTime || '18:00:00',
      isWork: Number(row.isWork ?? 1),
    })
  } else {
    Object.assign(shiftForm, { id: null, shiftCode: '', shiftName: '', startTime: '08:00:00', endTime: '18:00:00', isWork: 1 })
  }
  shiftVisible.value = true
}

const resetShiftForm = () => {
  shiftFormRef.value?.clearValidate?.()
  shiftSaving.value = false
}

const submitShift = async () => {
  if (shiftSaving.value) return
  const valid = await shiftFormRef.value?.validate().catch(() => false)
  if (valid === false) return
  shiftSaving.value = true
  try {
    const payload = {
      shiftCode: shiftForm.shiftCode.trim().toUpperCase(),
      shiftName: shiftForm.shiftName.trim(),
      startTime: shiftForm.startTime,
      endTime: shiftForm.endTime,
      isWork: Number(shiftForm.isWork),
    }
    if (shiftForm.id) {
      await updateShift(shiftForm.id, payload)
      ElMessage.success(t('更新成功'))
    } else {
      await createShift(payload)
      ElMessage.success(t('创建成功'))
    }
    shiftVisible.value = false
    await loadShifts()
  } catch (e: any) {
    ElMessage.error(e?.message || t('保存失败'))
  } finally {
    shiftSaving.value = false
  }
}

const handleDeleteShift = (row: any) => {
  ElMessageBox.confirm(
    t('确定删除班次“{name}”吗？', { name: row.shiftName || row.shiftCode }),
    t('确认删除'),
    { type: 'warning', confirmButtonText: t('删除'), cancelButtonText: t('取消') },
  ).then(async () => {
    try {
      await deleteShift(row.id)
      ElMessage.success(t('已删除'))
      await loadShifts()
    } catch (e: any) {
      ElMessage.error(e?.message || t('删除失败'))
    }
  }).catch(() => {})
}

/* ===== 工作日历 ===== */
const calendarMonth = ref('')
const calendarRows = ref<any[]>([])
const calendarLoading = ref(false)
const calendarVisible = ref(false)
const calendarSaving = ref(false)
const calendarFormRef = ref()
const calendarForm = reactive<{
  id: string | null
  workDate: string
  isWorkday: number
  remark: string
}>({ id: null, workDate: '', isWorkday: 1, remark: '' })

const workdayCount = computed(() => calendarRows.value.filter(r => Number(r.isWorkday) === 1).length)
const restdayCount = computed(() => calendarRows.value.filter(r => Number(r.isWorkday) === 0).length)

const calendarRules = computed(() => ({
  workDate: [{ required: true, message: t('请选择日期'), trigger: 'change' }],
  isWorkday: [{ required: true, message: t('请选择日期类型'), trigger: 'change' }],
}))

const monthRange = (month: string) => {
  const [y, m] = String(month || '').split('-').map(Number)
  if (!y || !m) return null
  const start = `${y}-${String(m).padStart(2, '0')}-01`
  const lastDay = new Date(y, m, 0).getDate()
  const end = `${y}-${String(m).padStart(2, '0')}-${String(lastDay).padStart(2, '0')}`
  return { startDate: start, endDate: end }
}

const loadCalendar = async () => {
  const range = monthRange(calendarMonth.value)
  if (!range) return
  calendarLoading.value = true
  try {
    const res = await getWorkCalendarList(range)
    calendarRows.value = listFrom(res)
  } catch (e: any) {
    calendarRows.value = []
    ElMessage.error(e?.message || t('加载工作日历失败'))
  } finally {
    calendarLoading.value = false
  }
}

const openCalendarDialog = (row?: any) => {
  if (row) {
    Object.assign(calendarForm, {
      id: row.id,
      workDate: row.workDate || '',
      isWorkday: Number(row.isWorkday ?? 1),
      remark: row.remark || '',
    })
  } else {
    const now = new Date()
    const today = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(now.getDate()).padStart(2, '0')}`
    Object.assign(calendarForm, { id: null, workDate: today, isWorkday: 0, remark: '' })
  }
  calendarVisible.value = true
}

const resetCalendarForm = () => {
  calendarFormRef.value?.clearValidate?.()
  calendarSaving.value = false
}

const submitCalendar = async () => {
  if (calendarSaving.value) return
  const valid = await calendarFormRef.value?.validate().catch(() => false)
  if (valid === false) return
  calendarSaving.value = true
  try {
    const payload = {
      workDate: calendarForm.workDate,
      isWorkday: Number(calendarForm.isWorkday),
      remark: calendarForm.remark.trim(),
    }
    if (calendarForm.id) {
      await updateWorkCalendarDay(calendarForm.id, payload)
      ElMessage.success(t('更新成功'))
    } else {
      await createWorkCalendarDay(payload)
      ElMessage.success(t('创建成功'))
    }
    calendarVisible.value = false
    // 若新增/修改的日期不在当前月份，切换到对应月份便于查看
    if (payload.workDate && payload.workDate.slice(0, 7) !== calendarMonth.value) {
      calendarMonth.value = payload.workDate.slice(0, 7)
    }
    await loadCalendar()
  } catch (e: any) {
    ElMessage.error(e?.message || t('保存失败'))
  } finally {
    calendarSaving.value = false
  }
}

const handleDeleteCalendar = (row: any) => {
  ElMessageBox.confirm(
    t('确定删除 {date} 的工作日历记录吗？', { date: row.workDate }),
    t('确认删除'),
    { type: 'warning', confirmButtonText: t('删除'), cancelButtonText: t('取消') },
  ).then(async () => {
    try {
      await deleteWorkCalendarDay(row.id)
      ElMessage.success(t('已删除'))
      await loadCalendar()
    } catch (e: any) {
      ElMessage.error(e?.message || t('删除失败'))
    }
  }).catch(() => {})
}

onMounted(() => {
  const now = new Date()
  calendarMonth.value = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`
  loadShifts()
  loadCalendar()
})
</script>

<style scoped>
.calendar-stats {
  margin-bottom: 0;
}
.tabs-shell {
  background: var(--surface-highlight), var(--bg-card);
  border: 1px solid var(--border-light);
  border-radius: 16px;
  padding: 4px 16px 16px;
  box-shadow: var(--shadow-sm);
}
.calendar-tabs :deep(.el-tabs__header) {
  margin-bottom: 12px;
}
.tab-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding: 4px 0 12px;
}
.toolbar-group {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.tab-hint {
  font-size: 12px;
  color: var(--text-muted);
}
.time-range {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-variant-numeric: tabular-nums;
}
.switch-row {
  display: flex;
  align-items: center;
  gap: 10px;
}
.switch-hint {
  font-size: 12px;
  color: var(--text-muted);
}
.cross-midnight-hint {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 4px;
  padding: 8px 12px;
  border-radius: 10px;
  background: var(--warning-light);
  color: var(--warning);
  font-size: 12px;
}
@media (max-width: 760px) {
  .tab-toolbar {
    align-items: flex-start;
  }
}
</style>
