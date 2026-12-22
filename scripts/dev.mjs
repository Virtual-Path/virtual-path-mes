#!/usr/bin/env node
/**
 * Virtual Path MES - 本地开发一键启动器
 * ------------------------------------------------------------
 * 零第三方依赖、跨平台（Windows / macOS / Linux），面向开源协作：
 *   - npm run dev         一键启动基础设施 + 全部后端 + AI + 设备网关 + 前端
 *   - npm run dev:status  查看服务状态与健康检查
 *   - npm run dev:logs    查看/跟踪日志
 *   - npm run dev:stop    停止应用进程（保留 Docker 基础设施）
 *   - npm run dev:down    停止应用并关闭基础设施容器
 *   - npm run dev:doctor  检查本机环境与端口占用
 *
 * 设计约定：
 *   - 密钥只从环境变量 / 根目录 .env 读取；首次可自动生成仅用于本地开发的随机密钥
 *   - .env 永远不被提交（见 .gitignore）；日志写 logs/dev/，PID 写 var/dev/
 *   - 进程以独立后台方式启动，日志重定向到文件；退出不会带走服务
 *
 * License: MIT (see LICENSE)
 */

import fs from 'node:fs'
import path from 'node:path'
import net from 'node:net'
import http from 'node:http'
import crypto from 'node:crypto'
import { spawn, spawnSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const IS_WIN = process.platform === 'win32'
const LOG_DIR = path.join(ROOT, 'logs', 'dev')
const STATE_DIR = path.join(ROOT, 'var', 'dev')
const STATE_FILE = path.join(STATE_DIR, 'state.json')
const ENV_FILE = path.join(ROOT, '.env')
const ENV_EXAMPLE_FILE = path.join(ROOT, '.env.example')
const COMPOSE_REL = 'docker-compose.yml'
const FRONTEND_DIR = path.join(ROOT, 'mes-frontend')
const AI_DIR = path.join(ROOT, 'mes-ai-service')
const DOTNET_DIR = path.join(ROOT, 'mes-device-gateway', 'src', 'MesDeviceGateway')
const SQL_DIR = path.join(ROOT, 'sql')
const MYSQL_CONTAINER = 'mes-mysql'
const PY_DEFAULT_PORT = 8087
const AI_HEALTH_PATH = '/api/v1/health'
const GATEWAY_HEALTH_PORT = 5000
const DEFAULT_FRONTEND_PORT = 3000
const DEFAULT_TIMEOUT_SEC = 120
const INFRA_TIMEOUT_SEC = 240

// ============================================================
// 终端输出
// ============================================================
const USE_COLOR = Boolean(process.stdout.isTTY) && !process.env.NO_COLOR
const paint = (code, text) => (USE_COLOR ? `\x1b[${code}m${text}\x1b[0m` : text)
const C = {
  bold: (s) => paint('1', s),
  dim: (s) => paint('2', s),
  red: (s) => paint('31', s),
  green: (s) => paint('32', s),
  yellow: (s) => paint('33', s),
  cyan: (s) => paint('36', s),
  blue: (s) => paint('34', s),
}
const TAG = {
  ok: C.green('[ok]'),
  info: C.cyan('[..]'),
  warn: C.yellow('[!]'),
  err: C.red('[x]'),
}
const info = (msg) => console.log(`${TAG.info} ${msg}`)
const ok = (msg) => console.log(`${TAG.ok} ${msg}`)
const warn = (msg) => console.log(`${TAG.warn} ${msg}`)
const fail = (msg) => console.error(`${TAG.err} ${msg}`)
const section = (msg) => console.log(`\n${C.bold(C.cyan('▸ ' + msg))}`)
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))
const rel = (p) => path.relative(ROOT, p).split(path.sep).join('/')

// ============================================================
// 服务清单（与 docs/DEVELOPMENT.md 的端口表保持一致）
// ============================================================
const JAVA_SERVICES = [
  { id: 'mes-auth', module: 'mes-auth', label: '认证服务', port: 8081 },
  { id: 'mes-workorder', module: 'mes-workorder', label: '工单服务', port: 8082 },
  { id: 'mes-process', module: 'mes-process', label: '工艺服务', port: 8083 },
  { id: 'mes-quality', module: 'mes-quality', label: '质量服务', port: 8084 },
  { id: 'mes-dashboard', module: 'mes-dashboard', label: '看板服务', port: 8085 },
  { id: 'mes-gateway', module: 'mes-gateway', label: 'API 网关', port: 9090 },
]

const INFRA_CONTAINERS = [
  { name: 'mes-mysql', service: 'mysql', label: 'MySQL', hasHealth: true },
  { name: 'mes-redis', service: 'redis', label: 'Redis', hasHealth: true },
  { name: 'mes-influxdb', service: 'influxdb', label: 'InfluxDB', hasHealth: true },
  { name: 'mes-zookeeper', service: 'zookeeper', label: 'Zookeeper', hasHealth: true },
  { name: 'mes-kafka', service: 'kafka', label: 'Kafka', hasHealth: true },
  { name: 'mes-emqx', service: 'emqx', label: 'EMQX', hasHealth: true },
]

const LOG_SERVICE_ALIASES = {
  auth: 'mes-auth',
  'mes-auth': 'mes-auth',
  workorder: 'mes-workorder',
  'mes-workorder': 'mes-workorder',
  process: 'mes-process',
  'mes-process': 'mes-process',
  quality: 'mes-quality',
  'mes-quality': 'mes-quality',
  dashboard: 'mes-dashboard',
  'mes-dashboard': 'mes-dashboard',
  gateway: 'mes-gateway',
  'mes-gateway': 'mes-gateway',
  ai: 'ai',
  'device-gateway': 'device-gateway',
  'dotnet-gateway': 'device-gateway',
  frontend: 'frontend',
  web: 'frontend',
}

const ALL_APP_SERVICE_IDS = [
  ...JAVA_SERVICES.map((s) => s.id),
  'ai',
  'device-gateway',
  'frontend',
]

// ============================================================
// 环境变量：.env 读写 / 校验 / 初始化
// ============================================================
const REQUIRED_ENV = [
  { key: 'JWT_SECRET', hint: '长度 >= 32 字符', valid: (v) => Boolean(v) && v.length >= 32 },
  { key: 'MYSQL_ROOT_PASSWORD', hint: '非空', valid: (v) => Boolean(v) },
  { key: 'REDIS_PASSWORD', hint: '非空', valid: (v) => Boolean(v) },
  { key: 'INFLUXDB_ADMIN_PASSWORD', hint: '非空', valid: (v) => Boolean(v) },
  { key: 'INFLUXDB_TOKEN', hint: '非空', valid: (v) => Boolean(v) },
  { key: 'EMQX_DEFAULT_PASSWORD', hint: '非空', valid: (v) => Boolean(v) },
  { key: 'MQTT_GATEWAY_PASSWORD', hint: '非空', valid: (v) => Boolean(v) },
  { key: 'MQTT_DEVICE_PASSWORD', hint: '非空', valid: (v) => Boolean(v) },
]

function unquote(value) {
  const v = String(value || '').trim()
  if ((v.startsWith('"') && v.endsWith('"')) || (v.startsWith("'") && v.endsWith("'"))) {
    return v.slice(1, -1)
  }
  return v
}

