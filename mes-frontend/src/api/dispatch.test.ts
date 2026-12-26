import { beforeEach, describe, expect, it, vi } from 'vitest'

const mocks = vi.hoisted(() => ({
  get: vi.fn(),
  post: vi.fn(),
  put: vi.fn(),
  patch: vi.fn(),
  del: vi.fn(),
}))

vi.mock('./index', () => ({
  default: {
    get: mocks.get,
    post: mocks.post,
    put: mocks.put,
    patch: mocks.patch,
    delete: mocks.del,
  },
}))

import {
  DISPATCH_STATUSES,
  apiErrorMessage,
  approveDispatchBatch,
  createDispatchBatch,
  createWhitelist,
  deleteWhitelist,
  dispatchDispatchBatch,
  dryRunDispatchBatch,
  getDispatchBatch,
  listDispatchBatches,
  listWhitelist,
  normalizeBatch,
  normalizeBatchStatus,
  normalizeBatches,
  normalizeCommand,
  normalizeCommandStatus,
  normalizeEvent,
  normalizeWhitelist,
  normalizeWhitelists,
  rollbackDispatchBatch,
  setWhitelistEnabled,
  toList,
  unwrapData,
  updateWhitelist,
} from './dispatch'

beforeEach(() => {
  vi.clearAllMocks()
})

