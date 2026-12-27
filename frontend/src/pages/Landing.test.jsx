// The landing page is one ordinary scrolling page, like every large site we
// studied: the way in is on the first screen, each side has its own door, and
// the footer carries the site's pages.
import { readFileSync } from 'node:fs'
import { describe, it, expect, vi, beforeAll, afterEach } from 'vitest'
import { act, fireEvent, render, screen, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import Landing from './Landing'
import { SECTIONS } from '../data/landingContent'

const css = readFileSync('src/index.css', 'utf8')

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
    expect(screen.getAllByRole('link', { name: 'Try the demo' })).toHaveLength(1)
    expect(within(bar).queryByRole('link', { name: 'For helpers' })).not.toBeInTheDocument()
  })

  it('says what Towinly is in the one big heading on the first screen', () => {
    open()
    const h1 = screen.getByRole('heading', { level: 1 })
    expect(h1).toHaveTextContent(/grandparents and young helpers \(connected by trust\)/i)
    // The brand line stays on the first screen, just smaller
    expect(screen.getByText(/it takes/i).closest('p')).toHaveTextContent(/it takes two to\s+win/i)
  })

  it('stands the logo above the headline, on the same centre line', () => {
    open()
    const h1 = screen.getByRole('heading', { level: 1 })
    const name = within(h1.closest('section')).getByText('Towinly')
    expect(name.compareDocumentPosition(h1) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    const [left, heart, right] = [...h1.children].filter((el) => !el.classList.contains('sr-only'))
    expect([left.textContent, heart.tagName, right.textContent]).toEqual(['Grandparents', 'svg', 'Young Helpers'])
  })

  it('sizes the headline at once, so it also fits for people who ask for less motion', () => {
    open()
    expect(screen.getByRole('heading', { level: 1 }).style.transition).toBe('none')
    expect(css).toMatch(/^\.landing-hero-title \* \{ transition: none; \}$/m)
  })

  describe('headline size', () => {
    let fontArrives
    let lineIsWide
    const openIn = (room) => {
      lineIsWide = 17
      vi.stubGlobal('ResizeObserver', class { observe() {} disconnect() {} })
      vi.spyOn(Element.prototype, 'clientWidth', 'get').mockReturnValue(room)
      vi.spyOn(Element.prototype, 'scrollWidth', 'get').mockImplementation(function () {
        const stacked = this.classList.contains('landing-hero-title--stack')
        return parseFloat(this.style.fontSize) * (stacked ? 6 : lineIsWide)
      })
      document.fonts = { ready: new Promise((resolve) => { fontArrives = resolve }) }
      open()
      return screen.getByRole('heading', { level: 1 })
    }
    const isStacked = (h1) => h1.classList.contains('landing-hero-title--stack')

    afterEach(() => {
      vi.restoreAllMocks()
      vi.unstubAllGlobals()
      delete document.fonts
    })

    it('stands on one line at full size when there is room', () => {
      const h1 = openIn(1040)
      expect(h1.style.fontSize).toBe('60px')
      expect(isStacked(h1)).toBe(false)
    })

    it('shrinks to stay on one line', () => {
      const h1 = openIn(680)
      expect(h1.style.fontSize).toBe('40px')
      expect(isStacked(h1)).toBe(false)
    })

    it('stacks once one line would be too small to read', () => {
      const h1 = openIn(350)
      expect(h1.style.fontSize).toBe('44px')
      expect(isStacked(h1)).toBe(true)
    })

    it('keeps its size when the font arrives late, so the logo above it never hops', async () => {
      const h1 = openIn(680)
      lineIsWide = 16
      await act(async () => fontArrives())
      expect(h1.style.fontSize).toBe('40px')
    })

    it('shrinks again if the late font would run off the side', async () => {
      const h1 = openIn(680)
      lineIsWide = 20
      await act(async () => fontArrives())
      expect(h1.style.fontSize).toBe('34px')
    })
  })

  it('opens the Trust Ladder part with the slow and smooth line', () => {
    open()
    const title = screen.getByRole('heading', { level: 2, name: /Trust Ladder/ })
    expect(title.previousElementSibling).toHaveTextContent('Slow is smooth and smooth is fast.')
  })

  it('stands the tortoise at the end of the ladder upright', () => {
    open()
    expect(document.querySelector('.landing-climb [style*="rotate"]')).toBeNull()
  })

  it.each([[true, 'before'], [false, 'after']])('puts the demo where the eye finds it (phone: %s)', (matches, place) => {
    const real = window.matchMedia
    window.matchMedia = (query) => ({ matches: matches && query.includes('740px'), addEventListener() {}, removeEventListener() {} })
    open()
    window.matchMedia = real
    const hero = screen.getByRole('heading', { level: 1 }).closest('section')
    const names = within(hero).getAllByRole('link').map((a) => a.textContent)
    expect(names.filter((n) => n === 'Try the demo')).toHaveLength(1)
    expect(names.indexOf('Try the demo') < names.indexOf('trust score')).toBe(place === 'before')
    expect(names.indexOf('Try the demo') < names.indexOf('Elder')).toBe(place === 'before')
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

  it('shows how the three parts of the score add up', () => {
    open()
    const trust = screen.getByRole('heading', { level: 2, name: 'Trust Score' }).closest('section')
    expect(within(trust).getAllByRole('heading', { level: 3 }).map((h) => h.textContent)).toEqual(['Profile', 'Trust Ladder', 'Review'])
    expect(within(trust).getByText(/points per connection/)).toHaveTextContent('3 + 7 + 5 = 15 points per connection')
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
