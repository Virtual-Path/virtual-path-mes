import request from './index'
import type { FlexibleList } from './dashboard'

export function getWorkOrderPage(params: any) {
  return request({ url: '/workorder/page', method: 'get', params })
}

export function getWorkOrderDetail(id: string | number) {
  return request({ url: `/workorder/${id}`, method: 'get' })
}

export function createWorkOrder(data: any) {
  return request({ url: '/workorder', method: 'post', data })
}

export function updateWorkOrder(id: string | number, data: any) {
  return request({ url: `/workorder/${id}`, method: 'put', data })
}

export function issueWorkOrder(id: number) {
  return request({ url: `/workorder/${id}/issue`, method: 'post' })
}

export function startWorkOrder(id: number) {
  return request({ url: `/workorder/${id}/start`, method: 'post' })
}

export function completeWorkOrder(id: number) {
  return request({ url: `/workorder/${id}/complete`, method: 'post' })
}

export function closeWorkOrder(id: number) {
  return request({ url: `/workorder/${id}/close`, method: 'post' })
}

export function submitReport(data: any) {
  return request({ url: '/workorder/report', method: 'post', data })
}

export function getPendingReports() {
  return request({ url: '/workorder/report/pending', method: 'get' })
}

export function approveReport(id: string | number) {
  return request({ url: `/workorder/report/${id}/approve`, method: 'post' })
}

export function rejectReport(id: string | number, data: { remark?: string }) {
  return request({ url: `/workorder/report/${id}/reject`, method: 'post', data })
}

export function getWorkOrderReports(id: string | number) {
  return request({ url: `/workorder/${id}/reports`, method: 'get' })
}

export function deleteWorkOrder(id: string | number) {
  return request({ url: `/workorder/${id}`, method: 'delete' })
}

export function batchWorkOrders(data: { ids: Array<string | number>; action: string }) {
  return request({ url: '/workorder/batch', method: 'post', data })
}

// ==================== 工单物料 / 领料 / 退料 ====================
export function getWorkOrderMaterials(id: string | number) {
  return request({ url: `/workorder/${id}/materials`, method: 'get' })
}

export function issueWorkOrderMaterial(id: string | number, data: any) {
  return request({ url: `/workorder/${id}/materials/issue`, method: 'post', data })
}

export function returnWorkOrderMaterial(id: string | number, data: any) {
  return request({ url: `/workorder/${id}/materials/return`, method: 'post', data })
}

// ==================== 班次与工作日历 ====================
export function getShiftList() {
  return request({ url: '/workorder/shift/list', method: 'get' })
}

export function createShift(data: any) {
  return request({ url: '/workorder/shift', method: 'post', data })
}

export function updateShift(id: string | number, data: any) {
  return request({ url: `/workorder/shift/${id}`, method: 'put', data })
}

export function deleteShift(id: string | number) {
  return request({ url: `/workorder/shift/${id}`, method: 'delete' })
}

export function getWorkCalendarList(params?: { startDate?: string; endDate?: string }) {
  return request({ url: '/workorder/calendar/list', method: 'get', params })
}

export function createWorkCalendarDay(data: any) {
  return request({ url: '/workorder/calendar', method: 'post', data })
}

export function updateWorkCalendarDay(id: string | number, data: any) {
  return request({ url: `/workorder/calendar/${id}`, method: 'put', data })
}

export function deleteWorkCalendarDay(id: string | number) {
  return request({ url: `/workorder/calendar/${id}`, method: 'delete' })
}

export function getMaterialList(params?: any) {
  return request({ url: '/dashboard/material/list', method: 'get', params })
}

export function getTemplatePage(params: any) {
  return request({ url: '/process/template/page', method: 'get', params })
}

export function getTemplateDetailInfo(id: number) {
  return request({ url: `/process/template/${id}/detail`, method: 'get' })
}

export function copyTemplate(id: number) {
  return request({ url: `/process/template/${id}/copy`, method: 'post' })
}

export function getTemplateParameters(id: number) {
  return request({ url: `/process/template/${id}/parameters`, method: 'get' })
}

export function addTemplateParameter(id: number, data: any) {
  return request({ url: `/process/template/${id}/parameters`, method: 'post', data })
}

export function updateTemplateParameter(paramId: number, data: any) {
  return request({ url: `/process/template/parameters/${paramId}`, method: 'put', data })
}

export function deleteTemplateParameter(paramId: number) {
  return request({ url: `/process/template/parameters/${paramId}`, method: 'delete' })
}

export function addTemplateStep(id: number, data: any) {
  return request({ url: `/process/template/${id}/steps`, method: 'post', data })
}

