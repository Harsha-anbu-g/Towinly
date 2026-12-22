import { describe, expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import ConfirmDialog from './ConfirmDialog'

const show = (props) => {
  const onConfirm = vi.fn()
  const onCancel = vi.fn()
  render(
    <>
      <button>behind</button>
      <ConfirmDialog open title="Remove Raj?" confirmLabel="Remove" cancelLabel="Keep"
        onConfirm={onConfirm} onCancel={onCancel} {...props} />
    </>
  )
  return { onConfirm, onCancel }
}

describe('ConfirmDialog', () => {
  it('starts a destructive question on the safe answer, and Enter takes it', async () => {
    const { onConfirm, onCancel } = show({ danger: true })
    expect(screen.getByRole('button', { name: 'Keep' })).toHaveFocus()
    await userEvent.keyboard('{Enter}')
    expect(onCancel).toHaveBeenCalledTimes(1)
    expect(onConfirm).not.toHaveBeenCalled()
  })

  it('confirms once when Enter is pressed on the confirm button', async () => {
    const { onConfirm } = show({ danger: true })
    await userEvent.tab()
    expect(screen.getByRole('button', { name: 'Remove' })).toHaveFocus()
    await userEvent.keyboard('{Enter}')
    expect(onConfirm).toHaveBeenCalledTimes(1)
  })

  it('keeps Tab inside the dialog in both directions', async () => {
    show({ danger: true })
    await userEvent.tab()
    await userEvent.tab()
    expect(screen.getByRole('button', { name: 'Keep' })).toHaveFocus()
    await userEvent.tab({ shift: true })
    expect(screen.getByRole('button', { name: 'Remove' })).toHaveFocus()
  })
})
