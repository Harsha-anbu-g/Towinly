import { beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'

const auth = { user: { userId: 'me', role: 'ELDER', name: 'Me' } }
vi.mock('../api/axios', () => ({ default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() } }))
vi.mock('../components/NavBar', () => ({ default: ({ tabs }) => <nav>{tabs}</nav> }))
vi.mock('../context/useAuth', () => ({ useAuth: () => auth }))
vi.mock('../context/useToast', () => ({ useToast: () => ({ toast: { success: vi.fn(), error: vi.fn(), info: vi.fn() } }) }))

import api from '../api/axios'
import ElderDashboard from './ElderDashboard'
import FamilyHome from './FamilyHome'
import HelperDashboard from './HelperDashboard'

const friend = (id, name, role) => ({ id, otherUserId: `u-${id}`, otherUserName: name, otherUserRole: role, status: 'ACTIVE', currentTrustLevel: 'TRUSTED' })

async function searchFinds(Page, keep, gone, tab) {
  render(<MemoryRouter><Page /></MemoryRouter>)
  const user = userEvent.setup()
  if (tab) await user.click(await screen.findByRole('tab', { name: tab }))
  expect((await screen.findAllByText(gone)).length).toBeGreaterThan(0)
  const box = screen.getByRole('searchbox', { name: 'Search' })
  await user.type(box, keep.toLowerCase())
  expect(screen.getAllByText(keep).length).toBeGreaterThan(0)
  expect(screen.queryByText(gone)).not.toBeInTheDocument()
  await user.clear(box)
  await user.type(box, 'zz')
  expect(screen.getByText('No matches for “zz”.')).toBeInTheDocument()
}

describe('Search above a list', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    api.post.mockResolvedValue({ data: {} })
    api.put.mockResolvedValue({ data: {} })
  })

  it.each([['HELPER', ElderDashboard], ['ELDER', HelperDashboard]])('finds a friend who is a %s', async (role, Page) => {
    auth.user = { userId: 'me', role: role === 'HELPER' ? 'ELDER' : 'HELPER', name: 'Me' }
    api.get.mockImplementation(url => Promise.resolve({
      data: url === '/connections' ? [friend('1', 'Tom', role), friend('2', 'Nina', role)] : url === '/needs/mine' ? { content: [] } : [],
    }))
    await searchFinds(Page, 'Tom', 'Nina', /^Trusted/)
  })

  it('finds a parent', async () => {
    auth.user = { userId: 'me', role: 'FAMILY', name: 'Me' }
    const link = (id, name) => ({ id, elderId: id, otherUserName: name, iAmElder: false, status: 'ACTIVE' })
    api.get.mockImplementation(url => Promise.resolve({
      data: url === '/family/links' || url === '/family'
        ? { activeLinks: [link('1', 'Margaret'), link('2', 'Harold')], incomingRequests: [], outgoingRequests: [] }
        : { alerts: [], elders: [] },
    }))
    await searchFinds(FamilyHome, 'Margaret', 'Harold')
  })
})
