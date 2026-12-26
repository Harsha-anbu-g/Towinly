// Until now no test had ever pressed this button. Every SOS test stopped one
// step short of it: the wording on its own, the request on its own. These press
// the real button on the real page, hand it each answer from the SOS decision
// table (the same file the server test proves the server sends), and read what
// the page then tells the person.
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'

vi.mock('../api/axios', () => ({ default: { get: vi.fn(), post: vi.fn(), delete: vi.fn() } }))
vi.mock('../context/useToast', () => ({
  useToast: () => ({ toast: { success: vi.fn(), error: vi.fn() } }),
}))
vi.mock('../context/useAuth', () => ({ useAuth: () => ({ user: { userId: 'me', role: 'ELDER' } }) }))
vi.mock('../components/NavBar', () => ({ default: () => <nav /> }))

import api from '../api/axios'
import { SosProvider } from '../context/SosContext'
import EmergencyContacts from './EmergencyContacts'
import { sosTable, asAxios, WEBSITE_SAYS } from '../test/sosDecisionTable'

const SOS = 'SOS: Text All Contacts Now'
const SOS_SENT = 'SOS Sent'
const CALL = 'Could not send SOS. Please call your emergency contact directly.'

// The answer is made at the moment of the request, as a real one would be.
const pressSos = async (answer) => {
  api.get.mockResolvedValue({ data: [] })
  api.post.mockImplementation(answer)
  render(<SosProvider><EmergencyContacts /></SosProvider>)
  await userEvent.click(screen.getByRole('button', { name: SOS }))
}

describe('the SOS button on the Emergency Contacts page', () => {
  beforeEach(() => { vi.clearAllMocks(); sessionStorage.clear() })

  it('is checked against all twelve boxes of the decision table', () => {
    // it.each over an empty table would pass by running nothing.
    expect(sosTable.boxes).toHaveLength(12)
  })

  it.each(sosTable.boxes.map((box) => [box.box, box.told, box.answer]))('%s: the page says "%s"', async (_box, told, answer) => {
    await pressSos(() => asAxios(answer))

    expect(await screen.findByText(WEBSITE_SAYS[told](answer.body))).toBeInTheDocument()
    // The button itself turns to "SOS Sent" only when every contact was texted.
    const label = told === 'all contacts texted' ? SOS_SENT : SOS
    expect(screen.getByRole('button', { name: label })).toBeInTheDocument()
    expect(api.post).toHaveBeenCalledWith('/emergency/sos', null, { timeout: 15000 })
  })

  it('never shows a wifi sign-in page that answered "OK" as sent', async () => {
    await pressSos(() => Promise.resolve({ status: 200, data: '<html>Sign in to this network</html>' }))

    expect(await screen.findByText(CALL)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: SOS_SENT })).not.toBeInTheDocument()
  })

  it('says to call when the network never answers', async () => {
    await pressSos(() =>
      Promise.reject(Object.assign(new Error('timeout of 15000ms exceeded'), { code: 'ECONNABORTED' }))
    )

    expect(await screen.findByText('Your SOS may already have been sent. Please call your emergency contact to be sure.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: SOS_SENT })).not.toBeInTheDocument()
  })

  it("shows the server's own words for a second press within a minute", async () => {
    const { status, message } = sosTable.secondPress
    await pressSos(() => asAxios({ status, body: { message, status } }))

    expect(await screen.findByText(message)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: SOS_SENT })).not.toBeInTheDocument()
  })
})

describe('a contact saved without a country code', () => {
  it('says no text can reach it, and only that one', async () => {
    api.get.mockResolvedValue({
      data: [
        { id: 'e1', name: 'Sarah', phone: '647 555 0123', inactivityDays: 5, needsCountryCode: true },
        { id: 'e2', name: 'Tom', phone: '+16475550123', inactivityDays: 5, needsCountryCode: false },
      ],
    })
    render(<SosProvider><EmergencyContacts /></SosProvider>)
    expect(await screen.findByText('Tom')).toBeInTheDocument()
    expect(screen.getAllByText(/Texts may not reach this number/)).toHaveLength(1)
  })
})

describe('adding a saved number again with its country code', () => {
  it('shows the person once, without the line about texts', async () => {
    const old = { id: 'e1', name: 'Nina', phone: '5145550199', inactivityDays: 5, needsCountryCode: true }
    const whole = { id: 'e2', name: 'Nina', phone: '+15145550199', inactivityDays: 5, needsCountryCode: false }
    api.get.mockResolvedValueOnce({ data: [old] }).mockResolvedValue({ data: [whole] })
    api.post.mockResolvedValue({ data: whole })
    render(<SosProvider><EmergencyContacts /></SosProvider>)
    expect(await screen.findByText(/Texts may not reach this number/)).toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: '+ Add Contact' }))
    await userEvent.type(document.getElementById('ec-name'), 'Nina')
    await userEvent.type(document.getElementById('ec-phone'), '+1 514 555 0199')
    await userEvent.click(screen.getByRole('button', { name: 'Add Contact' }))

    expect(await screen.findByText('+15145550199')).toBeInTheDocument()
    expect(screen.getAllByText('Nina')).toHaveLength(1)
    expect(screen.queryByText(/Texts may not reach this number/)).toBeNull()
  })
})
