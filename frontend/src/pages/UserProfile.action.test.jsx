// A profile ends in one clear next step, like every large people site: message
// a friend, see that a request is waiting, or ask to be friends.
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'

vi.mock('../api/axios', () => ({ default: { get: vi.fn(), post: vi.fn() } }))
vi.mock('../components/NavBar', () => ({ default: () => <nav /> }))
const auth = { user: { userId: 'me', role: 'HELPER' } }
vi.mock('../context/useAuth', () => ({ useAuth: () => auth }))
vi.mock('../context/useToast', () => ({ useToast: () => ({ toast: {} }) }))

import api from '../api/axios'
import UserProfile from './UserProfile'

const ELDER = 'elder-1'

const mock = ({ role = 'ELDER', connections = [] } = {}) => {
  api.get.mockImplementation((url) => {
    if (url === `/profile/${ELDER}`) return Promise.resolve({ data: { id: ELDER, name: 'Margaret', role } })
    if (url === '/connections') return Promise.resolve({ data: connections })
    return Promise.resolve({ data: [] })
  })
}

const open = () => render(
  <MemoryRouter initialEntries={[`/user/${ELDER}`]}>
    <Routes><Route path="/user/:id" element={<UserProfile />} /></Routes>
  </MemoryRouter>,
)

describe('Profile main action', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    auth.user = { userId: 'me', role: 'HELPER' }
  })

  it('offers Message for an active friend', async () => {
    mock({ connections: [{ id: 'c1', otherUserId: ELDER, status: 'ACTIVE' }] })
    open()
    expect(await screen.findByRole('link', { name: 'Message' })).toHaveAttribute('href', '/messages/c1')
  })

  it('shows Requested while a request waits', async () => {
    mock({ connections: [{ id: 'c1', otherUserId: ELDER, status: 'PENDING' }] })
    open()
    expect(await screen.findByText('Requested')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Add Friend' })).not.toBeInTheDocument()
  })

  it('offers Accept when they sent the request, and then Message', async () => {
    mock({ connections: [{ id: 'c1', otherUserId: ELDER, status: 'PENDING', initiatedByMe: false }] })
    api.post.mockResolvedValueOnce({ data: { id: 'c9', status: 'ACTIVE' } })
    open()
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Accept' }))
    expect(api.post).toHaveBeenCalledWith('/connections/c1/respond', { accept: true })
    expect(await screen.findByRole('link', { name: 'Message' })).toHaveAttribute('href', '/messages/c9')
    expect(screen.queryByText('Requested')).not.toBeInTheDocument()
  })

  it('asks to be friends, then shows Requested', async () => {
    mock({ connections: [{ id: 'old', otherUserId: ELDER, status: 'ENDED' }] })
    api.post.mockResolvedValueOnce({ data: { id: 'c2', status: 'PENDING' } })
    open()
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Add Friend' }))
    expect(api.post).toHaveBeenCalledWith('/connections/request', { targetUserId: ELDER })
    expect(await screen.findByText('Requested')).toBeInTheDocument()
  })

  it("shows the server's reason when the request is refused", async () => {
    mock()
    api.post.mockRejectedValueOnce({ response: { data: { message: 'Daily connection request limit reached' } } })
    open()
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Add Friend' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Daily connection request limit reached')
  })

  it('offers nothing on your own profile, to family, or on a family profile', async () => {
    auth.user = { userId: ELDER, role: 'ELDER' }
    mock()
    const { unmount } = open()
    await screen.findByText('Margaret')
    expect(screen.queryByRole('button', { name: 'Add Friend' })).not.toBeInTheDocument()
    unmount()

    auth.user = { userId: 'me', role: 'FAMILY' }
    mock()
    const second = open()
    await screen.findByText('Margaret')
    expect(screen.queryByRole('button', { name: 'Add Friend' })).not.toBeInTheDocument()
    second.unmount()

    auth.user = { userId: 'me', role: 'HELPER' }
    mock({ role: 'FAMILY' })
    open()
    await screen.findByText('Margaret')
    expect(screen.queryByRole('button', { name: 'Add Friend' })).not.toBeInTheDocument()
  })
})
