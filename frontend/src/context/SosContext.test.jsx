import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { act, fireEvent, render, screen } from '@testing-library/react'
import { Link, MemoryRouter, Route, Routes } from 'react-router-dom'

const signedIn = { user: { userId: 'margaret' } }
vi.mock('../api/axios', () => ({ default: { get: vi.fn(), post: vi.fn() } }))
vi.mock('./useAuth', () => ({ useAuth: () => signedIn }))

import api from '../api/axios'
import { SosProvider } from './SosContext'
import { ToastProvider } from './ToastContext'
import { useSos } from './useSos'

const wait = (ms) => act(async () => { await vi.advanceTimersByTimeAsync(ms) })

function Page({ name, to }) {
  const { countdown, press, sendNow } = useSos()
  return (
    <>
      <h1>{name}</h1>
      <button onClick={press}>{countdown === null ? 'SOS' : `Sending in ${countdown}`}</button>
      <button onClick={sendNow}>send now</button>
      <Link to={to}>go</Link>
    </>
  )
}

const tree = () => (
  <MemoryRouter>
    <ToastProvider>
      <SosProvider>
        <Routes>
          <Route path="/" element={<Page name="home" to="/other" />} />
          <Route path="/other" element={<Page name="other" to="/" />} />
        </Routes>
      </SosProvider>
    </ToastProvider>
  </MemoryRouter>
)

