<template>
  <div ref="wrapRef" class="factory3d-wrap">
    <canvas ref="canvasRef" class="factory3d-canvas"></canvas>
    <div v-if="loading && !devices.length" class="f3d-overlay">
      <span class="f3d-spinner"></span>
      <span>{{ $t('正在加载 3D 场景…') }}</span>
    </div>
    <div v-else-if="!devices.length" class="f3d-overlay">
      <el-icon :size="24"><Monitor /></el-icon>
      <span>{{ $t('暂无设备数据，等待设备接入') }}</span>
    </div>
    <div v-if="hoverDevice" class="f3d-tip" :style="tipStyle">
      <div class="f3d-tip-name">
        {{ hoverDevice.name }}
        <span v-if="hoverDevice.code" class="f3d-tip-code">{{ hoverDevice.code }}</span>
      </div>
      <div class="f3d-tip-meta">
        <span :class="['f3d-status', hoverDevice.status]">{{ statusText(hoverDevice.status) }}</span>
        <span v-if="hoverDevice.temperature != null">{{ Math.round(hoverDevice.temperature) }}°C</span>
        <span v-if="hoverDevice.speed != null">{{ hoverDevice.speed }}rpm</span>
      </div>
      <div class="f3d-tip-hint">{{ $t('点击查看设备详情') }}</div>
    </div>
    <div v-if="devices.length" class="f3d-controls">
      <button
        type="button"
        class="f3d-ctrl"
        :class="{ on: autoRotate }"
        :title="autoRotate ? $t('暂停自动旋转') : $t('开启自动旋转')"
        :aria-label="autoRotate ? $t('暂停自动旋转') : $t('开启自动旋转')"
        @click="autoRotate = !autoRotate"
      >
        <el-icon><VideoPause v-if="autoRotate" /><VideoPlay v-else /></el-icon>
      </button>
      <button type="button" class="f3d-ctrl" :title="$t('重置视角')" :aria-label="$t('重置视角')" @click="resetView">
        <el-icon><Refresh /></el-icon>
      </button>
    </div>
    <div class="f3d-legend">
      <span class="lg-item"><i class="lg-dot" style="background:#10b981"></i>{{ $t('运行中') }}</span>
      <span class="lg-item"><i class="lg-dot" style="background:#06b6d4"></i>{{ $t('空闲') }}</span>
      <span class="lg-item"><i class="lg-dot" style="background:#ef4444"></i>{{ $t('告警') }}</span>
      <span class="lg-item"><i class="lg-dot" style="background:#f59e0b"></i>{{ $t('维护') }}</span>
      <span class="lg-hint">{{ $t('拖拽旋转 · 滚轮缩放 · 点击设备跳转') }}</span>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, onMounted, onUnmounted, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import * as THREE from 'three'
import { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js'
import { Monitor, Refresh, VideoPause, VideoPlay } from '@element-plus/icons-vue'
import { useThemeStore } from '@/stores/theme'

const props = defineProps<{ devices: any[]; loading?: boolean }>()

const router = useRouter()
const { t } = useI18n()
const themeStore = useThemeStore()

const wrapRef = ref<HTMLElement | null>(null)
const canvasRef = ref<HTMLCanvasElement | null>(null)
const hoverDevice = ref<any>(null)
const tipStyle = ref({ left: '0px', top: '0px' })
const autoRotate = ref(true)

const STATUS_COLOR: Record<string, number> = {
  ONLINE: 0x10b981,
  OFFLINE: 0x06b6d4,
  ALARM: 0xef4444,
  MAINTENANCE: 0xf59e0b,
}

/** 主题化场景配色：中性底 + 品牌蓝线框，去除紫色残留 */
interface ScenePalette {
  fog: number
  gridCenter: number
  grid: number
  gridOpacity: number
  frame: number
  frameOpacity: number
  roof: number
  roofOpacity: number
  belt: number
  beltOpacity: number
  base: number
  baseMetalness: number
}
const scenePalette = (): ScenePalette =>
  themeStore.isDark
    ? {
        fog: 0x0b0c0e,
        gridCenter: 0x3b82f6,
        grid: 0x2b3342,
        gridOpacity: 0.55,
        frame: 0x3b82f6,
        frameOpacity: 0.42,
        roof: 0x3b82f6,
        roofOpacity: 0.07,
        belt: 0x60a5fa,
        beltOpacity: 0.45,
        base: 0x1c1f25,
        baseMetalness: 0.4,
      }
    : {
        fog: 0xf4f5f6,
        gridCenter: 0x3b82f6,
        grid: 0xcbd5e1,
        gridOpacity: 0.65,
        frame: 0x3b82f6,
        frameOpacity: 0.36,
        roof: 0x3b82f6,
        roofOpacity: 0.05,
        belt: 0x3b82f6,
        beltOpacity: 0.38,
        base: 0x94a3b8,
        baseMetalness: 0.15,
      }

let gridHelper: THREE.GridHelper | null = null
let frameMaterial: THREE.LineBasicMaterial | null = null
let roofMaterial: THREE.MeshBasicMaterial | null = null
let beltMaterial: THREE.LineBasicMaterial | null = null

const buildGrid = () => {
  if (!scene) return
  const p = scenePalette()
  if (gridHelper) {
    scene.remove(gridHelper)
    gridHelper.geometry.dispose()
    ;(gridHelper.material as THREE.Material).dispose()
    gridHelper = null
  }
  gridHelper = new THREE.GridHelper(70, 24, p.gridCenter, p.grid)
  ;(gridHelper.material as THREE.Material).transparent = true
  ;(gridHelper.material as THREE.Material).opacity = p.gridOpacity
  scene.add(gridHelper)
}

const statusText = (s: string) =>
  t(({ ONLINE: '运行中', OFFLINE: '空闲', ALARM: '告警', MAINTENANCE: '维护中' } as Record<string, string>)[s] || '未知')

let renderer: THREE.WebGLRenderer | null = null
let scene: THREE.Scene | null = null
let camera: THREE.PerspectiveCamera | null = null
let controls: OrbitControls | null = null
let rafId = 0
let disposed = false

/** 设备方块 mesh 列表（与 devices 对应） */
const deviceMeshes: { mesh: THREE.Group; baseY: number; userData: any }[] = []

const buildScene = () => {
  const wrap = wrapRef.value
  const canvas = canvasRef.value
  if (!wrap || !canvas) return

  const w = wrap.clientWidth
  const h = wrap.clientHeight

  renderer = new THREE.WebGLRenderer({ canvas, antialias: true, alpha: true })
  renderer.setSize(w, h)
  renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2))
  renderer.toneMapping = THREE.ACESFilmicToneMapping

  const p = scenePalette()
  scene = new THREE.Scene()
  scene.fog = new THREE.Fog(p.fog, 45, 130)

  camera = new THREE.PerspectiveCamera(50, w / h, 0.1, 500)
  camera.position.set(26, 21, 26)
  camera.lookAt(0, 0, 0)

  controls = new OrbitControls(camera, renderer.domElement)
  controls.enableDamping = true
  controls.dampingFactor = 0.08
  controls.maxPolarAngle = Math.PI / 2.15
  controls.minDistance = 10
  controls.maxDistance = 70
  controls.target.set(0, 0, 0)
  controls.addEventListener('start', () => {
    lastInteract = performance.now()
  })

  // 地面网格（随主题重建）
  buildGrid()

  // 厂房框架（线框建筑）
  frameMaterial = new THREE.LineBasicMaterial({ color: p.frame, transparent: true, opacity: p.frameOpacity })
  const building = new THREE.LineSegments(
    new THREE.EdgesGeometry(new THREE.BoxGeometry(52, 10, 30)),
    frameMaterial
  )
  building.position.set(0, 5, 0)
  scene.add(building)

  // 厂房玻璃顶棚（半透明面）
  roofMaterial = new THREE.MeshBasicMaterial({ color: p.roof, transparent: true, opacity: p.roofOpacity })
  const roof = new THREE.Mesh(new THREE.BoxGeometry(52, 0.4, 30), roofMaterial)
  roof.position.set(0, 10.4, 0)
  scene.add(roof)

  // 中轴传送带示意线
  beltMaterial = new THREE.LineBasicMaterial({ color: p.belt, transparent: true, opacity: p.beltOpacity })
  const belt = new THREE.Line(
    new THREE.BufferGeometry().setFromPoints([
      new THREE.Vector3(-24, 0.4, 0), new THREE.Vector3(24, 0.4, 0),
    ]),
    beltMaterial
  )
  scene.add(belt)

  // 灯光
  scene.add(new THREE.HemisphereLight(0xffffff, themeStore.isDark ? 0x223344 : 0xdbe3ee, themeStore.isDark ? 1.1 : 1.25))
  const dir = new THREE.DirectionalLight(0xffffff, themeStore.isDark ? 1.6 : 1.3)
  dir.position.set(20, 40, 15)
  scene.add(dir)

  syncDevices()
  window.addEventListener('resize', onResize)
}

