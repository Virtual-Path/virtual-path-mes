/**
 * Plant Twin pure helpers (M5).
 *
 * - `buildPlantLayout`: Scenario v1 JSON → layout spec (mm → scene metres, metres ≈ 3D units).
 * - `extractTwinPointUpdates` / `applyTwinPointMessage`: WebSocket `twin.point.update` → station state.
 * - `simulateDemoTick`: deterministic-friendly local state generator for demo mode (WS unavailable).
 * - status derivation / colours / summaries / formatting.
 *
 * No Vue / Three.js imports so everything here is unit-testable in a node environment.
 */

export type StationStatus = 'running' | 'idle' | 'alarm' | 'maintenance' | 'offline' | 'unknown'

export const STATUS_ORDER: StationStatus[] = ['running', 'idle', 'alarm', 'maintenance', 'offline', 'unknown']

export const STATUS_COLORS: Record<StationStatus, string> = {
  running: '#10b981',
  idle: '#38bdf8',
  alarm: '#ef4444',
  maintenance: '#f59e0b',
  offline: '#94a3b8',
  unknown: '#64748b',
}

/** i18n keys (zh-CN source strings) for status labels. */
export const STATUS_LABEL_KEYS: Record<StationStatus, string> = {
  running: '运行中',
  idle: '待机',
  alarm: '告警',
  maintenance: '维护中',
  offline: '离线',
  unknown: '未知',
}

export interface PlantStationLayout {
  id: string
  name: string
  zoneId: string
  zoneName: string
  lineId: string
  lineName: string
  modelId: string
  /** Scene-space position in metres: [x, y(base elevation), z]. */
  x: number
  y: number
  z: number
  /** Footprint width (X) and depth (Z) in scene units (metres) before rotY. */
  width: number
  depth: number
  clearance: number
  /** Rotation around +Y in radians (converted from degrees). */
  rotY: number
  /** Original authored values (millimetres). */
  posMm: [number, number, number]
  footprintMm: [number, number]
  cycleTime: Record<string, unknown> | null
  tags: string[]
  /** Display box height in metres derived from footprint. */
  height: number
}

export interface PlantZoneLayout {
  id: string
  name: string
  minX: number
  maxX: number
  minZ: number
  maxZ: number
  centerX: number
  centerZ: number
  width: number
  depth: number
  stationIds: string[]
  lineIds: string[]
}

export interface PlantLineLayout {
  id: string
  name: string
  zoneId: string
  stationIds: string[]
}

export interface PlantConnectionLayout {
  from: string
  to: string
  type: string
  travelTime: number
}

export interface PlantBounds {
  minX: number
  maxX: number
  minZ: number
  maxZ: number
  width: number
  depth: number
  centerX: number
  centerZ: number
}

export interface PlantLayout {
  scenarioId: string
  name: string
  description: string
  /** Millimetres → scene units (default 0.001: 1 scene unit = 1 m). */
  scale: number
  stations: PlantStationLayout[]
  zones: PlantZoneLayout[]
  lines: PlantLineLayout[]
  connections: PlantConnectionLayout[]
  bounds: PlantBounds
}

export interface TwinPointUpdate {
  modelInstanceId: string
  property: string
  value: unknown
  deviceId?: string
  rawValue?: unknown
  ts?: number
}

export interface StationState {
  status: StationStatus
  properties: Record<string, unknown>
  deviceId?: string
  updatedAt?: number
}

export type StationStateMap = Record<string, StationState>

export interface StationStatusCounts {
  total: number
  running: number
  idle: number
  alarm: number
  maintenance: number
  offline: number
  unknown: number
}

/* ==================== primitive guards ==================== */

function isRecord(value: unknown): value is Record<string, unknown> {
  return !!value && typeof value === 'object' && !Array.isArray(value)
}

function text(value: unknown): string {
  if (typeof value === 'string') return value.trim()
  if (typeof value === 'number' && Number.isFinite(value)) return String(value)
  return ''
}

