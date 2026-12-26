import { describe, expect, it } from 'vitest'
import type { DispatchBatch, DispatchWhitelist } from '@/api/dispatch'
import {
  WHITELIST_DATA_TYPES,
  batchActions,
  batchStatusLabelKey,
  batchStatusTagType,
  commandStatusLabelKey,
  commandStatusTagType,
  countCommands,
  emptyWhitelistForm,
  formatDateTime,
  formatEventDetail,
  parseScenarioJson,
  scenarioParseError,
  validateWhitelistForm,
  whitelistToForm,
} from './helpers'

describe('dispatch helpers', () => {
  it('maps batch statuses to tag types and labels', () => {
    expect(batchStatusTagType('COMPLETED')).toBe('success')
    expect(batchStatusTagType('FAILED')).toBe('danger')
    expect(batchStatusTagType('APPROVED')).toBe('primary')
    expect(batchStatusTagType('DRY_RUN')).toBe('warning')
    expect(batchStatusTagType('DISPATCHING')).toBe('warning')
    expect(batchStatusTagType('DRAFT')).toBe('info')
    expect(batchStatusTagType('ROLLED_BACK')).toBe('info')
    expect(batchStatusTagType(null)).toBe('info')

    expect(batchStatusLabelKey('DRAFT')).toBe('草稿')
    expect(batchStatusLabelKey('dry_run')).toBe('已干跑')
    expect(batchStatusLabelKey('APPROVED')).toBe('已审批')
    expect(batchStatusLabelKey('DISPATCHING')).toBe('下发中')
    expect(batchStatusLabelKey('COMPLETED')).toBe('已完成')
    expect(batchStatusLabelKey('FAILED')).toBe('失败')
    expect(batchStatusLabelKey('ROLLED_BACK')).toBe('已回滚')
    expect(batchStatusLabelKey('CUSTOM')).toBe('CUSTOM')
    expect(batchStatusLabelKey('')).toBe('-')
  })

  it('maps command statuses to tag types and labels', () => {
    expect(commandStatusTagType('ACKED')).toBe('success')
    expect(commandStatusTagType('FAILED')).toBe('danger')
    expect(commandStatusTagType('SENT')).toBe('warning')
    expect(commandStatusTagType('PENDING')).toBe('info')
    expect(commandStatusTagType('ROLLED_BACK')).toBe('info')
    expect(commandStatusLabelKey('PENDING')).toBe('待发送')
    expect(commandStatusLabelKey('sent')).toBe('已发送')
    expect(commandStatusLabelKey('ACKED')).toBe('已确认')
    expect(commandStatusLabelKey('FAILED')).toBe('失败')
    expect(commandStatusLabelKey('ROLLED_BACK')).toBe('已回滚')
    expect(commandStatusLabelKey('other')).toBe('OTHER')
  })

  it('derives available actions from the batch state machine', () => {
    expect(batchActions('DRAFT')).toEqual({ canDryRun: true, canApprove: true, canDispatch: false, canRollback: false })
    expect(batchActions('DRY_RUN')).toEqual({ canDryRun: true, canApprove: true, canDispatch: false, canRollback: false })
    expect(batchActions('APPROVED')).toEqual({ canDryRun: false, canApprove: false, canDispatch: true, canRollback: false })
    expect(batchActions('DISPATCHING')).toEqual({ canDryRun: false, canApprove: false, canDispatch: false, canRollback: false })
    expect(batchActions('COMPLETED')).toEqual({ canDryRun: false, canApprove: false, canDispatch: false, canRollback: true })
    expect(batchActions('FAILED')).toEqual({ canDryRun: false, canApprove: false, canDispatch: false, canRollback: true })
    expect(batchActions('ROLLED_BACK')).toEqual({ canDryRun: false, canApprove: false, canDispatch: false, canRollback: false })
    expect(batchActions(undefined)).toEqual({ canDryRun: false, canApprove: false, canDispatch: false, canRollback: false })
  })

  it('parses Scenario JSON text and reports localised errors', () => {
    const ok = parseScenarioJson('{"scenarioId":"line-mes-01","zones":[]}')
    expect(ok.ok).toBe(true)
    if (ok.ok) expect(ok.scenario.scenarioId).toBe('line-mes-01')

    const t = (key: string, params?: Record<string, unknown>) => `${key}${params ? JSON.stringify(params) : ''}`
    const empty = parseScenarioJson('   ')
    expect(empty).toEqual({ ok: false, code: 'EMPTY' })
    expect(scenarioParseError(empty as never, t)).toBe('请输入 Scenario JSON')

    const notObject = parseScenarioJson('[1,2]')
    expect(notObject).toEqual({ ok: false, code: 'NOT_OBJECT' })
    expect(scenarioParseError(notObject as never, t)).toBe('Scenario JSON 必须是对象')

    const syntax = parseScenarioJson('{bad')
    expect(syntax.ok).toBe(false)
    if (!syntax.ok) {
      expect(syntax.code).toBe('SYNTAX')
      expect(scenarioParseError(syntax, t)).toContain('JSON 格式错误：{message}')
    }
  })

  it('formats timestamps and event details', () => {
    expect(formatDateTime(undefined)).toBe('-')
    expect(formatDateTime('')).toBe('-')
    expect(formatDateTime('not-a-date')).toBe('not-a-date')
    expect(formatDateTime('2026-12-25T10:20:30')).toBe('2026-12-25 10:20:30')
    expect(formatEventDetail(undefined)).toBe('')
    expect(formatEventDetail('plain')).toBe('plain')
    expect(formatEventDetail({ a: 1 })).toBe('{"a":1}')
  })

  it('validates whitelist forms and mirrors the backend rules', () => {
    expect(WHITELIST_DATA_TYPES[0]).toBe('*')
    expect(WHITELIST_DATA_TYPES).toContain('UInt16')

    expect(validateWhitelistForm(emptyWhitelistForm())).toBe('请输入设备 ID')
    expect(validateWhitelistForm({ ...emptyWhitelistForm(), deviceId: 'bad device' })).toBe('设备 ID 格式不合法')
    expect(validateWhitelistForm({ ...emptyWhitelistForm(), deviceId: 'line-mes-01' })).toBe('请输入地址或前缀模式')
    expect(
      validateWhitelistForm({ ...emptyWhitelistForm(), deviceId: 'line-mes-01', addressPattern: 'bad pattern!' }),
    ).toBe('地址模式格式不合法（示例：holding:40001 或 holding:400*）')
    expect(
      validateWhitelistForm({ ...emptyWhitelistForm(), deviceId: 'line-mes-01', addressPattern: 'holding:400*' }),
    ).toBeNull()
    expect(validateWhitelistForm({ ...emptyWhitelistForm(), deviceId: 'PLC-01', addressPattern: '*' })).toBeNull()

    const entry: DispatchWhitelist = {
      id: '3',
      deviceId: 'line-mes-01',
      addressPattern: 'holding:*',
      dataType: '*',
      enabled: false,
      remark: 'demo',
    }
    expect(whitelistToForm(entry)).toEqual({
      id: '3',
      deviceId: 'line-mes-01',
      addressPattern: 'holding:*',
      dataType: '*',
      enabled: false,
      remark: 'demo',
    })
    expect(whitelistToForm({ ...entry, remark: undefined })).toMatchObject({ remark: '' })
  })

  it('counts commands per status', () => {
    const batch = {
      commands: [
        { status: 'ACKED' },
        { status: 'acked' },
        { status: 'FAILED' },
        { status: 'PENDING' },
      ],
    } as unknown as DispatchBatch
    expect(countCommands(batch)).toEqual({ ACKED: 2, FAILED: 1, PENDING: 1 })
    expect(countCommands({ commands: [] } as unknown as DispatchBatch)).toEqual({})
  })
})
