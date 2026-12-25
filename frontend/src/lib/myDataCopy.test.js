import { describe, expect, it } from 'vitest'
import { myDataAsText } from './myDataCopy'

describe('myDataAsText', () => {
  it('writes plain headings, fields and empty sections', () => {
    const text = myDataAsText({ account: { fullName: 'Margaret', phone: null }, reviewsGiven: [], sealedBoxItems: [{ title: 'Bank' }] })
    expect(text).toContain('Your account\r\n- Full name: Margaret\r\n  Phone: (nothing)')
    expect(text).toContain('Reviews you wrote\r\nNothing here.')
    expect(text).toContain('cannot read it')
  })

  it('refuses to make an empty file', () => {
    expect(() => myDataAsText({})).toThrow()
  })
})
