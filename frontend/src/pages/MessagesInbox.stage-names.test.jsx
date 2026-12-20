// The fifth rung has one name everywhere: "Social Media", as on the trust
// ladder itself (TrustJourney) and the landing page.
import { describe, it, expect } from 'vitest'
import { readFileSync } from 'node:fs'

const read = (p) => readFileSync(new URL(p, import.meta.url), 'utf8')

describe('Stage 5 name', () => {
  it('reads "Social Media" in the inbox and the guide', () => {
    expect(read('./MessagesInbox.jsx')).toMatch(/VERIFIED\(\) \{ return tr\('Social Media'\)/)
    expect(read('../data/guideContent.jsx')).toContain("tr('*5. Social Media*:")
    expect(read('../data/guideContent.jsx')).not.toContain('Social Media Exchange')
  })
})