describe('dispatch normalisers', () => {
  it('unwraps Result envelopes and list containers', () => {
    expect(unwrapData({ code: 200, message: 'success', data: { id: '1' } })).toEqual({ id: '1' })
    expect(unwrapData({ data: { data: [1, 2] } })).toEqual([1, 2])
    expect(unwrapData({ code: 200, data: null })).toBeNull()
    expect(unwrapData('plain')).toBe('plain')

    expect(toList([1, 2])).toEqual([1, 2])
    expect(toList({ code: 200, data: [{ id: 1 }] })).toEqual([{ id: 1 }])
    expect(toList({ items: ['a'] })).toEqual(['a'])
    expect(toList({ records: ['b'] })).toEqual(['b'])
    expect(toList({ code: 200, data: { list: ['c'] } })).toEqual(['c'])
    expect(toList({ code: 200, data: { foo: 'bar' } })).toEqual([])
    expect(toList(null)).toEqual([])
    expect(toList('nope')).toEqual([])
  })

  it('normalises command statuses and defaults', () => {
    expect(normalizeCommandStatus('acked')).toBe('ACKED')
    expect(normalizeCommandStatus(' FAILED ')).toBe('FAILED')
    expect(normalizeCommandStatus('')).toBe('PENDING')
    expect(normalizeCommandStatus(undefined)).toBe('PENDING')
    expect(normalizeCommandStatus('weird')).toBe('WEIRD')

    expect(normalizeBatchStatus('dry_run')).toBe('DRY_RUN')
    expect(normalizeBatchStatus('rolled-back')).toBe('ROLLED_BACK')
    expect(normalizeBatchStatus(null)).toBe('DRAFT')
    expect(DISPATCH_STATUSES).toContain('ROLLED_BACK')
  })

  it('normalises commands from camelCase and snake_case payloads', () => {
    const camel = normalizeCommand({
      id: 11,
      batchId: 7,
      deviceId: 'PLC-01',
      address: 'holding:40001',
      dataType: 'UInt16',
      valueText: '50',
      previousValueText: '40',
      status: 'acked',
      idempotencyKey: 'dsp-7-001',
      sentAt: '2026-12-25T10:00:00',
      ackedAt: '2026-12-25T10:00:01',
      readbackValue: '50',
      errorMessage: null,
    })
    expect(camel).toMatchObject({
      id: '11',
      batchId: '7',
      deviceId: 'PLC-01',
      address: 'holding:40001',
      dataType: 'UInt16',
      valueText: '50',
      previousValueText: '40',
      status: 'ACKED',
      idempotencyKey: 'dsp-7-001',
      readbackValue: '50',
    })
    expect(camel.errorMessage).toBeUndefined()

    const snake = normalizeCommand({
      id: 'c-2',
      device_id: 'line-mes-01',
      address: 'holding:40011',
      data_type: '',
      value_text: 617,
      status: 'FAILED',
      error_message: 'Illegal data address',
      readback_value: '0',
    })
    expect(snake.deviceId).toBe('line-mes-01')
    expect(snake.dataType).toBe('UInt16')
    expect(snake.valueText).toBe('617')
    expect(snake.status).toBe('FAILED')
    expect(snake.errorMessage).toBe('Illegal data address')
    expect(snake.readbackValue).toBe('0')

    const empty = normalizeCommand(null)
    expect(empty.id).toBe('')
    expect(empty.status).toBe('PENDING')
    expect(empty.raw).toBeUndefined()
  })

  it('normalises events and batches with fallbacks', () => {
    expect(normalizeEvent({ time: '2026-12-25T10:00:00', event: 'CREATED', by: 'alice', payload: { n: 4 } })).toEqual({
      at: '2026-12-25T10:00:00',
      type: 'CREATED',
      actor: 'alice',
      detail: { n: 4 },
    })
    expect(normalizeEvent('weird')).toMatchObject({ type: 'EVENT' })

    const batch = normalizeBatch(
      {
        id: 7,
        scenario_id: 'line-mes-01',
        snapshot_id: 'snap-1',
        version: '2',
        status: 'approved',
        created_by: 'alice',
        approved_by: 'bob',
        note: 'demo',
        created_at: '2026-12-25T10:00:00',
        commands: [{ id: 1, address: 'holding:40001', valueText: '50', status: 'PENDING' }],
        events: [{ type: 'APPROVE', actor: 'bob' }],
      },
      'fallback',
    )
    expect(batch.id).toBe('7')
    expect(batch.scenarioId).toBe('line-mes-01')
    expect(batch.snapshotId).toBe('snap-1')
    expect(batch.version).toBe(2)
    expect(batch.status).toBe('APPROVED')
    expect(batch.createdBy).toBe('alice')
    expect(batch.approvedBy).toBe('bob')
    expect(batch.commands).toHaveLength(1)
    expect(batch.events[0].type).toBe('APPROVE')

    const bare = normalizeBatch({}, 'fallback-id')
    expect(bare.id).toBe('fallback-id')
    expect(bare.version).toBe(1)
    expect(bare.status).toBe('DRAFT')
    expect(bare.commands).toEqual([])
    expect(bare.events).toEqual([])
    expect(bare.raw).toBeUndefined()

    const list = normalizeBatches({ code: 200, data: [{ id: 1, status: 'DRAFT' }, { id: 2, status: 'COMPLETED' }] })
    expect(list.map((b) => b.id)).toEqual(['1', '2'])
    expect(list[1].status).toBe('COMPLETED')
    expect(normalizeBatches({ code: 200, data: null })).toEqual([])
  })

  it('normalises whitelist entries and accepts 0/1 booleans', () => {
    const numeric = normalizeWhitelist({
      id: 3,
      device_id: 'line-mes-01',
      address_pattern: 'holding:400*',
      data_type: '',
      enabled: 0,
      remark: 'demo',
    })
    expect(numeric).toMatchObject({
      id: '3',
      deviceId: 'line-mes-01',
      addressPattern: 'holding:400*',
      dataType: '*',
      enabled: false,
      remark: 'demo',
    })

    expect(normalizeWhitelist({ enabled: 1 }).enabled).toBe(true)
    expect(normalizeWhitelist({ enabled: 'false' }).enabled).toBe(false)
    expect(normalizeWhitelist({}).enabled).toBe(true)
    expect(normalizeWhitelist({}).dataType).toBe('*')
    expect(normalizeWhitelist({}).remark).toBeUndefined()

    expect(normalizeWhitelists({ code: 200, data: [{ id: 1 }, { id: 2 }] })).toHaveLength(2)
  })

  it('extracts readable API error messages', () => {
    expect(apiErrorMessage({ response: { data: { message: 'Whitelist violation: x' } } }, 'fallback')).toBe(
      'Whitelist violation: x',
    )
    expect(apiErrorMessage({ response: { data: { msg: 'from msg' } } }, 'fallback')).toBe('from msg')
    expect(apiErrorMessage(new Error('network down'), 'fallback')).toBe('network down')
    expect(apiErrorMessage(null, 'fallback')).toBe('fallback')
    expect(apiErrorMessage({ message: '   ' }, 'fallback')).toBe('fallback')
  })
})

