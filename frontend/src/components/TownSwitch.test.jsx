import { useState } from 'react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, fireEvent, waitFor } from '@testing-library/react'
import TownSwitch from './TownSwitch'

vi.mock('../api/axios', () => ({ default: { put: vi.fn() } }))

import api from '../api/axios'

function Page() {
  const [hidden, setHidden] = useState(false)
  return <TownSwitch hidden={hidden} onSaved={setHidden} />
}

describe('Show my town switch', () => {
  beforeEach(() => vi.clearAllMocks())

  it('hides the town, then shows it again', async () => {
    api.put.mockResolvedValue({ data: {} })
    render(<Page />)
    const button = screen.getByRole('switch')
    expect(button).toHaveAttribute('aria-checked', 'true')

    fireEvent.click(button)
    await waitFor(() => expect(button).toHaveAttribute('aria-checked', 'false'))
    expect(api.put).toHaveBeenLastCalledWith('/profile/town-visibility', { hidden: true })

    fireEvent.click(button)
    await waitFor(() => expect(button).toHaveAttribute('aria-checked', 'true'))
    expect(api.put).toHaveBeenLastCalledWith('/profile/town-visibility', { hidden: false })
  })

  it('stays as it was and says so when saving fails', async () => {
    api.put.mockRejectedValue(new Error('offline'))
    render(<Page />)
    fireEvent.click(screen.getByRole('switch'))
    expect(await screen.findByRole('alert')).toHaveTextContent("Couldn't save that change")
    expect(screen.getByRole('switch')).toHaveAttribute('aria-checked', 'true')
  })
})
