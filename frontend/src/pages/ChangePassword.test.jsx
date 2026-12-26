import { beforeEach, expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'

const login = vi.fn()
vi.mock('../api/axios', () => ({ default: { get: vi.fn(), post: vi.fn() } }))
vi.mock('../context/useAuth', () => ({ useAuth: () => ({ user: { userId: 'margaret' }, login }) }))
vi.mock('../components/NavBar', () => ({ default: () => <nav /> }))

import api from '../api/axios'
import ChangePassword from './ChangePassword'

beforeEach(() => vi.clearAllMocks())

it('stays logged in with the new log-in the server hands back', async () => {
  api.get.mockResolvedValue({ data: { hasPassword: true } })
  api.post.mockResolvedValue({ data: { token: 'new-token' } })
  const user = userEvent.setup()
  render(<MemoryRouter><ChangePassword /></MemoryRouter>)
  await user.type(await screen.findByLabelText('Current password'), 'old secret')
  await user.type(screen.getByLabelText('New password'), 'garden tortoise')
  await user.type(screen.getByLabelText('Confirm new password'), 'garden tortoise')
  await user.click(screen.getByRole('button', { name: 'Change password' }))
  expect(await screen.findByText(/^Password changed/)).toBeInTheDocument()
  expect(login).toHaveBeenCalledWith('new-token')
})

it('finds out that a first password was saved although the answer got lost', async () => {
  api.get.mockResolvedValueOnce({ data: { hasPassword: false } }).mockResolvedValue({ data: { hasPassword: true } })
  api.post.mockRejectedValue(new Error('timeout'))
  const user = userEvent.setup()
  render(<MemoryRouter><ChangePassword /></MemoryRouter>)
  await user.type(await screen.findByLabelText('New password'), 'garden tortoise')
  await user.type(screen.getByLabelText('Confirm new password'), 'garden tortoise')
  await user.click(screen.getByRole('button', { name: /set (a )?password/i }))
  expect(await screen.findByText(/^Password set/)).toBeInTheDocument()
})

it('says which password to try when the answer got lost', async () => {
  api.get.mockResolvedValue({ data: { hasPassword: true } })
  api.post.mockRejectedValue(new Error('timeout'))
  const user = userEvent.setup()
  render(<MemoryRouter><ChangePassword /></MemoryRouter>)
  await user.type(await screen.findByLabelText('Current password'), 'old secret')
  await user.type(screen.getByLabelText('New password'), 'garden tortoise')
  await user.type(screen.getByLabelText('Confirm new password'), 'garden tortoise')
  await user.click(screen.getByRole('button', { name: 'Change password' }))
  expect(await screen.findByText(/try your new password first, then your old one/)).toBeInTheDocument()
  expect(screen.queryByText('Could not change password.')).not.toBeInTheDocument()
})
