import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'

vi.mock('../api/axios', () => ({
  default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() },
}))
vi.mock('../context/useAuth', () => ({
  useAuth: () => ({ user: { userId: 'h1', role: 'HELPER', name: 'Nina', username: 'nina' } }),
}))
vi.mock('../context/useToast', () => ({
  useToast: () => ({ toast: { success: vi.fn(), error: vi.fn(), info: vi.fn() } }),
}))
vi.mock('../components/NavBar', () => ({ default: ({ tabs }) => <nav>{tabs}</nav> }))

import api from '../api/axios'
import HelperDashboard from './HelperDashboard'

beforeEach(() => {
  vi.clearAllMocks()
  api.get.mockResolvedValue({ data: [] })
  api.put.mockResolvedValue({ data: {} })
  vi.stubGlobal('navigator', Object.assign(Object.create(window.navigator), {
    geolocation: { getCurrentPosition: (found) => found({ coords: { latitude: 43.6, longitude: -79.4 } }) },
    permissions: { query: () => Promise.resolve({ state: 'prompt' }) },
  }))
})
afterEach(() => vi.unstubAllGlobals())

it('looks for elders again around the place the phone just gave', async () => {
  render(<MemoryRouter initialEntries={['/dashboard?tab=requests&fseg=find']}><HelperDashboard /></MemoryRouter>)
  fireEvent.click(await screen.findByRole('button', { name: /location/i }))
  await waitFor(() => {
    const asked = api.get.mock.calls.map(([url, config]) => url + JSON.stringify(config ?? {}))
    expect(asked.some((line) => /elder/i.test(line) && line.includes('43.6'))).toBe(true)
  })
})

it('says which help each Building Trust friendship is for, on the first page a helper sees', async () => {
  const rose = { id: 'c1', otherUserId: 'rose', otherUserName: 'Rose', type: 'SOCIAL', status: 'ACTIVE', currentTrustLevel: 'MESSAGING' }
  const offer = { id: 'n1', elderId: 'rose', title: 'Set up my new phone', status: 'ASSIGNED', myApplicationStatus: 'ACCEPTED' }
  api.get.mockImplementation(url => Promise.resolve({
    data: url === '/needs/applications' ? [offer] : /^\/connections(\?|$)/.test(url) ? [rose] : [],
  }))
  render(<MemoryRouter initialEntries={['/dashboard']}><HelperDashboard /></MemoryRouter>)
  expect(await screen.findByText('(Set up my new phone)')).toBeInTheDocument()
})
