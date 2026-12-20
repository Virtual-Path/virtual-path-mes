import { describe, expect, it, vi } from 'vitest'

vi.mock('./index', () => ({ default: vi.fn() }))

import { toList } from './dashboard'

describe('toList', () => {
  it('returns a bare array as-is', () => {
    expect(toList([1, 2, 3])).toEqual([1, 2, 3])
  })
  it('unwraps { value: [...] }', () => {
    expect(toList({ value: ['a'] })).toEqual(['a'])
  })
  it('unwraps { data: [...] }', () => {
    expect(toList({ data: ['b'] })).toEqual(['b'])
  })
  it('unwraps { data: { value: [...] } }', () => {
    expect(toList({ data: { value: ['c'] } })).toEqual(['c'])
  })
  it('returns [] for null and undefined', () => {
    expect(toList(null)).toEqual([])
    expect(toList(undefined)).toEqual([])
  })
  it('returns [] for empty or malformed shapes', () => {
    expect(toList({})).toEqual([])
    expect(toList({ value: undefined })).toEqual([])
    expect(toList({ data: {} })).toEqual([])
    expect(toList([])).toEqual([])
  })
  it('prefers value over data when both are present', () => {
    expect(toList({ value: [1], data: [2] })).toEqual([1])
  })
})
