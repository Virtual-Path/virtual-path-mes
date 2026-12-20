#!/usr/bin/env node
/**
 * Lightweight documentation checks for Virtual Path MES.
 *
 * Verifies that:
 * - every English Markdown document has a Simplified Chinese mirror (and vice versa)
 * - each document pair contains a language switcher link
 * - relative Markdown links and local images point to existing files
 *
 * No third-party dependencies are required (Node.js >= 18.18).
 */
import fs from 'node:fs'
import path from 'node:path'
import process from 'node:process'

const root = process.cwd()
const ignoredDirs = new Set([
  '.git',
  '.github',
  '.idea',
  '.openchamber',
  '.pytest_cache',
  'logs',
  'var',
  'node_modules',
  'target',
  'dist',
  'coverage',
  '.venv',
  '__pycache__',
  'bin',
  'obj',
])

function walk(dir, out = []) {
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    if (entry.isDirectory()) {
      if (ignoredDirs.has(entry.name)) continue
      walk(path.join(dir, entry.name), out)
    } else if (entry.isFile() && entry.name.endsWith('.md')) {
      out.push(path.relative(root, path.join(dir, entry.name)).replace(/\\/g, '/'))
    }
  }
  return out
}

const files = walk(root).sort()
const fileSet = new Set(files)
const errors = []
let pairCount = 0
let linkCount = 0

function escapeRegExp(value) {
  return value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
}

for (const file of files) {
  const fullPath = path.join(root, file)
  const content = fs.readFileSync(fullPath, 'utf8')
  const lines = content.split(/\r?\n/)

  if (file.endsWith('.zh-CN.md')) {
    const base = file.replace(/\.zh-CN\.md$/, '.md')
    if (!fileSet.has(base)) {
      errors.push(`${file}: missing English mirror ${base}`)
    } else if (!lines.slice(0, 25).join('\n').includes(path.posix.basename(base))) {
      errors.push(`${file}: language switcher link to ${path.posix.basename(base)} not found in the first 25 lines`)
    }
  } else {
    pairCount += 1
    const zh = file.replace(/\.md$/, '.zh-CN.md')
    if (!fileSet.has(zh)) {
      errors.push(`${file}: missing Chinese mirror ${zh}`)
    } else if (!lines.slice(0, 25).join('\n').includes(path.posix.basename(zh))) {
      errors.push(`${file}: language switcher link to ${path.posix.basename(zh)} not found in the first 25 lines`)
    }
  }

  // Strip fenced code blocks and inline code before extracting links.
  let withoutFences = ''
  let inFence = false
  for (const line of lines) {
    if (/^\s*```/.test(line) || /^\s*~~~/.test(line)) {
      inFence = !inFence
      continue
    }
    if (!inFence) withoutFences += `${line}\n`
  }
  const cleaned = withoutFences.replace(/`[^`\n]*`/g, '')

  for (const match of cleaned.matchAll(/!?\[[^\]]*\]\(([^)\n]+)\)/g)) {
    let target = match[1].trim()
    if (target.startsWith('<') && target.includes('>')) {
      target = target.slice(1, target.indexOf('>')).trim()
    } else {
      target = target.split(/\s+/)[0]
    }
    if (!target || /^(https?:|mailto:|tel:|#|javascript:)/i.test(target)) continue
    if (/[${}<>*]/.test(target)) continue

    const withoutQuery = target.split('#')[0].split('?')[0]
    if (!withoutQuery) continue
    let decoded = withoutQuery
    try {
      decoded = decodeURIComponent(withoutQuery)
    } catch {
      // Keep the raw path when it is not valid percent-encoding.
    }
    if (!decoded.trim()) continue
    linkCount += 1
    const resolved = decoded.startsWith('/')
      ? path.join(root, decoded.slice(1))
      : path.resolve(path.dirname(fullPath), decoded)
    if (!fs.existsSync(resolved)) {
      errors.push(`${file}: broken local link -> ${target}`)
    }
  }
}

if (errors.length) {
  console.error(`Documentation check failed with ${errors.length} issue(s):`)
  for (const error of errors) console.error(`  - ${error}`)
  process.exit(1)
}

console.log(`Documentation check passed: ${files.length} Markdown files, ${pairCount} bilingual pairs, ${linkCount} local links checked.`)