export function updateTemplateStep(stepId: number, data: any) {
  return request({ url: `/process/template/steps/${stepId}`, method: 'put', data })
}

export function deleteTemplateStep(stepId: number) {
  return request({ url: `/process/template/steps/${stepId}`, method: 'delete' })
}

export function createTemplate(data: any) {
  return request({ url: '/process/template', method: 'post', data })
}

export function updateTemplate(id: number, data: any) {
  return request({ url: `/process/template/${id}`, method: 'put', data })
}

export function publishTemplate(id: number) {
  return request({ url: `/process/template/${id}/publish`, method: 'post' })
}

export function checkParameters(data: any): Promise<ApiEnvelope> {
  return request<unknown, ApiEnvelope>({ url: '/process/template/parameter/check', method: 'post', data })
}

export function deleteTemplate(id: number) {
  return request({ url: `/process/template/${id}`, method: 'delete' })
}

export function getQualityPage(params: any) {
  return request({ url: '/quality/record/page', method: 'get', params })
}

export function createQualityRecord(data: any) {
  return request({ url: '/quality/record', method: 'post', data })
}

export function getQualityWorkOrderOptions() {
  return request({ url: '/quality/workorder-options', method: 'get' })
}

export function passQuality(id: number) {
  return request({ url: `/quality/record/${id}/pass`, method: 'post' })
}

export function failQuality(id: number, reason: string) {
  return request({ url: `/quality/record/${id}/fail`, method: 'post', params: { reason } })
}

export function deleteQualityRecord(id: string | number) {
  return request({ url: `/quality/record/${id}`, method: 'delete' })
}

export function forwardTrace(sn: string) {
  return request({ url: '/quality/trace/forward', method: 'get', params: { sn } })
}

export function reverseTrace(workOrderId: string | number) {
  return request({ url: '/quality/trace/reverse', method: 'get', params: { workOrderId } })
}

const AI_BASE_URL = import.meta.env.VITE_AI_SERVICE_URL || '/ai'

/** AI 服务统一响应结构 */
export interface AiServiceResponse {
  success: boolean
  content: string | null
  [key: string]: unknown
}

/** 通用后端信封（部分接口返回 { code, message, data }） */
export interface ApiEnvelope<T = unknown> {
  code?: number | string
  message?: string
  msg?: string
  data?: T
  [key: string]: unknown
}

export function predictDeviceFault(data: any) {
  return request({ url: `${AI_BASE_URL}/api/v1/predict/device/fault`, method: 'post', data })
}

export function predictCapacity(data: any) {
  return request({ url: `${AI_BASE_URL}/api/v1/analysis/capacity/predict`, method: 'post', data })
}

export function analyzeSPC(data: any) {
  return request({ url: `${AI_BASE_URL}/api/v1/analysis/spc/analyze`, method: 'post', data })
}

export function llmChat(data: any): Promise<AiServiceResponse> {
  return request<unknown, AiServiceResponse>({
    url: `${AI_BASE_URL}/api/v1/llm/chat`,
    method: 'post',
    data,
  })
}

export function optimizeEnergy(data: any) {
  return request({ url: `${AI_BASE_URL}/api/v1/analysis/energy/optimize`, method: 'post', data })
}

export function getAlarmDevices(): Promise<FlexibleList<unknown>> {
  return request<unknown, FlexibleList<unknown>>({ url: '/dashboard/alarms', method: 'get' })
}

export function startDevice(deviceId: number) {
  return request({ url: `/dashboard/device/${deviceId}/start`, method: 'post' })
}

export function stopDevice(deviceId: number) {
  return request({ url: `/dashboard/device/${deviceId}/stop`, method: 'post' })
}

export function getProductionReport(params: any) {
  return request({ url: `/dashboard/report/production`, method: 'get', params })
}

