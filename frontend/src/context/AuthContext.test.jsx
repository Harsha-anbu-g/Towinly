import { beforeEach, describe, expect, it, vi } from 'vitest'
import { act, render, screen } from '@testing-library/react'

vi.mock('posthog-js', () => ({ default: { identify: vi.fn(), reset: vi.fn() } }))

import api from '../api/axios'
import { clearSession, SIGNED_OUT_EVENT } from '../lib/session'
import { AuthProvider } from './AuthContext'
import { useAuth } from './useAuth'

const tokenFor = (sub) => `x.${btoa(JSON.stringify({ sub, role: 'ELDER' }))}.x`
const Who = () => <p>{useAuth().user?.userId ?? 'nobody'}</p>
const otherTab = (token) => act(() => {
  if (token) localStorage.setItem('token', token)
  else localStorage.removeItem('token')
  window.dispatchEvent(new StorageEvent('storage', { key: 'token', newValue: token }))
})
const sentAs = async () => {
  let header
  await api.get('/x', { adapter: async (config) => { header = config.headers.Authorization; return { config, data: {}, status: 200 } } })
  return header
}

describe('two tabs in one browser', () => {
  beforeEach(() => {
    clearSession()
    localStorage.setItem('token', tokenFor('margaret'))
    document.body.innerHTML = ''
    render(<AuthProvider><Who /></AuthProvider>)
  })

  it('sends as the person on the page after someone else logs in on another tab', async () => {
    otherTab(tokenFor('rose'))
    expect(screen.getByText('margaret')).toBeInTheDocument()
    expect(await sentAs()).toBe(`Bearer ${tokenFor('margaret')}`)
  })

  it('logs out here when they log out on another tab', async () => {
    otherTab(null)
    expect(screen.getByText('nobody')).toBeInTheDocument()
    expect(await sentAs()).toBeUndefined()
  })

  it('keeps half-written words on the page and says so', () => {
    const told = vi.fn()
    window.addEventListener(SIGNED_OUT_EVENT, told, { once: true })
    const box = document.createElement('textarea')
    box.value = 'Dear Nina'
    document.body.append(box)
    box.dispatchEvent(new Event('input', { bubbles: true }))
    otherTab(null)
    expect(told).toHaveBeenCalled()
    expect(screen.getByText('margaret')).toBeInTheDocument()
  })

  it('sends nothing as the next person from a page that stayed open', async () => {
    const box = document.createElement('textarea')
    box.value = 'Dear Nina'
    document.body.append(box)
    box.dispatchEvent(new Event('input', { bubbles: true }))
    otherTab(null)
    otherTab(tokenFor('rose'))
    expect(screen.getByText('margaret')).toBeInTheDocument()
    expect(await sentAs()).toBeUndefined()
  })

  it('ends only this tab when its log-in is refused', async () => {
    window.history.pushState(null, '', '/dashboard')
    const box = document.createElement('textarea')
    box.value = 'Dear Nina'
    document.body.append(box)
    box.dispatchEvent(new Event('input', { bubbles: true }))
    otherTab(tokenFor('rose'))
    const refused = async (config) => { throw Object.assign(new Error('401'), { config, response: { status: 401 } }) }
    await expect(api.get('/x', { adapter: refused })).rejects.toThrow('401')
    expect(localStorage.getItem('token')).toBe(tokenFor('rose'))
    expect(await sentAs()).toBeUndefined()
  })
})
