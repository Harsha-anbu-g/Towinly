import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'

const authUser = { current: null }

vi.mock('../api/axios', () => ({
  default: { get: vi.fn().mockResolvedValue({ data: {} }), post: vi.fn().mockResolvedValue({ data: {} }) },
}))
vi.mock('../context/useAuth', () => ({
  useAuth: () => ({ user: authUser.current, logout: vi.fn() }),
}))
vi.mock('../context/useToast', () => ({
  useToast: () => ({ toast: { success: vi.fn(), error: vi.fn() } }),
}))
vi.mock('../context/useTheme', () => ({
  useTheme: () => ({ theme: 'day', toggleTheme: vi.fn() }),
}))

import SiteBar from './SiteBar'
import { SosProvider } from '../context/SosContext'

const renderBar = (props) => render(<MemoryRouter><SosProvider><SiteBar {...props} /></SosProvider></MemoryRouter>)

describe('SiteBar', () => {
  beforeEach(() => { authUser.current = null })

  it('gives a visitor the logo home, log in and one filled button', () => {
    renderBar()
    expect(screen.getByRole('link', { name: /towinly/i })).toHaveAttribute('href', '/')
    expect(screen.getByRole('link', { name: 'Log in' })).toHaveAttribute('href', '/login')
    const start = screen.getByRole('link', { name: 'Get started' })
    expect(start).toHaveAttribute('href', '/register')
    expect(start).toHaveClass('primary-btn')
  })

  it('keeps its button quiet on a page that has its own main button', () => {
    renderBar({ quiet: true })
    expect(screen.getByRole('link', { name: 'Get started' })).not.toHaveClass('primary-btn')
  })

  it('gives a signed-in person their own top bar', async () => {
    authUser.current = { role: 'ELDER', name: 'Margaret', username: 'margaret' }
    renderBar()
    expect(await screen.findByRole('button', { name: /send sos alert/i })).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Get started' })).not.toBeInTheDocument()
  })
})
