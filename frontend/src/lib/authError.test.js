import { describe, expect, it } from 'vitest'
import { friendlyAuthError } from './authError'

const REFUSED = 'Invalid username or password.'
const say = (response) => friendlyAuthError({ response }, REFUSED)

describe('what a failed log-in says', () => {
  it.each([
    ['no answer', undefined, 'Check your connection and try again.'],
    ['a refusal', { status: 401 }, REFUSED],
    ['a bad request', { status: 400 }, REFUSED],
    ['a server fault', { status: 502, data: { message: 'nginx' } }, 'Something is wrong on our side. Please try again in a minute.'],
    ['too many tries', { status: 429, data: { message: 'Wait ten minutes.' } }, 'Wait ten minutes.'],
    ['a closed account', { status: 403, data: { message: 'This account is suspended.' } }, 'This account is suspended.'],
  ])('%s', (_name, response, words) => expect(say(response)).toBe(words))
})
