// Pages load on demand. If a page's file fails to arrive (an open tab asking
// for a file an update replaced, or no connection), the reader gets a way out,
// never a blank white screen.
import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import PageLoadBoundary from './PageLoadBoundary'

function BrokenPage() {
  throw new Error('Failed to fetch dynamically imported module')
}

describe('PageLoadBoundary', () => {
  it('shows a plain message and a Reload button when a page fails to load', () => {
    vi.spyOn(console, 'error').mockImplementation(() => {})
    render(<PageLoadBoundary><BrokenPage /></PageLoadBoundary>)
    expect(screen.getByText("This page didn't load.")).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Reload' })).toBeInTheDocument()
  })

  it('shows the page itself when nothing goes wrong', () => {
    render(<PageLoadBoundary><p>Dashboard</p></PageLoadBoundary>)
    expect(screen.getByText('Dashboard')).toBeInTheDocument()
  })
})
