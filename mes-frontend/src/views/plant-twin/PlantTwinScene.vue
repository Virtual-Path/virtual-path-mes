<template>
  <div ref="wrapRef" class="pts-wrap">
    <canvas ref="canvasRef" class="pts-canvas" />
    <div v-if="failed" class="pts-empty">{{ $t('当前环境不支持 WebGL，无法渲染 3D 场景') }}</div>
    <div v-else-if="!layout || layout.stations.length === 0" class="pts-empty">{{ $t('暂无可渲染的工位布局') }}</div>
    <div class="pts-hint">{{ $t('左键旋转 · 右键平移 · 滚轮缩放 · 点击工位查看详情') }}</div>
  </div>
</template>

<script setup lang="ts">
/**
 * Plant-level Three.js scene (M5): renders zones, conveyor links and station placeholder
 * boxes from the scenario footprint / transform (mm → metres) and colours them by live state.
 * Hover highlights a station; click emits `select`.
 */
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import * as THREE from 'three'
import { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js'
import { CSS2DObject, CSS2DRenderer } from 'three/examples/jsm/renderers/CSS2DRenderer.js'
import {
  STATUS_COLORS,
  STATUS_LABEL_KEYS,
  type PlantLayout,
  type PlantStationLayout,
  type StationStateMap,
  type StationStatus,
} from './plantTwinModel'

const props = defineProps<{
  layout: PlantLayout | null
  states: StationStateMap
  selectedId?: string | null
}>()

const emit = defineEmits<{ (event: 'select', stationId: string): void }>()

const { t } = useI18n()

const wrapRef = ref<HTMLElement | null>(null)
const canvasRef = ref<HTMLCanvasElement | null>(null)
const failed = ref(false)

interface StationVisual {
  station: PlantStationLayout
  group: THREE.Group
  body: THREE.Mesh<THREE.BoxGeometry, THREE.MeshStandardMaterial>
  edges: THREE.LineSegments<THREE.EdgesGeometry, THREE.LineBasicMaterial>
  labelEl: HTMLDivElement
  statusEl: HTMLSpanElement
}

let renderer: THREE.WebGLRenderer | null = null
let labelRenderer: CSS2DRenderer | null = null
let scene: THREE.Scene | null = null
let camera: THREE.PerspectiveCamera | null = null
let controls: OrbitControls | null = null
let contentGroup: THREE.Group | null = null
let gridHelper: THREE.GridHelper | null = null
let selectionRing: THREE.Mesh<THREE.RingGeometry, THREE.MeshBasicMaterial> | null = null
let resizeObserver: ResizeObserver | null = null
let rafId = 0
let disposed = false
const visuals = new Map<string, StationVisual>()
const raycaster = new THREE.Raycaster()
const pointer = new THREE.Vector2()
let hoveredId: string | null = null
let pointerDown: { x: number; y: number } | null = null

const DEFAULT_WIDTH = 16
const DEFAULT_HEIGHT = 9

function statusOf(stationId: string): StationStatus {
  return props.states[stationId]?.status ?? 'unknown'
}

function disposeObject(root: THREE.Object3D | null) {
  if (!root) return
  root.traverse((obj) => {
    const mesh = obj as THREE.Mesh
    if (mesh.geometry) mesh.geometry.dispose()
    const material = (mesh as unknown as { material?: THREE.Material | THREE.Material[] }).material
    if (Array.isArray(material)) material.forEach((m) => m.dispose())
    else if (material) material.dispose()
  })
}

function clearContent() {
  visuals.clear()
  if (contentGroup && scene) {
    scene.remove(contentGroup)
    disposeObject(contentGroup)
  }
  contentGroup = null
  selectionRing = null
}

function getSize(): { width: number; height: number } {
  const wrap = wrapRef.value
  const width = Math.max(1, wrap?.clientWidth || DEFAULT_WIDTH * 40)
  const height = Math.max(1, wrap?.clientHeight || DEFAULT_HEIGHT * 40)
  return { width, height }
}

function init() {
  const canvas = canvasRef.value
  const wrap = wrapRef.value
  if (!canvas || !wrap) return
  try {
    renderer = new THREE.WebGLRenderer({ canvas, antialias: true, alpha: true })
  } catch (error) {
    failed.value = true
    return
  }
  renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2))
  renderer.toneMapping = THREE.ACESFilmicToneMapping
  renderer.toneMappingExposure = 1.05

  scene = new THREE.Scene()
  const { width, height } = getSize()
  renderer.setSize(width, height, false)

  camera = new THREE.PerspectiveCamera(46, width / height, 0.1, 800)
  camera.position.set(14, 16, 22)

  controls = new OrbitControls(camera, renderer.domElement)
  controls.enableDamping = true
  controls.dampingFactor = 0.08
  controls.maxPolarAngle = Math.PI / 2.05
  controls.minDistance = 4
  controls.maxDistance = 160

  labelRenderer = new CSS2DRenderer()
  labelRenderer.setSize(width, height)
  labelRenderer.domElement.style.position = 'absolute'
  labelRenderer.domElement.style.inset = '0'
  labelRenderer.domElement.style.pointerEvents = 'none'
  wrap.appendChild(labelRenderer.domElement)

  scene.add(new THREE.HemisphereLight(0xffffff, 0x1e293b, 1.15))
  const dirLight = new THREE.DirectionalLight(0xffffff, 1.5)
  dirLight.position.set(18, 26, 12)
  scene.add(dirLight)
  const fillLight = new THREE.DirectionalLight(0x93c5fd, 0.45)
  fillLight.position.set(-16, 12, -14)
  scene.add(fillLight)

  raycaster.params.Line = { threshold: 0.1 }

  canvas.addEventListener('pointermove', onPointerMove)
  canvas.addEventListener('pointerdown', onPointerDown)
  canvas.addEventListener('pointerup', onPointerUp)
  canvas.addEventListener('pointerleave', onPointerLeave)

  resizeObserver = new ResizeObserver(() => resize())
  resizeObserver.observe(wrap)

  rebuild(props.layout)
  animate()
}