describe('dispatch API calls', () => {
  const batchEnvelope = (overrides: Record<string, unknown> = {}) => ({
    code: 200,
    message: 'success',
    data: { id: 7, scenarioId: 'line-mes-01', status: 'DRAFT', version: 1, commands: [], events: [], ...overrides },
  })

  it('lists and fetches batches', async () => {
    mocks.get.mockResolvedValueOnce({ code: 200, data: [batchEnvelope().data] })
    const list = await listDispatchBatches()
    expect(mocks.get).toHaveBeenCalledWith('/dashboard/dispatch/batches', { params: {} })
    expect(list).toHaveLength(1)
    expect(list[0].id).toBe('7')

    mocks.get.mockResolvedValueOnce({ code: 200, data: [batchEnvelope({ status: 'COMPLETED' }).data] })
    await listDispatchBatches('COMPLETED')
    expect(mocks.get).toHaveBeenLastCalledWith('/dashboard/dispatch/batches', { params: { status: 'COMPLETED' } })

    mocks.get.mockResolvedValueOnce(batchEnvelope({ status: 'DRY_RUN' }))
    const detail = await getDispatchBatch('7')
    expect(mocks.get).toHaveBeenLastCalledWith('/dashboard/dispatch/batches/7')
    expect(detail.status).toBe('DRY_RUN')
  })

  it('creates batches and omits empty optional fields', async () => {
    mocks.post.mockResolvedValueOnce(batchEnvelope())
    const scenario = { scenarioId: 'line-mes-01', zones: [] }
    const created = await createDispatchBatch({ scenarioId: 'line-mes-01', scenario, snapshotId: 'snap-9', note: 'demo' })
    expect(mocks.post).toHaveBeenCalledWith('/dashboard/dispatch/batches', {
      scenario,
      scenarioId: 'line-mes-01',
      snapshotId: 'snap-9',
      note: 'demo',
    })
    expect(created.id).toBe('7')

    mocks.post.mockResolvedValueOnce(batchEnvelope())
    await createDispatchBatch({ scenario })
    expect(mocks.post).toHaveBeenLastCalledWith('/dashboard/dispatch/batches', { scenario })
  })

  it('drives the lifecycle endpoints with the right methods, URLs and headers', async () => {
    mocks.post.mockResolvedValue(batchEnvelope())
    await dryRunDispatchBatch('7')
    expect(mocks.post).toHaveBeenLastCalledWith('/dashboard/dispatch/batches/7/dry-run')

    await approveDispatchBatch('7', 'alice')
    expect(mocks.post).toHaveBeenLastCalledWith('/dashboard/dispatch/batches/7/approve', undefined, {
      headers: { 'X-Approved-By': 'alice' },
    })

    await dispatchDispatchBatch('7')
    expect(mocks.post).toHaveBeenLastCalledWith('/dashboard/dispatch/batches/7/dispatch')

    await rollbackDispatchBatch('7')
    expect(mocks.post).toHaveBeenLastCalledWith('/dashboard/dispatch/batches/7/rollback')
  })

  it('calls whitelist endpoints', async () => {
    mocks.get.mockResolvedValueOnce({ code: 200, data: [{ id: 1, deviceId: 'line-mes-01', addressPattern: 'holding:*' }] })
    const entries = await listWhitelist()
    expect(mocks.get).toHaveBeenLastCalledWith('/dashboard/dispatch/whitelist')
    expect(entries[0].enabled).toBe(true)

    mocks.post.mockResolvedValueOnce({ code: 200, data: { id: 2, deviceId: 'PLC-01', addressPattern: 'coil:*' } })
    const created = await createWhitelist({ deviceId: 'PLC-01', addressPattern: 'coil:*', enabled: true })
    expect(mocks.post).toHaveBeenLastCalledWith('/dashboard/dispatch/whitelist', {
      deviceId: 'PLC-01',
      addressPattern: 'coil:*',
      enabled: true,
    })
    expect(created.id).toBe('2')

    mocks.put.mockResolvedValueOnce({ code: 200, data: { id: 2, deviceId: 'PLC-01', addressPattern: 'holding:400*', enabled: true } })
    await updateWhitelist('2', { deviceId: 'PLC-01', addressPattern: 'holding:400*', enabled: true })
    expect(mocks.put).toHaveBeenLastCalledWith('/dashboard/dispatch/whitelist/2', {
      deviceId: 'PLC-01',
      addressPattern: 'holding:400*',
      enabled: true,
    })

    mocks.patch.mockResolvedValueOnce({ code: 200, data: { id: 2, enabled: false } })
    const toggled = await setWhitelistEnabled('2', false)
    expect(mocks.patch).toHaveBeenLastCalledWith('/dashboard/dispatch/whitelist/2/enabled', undefined, {
      params: { enabled: false },
    })
    expect(toggled.enabled).toBe(false)

    mocks.del.mockResolvedValueOnce({ code: 200 })
    await deleteWhitelist('2')
    expect(mocks.del).toHaveBeenLastCalledWith('/dashboard/dispatch/whitelist/2')
  })
})
