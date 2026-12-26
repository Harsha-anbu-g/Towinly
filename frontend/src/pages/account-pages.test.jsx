import { beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen, waitFor, within, act, fireEvent } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'

const auth = vi.hoisted(() => ({ user: null, login: vi.fn(), logout: vi.fn() }))
vi.mock('../api/axios', () => ({ default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() } }))
vi.mock('../context/useAuth', () => ({ useAuth: () => auth }))
vi.mock('../context/useToast', () => ({ useToast: () => ({ toast: {} }) }))
vi.mock('../components/NavBar', () => ({ default: () => <nav /> }))

import api from '../api/axios'
import VerifyEmail from './VerifyEmail'
import ResetPassword from './ResetPassword'
import FinishSetup from './FinishSetup'
import Register from './Register'
import ProfileEdit from './ProfileEdit'
import ChangePassword from './ChangePassword'
import Feedback from './Feedback'
import LocationPrompt from '../components/LocationPrompt'
import * as i18n from '../i18n'
import { signUpDraft } from '../lib/signUpDraft'

const open = (page, at = '/here') => render(
  <MemoryRouter initialEntries={[at]}>
    <Routes>
      <Route path="/here" element={page} />
      <Route path="/login" element={<p>log-in page</p>} />
      <Route path="*" element={<p>somewhere else</p>} />
    </Routes>
  </MemoryRouter>
)

beforeEach(() => {
  vi.clearAllMocks()
  auth.user = null
  api.get.mockResolvedValue({ data: [] })
})

