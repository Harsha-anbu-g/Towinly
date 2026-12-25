import { expect, it, vi } from 'vitest'
import { render, screen, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'

const auth = { user: {} }
vi.mock('../api/axios', () => ({
  default: {
    get: vi.fn(url => Promise.resolve({ data: url === '/needs/mine' ? { content: [] } : [] })),
    post: vi.fn().mockResolvedValue({ data: {} }), put: vi.fn(), delete: vi.fn(),
  },
}))
vi.mock('../components/NavBar', () => ({ default: ({ tabs }) => <nav>{tabs}</nav> }))
vi.mock('../context/useAuth', () => ({ useAuth: () => auth }))
vi.mock('../context/useToast', () => ({ useToast: () => ({ toast: { success: vi.fn(), error: vi.fn(), info: vi.fn() } }) }))

import ElderDashboard from './ElderDashboard'
import FamilyHome from './FamilyHome'
import HelperDashboard from './HelperDashboard'

it.each([
  ['ELDER', ElderDashboard, 'My Helpers'],
  ['HELPER', HelperDashboard, 'My Elders'],
  ['FAMILY', FamilyHome, 'My Parents'],
])('the %s home keeps its content in <main>, where the skip link lands', async (role, Page, title) => {
  auth.user = { userId: 'me', role, name: 'Me' }
  render(<MemoryRouter><Page /></MemoryRouter>)
  expect(await within(screen.getByRole('main')).findByRole('heading', { level: 1, name: title })).toBeInTheDocument()
})
