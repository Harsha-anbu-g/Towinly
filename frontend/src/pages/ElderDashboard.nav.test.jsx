import { describe, it, expect, vi, beforeEach } from 'vitest'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Link, MemoryRouter } from 'react-router-dom'

vi.mock('../api/axios', () => ({
  default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() },
}))
vi.mock('../context/useAuth', () => ({
  useAuth: () => ({ user: { userId: 'e1', role: 'ELDER', name: 'Margaret', username: 'margaret' } }),
}))
vi.mock('../context/useToast', () => ({
  useToast: () => ({ toast: { success: vi.fn(), error: vi.fn(), info: vi.fn() } }),
}))
vi.mock('../components/NavBar', () => ({ default: ({ tabs }) => <nav>{tabs}</nav> }))

import api from '../api/axios'
import ElderDashboard from './ElderDashboard'

const nina = {
  helperId: 'h1', helperName: 'Nina', status: 'PENDING',
  averageRating: 4, reviewCount: 1, idVerified: true, phoneVerified: true, memberSinceYear: 2025,
}

const withNeeds = (applications) => {
  api.get.mockImplementation((url) => {
    if (url === '/needs/mine?size=50') {
      return Promise.resolve({ data: { content: [{ id: 'n1', title: 'A ride to the clinic', status: 'OPEN', category: 'TRANSPORTATION', applications }] } })
    }
    if (url === '/passon/summary') return Promise.resolve({ data: { stories: 0, letters: 0, shut: false } })
    return Promise.resolve({ data: [] })
  })
}

const renderAt = (path) => render(
  <MemoryRouter initialEntries={[path]}><ElderDashboard /></MemoryRouter>,
)

