import { beforeEach, expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'

vi.mock('../api/axios', () => ({ default: { get: vi.fn(), post: vi.fn() } }))
vi.mock('../context/useAuth', () => ({ useAuth: () => ({ user: null }) }))

import api from '../api/axios'
import ResetPassword from './ResetPassword'

const refused = { response: { status: 400, data: { message: 'Invalid or expired reset link.', code: 'RESET_LINK' } } }

async function open() {
  const user = userEvent.setup()
  render(<MemoryRouter initialEntries={['/reset-password?token=t1']}><ResetPassword /></MemoryRouter>)
  const [first, second] = document.querySelectorAll('input')
  await user.type(first, 'garden tortoise')
  await user.type(second, 'garden tortoise')
  return () => user.click(document.querySelector('form button[type="submit"]'))
}

beforeEach(() => vi.resetAllMocks())

it('after a lost answer, a used link sends them to try the new password', async () => {
  api.post.mockRejectedValueOnce(new Error('timeout')).mockRejectedValueOnce(refused)
  const send = await open()
  await send()
  expect(await screen.findByText('Could not reach Towinly. Please try again.')).toBeInTheDocument()
  await send()
  expect(await screen.findByText(/Your new password may already be saved/)).toBeInTheDocument()
})

it('after a lost answer, a refused password is still called a refused password', async () => {
  api.post.mockRejectedValueOnce(new Error('offline'))
    .mockRejectedValueOnce({ response: { status: 400, data: { message: 'Please choose a stronger password.' } } })
  const send = await open()
  await send()
  await send()
  expect(await screen.findByText('Please choose a stronger password.')).toBeInTheDocument()
})

it('an old link is still called an old link', async () => {
  api.post.mockRejectedValueOnce(refused)
  const send = await open()
  await send()
  expect(await screen.findByText('Invalid or expired reset link.')).toBeInTheDocument()
})
