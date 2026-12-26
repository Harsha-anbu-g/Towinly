import { describe, it, expect, vi, beforeEach } from 'vitest'
import { act, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Routes, Route, useLocation } from 'react-router-dom'

const auth = { user: null }
vi.mock('../api/axios', () => ({ default: { get: vi.fn(), post: vi.fn() } }))
vi.mock('../context/useAuth', () => ({ useAuth: () => ({ user: auth.user, logout: vi.fn() }) }))
vi.mock('../context/useToast', () => ({ useToast: () => ({ toast: { success: vi.fn(), error: vi.fn() } }) }))
vi.mock('../context/useTheme', () => ({ useTheme: () => ({ theme: 'day', toggleTheme: vi.fn() }) }))

import api from '../api/axios'
import { SosProvider } from '../context/SosContext'
import Notifications from './Notifications'

const old = '2026-01-01T10:00:00'
let answers
let person = 0

const Where = () => { const l = useLocation(); return <p>at {l.pathname + l.search}</p> }
const open = () => render(
  <MemoryRouter initialEntries={['/notifications']}>
    <SosProvider>
      <Routes>
        <Route path="/notifications" element={<Notifications />} />
        <Route path="*" element={<Where />} />
      </Routes>
    </SosProvider>
  </MemoryRouter>,
)
const signIn = (role) => { person += 1; auth.user = { userId: `u${person}`, role } }
const bell = (name) => screen.findByRole('link', { name })

beforeEach(() => {
  localStorage.clear()
  window.innerWidth = 1280
  answers = {}
  api.get.mockImplementation((url) => {
    const answer = answers[url]
    return answer instanceof Error ? Promise.reject(answer) : Promise.resolve({ data: answer ?? [] })
  })
})

