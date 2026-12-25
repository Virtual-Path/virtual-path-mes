import { describe, expect, it } from 'vitest'
import demoPlant from './demoPlant.json'
import {
  STATUS_COLORS,
  STATUS_LABEL_KEYS,
  STATUS_ORDER,
  applyTwinPointMessage,
  buildPlantLayout,
  deriveStatus,
  extractTwinPointUpdates,
  findStation,
  formatDistribution,
  formatStationValue,
  simulateDemoTick,
  statusFromValue,
  summarizeStates,
  type StationStateMap,
} from './plantTwinModel'

const round = (value: number) => Math.round(value * 1000) / 1000

describe('buildPlantLayout', () => {
  it('converts the bundled demo plant (mm → metres) into zones, lines and stations', () => {
    const layout = buildPlantLayout(demoPlant)

    expect(layout.scenarioId).toBe('scn_plant_demo')
    expect(layout.name).toContain('整厂示例')
    expect(layout.scale).toBe(0.001)
    expect(layout.stations.map((station) => station.id)).toEqual(['st_10', 'st_20', 'st_30', 'st_40', 'st_50', 'st_60', 'st_70'])
    expect(layout.zones.map((zone) => zone.id)).toEqual(['zone_1', 'zone_2'])
    expect(layout.lines.map((line) => line.id)).toEqual(['line_1', 'line_2'])
    expect(layout.connections.map((connection) => `${connection.from}->${connection.to}`)).toEqual([
      'st_10->st_20',
      'st_20->st_30',
      'st_30->st_40',
      'st_40->st_50',
      'st_50->st_60',
      'st_60->st_70',
    ])

    const station = findStation(layout, 'st_20')
    expect(station).toBeDefined()
    expect(station).toMatchObject({
      id: 'st_20',
      name: '视觉检测',
      zoneId: 'zone_1',
      zoneName: '检测车间',
      lineId: 'line_1',
      lineName: '检测线 A',
      modelId: 'eq.vision.station@1.0.0',
      x: 5.6,
      y: 0,
      z: 5,
      width: 1.2,
      depth: 1.2,
      height: round(0.9 + 0.35 * 1.2),
      rotY: 0,
      posMm: [5600, 0, 5000],
      footprintMm: [1200, 1200],
    })
    expect(station?.cycleTime).toMatchObject({ dist: 'triangular', min: 5, mode: 6, max: 9 })
    expect(station?.tags).toEqual(['vision', 'quality-gate'])

    const conveyor = findStation(layout, 'st_10')
    expect(conveyor).toMatchObject({ width: 3, depth: 0.9, height: round(0.9 + 0.35 * 0.9) })

    const zone2 = layout.zones.find((zone) => zone.id === 'zone_2')
    expect(zone2?.name).toBe('装配车间')
    expect(zone2?.stationIds).toEqual(['st_50', 'st_60', 'st_70'])
    // zone bounds include 0.8m padding around station footprints
    expect(zone2?.minX).toBe(round(2.6 - 0.9 - 0.8))
    expect(zone2?.maxX).toBe(round(7.6 + 0.8 + 0.8))

    // global bounds wrap all stations with a 1.5m margin
    expect(layout.bounds.minX).toBe(round(2.0 - 1.5 - 1.5))
    expect(layout.bounds.maxX).toBe(round(11.4 + 1.2 + 1.5))
  })

  it('uses rotated station footprints for zone / plant bounds and applies custom scale', () => {
    const scenario = {
      scenarioId: 'scn_rot',
      name: 'Rotated',
      zones: [
        {
          id: 'z1',
          name: 'Z1',
          lines: [
            {
              id: 'l1',
              name: 'L1',
              stations: [
                {
                  id: 'st_1',
                  name: 'Turned',
                  modelId: 'eq.x@1.0.0',
                  transform: { pos: [1000, 500, 2000], rotY: 90 },
                  footprint: { size: [2000, 1000], clearance: 300 },
                  process: { cycleTime: { dist: 'constant', value: 8 } },
                },
              ],
            },
          ],
        },
      ],
    }
    const layout = buildPlantLayout(scenario)
    const station = layout.stations[0]
    expect(station.x).toBe(1)
    expect(station.y).toBe(0.5)
    expect(station.z).toBe(2)
    expect(station.width).toBe(2)
    expect(station.depth).toBe(1)
    expect(station.rotY).toBeCloseTo(Math.PI / 2, 9)
    expect(station.height).toBe(round(0.9 + 0.35 * 1))
    expect(station.clearance).toBe(0.3)

    // 90° rotation swaps the extents: half extents are (0.5, 1)
    const zone = layout.zones[0]
    expect(zone.minX).toBe(-0.3)
    expect(zone.maxX).toBe(2.3)
    expect(zone.minZ).toBe(0.2)
    expect(zone.maxZ).toBe(3.8)
    expect(zone.width).toBe(2.6)
    expect(zone.depth).toBe(3.6)
    expect(zone.stationIds).toEqual(['st_1'])
    expect(zone.lineIds).toEqual(['l1'])
    expect(layout.bounds).toEqual({ minX: -1, maxX: 3, minZ: -0.5, maxZ: 4.5, width: 4, depth: 5, centerX: 1, centerZ: 2 })

    const scaled = buildPlantLayout(scenario, { scale: 0.01 })
    expect(scaled.stations[0].x).toBe(10)
    expect(scaled.stations[0].width).toBe(20)
    expect(scaled.scale).toBe(0.01)
  })

  it('tolerates missing, malformed and flat layouts', () => {
    const empty = buildPlantLayout(null)
    expect(empty).toMatchObject({
      scenarioId: 'scenario',
      name: 'Plant',
      scale: 0.001,
      stations: [],
      zones: [],
      lines: [],
      connections: [],
      bounds: { minX: 0, maxX: 0, minZ: 0, maxZ: 0, width: 0, depth: 0, centerX: 0, centerZ: 0 },
    })
    expect(buildPlantLayout({ scenario: { scenarioId: 'scn_nested', zones: [] } }).scenarioId).toBe('scn_nested')

    const flat = buildPlantLayout({
      name: 'Flat Plant',
      stations: [
        null,
        { id: 'a', transform: { pos: [0, 0, 0] } },
        { id: 'a', name: 'duplicate ignored' },
        { id: 'b', name: 'B', transform: { pos: 'bad' }, footprint: { size: [0, -5] } },
        { name: 'No id', footprint: { size: ['x', 3000] }, transform: { pos: [1000, 0, 2000, 5000], rotY: 'bad' } },
      ],
    })
    expect(flat.stations.map((station) => station.id)).toEqual(['a', 'b', 'station-3'])
    expect(flat.zones).toHaveLength(1)
    expect(flat.zones[0].id).toBe('zone_all')
    expect(flat.lines[0].id).toBe('line_all')
    expect(flat.stations[0]).toMatchObject({ width: 1, depth: 1, x: 0, z: 0, modelId: '-', cycleTime: null, tags: [] })
    expect(flat.stations[1]).toMatchObject({ name: 'B', width: 1, depth: 1, x: 0, z: 0 })
    expect(flat.stations[2]).toMatchObject({ name: 'No id', width: 1, depth: 3, x: 1, z: 2, rotY: 0 })
    expect(flat.bounds.width).toBeGreaterThan(0)
  })

  it('derives connections from product routes when explicit connections are absent', () => {
    const layout = buildPlantLayout({
      stations: [{ id: 'a' }, { id: 'b' }, { id: 'c' }],
      products: [
        { id: 'p1', route: ['a', 'b'] },
        { id: 'p2', route: ['a', 'b', 'c', 'ghost', 'a'] },
        'bad',
      ],
    })
    expect(layout.connections).toEqual([
      { from: 'a', to: 'b', type: 'conveyor', travelTime: 0 },
      { from: 'b', to: 'c', type: 'conveyor', travelTime: 0 },
    ])
  })

  it('prefers explicit connections and filters unknown stations', () => {
    const layout = buildPlantLayout({
      stations: [{ id: 'a' }, { id: 'b' }],
      connections: [
        { from: 'a', to: 'b', type: 'agv', travelTime: 4 },
        { from: 'a', to: 'b', type: 'conveyor', travelTime: 1 },
        { from: 'a', to: 'ghost' },
        { from: 'a', to: 'a' },
        null,
      ],
      products: [{ id: 'p', route: ['a', 'b'] }],
    })
    expect(layout.connections).toEqual([{ from: 'a', to: 'b', type: 'agv', travelTime: 4 }])
  })

  it('findStation handles empty inputs', () => {
    expect(findStation(null, 'a')).toBeUndefined()
    expect(findStation(buildPlantLayout(demoPlant), '')).toBeUndefined()
    expect(findStation(buildPlantLayout(demoPlant), 'nope')).toBeUndefined()
  })
})