function resize() {
  if (!renderer || !camera || !labelRenderer) return
  const { width, height } = getSize()
  renderer.setSize(width, height, false)
  labelRenderer.setSize(width, height)
  camera.aspect = width / height
  camera.updateProjectionMatrix()
}

function frameCamera(layout: PlantLayout) {
  if (!camera || !controls) return
  const span = Math.max(layout.bounds.width, layout.bounds.depth, 12)
  const centerX = layout.bounds.centerX
  const centerZ = layout.bounds.centerZ
  camera.position.set(centerX + span * 0.52, span * 0.68 + 4, centerZ + span * 0.82)
  camera.near = 0.1
  camera.far = Math.max(400, span * 20)
  camera.updateProjectionMatrix()
  controls.target.set(centerX, 0.5, centerZ)
  controls.update()
}

function rebuildGrid(layout: PlantLayout) {
  if (!scene) return
  if (gridHelper) {
    scene.remove(gridHelper)
    disposeObject(gridHelper)
    gridHelper = null
  }
  const span = Math.max(layout.bounds.width, layout.bounds.depth, 16)
  const gridSize = Math.ceil((span + 8) / 4) * 4
  gridHelper = new THREE.GridHelper(gridSize, Math.max(8, Math.round(gridSize / 2)), 0x64748b, 0x475569)
  const material = gridHelper.material as THREE.Material
  material.transparent = true
  material.opacity = 0.22
  gridHelper.position.set(layout.bounds.centerX, 0, layout.bounds.centerZ)
  scene.add(gridHelper)
}

function rebuild(layout: PlantLayout | null) {
  clearContent()
  if (!scene) return
  if (!layout) {
    if (gridHelper) {
      scene.remove(gridHelper)
      disposeObject(gridHelper)
      gridHelper = null
    }
    return
  }
  rebuildGrid(layout)
  const group = new THREE.Group()
  group.name = 'plant-content'
  contentGroup = group
  scene.add(group)

  buildZones(group, layout)
  buildConnections(group, layout)
  buildStations(group, layout)
  buildSelectionRing(group)

  frameCamera(layout)
  applyVisuals()
}

