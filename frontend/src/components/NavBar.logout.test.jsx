import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'

vi.mock('../api/axios', () => ({ default: { get: vi.fn(), post: vi.fn() } }))
vi.mock('../context/useAuth', () => ({
  useAuth: () => ({ user: { role: 'ELDER', name: 'Margaret', username: 'margaret' }, logout: vi.fn() }),
}))
vi.mock('../context/useTheme', () => ({
  useTheme: () => ({ theme: 'day', toggleTheme: vi.fn() }),
}))

import api from '../api/axios'
import NavBar from './NavBar'
import { SosProvider } from '../context/SosContext'
import { ToastProvider } from '../context/ToastContext'

describe('staying logged in from the log-out question', () => {
  beforeEach(() => { api.get.mockResolvedValue({ data: 0 }) })
  afterEach(() => { window.innerWidth = 1024 })

  it.each([['laptop', 1280], ['phone', 390]])('puts the keyboard back on the menu button on a %s', async (_name, width) => {
    window.innerWidth = width
    render(<MemoryRouter><ToastProvider><SosProvider><NavBar /></SosProvider></ToastProvider></MemoryRouter>)
    const opener = screen.getAllByRole('button').find((b) => b.hasAttribute('aria-expanded'))
    await userEvent.click(opener)
    await userEvent.click(await screen.findByText('Log out'))
    await userEvent.click(await screen.findByRole('button', { name: 'Stay Logged In' }))
    expect(opener).toHaveFocus()
  })
})
