import fs from 'node:fs'
import path from 'node:path'
import { afterEach, describe, expect, it } from 'vitest'
import { hasTranslation, i18n } from '@/i18n'

const root = path.resolve(__dirname, '../../..')

function extractTranslationKeys(relativeFiles: string[]): string[] {
  const keys = new Set<string>()
  for (const file of relativeFiles) {
    const content = fs.readFileSync(path.join(root, file), 'utf8')
    for (const match of content.matchAll(/\$?t\(\s*'([^']+)'/g)) {
      keys.add(match[1])
    }
  }
  return [...keys]
}

const LABEL_KEYS = [
  '自动处置',
  '降级运行',
  '人工介入',
  '待处理',
  '已降级',
  '已升级',
  '已解决',
  '报警',
  '质量',
  '设备',
  '人工',
  '严重设备报警（自动处置）',
  '设备故障（降级运行）',
  '质量不良率超标（降级运行）',
  '工单延误（人工介入）',
  '请输入规则名称',
  '规则名称不能超过 200 个字符',
  '优先级必须为 0 到 1000000 的整数',
  '请选择处置级别',
  'JSON 不能为空',
  'JSON 格式不合法',
  '必须是 JSON 对象（{...}）',
  'JSON 对象不能为空',
  '请输入异常标题',
]

const USED_KEYS = [
  ...extractTranslationKeys([
    'src/views/exceptions/index.vue',
    'src/views/exceptions/helpers.ts',
    'src/api/exceptions.ts',
  ]),
  ...LABEL_KEYS,
]

afterEach(() => {
  i18n.global.locale.value = 'zh-CN'
})

describe('Exception Grading i18n', () => {
  it('collects a meaningful set of keys from the page sources', () => {
    expect(USED_KEYS.length).toBeGreaterThan(60)
    expect(USED_KEYS).toContain('异常分级')
    expect(USED_KEYS).toContain('标记解决')
    expect(USED_KEYS).toContain('JSON 格式不合法')
  })

  it('registers English translations for every exception page key', () => {
    for (const key of USED_KEYS) {
      expect(hasTranslation(key), `missing en-US translation for ${key}`).toBe(true)
    }
  })

  it('falls back to Chinese in zh-CN and uses the dictionary in en-US', () => {
    i18n.global.locale.value = 'zh-CN'
    expect(i18n.global.t('异常分级')).toBe('异常分级')

    i18n.global.locale.value = 'en-US'
    expect(i18n.global.t('异常分级')).toBe('Exception Grading')
    expect(i18n.global.t('评估完成：{level}', { level: 'DEGRADE' })).toBe('Evaluation complete: DEGRADE')
    expect(i18n.global.t('确认删除规则“{name}”？', { name: 'Rule A' })).toBe('Delete rule "Rule A"?')
  })
})
