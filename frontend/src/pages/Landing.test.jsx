// The landing page is one ordinary scrolling page, like every large site we
// studied: the way in is on the first screen, each side has its own door, and
// the footer carries the site's pages.
import { describe, it, expect, vi, beforeAll } from 'vitest'
import { fireEvent, render, screen, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import Landing from './Landing'
import { SECTIONS } from '../data/landingContent'

beforeAll(() => {
  window.matchMedia ??= () => ({ matches: false, addEventListener() {}, removeEventListener() {} })
})

const open = () => render(<MemoryRouter><Landing /></MemoryRouter>)
const href = (scope, name) => within(scope).getByRole('link', { name }).getAttribute('href')

describe('Landing', () => {
  it('gives a returning person Log in beside Join in the top bar', () => {
    open()
    const bar = screen.getByRole('banner')
    expect(href(bar, 'Join')).toBe('/register')
    expect(href(bar, 'Log in')).toBe('/login')
    expect(href(bar, 'Try the demo')).toBe('/login')
    expect(within(bar).queryByRole('link', { name: 'For helpers' })).not.toBeInTheDocument()
  })

  it('says what Towinly is in the one big heading on the first screen', () => {
    open()
    const h1 = screen.getByRole('heading', { level: 1 })
    expect(h1).toHaveTextContent(/grandparents and young helpers, connected by trust/i)
    // The brand line stays on the first screen, just smaller
    expect(screen.getByText(/it takes/i).closest('p')).toHaveTextContent(/it takes two to\s+win/i)
  })

  it('sizes the headline at once, so it also fits for people who ask for less motion', () => {
    open()
    expect(screen.getByRole('heading', { level: 1 }).style.transition).toBe('none')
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

  it.each([['trust score', 'Trust Score'], ['trust ladder', /Trust Ladder/]])('takes a tap on "%s" in the intro to its section', (word, title) => {
    open()
    const section = screen.getByRole('heading', { level: 2, name: title }).closest('section')
    section.scrollIntoView = vi.fn()
    fireEvent.click(screen.getByRole('link', { name: word }))
    expect(section.scrollIntoView).toHaveBeenCalledTimes(1)
    expect(section).toHaveFocus()
  })

  it('puts the flat trust shell beside the Trust Score title', () => {
    open()
    expect(screen.getByRole('heading', { level: 2, name: 'Trust Score' }).querySelector('svg')).toHaveAttribute('aria-hidden', 'true')
  })

  it('keeps the language picker in the top bar', () => {
    open()
    expect(within(screen.getByRole('banner')).getByRole('radiogroup', { name: 'Language' })).toBeInTheDocument()
  })

  it('tells how the trust score leads to bigger help', () => {
    open()
    const trust = screen.getByRole('heading', { level: 2, name: 'Trust Score' }).closest('section')
    expect(within(trust).getByText(/bigger the help/)).toBeInTheDocument()
  })

  it('shows the whole story on one page, ending in the footer', () => {
    open()
    expect(screen.getAllByRole('heading', { level: 2 }).map(h => h.textContent)).toEqual([
      'Trust Score', 'Rooting (Trust Ladder): how trust grows', 'Family can watch over',
    ])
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
