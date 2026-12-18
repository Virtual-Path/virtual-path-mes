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

export function getOverview() {
  return request({ url: '/dashboard/overview', method: 'get' })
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

export function createDevice(data: any) {
  return request({ url: '/dashboard/device', method: 'post', data })
}

export function deleteDevice(deviceCode: string) {
  return request({ url: `/dashboard/device/${deviceCode}`, method: 'delete' })
}

export function deleteAllDevices() {
  return request({ url: '/dashboard/devices/all', method: 'delete' })
}

export function updateDevice(data: any) {
  return request({ url: '/dashboard/device', method: 'put', data })
}

export function getTodayStats() {
  return request({ url: '/dashboard/production/today', method: 'get' })
}

export function getOeeCalculate(params: any) {
  return request({ url: '/dashboard/oee/calculate', method: 'get', params })
}

export function getTrendData(days: number) {
  return request({ url: '/dashboard/trend', method: 'get', params: { days } })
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

export function deleteProductionLine(id: number) {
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

export function deleteWorkstation(id: number) {
  return request({ url: `/dashboard/workstation/${id}`, method: 'delete' })
}