function num(value: unknown): number | undefined {
  if (typeof value === 'number') return Number.isFinite(value) ? value : undefined
  if (typeof value === 'string' && value.trim() !== '') {
    const parsed = Number(value)
    return Number.isFinite(parsed) ? parsed : undefined
  }
  return undefined
}

function round3(value: number): number {
  if (!Number.isFinite(value)) return 0
  return Math.round(value * 1000) / 1000
}

function clamp(value: number, min: number, max: number): number {
  return Math.min(max, Math.max(min, value))
}

function numberArray(value: unknown): number[] {
  if (!Array.isArray(value)) return []
  return value.map((item) => num(item)).filter((item): item is number => item !== undefined)
}

/* ==================== scenario → layout ==================== */

const DEFAULT_STATION_WIDTH_MM = 1000
const DEFAULT_STATION_DEPTH_MM = 1000
const ZONE_PADDING = 0.8
const BOUNDS_MARGIN = 1.5

function buildStation(
  raw: unknown,
  zone: { id: string; name: string },
  line: { id: string; name: string },
  index: number,
  scale: number,
): PlantStationLayout | null {
  if (!isRecord(raw)) return null
  const pos = numberArray(raw.transform && isRecord(raw.transform) ? raw.transform.pos : undefined)
  const posMm: [number, number, number] = [pos[0] ?? 0, pos[1] ?? 0, pos[2] ?? 0]
  const footprintRaw = raw.footprint && isRecord(raw.footprint) ? raw.footprint : {}
  const rawSize = footprintRaw.size
  const wNum = Array.isArray(rawSize) ? num(rawSize[0]) : undefined
  const dNum = Array.isArray(rawSize) ? num(rawSize[1]) : undefined
  const wMm = wNum !== undefined && wNum > 0 ? wNum : DEFAULT_STATION_WIDTH_MM
  const dMm = dNum !== undefined && dNum > 0 ? dNum : DEFAULT_STATION_DEPTH_MM
  const clearanceMm = Math.max(0, num(footprintRaw.clearance) ?? 0)
  const rotYDeg = num(raw.transform && isRecord(raw.transform) ? raw.transform.rotY : undefined) ?? 0
  const width = round3((wMm * scale) || 1)
  const depth = round3((dMm * scale) || 1)
  const process = isRecord(raw.process) ? raw.process : null
  const cycleTime = process && isRecord(process.cycleTime) ? { ...process.cycleTime } : null
  const id = text(raw.id) || `station-${index + 1}`
  const name = text(raw.name) || id
  return {
    id,
    name,
    zoneId: zone.id,
    zoneName: zone.name,
    lineId: line.id,
    lineName: line.name,
    modelId: text(raw.modelId) || text(raw.model) || '-',
    x: round3(posMm[0] * scale),
    y: round3(posMm[1] * scale),
    z: round3(posMm[2] * scale),
    width,
    depth,
    clearance: round3(clearanceMm * scale),
    rotY: (rotYDeg * Math.PI) / 180,
    posMm,
    footprintMm: [wMm, dMm],
    cycleTime,
    tags: Array.isArray(raw.tags) ? raw.tags.map((tag) => text(tag)).filter(Boolean) : [],
    height: round3(clamp(0.9 + 0.35 * Math.min(width, depth), 0.8, 2.6)),
  }
}

function stationExtents(station: PlantStationLayout): { ex: number; ez: number } {
  const cos = Math.abs(Math.cos(station.rotY))
  const sin = Math.abs(Math.sin(station.rotY))
  return {
    ex: (cos * station.width + sin * station.depth) / 2,
    ez: (sin * station.width + cos * station.depth) / 2,
  }
}

/**
 * Convert a Scenario v1 document (or any object exposing zones → lines → stations)
 * into a render-ready layout in scene metres.
 */
