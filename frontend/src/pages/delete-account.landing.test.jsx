import { expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { BrowserRouter, Route, Routes } from 'react-router-dom'

vi.mock('../api/axios', () => ({ default: { delete: vi.fn().mockResolvedValue({}) } }))
vi.mock('posthog-js', () => ({ default: { reset: vi.fn(), identify: vi.fn() } }))

import AccountData from '../components/AccountData'
import { AuthProvider } from '../context/AuthContext'
import { ToastProvider } from '../context/ToastContext'
import { PrivateRoute, PublicRoute } from '../routes/guards'

it('lands on the front page, signed out, after deleting the account', async () => {
  localStorage.setItem('token', `x.${btoa(JSON.stringify({ sub: 'u', role: 'HELPER', exp: 4e9 }))}.x`)
  window.history.pushState({}, '', '/profile')
  render(
    <AuthProvider><ToastProvider><BrowserRouter><Routes>
      <Route path="/" element={<PublicRoute><p>Front page</p></PublicRoute>} />
      <Route path="/login" element={<PublicRoute><p>Log in page</p></PublicRoute>} />
      <Route path="/profile" element={<PrivateRoute><AccountData /></PrivateRoute>} />
    </Routes></BrowserRouter></ToastProvider></AuthProvider>,
  )
  const user = userEvent.setup()
  await user.click(screen.getByRole('button', { name: 'Delete my account' }))
  await user.click(screen.getAllByRole('button', { name: 'Delete my account' }).at(-1))
  await new Promise(done => setTimeout(done, 550))
  await user.click(screen.getByRole('button', { name: 'Delete forever' }))
  expect(await screen.findByText('Front page')).toBeInTheDocument()
  expect(window.location.pathname).toBe('/')
  expect(localStorage.getItem('token')).toBeNull()
})
