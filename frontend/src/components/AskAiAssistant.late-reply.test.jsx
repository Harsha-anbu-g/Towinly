import { it, expect, vi, beforeEach } from 'vitest'
import { render, screen, act } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import AskAiAssistant from './AskAiAssistant'

let mockUser
vi.mock('../context/useAuth', () => ({ useAuth: () => ({ user: mockUser }) }))
vi.mock('../api/axios', () => ({ default: { post: vi.fn(), get: vi.fn() } }))

import api from '../api/axios'

const page = () => <MemoryRouter initialEntries={['/guide']}><AskAiAssistant /></MemoryRouter>

const ask = async (user, words) => {
  await user.click(screen.getByRole('button', { name: /ask ai/i }))
  await user.type(screen.getByPlaceholderText(/type your question/i), words)
  await user.click(screen.getByRole('button', { name: /send/i }))
}

beforeEach(() => {
  vi.clearAllMocks()
  mockUser = { userId: 'A' }
})

it('drops an answer that arrives after somebody else has logged in', async () => {
  let answer
  api.post.mockImplementation((url) => (url === '/assistant/chat'
    ? new Promise((resolve) => { answer = resolve })
    : Promise.resolve({ data: {} })))
  const user = userEvent.setup()
  const { rerender } = render(page())
  await ask(user, 'Who are my friends?')

  mockUser = null
  rerender(page())
  mockUser = { userId: 'B' }
  rerender(page())
  await act(async () => answer({ data: {
    reply: 'Your friend is Priya.',
    action: { name: 'postHelpRequest', arguments: { title: 'Lift for A', category: 'TRANSPORTATION' } },
  } }))

  expect(screen.queryByText('Post this request?')).not.toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: /ask ai/i }))
  expect(screen.queryByText('Your friend is Priya.')).not.toBeInTheDocument()
  expect(api.post).toHaveBeenCalledTimes(1)
})

it('says to come back tomorrow when the day is used up, and to wait a minute otherwise', async () => {
  api.post.mockRejectedValueOnce({ response: { status: 429, data: { code: 'ASK_AI_DAY_LIMIT' } } })
  api.post.mockRejectedValueOnce({ response: { status: 429, data: {} } })
  const user = userEvent.setup()
  render(page())
  await ask(user, 'Hello')
  expect(await screen.findByText(/come back tomorrow/)).toBeInTheDocument()
  expect(screen.queryByText(/wait a minute/)).not.toBeInTheDocument()

  await user.type(screen.getByPlaceholderText(/type your question/i), 'Hello again')
  await user.click(screen.getByRole('button', { name: /send/i }))
  expect(await screen.findByText(/wait a minute/)).toBeInTheDocument()
})
