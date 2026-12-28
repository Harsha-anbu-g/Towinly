// A suggested person carries the proof large sites put on every card: their
// stars and how many reviews, the checks they passed, and when they joined.
import { describe, it, expect } from 'vitest'
import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import DiscoverCard from './DiscoverCard'

const base = { userId: 'u1', name: 'Nina', mutualFriends: [], mutualCount: 0 }

describe('DiscoverCard proof', () => {
  it('shows stars with the review count, the checks passed and the join year', () => {
    render(<DiscoverCard person={{ ...base, averageRating: 4.7, reviewCount: 3, idVerified: true, phoneVerified: true, memberSinceYear: 2025 }} />, { wrapper: MemoryRouter })
    expect(screen.getByText('4.7 (3 reviews)')).toBeInTheDocument()
    expect(screen.getByText('ID verified')).toBeInTheDocument()
    expect(screen.getByText('Phone verified')).toBeInTheDocument()
    expect(screen.getByText('Member since 2025')).toBeInTheDocument()
  })

  it('says one review, not one reviews', () => {
    render(<DiscoverCard person={{ ...base, averageRating: 5, reviewCount: 1 }} />, { wrapper: MemoryRouter })
    expect(screen.getByText('5 (1 review)')).toBeInTheDocument()
  })

  it('is honest about a newcomer', () => {
    render(<DiscoverCard person={{ ...base, reviewCount: 0, idVerified: false, phoneVerified: false }} />, { wrapper: MemoryRouter })
    expect(screen.getByText('No reviews yet.')).toBeInTheDocument()
    expect(screen.queryByText('ID verified')).not.toBeInTheDocument()
    expect(screen.queryByText('Phone verified')).not.toBeInTheDocument()
  })
})