/** 为设备生成编号标签（CanvasTexture Sprite） */
const makeLabelSprite = (text: string) => {
  const canvas = document.createElement('canvas')
  const ctx = canvas.getContext('2d')
  if (!ctx) return null
  const dpr = Math.min(window.devicePixelRatio || 1, 2)
  const fontSize = 12
  const font = `600 ${fontSize * dpr}px "SF Mono", Consolas, "Microsoft YaHei", sans-serif`
  ctx.font = font
  const textWidth = ctx.measureText(text).width
  const padX = 8 * dpr
  const height = 22 * dpr
  canvas.width = Math.ceil(textWidth + padX * 2)
  canvas.height = height
  // 调整画布尺寸后上下文状态会重置，需要重新设置
  ctx.font = font
  ctx.textAlign = 'center'
  ctx.textBaseline = 'middle'
  const dark = themeStore.isDark
  const r = 6 * dpr
  const w = canvas.width
  const h = canvas.height
  ctx.beginPath()
  ctx.moveTo(r, 0)
  ctx.lineTo(w - r, 0)
  ctx.quadraticCurveTo(w, 0, w, r)
  ctx.lineTo(w, h - r)
  ctx.quadraticCurveTo(w, h, w - r, h)
  ctx.lineTo(r, h)
  ctx.quadraticCurveTo(0, h, 0, h - r)
  ctx.lineTo(0, r)
  ctx.quadraticCurveTo(0, 0, r, 0)
  ctx.closePath()
  ctx.fillStyle = dark ? 'rgba(19, 20, 23, 0.92)' : 'rgba(255, 255, 255, 0.96)'
  ctx.fill()
  ctx.strokeStyle = dark ? '#383d46' : '#cfd6e0'
  ctx.lineWidth = 1 * dpr
  ctx.stroke()
  ctx.fillStyle = dark ? '#e6e8ec' : '#1f2328'
  ctx.fillText(text, w / 2, h / 2 + 0.5 * dpr)

  const texture = new THREE.CanvasTexture(canvas)
  texture.minFilter = THREE.LinearFilter
  texture.magFilter = THREE.LinearFilter
  texture.generateMipmaps = false
  const material = new THREE.SpriteMaterial({
    map: texture,
    transparent: true,
    depthTest: false,
    depthWrite: false,
  })
  const sprite = new THREE.Sprite(material)
  const worldH = 1.6
  sprite.scale.set(worldH * (canvas.width / canvas.height), worldH, 1)
  sprite.renderOrder = 10
  return sprite
}

