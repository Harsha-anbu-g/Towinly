// One reunion's page, by seat and step: the elder at "Who plans" sees the
// people allowed; the organiser at "Finding" gets the list tools and never the
// elder's approve button; the elder's approve button appears only once
// someone is coming, and says why until then.
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import ReunionDetail from './ReunionDetail'

vi.mock('../api/axios', () => ({
  default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), patch: vi.fn(), delete: vi.fn() },
}))
vi.mock('../context/useAuth', () => ({
  useAuth: () => ({ user: { role: 'ELDER', userId: 'e1' } }),
}))
vi.mock('../context/useToast', () => ({
  useToast: () => ({ toast: { success: vi.fn(), error: vi.fn() } }),
}))
vi.mock('../components/NavBar', () => ({ default: () => <nav /> }))

import api from '../api/axios'

const base = {
  id: 'r1', elderId: 'e1', elderName: 'Margaret',
  institution: 'B.Sc. batch, Presidency College', years: '1968 to 1971', city: 'Madras',
  guests: [], guestCount: 0, comingCount: 0, arrivedCount: 0, homeCount: 0,
}

const serve = (reunion, organisers = []) => {
  api.get.mockImplementation((url) =>
    Promise.resolve({ data: url.endsWith('/organisers') ? organisers : reunion })
  )
}

const renderPage = () =>
  render(
    <MemoryRouter initialEntries={['/reunion/r1']}>
      <Routes>
        <Route path="/reunion/:reunionId" element={<ReunionDetail />} />
      </Routes>
    </MemoryRouter>
  )

beforeEach(() => vi.clearAllMocks())

