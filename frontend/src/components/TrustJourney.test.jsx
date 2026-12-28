import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import userEvent from '@testing-library/user-event'
import TrustJourney from './TrustJourney'
import DiscoverCard from './DiscoverCard'

describe('TrustJourney', () => {
  it('shows a fully trusted friendship as one line, without the ladder', async () => {
    render(<TrustJourney currentTrustLevel="TRUSTED" otherUserName="Claire" isElder />)
    expect(screen.getByText('Fully Trusted')).toBeInTheDocument()
    expect(screen.getByText('Stage 7 of 7')).toBeInTheDocument()
    expect(screen.queryByRole('img')).not.toBeInTheDocument()
    expect(screen.queryByText('Messaging')).not.toBeInTheDocument()
  })

  it('names each step the same way everywhere, and never says Met before a meeting', async () => {
    render(<TrustJourney currentTrustLevel="VIDEO_CALL" otherUserName="Claire" isElder onConfirm={() => {}} />)
    expect(screen.getByText('Social Media')).toBeInTheDocument()
    expect(screen.getByText('Ready to Meet')).toBeInTheDocument()
    expect(screen.queryByText('Socials')).not.toBeInTheDocument()
    expect(screen.queryByText('Met')).not.toBeInTheDocument()
  })

  it('keeps the end labels inside the card and says the stage once, without a percent', async () => {
    render(<TrustJourney currentTrustLevel="FIRST_MEET" otherUserName="Ethan" isElder onConfirm={() => {}} />)
    expect(screen.getByText('Connected')).toHaveStyle({ left: '0px', transform: 'none' })
    expect(screen.getByText('Trusted')).toHaveStyle({ right: '0px', transform: 'none' })
    expect(screen.getByText('Stage 6 of 7')).toBeInTheDocument()
    expect(screen.queryByText(/%/)).not.toBeInTheDocument()
  })

  it('gives the Advance button a full 44px tap target', async () => {
    render(<TrustJourney currentTrustLevel="PHONE_CALL" otherUserName="Priya" isElder onConfirm={() => {}} />)
    expect(screen.getByRole('button', { name: /advance/i })).toHaveStyle({ height: '44px' })
  })
})

describe('DiscoverCard', () => {
  it('offers Accept to someone who already invited you', async () => {
    const onAdd = vi.fn()
    render(<DiscoverCard person={{ userId: 'h1', name: 'Nina' }} status="invited" onAdd={onAdd} />, { wrapper: MemoryRouter })
    await userEvent.click(screen.getByRole('button', { name: 'Accept Nina' }))
    expect(onAdd).toHaveBeenCalled()
    expect(screen.queryByRole('button', { name: 'Add Friend' })).not.toBeInTheDocument()
  })
})
