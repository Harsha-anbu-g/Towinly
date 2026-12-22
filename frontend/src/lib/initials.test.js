import { expect, it } from 'vitest'
import { toInitials } from './initials'

it.each([
  ['Rose Tremblay', 'RT'],
  ['Rose', 'R'],
  ['(Nurse) Asha', 'A'],
  ['கிருஷ்ணன் ராஜா', 'கிரா'],
  ['', '?'],
  [undefined, '?'],
])('%s becomes %s', (name, letters) => expect(toInitials(name)).toBe(letters))
