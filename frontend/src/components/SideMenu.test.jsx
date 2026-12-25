import { afterEach, describe, expect, it, vi } from 'vitest'
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import SideMenu from './SideMenu'

afterEach(() => { cleanup(); vi.clearAllMocks() })

const show = (props, path = '/trust') => render(
  <MemoryRouter><SideMenu tabs={null} role="ELDER" isElder showFamilyHome={false} pathname={path} {...props} /></MemoryRouter>,
)
const hrefs = () => screen.queryAllByRole('link').map(a => a.getAttribute('href'))

describe('SideMenu', () => {
  const open = (name) => userEvent.click(screen.getByRole('button', { name }))

  it('keeps an elder\'s other pages closed under two arrows', () => {
    show()
    expect(hrefs()).toEqual(['/dashboard?tab=connections', '/dashboard?tab=needs', '/dashboard?tab=friends', '/dashboard?tab=post'])
    expect(screen.getAllByRole('button').map(b => [b.textContent, b.getAttribute('aria-expanded')])).toEqual([['Family', 'false'], ['More', 'false']])
  })

  it('opens and closes the family group with its arrow', async () => {
    show()
    await open('Family')
    expect(hrefs().slice(4)).toEqual(['/family', '/what-i-pass-on', '/reunion'])
    await open('Family')
    expect(hrefs()).toHaveLength(4)
  })

  it('holds Peekaboo, Guide, feedback and Emergency Contacts under More', async () => {
    show()
    await open('More')
    expect(hrefs().slice(4)).toEqual(['/game', '/how-it-works', '/feedback', '/emergency-contacts'])
  })

  it('gives a helper Reunion as a plain link, and no elder pages', async () => {
    show({ role: 'HELPER', isElder: false })
    expect(screen.queryByRole('button', { name: 'Family' })).not.toBeInTheDocument()
    await open('More')
    expect(hrefs()).toEqual([
      '/dashboard?tab=connections', '/dashboard?tab=browse', '/dashboard?tab=requests',
      '/reunion', '/game', '/how-it-works', '/feedback',
    ])
  })

  it('gives a family member the family sections', () => {
    show({ role: 'FAMILY', isElder: false })
    expect(hrefs().slice(0, 3)).toEqual(['/dashboard?tab=parents', '/dashboard?tab=add', '/dashboard?tab=news'])
  })

  it('shows the tabs of the home page in place of the links', () => {
    show({ tabs: <button role="tab">My Helpers</button> })
    expect(screen.getByRole('tab', { name: 'My Helpers' })).toBeInTheDocument()
    expect(hrefs()).not.toContain('/dashboard?tab=connections')
  })

  it('opens the group of the page you are on and marks that page', () => {
    show({}, '/reunion/abc')
    expect(screen.getByRole('link', { name: 'Reunion' })).toHaveAttribute('aria-current', 'page')
    expect(screen.getByRole('link', { name: 'My Family' })).not.toHaveAttribute('aria-current')
  })

  it('marks My Parents while a family member is on a parent\'s page', () => {
    show({ role: 'FAMILY', isElder: false }, '/family-home/parent/abc')
    expect(screen.getByRole('link', { name: 'My Parents' })).toHaveAttribute('aria-current', 'page')
  })

  it('makes room for itself only while it is on the page', () => {
    const { unmount } = show()
    expect(document.documentElement).toHaveAttribute('data-side')
    unmount()
    expect(document.documentElement).not.toHaveAttribute('data-side')
  })
})