describe('Elder dashboard places', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    withNeeds([])
  })

  it('keeps three tabs and puts Ask Help beside them as the one action', async () => {
    renderAt('/dashboard')
    const tabs = await screen.findAllByRole('tab')
    expect(tabs.map((t) => t.textContent)).toEqual(['My Helpers', 'Posted Help', 'Add Friends'])
    expect(screen.queryByRole('tab', { name: /ask help/i })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Ask Help' })).toHaveClass('btn-primary')
  })

  it('puts Building Trust before Trusted Helpers and opens on it', async () => {
    api.get.mockImplementation((url) => Promise.resolve({
      data: url === '/connections'
        ? [
            { id: 'c1', status: 'ACTIVE', type: 'HELP', otherUserName: 'Tom', currentTrustLevel: 'TRUSTED' },
            { id: 'c2', status: 'ACTIVE', type: 'HELP', otherUserName: 'Ethan', currentTrustLevel: 'MEETING' },
          ]
        : [],
    }))
    renderAt('/dashboard')
    const building = await screen.findByRole('tab', { name: /^Building Trust/ })
    const trusted = screen.getByRole('tab', { name: /^Trusted Helpers/ })
    expect(building.compareDocumentPosition(trusted)).toBe(Node.DOCUMENT_POSITION_FOLLOWING)
    expect(building).toHaveAttribute('aria-selected', 'true')
    expect(screen.queryByText('Tom')).not.toBeInTheDocument()
  })

  it('opens the request form from Ask Help and hides the button while it is open', async () => {
    renderAt('/dashboard')
    await userEvent.click(await screen.findByRole('button', { name: 'Ask Help' }))
    expect(await screen.findByRole('region', { name: 'Ask Help' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Ask Help' })).not.toBeInTheDocument()
  })

  it('opens the request form from a link that asks for it', async () => {
    renderAt('/dashboard?post=1')
    expect(await screen.findByRole('region', { name: 'Ask Help' })).toBeInTheDocument()
  })

  it('asks before a half-written request is left behind', async () => {
    render(<MemoryRouter initialEntries={['/dashboard?tab=post']}>
      <Link to="/profile">Profile</Link><ElderDashboard />
    </MemoryRouter>)
    const form = await screen.findByRole('region', { name: 'Ask Help' })
    await userEvent.type(within(form).getByLabelText('What do you need help with?'), 'A ride')
    fireEvent.click(screen.getByRole('link', { name: 'Profile' }))
    expect(await screen.findByText('Leave without saving?')).toBeInTheDocument()
  })

  it('keeps a half-written request between tabs, and still asks before the page is left', async () => {
    render(<MemoryRouter initialEntries={['/dashboard?tab=post']}>
      <Link to="/profile">Profile</Link><ElderDashboard />
    </MemoryRouter>)
    await userEvent.type(await screen.findByLabelText('What do you need help with?'), 'A ride')
    await userEvent.click(screen.getByRole('tab', { name: /Posted Help/ }))
    expect(screen.queryByText('Leave without saving?')).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('link', { name: 'Profile' }))
    expect(await screen.findByText('Leave without saving?')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Keep writing' }))
    await userEvent.click(screen.getByRole('button', { name: 'Ask Help' }))
    expect(await screen.findByLabelText('What do you need help with?')).toHaveValue('A ride')
  })

  it('puts the keyboard back on Cancel when a request is kept', async () => {
    renderAt('/dashboard?tab=needs')
    await userEvent.click(await screen.findByRole('button', { name: 'Cancel' }))
    await userEvent.click(screen.getByRole('button', { name: 'Keep' }))
    expect(screen.getByRole('button', { name: 'Cancel' })).toHaveFocus()
  })

  it('puts the keyboard back on End when a friendship is kept', async () => {
    api.get.mockImplementation((url) => {
      if (url === '/connections') {
        return Promise.resolve({ data: [{ id: 'c1', type: 'SOCIAL', status: 'ACTIVE', otherUserName: 'Nina', otherUserId: 'h1', otherUserRole: 'HELPER', currentTrustLevel: 'TRUSTED' }] })
      }
      if (url === '/passon/summary') return Promise.resolve({ data: { stories: 0, letters: 0, shut: false } })
      return Promise.resolve({ data: url === '/needs/mine?size=50' ? { content: [] } : [] })
    })
    renderAt('/dashboard?hseg=active')
    await userEvent.click(await screen.findByRole('button', { name: 'End' }))
    await userEvent.click(screen.getByRole('button', { name: 'Keep' }))
    expect(screen.getByRole('button', { name: 'End' })).toHaveFocus()
  })

  it('takes an invite away when the server says it is no longer there', async () => {
    const invite = {
      id: 'c9', type: 'SOCIAL', status: 'PENDING', otherUserName: 'Nina', otherUserId: 'h1', otherUserRole: 'HELPER',
      initiatedByMe: false,
    }
    let asks = 0
    api.get.mockImplementation((url) => {
      if (url === '/connections') { asks += 1; return Promise.resolve({ data: asks === 1 ? [invite] : [] }) }
      if (url === '/passon/summary') return Promise.resolve({ data: { stories: 0, letters: 0, shut: false } })
      return Promise.resolve({ data: url === '/needs/mine?size=50' ? { content: [] } : [] })
    })
    const gone = Promise.reject({ response: { status: 409, data: { message: 'Gone' } } })
    gone.catch(() => {})
    api.put.mockReturnValue(gone); api.post.mockReturnValue(gone)
    renderAt('/dashboard?tab=friends&fseg=invites')
    const accept = await screen.findByRole('button', { name: /accept/i })
    const before = asks
    fireEvent.click(accept)
    await waitFor(() => expect(asks).toBeGreaterThan(before))
  })

  it('shows the same proof on a helper who applies as on their person card', async () => {
    withNeeds([nina])
    renderAt('/dashboard?tab=needs')
    const name = await screen.findByText('Nina')
    const row = name.closest('.card-actions')
    expect(within(row).getByText('4 (1 review)')).toBeInTheDocument()
    expect(within(row).getByText('ID verified')).toBeInTheDocument()
    expect(within(row).getByText('Member since 2025')).toBeInTheDocument()
  })

  it('shows no proof line when the server has not sent one', async () => {
    withNeeds([{ helperId: 'h2', helperName: 'Sam', status: 'PENDING' }])
    renderAt('/dashboard?tab=needs')
    const row = (await screen.findByText('Sam')).closest('.card-actions')
    expect(within(row).queryByText('No reviews yet.')).not.toBeInTheDocument()
  })
})
