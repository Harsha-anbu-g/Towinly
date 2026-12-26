// The landing page sends each visitor here with their side already picked
// (/register?role=HELPER). The form opens on that role; anything else falls
// back to Elder. The demo box sits above the form, as on log-in.
import { describe, it, expect, vi } from 'vitest'
import { fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import Register from './Register'

vi.mock('../api/axios', () => ({ default: { post: vi.fn() } }))
vi.mock('../context/useAuth', () => ({ useAuth: () => ({ login: vi.fn() }) }))

const open = (path) => render(<MemoryRouter initialEntries={[path]}><Register /></MemoryRouter>)
const pressed = (name) => screen.getByRole('button', { name }).getAttribute('aria-pressed')

describe('Register role preset', () => {
  it('opens on Helper when the link says role=HELPER', () => {
    open('/register?role=HELPER')
    expect(pressed(/^helper/i)).toBe('true')
    expect(pressed(/^elder/i)).toBe('false')
  })

  it('opens on the family option when the link says role=FAMILY', () => {
    open('/register?role=FAMILY')
    expect(pressed(/^family$/i)).toBe('true')
  })

  it('picks no role for a missing or unknown role, so nobody signs up as the wrong one', () => {
    open('/register?role=ADMIN')
    for (const role of [/^elder/i, /^helper/i, /^family/i]) expect(pressed(role)).toBe('false')
  })

  it('takes the who-are-you question off the form once a role is chosen', () => {
    open('/register')
    fireEvent.submit(document.querySelector('form'))
    const asked = () => screen.queryAllByRole('alert').some((a) => /who are you joining as/i.test(a.textContent))
    expect(asked()).toBe(true)
    fireEvent.click(screen.getByRole('button', { name: /^helper/i }))
    expect(asked()).toBe(false)
  })

  it('offers the demo on the sign-up page, for people who only want to look', () => {
    open('/register')
    expect(screen.getByText('Try the demo')).toBeInTheDocument()
    expect(screen.getAllByRole('button', { name: /try as an elder/i })).toHaveLength(1)
  })

  it('only promises checks the site really does', () => {
    open('/register')
    expect(screen.queryByText('Verified and safe community')).not.toBeInTheDocument()
    expect(screen.getByText('Phone and ID checks you can see')).toBeInTheDocument()
  })
})