function buildZones(group: THREE.Group, layout: PlantLayout) {
  const zoneColors = [0x38bdf8, 0x818cf8, 0x22d3ee, 0xf472b6, 0xfacc15]
  layout.zones.forEach((zone, index) => {
    const color = zoneColors[index % zoneColors.length]
    const y = 0.02
    const points = [
      new THREE.Vector3(zone.minX, y, zone.minZ),
      new THREE.Vector3(zone.maxX, y, zone.minZ),
      new THREE.Vector3(zone.maxX, y, zone.maxZ),
      new THREE.Vector3(zone.minX, y, zone.maxZ),
      new THREE.Vector3(zone.minX, y, zone.minZ),
    ]
    const line = new THREE.Line(
      new THREE.BufferGeometry().setFromPoints(points),
      new THREE.LineBasicMaterial({ color, transparent: true, opacity: 0.75 }),
    )
    group.add(line)

    const floor = new THREE.Mesh(
      new THREE.PlaneGeometry(zone.width, zone.depth),
      new THREE.MeshBasicMaterial({ color, transparent: true, opacity: 0.045, depthWrite: false, side: THREE.DoubleSide }),
    )
    floor.rotation.x = -Math.PI / 2
    floor.position.set(zone.centerX, y - 0.005, zone.centerZ)
    group.add(floor)

    const labelEl = document.createElement('div')
    labelEl.className = 'pts-zone-label'
    const swatch = document.createElement('i')
    swatch.style.background = `#${color.toString(16).padStart(6, '0')}`
    const text = document.createElement('span')
    text.textContent = zone.name || zone.id
    labelEl.appendChild(swatch)
    labelEl.appendChild(text)
    const label = new CSS2DObject(labelEl)
    label.position.set(zone.minX + 0.15, 0.25, zone.minZ + 0.15)
    group.add(label)
  })
}

function buildConnections(group: THREE.Group, layout: PlantLayout) {
  const byId = new Map(layout.stations.map((station) => [station.id, station]))
  for (const connection of layout.connections) {
    const from = byId.get(connection.from)
    const to = byId.get(connection.to)
    if (!from || !to) continue
    const y = 0.06
    const start = new THREE.Vector3(from.x, y, from.z)
    const end = new THREE.Vector3(to.x, y, to.z)
    const mid = new THREE.Vector3((from.x + to.x) / 2, y, (from.z + to.z) / 2)
    // Slight offset for the perpendicular segment keeps overlapping parallel links readable.
    const dx = to.x - from.x
    const dz = to.z - from.z
    const length = Math.hypot(dx, dz) || 1
    const bend = 0.45
    mid.x += (-dz / length) * bend
    mid.z += (dx / length) * bend
    const curve = new THREE.QuadraticBezierCurve3(start, mid, end)
    const points = curve.getPoints(20)
    const line = new THREE.Line(
      new THREE.BufferGeometry().setFromPoints(points),
      new THREE.LineBasicMaterial({ color: 0x60a5fa, transparent: true, opacity: 0.55 }),
    )
    group.add(line)
  }
}