const syncDevices = () => {
  if (!scene) return
  // 清掉旧设备
  deviceMeshes.forEach(({ mesh }) => {
    mesh.traverse((o: any) => {
      if (o.geometry) o.geometry.dispose()
      if (o.material) {
        if (o.material.map) o.material.map.dispose()
        o.material.dispose()
      }
    })
    scene!.remove(mesh)
  })
  deviceMeshes.length = 0

  const p = scenePalette()
  const list = props.devices.slice(0, 12)
  const cols = Math.min(4, Math.max(2, Math.ceil(Math.sqrt(list.length))))
  const spacingX = 10
  const spacingZ = 8
  const startX = -((cols - 1) * spacingX) / 2
  const startZ = -((Math.ceil(list.length / cols) - 1) * spacingZ) / 2

  list.forEach((d, i) => {
    const col = i % cols
    const row = Math.floor(i / cols)
    const color = STATUS_COLOR[d.status] ?? 0x64748b

    const group = new THREE.Group()

    // 基座
    const base = new THREE.Mesh(
      new THREE.BoxGeometry(2.6, 0.5, 2.6),
      new THREE.MeshStandardMaterial({ color: p.base, roughness: 0.6, metalness: p.baseMetalness })
    )
    base.position.y = 0.25
    group.add(base)

    // 机身（高度随利用率）
    const util = Math.min(1.2, Math.max(0.35, ((d.speed || 0) / 120) + 0.3))
    const bodyH = 1.6 * util + 0.8
    const body = new THREE.Mesh(
      new THREE.BoxGeometry(1.9, bodyH, 1.9),
      new THREE.MeshStandardMaterial({
        color,
        roughness: 0.35,
        metalness: 0.55,
        emissive: color,
        emissiveIntensity: 0.28,
      })
    )
    body.position.y = 0.5 + bodyH / 2
    group.add(body)

    // 顶部状态灯
    const lamp = new THREE.Mesh(
      new THREE.SphereGeometry(0.28, 12, 12),
      new THREE.MeshBasicMaterial({ color })
    )
    lamp.position.y = 0.5 + bodyH + 0.45
    group.add(lamp)

    // 状态光柱（半透明竖线，静态）
    const beam = new THREE.Mesh(
      new THREE.CylinderGeometry(0.06, 0.06, 7, 6, 1, true),
      new THREE.MeshBasicMaterial({ color, transparent: true, opacity: 0.16 })
    )
    beam.position.y = 4
    group.add(beam)

    // 设备编号标签
    const label = makeLabelSprite(d.deviceCode || d.deviceName || `DEV-${String(i + 1).padStart(2, '0')}`)
    if (label) {
      label.position.y = 0.5 + bodyH + 1.45
      group.add(label)
    }

    group.position.set(startX + col * spacingX, 0, startZ + row * spacingZ)
    group.userData = { device: d, lamp, body, baseY: body.position.y }
    scene!.add(group)
    deviceMeshes.push({ mesh: group, baseY: body.position.y, userData: d })
  })
}

const onResize = () => {
  const wrap = wrapRef.value
  if (!wrap || !renderer || !camera) return
  const w = wrap.clientWidth
  const h = wrap.clientHeight
  camera.aspect = w / h
  camera.updateProjectionMatrix()
  renderer.setSize(w, h)
}

/** 自动旋转 + 告警脉冲 + 数据同步 */
let idleRotate = true
let lastInteract = 0
const animate = (now: number) => {
  if (disposed) return
  rafId = requestAnimationFrame(animate)

  // 交互后暂停自转 5s
  if (performance.now() - lastInteract < 5000) idleRotate = false
  else idleRotate = true

  if (idleRotate && autoRotate.value && scene) {
    scene.rotation.y += 0.0016
  }

  const t = now / 1000
  deviceMeshes.forEach(({ mesh }) => {
    const d = mesh.userData.device
    // 仅告警设备呼吸灯（信息性动效），其余保持静态
    if (d.status === 'ALARM') {
      const pulse = 1 + Math.sin(t * 5) * 0.1
      mesh.userData.lamp.scale.setScalar(pulse)
      ;(mesh.userData.lamp.material as THREE.MeshBasicMaterial).opacity = 0.55 + Math.sin(t * 5) * 0.35
    }
  })

  if (controls && renderer && scene && camera) {
    controls.update()
    renderer.render(scene, camera)
  }
}

/* ===== 拾取交互 ===== */
const raycaster = new THREE.Raycaster()
const pointer = new THREE.Vector2()