describe('the link in the email', () => {
  it('a lost connection offers another try and never calls the link bad', async () => {
    api.post.mockRejectedValueOnce(new Error('Network Error')).mockResolvedValueOnce({ data: {} })
    open(<VerifyEmail />, '/here?token=t')
    await userEvent.click(await screen.findByRole('button', { name: 'Try again' }))
    expect(await screen.findByText('Email verified')).toBeInTheDocument()
    expect(screen.queryByText(/invalid/)).toBeNull()
  })

  it('a busy server is not a bad link either', async () => {
    api.post.mockRejectedValue({ response: { status: 429 } })
    open(<VerifyEmail />, '/here?token=t')
    expect(await screen.findByText('Could not reach Towinly')).toBeInTheDocument()
  })

  it('a used link offers both logging in and signing up', async () => {
    api.post.mockRejectedValue({ response: { status: 400 } })
    open(<VerifyEmail />, '/here?token=t')
    expect(await screen.findByRole('link', { name: 'Go to log in →' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Back to sign up →' })).toBeInTheDocument()
  })

  it('names the account already open and logs it out only on a press', async () => {
    auth.user = { userId: 'm' }
    api.post.mockResolvedValue({ data: {} })
    api.get.mockResolvedValue({ data: { name: 'Margaret' } })
    open(<VerifyEmail />, '/here?token=t')
    expect(await screen.findByText('Margaret is logged in on this browser.')).toBeInTheDocument()
    expect(auth.logout).not.toHaveBeenCalled()
    await userEvent.click(screen.getByRole('button', { name: 'Log out and use another account' }))
    expect(auth.logout).toHaveBeenCalledTimes(1)
  })
})

it('a new password that never reached the server does not blame the link', async () => {
  api.post.mockRejectedValue(new Error('Network Error'))
  open(<ResetPassword />, '/here?token=t')
  await userEvent.type(screen.getByLabelText(/New password/), 'long enough')
  await userEvent.type(screen.getByLabelText(/Re-enter/), 'long enough')
  await userEvent.click(screen.getByRole('button', { name: 'Update password' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('Could not reach Towinly. Please try again.')
})

it('the last Google step always has a way back to log in', async () => {
  render(
    <MemoryRouter initialEntries={[{ pathname: '/here', state: { onboardingToken: 'code' } }]}>
      <Routes><Route path="/here" element={<FinishSetup />} /><Route path="/login" element={<p>log-in page</p>} /></Routes>
    </MemoryRouter>
  )
  await userEvent.click(screen.getByRole('link', { name: 'Go to log in' }))
  expect(screen.getByText('log-in page')).toBeInTheDocument()
})

describe('creating an account', () => {
  it('keeps the fields, never the password, while the page is there, and forgets them after', async () => {
    const page = open(<Register />)
    await userEvent.type(screen.getByLabelText('Username'), 'edith_h')
    await userEvent.type(screen.getByLabelText('Password'), 'secret words')
    expect(signUpDraft()).toEqual({ username: 'edith_h', email: '', role: '', agreed: false })
    page.unmount()
    expect(signUpDraft()).toBeNull()
  })

  it('has the fields again when only the language changed', async () => {
    const page = open(<Register />)
    await userEvent.type(screen.getByLabelText('Username'), 'edith_h')
    await i18n.loadLanguage('fr')
    act(() => i18n.__setLanguageForTests('fr'))
    page.unmount()
    act(() => i18n.__setLanguageForTests('en'))
    open(<Register />)
    expect(screen.getByLabelText('Username')).toHaveValue('edith_h')
  })

  it('the terms window takes the focus and gives it back', async () => {
    open(<Register />)
    const terms = screen.getAllByRole('button', { name: /Terms/ })[0]
    await userEvent.click(terms)
    const dialog = screen.getByRole('dialog')
    expect(within(dialog).getAllByRole('button', { name: 'Close' })[0]).toHaveFocus()
    await userEvent.tab()
    expect(dialog).toContainElement(document.activeElement)
    await userEvent.keyboard('{Escape}')
    expect(screen.queryByRole('dialog')).toBeNull()
    expect(terms).toHaveFocus()
  })
})

describe('the profile page', () => {
  const profile = { name: 'Margaret', username: 'margaret', age: 73, bio: '', interests: [], languages: [], city: 'Leeds', photoUrl: null }
  const openProfile = async (over = {}, reviews = () => Promise.resolve({ data: [] })) => {
    auth.user = { userId: 'm', role: 'ELDER' }
    api.get.mockImplementation((url) => {
      if (url === '/profile/me') return Promise.resolve({ data: { ...profile, ...over } })
      if (/review/.test(url)) return reviews()
      return Promise.resolve({ data: [] })
    })
    api.put.mockResolvedValue({ data: {} })
    open(<ProfileEdit />)
    await screen.findByDisplayValue('Margaret')
  }
  const save = () => userEvent.click(screen.getByRole('button', { name: 'Save Profile' }))

  it('refuses a cleared date of birth in plain words', async () => {
    await openProfile({ dateOfBirth: '1950-02-03' })
    fireEvent.change(screen.getByLabelText('Date of Birth'), { target: { value: '' } })
    await save()
    expect(await screen.findByText("Your date of birth can't be removed here, only changed.")).toBeInTheDocument()
    expect(api.put).not.toHaveBeenCalled()
  })

  it.each([['', 'Please add your age or your date of birth.'], ['17', 'Towinly is for people aged 18 and over.']])(
    'refuses the age "%s" before it is sent', async (age, words) => {
      await openProfile({ age: '' })
      if (age) await userEvent.type(screen.getByLabelText('Age'), age)
      await save()
      expect(await screen.findByText(words)).toBeInTheDocument()
      expect(api.put).not.toHaveBeenCalled()
    })

  it('shows a failed load of reviews, not "no reviews"', async () => {
    let tries = 0
    await openProfile({}, () => (tries++ ? Promise.resolve({ data: [] }) : Promise.reject(new Error('down'))))
    expect(screen.queryByText(/No reviews yet/)).toBeNull()
    await userEvent.click(await screen.findByRole('button', { name: 'Try again' }))
    expect(await screen.findByText(/No reviews yet/)).toBeInTheDocument()
  })

  it('has a photo button the keyboard can reach', async () => {
    await openProfile()
    expect(screen.getByRole('button', { name: 'Change photo' })).toBeEnabled()
  })
})

describe('the password page', () => {
  it('never guesses that there is a password', async () => {
    api.get.mockRejectedValueOnce(new Error('down')).mockResolvedValueOnce({ data: { hasPassword: false } })
    open(<ChangePassword />)
    await userEvent.click(await screen.findByRole('button', { name: 'Try again' }))
    expect(await screen.findByRole('heading', { name: 'Set a Password' })).toBeInTheDocument()
    expect(screen.queryByLabelText('Current password')).toBeNull()
  })
})

it('feedback stars are buttons with names', async () => {
  open(<Feedback />)
  const idea = screen.getByRole('group', { name: 'Idea' })
  await userEvent.click(within(idea).getByRole('button', { name: '4 stars' }))
  expect(within(idea).getByRole('button', { name: '4 stars' })).toHaveAttribute('aria-pressed', 'true')
  expect(within(idea).getByRole('button', { name: '5 stars' })).toHaveAttribute('aria-pressed', 'false')
})

it('a place that could not be saved is not shown as saved', async () => {
  const onResolved = vi.fn()
  api.get.mockResolvedValue({ data: { lat: 1, lng: 2, city: 'Leeds' } })
  api.put.mockRejectedValue(new Error('down'))
  render(<LocationPrompt onResolved={onResolved} />)
  await userEvent.type(screen.getByLabelText('Town or postcode'), 'Leeds')
  await userEvent.click(screen.getByRole('button', { name: 'Find' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('We could not save your place. Please try again.')
  await waitFor(() => expect(onResolved).not.toHaveBeenCalled())
})
