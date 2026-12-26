import { expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import LanguagePicker from './LanguagePicker'

vi.mock('../i18n', async (real) => ({ ...(await real()), setLanguage: vi.fn(async () => false) }))

it('says so when a language cannot be loaded, and stays in the one it has', async () => {
  render(<LanguagePicker />)
  await userEvent.click(screen.getByRole('radio', { name: 'Français' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('Could not load that language')
  expect(screen.getByRole('radio', { name: 'English' })).toBeChecked()
})
