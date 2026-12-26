import { beforeEach, describe, expect, it, vi } from 'vitest'
import { act, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import ProfileEdit from './ProfileEdit'
import { askBeforeLeaving } from '../lib/leaveQuestion'

vi.mock('../api/axios', () => ({ default: { get: vi.fn(), put: vi.fn(), post: vi.fn(), delete: vi.fn() } }))
vi.mock('../context/useAuth', () => ({
  useAuth: () => ({ user: { role: 'ELDER', name: 'Margaret' }, logout: vi.fn() }),
}))
vi.mock('../context/useToast', () => ({ useToast: () => ({ toast: {} }) }))
vi.mock('../components/NavBar', () => ({ default: () => <nav /> }))

import api from '../api/axios'

const profile = { name: 'Margaret', username: 'margaret', age: 73, bio: 'I like cards', verificationStatus: 'NONE', interests: [], languages: [], hasPassword: true }

describe('leaving the profile page', () => {
  beforeEach(async () => {
    vi.clearAllMocks()
    api.get.mockImplementation((url) => Promise.resolve({ data: url === '/profile/me' ? profile : [] }))
    api.put.mockResolvedValue({ data: {} })
    render(<MemoryRouter><ProfileEdit /></MemoryRouter>)
    await screen.findByDisplayValue('I like cards')
  })

  it('asks when something was changed and not saved, and not after a save', async () => {
    const user = userEvent.setup()
    const go = vi.fn()
    act(() => askBeforeLeaving(go))
    expect(go).toHaveBeenCalledTimes(1)

    await user.type(screen.getByDisplayValue('I like cards'), ' and tea')
    act(() => askBeforeLeaving(go))
    expect(await screen.findByText('Leave without saving?')).toBeInTheDocument()
    expect(go).toHaveBeenCalledTimes(1)
    await user.click(screen.getByRole('button', { name: 'Keep writing' }))

    await user.click(screen.getByRole('button', { name: 'Save Profile' }))
    await waitFor(() => expect(api.put).toHaveBeenCalled())
    await screen.findByText('Profile saved.')
    act(() => askBeforeLeaving(go))
    expect(go).toHaveBeenCalledTimes(2)
  })

  it('does not ask when the age is typed back to what it was', async () => {
    const user = userEvent.setup()
    const go = vi.fn()
    const age = screen.getByDisplayValue('73')
    await user.clear(age)
    await user.type(age, '73')
    act(() => askBeforeLeaving(go))
    expect(go).toHaveBeenCalledTimes(1)
  })

  it('asks when a number, a town or a contact is half written', async () => {
    const user = userEvent.setup()
    const go = vi.fn()
    const asksThenKeep = async () => {
      act(() => askBeforeLeaving(go))
      expect(await screen.findByText('Leave without saving?')).toBeInTheDocument()
      await user.click(screen.getByRole('button', { name: 'Keep writing' }))
    }
    await user.click(screen.getByRole('button', { name: 'Change number' }))
    await user.type(screen.getByRole('textbox', { name: 'Phone number' }), '514')
    await asksThenKeep()
    await user.click(screen.getAllByRole('button', { name: 'Cancel' })[0])

    await user.click(screen.getByRole('button', { name: 'Add contact' }))
    act(() => askBeforeLeaving(go))
    expect(go).toHaveBeenCalledTimes(1)
    await user.type(screen.getByLabelText('Relationship'), 'Son')
    await asksThenKeep()
    expect(go).toHaveBeenCalledTimes(1)
  })
})

describe('a word still in its box, and the buttons that leave', () => {
  beforeEach(async () => {
    vi.clearAllMocks()
    api.get.mockImplementation((url) => Promise.resolve({ data: url === '/profile/me' ? profile : [] }))
    api.put.mockResolvedValue({ data: {} })
    render(<MemoryRouter><ProfileEdit /></MemoryRouter>)
    await screen.findByDisplayValue('I like cards')
  })

  it('counts a half-typed interest, and Save keeps it', async () => {
    const user = userEvent.setup()
    const go = vi.fn()
    await user.type(screen.getByPlaceholderText('Type an interest, press Enter…'), 'garden')
    act(() => askBeforeLeaving(go))
    expect(await screen.findByText('Leave without saving?')).toBeInTheDocument()
    expect(go).not.toHaveBeenCalled()
    await user.click(screen.getByRole('button', { name: 'Keep writing' }))

    await user.click(screen.getByRole('button', { name: 'Save Profile' }))
    await screen.findByText('Profile saved.')
    expect(api.put.mock.calls[0][1].interests).toEqual(['garden'])
    expect(screen.getByRole('button', { name: 'Remove garden' })).toBeInTheDocument()
    act(() => askBeforeLeaving(go))
    expect(go).toHaveBeenCalledTimes(1)
  })

  it('counts an ID photo that was chosen and not sent', async () => {
    const user = userEvent.setup()
    const go = vi.fn()
    await user.upload(screen.getByLabelText('ID document'), new File(['x'], 'id.png', { type: 'image/png' }))
    act(() => askBeforeLeaving(go))
    expect(await screen.findByText('Leave without saving?')).toBeInTheDocument()
    expect(go).not.toHaveBeenCalled()
  })

  it.each(['Manage My Family', 'Change Password'])('"%s" asks before it leaves', async (name) => {
    const user = userEvent.setup()
    await user.type(screen.getByDisplayValue('I like cards'), ' and tea')
    await user.click(screen.getByRole('button', { name }))
    expect(await screen.findByText('Leave without saving?')).toBeInTheDocument()
  })
})

describe('a contact on the profile page saved without a country code', () => {
  it('says no text can reach it', async () => {
    api.get.mockImplementation((url) => Promise.resolve({
      data: url === '/profile/me' ? profile
        : url.includes('contacts') ? [{ id: 'e1', name: 'Sarah', phone: '647 555 0123', needsCountryCode: true }] : [],
    }))
    render(<MemoryRouter><ProfileEdit /></MemoryRouter>)
    expect(await screen.findByText(/Texts may not reach this number/)).toBeInTheDocument()
  })
})
