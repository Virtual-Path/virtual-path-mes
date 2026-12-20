import { describe, expect, it } from 'vitest'
import { idKey } from '@/utils/id'

describe('idKey', () => {
  it('normalizes numeric and string IDs', () => {
    expect(idKey(42)).toBe('42')
    expect(idKey('42')).toBe('42')
  })

  it('returns an empty string for empty values', () => {
    expect(idKey(null)).toBe('')
    expect(idKey(undefined)).toBe('')
  })

  it('keeps zero as a valid key', () => {
    expect(idKey(0)).toBe('0')
    expect(idKey('0')).toBe('0')
  })
})