describe('ReunionDetail', () => {
  it('the elder at Who plans sees the people allowed and why', async () => {
    serve({ ...base, step: 'ORGANISER', myRole: 'ELDER' }, [
      { userId: 'h1', name: 'Priya', kind: 'HELPER' },
      { userId: 'f1', name: 'Sarah', kind: 'FAMILY', relationship: 'Daughter' },
    ])
    renderPage()
    expect(await screen.findByText('Step 2 of 7 · Who plans')).toBeInTheDocument()
    expect(await screen.findByText('Priya')).toBeInTheDocument()
    expect(screen.getByText('Helper you fully trust')).toBeInTheDocument()
    expect(screen.getByText('Daughter')).toBeInTheDocument()
    expect(screen.queryByText('Approve the guest list')).not.toBeInTheDocument()
  })

  it('asks before a half-written plan is left behind, and not once it is saved', async () => {
    const plan = { ...base, step: 'PLAN', myRole: 'ORGANISER', organiserId: 'h1', organiserName: 'Priya', guests: [], guestCount: 0 }
    serve(plan)
    renderPage()
    fireEvent.change(await screen.findByLabelText('When'), { target: { value: 'Sunday' } })
    fireEvent.click(screen.getByText(/All reunions/))
    expect(await screen.findByText('Leave without saving?')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Keep writing' }))
    api.put.mockResolvedValue({ data: { ...plan, plannedOn: 'Sunday' } })
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: 'Save the plan' })) })
    expect(api.put).toHaveBeenCalled()
    fireEvent.click(screen.getByText(/All reunions/))
    expect(screen.queryByText('Leave without saving?')).not.toBeInTheDocument()
  })

  it('the organiser at Finding gets the list tools and never the approve button', async () => {
    serve({
      ...base, step: 'FINDING', myRole: 'ORGANISER', organiserId: 'h1', organiserName: 'Priya',
      guests: [{ id: 'g1', name: 'Kumar', state: 'REMEMBERED' }], guestCount: 1,
    })
    renderPage()
    expect(await screen.findByText('Kumar')).toBeInTheDocument()
    expect(screen.getByText('For Margaret')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Add to the list' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Found' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Step down from planning' })).toBeInTheDocument()
    expect(screen.queryByText('Approve the guest list')).not.toBeInTheDocument()
    expect(screen.queryByText('Stop this reunion')).not.toBeInTheDocument()
  })

  it('the elder at Finding sees approve only once someone is coming, with the reason until then', async () => {
    serve({
      ...base, step: 'FINDING', myRole: 'ELDER', organiserName: 'Priya',
      guests: [{ id: 'g1', name: 'Kumar', state: 'REACHED' }], guestCount: 1, comingCount: 0,
    })
    renderPage()
    const approve = await screen.findByRole('button', { name: 'Approve the guest list' })
    expect(approve).toBeDisabled()
    expect(screen.getByText('At least one guest needs to be coming before the plan.')).toBeInTheDocument()
    expect(screen.getByText('Priya is planning it')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Add to the list' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Stop this reunion' })).toBeInTheDocument()
  })

  it('approves the plan she read, and shows the new one when it has changed', async () => {
    const read = { ...base, step: 'PLAN', myRole: 'ELDER', plannedOn: 'Sunday', venue: 'The park', comingCount: 1 }
    serve(read)
    renderPage()
    const approve = await screen.findByRole('button', { name: 'Approve the plan' })
    api.post.mockRejectedValue({ response: { status: 400, data: { message: 'The plan has changed. Please read it again.' } } })
    serve({ ...read, venue: 'The hotel' })
    await userEvent.setup().click(approve)
    expect(api.post).toHaveBeenCalledWith('/reunions/r1/advance', null, { params: { from: 'PLAN', plannedOn: 'Sunday', venue: 'The park' } })
    expect(await screen.findByText('The hotel')).toBeInTheDocument()
  })

  it('asks before ending a day nobody was marked as arrived on', async () => {
    const day = { ...base, step: 'DAY', myRole: 'ELDER', comingCount: 1, guests: [{ id: 'g1', name: 'Kumar', state: 'COMING' }], guestCount: 1 }
    serve(day)
    api.post.mockResolvedValue({ data: { ...day, step: 'SEND_OFF' } })
    const user = userEvent.setup()
    renderPage()
    await user.click(await screen.findByRole('button', { name: 'The day is over' }))
    await user.click(screen.getByRole('button', { name: 'Not yet' }))
    expect(api.post).not.toHaveBeenCalled()
    await user.click(screen.getByRole('button', { name: 'The day is over' }))
    await user.click(screen.getByRole('button', { name: 'Yes, it is over' }))
    expect(await screen.findByText('Step 6 of 7 · Send-off')).toBeInTheDocument()
    expect(screen.queryByText('Is the day over?')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Arrived' })).toBeInTheDocument()
  })

  it.each([['DAY', 'Undo'], ['SEND_OFF', 'Did not come']])('an arrival marked by mistake can be taken back at %s', async (step, name) => {
    const guest = { id: 'g1', name: 'Kumar', state: 'COMING', arrivedAt: '2026-12-14T11:00:00' }
    const now = { ...base, step, myRole: 'ORGANISER', comingCount: 1, arrivedCount: 1, guests: [guest], guestCount: 1 }
    serve(now)
    api.delete.mockResolvedValue({ data: { ...now, arrivedCount: 0, guests: [{ ...guest, arrivedAt: null }] } })
    renderPage()
    await userEvent.setup().click(await screen.findByRole('button', { name }))
    expect(api.delete).toHaveBeenCalledWith('/reunions/r1/guests/g1/arrived')
    await waitFor(() => expect(screen.getByRole('button', { name: 'Arrived' })).toBeInTheDocument())
  })

  it.each([['Arrived', 'ORGANISER'], ['The day is over', 'ELDER']])('two clicks in the same moment on %s send one', async (name, myRole) => {
    serve({ ...base, step: 'DAY', myRole, comingCount: 1, arrivedCount: 1, guests: [{ id: 'g1', name: 'Kumar', state: 'COMING' }], guestCount: 1 })
    api.post.mockReturnValue(new Promise(() => {}))
    renderPage()
    const button = await screen.findByRole('button', { name })
    act(() => { button.click(); button.click() })
    await waitFor(() => expect(api.post).toHaveBeenCalledTimes(1))
  })

  it('done reads as a story: who came, everyone home', async () => {
    serve({ ...base, step: 'DONE', myRole: 'ELDER', thankYou: 'Thank you all for coming', arrivedCount: 4, homeCount: 4 })
    renderPage()
    expect(await screen.findByText('4 came, and every one of them got home.')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /Keep the story in your box/ })).toBeInTheDocument()
    expect(screen.queryByText('Stop this reunion')).not.toBeInTheDocument()
  })
})
