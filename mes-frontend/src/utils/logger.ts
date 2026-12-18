/**
 * 控制台日志级别过滤：
 * 系统设置中的「日志级别」直接作用于浏览器控制台输出，级别低于配置值的日志会被忽略。
 */
export type LogLevel = 'DEBUG' | 'INFO' | 'WARN' | 'ERROR'

const ORDER: Record<LogLevel, number> = { DEBUG: 0, INFO: 1, WARN: 2, ERROR: 3 }

let currentLevel: LogLevel = 'INFO'
let installed = false

const native = {
  debug: console.debug.bind(console),
  log: console.log.bind(console),
  info: console.info.bind(console),
  warn: console.warn.bind(console),
  error: console.error.bind(console),
}

function allow(level: LogLevel): boolean {
  return ORDER[level] >= ORDER[currentLevel]
}

function install() {
  if (installed) return
  installed = true
  console.debug = (...args: any[]) => {
    if (allow('DEBUG')) native.debug(...args)
  }
  console.log = (...args: any[]) => {
    if (allow('INFO')) native.log(...args)
  }
  console.info = (...args: any[]) => {
    if (allow('INFO')) native.info(...args)
  }
  console.warn = (...args: any[]) => {
    if (allow('WARN')) native.warn(...args)
  }
  console.error = (...args: any[]) => {
    if (allow('ERROR')) native.error(...args)
  }
}

export function setLogLevel(level: LogLevel | string) {
  const next = String(level || 'INFO').toUpperCase()
  currentLevel = (next in ORDER ? next : 'INFO') as LogLevel
  install()
}

export function getLogLevel(): LogLevel {
  return currentLevel
}