export function buildPlantLayout(scenario: unknown, options: { scale?: number } = {}): PlantLayout {
  const source = isRecord(scenario) && isRecord(scenario.scenario) ? scenario.scenario : scenario
  const src = isRecord(source) ? source : {}
  const scaleCandidate = num(options.scale)
  const scale = scaleCandidate !== undefined && scaleCandidate > 0 ? scaleCandidate : 0.001

  const stations: PlantStationLayout[] = []
  const lines: PlantLineLayout[] = []
  const zoneDecls: Array<{ id: string; name: string }> = []
  const seenStationIds = new Set<string>()

  const registerZone = (id: string, name: string) => {
    const existing = zoneDecls.find((zone) => zone.id === id)
    if (existing) return existing
    const decl = { id, name }
    zoneDecls.push(decl)
    return decl
  }

  const rawZones = Array.isArray(src.zones) ? src.zones : []
  rawZones.forEach((zoneRaw, zi) => {
    if (!isRecord(zoneRaw)) return
    const zoneId = text(zoneRaw.id) || `zone-${zi + 1}`
    const zoneName = text(zoneRaw.name) || zoneId
    const zone = registerZone(zoneId, zoneName)
    const rawLines = Array.isArray(zoneRaw.lines) ? zoneRaw.lines : []
    rawLines.forEach((lineRaw, li) => {
      if (!isRecord(lineRaw)) return
      const lineId = text(lineRaw.id) || `${zoneId}-line-${li + 1}`
      const lineName = text(lineRaw.name) || lineId
      const stationIds: string[] = []
      const rawStations = Array.isArray(lineRaw.stations) ? lineRaw.stations : []
      rawStations.forEach((stationRaw) => {
        const station = buildStation(stationRaw, zone, { id: lineId, name: lineName }, stations.length, scale)
        if (!station || seenStationIds.has(station.id)) return
        seenStationIds.add(station.id)
        stations.push(station)
        stationIds.push(station.id)
      })
      lines.push({ id: lineId, name: lineName, zoneId, stationIds })
    })
  })

  // Tolerate flat layouts ({ stations: [...] }) without zones/lines.
  if (stations.length === 0 && Array.isArray(src.stations)) {
    const fallbackName = text(src.name) || 'Plant'
    const zone = registerZone('zone_all', fallbackName)
    const line = { id: 'line_all', name: fallbackName }
    const stationIds: string[] = []
    src.stations.forEach((stationRaw) => {
      const station = buildStation(stationRaw, zone, line, stations.length, scale)
      if (!station || seenStationIds.has(station.id)) return
      seenStationIds.add(station.id)
      stations.push(station)
      stationIds.push(station.id)
    })
    lines.push({ id: line.id, name: line.name, zoneId: zone.id, stationIds })
  }

  // Zone bounding boxes from rotated station footprints (+ padding).
  const zones: PlantZoneLayout[] = []
  for (const decl of zoneDecls) {
    const members = stations.filter((station) => station.zoneId === decl.id)
    if (!members.length) continue
    let minX = Infinity
    let maxX = -Infinity
    let minZ = Infinity
    let maxZ = -Infinity
    for (const station of members) {
      const { ex, ez } = stationExtents(station)
      minX = Math.min(minX, station.x - ex)
      maxX = Math.max(maxX, station.x + ex)
      minZ = Math.min(minZ, station.z - ez)
      maxZ = Math.max(maxZ, station.z + ez)
    }
    minX -= ZONE_PADDING
    maxX += ZONE_PADDING
    minZ -= ZONE_PADDING
    maxZ += ZONE_PADDING
    zones.push({
      id: decl.id,
      name: decl.name,
      minX: round3(minX),
      maxX: round3(maxX),
      minZ: round3(minZ),
      maxZ: round3(maxZ),
      centerX: round3((minX + maxX) / 2),
      centerZ: round3((minZ + maxZ) / 2),
      width: round3(maxX - minX),
      depth: round3(maxZ - minZ),
      stationIds: members.map((station) => station.id),
      lineIds: lines.filter((line) => line.zoneId === decl.id && line.stationIds.length > 0).map((line) => line.id),
    })
  }

  // Connections: explicit scenario.connections first, then product routes as fallback.
  const stationIds = new Set(stations.map((station) => station.id))
  const connections: PlantConnectionLayout[] = []
  const seenConnections = new Set<string>()
  const pushConnection = (from: string, to: string, type: string, travelTime: number) => {
    if (!from || !to || from === to || !stationIds.has(from) || !stationIds.has(to)) return
    const key = `${from}->${to}`
    if (seenConnections.has(key)) return
    seenConnections.add(key)
    connections.push({ from, to, type: type || 'conveyor', travelTime: Math.max(0, travelTime) })
  }
  if (Array.isArray(src.connections)) {
    src.connections.forEach((connectionRaw) => {
      if (!isRecord(connectionRaw)) return
      pushConnection(
        text(connectionRaw.from),
        text(connectionRaw.to),
        text(connectionRaw.type) || 'conveyor',
        num(connectionRaw.travelTime) ?? 0,
      )
    })
  }
  if (connections.length === 0 && Array.isArray(src.products)) {
    src.products.forEach((productRaw) => {
      if (!isRecord(productRaw) || !Array.isArray(productRaw.route)) return
      const route = productRaw.route.map((item) => text(item)).filter(Boolean)
      for (let i = 0; i < route.length - 1; i++) {
        pushConnection(route[i], route[i + 1], 'conveyor', 0)
      }
    })
  }

  // Overall bounds from stations (plus margin); zeroed when empty.
  let bounds: PlantBounds = { minX: 0, maxX: 0, minZ: 0, maxZ: 0, width: 0, depth: 0, centerX: 0, centerZ: 0 }
  if (stations.length > 0) {
    let minX = Infinity
    let maxX = -Infinity
    let minZ = Infinity
    let maxZ = -Infinity
    for (const station of stations) {
      const { ex, ez } = stationExtents(station)
      minX = Math.min(minX, station.x - ex)
      maxX = Math.max(maxX, station.x + ex)
      minZ = Math.min(minZ, station.z - ez)
      maxZ = Math.max(maxZ, station.z + ez)
    }
    minX -= BOUNDS_MARGIN
    maxX += BOUNDS_MARGIN
    minZ -= BOUNDS_MARGIN
    maxZ += BOUNDS_MARGIN
    bounds = {
      minX: round3(minX),
      maxX: round3(maxX),
      minZ: round3(minZ),
      maxZ: round3(maxZ),
      width: round3(maxX - minX),
      depth: round3(maxZ - minZ),
      centerX: round3((minX + maxX) / 2),
      centerZ: round3((minZ + maxZ) / 2),
    }
  }

  return {
    scenarioId: text(src.scenarioId) || text(src.scenario_id) || text(src.id) || 'scenario',
    name: text(src.name) || text(src.scenarioId) || 'Plant',
    description: text(src.description),
    scale,
    stations,
    zones,
    lines,
    connections,
    bounds,
  }
}

