// The landing page is one ordinary scrolling page, like every large site we
// studied: the way in is on the first screen, each side has its own door, and
// the footer carries the site's pages.
import { describe, it, expect, beforeAll } from 'vitest'
import { render, screen, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import Landing from './Landing'
import { SECTIONS } from '../data/landingContent'

beforeAll(() => {
  window.matchMedia ??= () => ({ matches: false, addEventListener() {}, removeEventListener() {} })
})

const open = () => render(<MemoryRouter><Landing /></MemoryRouter>)
const href = (scope, name) => within(scope).getByRole('link', { name }).getAttribute('href')

describe('Landing', () => {
  it('keeps the top bar to Join alone (log-in is one tap away on the sign-up switcher)', () => {
    open()
    const bar = screen.getByRole('banner')
    expect(href(bar, 'Join')).toBe('/register')
    expect(within(bar).queryByRole('link', { name: 'Log in' })).not.toBeInTheDocument()
    expect(within(bar).queryByRole('link', { name: 'For helpers' })).not.toBeInTheDocument()
  })

  it('says what Towinly is in the one big heading on the first screen', () => {
    open()
    const h1 = screen.getByRole('heading', { level: 1 })
    expect(h1).toHaveTextContent(/grandparents and young helpers, connected by trust/i)
    // The brand line stays on the first screen, just smaller
    expect(screen.getByText(/it takes/i).closest('p')).toHaveTextContent(/it takes two to\s+win/i)
  })

  it('lets each kind of person start sign-up from the first screen', () => {
    open()
    const hero = screen.getByRole('heading', { level: 1 }).closest('section')
    expect(href(hero, 'Elder')).toBe('/register?role=ELDER')
    expect(href(hero, 'Helper')).toBe('/register?role=HELPER')
    expect(href(hero, 'Family')).toBe('/register?role=FAMILY')
    expect(href(hero, 'Try the demo')).toBe('/login')
    expect(within(hero).queryByRole('img', { name: /handshake/i })).not.toBeInTheDocument()
  })

  it('shows the whole story on one page, ending in the footer', () => {
    open()
    expect(screen.getByRole('heading', { level: 2, name: 'Three kinds of people' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { level: 2, name: 'Both sides win' })).toBeInTheDocument()
    expect(screen.getByRole('contentinfo')).toBeInTheDocument()
  })

  it('opens with the brand intro and keeps the walking tortoise on the side', () => {
    open()
    const hero = screen.getByRole('heading', { level: 1 }).closest('section')
    expect(within(hero).getByText('Towinly')).toBeInTheDocument()
    // One stop on the journey line for the hero and each story section.
    expect(screen.getAllByRole('button', { name: /go to page/i })).toHaveLength(SECTIONS.length + 1)
  })

  it('describes the profile checks the site really does', () => {
    open()
    expect(screen.queryByText(/ID, phone, and photo, all checked/)).not.toBeInTheDocument()
    expect(screen.getByText('A photo, a checked phone number, and an ID our team reviews.')).toBeInTheDocument()
  })
})
