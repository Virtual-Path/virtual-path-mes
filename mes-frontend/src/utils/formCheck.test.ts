import { describe, expect, it } from 'vitest'
import { normalizeFormCheckResult, runLocalFormCheck } from '@/utils/formCheck'

describe('runLocalFormCheck', () => {
  it('passes a valid material payload', () => {
    const result = runLocalFormCheck('material', {
      materialCode: 'RAW-001',
      materialName: 'Aluminium plate',
      materialType: 'RAW',
      unit: 'kg',
      spec: '1200x800x2mm',
      defaultPrice: 85.5,
      minStock: 50,
      maxStock: 500,
      status: 'ACTIVE',
      description: 'Verified raw material',
    })
    expect(result.status).toBe('pass')
    expect(result.score).toBe(100)
    expect(result.issues).toHaveLength(0)
  })

  it('reports material cross-field errors', () => {
    const result = runLocalFormCheck('material', {
      materialCode: 'RAW 001',
      materialName: 'test',
      materialType: '半成品',
      unit: 'kg',
      defaultPrice: -1,
      minStock: 100,
      maxStock: 10,
      status: 'ACTIVE',
    })
    const fields = Object.fromEntries(result.issues.map(i => [i.field, i.level]))
    expect(result.status).toBe('error')
    expect(fields.materialCode).toBe('error')
    expect(fields.materialType).toBe('error')
    expect(fields.defaultPrice).toBe('error')
    expect(fields.maxStock).toBe('error')
    expect(fields.materialName).toBe('warning')
  })

  it('validates BOM and BOM item rules', () => {
    const bom = runLocalFormCheck('bom', {
      bomCode: 'BOM 001',
      bomName: 'Phone shell',
      productId: '8',
      productQuantity: 0,
      version: 'release-one',
      status: 'PUBLISHED',
    }, { itemCount: 0 })
    const bomFields = Object.fromEntries(bom.issues.map(i => [i.field, i.level]))
    expect(bomFields.bomCode).toBe('error')
    expect(bomFields.productQuantity).toBe('error')
    expect(bomFields.version).toBe('warning')
    expect(bomFields.status).toBe('warning')

    const item = runLocalFormCheck('bomItem', {
      materialId: '3',
      quantity: 2,
      unit: 'kg',
      scrapRate: 120,
      sequence: 1.5,
    }, { materialUnit: 'pcs', existingMaterialIds: ['3'] })
    const itemFields = Object.fromEntries(item.issues.map(i => [i.field, i.level]))
    expect(itemFields.scrapRate).toBe('error')
    expect(itemFields.unit).toBe('warning')
    expect(itemFields.sequence).toBe('warning')
    expect(itemFields.materialId).toBe('warning')
  })

  it('validates inventory init and outbound adjustments', () => {
    const init = runLocalFormCheck('inventoryInit', {
      warehouse: '主仓库',
      batchNo: 'INIT BATCH',
      quantity: 10,
    }, { hasDuplicate: true })
    const initFields = Object.fromEntries(init.issues.map(i => [i.field, i.level]))
    expect(initFields.warehouse).toBe('error')
    expect(initFields.batchNo).toBe('warning')

    const adjust = runLocalFormCheck('inventoryAdjust', {
      mode: 'out',
      amount: 95,
      remark: '',
    }, { availableQuantity: 90 })
    const adjustFields = Object.fromEntries(adjust.issues.map(i => [i.field, i.level]))
    expect(adjustFields.amount).toBe('error')
    expect(adjustFields.remark).toBe('info')
  })
})

describe('normalizeFormCheckResult', () => {
  it('keeps valid fields and sanitizes unexpected values', () => {
    const result = normalizeFormCheckResult({
      success: true,
      status: 'warning',
      score: 120,
      summary: 'ok',
      issues: [
        { field: 'lineCode', level: 'warning', message: 'check code', suggestion: 'fix it' },
        { field: 'x', level: 'unknown', message: 'bad' },
      ],
      llm_used: true,
      ai_review: 'Looks fine',
    })
    expect(result.status).toBe('warning')
    expect(result.score).toBe(100)
    expect(result.source).toBe('ai')
    expect(result.llm_used).toBe(true)
    expect(result.ai_review).toBe('Looks fine')
    expect(result.issues).toHaveLength(2)
    expect(result.issues[1].level).toBe('info')
  })
})