export function findStation(layout: PlantLayout | null | undefined, stationId: string | null | undefined): PlantStationLayout | undefined {
  if (!layout || !stationId) return undefined
  return layout.stations.find((station) => station.id === stationId)
}

/* ==================== live state ==================== */

const STATUS_ALIASES: Record<string, StationStatus> = {
  RUNNING: 'running',
  RUN: 'running',
  ONLINE: 'running',
  ACTIVE: 'running',
  STARTED: 'running',
  WORKING: 'running',
  PROCESSING: 'running',
  NORMAL: 'running',
  OK: 'running',
  BUSY: 'running',
  IDLE: 'idle',
  STANDBY: 'idle',
  WAITING: 'idle',
  READY: 'idle',
  PAUSED: 'idle',
  STOPPED: 'idle',
  HOLD: 'idle',
  HOLDING: 'idle',
  OFFLINE: 'offline',
  DISCONNECTED: 'offline',
  DOWN: 'offline',
  ALARM: 'alarm',
  FAULT: 'alarm',
  ERROR: 'alarm',
  FAILURE: 'alarm',
  FAILED: 'alarm',
  EMERGENCY: 'alarm',
  BROKEN: 'alarm',
  MAINTENANCE: 'maintenance',
  MAINT: 'maintenance',
  SERVICE: 'maintenance',
  REPAIR: 'maintenance',
  CALIBRATION: 'maintenance',
  MAINTAIN: 'maintenance',
  UNKNOWN: 'unknown',
}

