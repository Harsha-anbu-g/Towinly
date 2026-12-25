// One demo block, shown on the log-in and sign-up pages. It must tell
// the truth when the server is rate-limiting, the way the old inline copy did.
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import DemoAccounts from './DemoAccounts'
import Login from '../pages/Login'

vi.mock('../api/axios', () => ({ default: { post: vi.fn() } }))
vi.mock('../context/useAuth', () => ({ useAuth: () => ({ login: vi.fn() }) }))

import api from '../api/axios'

describe('DemoAccounts', () => {
  beforeEach(() => vi.clearAllMocks())

  it("shows the server's rate-limit words on a 429", async () => {
    api.post.mockRejectedValueOnce({ response: { status: 429, data: { message: 'Too many attempts. Try again in 15 minutes.' } } })
    render(<MemoryRouter><DemoAccounts /></MemoryRouter>)
    await userEvent.setup().click(screen.getByRole('button', { name: /try as an elder/i }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Too many attempts. Try again in 15 minutes.')
  })

  it('is the one demo block the log-in page shows', () => {
    render(<MemoryRouter><Login /></MemoryRouter>)
    expect(screen.getAllByRole('button', { name: /try as an elder/i })).toHaveLength(1)
    expect(screen.getAllByText('Just want to see how it works?')).toHaveLength(1)
    expect(screen.getAllByText('Try the demo')).toHaveLength(1)
  })
})
