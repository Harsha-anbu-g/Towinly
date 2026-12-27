import { describe, expect, it } from 'vitest'
import { helpReason } from './helpReason'

const priya = { otherUserId: 'priya', type: 'SOCIAL' }
const request = (title, status, applications = [{ helperId: 'priya', status: 'ACCEPTED' }]) => ({ title, status, applications })

describe('helpReason', () => {
  it('names the help going on now, ahead of an older finished one', () => {
    expect(helpReason(priya, [request('Fix the tap', 'COMPLETED'), request('Weekly grocery shopping', 'ASSIGNED')]))
      .toBe('(Weekly grocery shopping)')
  })

  it('says so when the help is already finished', () => {
    expect(helpReason(priya, [request('Fix the tap', 'COMPLETED')])).toBe('(Helped with “Fix the tap”)')
  })

  it('never names an offer that was not accepted, a cancelled request or one with someone else', () => {
    expect(helpReason(priya, [
      request('Ride', 'OPEN', [{ helperId: 'priya', status: 'PENDING' }]),
      request('Tap', 'CANCELLED'),
      request('Chess', 'ASSIGNED', [{ helperId: 'tom', status: 'ACCEPTED' }]),
      { title: 'No offers yet', status: 'OPEN' },
    ])).toBe('(Friends)')
  })

  it('falls back to the kind of friendship', () => {
    expect(helpReason({ ...priya, type: 'SERVICE' }, [])).toBe('(Started from a help request)')
    expect(helpReason(priya, [])).toBe('(Friends)')
  })

  it('stays quiet until the requests are known', () => {
    expect(helpReason(priya, null)).toBeNull()
  })

  it('reads the helper side from their own accepted offers', () => {
    const rose = { otherUserId: 'rose', type: 'SOCIAL' }
    const offer = { elderId: 'rose', title: 'New phone', status: 'ASSIGNED', myApplicationStatus: 'ACCEPTED' }
    expect(helpReason(rose, [offer], 'helper')).toBe('(New phone)')
    expect(helpReason(rose, [{ ...offer, myApplicationStatus: 'PENDING' }], 'helper')).toBe('(Friends)')
  })
})
