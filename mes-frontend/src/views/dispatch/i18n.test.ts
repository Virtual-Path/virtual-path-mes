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
  '草稿',
  '已干跑',
  '已审批',
  '下发中',
  '已完成',
  '失败',
  '已回滚',
  '待发送',
  '已发送',
  '已确认',
]

const USED_KEYS = [
  ...extractTranslationKeys(['src/views/dispatch/index.vue', 'src/views/dispatch/helpers.ts']),
  ...LABEL_KEYS,
]

afterEach(() => {
  i18n.global.locale.value = 'zh-CN'
})

describe('Dispatch Center i18n', () => {
  it('collects a meaningful set of keys from the page sources', () => {
    expect(USED_KEYS.length).toBeGreaterThan(50)
    expect(USED_KEYS).toContain('下发中心')
    expect(USED_KEYS).toContain('写点白名单')
    expect(USED_KEYS).toContain('确认下发该批次？系统将逐条写入设备并回读校验。')
  })

  it('registers English translations for every dispatch page key', () => {
    for (const key of USED_KEYS) {
      expect(hasTranslation(key), `missing en-US translation for ${key}`).toBe(true)
    }
  })

  it('falls back to Chinese in zh-CN and uses the dictionary in en-US', () => {
    i18n.global.locale.value = 'zh-CN'
    expect(i18n.global.t('下发中心')).toBe('下发中心')

    i18n.global.locale.value = 'en-US'
    expect(i18n.global.t('下发中心')).toBe('Dispatch Center')
    expect(i18n.global.t('确认删除白名单 {device} {pattern}？', { device: 'PLC-01', pattern: 'holding:*' })).toBe(
      'Delete whitelist entry PLC-01 holding:*?',
    )
    expect(i18n.global.t('已审批')).toBe('Approved')
  })
})