function buildStations(group: THREE.Group, layout: PlantLayout) {
  for (const station of layout.stations) {
    const color = STATUS_COLORS[statusOf(station.id)]
    const geometry = new THREE.BoxGeometry(station.width, station.height, station.depth)
    const material = new THREE.MeshStandardMaterial({
      color,
      emissive: color,
      emissiveIntensity: 0.14,
      roughness: 0.55,
      metalness: 0.18,
      transparent: true,
      opacity: 0.94,
    })
    const body = new THREE.Mesh(geometry, material)
    body.castShadow = false
    body.receiveShadow = false
    body.userData.stationId = station.id

    const edgeGeometry = new THREE.EdgesGeometry(geometry)
    const edgeMaterial = new THREE.LineBasicMaterial({ color: 0xffffff, transparent: true, opacity: 0.35 })
    const edges = new THREE.LineSegments(edgeGeometry, edgeMaterial)
    body.add(edges)

    // Machine base plate for a grounded look.
    const base = new THREE.Mesh(
      new THREE.BoxGeometry(station.width + 0.12, 0.06, station.depth + 0.12),
      new THREE.MeshStandardMaterial({ color: 0x1e293b, roughness: 0.85, metalness: 0.1 }),
    )
    base.position.y = -station.height / 2 - 0.03
    body.add(base)

    const stationGroup = new THREE.Group()
    stationGroup.position.set(station.x, station.y + station.height / 2, station.z)
    stationGroup.rotation.y = station.rotY
    stationGroup.add(body)
    group.add(stationGroup)

    const labelEl = document.createElement('div')
    labelEl.className = 'pts-label'
    const nameEl = document.createElement('span')
    nameEl.className = 'pts-label-name'
    nameEl.textContent = station.name
    const statusEl = document.createElement('span')
    statusEl.className = 'pts-label-status'
    labelEl.appendChild(nameEl)
    labelEl.appendChild(statusEl)
    const label = new CSS2DObject(labelEl)
    label.position.set(station.x, station.y + station.height + 0.42, station.z)
    group.add(label)

    visuals.set(station.id, { station, group: stationGroup, body, edges, labelEl, statusEl })
  }
}

function buildSelectionRing(group: THREE.Group) {
  const ring = new THREE.Mesh(
    new THREE.RingGeometry(0.62, 0.74, 40),
    new THREE.MeshBasicMaterial({ color: 0xffffff, transparent: true, opacity: 0.85, side: THREE.DoubleSide, depthWrite: false }),
  )
  ring.rotation.x = -Math.PI / 2
  ring.visible = false
  selectionRing = ring
  group.add(ring)
}

function applyVisuals() {
  for (const visual of visuals.values()) {
    const { station, body, labelEl, statusEl } = visual
    const status = statusOf(station.id)
    const color = STATUS_COLORS[status]
    body.material.color.set(color)
    body.material.emissive.set(color)
    const selected = props.selectedId === station.id
    const hovered = hoveredId === station.id
    body.material.emissiveIntensity = selected ? 0.42 : hovered ? 0.34 : 0.14
    body.material.opacity = hovered || selected ? 1 : 0.94
    labelEl.dataset.status = status
    labelEl.classList.toggle('is-selected', selected)
    labelEl.classList.toggle('is-hovered', hovered)
    statusEl.textContent = t(STATUS_LABEL_KEYS[status])
    statusEl.style.color = color
  }
  if (selectionRing) {
    const selected = props.selectedId ? visuals.get(props.selectedId) : undefined
    if (selected) {
      const radius = Math.max(selected.station.width, selected.station.depth) * 0.62 + 0.25
      selectionRing.scale.setScalar(radius)
      selectionRing.position.set(selected.station.x, selected.station.y + 0.04, selected.station.z)
      selectionRing.visible = true
    } else {
      selectionRing.visible = false
    }
  }
}

function onPointerMove(event: PointerEvent) {
  const canvas = canvasRef.value
  if (!canvas || !camera) return
  const rect = canvas.getBoundingClientRect()
  if (rect.width === 0 || rect.height === 0) return
  pointer.x = ((event.clientX - rect.left) / rect.width) * 2 - 1
  pointer.y = -((event.clientY - rect.top) / rect.height) * 2 + 1
  raycaster.setFromCamera(pointer, camera)
  const bodies = Array.from(visuals.values()).map((visual) => visual.body)
  const hits = raycaster.intersectObjects(bodies, false)
  const stationId = hits.length ? (hits[0].object.userData.stationId as string) : null
  if (stationId !== hoveredId) {
    hoveredId = stationId
    canvas.style.cursor = stationId ? 'pointer' : 'grab'
    applyVisuals()
  }
}

function onPointerDown(event: PointerEvent) {
  pointerDown = { x: event.clientX, y: event.clientY }
}

function onPointerUp(event: PointerEvent) {
  if (!pointerDown) return
  const moved = Math.hypot(event.clientX - pointerDown.x, event.clientY - pointerDown.y)
  pointerDown = null
  if (moved > 5) return
  if (hoveredId) emit('select', hoveredId)
}

