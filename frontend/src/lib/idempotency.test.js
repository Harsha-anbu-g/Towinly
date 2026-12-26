import { describe, it, expect, beforeEach } from 'vitest'
import {
  attachIdempotencyKey,
  settleIdempotencyKey,
  resetIdempotencyKeys,
  IDEMPOTENCY_HEADER,
} from './idempotency'

const send = (content, extra = {}) => ({
  method: 'post',
  url: '/messages/c1/send',
  data: { content },
  headers: {},
  ...extra,
})

describe('idempotency keys', () => {
  beforeEach(() => resetIdempotencyKeys())

  it('puts a key on every write', () => {
    const config = attachIdempotencyKey(send('Hello'))
    expect(config.headers[IDEMPOTENCY_HEADER]).toMatch(/.{8,}/)
  })

  it('leaves reads alone', () => {
    const config = attachIdempotencyKey({ method: 'get', url: '/messages/c1', headers: {} })
    expect(config.headers[IDEMPOTENCY_HEADER]).toBeUndefined()
  })

  it('reuses the key when the same write is retried after no answer', () => {
    const first = attachIdempotencyKey(send('Thank you'))
    settleIdempotencyKey(first, false) // the reply was lost
    const retry = attachIdempotencyKey(send('Thank you'))
    expect(retry.headers[IDEMPOTENCY_HEADER]).toBe(first.headers[IDEMPOTENCY_HEADER])
  })

  it('gives a new key once the write succeeded, so "ok" twice is two messages', () => {
    const first = attachIdempotencyKey(send('ok'))
    settleIdempotencyKey(first, true)
    const second = attachIdempotencyKey(send('ok'))
    expect(second.headers[IDEMPOTENCY_HEADER]).not.toBe(first.headers[IDEMPOTENCY_HEADER])
  })

  it('gives a different write its own key', () => {
    const a = attachIdempotencyKey(send('one'))
    settleIdempotencyKey(a, false)
    const b = attachIdempotencyKey(send('two'))
    expect(b.headers[IDEMPOTENCY_HEADER]).not.toBe(a.headers[IDEMPOTENCY_HEADER])
  })

  it('treats a retry after ten minutes as a new action', () => {
    const t0 = 1_000_000
    const first = attachIdempotencyKey(send('late'), t0)
    settleIdempotencyKey(first, false)
    const later = attachIdempotencyKey(send('late'), t0 + 11 * 60 * 1000)
    expect(later.headers[IDEMPOTENCY_HEADER]).not.toBe(first.headers[IDEMPOTENCY_HEADER])
  })

  it('skips file uploads, which the server skips too', () => {
    const form = new FormData()
    form.append('file', 'x')
    const config = attachIdempotencyKey({ method: 'put', url: '/profile/photo', data: form, headers: {} })
    expect(config.headers[IDEMPOTENCY_HEADER]).toBeUndefined()
  })

  it('never sends a second SOS as a retry of the first', () => {
    const sos = () => attachIdempotencyKey({ method: 'post', url: '/emergency/sos', data: null, headers: {} });
    expect(sos().headers[IDEMPOTENCY_HEADER]).toBeUndefined();
  });

  it('two writes that differ only after the question mark get their own keys', () => {
    const step = (from) => ({ method: 'post', url: '/reunions/r1/advance', params: { from }, headers: {} })
    const first = attachIdempotencyKey(step('PLANNED'))
    settleIdempotencyKey(first, false)
    const other = attachIdempotencyKey(step('INVITED'))
    expect(other.headers[IDEMPOTENCY_HEADER]).not.toBe(first.headers[IDEMPOTENCY_HEADER])
    const retry = attachIdempotencyKey(step('PLANNED'))
    expect(retry.headers[IDEMPOTENCY_HEADER]).toBe(first.headers[IDEMPOTENCY_HEADER])
  })

  const write = (method, url, data) => ({ method, url, data, headers: {} })
  it.each([
    ['block', ['post', '/blocks', { blockedUserId: 'u1' }], ['delete', '/blocks/u1']],
    ['pause', ['post', '/trust/c1/pause'], ['post', '/trust/c1/resume']],
    ['offer', ['post', '/needs/n1/apply'], ['delete', '/needs/n1/apply']],
    ['add a contact', ['post', '/emergency/contacts', { phone: '1' }], ['delete', '/emergency/contacts/k1']],
    ['ask to be friends', ['post', '/connections/request', { targetUserId: 'u1' }], ['delete', '/connections/c1']],
    ['close the box', ['post', '/passon/arm', {}], ['post', '/passon/undo', {}]],
    ['share', ['post', '/connections/c1/family-visibility', { visible: true }], ['post', '/connections/c1/family-visibility', { visible: false }]],
  ])('%s, undo it, do it again: the last one is a new action', (_name, act, undo) => {
    const lost = attachIdempotencyKey(write(...act))
    settleIdempotencyKey(lost, false)
    settleIdempotencyKey(attachIdempotencyKey(write(...undo)), true)
    const again = attachIdempotencyKey(write(...act))
    expect(again.headers[IDEMPOTENCY_HEADER]).not.toBe(lost.headers[IDEMPOTENCY_HEADER])
  })

  it('another message getting through does not turn a retry into a second message', () => {
    const lost = attachIdempotencyKey(send('Are you home?'))
    settleIdempotencyKey(lost, false)
    settleIdempotencyKey(attachIdempotencyKey(send('Hello')), true)
    const retry = attachIdempotencyKey(send('Are you home?'))
    expect(retry.headers[IDEMPOTENCY_HEADER]).toBe(lost.headers[IDEMPOTENCY_HEADER])
  })
})