/** Map a raw state value (string / number / boolean, English or Chinese) to a station status. */
export function statusFromValue(value: unknown): StationStatus {
  if (typeof value === 'boolean') return value ? 'running' : 'idle'
  if (typeof value === 'number' && Number.isFinite(value)) {
    if (value === 0) return 'idle'
    if (value === 1) return 'running'
    if (value === 2) return 'alarm'
    if (value === 3) return 'maintenance'
    return 'unknown'
  }
  const raw = text(value).toUpperCase().replace(/[\s-]+/g, '_')
  if (!raw) return 'unknown'
  if (STATUS_ALIASES[raw]) return STATUS_ALIASES[raw]
  if (raw.includes('运行') || raw.includes('正常')) return 'running'
  if (raw.includes('待机') || raw.includes('空闲') || raw.includes('停止') || raw.includes('暂停')) return 'idle'
  if (raw.includes('告警') || raw.includes('报警') || raw.includes('故障')) return 'alarm'
  if (raw.includes('维护') || raw.includes('保养')) return 'maintenance'
  if (raw.includes('离线') || raw.includes('断开')) return 'offline'
  return 'unknown'
}

/** Derive status from the bound state-like properties (state wins over runState / status). */
export function deriveStatus(properties: Record<string, unknown>): StationStatus {
  if (properties.state !== undefined) return statusFromValue(properties.state)
  if (properties.runState !== undefined) return statusFromValue(properties.runState)
  if (properties.status !== undefined) return statusFromValue(properties.status)
  return 'unknown'
}

/**
 * Extract point updates from a WebSocket message. Only `twin.point.update` messages
 * are recognised; both batched (`updates: [...]`) and single-update shapes are accepted.
 */
export function extractTwinPointUpdates(message: unknown): TwinPointUpdate[] {
  if (!isRecord(message)) return []
  if (text(message.type) !== 'twin.point.update') return []
  const rawList: unknown[] = Array.isArray(message.updates) ? message.updates : [message]
  const updates: TwinPointUpdate[] = []
  for (const raw of rawList) {
    if (!isRecord(raw)) continue
    const modelInstanceId = text(raw.modelInstanceId)
    const property = text(raw.property)
    if (!modelInstanceId || !property || raw.value === undefined) continue
    updates.push({
      modelInstanceId,
      property,
      value: raw.value,
      deviceId: text(raw.deviceId) || text(message.deviceId) || undefined,
      rawValue: raw.rawValue,
      ts: num(raw.ts) ?? num(message.ts),
    })
  }
  return updates
}

/**
 * Apply a `twin.point.update` message to the station state map. Returns the same
 * reference when the message carries no usable updates (cheap for Vue reactivity).
 */
export function applyTwinPointMessage(states: StationStateMap, message: unknown): StationStateMap {
  const updates = extractTwinPointUpdates(message)
  if (updates.length === 0) return states
  const next: StationStateMap = { ...states }
  for (const update of updates) {
    const prev: StationState = next[update.modelInstanceId] ?? { status: 'unknown', properties: {} }
    const properties = { ...prev.properties, [update.property]: update.value }
    const isStateProperty = update.property === 'state' || update.property === 'runState' || update.property === 'status'
    next[update.modelInstanceId] = {
      status: isStateProperty ? deriveStatus(properties) : prev.status,
      properties,
      deviceId: update.deviceId ?? prev.deviceId,
      updatedAt: update.ts ?? prev.updatedAt,
    }
  }
  return next
}

/* ==================== demo mode ==================== */

/** Weighted demo statuses: 6×running, 2×idle, 1×maintenance, 1×alarm, 1×offline. */
const DEMO_STATUSES: StationStatus[] = [
  'running',
  'running',
  'running',
  'running',
  'running',
  'running',
  'idle',
  'idle',
  'maintenance',
  'alarm',
  'offline',
]

/**
 * Simulate one local tick for every station (demo mode when the WebSocket is unavailable).
 * Deterministic for a given `random` function: pass `() => 0` to get running / speed 800 /
 * temperature 40 / utilization 0.55 for every station.
 */