describe('the SOS countdown', () => {
  beforeEach(() => {
    vi.useFakeTimers()
    signedIn.user = { userId: 'margaret' }
    sessionStorage.clear()
    api.post.mockResolvedValue({ status: 200, data: { contactsTexted: 1, contactsTotal: 1, familyAlerted: true } })
  })
  afterEach(() => { vi.clearAllMocks(); vi.useRealTimers() })

  it('keeps counting and still sends once after moving to another page', async () => {
    render(tree())
    fireEvent.click(screen.getByText('SOS'))
    await wait(2000)
    fireEvent.click(screen.getByText('go'))

    expect(screen.getByText('other')).toBeInTheDocument()
    expect(screen.getByText('Sending in 3')).toBeInTheDocument()
    await wait(3000)
    expect(api.post).toHaveBeenCalledTimes(1)
  })

  it('can be cancelled from the other page', async () => {
    render(tree())
    fireEvent.click(screen.getByText('SOS'))
    fireEvent.click(screen.getByText('go'))
    await wait(1000)
    fireEvent.click(screen.getByText('Sending in 4'))
    expect(screen.getByText('SOS cancelled. Nothing was sent.')).toBeInTheDocument()
    await wait(10000)
    expect(api.post).not.toHaveBeenCalled()
  })

  it('never sends as a different person, and says it did not send', async () => {
    const view = render(tree())
    fireEvent.click(screen.getByText('SOS'))
    signedIn.user = null
    view.rerender(tree())
    await wait(4000)
    expect(api.post).not.toHaveBeenCalled()
    expect(screen.getByText(/Could not send SOS/)).toBeInTheDocument()
  })

  it('ignores the second half of an accidental double press', async () => {
    render(tree())
    fireEvent.click(screen.getByText('SOS'))
    fireEvent.click(screen.getByText('Sending in 5'))
    await wait(5000)
    expect(api.post).toHaveBeenCalledTimes(1)
  })

  it('carries on after the whole site is drawn again, as a language change or a reload does', async () => {
    const before = render(tree())
    fireEvent.click(screen.getByText('SOS'))
    await wait(1000)
    before.unmount()
    render(tree())
    expect(screen.getByText('Sending in 4')).toBeInTheDocument()
    await wait(4000)
    expect(api.post).toHaveBeenCalledTimes(1)
    expect(screen.getByText(/SOS sent to all emergency contacts/)).toBeInTheDocument()
  })

  it('leaves time to cancel when the page comes back late', async () => {
    const before = render(tree())
    fireEvent.click(screen.getByText('SOS'))
    before.unmount()
    await wait(8000)
    render(tree())
    expect(screen.getByText('Sending in 3')).toBeInTheDocument()
  })

  it('says it was not sent when the page comes back signed out', async () => {
    const before = render(tree())
    fireEvent.click(screen.getByText('SOS'))
    before.unmount()
    signedIn.user = null
    render(tree())
    expect(screen.getByText(/Could not send SOS/)).toBeInTheDocument()
    await wait(30000)
    expect(screen.getByText(/Could not send SOS/)).toBeInTheDocument()
    expect(api.post).not.toHaveBeenCalled()
  })

  it('never sends an old one when a closed tab is opened again later', async () => {
    const before = render(tree())
    fireEvent.click(screen.getByText('SOS'))
    before.unmount()
    await wait(10 * 60 * 1000)
    render(tree())
    expect(screen.getByText(/Could not send SOS/)).toBeInTheDocument()
    await wait(10000)
    expect(api.post).not.toHaveBeenCalled()
  })

  it('keeps the SOS on record when the answer is a log-out, so the log-in page can say so', async () => {
    api.post.mockRejectedValue({ response: { status: 401 }, leavingPage: true })
    const before = render(tree())
    fireEvent.click(screen.getByText('SOS'))
    await wait(5000)
    before.unmount()
    signedIn.user = null
    render(tree())
    expect(screen.getByText(/Could not send SOS/)).toBeInTheDocument()
  })

  it('sends one alert when the countdown and the big button are both used', async () => {
    render(tree())
    fireEvent.click(screen.getByText('SOS'))
    await wait(1000)
    fireEvent.click(screen.getByText('send now'))
    await wait(10000)
    expect(api.post).toHaveBeenCalledTimes(1)
  })

  it('treats a run of quick presses as one press', async () => {
    render(tree())
    for (let i = 0; i < 6; i += 1) {
      fireEvent.click(screen.getByRole('button', { name: /^(SOS|Sending in \d)$/ }))
      await wait(250)
    }
    expect(screen.queryByText('SOS cancelled. Nothing was sent.')).toBeNull()
    await wait(6000)
    expect(api.post).toHaveBeenCalledTimes(1)
  })

  it('ignores the presses a held key makes, however slowly they start', async () => {
    render(tree())
    const button = () => screen.getByRole('button', { name: /^(SOS|Sending in \d)$/ })
    const enter = (repeat) => { fireEvent.keyDown(button(), { key: 'Enter', repeat }); fireEvent.click(button()) }
    enter(false)
    await wait(1500)
    enter(true)
    await wait(1000)
    enter(true)
    fireEvent.keyUp(button(), { key: 'Enter' })
    expect(screen.queryByText('SOS cancelled. Nothing was sent.')).toBeNull()
    await wait(3000)
    expect(api.post).toHaveBeenCalledTimes(1)
  })

  it('takes a long press of the space bar as one press, and a second one cancels', async () => {
    render(tree())
    const button = () => screen.getByRole('button', { name: /^(SOS|Sending in \d)$/ })
    const holdSpace = () => {
      fireEvent.keyDown(button(), { key: ' ' })
      for (let i = 0; i < 20; i += 1) fireEvent.keyDown(button(), { key: ' ', repeat: true })
      fireEvent.keyUp(button(), { key: ' ' })
      fireEvent.click(button())
    }
    holdSpace()
    expect(screen.getByText('Sending in 5')).toBeInTheDocument()
    await wait(1000)
    holdSpace()
    expect(screen.getByText('SOS cancelled. Nothing was sent.')).toBeInTheDocument()
    await wait(10000)
    expect(api.post).not.toHaveBeenCalled()
  })

  const pressAndCancel = async () => {
    fireEvent.click(screen.getByText('SOS'))
    await wait(1000)
    fireEvent.click(screen.getAllByText(/Sending in/)[0])
  }

  it('says nothing was sent when the first press reached no one', async () => {
    const reachedNoOne = [
      () => api.post.mockRejectedValueOnce({ response: { status: 500 } }),
      () => api.post.mockRejectedValueOnce({ response: { status: 502, data: { contactsTexted: 0, contactsTotal: 0, familyAlerted: false } } }),
      () => api.post.mockResolvedValueOnce({ data: { contactsTexted: 0, contactsTotal: 2, familyAlerted: false } }),
    ]
    for (const answer of reachedNoOne) {
      answer()
      const page = render(tree())
      fireEvent.click(screen.getByText('send now'))
      await wait(20000)
      await pressAndCancel()
      expect(screen.getByText('SOS cancelled. Nothing was sent.')).toBeInTheDocument()
      page.unmount()
    }
  })

  it('never says nothing was sent when no answer came to the first press', async () => {
    const mayBeOut = [
      { response: { status: 504 } },
      { code: 'ECONNABORTED' },
      { response: { status: 429, data: { message: 'Your alert was already sent.' } } },
    ]
    for (const answer of mayBeOut) {
      api.post.mockRejectedValueOnce(answer)
      const page = render(tree())
      fireEvent.click(screen.getByText('send now'))
      await wait(20000)
      await pressAndCancel()
      expect(screen.getByText('The second SOS was cancelled.')).toBeInTheDocument()
      page.unmount()
    }
  })

  it('still knows about the first one after a reload or a new language, for a day', async () => {
    const before = render(tree())
    fireEvent.click(screen.getByText('send now'))
    await wait(20000)
    before.unmount()
    const after = render(tree())
    await pressAndCancel()
    expect(screen.getByText('The second SOS was cancelled.')).toBeInTheDocument()
    after.unmount()

    await wait(25 * 60 * 60 * 1000)
    render(tree())
    await pressAndCancel()
    expect(screen.getByText('SOS cancelled. Nothing was sent.')).toBeInTheDocument()
  })

  it('never tells the next person about the last one\'s SOS', async () => {
    const page = render(tree())
    fireEvent.click(screen.getByText('send now'))
    await wait(20000)
    signedIn.user = { userId: 'rose' }
    page.rerender(tree())
    await pressAndCancel()
    expect(screen.getByText('SOS cancelled. Nothing was sent.')).toBeInTheDocument()
  })

  it('never says nothing was sent after the big button sent one', async () => {
    render(tree())
    fireEvent.click(screen.getByText('send now'))
    await wait(120000)
    fireEvent.click(screen.getByText('SOS'))
    await wait(1000)
    fireEvent.click(screen.getAllByText(/Sending in/)[0])
    expect(screen.getByText('The second SOS was cancelled.')).toBeInTheDocument()
  })

  it('takes a mouse click while a key is held down or stuck', async () => {
    render(tree())
    fireEvent.keyDown(document.body, { key: 'a', repeat: true })
    fireEvent.keyDown(document.body, { key: 'Enter', repeat: true })
    fireEvent.click(screen.getByText('SOS'), { detail: 1 })
    await wait(5000)
    expect(api.post).toHaveBeenCalledTimes(1)
  })

  it('never says nothing was sent while the first alert is still on screen', async () => {
    render(tree())
    fireEvent.click(screen.getByText('SOS'))
    await wait(6000)
    fireEvent.click(screen.getByText('SOS'))
    await wait(1000)
    fireEvent.click(screen.getAllByText(/Sending in/)[0])
    expect(screen.getByText('The second SOS was cancelled.')).toBeInTheDocument()
    expect(screen.queryByText('SOS cancelled. Nothing was sent.')).toBeNull()
  })

  it('asks the server again after a reload mid-send, and never says nothing was sent', async () => {
    api.post.mockImplementationOnce(() => new Promise(() => {}))
    const before = render(tree())
    fireEvent.click(screen.getByText('SOS'))
    await wait(5000)
    before.unmount()
    api.post.mockRejectedValueOnce({ response: { status: 429, data: { message: 'Your alert was already sent.' } } })
    render(tree())
    expect(screen.queryByText(/^Sending in/)).toBeNull()
    await wait(100)
    expect(api.post).toHaveBeenCalledTimes(2)
    expect(screen.getByText('Your alert was already sent.')).toBeInTheDocument()
  })

  it('says it may have gone out when a tab closed mid-send is opened much later', async () => {
    api.post.mockImplementationOnce(() => new Promise(() => {}))
    const before = render(tree())
    fireEvent.click(screen.getByText('SOS'))
    await wait(5000)
    before.unmount()
    await wait(5 * 60 * 1000)
    render(tree())
    expect(screen.getByText(/Your SOS may already have been sent/)).toBeInTheDocument()
    expect(api.post).toHaveBeenCalledTimes(1)
    fireEvent.click(screen.getByText('SOS'))
    await wait(1000)
    fireEvent.click(screen.getAllByText(/Sending in/)[0])
    expect(screen.queryByText('SOS cancelled. Nothing was sent.')).toBeNull()
  })

  it('never sends an hour late when the computer slept during the countdown', async () => {
    render(tree())
    fireEvent.click(screen.getByText('SOS'))
    await wait(2000)
    vi.setSystemTime(Date.now() + 60 * 60 * 1000)
    await wait(4000)
    expect(api.post).not.toHaveBeenCalled()
    expect(screen.getByText(/Could not send SOS/)).toBeInTheDocument()
  })

  it('shows a way to stop it on pages that have no top bar', async () => {
    render(tree())
    fireEvent.click(screen.getByText('SOS'))
    await wait(1000)
    fireEvent.click(screen.getByText('Sending in 4, tap to cancel'))
    await wait(10000)
    expect(api.post).not.toHaveBeenCalled()
  })
})