const onPointerMove = (e: MouseEvent) => {
  if (!renderer || !scene || !camera) return
  const rect = renderer.domElement.getBoundingClientRect()
  pointer.x = ((e.clientX - rect.left) / rect.width) * 2 - 1
  pointer.y = -((e.clientY - rect.top) / rect.height) * 2 + 1
  raycaster.setFromCamera(pointer, camera)
  const hits = raycaster.intersectObjects(
    deviceMeshes.map((m) => m.mesh),
    true
  )
  const entry = hits.length ? deviceMeshes.find((m) => findRoot(hits[0].object) === m.mesh) : null

  if (entry) {
    const d = entry.userData
    hoverDevice.value = {
      name: d.deviceName || d.deviceCode || t('设备'),
      code: d.deviceCode || d.code || '',
      status: d.status,
      temperature: d.temperature,
      speed: d.speed,
    }
    tipStyle.value = {
      left: `${e.clientX - rect.left + 14}px`,
      top: `${e.clientY - rect.top - 10}px`,
    }
  } else {
    hoverDevice.value = null
  }
}

const resetView = () => {
  if (!camera || !controls || !scene) return
  camera.position.set(26, 21, 26)
  controls.target.set(0, 0, 0)
  scene.rotation.y = 0
  controls.update()
  lastInteract = performance.now()
}

/** 沿父级链找设备 Group 根节点 */
const findRoot = (obj: THREE.Object3D): THREE.Object3D | null => {
  let cur: THREE.Object3D | null = obj
  while (cur) {
    const entry = deviceMeshes.find((m) => m.mesh === cur)
    if (entry) return entry.mesh
    cur = cur.parent
  }
  return null
}

const onClick = (e: MouseEvent) => {
  if (!renderer || !scene || !camera) return
  const rect = renderer.domElement.getBoundingClientRect()
  pointer.x = ((e.clientX - rect.left) / rect.width) * 2 - 1
  pointer.y = -((e.clientY - rect.top) / rect.height) * 2 + 1
  raycaster.setFromCamera(pointer, camera)
  const hits = raycaster.intersectObjects(
    deviceMeshes.map((m) => m.mesh),
    true
  )
  for (const h of hits) {
    const root = findRoot(h.object)
    const entry = root ? deviceMeshes.find((m) => m.mesh === root) : null
    if (entry) {
      const d = entry.userData
      router.push({ path: '/device', query: { device: d.deviceCode || d.deviceName } })
      return
    }
  }
}

let themeWatcher: (() => void) | null = null
let deviceWatcher: (() => void) | null = null

onMounted(() => {
  buildScene()
  const canvas = canvasRef.value
  if (canvas) {
    canvas.addEventListener('pointermove', onPointerMove)
    canvas.addEventListener('click', onClick)
  }
  // 设备数据实时同步（WS 推送驱动）
  deviceWatcher = watch(
    () => props.devices,
    () => syncDevices(),
    { deep: true }
  )
  // 网格/框架/设备配色随主题切换
  const applySceneTheme = () => {
    if (!scene) return
    const p = scenePalette()
    scene.fog = new THREE.Fog(p.fog, 45, 130)
    buildGrid()
    if (frameMaterial) {
      frameMaterial.color.set(p.frame)
      frameMaterial.opacity = p.frameOpacity
    }
    if (roofMaterial) {
      roofMaterial.color.set(p.roof)
      roofMaterial.opacity = p.roofOpacity
    }
    if (beltMaterial) {
      beltMaterial.color.set(p.belt)
      beltMaterial.opacity = p.beltOpacity
    }
    syncDevices()
  }
  themeWatcher = watch(
    () => themeStore.isDark,
    () => applySceneTheme()
  )
  animate(0)
})

onUnmounted(() => {
  disposed = true
  cancelAnimationFrame(rafId)
  window.removeEventListener('resize', onResize)
  const canvas = canvasRef.value
  if (canvas) {
    canvas.removeEventListener('pointermove', onPointerMove)
    canvas.removeEventListener('click', onClick)
  }
  themeWatcher?.()
  deviceWatcher?.()
  controls?.dispose()
  renderer?.dispose()
  scene = null
  renderer = null
})
</script>

