import { afterEach, describe, expect, it } from 'vitest'
import { hasTranslation, i18n } from '@/i18n'

const USED_KEYS = [
  '生产调度看板',
  '保存方案快照',
  '将当前排产方案对应仿真方案的快照保存到仿真场景，用于后续对比与回溯',
  '仿真方案',
  '请选择仿真方案',
  '暂无可选仿真方案',
  '加载仿真方案失败',
  '快照标签 / 备注',
  '请输入快照标签 / 备注',
  '请输入快照标签',
  '保存快照',
  '快照已保存：{id}',
  '快照保存失败',
  '关闭',
  '重试',
]

afterEach(() => {
  i18n.global.locale.value = 'zh-CN'
})

describe('Planning board snapshot i18n', () => {
  it('registers English translations for every snapshot dialog key', () => {
    for (const key of USED_KEYS) {
      expect(hasTranslation(key), `missing en-US translation for ${key}`).toBe(true)
    }
  })

  it('falls back to Chinese in zh-CN and uses the English dictionary in en-US', () => {
    i18n.global.locale.value = 'zh-CN'
    expect(i18n.global.t('保存方案快照')).toBe('保存方案快照')
    expect(i18n.global.t('快照已保存：{id}', { id: 'snap-9' })).toBe('快照已保存：snap-9')

    i18n.global.locale.value = 'en-US'
    expect(i18n.global.t('保存方案快照')).toBe('Save Scenario Snapshot')
    expect(i18n.global.t('快照已保存：{id}', { id: 'snap-9' })).toBe('Snapshot saved: snap-9')
    expect(i18n.global.t('请输入快照标签')).toBe('Enter a snapshot label')
    expect(i18n.global.t('生产调度看板')).toBe('Planning Board')
  })
})