function parseEnvContent(content) {
  const map = {}
  for (const rawLine of content.replace(/^\uFEFF/, '').split(/\r?\n/)) {
    const line = rawLine.trim()
    if (!line || line.startsWith('#')) continue
    const m = line.match(/^(?:export\s+)?([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*)$/)
    if (!m) continue
    map[m[1]] = unquote(m[2])
  }
  return map
}

function readEnvFile(file = ENV_FILE) {
  if (!fs.existsSync(file)) return {}
  return parseEnvContent(fs.readFileSync(file, 'utf8'))
}

function generateSecret(key) {
  // base64url 无特殊字符，避免在 .env / shell / compose 中触发转义问题
  return key === 'JWT_SECRET'
    ? crypto.randomBytes(48).toString('base64url')
    : crypto.randomBytes(24).toString('base64url')
}

function localRunDefaults(rootPassword) {
  return [
    ['MYSQL_HOST', 'localhost'],
    ['MYSQL_PORT', '3306'],
    ['MYSQL_USERNAME', 'root'],
    ['MYSQL_PASSWORD', rootPassword],
    ['MYSQL_DATABASE', 'mes_db'],
    ['REDIS_HOST', 'localhost'],
    ['REDIS_PORT', '6379'],
    ['REDIS_DB', '0'],
    ['KAFKA_BOOTSTRAP_SERVERS', 'localhost:9092'],
    ['INFLUXDB_URL', 'http://localhost:8086'],
    ['INFLUXDB_ORG', 'mes'],
    ['INFLUXDB_BUCKET', 'mes_metrics'],
    ['JWT_EXPIRATION', '86400000'],
    ['CORS_ALLOWED_ORIGINS', 'http://localhost:3000,http://localhost:5173,http://127.0.0.1:3000,http://127.0.0.1:5173'],
    ['LOG_LEVEL', 'INFO'],
  ]
}

function writeFileSecure(file, content) {
  fs.mkdirSync(path.dirname(file), { recursive: true })
  fs.writeFileSync(file, content, 'utf8')
  if (!IS_WIN) {
    try { fs.chmodSync(file, 0o600) } catch { /* 忽略权限设置失败 */ }
  }
}

/** 根据 .env.example 生成全新 .env：自动填充必填随机密钥 + 本地直跑默认项 */
function createFreshEnvFile() {
  if (!fs.existsSync(ENV_EXAMPLE_FILE)) {
    throw new Error('未找到 .env.example，无法生成 .env')
  }
  const generated = []
  const seenKeys = new Set()
  const out = []
  const templateLines = fs.readFileSync(ENV_EXAMPLE_FILE, 'utf8').replace(/^\uFEFF/, '').replace(/\r\n/g, '\n').split('\n')

  for (const line of templateLines) {
    const m = line.match(/^([A-Z0-9_]+)=(.*)$/)
    if (!m) { out.push(line); continue }
    const key = m[1]
    seenKeys.add(key)
    const req = REQUIRED_ENV.find((r) => r.key === key)
    if (req && !req.valid(unquote(m[2]))) {
      out.push(`${key}=${generateSecret(key)}`)
      generated.push(key)
    } else {
      out.push(line)
    }
  }
  for (const req of REQUIRED_ENV) {
    if (!seenKeys.has(req.key)) {
      out.push(`${req.key}=${generateSecret(req.key)}`)
      seenKeys.add(req.key)
      generated.push(req.key)
    }
  }
  const envMap = parseEnvContent(out.join('\n'))
  const defaults = localRunDefaults(envMap.MYSQL_ROOT_PASSWORD || '')
    .filter(([k]) => !seenKeys.has(k))
  if (defaults.length) {
    out.push('', '# ===== 本地直跑默认项（由 scripts/dev.mjs 生成，可自行调整） =====')
    for (const [k, v] of defaults) out.push(`${k}=${v}`)
  }
  const content = out.join('\n').replace(/\n+$/, '') + '\n'
  writeFileSecure(ENV_FILE, content)
  return { generated, added: defaults.map(([k]) => k) }
}

/** 修复已有 .env：只补齐缺失/为空/不合法的必填项，不覆盖任何已有值 */
function repairEnvFile() {
  const original = fs.readFileSync(ENV_FILE, 'utf8').replace(/^\uFEFF/, '').replace(/\r\n/g, '\n')
  const lines = original.split('\n')
  const generated = []
  const added = []
  const active = parseEnvContent(original)
  const keyLineIndex = new Map()
  lines.forEach((line, idx) => {
    const m = line.match(/^([A-Z0-9_]+)=/)
    if (m) keyLineIndex.set(m[1], idx)
  })

  const setKey = (key, value, countAsGenerated) => {
    if (keyLineIndex.has(key)) {
      lines[keyLineIndex.get(key)] = `${key}=${value}`
    } else {
      lines.push(`${key}=${value}`)
      keyLineIndex.set(key, lines.length - 1)
    }
    active[key] = value
    if (countAsGenerated) generated.push(key)
    else added.push(key)
  }

  for (const req of REQUIRED_ENV) {
    if (req.valid(active[req.key])) continue
    // 若已有本地连接密码 MYSQL_PASSWORD，则让 root 口令与其保持一致，避免互相覆盖
    if (req.key === 'MYSQL_ROOT_PASSWORD' && active.MYSQL_PASSWORD) {
      setKey(req.key, active.MYSQL_PASSWORD, true)
    } else {
      setKey(req.key, generateSecret(req.key), true)
    }
  }
  const rootPass = active.MYSQL_ROOT_PASSWORD || ''
  if (!active.MYSQL_PASSWORD) setKey('MYSQL_PASSWORD', rootPass, false)
  for (const [k, v] of localRunDefaults(rootPass)) {
    if (!(k in active) || !active[k]) setKey(k, k === 'MYSQL_PASSWORD' ? rootPass : v, false)
  }
  const changed = generated.length > 0 || added.length > 0
  if (changed) writeFileSecure(ENV_FILE, lines.join('\n').replace(/\n+$/, '') + '\n')
  return { generated, added, changed }
}

/** 合并 .env 与进程环境变量，并补齐本地直跑所需的默认值 */
function buildRuntimeEnv() {
  const env = { ...readEnvFile() }
  for (const [k, v] of Object.entries(process.env)) {
    if (v !== undefined) env[k] = v
  }
  const d = (key, value) => {
    if (env[key] === undefined || env[key] === '') env[key] = value
  }
  d('MYSQL_HOST', 'localhost')
  d('MYSQL_PORT', '3306')
  d('MYSQL_USERNAME', 'root')
  d('MYSQL_DATABASE', 'mes_db')
  d('MYSQL_PASSWORD', env.MYSQL_ROOT_PASSWORD || '')
  d('REDIS_HOST', 'localhost')
  d('REDIS_PORT', '6379')
  d('REDIS_DB', '0')
  d('KAFKA_BOOTSTRAP_SERVERS', 'localhost:9092')
  d('INFLUXDB_URL', 'http://localhost:8086')
  d('INFLUXDB_ORG', 'mes')
  d('INFLUXDB_BUCKET', 'mes_metrics')
  d('JWT_EXPIRATION', '86400000')
  d('LOG_LEVEL', 'INFO')
  d('AI_HOST', '127.0.0.1')
  d('AI_PORT', String(PY_DEFAULT_PORT))
  d('CORS_ALLOWED_ORIGINS', 'http://localhost:3000,http://localhost:5173,http://127.0.0.1:3000,http://127.0.0.1:5173')
  // 网关路由 & AI Agent 工具调用使用同一组内部地址
  d('MES_AUTH_URI', 'http://localhost:8081')
  d('MES_WORKORDER_URI', 'http://localhost:8082')
  d('MES_PROCESS_URI', 'http://localhost:8083')
  d('MES_QUALITY_URI', 'http://localhost:8084')
  d('MES_DASHBOARD_URI', 'http://localhost:8085')
  d('MES_DASHBOARD_WS_URI', 'ws://localhost:8085')
  d('MES_AI_URI', `http://localhost:${PY_DEFAULT_PORT}`)
  d('MES_AUTH_URL', 'http://localhost:8081')
  d('MES_WORKORDER_URL', 'http://localhost:8082')
  d('MES_PROCESS_URL', 'http://localhost:8083')
  d('MES_QUALITY_URL', 'http://localhost:8084')
  d('MES_DASHBOARD_URL', 'http://localhost:8085')
  // .NET 设备网关（ASP.NET Core 环境变量双下划线覆盖 appsettings.json）
  d('Gateway__MqttServer', 'localhost')
  d('Gateway__MqttPort', '1883')
  d('Gateway__KafkaBootstrapServers', env.KAFKA_BOOTSTRAP_SERVERS)
  d('Gateway__RedisServer', env.REDIS_HOST)
  d('Gateway__RedisPort', env.REDIS_PORT)
  d('Gateway__RedisPassword', env.REDIS_PASSWORD || '')
  d('Gateway__HealthPort', String(GATEWAY_HEALTH_PORT))
  d('Gateway__MqttUsername', 'mes-gateway')
  if (!env.Gateway__MqttPassword) env.Gateway__MqttPassword = env.MQTT_GATEWAY_PASSWORD || ''
  // 本地直跑不使用容器 profile；存在时会导致连接容器主机名
  delete env.SPRING_PROFILES_ACTIVE
  return env
}

function validateRuntimeEnv(env) {
  const errors = []
  for (const req of REQUIRED_ENV) {
    const value = env[req.key]
    if (!req.valid(value)) errors.push(`${req.key}（${req.hint}）`)
  }
  return errors
}

function ensureEnvLoaded({ autoCreate = true } = {}) {
  if (!fs.existsSync(ENV_FILE)) {
    if (!autoCreate) {
      return buildRuntimeEnv()
    }
    const { generated } = createFreshEnvFile()
    info(`未找到 .env，已从 .env.example 生成（自动填充 ${generated.length} 项随机本地密钥：${generated.join(', ')}）`)
    info('.env 已被 .gitignore 忽略；生产环境请使用独立的密钥管理方式')
  }
  const env = buildRuntimeEnv()
  const errors = validateRuntimeEnv(env)
  if (errors.length) {
    throw new Error(`.env 配置不完整：${errors.join('；')}。请执行 npm run dev:init 自动补齐，或参考 .env.example 手动填写。`)
  }
  return env
}

// ============================================================
// 进程 / 端口 / HTTP 工具
// ============================================================
function isAlive(pid) {
  if (!pid || Number.isNaN(Number(pid))) return false
  try {
    process.kill(Number(pid), 0)
    return true
  } catch (err) {
    return err.code === 'EPERM'
  }
}

function killTree(pid) {
  if (!isAlive(pid)) return false
  if (IS_WIN) {
    spawnSync('taskkill', ['/PID', String(pid), '/T', '/F'], { stdio: 'ignore', windowsHide: true })
  } else {
    try {
      process.kill(-pid, 'SIGTERM')
    } catch {
      try { process.kill(pid, 'SIGTERM') } catch { /* 进程可能已退出 */ }
    }
  }
  return true
}

function forceKillTree(pid) {
  if (!isAlive(pid)) return
  if (IS_WIN) {
    spawnSync('taskkill', ['/PID', String(pid), '/T', '/F'], { stdio: 'ignore', windowsHide: true })
  } else {
    try { process.kill(-pid, 'SIGKILL') } catch {
      try { process.kill(pid, 'SIGKILL') } catch { /* ignore */ }
    }
  }
}

function isPortBusyOnHost(port, host) {
  return new Promise((resolve) => {
    const socket = net.connect({ port, host })
    socket.setTimeout(700)
    const done = (busy) => { socket.destroy(); resolve(busy) }
    socket.once('connect', () => done(true))
    socket.once('timeout', () => done(false))
    socket.once('error', () => done(false))
  })
}

/** 同时探测 IPv4/IPv6 回环：避免 localhost 被另一进程（如仅监听 ::1 的服务）占用而误判空闲 */
async function isPortBusy(port, host = '127.0.0.1') {
  if (host !== '127.0.0.1') return isPortBusyOnHost(port, host)
  const [v4, v6] = await Promise.all([
    isPortBusyOnHost(port, '127.0.0.1'),
    isPortBusyOnHost(port, '::1'),
  ])
  return v4 || v6
}

async function findFreePort(start, end = start + 30) {
  for (let port = start; port <= end; port += 1) {
    // eslint-disable-next-line no-await-in-loop
    if (!(await isPortBusy(port))) return port
  }
  return null
}

function httpRequest(url, { timeout = 2000, method = 'GET' } = {}) {
  return new Promise((resolve, reject) => {
    const req = http.request(url, { method }, (res) => {
      let body = ''
      res.setEncoding('utf8')
      res.on('data', (chunk) => { if (body.length < 8192) body += chunk })
      res.on('end', () => resolve({ status: res.statusCode || 0, body }))
    })
    req.setTimeout(timeout, () => req.destroy(new Error('timeout')))
    req.on('error', reject)
    req.end()
  })
}

async function checkHealth(url, timeout = 1500) {
  try {
    const res = await httpRequest(url, { timeout })
    return res.status >= 200 && res.status < 300
  } catch {
    return false
  }
}

function runCapture(cmd, args, { cwd = ROOT, env, timeout = 15000, shell = false } = {}) {
  return spawnSync(cmd, args, {
    cwd,
    env,
    encoding: 'utf8',
    timeout,
    shell,
    windowsHide: true,
  })
}

function runInherit(cmd, args, { cwd = ROOT, env, shell = false } = {}) {
  const res = spawnSync(cmd, args, {
    cwd,
    env: env || process.env,
    stdio: 'inherit',
    shell,
    windowsHide: false,
  })
  if (res.error) {
    res.failMessage = `${res.error.code || 'spawn-error'}: ${res.error.message} (ComSpec=${(env || process.env).ComSpec || 'missing'})`
  } else if (res.status !== 0) {
    res.failMessage = `退出码 ${res.status}${res.signal ? ` / 信号 ${res.signal}` : ''}`
  }
  return res
}

function runNpm(args, { cwd = ROOT, env, capture = false } = {}) {
  const stdio = capture ? 'pipe' : 'inherit'
  const npmExec = process.env.npm_execpath
  if (npmExec && fs.existsSync(npmExec)) {
    return spawnSync(process.execPath, [npmExec, ...args], {
      cwd,
      env: env || process.env,
      stdio,
      encoding: 'utf8',
      windowsHide: true,
    })
  }
  return spawnSync(IS_WIN ? 'npm.cmd' : 'npm', args, {
    cwd,
    env: env || process.env,
    stdio,
    encoding: 'utf8',
    shell: IS_WIN,
    windowsHide: true,
  })
}

function commandAvailable(cmd, args = ['--version'], { shell = false } = {}) {
  const res = runCapture(cmd, args, { shell, timeout: 8000 })
  return res.error === undefined && res.status === 0
}

function majorVersion(versionText) {
  const m = String(versionText).match(/(\d+)(?:\.(\d+))?/)
  if (!m) return NaN
  return Number(m[1]) === 1 && m[2] !== undefined ? Number(m[2]) : Number(m[1])
}

// ============================================================
// 状态文件（var/dev/state.json）
// ============================================================
function loadState() {
  try {
    const parsed = JSON.parse(fs.readFileSync(STATE_FILE, 'utf8'))
    if (!parsed || typeof parsed !== 'object') return { services: {} }
    if (!parsed.services) parsed.services = {}
    return parsed
  } catch {
    return { services: {} }
  }
}

function saveState(state) {
  fs.mkdirSync(STATE_DIR, { recursive: true })
  const tmp = `${STATE_FILE}.tmp`
  fs.writeFileSync(tmp, JSON.stringify(state, null, 2) + '\n', 'utf8')
  fs.renameSync(tmp, STATE_FILE)
}

function logFileFor(id) {
  return path.join(LOG_DIR, `${id}.log`)
}

function readLastLines(file, lines = 20, maxBytes = 64 * 1024) {
  try {
    const st = fs.statSync(file)
    const size = Math.min(st.size, maxBytes)
    const fd = fs.openSync(file, 'r')
    const buf = Buffer.alloc(size)
    fs.readSync(fd, buf, 0, size, st.size - size)
    fs.closeSync(fd)
    const text = buf.toString('utf8').replace(/\r/g, '')
    const arr = text.split('\n').filter((l) => l.length > 0)
    return arr.slice(-lines)
  } catch {
    return []
  }
}

function tailLog(file, lines = 25) {
  const text = readLastLines(file, lines).join('\n')
  return text ? text : '(暂无日志输出)'
}

// ============================================================
// 后台进程启动与等待
// ============================================================
function spawnDetached(service, { cwd, env, logFile }) {
  fs.mkdirSync(path.dirname(logFile), { recursive: true })
  const fd = fs.openSync(logFile, 'w')
  let child
  try {
    child = spawn(service.cmd, service.args, {
      cwd,
      env,
      detached: true,
      stdio: ['ignore', fd, fd],
      windowsHide: true,
    })
  } finally {
    fs.closeSync(fd)
  }
  child.on('error', () => { /* 由健康检查阶段报告 */ })
  child.unref()
  if (!child.pid) {
    throw new Error(`${service.label} 启动失败（无法创建进程），请检查命令：${service.cmd}`)
  }
  return child.pid
}

async function waitForServices(entries, timeoutMs) {
  if (!entries.length) return
  section('等待应用服务就绪')
  const pending = entries.slice()
  const startedAt = Date.now()
  while (pending.length > 0) {
    for (let i = pending.length - 1; i >= 0; i -= 1) {
      const svc = pending[i]
      if (!isAlive(svc.pid)) {
        throw new Error(
          `${svc.label} (${svc.id}) 进程已退出，请查看日志 ${rel(svc.log)}\n${tailLog(svc.log, 25)}`
        )
      }
      // eslint-disable-next-line no-await-in-loop
      if (await checkHealth(svc.healthUrl)) {
        console.log(`  ${TAG.ok} ${svc.label} (${svc.id}) 就绪 -> ${svc.url}`)
        pending.splice(i, 1)
      }
    }
    if (!pending.length) break
    if (Date.now() - startedAt > timeoutMs) {
      const names = pending.map((s) => `${s.label}(${s.id})`).join('、')
      const first = pending[0]
      throw new Error(
        `等待服务就绪超时（${Math.round(timeoutMs / 1000)}s）：${names}\n` +
        `请查看日志 ${rel(first.log)}\n${tailLog(first.log, 25)}`
      )
    }
    // eslint-disable-next-line no-await-in-loop
    await sleep(400)
  }
}

// ============================================================
// Docker 基础设施
// ============================================================
const COMPOSE_BASE_ARGS = ['compose', '-f', COMPOSE_REL]

function dockerCompose(args, { env, inherit = false } = {}) {
  const fullArgs = [...COMPOSE_BASE_ARGS, ...args]
  return inherit
    ? runInherit('docker', fullArgs, { cwd: ROOT, env })
    : runCapture('docker', fullArgs, { cwd: ROOT, env })
}

function containerStatus(name, env) {
  const res = runCapture('docker', [
    'inspect',
    '-f',
    '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}',
    name,
  ], { env, timeout: 8000 })
  if (res.status !== 0) return null
  return res.stdout.trim()
}

async function waitForInfra(env, timeoutMs) {
  section('等待基础设施就绪')
  const pending = INFRA_CONTAINERS.slice()
  const startedAt = Date.now()
  const lastStatus = new Map()
  while (pending.length > 0) {
    for (let i = pending.length - 1; i >= 0; i -= 1) {
      const c = pending[i]
      const status = containerStatus(c.name, env)
      lastStatus.set(c.name, status || 'missing')
      const ready = c.hasHealth ? status === 'healthy' : status === 'running'
      if (ready) {
        console.log(`  ${TAG.ok} ${c.label} (${c.name}) ${status}`)
        pending.splice(i, 1)
      }
    }
    if (!pending.length) break
    if (Date.now() - startedAt > timeoutMs) {
      const names = pending
        .map((c) => `${c.label}(${c.name}: ${lastStatus.get(c.name) || 'unknown'})`)
        .join('、')
      const first = pending[0]
      const logs = dockerCompose(['logs', '--tail', '30', first.service], { env })
      throw new Error(
        `基础设施启动超时（${Math.round(timeoutMs / 1000)}s）：${names}\n` +
        `可运行 docker compose -f ${COMPOSE_REL} logs ${first.service} 查看详情\n${(logs.stderr || logs.stdout || '').trim()}`
      )
    }
    // eslint-disable-next-line no-await-in-loop
    await sleep(1000)
  }
}

async function startInfra(env, timeoutMs) {
  const infoRes = runCapture('docker', ['info'], { env, timeout: 10000 })
  if (infoRes.status !== 0) {
    throw new Error('Docker daemon 不可用，请先启动 Docker Desktop / Docker 服务；或使用 --no-infra 跳过基础设施。')
  }
  section('启动基础设施（Docker Compose：MySQL / Redis / InfluxDB / Kafka / EMQX）')
  const res = dockerCompose(['up', '-d'], { env, inherit: true })
  if (res.status !== 0) {
    throw new Error(`docker compose up -d 失败，请查看上方输出或运行 npm run dev:doctor 检查环境`)
  }
  await waitForInfra(env, timeoutMs)
}

function stopInfra(env, { volumes = false } = {}) {
  section('关闭基础设施容器')
  const args = ['down']
  if (volumes) args.push('--volumes')
  const res = dockerCompose(args, { env, inherit: true })
  if (res.status !== 0) warn('docker compose down 执行失败，请检查 Docker 状态')
}

// ============================================================
// 数据库初始化 / 迁移
// ============================================================
function mysqlDockerArgs(env, extra = []) {
  return [
    'exec', '-i', MYSQL_CONTAINER,
    'mysql', '-uroot', `-p${env.MYSQL_ROOT_PASSWORD || ''}`,
    '--default-character-set=utf8mb4', ...extra, 'mes_db',
  ]
}

function mysqlQuery(env, sql) {
  const res = runCapture('docker', mysqlDockerArgs(env, ['-N', '-B', '-e', sql]), {
    env,
    timeout: 15000,
  })
  if (res.status !== 0) {
    const err = (res.stderr || res.stdout || '').trim()
    throw new Error(`查询数据库失败：${err}`)
  }
  return (res.stdout || '').trim()
}

function runSqlFile(env, file) {
  const sql = fs.readFileSync(file)
  const res = spawnSync('docker', mysqlDockerArgs(env), {
    cwd: ROOT,
    env,
    input: sql,
    encoding: 'buffer',
    timeout: 120000,
    maxBuffer: 64 * 1024 * 1024,
    windowsHide: true,
  })
  if (res.status !== 0) {
    const stderr = res.stderr ? res.stderr.toString('utf8') : ''
    const lines = stderr.split(/\r?\n/).filter((l) => l && !l.includes('Using a password'))
    throw new Error(`执行 SQL 失败：${rel(file)}\n${lines.slice(-15).join('\n')}`)
  }
}

function listMigrationFiles() {
  if (!fs.existsSync(SQL_DIR)) return []
  const versionOf = (name) => {
    const m = name.match(/^V(\d+)(?:_(\d+))?__/i)
    if (!m) return null
    return [Number(m[1]), Number(m[2] || 0)]
  }
  return fs.readdirSync(SQL_DIR)
    .map((name) => ({ name, version: versionOf(name) }))
    .filter((f) => f.version && f.name.toLowerCase().endsWith('.sql'))
    .sort((a, b) => (a.version[0] - b.version[0]) || (a.version[1] - b.version[1]))
    .map((f) => path.join(SQL_DIR, f.name))
}

function runMigrations(env) {
  const files = listMigrationFiles()
  if (!files.length) {
    info('未找到 sql/V*.sql 迁移脚本')
    return
  }
  for (const file of files) {
    console.log(`  - ${path.basename(file)}`)
    runSqlFile(env, file)
  }
}

async function ensureMysqlReady(env, timeoutMs) {
  let status = containerStatus(MYSQL_CONTAINER, env)
  if (status !== 'healthy') {
    const res = dockerCompose(['up', '-d', 'mysql'], { env, inherit: true })
    if (res.status !== 0) throw new Error('MySQL 容器启动失败，请检查 Docker 输出')
  }
  const startedAt = Date.now()
  while (Date.now() - startedAt <= timeoutMs) {
    // eslint-disable-next-line no-await-in-loop
    await sleep(1000)
    status = containerStatus(MYSQL_CONTAINER, env)
    if (status === 'healthy') return
  }
  throw new Error(`MySQL 容器未就绪（状态：${status || 'unknown'}），可运行 docker compose -f ${COMPOSE_REL} logs mysql 查看`)
}

function schemaInitialized(env) {
  const count = mysqlQuery(
    env,
    "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='mes_db' AND table_name='sys_user';"
  )
  return Number(count) > 0
}

async function ensureDatabaseReady(env, timeoutMs) {
  const status = containerStatus(MYSQL_CONTAINER, env)
  if (status !== 'healthy') {
    warn('未检测到健康的 mes-mysql 容器，跳过数据库自动初始化（--no-infra 模式请自行确保数据库已初始化）')
    return
  }
  if (schemaInitialized(env)) {
    info('数据库已初始化（跳过 schema 初始化；升级请执行 npm run dev:db -- migrate）')
    return
  }
  section('初始化数据库（首次运行：sql/init.sql + sql/V*.sql）')
  runSqlFile(env, path.join(SQL_DIR, 'init.sql'))
  runMigrations(env)
  ok('数据库表结构与示例数据初始化完成')
}

// ============================================================
// 构建与依赖准备
// ============================================================
function latestMtime(targets, ignore = new Set(['node_modules', 'target', 'bin', 'obj', '.git', 'dist', 'build'])) {
  let latest = 0
  const visit = (p) => {
    let st
    try { st = fs.statSync(p) } catch { return }
    if (st.isDirectory()) {
      if (ignore.has(path.basename(p))) return
      let entries = []
      try { entries = fs.readdirSync(p) } catch { return }
      for (const entry of entries) visit(path.join(p, entry))
      return
    }
    if (st.isFile() && st.mtimeMs > latest) latest = st.mtimeMs
  }
  for (const t of targets) visit(t)
  return latest
}

function findServiceJar(module) {
  const dir = path.join(ROOT, module, 'target')
  if (!fs.existsSync(dir)) return null
  const candidates = fs.readdirSync(dir)
    .filter((n) => n.startsWith(`${module}-`) && n.endsWith('.jar') && !n.endsWith('.original'))
    .map((n) => ({ path: path.join(dir, n), mtime: fs.statSync(path.join(dir, n)).mtimeMs }))
    .sort((a, b) => b.mtime - a.mtime)
  return candidates[0] ? candidates[0].path : null
}

function isJavaBuildStale() {
  // 逐模块比较 jar 与对应源码（含公共模块 mes-common 与父 pom），避免
  // “未改动模块的旧 jar 被其他模块新源码误判为需要全量重编译”。
  const sharedLatest = latestMtime([
    path.join(ROOT, 'pom.xml'),
    path.join(ROOT, 'mes-common', 'pom.xml'),
    path.join(ROOT, 'mes-common', 'src'),
  ])
  for (const svc of JAVA_SERVICES) {
    const jar = findServiceJar(svc.module)
    if (!jar) return true
    const moduleLatest = Math.max(
      sharedLatest,
      latestMtime([path.join(ROOT, svc.module, 'pom.xml'), path.join(ROOT, svc.module, 'src')])
    )
    if (moduleLatest > fs.statSync(jar).mtimeMs) return true
  }
  return false
}

async function prepareJavaBuild(env, flags, state) {
  const missing = JAVA_SERVICES.filter((s) => !findServiceJar(s.module))
  const stale = missing.length > 0 || isJavaBuildStale()
  const force = Boolean(flags.build)
  if (!force && !stale) {
    info('Java 后端构建产物已是最新，跳过编译（使用 --build 可强制重建）')
    return
  }
  if (flags['no-build']) {
    if (missing.length) {
      throw new Error(`缺少 Java 构建产物（${missing.map((s) => s.module).join(', ')}），但指定了 --no-build`)
    }
    return
  }
  if (!commandAvailable('mvn', ['-v'], { shell: IS_WIN })) {
    throw new Error('未检测到 Maven，请先安装 Maven 3.9+（参考 README 环境要求）')
  }
  const busy = JAVA_SERVICES.filter((s) => isAlive(state.services?.[s.id]?.pid))
  if (busy.length > 0) {
    if (missing.length) {
      throw new Error(`缺少 Java 构建产物且后端正在运行（${busy.map((s) => s.id).join(', ')}），请先执行 npm run dev:stop 后重试`)
    }
    warn('检测到 Java 服务正在运行，跳过重新编译；使用 --build 会先自动停止再重建')
    return
  }
  section(force ? '编译 Java 后端（--build）' : '编译 Java 后端（检测到源码变更或缺少构建产物）')
  const res = runInherit('mvn', ['-q', '-DskipTests', 'package'], { cwd: ROOT, env, shell: IS_WIN })
  if (res.status !== 0) throw new Error(`Maven 构建失败（${res.failMessage || '未知错误'}），请查看上方输出`)
  const stillMissing = JAVA_SERVICES.filter((s) => !findServiceJar(s.module))
  if (stillMissing.length) {
    throw new Error(`Maven 构建完成但未找到产物：${stillMissing.map((s) => s.module).join(', ')}`)
  }
  ok('Java 后端编译完成')
}

function findDotnetDll() {
  const base = path.join(DOTNET_DIR, 'bin', 'Debug')
  if (!fs.existsSync(base)) return null
  let best = null
  const visit = (dir) => {
    for (const ent of fs.readdirSync(dir, { withFileTypes: true })) {
      const p = path.join(dir, ent.name)
      if (ent.isDirectory()) visit(p)
      else if (ent.name === 'MesDeviceGateway.dll') {
        const mtime = fs.statSync(p).mtimeMs
        if (!best || mtime > best.mtime) best = { path: p, mtime }
      }
    }
  }
  visit(base)
  return best ? best.path : null
}

function isDotnetBuildStale(dll) {
  if (!dll) return true
  // latestMtime 默认忽略 bin/obj 等构建目录，覆盖全部 .cs / .csproj / appsettings
  return latestMtime([DOTNET_DIR]) > fs.statSync(dll).mtimeMs
}

async function prepareDotnetBuild(env, flags, state) {
  let dll = findDotnetDll()
  const stale = isDotnetBuildStale(dll)
  if (!flags.build && !stale) return dll
  if (flags['no-build']) {
    if (!dll) throw new Error('缺少设备网关构建产物，但指定了 --no-build，请先运行 npm run dev:build')
    return dll
  }
  if (!commandAvailable('dotnet', ['--version'])) {
    throw new Error('未检测到 .NET SDK 8.0+，如不需要设备网关可加 --no-gateway 跳过')
  }
  if (isAlive(state.services?.['device-gateway']?.pid) && dll) {
    warn('检测到设备网关正在运行，跳过重新编译；使用 --build 会先自动停止再重建')
    return dll
  }
  section('编译 .NET 设备网关')
  const res = runInherit('dotnet', ['build', '-c', 'Debug', '--nologo', '-v', 'q'], { cwd: DOTNET_DIR, env })
  if (res.status !== 0) throw new Error('dotnet build 失败，请查看上方输出')
  dll = findDotnetDll()
  if (!dll) throw new Error('dotnet build 完成但未找到 MesDeviceGateway.dll')
  ok('设备网关编译完成')
  return dll
}

function prepareFrontendDeps(env, flags) {
  const viteBin = path.join(FRONTEND_DIR, 'node_modules', 'vite', 'bin', 'vite.js')
  if (fs.existsSync(viteBin)) return viteBin
  if (flags['no-build'] || flags['no-install']) {
    throw new Error('前端依赖未安装（mes-frontend/node_modules 缺失），请先运行 cd mes-frontend && npm ci')
  }
  section('安装前端依赖（npm ci）')
  const hasLock = fs.existsSync(path.join(FRONTEND_DIR, 'package-lock.json'))
  const npmArgs = hasLock ? ['ci', '--no-audit', '--no-fund'] : ['install', '--no-audit', '--no-fund']
  const res = runNpm(npmArgs, { cwd: FRONTEND_DIR, env })
  if (res.status !== 0) throw new Error('前端依赖安装失败，请检查 npm 输出或网络代理')
  if (!fs.existsSync(viteBin)) throw new Error('前端依赖安装完成但未找到 vite，请检查 mes-frontend/package.json')
  ok('前端依赖安装完成')
  return viteBin
}

// ============================================================
// Python AI 运行环境
// ============================================================
const AI_IMPORT_CHECK = 'import fastapi, uvicorn, pymysql, redis, yaml, httpx, pydantic, zhipuai, lightgbm, xgboost, onnxruntime, sklearn, numpy, pandas'

function venvPythonPath() {
  return IS_WIN
    ? path.join(AI_DIR, '.venv', 'Scripts', 'python.exe')
    : path.join(AI_DIR, '.venv', 'bin', 'python')
}

function pythonCandidates() {
  const list = []
  const venvPy = venvPythonPath()
  if (fs.existsSync(venvPy)) list.push({ cmd: venvPy, prefix: [], label: rel(venvPy) })
  if (IS_WIN) {
    list.push({ cmd: 'py', prefix: [], label: 'py' })
    list.push({ cmd: 'python', prefix: [], label: 'python' })
  } else {
    list.push({ cmd: 'python3', prefix: [], label: 'python3' })
    list.push({ cmd: 'python', prefix: [], label: 'python' })
  }
  return list
}

function detectPython() {
  let firstWorking = null
  for (const candidate of pythonCandidates()) {
    const ver = runCapture(candidate.cmd, [...candidate.prefix, '--version'], { timeout: 8000 })
    if (ver.error || ver.status !== 0) continue
    const versionText = `${ver.stdout || ''} ${ver.stderr || ''}`.trim()
    const major = (() => {
      const m = versionText.match(/Python\s+(\d+)\.(\d+)/)
      return m ? [Number(m[1]), Number(m[2])] : [0, 0]
    })()
    if (major[0] < 3 || (major[0] === 3 && major[1] < 10)) continue
    // 解析真实解释器路径：避免后台启动时经由 py.exe 启动器转发导致 PID/日志不稳定
    let cmd = candidate.cmd
    let prefix = candidate.prefix
    let label = candidate.label
    if (!path.isAbsolute(cmd) || cmd === 'py' || cmd === 'python' || cmd === 'python3') {
      const exeRes = runCapture(candidate.cmd, [...candidate.prefix, '-c', 'import sys; print(sys.executable)'], { timeout: 8000 })
      const exe = (exeRes.stdout || '').trim().split(/\r?\n/).pop()
      if (exeRes.status === 0 && exe && fs.existsSync(exe)) {
        cmd = exe
        prefix = []
        label = exe
      }
    }
    if (!firstWorking) firstWorking = { ...candidate, cmd, prefix, label, version: versionText }
    const deps = runCapture(cmd, [...prefix, '-c', AI_IMPORT_CHECK], { timeout: 30000 })
    if (deps.status === 0) {
      return { ...candidate, cmd, prefix, label, version: versionText, hasDeps: true }
    }
  }
  if (firstWorking) return { ...firstWorking, hasDeps: false, importError: true }
  return null
}

async function ensureAiPython(env, flags) {
  const found = detectPython()
  if (found && found.hasDeps) return { cmd: found.cmd, argsPrefix: found.prefix, label: found.label, createdVenv: false }
  if (!found) {
    throw new Error('未检测到 Python 3.10+（AI 服务需要）；如不需要 AI 服务可加 --no-ai 跳过')
  }
  if (flags['no-build'] || flags['no-install']) {
    throw new Error('AI 服务 Python 依赖不完整（mes-ai-service/requirements.txt），请先运行 cd mes-ai-service && pip install -r requirements.txt')
  }
  const venvDir = path.join(AI_DIR, '.venv')
  const venvPy = venvPythonPath()
  section('准备 AI 服务 Python 依赖（项目内 .venv）')
  if (!fs.existsSync(venvPy)) {
    info(`使用 ${found.label} 创建虚拟环境 mes-ai-service/.venv`)
    const mk = runInherit(found.cmd, [...found.prefix, '-m', 'venv', venvDir], { cwd: AI_DIR, env })
    if (mk.status !== 0) throw new Error('创建 Python 虚拟环境失败，请检查 Python 安装（需包含 venv 模块）')
  }
  info('安装 mes-ai-service/requirements.txt（首次可能需要数分钟）')
  const pip = runInherit(venvPy, ['-m', 'pip', 'install', '--disable-pip-version-check', '-r', 'requirements.txt'], { cwd: AI_DIR, env })
  if (pip.status !== 0) throw new Error('AI 服务依赖安装失败，请检查上方 pip 输出')
  const check = runCapture(venvPy, ['-c', AI_IMPORT_CHECK], { timeout: 30000 })
  if (check.status !== 0) throw new Error('AI 服务依赖安装后仍无法导入，请检查 mes-ai-service/requirements.txt')
  return { cmd: venvPy, argsPrefix: [], label: rel(venvPy), createdVenv: true }
}

// ============================================================
// 应用服务启动
// ============================================================
async function buildServiceSpecs({ env, flags, options, state, python }) {
  const specs = []
  for (const svc of JAVA_SERVICES) {
    const jar = findServiceJar(svc.module)
    if (!jar) throw new Error(`未找到 ${svc.module} 的构建产物，请先执行 npm run dev:build`)
    specs.push({
      id: svc.id,
      label: svc.label,
      port: svc.port,
      url: `http://localhost:${svc.port}`,
      healthUrl: `http://127.0.0.1:${svc.port}/actuator/health`,
      cmd: 'java',
      args: ['-jar', jar],
      cwd: ROOT,
      log: logFileFor(svc.id),
      env,
    })
  }
  if (!flags['no-ai']) {
    specs.push({
      id: 'ai',
      label: 'AI 服务',
      port: Number(env.AI_PORT || PY_DEFAULT_PORT),
      url: `http://localhost:${env.AI_PORT || PY_DEFAULT_PORT}`,
      healthUrl: `http://127.0.0.1:${env.AI_PORT || PY_DEFAULT_PORT}${AI_HEALTH_PATH}`,
      cmd: python.cmd,
      args: [...python.argsPrefix, '-m', 'src.main'],
      cwd: AI_DIR,
      log: logFileFor('ai'),
      env,
    })
  }
  if (!flags['no-gateway']) {
    const dll = findDotnetDll()
    if (!dll) throw new Error('未找到设备网关构建产物，请先执行 npm run dev:build 或加 --no-gateway 跳过')
    specs.push({
      id: 'device-gateway',
      label: '设备网关(.NET)',
      port: GATEWAY_HEALTH_PORT,
      url: `http://localhost:${GATEWAY_HEALTH_PORT}`,
      healthUrl: `http://127.0.0.1:${GATEWAY_HEALTH_PORT}/health`,
      cmd: 'dotnet',
      args: [dll],
      cwd: DOTNET_DIR,
      log: logFileFor('device-gateway'),
      env,
    })
  }
  if (!flags['no-frontend']) {
    // 前端端口：显式参数 > 环境变量 FRONTEND_PORT > 自动探测（默认 3000，占用时自动顺延）
    let frontendPort = null
    let explicitPort = null
    if (options.frontendPort) explicitPort = Number(options.frontendPort)
    else if (env.FRONTEND_PORT) explicitPort = Number(env.FRONTEND_PORT)
    const prevFrontend = state.services?.frontend
    if (prevFrontend && isAlive(prevFrontend.pid) && (!explicitPort || Number(explicitPort) === Number(prevFrontend.port))) {
      frontendPort = Number(prevFrontend.port)
    } else if (explicitPort) {
      if (!Number.isInteger(explicitPort) || explicitPort <= 0 || explicitPort > 65535) {
        throw new Error(`无效的前端端口：${options.frontendPort || env.FRONTEND_PORT}`)
      }
      if (await isPortBusy(explicitPort)) {
        throw new Error(`前端端口 ${explicitPort} 已被占用，请更换 --frontend-port 或释放该端口`)
      }
      frontendPort = explicitPort
    } else {
      frontendPort = DEFAULT_FRONTEND_PORT
      if (await isPortBusy(frontendPort)) {
        const free = await findFreePort(DEFAULT_FRONTEND_PORT + 1, DEFAULT_FRONTEND_PORT + 30)
        if (!free) throw new Error(`前端端口 ${DEFAULT_FRONTEND_PORT} 被占用且未找到可用端口（已尝试 +30）`)
        warn(`端口 ${DEFAULT_FRONTEND_PORT} 已被其他程序占用，前端将使用端口 ${free}（可用 --frontend-port 指定）`)
        frontendPort = free
      }
    }
    // 自动选择的端口（如 3000 被占用时的 3001）必须同步加入后端 CORS 白名单，
    // 否则经 Vite 代理转发时携带的 Origin 会被 mes-auth/gateway 拒绝（浏览器登录失败）
    const corsOrigins = new Set(
      String(env.CORS_ALLOWED_ORIGINS || '').split(',').map((s) => s.trim()).filter(Boolean)
    )
    corsOrigins.add(`http://localhost:${frontendPort}`)
    corsOrigins.add(`http://127.0.0.1:${frontendPort}`)
    env.CORS_ALLOWED_ORIGINS = [...corsOrigins].join(',')

    const viteBin = path.join(FRONTEND_DIR, 'node_modules', 'vite', 'bin', 'vite.js')
    specs.push({
      id: 'frontend',
      label: '前端(Vite)',
      port: frontendPort,
      url: `http://localhost:${frontendPort}`,
      healthUrl: `http://127.0.0.1:${frontendPort}/`,
      cmd: process.execPath,
      args: [viteBin, '--host', '127.0.0.1', '--port', String(frontendPort), '--strictPort'],
      cwd: FRONTEND_DIR,
      log: logFileFor('frontend'),
      env,
    })
  }
  return specs
}

async function startAppServices(env, flags, options, state) {
  const timeoutMs = (Number(options.timeout) || DEFAULT_TIMEOUT_SEC) * 1000
  const entries = []
  const specs = await buildServiceSpecs({ env, flags, options, state, python: options.python })
  for (const spec of specs) {
    const prev = state.services?.[spec.id]
    const alive = prev && isAlive(prev.pid)
    const portChanged = spec.id === 'frontend' && alive && Number(prev.port) !== Number(spec.port)
    if (alive && !portChanged) {
      info(`${spec.label} (${spec.id}) 已在运行（pid=${prev.pid}），复用现有进程`)
      entries.push({ ...spec, pid: prev.pid, port: prev.port, log: prev.log || spec.log, url: prev.url || spec.url })
      continue
    }
    if (alive && portChanged) {
      killTree(prev.pid)
      await sleep(300)
      delete state.services[spec.id]
    }
    // 固定端口检查（前端已提前选好可用端口）
    // eslint-disable-next-line no-await-in-loop
    const busy = await isPortBusy(spec.port)
    if (busy) {
      throw new Error(`端口 ${spec.port} 已被其他进程占用（${spec.label} 无法启动）。请先停止占用进程或运行 npm run dev:doctor`)
    }
    const pid = spawnDetached(spec, { cwd: spec.cwd, env: spec.env, logFile: spec.log })
    state.services[spec.id] = {
      pid,
      port: spec.port,
      url: spec.url,
      log: spec.log,
      startedAt: new Date().toISOString(),
    }
    saveState(state)
    entries.push({ ...spec, pid })
    if (spec.id === 'frontend') state.frontendPort = spec.port
  }
  await waitForServices(entries, timeoutMs)
  return entries
}

async function stopAppServices({ quiet = false } = {}) {
  const state = loadState()
  const entries = Object.entries(state.services || {})
  if (!entries.length) {
    if (!quiet) info('没有由 dev CLI 启动的应用进程需要停止')
    return
  }
  if (!quiet) section('停止应用进程')
  const stopped = []
  for (const [id, svc] of entries) {
    if (isAlive(svc.pid)) {
      killTree(svc.pid)
      stopped.push(`${id}(${svc.pid})`)
    }
    delete state.services[id]
  }
  // 等待优雅退出，超时后强制结束
  if (stopped.length) {
    const pids = entries.map(([, s]) => s.pid).filter((p) => isAlive(p))
    if (pids.length) await sleep(600)
    for (const pid of pids) if (isAlive(pid)) forceKillTree(pid)
  }
  saveState(state)
  if (!quiet) {
    if (stopped.length) ok(`已停止：${stopped.join('、')}`)
    else info('应用进程已全部退出')
  }
}

// ============================================================
// 命令实现
// ============================================================
function printBanner() {
  console.log(C.bold(C.cyan('Virtual Path MES - 本地开发环境')))
}

async function cmdUp(flags, options) {
  printBanner()
  const env = ensureEnvLoaded()
  const noInfra = Boolean(flags['no-infra'])
  const noAi = Boolean(flags['no-ai'])
  const noGateway = Boolean(flags['no-gateway'])
  const noFrontend = Boolean(flags['no-frontend'])
  const timeoutSec = Number(options.timeout) || DEFAULT_TIMEOUT_SEC
  if (flags.build) {
    const stateBefore = loadState()
    const anyRunning = ALL_APP_SERVICE_IDS.some((id) => isAlive(stateBefore.services?.[id]?.pid))
    if (anyRunning) {
      info('--build：先停止已有应用进程以释放构建产物占用')
      await stopAppServices()
    }
  }
  if (!noInfra) {
    await startInfra(env, INFRA_TIMEOUT_SEC * 1000)
    await ensureDatabaseReady(env, INFRA_TIMEOUT_SEC)
  } else {
    info('--no-infra：跳过 Docker 基础设施启动与数据库自动初始化')
  }

  const state = loadState()
  await prepareJavaBuild(env, flags, state)
  if (!noGateway) await prepareDotnetBuild(env, flags, state)
  if (!noFrontend) prepareFrontendDeps(env, flags)
  let python = null
  if (!noAi) python = await ensureAiPython(env, flags)

  const entries = await startAppServices(env, { ...flags, 'no-ai': noAi, 'no-gateway': noGateway, 'no-frontend': noFrontend }, { ...options, timeout: timeoutSec, python }, state)

  // ---------- 汇总 ----------
  console.log('')
  console.log(C.green(C.bold('Virtual Path MES 本地开发环境已就绪')))
  console.log('')
  const frontend = entries.find((e) => e.id === 'frontend')
  if (frontend) console.log(`  前端入口      ${C.cyan(frontend.url)}   ${C.dim('(默认账号 admin / admin123)')}`)
  console.log(`  API 网关      ${C.cyan('http://localhost:9090')}`)
  const ai = entries.find((e) => e.id === 'ai')
  if (ai) console.log(`  AI 服务文档   ${C.cyan(`${ai.url}/docs`)}`)
  const gw = entries.find((e) => e.id === 'device-gateway')
  if (gw) console.log(`  设备网关      ${C.cyan(`${gw.url}/health`)}`)
  if (!noInfra) {
    console.log(`  MySQL/Redis   ${C.dim('127.0.0.1:3306 / 127.0.0.1:6379（凭据见 .env）')}`)
    console.log(`  EMQX 控制台   ${C.dim('http://localhost:18083')}`)
    console.log(`  InfluxDB      ${C.dim('http://localhost:8086')}`)
  }
  console.log(`  日志目录      ${C.dim('logs/dev/')}（最新日志：npm run dev:logs -- <服务>）`)
  console.log('')
  console.log(C.dim('  常用命令：npm run dev:status | npm run dev:logs -- <服务> -f | npm run dev:stop | npm run dev:down'))
  console.log(C.dim('  说明：服务在后台运行，关闭终端不会停止；使用 --build 可在下次启动时强制重编译'))
}

function cmdStop() {
  printBanner()
  return stopAppServices()
}

async function cmdDown(flags) {
  printBanner()
  const state = loadState()
  if (Object.keys(state.services || {}).length) await stopAppServices()
  const env = buildRuntimeEnv()
  if (!flags['keep-infra']) {
    stopInfra(env, { volumes: Boolean(flags.volumes) })
  } else {
    info('--keep-infra：保留 Docker 基础设施容器')
  }
}

async function cmdRestart(flags, options) {
  const state = loadState()
  if (Object.keys(state.services || {}).length) await stopAppServices()
  // 复用 up 的完整流程（不重复打印横幅）
  await cmdUp(flags, options)
}

const ANSI_PATTERN = /\x1b\[[0-9;]*m/g
function displayWidth(text) {
  const plain = String(text).replace(ANSI_PATTERN, '')
  return [...plain].reduce((n, ch) => n + (ch.charCodeAt(0) > 255 ? 2 : 1), 0)
}
function padEndDisplay(text, width) {
  return String(text) + ' '.repeat(Math.max(0, width - displayWidth(text)))
}

async function cmdStatus() {
  printBanner()
  const state = loadState()
  const env = buildRuntimeEnv()
  const specsMeta = [
    ...JAVA_SERVICES.map((s) => ({ id: s.id, label: s.label, port: s.port, healthUrl: `http://127.0.0.1:${s.port}/actuator/health` })),
    { id: 'ai', label: 'AI 服务', port: Number(env.AI_PORT || PY_DEFAULT_PORT), healthUrl: `http://127.0.0.1:${env.AI_PORT || PY_DEFAULT_PORT}${AI_HEALTH_PATH}` },
    { id: 'device-gateway', label: '设备网关(.NET)', port: GATEWAY_HEALTH_PORT, healthUrl: `http://127.0.0.1:${GATEWAY_HEALTH_PORT}/health` },
    { id: 'frontend', label: '前端(Vite)', port: state.services?.frontend?.port || Number(env.FRONTEND_PORT) || DEFAULT_FRONTEND_PORT, healthUrl: null },
  ]
  console.log(`\n${C.bold('应用服务')}`)
  const COL = { status: 9, service: 34, port: 7, pid: 9 }
  console.log(`  ${padEndDisplay('状态', COL.status)}${padEndDisplay('服务', COL.service)}${padEndDisplay('端口', COL.port)}${padEndDisplay('PID', COL.pid)}健康检查`)
  let healthyCount = 0
  for (const meta of specsMeta) {
    const svc = state.services?.[meta.id]
    const alive = svc && isAlive(svc.pid)
    const port = svc?.port || meta.port
    const healthUrl = meta.id === 'frontend'
      ? `http://127.0.0.1:${port}/`
      : meta.healthUrl
    let statusLabel = C.dim('未启动')
    let healthLabel = C.dim('-')
    if (alive) {
      // eslint-disable-next-line no-await-in-loop
      const healthy = await checkHealth(healthUrl)
      if (healthy) {
        healthyCount += 1
        statusLabel = C.green('运行中')
        healthLabel = C.green('UP')
      } else {
        statusLabel = C.yellow('异常')
        healthLabel = C.red('DOWN')
      }
    }
    const svcName = `${meta.label} (${meta.id})`
    console.log(`  ${padEndDisplay(statusLabel, COL.status)}${padEndDisplay(svcName, COL.service)}${padEndDisplay(String(port), COL.port)}${padEndDisplay(alive ? String(svc.pid) : '-', COL.pid)}${healthLabel}`)
  }
  console.log(`\n${C.bold('基础设施（Docker）')}`)
  const dockerInfo = runCapture('docker', ['info'], { env, timeout: 8000 })
  if (dockerInfo.status !== 0) {
    console.log(`  ${C.yellow('Docker 不可用')}（未启动或未安装）`)
  } else {
    for (const c of INFRA_CONTAINERS) {
      const status = containerStatus(c.name, env)
      let label = C.dim('未创建')
      if (status === 'running') label = C.green('运行中')
      else if (status === 'healthy') label = C.green('healthy')
      else if (status) label = C.yellow(status)
      console.log(`  ${padEndDisplay(label, 12)}${c.label} (${c.name})`)
    }
  }
  const total = specsMeta.length
  console.log('')
  if (state.services?.frontend?.port) {
    console.log(`  前端地址：${C.cyan(`http://localhost:${state.services.frontend.port}`)}`)
  }
  console.log(`  应用服务健康：${healthyCount}/${total}`)
}

function resolveLogService(name) {
  return LOG_SERVICE_ALIASES[String(name || '').toLowerCase()] || null
}

async function followLog(file, lines) {
  const initial = readLastLines(file, lines)
  if (initial.length) process.stdout.write(initial.join('\n') + '\n')
  let offset = 0
  try { offset = fs.statSync(file).size } catch { offset = 0 }
  console.log(C.dim(`-- 正在跟踪 ${rel(file)}（Ctrl+C 退出）--`))
  setInterval(() => {
    try {
      const st = fs.statSync(file)
      if (st.size < offset) offset = 0
      if (st.size === offset) return
      const fd = fs.openSync(file, 'r')
      const len = st.size - offset
      const buf = Buffer.alloc(len)
      fs.readSync(fd, buf, 0, len, offset)
      fs.closeSync(fd)
      offset = st.size
      process.stdout.write(buf.toString('utf8'))
    } catch { /* 文件暂不可读时忽略，下次轮询重试 */ }
  }, 300)
}

async function cmdLogs(flags, options, positional) {
  const lines = Math.max(1, Math.min(2000, Number(options.lines) || 60))
  const target = positional[0]
  if (target) {
    const id = resolveLogService(target)
    if (!id) {
      throw new Error(`未知服务：${target}。可选：${Object.keys(LOG_SERVICE_ALIASES).join(', ')}`)
    }
    const file = logFileFor(id)
    if (!fs.existsSync(file)) {
      throw new Error(`日志文件不存在：${rel(file)}（服务可能尚未启动，请先运行 npm run dev）`)
    }
    if (flags.follow) {
      await followLog(file, lines)
      return
    }
    const content = readLastLines(file, lines)
    if (!content.length) {
      info(`${rel(file)} 暂无日志内容`)
    } else {
      console.log(C.dim(`==> ${rel(file)} (最后 ${content.length} 行) <==`))
      console.log(content.join('\n'))
    }
    return
  }
  // 无参数：输出所有已存在日志的末尾摘要
  if (!fs.existsSync(LOG_DIR)) {
    info('还没有日志文件，请先运行 npm run dev')
    return
  }
  const files = fs.readdirSync(LOG_DIR).filter((f) => f.endsWith('.log')).sort()
  if (!files.length) {
    info('还没有日志文件，请先运行 npm run dev')
    return
  }
  for (const f of files) {
    const file = path.join(LOG_DIR, f)
    const content = readLastLines(file, Math.min(lines, 12))
    console.log(C.dim(`==> ${rel(file)} (最后 ${content.length} 行) <==`))
    if (content.length) console.log(content.join('\n'))
    console.log('')
  }
}

async function cmdDb(flags, options, positional) {
  printBanner()
  const env = ensureEnvLoaded()
  const action = positional[0] || 'migrate'
  if (!['init', 'migrate'].includes(action)) {
    throw new Error('用法：npm run dev:db -- <init|migrate>（init 全新初始化，migrate 执行增量迁移）')
  }
  const dockerInfo = runCapture('docker', ['info'], { env, timeout: 10000 })
  if (dockerInfo.status !== 0) throw new Error('Docker 不可用，无法连接 mes-mysql 容器')
  await ensureMysqlReady(env, INFRA_TIMEOUT_SEC * 1000)
  if (action === 'init') {
    if (schemaInitialized(env) && !flags.yes) {
      throw new Error('数据库已有表；init.sql 会清空并重建业务表。确认重置请追加 --yes')
    }
    section('执行 sql/init.sql（会重建业务表）')
    runSqlFile(env, path.join(SQL_DIR, 'init.sql'))
    section('执行 sql/V*.sql 增量迁移')
    runMigrations(env)
    ok('数据库初始化完成')
  } else {
    section('执行 sql/V*.sql 增量迁移（按版本号升序，幂等）')
    runMigrations(env)
    ok('数据库迁移完成')
  }
}

async function cmdInit() {
  printBanner()
  if (!fs.existsSync(ENV_FILE)) {
    const { generated, added } = createFreshEnvFile()
    ok(`已从 .env.example 生成 .env（自动填充 ${generated.length} 项随机密钥：${generated.join(', ')}）`)
    if (added.length) info(`已写入本地直跑默认项：${added.join(', ')}`)
  } else {
    const { generated, added, changed } = repairEnvFile()
    if (!changed) {
      ok('.env 已存在且必填项完整，无需修改')
    } else {
      ok('.env 已补齐本地开发配置（只修改空/缺失项，不覆盖已有值）')
      if (generated.length) info(`新生成随机密钥：${generated.join(', ')}`)
      if (added.length) info(`补齐默认项：${added.join(', ')}`)
    }
  }
  const env = buildRuntimeEnv()
  const errors = validateRuntimeEnv(env)
  if (errors.length) {
    fail(`.env 仍有不合法配置：${errors.join('；')}`)
    process.exitCode = 1
    return
  }
  info('.env 已被 .gitignore 忽略，切勿提交；生产环境请通过环境变量或密钥管理服务注入')
  if (!env.ZHIPU_API_KEY) {
    info('可选：在 .env 中填写 ZHIPU_API_KEY 以启用大模型对话与 AI 洞察（不填则 AI 预测/服务仍可运行）')
  }
}

function toolVersion(cmd, args, { shell = false } = {}) {
  const res = runCapture(cmd, args, { shell, timeout: 10000 })
  if (res.error || res.status !== 0) return null
  return `${res.stdout || ''}${res.stderr || ''}`.trim()
}

async function cmdDoctor() {
  printBanner()
  section('环境检查 (doctor)')
  let failures = 0
  const check = (label, passed, detail, { optional = false } = {}) => {
    const tag = passed ? TAG.ok : (optional ? TAG.warn : TAG.err)
    console.log(`  ${tag} ${label}${detail ? `：${detail}` : ''}`)
    if (!passed && !optional) failures += 1
  }

  // Node
  const nodeMajor = Number(process.versions.node.split('.')[0])
  check('Node.js', nodeMajor >= 18, `v${process.versions.node}（需要 >= 18）`)

  // npm
  const npmVer = runNpm(['--version'], { capture: true })
  check('npm', npmVer.status === 0, (npmVer.stdout || '').trim() || '未检测到', { optional: true })

  // Java
  const javaVer = toolVersion('java', ['-version'])
  const javaMajor = javaVer ? majorVersion((javaVer.match(/version "([^"]+)"/) || [])[1] || javaVer) : NaN
  check('JDK', Number.isFinite(javaMajor) && javaMajor >= 17, javaVer ? javaVer.split(/\r?\n/)[0] : '未检测到（需要 JDK 17+）')

  // Maven
  const mvnVer = toolVersion('mvn', ['-v'], { shell: IS_WIN })
  check('Maven', Boolean(mvnVer), mvnVer ? mvnVer.split(/\r?\n/)[0] : '未检测到（需要 Maven 3.9+）')

  // Docker
  const dockerVer = toolVersion('docker', ['--version'])
  const composeVer = toolVersion('docker', ['compose', 'version'])
  const dockerDaemon = dockerVer ? runCapture('docker', ['info'], { timeout: 10000 }).status === 0 : false
  check('Docker', Boolean(dockerVer), dockerVer || '未检测到（需要 Docker 24+）')
  check('Docker Compose', Boolean(composeVer), composeVer || '未检测到 docker compose 插件')
  check('Docker daemon', dockerDaemon, dockerDaemon ? '运行中' : '未运行，请启动 Docker Desktop / Docker 服务')

  // Python
  const py = detectPython()
  check('Python', Boolean(py), py ? `${py.version}${py.hasDeps ? '（AI 依赖完整）' : '（缺少 AI 依赖，首次 npm run dev 会自动创建 .venv 安装）'}` : '未检测到（AI 服务需要 Python 3.10+）', { optional: true })
  if (py && !py.hasDeps) {
    info('AI 依赖缺失：npm run dev 会自动创建 mes-ai-service/.venv 并安装 requirements.txt（或用 --no-ai 跳过）')
  }

  // .NET
  const dotnetVer = toolVersion('dotnet', ['--version'])
  check('.NET SDK', Boolean(dotnetVer), dotnetVer ? `.NET ${dotnetVer.split(/\r?\n/)[0]}（设备网关需要 8.0+）` : '未检测到（设备网关可选，--no-gateway 可跳过）', { optional: true })

  // .env
  section('.env 配置')
  if (!fs.existsSync(ENV_FILE)) {
    check('.env 文件', false, '不存在（执行 npm run dev:init 自动生成，或运行 npm run dev 会自动创建）')
  } else {
    const env = buildRuntimeEnv()
    const errors = validateRuntimeEnv(env)
    check('.env 文件', errors.length === 0, errors.length ? `缺少或无效：${errors.join('；')}` : '必填项完整')
    if (!env.ZHIPU_API_KEY) {
      console.log(`  ${TAG.warn} ZHIPU_API_KEY：未配置（可选，AI 对话/洞察会降级，预测与系统功能不受影响）`)
    }
  }

  // 端口占用（识别本项目已启动的进程与容器，避免误报占用）
  section('端口检查')
  const runtimeEnv = buildRuntimeEnv()
  const state = loadState()
  const ownPorts = new Map()
  for (const [id, svc] of Object.entries(state.services || {})) {
    if (isAlive(svc.pid)) ownPorts.set(Number(svc.port), id)
  }
  const infraForPort = new Map([
    [3306, { label: 'MySQL', container: 'mes-mysql' }],
    [6379, { label: 'Redis', container: 'mes-redis' }],
    [8086, { label: 'InfluxDB', container: 'mes-influxdb' }],
    [9092, { label: 'Kafka', container: 'mes-kafka' }],
    [1883, { label: 'EMQX MQTT', container: 'mes-emqx' }],
    [18083, { label: 'EMQX 控制台', container: 'mes-emqx' }],
  ])
  const ports = [
    { label: '前端', port: Number(process.env.FRONTEND_PORT) || DEFAULT_FRONTEND_PORT, autoShift: true },
    { label: 'API 网关', port: 9090 },
    ...JAVA_SERVICES.filter((s) => s.port !== 9090).map((s) => ({ label: s.label, port: s.port })),
    { label: 'AI 服务', port: Number(process.env.AI_PORT) || PY_DEFAULT_PORT },
    { label: '设备网关', port: GATEWAY_HEALTH_PORT },
    { label: 'MySQL', port: 3306 },
    { label: 'Redis', port: 6379 },
    { label: 'InfluxDB', port: 8086 },
    { label: 'Kafka', port: 9092 },
    { label: 'EMQX MQTT', port: 1883 },
    { label: 'EMQX 控制台', port: 18083 },
  ]
  for (const item of ports) {
    // eslint-disable-next-line no-await-in-loop
    const busy = await isPortBusy(item.port)
    let detail = '空闲'
    let tag = TAG.ok
    if (busy) {
      const infra = infraForPort.get(item.port)
      const infraReady = infra ? ['healthy', 'running'].includes(containerStatus(infra.container, runtimeEnv) || '') : false
      if (infraReady || ownPorts.has(item.port)) {
        tag = TAG.ok
        detail = '本项目服务运行中'
      } else if (item.autoShift) {
        tag = TAG.warn
        detail = '已被占用（npm run dev 会用下一个空闲端口）'
      } else {
        tag = TAG.warn
        detail = '已被占用（如非本项目服务请先释放）'
      }
    }
    console.log(`  ${tag} ${padEndDisplay(item.label, 12)}:${String(item.port).padEnd(6)} ${detail}`)
  }

  console.log('')
  if (failures > 0) {
    fail(`环境检查未通过（${failures} 项必需条件不满足）`)
    process.exitCode = 1
  } else {
    ok('环境检查通过，可执行 npm run dev 一键启动')
  }
}

async function cmdBuild(flags) {
  printBanner()
  const env = buildRuntimeEnv()
  const state = loadState()
  const busy = JAVA_SERVICES.filter((s) => isAlive(state.services?.[s.id]?.pid))
  if (busy.length) {
    throw new Error(`以下服务正在运行，请先执行 npm run dev:stop 再构建：${busy.map((s) => s.id).join(', ')}`)
  }
  section('构建 Java 后端（mvn -q -DskipTests package）')
  const mvn = runInherit('mvn', ['-q', '-DskipTests', 'package'], { cwd: ROOT, env, shell: IS_WIN })
  if (mvn.status !== 0) throw new Error(`Maven 构建失败（${mvn.failMessage || '未知错误'}）`)
  ok('Java 后端构建完成')
  if (!flags['no-gateway']) {
    section('构建设备网关（dotnet build -c Debug）')
    const dotnet = runInherit('dotnet', ['build', '-c', 'Debug', '--nologo', '-v', 'q'], { cwd: DOTNET_DIR, env })
    if (dotnet.status !== 0) throw new Error('设备网关构建失败')
    ok('设备网关构建完成')
  }
}

function cmdHelp() {
  console.log(`
${C.bold('Virtual Path MES - 本地开发启动器')}（零依赖，Windows / macOS / Linux 通用）

${C.bold('用法')}
  npm run dev [-- 选项]            一键启动所有服务（后台运行）
  npm run dev:status               查看应用与基础设施状态
  npm run dev:logs -- [服务] [-f]  查看日志；-f 实时跟踪
  npm run dev:stop                 停止应用进程（保留基础设施容器）
  npm run dev:down [-- --volumes]  停止应用并关闭基础设施（--volumes 清空数据卷）
  npm run dev:restart [-- 选项]    重启应用（保留基础设施）
  npm run dev:build                编译 Java 后端 + .NET 设备网关
  npm run dev:init                 生成/补齐 .env（自动生成本地随机密钥）
  npm run dev:doctor               检查本机环境、依赖与端口占用
  npm run dev:db -- init|migrate   初始化数据库 / 执行 SQL 增量迁移

${C.bold('up 选项')}
  --no-infra          跳过 Docker 基础设施与数据库初始化
  --no-ai             不启动 AI 服务
  --no-gateway        不启动 .NET 设备网关
  --no-frontend       不启动前端
  --frontend-port N   指定前端端口（默认 3000，占用时自动顺延）
  --build             强制重新编译后端并重启
  --no-build          跳过依赖安装与构建
  --timeout N         服务就绪等待时间（秒，默认 ${DEFAULT_TIMEOUT_SEC}）

${C.bold('常用服务名（logs）')}
  auth / workorder / process / quality / dashboard / gateway / ai / device-gateway / frontend
  也可以直接写 mes-auth、mes-workorder 等模块名；不指定服务则输出各日志末尾摘要。

${C.bold('环境变量')}
  .env 位于仓库根目录（已被 .gitignore 忽略），模板见 .env.example。
  首次运行 npm run dev 或 npm run dev:init 会自动生成随机本地密钥；
  可选在 .env 中设置 ZHIPU_API_KEY 启用大模型对话/洞察；
  FRONTEND_PORT 可指定前端默认端口。

${C.bold('示例')}
  npm run dev
  npm run dev -- --no-frontend
  npm run dev:logs -- gateway -f
  npm run dev:restart -- --build
`)
}

// ============================================================
// CLI 入口
// ============================================================
function parseCli(argv) {
  const flags = {}
  const options = {}
  const positional = []
  const VALUE_OPTS = new Set(['frontend-port', 'timeout', 'lines'])
  for (let i = 0; i < argv.length; i += 1) {
    const arg = argv[i]
    if (arg === '-h' || arg === '--help') { flags.help = true; continue }
    if (arg === '-v' || arg === '--version') { flags.version = true; continue }
    if (arg === '-f' || arg === '--follow') { flags.follow = true; continue }
    if (arg === '-y' || arg === '--yes') { flags.yes = true; continue }
    if (arg === '-n') { options.lines = argv[i + 1]; i += 1; continue }
    if (arg.startsWith('--')) {
      const eq = arg.indexOf('=')
      const key = eq >= 0 ? arg.slice(2, eq) : arg.slice(2)
      let value = eq >= 0 ? arg.slice(eq + 1) : undefined
      if (VALUE_OPTS.has(key)) {
        if (value === undefined) { value = argv[i + 1]; i += 1 }
        const camel = key.replace(/-([a-z])/g, (_, c) => c.toUpperCase())
        options[camel] = value
      } else {
        flags[key] = value === undefined ? true : value
      }
      continue
    }
    positional.push(arg)
  }
  return { flags, options, positional }
}

function readCliVersion() {
  try {
    const pkg = JSON.parse(fs.readFileSync(path.join(ROOT, 'package.json'), 'utf8'))
    return pkg.version || 'dev'
  } catch {
    return 'dev'
  }
}

async function main() {
  const { flags, options, positional } = parseCli(process.argv.slice(2))
  if (flags.version) {
    console.log(readCliVersion())
    return
  }
  if (flags.help) {
    cmdHelp()
    return
  }
  const command = (positional.shift() || 'help').toLowerCase()
  switch (command) {
    case 'up':
    case 'start':
      await cmdUp(flags, options)
      break
    case 'stop':
      await cmdStop()
      break
    case 'down':
      await cmdDown(flags)
      break
    case 'restart':
      await cmdRestart(flags, options)
      break
    case 'status':
    case 'ps':
      await cmdStatus()
      break
    case 'logs':
    case 'log':
      await cmdLogs(flags, options, positional)
      break
    case 'init':
      await cmdInit()
      break
    case 'doctor':
    case 'check':
      await cmdDoctor()
      break
    case 'build':
      await cmdBuild(flags)
      break
    case 'db':
      await cmdDb(flags, options, positional)
      break
    case 'help':
      cmdHelp()
      break
    default:
      fail(`未知命令：${command}`)
      cmdHelp()
      process.exitCode = 1
  }
}

main().catch((err) => {
  console.error(`\n${TAG.err} ${err && err.message ? err.message : String(err)}`)
  if (process.env.DEBUG) console.error(err)
  process.exitCode = 1
})
