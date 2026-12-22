import { readFileSync } from 'node:fs'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { act, render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import PeekabooGame from './PeekabooGame'

vi.mock('../components/NavBar', () => ({ default: () => null }))

const css = readFileSync('src/index.css', 'utf8')
const day = css.slice(css.indexOf('\n:root {'), css.indexOf('\n[data-theme="dark"] {'))
const night = css.slice(css.indexOf('\n[data-theme="dark"] {'))
const colour = (theme, value) => {
  const name = value.match(/var\((--[\w-]+)\)/)?.[1]
  return name ? theme.match(new RegExp(`${name}:\\s*(#[0-9a-f]{6})`))[1] : value
}
const light = (hex) => [1, 3, 5]
  .map((i) => parseInt(hex.slice(i, i + 2), 16) / 255)
  .map((c) => (c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4))
  .reduce((sum, c, i) => sum + c * [0.2126, 0.7152, 0.0722][i], 0)
const contrast = (a, b) => {
  const [low, high] = [light(a), light(b)].sort((x, y) => x - y)
  return (high + 0.05) / (low + 0.05)
}

beforeEach(() => vi.useFakeTimers())
afterEach(() => vi.useRealTimers())

const runOutOfTime = () => {
  for (let second = 0; second < 60; second++) act(() => vi.advanceTimersByTime(1000))
}

describe('Peekaboo result', () => {
  it.each([['day', day], ['night', night]])('keeps the way on readable in %s mode', (_, theme) => {
    render(<MemoryRouter><PeekabooGame /></MemoryRouter>)
    runOutOfTime()

    const { style } = screen.getByRole('button', { name: 'Continue to Dashboard' })

    expect(contrast(colour(theme, style.color), colour(theme, style.background))).toBeGreaterThanOrEqual(4.5)
  })
})
