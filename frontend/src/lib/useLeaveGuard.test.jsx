import { useState } from 'react'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { BrowserRouter, Link, Route, Routes } from 'react-router-dom'
import LanguagePicker from '../components/LanguagePicker'
import { currentLanguage } from '../i18n'
import { useLeaveGuard } from './useLeaveGuard'

function Letter() {
  const [text, setText] = useState('')
  const [leave, setLeave] = useState(null)
  useLeaveGuard(() => text.trim() !== '', (go) => setLeave(() => go))
  return (
    <>
      <textarea aria-label="letter" value={text} onChange={(e) => setText(e.target.value)} />
      <Link to="/messages">Messages</Link>
      <LanguagePicker />
      {leave && <button onClick={() => { setLeave(null); leave() }}>Leave</button>}
    </>
  )
}
const site = () => (
  <BrowserRouter>
    <Routes>
      <Route path="/home" element={<Link to="/letter">Write</Link>} />
      <Route path="/letter" element={<Letter />} />
      <Route path="/messages" element={<h1>Messages page</h1>} />
    </Routes>
  </BrowserRouter>
)

describe('leaving a page with half-written words', () => {
  let user
  beforeEach(async () => {
    user = userEvent.setup()
    window.history.pushState(null, '', '/home')
    render(site())
    await user.click(screen.getByText('Write'))
  })

  it('asks before a link, and goes there after yes', async () => {
    await user.type(screen.getByLabelText('letter'), 'Dear Nina')
    await user.click(screen.getByText('Messages'))
    expect(screen.getByLabelText('letter')).toHaveValue('Dear Nina')
    await user.click(screen.getByText('Leave'))
    expect(await screen.findByText('Messages page')).toBeInTheDocument()
  })

  it('asks before the Back button, and goes back after yes', async () => {
    await user.type(screen.getByLabelText('letter'), 'Dear Nina')
    act(() => window.history.back())
    await user.click(await screen.findByText('Leave'))
    expect(await screen.findByText('Write')).toBeInTheDocument()
    expect(window.location.pathname).toBe('/home')
  })

  it('keeps asking when Back is pressed again', async () => {
    await user.type(screen.getByLabelText('letter'), 'Dear Nina')
    act(() => window.history.back())
    await screen.findByText('Leave')
    act(() => window.history.back())
    await waitFor(() => expect(window.location.pathname).toBe('/letter'))
    expect(screen.getByLabelText('letter')).toHaveValue('Dear Nina')
  })

  it('asks again when a yes to Back did not close the page', async () => {
    window.history.pushState(null, '', '/letter?tab=boxes')
    await user.type(screen.getByLabelText('letter'), 'Dear Nina')
    act(() => window.history.back())
    await user.click(await screen.findByText('Leave'))
    await waitFor(() => expect(window.location.search).toBe(''))
    await user.type(screen.getByLabelText('letter'), ' again')
    act(() => window.history.back())
    expect(await screen.findByText('Leave')).toBeInTheDocument()
  })

  it('stops a reload only when there is something to lose', async () => {
    const reload = () => { const e = new Event('beforeunload', { cancelable: true }); window.dispatchEvent(e); return e.defaultPrevented }
    expect(reload()).toBe(false)
    await user.type(screen.getByLabelText('letter'), 'Dear Nina')
    expect(reload()).toBe(true)
  })

  it('hears the Back button before the router does, in the order Chrome uses', async () => {
    const heard = []
    const add = window.addEventListener.bind(window)
    const spy = vi.spyOn(window, 'addEventListener').mockImplementation((type, ...rest) => { if (type === 'popstate') heard.push(type); return add(type, ...rest) })
    vi.resetModules()
    await import('../App.jsx')
    expect(heard).toHaveLength(1)
    spy.mockRestore()
  }, 30000)

  it('asks before a new language clears the page', async () => {
    await user.type(screen.getByLabelText('letter'), 'Dear Nina')
    await user.click(screen.getByRole('radio', { name: 'Français' }))
    expect(await screen.findByText('Leave')).toBeInTheDocument()
    expect(currentLanguage()).toBe('en')
  })

  it('lets a link open in a new tab without asking', async () => {
    await user.type(screen.getByLabelText('letter'), 'Dear Nina')
    fireEvent.click(screen.getByText('Messages'), { metaKey: true })
    expect(screen.queryByText('Leave')).toBeNull()
  })

  it('never asks about an empty page', async () => {
    await user.click(screen.getByText('Messages'))
    expect(screen.getByText('Messages page')).toBeInTheDocument()
  })
})
