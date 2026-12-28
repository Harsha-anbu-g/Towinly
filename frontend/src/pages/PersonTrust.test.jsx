import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'

vi.mock('../api/axios', () => ({ default: { get: vi.fn(), post: vi.fn() } }))
vi.mock('../components/NavBar', () => ({ default: () => <nav /> }))
const me = vi.hoisted(() => ({ user: { userId: 'me', role: 'ELDER' } }))
vi.mock('../context/useAuth', () => ({ useAuth: () => me }))
vi.mock('../context/useToast', () => ({ useToast: () => ({ toast: {} }) }))

import api from '../api/axios'
import PersonTrust from './PersonTrust'
import UserProfile from './UserProfile'
import MessagesInbox from './MessagesInbox'


const open = (path) => render(
  <MemoryRouter initialEntries={[path]}>
    <Routes>
      <Route path="/trust" element={<p>my own page</p>} />
      <Route path="/trust/:userId" element={<PersonTrust />} />
      <Route path="/user/:id" element={<UserProfile />} />
      <Route path="/messages" element={<MessagesInbox />} />
      <Route path="/messages/:id" element={<p>the chat</p>} />
    </Routes>
  </MemoryRouter>,
)

beforeEach(() => {
  me.user = { userId: 'me', role: 'ELDER' }
  localStorage.clear()
  api.get.mockReset().mockImplementation((url) => {
    if (url === '/reviews/user/u1') return Promise.resolve({ data: [{ id: 'r1', rating: 5 }, { id: 'r2', rating: 4 }, { id: 'r3', rating: null }] })
    if (url === '/profile/u1') return Promise.resolve({ data: { id: 'u1', name: 'Priya Sharma', role: 'HELPER', trustScore: 14, trustTier: 'Getting Started', idVerified: true, phoneVerified: true } })
    if (url === '/connections') {
      return Promise.resolve({ data: [{ id: 'c1', otherUserId: 'u1', otherUserName: 'Priya Sharma', otherUserRole: 'HELPER', status: 'ACTIVE', type: 'SOCIAL', currentTrustLevel: 'PHONE', lastMessagePreview: 'See you at ten', unreadCount: 2 }] })
    }
    return Promise.resolve({ data: [] })
  })
})

describe("someone else's trust score", () => {
  it('shows the total and only what their profile already shows', async () => {
    open('/trust/u1')
    expect(await screen.findByText('Trust steps')).toBeInTheDocument()
    expect(screen.getByText(/^14/)).toBeInTheDocument()
    expect(await screen.findByText('4.5 stars (2 reviews)')).toBeInTheDocument()
    expect(screen.getByText('ID verified · Phone verified')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Priya Sharma' })).toHaveAttribute('href', '/user/u1')
    expect(api.get.mock.calls.map(([url]) => url).sort()).toEqual(['/profile/u1', '/reviews/user/u1'])
  })

  it('opens from the points on their profile', async () => {
    open('/user/u1')
    await userEvent.setup().click(await screen.findByRole('link', { name: /See how it was earned/ }))
    expect(await screen.findByText('Trust steps')).toBeInTheDocument()
  })

  it('sends me to my own page for my own id', () => {
    open('/trust/me')
    expect(screen.getByText('my own page')).toBeInTheDocument()
    expect(api.get).not.toHaveBeenCalled()
  })

  it('shows a family member their own score without the lines about other people', async () => {
    me.user = { userId: 'u1', role: 'FAMILY' }
    open('/trust/u1')
    expect(await screen.findByText('Up to 3 points.')).toBeInTheDocument()
    expect(screen.queryByText('Trust steps')).toBeNull()
    expect(screen.queryByText('Only they can see the points for each part.')).toBeNull()
  })

  it.each([400, 404, 409])('goes to the profile when the server refuses with %s', async (status) => {
    const works = api.get.getMockImplementation()
    api.get.mockImplementation((url) => (url === '/profile/u1' ? Promise.reject({ response: { status } }) : works(url)))
    open('/trust/u1')
    await waitFor(() => expect(screen.queryByText('Trust Score')).toBeNull())
    expect(screen.queryByRole('button', { name: 'Try again' })).toBeNull()
  })

  it('says when it could not load, and tries again', async () => {
    const works = api.get.getMockImplementation()
    api.get.mockRejectedValue(new Error('down'))
    open('/trust/u1')
    const again = await screen.findByRole('button', { name: 'Try again' })
    api.get.mockImplementation(works)
    await userEvent.setup().click(again)
    expect(await screen.findByText('Trust steps')).toBeInTheDocument()
  })
})

describe('an inbox row', () => {
  it('opens the profile from the name and the chat from the rest', async () => {
    const view = open('/messages')
    expect(await screen.findByRole('link', { name: 'Priya Sharma' })).toHaveAttribute('href', '/user/u1')
    await userEvent.setup().click(screen.getByRole('button', { name: 'Chat with Priya Sharma. 2 unread' }))
    expect(screen.getByText('the chat')).toBeInTheDocument()
    view.unmount()
  })
})
