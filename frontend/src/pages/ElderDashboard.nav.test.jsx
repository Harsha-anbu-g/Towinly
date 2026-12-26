import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'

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
    if (url === '/needs/mine') {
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