describe('status mapping', () => {
  it('maps English, numeric, boolean and Chinese state values', () => {
    expect(statusFromValue('RUNNING')).toBe('running')
    expect(statusFromValue(' run ')).toBe('running')
    expect(statusFromValue('online')).toBe('running')
    expect(statusFromValue('IDLE')).toBe('idle')
    expect(statusFromValue('standby')).toBe('idle')
    expect(statusFromValue('ALARM')).toBe('alarm')
    expect(statusFromValue('FAULT')).toBe('alarm')
    expect(statusFromValue('Maintenance')).toBe('maintenance')
    expect(statusFromValue('OFFLINE')).toBe('offline')
    expect(statusFromValue('运行中')).toBe('running')
    expect(statusFromValue('待机')).toBe('idle')
    expect(statusFromValue('设备告警')).toBe('alarm')
    expect(statusFromValue('维护保养')).toBe('maintenance')
    expect(statusFromValue('已离线')).toBe('offline')
    expect(statusFromValue(0)).toBe('idle')
    expect(statusFromValue(1)).toBe('running')
    expect(statusFromValue(2)).toBe('alarm')
    expect(statusFromValue(3)).toBe('maintenance')
    expect(statusFromValue(99)).toBe('unknown')
    expect(statusFromValue(true)).toBe('running')
    expect(statusFromValue(false)).toBe('idle')
    expect(statusFromValue('something-else')).toBe('unknown')
    expect(statusFromValue(null)).toBe('unknown')
    expect(statusFromValue('')).toBe('unknown')
  })

  it('derives status from bound properties with state > runState > status precedence', () => {
    expect(deriveStatus({ state: 'RUNNING' })).toBe('running')
    expect(deriveStatus({ state: 'IDLE', runState: 'RUNNING' })).toBe('idle')
    expect(deriveStatus({ runState: 2 })).toBe('alarm')
    expect(deriveStatus({ status: 'MAINTENANCE' })).toBe('maintenance')
    expect(deriveStatus({ speed: 100 })).toBe('unknown')
    expect(deriveStatus({})).toBe('unknown')
  })

  it('exposes colours and label keys for every status', () => {
    for (const status of STATUS_ORDER) {
      expect(STATUS_COLORS[status]).toMatch(/^#[0-9a-f]{6}$/i)
      expect(STATUS_LABEL_KEYS[status]).toBeTruthy()
    }
  })
})

describe('twin.point.update handling', () => {
  const batched = {
    type: 'twin.point.update',
    deviceId: 'DEV-001',
    ts: 1700000000000,
    updates: [
      { modelInstanceId: 'st_20', property: 'state', value: 'RUNNING', deviceId: 'DEV-001', rawValue: 1, ts: 1700000000000 },
      { modelInstanceId: 'st_20', property: 'speed', value: 1500, deviceId: 'DEV-001', rawValue: 1500, ts: 1700000000000 },
      { modelInstanceId: 'st_30', property: 'state', value: 2, deviceId: 'DEV-001', rawValue: 2, ts: 1700000000001 },
    ],
  }

  it('ignores non-twin messages (e.g. the legacy dashboard broadcast)', () => {
    expect(extractTwinPointUpdates({ overview: {}, devices: [], timestamp: 1 })).toEqual([])
    expect(extractTwinPointUpdates({ type: 'other', updates: batched.updates })).toEqual([])
    expect(extractTwinPointUpdates(null)).toEqual([])
    expect(extractTwinPointUpdates('twin.point.update')).toEqual([])
  })

  it('extracts batched and single-shape updates and skips invalid entries', () => {
    const updates = extractTwinPointUpdates(batched)
    expect(updates).toHaveLength(3)
    expect(updates[0]).toEqual({
      modelInstanceId: 'st_20',
      property: 'state',
      value: 'RUNNING',
      deviceId: 'DEV-001',
      rawValue: 1,
      ts: 1700000000000,
    })
    expect(updates[2].ts).toBe(1700000000001)

    const single = extractTwinPointUpdates({
      type: 'twin.point.update',
      modelInstanceId: 'st_40',
      property: 'temperature',
      value: 65.5,
      ts: '123',
      deviceId: 'DEV-9',
    })
    expect(single).toEqual([{ modelInstanceId: 'st_40', property: 'temperature', value: 65.5, deviceId: 'DEV-9', rawValue: undefined, ts: 123 }])

    expect(
      extractTwinPointUpdates({
        type: 'twin.point.update',
        updates: [
          null,
          { property: 'state', value: 1 },
          { modelInstanceId: 'st_1', value: 1 },
          { modelInstanceId: 'st_1', property: 'state' },
          { modelInstanceId: 'st_1', property: 'flag', value: false },
        ],
      }),
    ).toHaveLength(1)
  })

  it('applies updates into station states (immutably) and derives status', () => {
    const initial: StationStateMap = {
      st_10: { status: 'idle', properties: { state: 'IDLE' }, deviceId: 'DEV-0', updatedAt: 1 },
    }
    const next = applyTwinPointMessage(initial, batched)

    expect(next).not.toBe(initial)
    expect(initial.st_20).toBeUndefined()
    expect(next.st_20).toMatchObject({
      status: 'running',
      deviceId: 'DEV-001',
      updatedAt: 1700000000000,
      properties: { state: 'RUNNING', speed: 1500 },
    })
    expect(next.st_30.status).toBe('alarm')
    expect(next.st_30.properties).toEqual({ state: 2 })
    expect(next.st_30.updatedAt).toBe(1700000000001)
    expect(next.st_10).toBe(initial.st_10)

    // Same-reference fast path when nothing usable arrives.
    expect(applyTwinPointMessage(initial, { type: 'dashboard.broadcast' })).toBe(initial)
    expect(applyTwinPointMessage(initial, { type: 'twin.point.update', updates: [] })).toBe(initial)
  })

  it('keeps previous status on non-state properties and lets state win over runState', () => {
    const states: StationStateMap = {
      st_20: { status: 'running', properties: { state: 'RUNNING' }, deviceId: 'DEV-1' },
    }
    const afterSpeed = applyTwinPointMessage(states, {
      type: 'twin.point.update',
      updates: [{ modelInstanceId: 'st_20', property: 'speed', value: 900, ts: 5 }],
    })
    expect(afterSpeed.st_20.status).toBe('running')
    expect(afterSpeed.st_20.properties).toEqual({ state: 'RUNNING', speed: 900 })
    expect(afterSpeed.st_20.updatedAt).toBe(5)

    const afterRunState = applyTwinPointMessage(states, {
      type: 'twin.point.update',
      updates: [{ modelInstanceId: 'st_20', property: 'runState', value: 'ALARM' }],
    })
    expect(afterRunState.st_20.status).toBe('running')
    expect(afterRunState.st_20.properties).toEqual({ state: 'RUNNING', runState: 'ALARM' })

    const onlyRunState = applyTwinPointMessage({}, {
      type: 'twin.point.update',
      updates: [{ modelInstanceId: 'st_20', property: 'runState', value: 'ALARM' }],
    })
    expect(onlyRunState.st_20.status).toBe('alarm')

    const unknownProp = applyTwinPointMessage({}, {
      type: 'twin.point.update',
      updates: [{ modelInstanceId: 'st_20', property: 'utilization', value: 0.8 }],
    })
    expect(unknownProp.st_20.status).toBe('unknown')
    expect(unknownProp.st_20.properties).toEqual({ utilization: 0.8 })
    expect(unknownProp.st_20.deviceId).toBeUndefined()
  })
})

describe('simulateDemoTick', () => {
  const queued = (values: number[]) => {
    let index = 0
    return () => (index < values.length ? values[index++] : 0)
  }

  it('produces deterministic running stations for random() => 0', () => {
    const next = simulateDemoTick({}, ['st_10', 'st_20'], () => 0, 1700000000000)
    expect(next.st_10).toEqual({
      status: 'running',
      properties: { state: 'RUNNING', speed: 800, temperature: 40, utilization: 0.55 },
      deviceId: 'demo',
      updatedAt: 1700000000000,
    })
    expect(next.st_20.status).toBe('running')
    expect(next.st_10).not.toBe(next.st_20)
  })

  it('covers idle / maintenance / alarm / offline branches', () => {
    // pick 0.72 → index 7 (idle); r1=0.5 → speed 60; r2=0.5 → temp 43; r3=0.5 → util 0.125
    const idle = simulateDemoTick({}, ['a'], queued([0.72, 0.5, 0.5, 0.5]), 10)
    expect(idle.a).toEqual({
      status: 'idle',
      properties: { state: 'IDLE', speed: 60, temperature: 43, utilization: 0.125 },
      deviceId: 'demo',
      updatedAt: 10,
    })

    // pick 0.73 → index 8 (maintenance) → speed 0
    const maintenance = simulateDemoTick({}, ['a'], queued([0.73, 0.5, 0.5, 0.5]), 11)
    expect(maintenance.a.status).toBe('maintenance')
    expect(maintenance.a.properties.speed).toBe(0)
    expect(maintenance.a.properties.utilization).toBe(0)

    // pick 0.83 → index 9 (alarm) → hot: 78 + 0.5*15 = 85.5 → 86
    const alarm = simulateDemoTick({}, ['a'], queued([0.83, 0.5, 0.5, 0.5]), 12)
    expect(alarm.a.status).toBe('alarm')
    expect(alarm.a.properties.temperature).toBe(86)
    expect(alarm.a.properties.state).toBe('ALARM')

    // pick 0.95 → index 10 (offline)
    const offline = simulateDemoTick({}, ['a'], queued([0.95, 0.5, 0.5, 0.5]), 13)
    expect(offline.a.status).toBe('offline')
    expect(offline.a.properties.speed).toBe(0)
    expect(offline.a.properties.state).toBe('OFFLINE')
  })

  it('keeps existing deviceId / extra properties and adds new stations', () => {
    const prev: StationStateMap = {
      a: { status: 'alarm', properties: { state: 'ALARM', note: 'keep' }, deviceId: 'DEV-7' },
    }
    const next = simulateDemoTick(prev, ['a', 'b'], () => 0, 99)
    expect(next.a.deviceId).toBe('DEV-7')
    expect(next.a.properties.note).toBe('keep')
    expect(next.a.properties.state).toBe('RUNNING')
    expect(next.a.status).toBe('running')
    expect(next.b.status).toBe('running')
    expect(prev.a.status).toBe('alarm')
  })
})

describe('summaries and formatting', () => {
  it('counts statuses over the layout stations', () => {
    const states: StationStateMap = {
      a: { status: 'running', properties: {} },
      b: { status: 'running', properties: {} },
      c: { status: 'alarm', properties: {} },
    }
    expect(summarizeStates(states, ['a', 'b', 'c', 'd'])).toEqual({
      total: 4,
      running: 2,
      idle: 0,
      alarm: 1,
      maintenance: 0,
      offline: 0,
      unknown: 1,
    })
    expect(summarizeStates({})).toEqual({ total: 0, running: 0, idle: 0, alarm: 0, maintenance: 0, offline: 0, unknown: 0 })
  })

  it('formats station values', () => {
    expect(formatStationValue(null)).toBe('-')
    expect(formatStationValue(undefined)).toBe('-')
    expect(formatStationValue('')).toBe('-')
    expect(formatStationValue(42)).toBe('42')
    expect(formatStationValue(12.3456)).toBe('12.35')
    expect(formatStationValue(Number.NaN)).toBe('-')
    expect(formatStationValue(true)).toBe('true')
    expect(formatStationValue('RUNNING')).toBe('RUNNING')
    expect(formatStationValue({ a: 1 })).toBe('{"a":1}')
  })

  it('formats cycle time distributions', () => {
    expect(formatDistribution(null)).toBe('-')
    expect(formatDistribution({})).toBe('-')
    expect(formatDistribution({ dist: 'constant', value: 8 })).toBe('constant(value=8)')
    expect(formatDistribution({ dist: 'normal', mean: 12, stdDev: 2 })).toBe('normal(mean=12, stdDev=2)')
    expect(formatDistribution({ dist: 'normal', mean: 12.5, stdDev: 1.25, min: 8, max: 20 })).toBe(
      'normal(mean=12.5, stdDev=1.25, min=8, max=20)',
    )
    expect(formatDistribution({ dist: 'triangular', min: 5, mode: 6, max: 9 })).toBe('triangular(min=5, mode=6, max=9)')
    expect(formatDistribution({ dist: 'uniform', min: 1, max: 3 })).toBe('uniform(min=1, max=3)')
    expect(formatDistribution({ dist: 'lognormal', mu: 1, sigma: 0.25 })).toBe('lognormal(mu=1, sigma=0.25)')
    expect(formatDistribution({ dist: 'exponential', mean: 4 })).toBe('exponential(mean=4)')
    expect(formatDistribution({ dist: 'empirical', samples: [5, 6, 9] })).toBe('empirical(n=3)')
    expect(formatDistribution({ dist: 'custom', a: 1 })).toBe('{"dist":"custom","a":1}')
  })
})
