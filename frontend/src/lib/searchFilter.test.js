import { describe, expect, it } from 'vitest'
import { filterByQuery } from './searchFilter'

const people = [{ name: 'Renée Dubois' }, { name: 'Harsha' }, { name: null }]
const names = p => [p.name]

describe('filterByQuery', () => {
  it('keeps everything for a blank search', () => {
    expect(filterByQuery(people, '  ', names)).toBe(people)
  })

  it('ignores case, accents and outer spaces', () => {
    expect(filterByQuery(people, ' RENEE ', names)).toEqual([people[0]])
  })

  it('returns nothing when no text matches', () => {
    expect(filterByQuery(people, 'zz', names)).toEqual([])
  })
})