describe('Notifications', () => {
  it('counts only what waits for an answer on a first visit, and lists the rest quietly', async () => {
    signIn('ELDER')
    answers['/connections'] = [
      { id: 'a', type: 'SOCIAL', status: 'PENDING', initiatedByMe: false, otherUserName: 'Priya', createdAt: old },
      { id: 'b', type: 'SOCIAL', status: 'ACTIVE', otherUserName: 'David', createdAt: old, unreadCount: 0 },
    ]
    answers['/needs/mine?size=50'] = { content: [{ id: 'n', status: 'OPEN', title: 'Shopping', createdAt: old,
      applications: [{ helperId: 'h', helperName: 'Nina', status: 'PENDING' }] }] }
    open()
    expect(await screen.findByText('Priya wants to be your friend')).toBeInTheDocument()
    expect(screen.getByText('You and David are now friends')).toBeInTheDocument()
    expect(screen.getByText('Nina offered to help with "Shopping"')).toBeInTheDocument()
    expect(await bell('Notifications, 2 new')).toHaveAttribute('href', '/notifications')
  })

  it('clears one notification when it is opened, and remembers that', async () => {
    const person = userEvent.setup()
    signIn('HELPER')
    answers['/connections'] = [
      { id: 'a', type: 'SOCIAL', status: 'PENDING', initiatedByMe: false, otherUserName: 'Rose', createdAt: old },
    ]
    const first = open()
    await bell('Notifications, 1 new')
    await person.click(screen.getByRole('link', { name: /Rose wants to be your friend/ }))
    expect(screen.getByText('at /dashboard?tab=requests&fseg=invites')).toBeInTheDocument()
    first.unmount()
    open()
    expect(await screen.findByText('Rose wants to be your friend')).toBeInTheDocument()
    expect(await bell('Notifications')).toBeInTheDocument()
  })

  it('says a failed load failed instead of saying nothing is new', async () => {
    const person = userEvent.setup()
    signIn('ELDER')
    answers['/connections'] = new Error('offline')
    open()
    expect(await screen.findByRole('alert', { name: '' })).toBeInTheDocument()
    expect(screen.queryByText(/Nothing new right now/)).not.toBeInTheDocument()
    answers['/connections'] = []
    await person.click(await screen.findByRole('button', { name: 'Try again' }))
    expect(await screen.findByText(/Nothing new right now/)).toBeInTheDocument()
  })

  it('never shows one person the notifications of the last one', async () => {
    signIn('ELDER')
    answers['/connections'] = [
      { id: 'a', type: 'SOCIAL', status: 'PENDING', initiatedByMe: false, otherUserName: 'Priya', createdAt: old },
    ]
    const first = open()
    await screen.findByText('Priya wants to be your friend')
    first.unmount()
    signIn('ELDER')
    answers['/connections'] = []
    open()
    expect(screen.queryByText('Priya wants to be your friend')).not.toBeInTheDocument()
    await waitFor(() => expect(screen.getByText(/Nothing new right now/)).toBeInTheDocument())
  })

  it('takes a family member to the news list for an SOS', async () => {
    signIn('FAMILY')
    answers['/family/alerts'] = { alerts: [{ id: 'x', type: 'SOS', elderName: 'Margaret', body: 'Pressed the SOS button', createdAt: old }] }
    open()
    expect(await screen.findByRole('link', { name: /Margaret: Pressed the SOS button/ })).toHaveAttribute('href', '/family-home?tab=news')
  })

  it('keeps old news quiet when one is opened after a partly failed first load', async () => {
    const person = userEvent.setup()
    signIn('ELDER')
    answers['/connections'] = [
      { id: 'a', type: 'SOCIAL', status: 'PENDING', initiatedByMe: false, otherUserName: 'Priya', createdAt: old },
    ]
    answers['/reviews/mine'] = [{ id: 'r', reviewerName: 'David', createdAt: old }]
    answers['/family/alerts'] = new Error('offline')
    const first = open()
    await person.click(await screen.findByRole('link', { name: /Priya wants/ }))
    first.unmount()
    answers['/family/alerts'] = { alerts: [] }
    open()
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Try again' })).not.toBeInTheDocument())
    expect(screen.getByText('David wrote you a review')).toBeInTheDocument()
    expect(await bell('Notifications')).toBeInTheDocument()
  })

  it('counts a friend request again when the same person asks a second time', async () => {
    const person = userEvent.setup()
    signIn('ELDER')
    const ask = { id: 'a', type: 'SOCIAL', status: 'PENDING', initiatedByMe: false, otherUserName: 'Priya', createdAt: old }
    answers['/connections'] = [ask]
    const first = open()
    await bell('Notifications, 1 new')
    await person.click(screen.getByRole('link', { name: /Priya wants/ }))
    first.unmount()
    answers['/connections'] = [{ ...ask, createdAt: '2026-02-01T10:00:00' }]
    open()
    expect(await bell('Notifications, 1 new')).toBeInTheDocument()
  })

  it('counts a new friend only for the person who asked', async () => {
    signIn('ELDER')
    const first = open()
    await screen.findByText(/Nothing new right now/)
    first.unmount()
    answers['/connections'] = [
      { id: 'a', type: 'SOCIAL', status: 'ACTIVE', initiatedByMe: false, otherUserName: 'Priya', createdAt: old },
      { id: 'b', type: 'SOCIAL', status: 'ACTIVE', initiatedByMe: true, otherUserName: 'David', createdAt: old },
    ]
    open()
    expect(await bell('Notifications, 1 new')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /^New.*David/ })).toBeInTheDocument()
  })

  it('stops waiting for one source that never answers and shows the rest', async () => {
    vi.useFakeTimers()
    try {
      signIn('ELDER')
      answers['/connections'] = [
        { id: 'a', type: 'SOCIAL', status: 'PENDING', initiatedByMe: false, otherUserName: 'Priya', createdAt: old },
      ]
      const usual = api.get.getMockImplementation()
      api.get.mockImplementation((url) => (url === '/reviews/mine' ? new Promise(() => {}) : usual(url)))
      open()
      await act(() => vi.advanceTimersByTimeAsync(10_100))
      expect(screen.getByText('Priya wants to be your friend')).toBeInTheDocument()
      expect(screen.getByRole('button', { name: 'Try again' })).toBeInTheDocument()
    } finally {
      vi.useRealTimers()
    }
  })

  it('counts a later SOS, and remembers a click, while another source keeps failing', async () => {
    const person = userEvent.setup()
    signIn('ELDER')
    answers['/reviews/mine'] = new Error('offline')
    answers['/connections'] = [
      { id: 'a', type: 'SOCIAL', status: 'PENDING', initiatedByMe: false, otherUserName: 'Priya', createdAt: old },
    ]
    answers['/family/alerts'] = { alerts: [] }
    const first = open()
    await person.click(await screen.findByRole('link', { name: /Priya wants/ }))
    expect(localStorage.getItem(`towinly_seen_${auth.user.userId}_notifications`)).toContain('conn:a:PENDING')
    first.unmount()
    answers['/family/alerts'] = { alerts: [{ id: 'x', type: 'SOS', elderName: 'Margaret', body: 'Pressed the SOS button', createdAt: old }] }
    open()
    expect(await bell('Notifications, 1 new')).toBeInTheDocument()
  })

  it('counts an SOS from the last day on a first visit, and leaves an old one quiet', async () => {
    signIn('FAMILY')
    const now = new Date().toISOString().slice(0, 19)
    answers['/family/alerts'] = { alerts: [
      { id: 'x', type: 'SOS', elderName: 'Margaret', body: 'Pressed the SOS button', createdAt: now },
      { id: 'y', type: 'SOS', elderName: 'Harold', body: 'Pressed the SOS button', createdAt: old },
    ] }
    open()
    expect(await bell('Notifications, 1 new')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /^New.*Margaret/ })).toBeInTheDocument()
  })
})
