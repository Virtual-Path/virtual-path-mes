import fs from 'node:fs'
import path from 'node:path'
import { afterEach, describe, expect, it } from 'vitest'
import { hasTranslation, i18n } from '@/i18n'
import plantTwin from '@/i18n/locales/en-US/plantTwin'

const SRC_DIR = path.resolve(__dirname)
const COMPONENT_FILES = ['index.vue', 'BindingsDialog.vue', 'PlantTwinScene.vue']
const KEY_PATTERN = /(?:\$t|(?<![\w.$])t)\('([^']+)'/g

/** Collect literal `t('…')` / `$t('…')` keys from the plant-twin components. */
export function collectComponentKeys(): string[] {
  const keys = new Set<string>()
  for (const file of COMPONENT_FILES) {
    const source = fs.readFileSync(path.join(SRC_DIR, file), 'utf8')
    for (const match of source.matchAll(KEY_PATTERN)) {
      const key = match[1]
      // Skip ASCII-only literals (code-like keys such as scale/min/max are not translated).
      if (!/[\u4e00-\u9fa5]/.test(key)) continue
      keys.add(key)
    }
  }
  return [...keys].sort()
}

const SPOT_KEYS = [
  '整厂孪生',
  '整厂级 3D 数字孪生：加载方案布局、实时点位状态映射与仿真节拍校准',
  '实时推送已连接',
  '演示模式',
  '工位实时状态',
  '节拍校准（实测 → 仿真）',
  '点位绑定配置',
  '新增绑定',
]

afterEach(() => {
  i18n.global.locale.value = 'zh-CN'
})

describe('Plant Twin i18n', () => {
  it('registers English translations for every key used in the plant-twin components', () => {
    const keys = collectComponentKeys()
    expect(keys.length).toBeGreaterThan(60)
    const missing = keys.filter((key) => !hasTranslation(key))
    expect(missing, `missing en-US translations: ${missing.join(' | ')}`).toEqual([])
    for (const key of SPOT_KEYS) {
      expect(hasTranslation(key), `missing en-US translation for ${key}`).toBe(true)
    }
  })

  it('has non-empty English text for every plantTwin dictionary entry', () => {
    for (const [key, value] of Object.entries(plantTwin)) {
      expect(value.trim().length, `empty translation for ${key}`).toBeGreaterThan(0)
      expect(value, `untranslated entry ${key}`).not.toBe(key)
    }
  })

  it('falls back to the Chinese source in zh-CN and uses the dictionary in en-US', () => {
    i18n.global.locale.value = 'zh-CN'
    expect(i18n.global.t('整厂孪生')).toBe('整厂孪生')
    expect(i18n.global.t('共 {n} 个工位', { n: 7 })).toBe('共 7 个工位')

    i18n.global.locale.value = 'en-US'
    expect(i18n.global.t('整厂孪生')).toBe('Plant Twin')
    expect(i18n.global.t('共 {n} 个工位', { n: 7 })).toBe('7 stations')
    expect(i18n.global.t('点位绑定配置')).toBe('Point Bindings')
    expect(i18n.global.t('节拍校准（实测 → 仿真）')).toBe('Cycle-Time Calibration (measured → sim)')
    expect(
      i18n.global.t('校准已回写：{scenario} / {station} → {dist}', { scenario: 'scn_a', station: 'st_1', dist: 'normal' }),
    ).toBe('Calibration written back: scn_a / st_1 → normal')
    expect(i18n.global.t('待机')).toBe('Idle')
  })
})