<style scoped>
.factory3d-wrap {
  position: relative;
  width: 100%;
  height: 100%;
  min-height: 140px;
  border-radius: var(--radius-lg);
  overflow: hidden;
  background:
    radial-gradient(ellipse at 50% 100%, rgba(59, 130, 246, 0.1), transparent 62%),
    var(--bg-input);
  border: 1px solid var(--border-light);
  cursor: grab;
}
.factory3d-wrap:active { cursor: grabbing; }
.factory3d-canvas { display: block; width: 100%; height: 100%; }

.f3d-overlay {
  position: absolute;
  inset: 0;
  z-index: 4;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 16px;
  font-size: 12px;
  color: var(--text-tertiary);
  pointer-events: none;
  text-align: center;
}
.f3d-overlay .el-icon { color: var(--text-muted); }
.f3d-spinner {
  width: 22px;
  height: 22px;
  border-radius: 50%;
  border: 2px solid var(--border-color);
  border-top-color: var(--accent);
  animation: f3d-spin 0.8s linear infinite;
}
@keyframes f3d-spin {
  to { transform: rotate(360deg); }
}

.f3d-tip {
  position: absolute;
  z-index: 10;
  pointer-events: none;
  background: var(--bg-card);
  border: 1px solid var(--accent);
  border-radius: 10px;
  padding: 8px 12px;
  box-shadow: var(--shadow-lg);
  transform: translate(-50%, -110%);
  white-space: nowrap;
}
.f3d-tip-name {
  display: flex;
  align-items: baseline;
  gap: 6px;
  font-size: 13px;
  font-weight: 600;
  color: var(--text-primary);
  margin-bottom: 4px;
}
.f3d-tip-code {
  font-size: 10.5px;
  font-weight: 500;
  font-family: Consolas, monospace;
  color: var(--text-tertiary);
}

.f3d-controls {
  position: absolute;
  top: 12px;
  right: 12px;
  z-index: 5;
  display: flex;
  gap: 6px;
}
.f3d-ctrl {
  width: 28px;
  height: 28px;
  padding: 0;
  border-radius: 9px;
  display: flex;
  align-items: center;
  justify-content: center;
  border: 1px solid var(--border-light);
  background: var(--bg-card);
  color: var(--text-tertiary);
  cursor: pointer;
  box-shadow: var(--shadow-sm);
  transition: color 0.16s ease, border-color 0.16s ease, background 0.16s ease;
}
.f3d-ctrl:hover {
  color: var(--accent);
  border-color: var(--accent);
  background: var(--bg-hover);
}
.f3d-ctrl.on { color: var(--accent); }
.f3d-ctrl .el-icon { font-size: 13px; }
.f3d-tip-meta {
  display: flex;
  gap: 10px;
  font-size: 11px;
  color: var(--text-secondary);
}
.f3d-status {
  font-weight: 600;
}
.f3d-status.ONLINE { color: var(--success); }
.f3d-status.OFFLINE { color: var(--info); }
.f3d-status.ALARM { color: var(--danger); }
.f3d-status.MAINTENANCE { color: var(--warning); }
.f3d-tip-hint {
  margin-top: 4px;
  font-size: 10px;
  color: var(--text-muted);
}

.f3d-legend {
  position: absolute;
  left: 12px;
  bottom: 10px;
  z-index: 3;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px 12px;
  width: fit-content;
  max-width: calc(100% - 24px);
  padding: 5px 11px;
  border-radius: 10px;
  background: var(--bg-card);
  border: 1px solid var(--border-color);
  box-shadow: var(--shadow-sm);
  font-size: 11px;
  font-weight: 500;
  color: var(--text-secondary);
  pointer-events: none;
  line-height: 1.5;
}
.lg-item {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  white-space: nowrap;
}
.lg-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  flex-shrink: 0;
}
.lg-hint {
  opacity: 1;
  margin-left: 2px;
  color: var(--text-tertiary);
  font-weight: 400;
}
html.light .lg-hint { color: var(--text-tertiary); }
</style>