export function simulateDemoTick(
  states: StationStateMap,
  stationIds: string[],
  random: () => number = Math.random,
  now: number = Date.now(),
): StationStateMap {
  const next: StationStateMap = { ...states }
  const rand = () => clamp(typeof random === 'function' ? Number(random()) || 0 : 0, 0, 0.999999)
  for (const id of stationIds) {
    const prev: StationState = next[id] ?? { status: 'unknown', properties: {} }
    const pick = DEMO_STATUSES[Math.floor(rand() * DEMO_STATUSES.length)]
    const r1 = rand()
    const r2 = rand()
    const r3 = rand()
    const running = pick === 'running'
    const speed = running ? Math.round(800 + r1 * 800) : pick === 'idle' ? Math.round(r1 * 120) : 0
    const temperature = pick === 'alarm' ? Math.round(78 + r2 * 15) : Math.round(32 + r2 * 22 + (running ? 8 : 0))
    const utilization = running ? round3(0.55 + r3 * 0.4) : pick === 'idle' ? round3(0.05 + r3 * 0.15) : 0
    next[id] = {
      status: pick,
      properties: { ...prev.properties, state: pick.toUpperCase(), speed, temperature, utilization },
      deviceId: prev.deviceId ?? 'demo',
      updatedAt: now,
    }
  }
  return next
}

/* ==================== summaries / formatting ==================== */

export function summarizeStates(states: StationStateMap, stationIds?: string[]): StationStatusCounts {
  const counts: StationStatusCounts = {
    total: 0,
    running: 0,
    idle: 0,
    alarm: 0,
    maintenance: 0,
    offline: 0,
    unknown: 0,
  }
  const ids = stationIds ?? Object.keys(states)
  for (const id of ids) {
    const status: StationStatus = states[id]?.status ?? 'unknown'
    counts.total += 1
    counts[status] += 1
  }
  return counts
}

/** Format any bound property value for compact display. */
export function formatStationValue(value: unknown): string {
  if (value === null || value === undefined || value === '') return '-'
  if (typeof value === 'number') {
    if (!Number.isFinite(value)) return '-'
    if (Number.isInteger(value)) return String(value)
    return String(Math.round(value * 100) / 100)
  }
  if (typeof value === 'boolean') return value ? 'true' : 'false'
  if (typeof value === 'string') return value
  try {
    return JSON.stringify(value) ?? String(value)
  } catch {
    return String(value)
  }
}

/** Format a cycle time distribution for labels, e.g. `normal(mean=12, stdDev=2)`. */
export function formatDistribution(distribution: unknown): string {
  if (!isRecord(distribution)) return '-'
  const dist = text(distribution.dist).toLowerCase()
  if (!dist) return '-'
  const n = (key: string) => {
    const value = num(distribution[key])
    return value === undefined ? '-' : String(Math.round(value * 10000) / 10000)
  }
  switch (dist) {
    case 'constant':
      return `constant(value=${n('value')})`
    case 'uniform':
      return `uniform(min=${n('min')}, max=${n('max')})`
    case 'triangular':
      return `triangular(min=${n('min')}, mode=${n('mode')}, max=${n('max')})`
    case 'normal': {
      const extra: string[] = []
      if (num(distribution.min) !== undefined) extra.push(`min=${n('min')}`)
      if (num(distribution.max) !== undefined) extra.push(`max=${n('max')}`)
      return `normal(mean=${n('mean')}, stdDev=${n('stdDev')}${extra.length ? ', ' + extra.join(', ') : ''})`
    }
    case 'lognormal':
      return `lognormal(mu=${n('mu')}, sigma=${n('sigma')})`
    case 'exponential':
      return `exponential(mean=${n('mean')})`
    case 'empirical': {
      const count = Array.isArray(distribution.samples) ? distribution.samples.length : 0
      return `empirical(n=${count})`
    }
    default:
      try {
        return JSON.stringify(distribution) ?? String(distribution)
      } catch {
        return String(distribution)
      }
  }
}
