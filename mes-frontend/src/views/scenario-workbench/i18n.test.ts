import { afterEach, describe, expect, it } from 'vitest'
import { hasTranslation, i18n } from '@/i18n'

const USED_KEYS = [
  '方案工作台',
  '基于离散事件仿真评估产能方案，支持方案校验、快照、仿真对比与 AI 方案生成',
  'JSON 导入',
  'AI 生成方案',
  'AI 方案生成',
  '校验',
  '查看 JSON',
  '运行仿真',
  '快照',
  '方案列表',
  '方案 ID',
  '方案名称',
  '工位数',
  '产品数',
  '订单数',
  '暂无方案，点击“JSON 导入”创建或使用“AI 生成方案”',
  '仿真运行与对比',
  '全部方案',
  '运行 ID',
  '所属方案',
  '种子',
  'KPI 摘要',
  '对比所选 ({n})',
  '已选择 {n} 个运行',
  '请至少选择两个运行进行对比',
  '方案校验',
  '方案校验通过',
  '方案校验未通过',
  'Schema 版本',
  '错误 {errors} / 警告 {warnings} / 信息 {infos}',
  '违规项（{n}）',
  '违规明细',
  '规则编码',
  '关联实体',
  '问题描述',
  '修复建议',
  '未发现违规项',
  '方案 JSON',
  '复制 JSON',
  '已复制 JSON',
  '仿真结果',
  'KPI 指标',
  '暂无 KPI 数据',
  '事件日志引用',
  '场景快照',
  '快照标签',
  '请输入快照标签',
  '创建快照',
  '快照 ID',
  '暂无快照',
  '导入方案 JSON',
  '粘贴方案 JSON，或选择 .json 文件',
  '选择 .json 文件',
  '请输入方案 JSON',
  '方案 JSON 必须是对象',
  'JSON 格式错误：{message}',
  '方案已导入：{id}',
  '候选方案（{n}）',
  '暂无候选方案',
  '开始生成',
  '生成中，请稍候...',
  'AI 生成结果',
  '推荐方案',
  '通过校验',
  '未通过校验',
  '评分',
  '生成完成：共 {n} 个候选方案',
  '审批状态',
  '已批准',
  '未批准',
  '批准',
  '批准人',
  '批准时间',
  '批准运行',
  '确认批准',
  '确认批准编排运行 {runId}？批准后将记录审批人与批准时间。',
  '方案运行已批准',
  '批准失败',
  '方案对比',
  '基准',
  '基准值',
  '较基准变化',
  '对比数据为空',
  'KPI 对比',
  '工位利用率对比',
  '吞吐量',
  '利用率',
  '在制品',
  '周期时间',
  '交付周期',
  '准时交付率',
  '延误时间',
  '完工时间',
  '瓶颈工位',
  '错误',
  '警告',
  '信息',
]

afterEach(() => {
  i18n.global.locale.value = 'zh-CN'
})

describe('Scenario Workbench i18n', () => {
  it('registers English translations for every workbench key', () => {
    for (const key of USED_KEYS) {
      expect(hasTranslation(key), `missing en-US translation for ${key}`).toBe(true)
    }
  })

  it('falls back to the Chinese source text in zh-CN and uses the dictionary in en-US', () => {
    i18n.global.locale.value = 'zh-CN'
    expect(i18n.global.t('方案工作台')).toBe('方案工作台')
    expect(i18n.global.t('对比所选 ({n})', { n: 2 })).toBe('对比所选 (2)')

    i18n.global.locale.value = 'en-US'
    expect(i18n.global.t('方案工作台')).toBe('Scenario Workbench')
    expect(i18n.global.t('对比所选 ({n})', { n: 2 })).toBe('Compare Selected (2)')
    expect(i18n.global.t('错误 {errors} / 警告 {warnings} / 信息 {infos}', { errors: 1, warnings: 2, infos: 0 })).toBe(
      'Errors: 1 / Warnings: 2 / Info: 0',
    )
  })
})