function onPointerLeave() {
  if (hoveredId !== null) {
    hoveredId = null
    applyVisuals()
  }
}

function animate() {
  if (disposed) return
  rafId = requestAnimationFrame(animate)
  controls?.update()
  if (renderer && scene && camera) {
    renderer.render(scene, camera)
    labelRenderer?.render(scene, camera)
  }
}

function teardown() {
  disposed = true
  cancelAnimationFrame(rafId)
  resizeObserver?.disconnect()
  resizeObserver = null
  const canvas = canvasRef.value
  if (canvas) {
    canvas.removeEventListener('pointermove', onPointerMove)
    canvas.removeEventListener('pointerdown', onPointerDown)
    canvas.removeEventListener('pointerup', onPointerUp)
    canvas.removeEventListener('pointerleave', onPointerLeave)
  }
  clearContent()
  if (gridHelper) {
    disposeObject(gridHelper)
    gridHelper = null
  }
  controls?.dispose()
  controls = null
  renderer?.dispose()
  renderer = null
  scene = null
  camera = null
  if (labelRenderer?.domElement.parentNode) {
    labelRenderer.domElement.parentNode.removeChild(labelRenderer.domElement)
  }
  labelRenderer = null
}

onMounted(() => {
  init()
})

onBeforeUnmount(() => {
  teardown()
})

watch(
  () => props.layout,
  (layout) => {
    if (!renderer) return
    rebuild(layout)
  },
)

watch(
  () => props.states,
  () => applyVisuals(),
  { deep: true },
)

watch(
  () => props.selectedId,
  () => applyVisuals(),
)
</script>

<style scoped>
.pts-wrap {
  position: relative;
  width: 100%;
  height: 100%;
  min-height: 360px;
  overflow: hidden;
  border-radius: 12px;
  background:
    radial-gradient(circle at 50% 18%, rgba(56, 189, 248, 0.12), transparent 58%),
    linear-gradient(180deg, #0b1220 0%, #111b2e 60%, #0b1220 100%);
}
.pts-canvas {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  display: block;
  cursor: grab;
}
.pts-canvas:active {
  cursor: grabbing;
}
.pts-empty {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #cbd5e1;
  font-size: 13px;
  pointer-events: none;
}
.pts-hint {
  position: absolute;
  right: 12px;
  bottom: 10px;
  padding: 3px 9px;
  border-radius: 999px;
  background: rgba(15, 23, 42, 0.62);
  border: 1px solid rgba(148, 163, 184, 0.25);
  color: #cbd5e1;
  font-size: 11px;
  pointer-events: none;
}
.pts-wrap :deep(.pts-label) {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 2px 8px;
  border-radius: 999px;
  background: rgba(15, 23, 42, 0.82);
  border: 1px solid rgba(148, 163, 184, 0.35);
  color: #f8fafc;
  font-size: 11.5px;
  font-weight: 600;
  white-space: nowrap;
  transform: translateY(-4px);
  transition: border-color 0.15s ease, box-shadow 0.15s ease;
}
.pts-wrap :deep(.pts-label.is-hovered) {
  border-color: rgba(125, 211, 252, 0.9);
}
.pts-wrap :deep(.pts-label.is-selected) {
  border-color: #f8fafc;
  box-shadow: 0 0 0 2px rgba(248, 250, 252, 0.25);
}
.pts-wrap :deep(.pts-label-status) {
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 0.3px;
}
.pts-wrap :deep(.pts-zone-label) {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 2px 10px;
  border-radius: 6px;
  background: rgba(15, 23, 42, 0.72);
  border: 1px dashed rgba(148, 163, 184, 0.45);
  color: #e2e8f0;
  font-size: 11.5px;
  font-weight: 700;
  letter-spacing: 0.4px;
  white-space: nowrap;
}
.pts-wrap :deep(.pts-zone-label i) {
  width: 8px;
  height: 8px;
  border-radius: 2px;
  display: inline-block;
}
</style>