// ==================== Predictive maintenance & AI operations ====================
export function getMaintenanceProposals(status?: string) {
  return request({ url: '/workorder/maintenance-proposal/list', method: 'get', params: { status: status || undefined } })
}
export function createMaintenanceProposal(data: any) {
  return request({ url: '/workorder/maintenance-proposal', method: 'post', data })
}
export function approveMaintenanceProposal(id: string | number, remark?: string) {
  return request({ url: `/workorder/maintenance-proposal/${id}/approve`, method: 'post', data: { remark: remark || '' } })
}
export function rejectMaintenanceProposal(id: string | number, remark?: string) {
  return request({ url: `/workorder/maintenance-proposal/${id}/reject`, method: 'post', data: { remark: remark || '' } })
}
export function detectAnomaly(data: any) {
  return request({ url: `${AI_BASE_URL}/api/v1/predictive/anomaly`, method: 'post', data })
}
export function estimateRul(data: any) {
  return request({ url: `${AI_BASE_URL}/api/v1/predictive/rul`, method: 'post', data })
}
export function getAiMetrics() {
  return request({ url: `${AI_BASE_URL}/api/v1/metrics`, method: 'get' })
}
export function getLlmInfo() {
  return request({ url: `${AI_BASE_URL}/api/v1/llm/info`, method: 'get' })
}
export function getKbDocuments() {
  return request({ url: `${AI_BASE_URL}/api/v1/agent/kb/documents`, method: 'get' })
}
export function ingestKbDocument(data: { title: string; category: string; content: string }) {
  return request({ url: `${AI_BASE_URL}/api/v1/agent/kb/documents`, method: 'post', data })
}
export function deleteKbDocument(id: string) {
  return request({ url: `${AI_BASE_URL}/api/v1/agent/kb/documents/${encodeURIComponent(id)}`, method: 'delete' })
}

export function getAllAlarms() {
  return request({ url: '/alarm', method: 'get' })
}

export function acknowledgeAlarm(alarmId: number, userId: string) {
  return request({ url: `/alarm/${alarmId}/ack`, method: 'post', params: { userId } })
}

export function resolveAlarm(alarmId: number, userId: string, remarks: string) {
  return request({ url: `/alarm/${alarmId}/resolve`, method: 'post', params: { userId, remarks } })
}

export function deleteAlarm(alarmId: number) {
  return request({ url: `/alarm/${alarmId}`, method: 'delete' })
}

export function getBomList(params?: any) {
  return request({ url: '/dashboard/bom/list', method: 'get', params })
}

export function createBom(data: any) {
  return request({ url: '/dashboard/bom', method: 'post', data })
}

export function updateBom(data: any) {
  return request({ url: '/dashboard/bom', method: 'put', data })
}

export function deleteBom(id: number) {
  return request({ url: `/dashboard/bom/${id}`, method: 'delete' })
}

export function validateBom(id: number) {
  return request({ url: `/dashboard/bom/${id}/validate`, method: 'post' })
}

export function compareBoms(leftId: string | number, rightId: string | number) {
  return request({ url: '/dashboard/bom/compare', method: 'get', params: { leftId, rightId } })
}

export function getBomItems(bomId: number) {
  return request({ url: `/dashboard/bom/${bomId}/item/list`, method: 'get' })
}

export function createBomItem(bomId: number, data: any) {
  return request({ url: `/dashboard/bom/${bomId}/item`, method: 'post', data })
}

export function updateBomItem(bomId: number, data: any) {
  return request({ url: `/dashboard/bom/${bomId}/item`, method: 'put', data })
}

export function deleteBomItem(bomId: number, id: number) {
  return request({ url: `/dashboard/bom/${bomId}/item/${id}`, method: 'delete' })
}

// ==================== 排产看板 (Planning Board) ====================
export function getPlanningBoard(windowStart?: string, windowEnd?: string) {
  return request({ url: '/workorder/planning/board', method: 'get', params: { windowStart, windowEnd } })
}

export function movePlanningTask(data: {
  scheduleId?: string
  workOrderId: string | number
  targetWorkstationId: string | number
  newStart?: string
  newEnd?: string
  durationMin?: number
  force?: boolean
}) {
  return request({ url: '/workorder/planning/move', method: 'post', data })
}

export function unassignPlanningOrder(workOrderId: string | number) {
  return request({ url: '/workorder/planning/unassign', method: 'post', params: { workOrderId } })
}

export function autoPlanOrders(data: { windowStart?: string; windowEnd?: string; onlyPending?: boolean }) {
  return request({ url: '/workorder/planning/auto-plan', method: 'post', data })
}

export function undoPlanning() {
  return request({ url: '/workorder/planning/undo', method: 'post' })
}

export function freezePlanning(data: { workstationId?: string | number; workOrderId?: string | number; scheduleIds?: (string | number)[]; scope?: string }) {
  return request({ url: '/workorder/planning/freeze', method: 'post', data })
}

export function unfreezePlanning(data: { workstationId?: string | number; workOrderId?: string | number; scheduleIds?: (string | number)[]; scope?: string }) {
  return request({ url: '/workorder/planning/unfreeze', method: 'post', data })
}

export function releasePlanning(workOrderId: string | number) {
  return request({ url: '/workorder/planning/release', method: 'post', params: { workOrderId } })
}

export function clearPlanningLogs() {
  return request({ url: '/workorder/planning/logs', method: 'delete' })
}
