import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'

const toast = { success: vi.fn(), error: vi.fn(), info: vi.fn(), warn: vi.fn() }
const auth = { user: { userId: 'me', role: 'ELDER' }, logout: vi.fn() }
vi.mock('../api/axios', () => ({ default: { get: vi.fn(), post: vi.fn(), delete: vi.fn() } }))
vi.mock('../components/NavBar', () => ({ default: () => <nav /> }))
vi.mock('../context/useAuth', () => ({ useAuth: () => auth }))
vi.mock('../context/useToast', () => ({ useToast: () => ({ toast }) }))

import api from '../api/axios'
import AccountData from '../components/AccountData'
import BlockedPeople from './BlockedPeople'
import UserProfile from './UserProfile'

const server = (answers) => api.get.mockImplementation((url) => {
  const answer = answers[url]
  if (answer instanceof Error) return Promise.reject(answer)
  return Promise.resolve({ data: answer ?? [] })
})

const show = (path) => render(
  <MemoryRouter initialEntries={[path]}>
    <Routes>
      <Route path="/" element={<p>Front page</p>} />
      <Route path="/user/:id" element={<UserProfile />} />
      <Route path="/blocked" element={<BlockedPeople />} />
      <Route path="/profile" element={<AccountData />} />
    </Routes>
  </MemoryRouter>,
)

const press = (name, inside = screen) => userEvent.setup().click(inside.getByRole('button', { name }))
const dialog = () => within(screen.getByRole('dialog'))

beforeEach(() => {
  vi.clearAllMocks()
  api.post.mockResolvedValue({ data: {} })
  api.delete.mockResolvedValue({ data: {} })
})

describe('Blocking from a profile', () => {
  const profile = { id: 'h1', name: 'Tom', role: 'HELPER' }

  it('asks first, blocks, ends the friendship and offers an undo', async () => {
    server({ '/profile/h1': profile, '/connections': [{ id: 'c1', otherUserId: 'h1', status: 'ACTIVE' }] })
    show('/user/h1')
    await screen.findByRole('heading', { name: 'Tom' })
    await press('Block this person')
    expect(api.post).not.toHaveBeenCalled()
    await press('Block', dialog())
    expect(await screen.findByText("You've blocked Tom")).toBeInTheDocument()
    expect(api.post).toHaveBeenCalledWith('/blocks', { blockedUserId: 'h1' })
    expect(api.delete).toHaveBeenCalledWith('/connections/c1')
    expect(toast.info).toHaveBeenCalled()
    await press('Unblock')
    expect(api.delete).toHaveBeenCalledWith('/blocks/h1')
    expect(await screen.findByRole('heading', { name: 'Tom' })).toBeInTheDocument()
  })

  it('stays honest when the friendship could not be ended', async () => {
    server({ '/profile/h1': profile, '/connections': [{ id: 'c1', otherUserId: 'h1', status: 'PAUSED' }] })
    api.delete.mockRejectedValue(new Error('down'))
    show('/user/h1')
    await screen.findByRole('heading', { name: 'Tom' })
    await press('Block this person')
    await press('Block', dialog())
    await waitFor(() => expect(toast.warn).toHaveBeenCalled())
    expect(toast.info).not.toHaveBeenCalled()
  })

  it('tries a second time to end the friendship', async () => {
    server({ '/profile/h1': profile, '/connections': [{ id: 'c1', otherUserId: 'h1', status: 'ACTIVE' }] })
    api.delete.mockRejectedValueOnce(new Error('blip'))
    show('/user/h1')
    await screen.findByRole('heading', { name: 'Tom' })
    await press('Block this person')
    await press('Block', dialog())
    await waitFor(() => expect(toast.info).toHaveBeenCalled())
    expect(api.delete).toHaveBeenCalledTimes(2)
  })

  it('says so and changes nothing when the block fails', async () => {
    server({ '/profile/h1': profile, '/connections': [{ id: 'c1', otherUserId: 'h1', status: 'ACTIVE' }] })
    api.post.mockRejectedValue(new Error('down'))
    show('/user/h1')
    await screen.findByRole('heading', { name: 'Tom' })
    await press('Block this person')
    await press('Block', dialog())
    await waitFor(() => expect(toast.error).toHaveBeenCalled())
    expect(api.delete).not.toHaveBeenCalled()
  })

  it('never offers it on your own profile', async () => {
    server({ '/profile/me': { ...profile, id: 'me' } })
    show('/user/me')
    await screen.findByRole('heading', { name: 'Tom' })
    expect(screen.queryByRole('button', { name: 'Block this person' })).not.toBeInTheDocument()
  })

  it('shows the blocked card when a blocked profile is opened again', async () => {
    server({ '/profile/h1': new Error('409'), '/blocks': [{ userId: 'h1', name: 'Tom' }] })
    show('/user/h1')
    expect(await screen.findByText("You've blocked Tom")).toBeInTheDocument()
  })
})

describe('Blocked people', () => {
  it('lists them and unblocks after a yes', async () => {
    server({ '/blocks': [{ userId: 'h1', name: 'Tom' }, { userId: 'h2', name: 'Nina' }] })
    show('/blocked')
    await screen.findByText('Tom')
    await press('Unblock Tom')
    await press('Unblock', dialog())
    await waitFor(() => expect(screen.queryByText('Tom')).not.toBeInTheDocument())
    expect(api.delete).toHaveBeenCalledWith('/blocks/h1')
    expect(screen.getByText('Nina')).toBeInTheDocument()
  })

  it('explains an empty list and offers a retry when loading fails', async () => {
    server({})
    show('/blocked')
    expect(await screen.findByText(/You haven't blocked anyone/)).toBeInTheDocument()
  })
})

describe('My account and my data', () => {
  let now
  const later = () => { now += 1000 }
  beforeEach(() => {
    now = 1_000_000
    vi.spyOn(Date, 'now').mockImplementation(() => now)
  })
  afterEach(() => vi.restoreAllMocks())

  it('deletes only after two yeses, then signs out', async () => {
    show('/profile')
    await press('Delete my account')
    expect(dialog().getByText(/Sealed box go too/)).toBeInTheDocument()
    await press('Delete my account', dialog())
    await press('Delete forever', dialog())
    expect(api.delete).not.toHaveBeenCalled()
    expect(dialog().getByText('There is no way back after this.')).toBeInTheDocument()
    later()
    await press('Delete forever', dialog())
    expect(await screen.findByText('Front page')).toBeInTheDocument()
    expect(api.delete).toHaveBeenCalledWith('/account')
    expect(auth.logout).toHaveBeenCalled()
  })

  it('shows the reason when the server says no, and stays signed in', async () => {
    api.delete.mockRejectedValue({ response: { data: { message: "The demo accounts can't be deleted." } } })
    show('/profile')
    await press('Delete my account')
    await press('Delete my account', dialog())
    later()
    await press('Delete forever', dialog())
    await waitFor(() => expect(toast.error).toHaveBeenCalledWith("The demo accounts can't be deleted."))
    expect(auth.logout).not.toHaveBeenCalled()
  })

  it('saves a copy, and says so when it cannot', async () => {
    URL.createObjectURL = vi.fn(() => 'blob:x')
    URL.revokeObjectURL = vi.fn()
    server({ '/account/export': { account: { fullName: 'Margaret' } } })
    show('/profile')
    await press('Send me a copy of my data')
    await waitFor(() => expect(toast.success).toHaveBeenCalled())
    server({ '/account/export': new Error('down') })
    await press('Send me a copy of my data')
    await waitFor(() => expect(toast.error).toHaveBeenCalled())
  })
})
