import { beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'

vi.mock('../api/axios', () => ({ default: { get: vi.fn(), post: vi.fn(), delete: vi.fn() } }))
vi.mock('../context/useToast', () => ({ useToast: () => ({ toast: { success: vi.fn(), error: vi.fn(), info: vi.fn() } }) }))
vi.mock('../context/useAuth', () => ({ useAuth: () => ({ user: { userId: 'me', role: 'ELDER' } }) }))
vi.mock('../components/NavBar', () => ({ default: ({ tabs }) => <nav>{tabs}</nav> }))

import api from '../api/axios'
import { SosProvider } from '../context/SosContext'
import EmergencyContacts from './EmergencyContacts'
import FamilyHome from './FamilyHome'
import Messages from './Messages'
import MessagesInbox from './MessagesInbox'
import PassOn from './PassOn'

const FAILED = /We couldn't load this right now/
const down = () => Promise.reject(new Error('offline'))
const answer = (map) => api.get.mockImplementation((url) => {
  const key = Object.keys(map).find(k => url.startsWith(k))
  return key ? map[key]() : Promise.resolve({ data: {} })
})
const ok = (data) => () => Promise.resolve({ data, headers: {} })
const show = (page) => render(<MemoryRouter><SosProvider>{page}</SosProvider></MemoryRouter>)

beforeEach(() => vi.clearAllMocks())

describe('emergency contacts', () => {
  it('says the list did not load, never "No contacts yet", and offers another try', async () => {
    answer({ '/emergency/contacts': down })
    show(<EmergencyContacts />)
    expect(await screen.findByText(FAILED)).toBeInTheDocument()
    expect(screen.queryByText('No contacts yet')).not.toBeInTheDocument()
    expect(screen.queryByText('(0/3)')).not.toBeInTheDocument()

    answer({ '/emergency/contacts': ok([{ id: 'c1', name: 'Raj', phone: '+15145550188', inactivityDays: 5 }]) })
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByText('Raj')).toBeInTheDocument()
    expect(screen.queryByText(FAILED)).not.toBeInTheDocument()
  })

  it('sends one SOS however many times the button is pressed while it is sending', async () => {
    answer({ '/emergency/contacts': ok([]) })
    api.post.mockReturnValue(new Promise(() => {}))
    show(<EmergencyContacts />)
    await userEvent.click(screen.getByRole('button', { name: 'SOS: Call All Contacts Now' }))
    const busy = screen.getByRole('button', { name: 'Sending…' })
    expect(busy).toBeDisabled()
    await userEvent.click(busy)
    expect(api.post).toHaveBeenCalledTimes(1)
    sessionStorage.clear()
  })
})

describe('family home', () => {
  const links = ok({ activeLinks: [{ id: 'l1', elderId: 'e1', otherUserName: 'Margaret', iAmElder: false }] })
  const wellToday = ok({ elders: [{ elderId: 'e1', elderName: 'Margaret', checkedInToday: true, sharedHelpers: [] }] })

  it('does not say all is well when the alerts did not load', async () => {
    answer({ '/family/links': links, '/family/journey': wellToday, '/family/alerts': down })
    show(<FamilyHome />)
    expect(await screen.findByText("We couldn't check on Margaret right now.")).toBeInTheDocument()
    expect(screen.queryByText(/All looks well/)).not.toBeInTheDocument()

    await userEvent.click(screen.getByRole('tab', { name: 'News' }))
    expect(await screen.findByText(FAILED)).toBeInTheDocument()
    expect(screen.queryByText('No alerts right now')).not.toBeInTheDocument()
  })

  it('says all is well when everything loaded', async () => {
    answer({ '/family/links': links, '/family/journey': wellToday, '/family/alerts': ok({ alerts: [] }) })
    show(<FamilyHome />)
    expect(await screen.findByText(/All looks well/)).toBeInTheDocument()
  })

  it('does not say no parent is linked when the links did not load', async () => {
    answer({ '/family/links': down })
    show(<FamilyHome />)
    expect(await screen.findByText(FAILED)).toBeInTheDocument()
    expect(screen.queryByText('No parent linked yet')).not.toBeInTheDocument()
  })
})

describe('messages', () => {
  const friend = { id: 'c1', otherUserId: 'u2', otherUserName: 'Raj', type: 'HELPER', status: 'ACTIVE', currentTrustLevel: 'MESSAGING' }
  const openChat = () => render(
    <MemoryRouter initialEntries={['/messages/c1']}>
      <Routes><Route path="/messages/:connectionId" element={<Messages />} /></Routes>
    </MemoryRouter>
  )
  const noMessages = ok({ content: [] })
  const refused = (status) => () => Promise.reject({ response: { status, data: { message: 'x' } } })

  it('the inbox says it did not load instead of "No conversations yet"', async () => {
    answer({ '/connections': down })
    show(<MessagesInbox />)
    expect(await screen.findByText(FAILED)).toBeInTheDocument()
    expect(screen.queryByText('No conversations yet')).not.toBeInTheDocument()
  })

  it('a chat that did not load does not ask for a first message', async () => {
    answer({ '/connections': ok([friend]), '/messages/c1': down })
    openChat()
    expect(await screen.findByText(FAILED)).toBeInTheDocument()
    expect(screen.queryByText(/Send the first message/)).not.toBeInTheDocument()
  })

  it('an open chat can be written in', async () => {
    answer({ '/connections': ok([friend]), '/messages/c1': noMessages })
    openChat()
    expect(await screen.findByText(/Send the first message/)).toBeInTheDocument()
    expect(screen.getByRole('textbox', { name: 'Message' })).toBeEnabled()
  })

  it.each([
    ['before the messaging step', { ...friend, currentTrustLevel: 'DISCOVERED' }, noMessages, /Messages unlock at the next trust step/],
    ['on a break', { ...friend, status: 'PAUSED' }, noMessages, /You two are on a break/],
    ['closed by the server', friend, refused(409), /This chat is closed right now/],
    ['gone', friend, refused(404), /This friendship is not here any more/],
  ])('a chat %s says so and has no message box', async (_name, conn, messages, words) => {
    answer({ '/connections': ok([conn]), '/messages/c1': messages })
    openChat()
    expect(await screen.findByText(words)).toBeInTheDocument()
    expect(screen.queryByRole('textbox', { name: 'Message' })).not.toBeInTheDocument()
  })

  it('Resume brings a paused chat back', async () => {
    let status = 'PAUSED'
    answer({ '/connections': () => ok([{ ...friend, status }])(), '/messages/c1': noMessages })
    api.post.mockImplementation(async () => { status = 'ACTIVE'; return {} })
    openChat()
    await userEvent.click(await screen.findByRole('button', { name: 'Resume' }))
    expect(api.post).toHaveBeenCalledWith('/trust/c1/resume')
    await waitFor(() => expect(screen.getByRole('textbox', { name: 'Message' })).toBeInTheDocument())
  })
})

describe('what I pass on', () => {
  it('does not show the sealed box as never set up when it did not load', async () => {
    answer({ '/passon': down, '/connections': ok([]), '/family/links': ok({ activeLinks: [] }) })
    render(<MemoryRouter initialEntries={['/what-i-pass-on?tab=sealed']}><PassOn /></MemoryRouter>)
    expect(await screen.findByText(FAILED)).toBeInTheDocument()
  })
})
