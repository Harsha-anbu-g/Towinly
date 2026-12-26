import { beforeEach, describe, expect, it, vi } from 'vitest'
import { act, render, screen } from '@testing-library/react'

vi.mock('posthog-js', () => ({ default: { identify: vi.fn(), reset: vi.fn() } }))

import { BrowserRouter } from 'react-router-dom'
import api from '../api/axios'
import SignedOutNotice from '../components/SignedOutNotice'
import { openSession, resetTab, SIGNED_OUT_EVENT } from '../lib/session'
import { AuthProvider } from './AuthContext'
import { useAuth } from './useAuth'

const tokenFor = (sub, n) => `x.${btoa(JSON.stringify({ sub, role: 'ELDER', n }))}.x`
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
    resetTab()
    sessionStorage.removeItem('sessionExpired')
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
    expect(sessionStorage.getItem('sessionExpired')).toBe('1')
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
    expect(sessionStorage.getItem('sessionExpired')).toBeNull()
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

  it('moves to the new log-in when the same person changed the password on another tab', async () => {
    otherTab(tokenFor('margaret', 2))
    expect(screen.getByText('margaret')).toBeInTheDocument()
    expect(await sentAs()).toBe(`Bearer ${tokenFor('margaret', 2)}`)
  })

  it('stays logged in when an older request is refused after that', async () => {
    window.history.pushState(null, '', '/dashboard')
    const refusedLate = async (config) => {
      otherTab(tokenFor('margaret', 2))
      throw Object.assign(new Error('401'), { config, response: { status: 401 } })
    }
    await expect(api.get('/x', { adapter: refusedLate })).rejects.toThrow('401')
    expect(await sentAs()).toBe(`Bearer ${tokenFor('margaret', 2)}`)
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

  const comeBack = (saved) => act(() => {
    if (saved) localStorage.setItem('token', saved)
    else localStorage.removeItem('token')
    window.dispatchEvent(Object.assign(new Event('pageshow'), { persisted: true }))
  })

  it('does not bring back a page of someone who logged out meanwhile', async () => {
    comeBack(tokenFor('rose'))
    expect(screen.getByText('nobody')).toBeInTheDocument()
    expect(await sentAs()).toBeUndefined()
    expect(localStorage.getItem('token')).toBe(tokenFor('rose'))
    expect(sessionStorage.getItem('sessionExpired')).toBe('1')
  })

  it('brings back the page when the same person is still logged in', async () => {
    comeBack(tokenFor('margaret', 2))
    expect(screen.getByText('margaret')).toBeInTheDocument()
    expect(await sentAs()).toBe(`Bearer ${tokenFor('margaret', 2)}`)
  })

  it('leaves the next log-in alone when the news of a log-out comes late', () => {
    localStorage.setItem('token', tokenFor('rose'))
    act(() => { window.dispatchEvent(new StorageEvent('storage', { key: 'token', newValue: null })) })
    expect(screen.getByText('nobody')).toBeInTheDocument()
    expect(localStorage.getItem('token')).toBe(tokenFor('rose'))
  })
})

describe('a log-in that has run out', () => {
  it('ends only its own tab when the page is drawn again', () => {
    resetTab()
    const old = `x.${btoa(JSON.stringify({ sub: 'margaret', role: 'ELDER', exp: 1 }))}.x`
    localStorage.setItem('token', old)
    openSession()
    localStorage.setItem('token', tokenFor('rose'))
    render(<AuthProvider><Who /></AuthProvider>)
    expect(screen.getByText('nobody')).toBeInTheDocument()
    expect(localStorage.getItem('token')).toBe(tokenFor('rose'))
  })
})

describe('the notice that you were logged out', () => {
  it('goes away once the same person is logged in again, and stays for anyone else', () => {
    resetTab()
    localStorage.setItem('token', tokenFor('margaret'))
    document.body.innerHTML = ''
    window.history.pushState(null, '', '/pass-on')
    render(<AuthProvider><BrowserRouter><SignedOutNotice /></BrowserRouter></AuthProvider>)
    const box = document.createElement('textarea')
    box.value = 'Dear Nina'
    document.body.append(box)
    box.dispatchEvent(new Event('input', { bubbles: true }))
    otherTab(null)
    expect(screen.getByText(/You have been logged out/)).toBeInTheDocument()
    otherTab(tokenFor('rose'))
    expect(screen.getByText(/You have been logged out/)).toBeInTheDocument()
    otherTab(tokenFor('margaret', 2))
    expect(screen.queryByText(/You have been logged out/)).toBeNull()
  })
})
