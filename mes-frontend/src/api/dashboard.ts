import request from './index'

/**
 * 后端在不同接口下会返回裸数组、`{ value: [...] }` 或 `{ data: [...] }`
 * 三种形状，调用方需要自行兼容，这里用一个联合类型精确描述这三种可能。
 */
export type FlexibleList<T> = T[] | FlexibleListObject<T>

export interface FlexibleListObject<T> {
  value?: T[]
  data?: T[] | { value?: T[] }
  [key: string]: unknown
}

export function getDeviceStatus(): Promise<FlexibleList<unknown>> {
  return request<unknown, FlexibleList<unknown>>({ url: '/dashboard/devices', method: 'get' })
}

/**
 * 把后端多种可能的列表响应统一成 `T[]`。
 * 支持：裸数组、`{ value: [...] }`、`{ data: [...] }`、`{ data: { value: [...] } }`。
 */
export function toList<T>(payload: FlexibleList<T> | null | undefined): T[] {
  if (!payload) return []
  if (Array.isArray(payload)) return payload as T[]
  if (Array.isArray(payload.value)) return payload.value
  const { data } = payload
  if (Array.isArray(data)) return data
  if (data && Array.isArray(data.value)) return data.value
  return []
}

export function getDeviceHistory(deviceCode: string, hours = 24, interval = 60) {
  return request({ url: `/dashboard/device/${deviceCode}/history`, method: 'get', params: { hours, interval } })
}

export function getProductionLineList() {
  return request({ url: '/dashboard/production-line/list', method: 'get' })
}

export function createProductionLine(data: any) {
  return request({ url: '/dashboard/production-line', method: 'post', data })
}

export function updateProductionLine(data: any) {
  return request({ url: '/dashboard/production-line', method: 'put', data })
}

export function deleteProductionLine(id: number | string) {
  return request({ url: `/dashboard/production-line/${id}`, method: 'delete' })
}

export function getWorkstationList() {
  return request({ url: '/dashboard/workstation/list', method: 'get' })
}

export function createWorkstation(data: any) {
  return request({ url: '/dashboard/workstation', method: 'post', data })
}

export function updateWorkstation(data: any) {
  return request({ url: '/dashboard/workstation', method: 'put', data })
}

export function deleteWorkstation(id: number | string) {
  return request({ url: `/dashboard/workstation/${id}`, method: 'delete' })
}

// ==================== Device master data ====================
export function createDevice(data: any) {
  return request({ url: '/dashboard/device', method: 'post', data })
}

export function updateDevice(data: any) {
  return request({ url: '/dashboard/device', method: 'put', data })
}

export function deleteDevice(deviceCode: string) {
  return request({ url: `/dashboard/device/${encodeURIComponent(deviceCode)}`, method: 'delete' })
}

// ==================== Inventory center ====================
export function getInventoryOverview(params?: {
  keyword?: string
  warehouse?: string
  lowStock?: boolean
}) {
  return request({ url: '/dashboard/inventory/overview', method: 'get', params })
}

export function getInventoryTransactionPage(params?: any) {
  return request({ url: '/dashboard/inventory/transaction/page', method: 'get', params })
}