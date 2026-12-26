import { it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import KeyIHold from './KeyIHold'

const toast = { success: vi.fn(), error: vi.fn() }
vi.mock('../context/useToast', () => ({ useToast: () => ({ toast }) }))
vi.mock('../api/axios', () => ({ default: { get: vi.fn(), post: vi.fn() } }))

import api from '../api/axios'

const show = () => render(<KeyIHold ownerId="o1" name="Margaret" />)

beforeEach(() => {
  vi.clearAllMocks()
  api.get.mockResolvedValue({ data: [{ id: 'k1', ownerId: 'o1', ownerName: 'Margaret' }] })
  api.post.mockResolvedValue({ data: '' })
})

it('shows nothing for a parent whose key they do not hold', async () => {
  api.get.mockResolvedValue({ data: [{ id: 'k2', ownerId: 'o2', ownerName: 'Tom' }] })
  const { container } = show()
  await waitFor(() => expect(api.get).toHaveBeenCalledWith('/passon/keyholders/held-by-me'))
  expect(container).toBeEmptyDOMElement()
})

it('gives the key back only after a yes', async () => {
  const user = userEvent.setup()
  show()
  await user.click(await screen.findByRole('button', { name: 'Give the key back' }))
  expect(screen.getByText('Margaret will see that you no longer hold a key.')).toBeInTheDocument()
  expect(api.post).not.toHaveBeenCalled()

  await user.click(screen.getByRole('button', { name: 'Give it back' }))
  await waitFor(() => expect(screen.queryByText('You hold a key for Margaret.')).not.toBeInTheDocument())
  expect(api.post).toHaveBeenCalledWith('/passon/keyholders/k1/resign')
})

it('keeps the line when giving it back fails', async () => {
  api.post.mockRejectedValue(new Error('offline'))
  const user = userEvent.setup()
  show()
  await user.click(await screen.findByRole('button', { name: 'Give the key back' }))
  await user.click(screen.getByRole('button', { name: 'Give it back' }))
  await waitFor(() => expect(toast.error).toHaveBeenCalled())
  expect(screen.getByText('You hold a key for Margaret.')).toBeInTheDocument()
})
