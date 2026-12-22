// The landing page sends each visitor here with their side already picked
// (/register?role=HELPER). The form opens on that role; anything else falls
// back to Elder. The demo lives on the log-in page only; here it is one link.
import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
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

  it('keeps the demo off the sign-up page (it lives on the front page and log-in)', () => {
    open('/register')
    expect(screen.queryByRole('button', { name: /try as an elder/i })).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Try the demo' })).not.toBeInTheDocument()
  })

  it('only promises checks the site really does', () => {
    open('/register')
    expect(screen.queryByText('Verified and safe community')).not.toBeInTheDocument()
    expect(screen.getByText('Phone and ID checks you can see')).toBeInTheDocument()
  })
})
