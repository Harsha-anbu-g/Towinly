// PostHog records what people do. This feature is the one place in Towinly where
// what a person does is read their own secrets back to themselves, so the analytics
// configuration is part of the feature's safety and is tested like it.
//
// `maskAllInputs` masks what is typed into a field. It does nothing at all to text
// that has already been rendered to the page — which is exactly what a story, a
// letter and a revealed sealed item are.
import { describe, it, expect } from 'vitest'
import { NO_CAPTURE, PASS_ON_ROUTES, cleanEvent, posthogOptions } from './analytics'

describe('the no-capture marker', () => {
  it('is the class PostHog itself looks for', () => {
    // Not a name of our own choosing: posthog-js blocks this class in session replay
    // and refuses to autocapture any element under it. Renaming it silently disarms both.
    expect(NO_CAPTURE).toBe('ph-no-capture')
  })
})

describe('session replay', () => {
  it('blocks anything carrying the marker', () => {
    expect(posthogOptions.session_recording.blockClass).toBe(NO_CAPTURE)
  })

  it('masks every word on the page, not only the marked ones', () => {
    expect(posthogOptions.session_recording.maskTextSelector).toBe('*')
  })

  it('leaves pictures and phone links out of the recording', () => {
    document.body.innerHTML = '<img src="x"><a href="tel:+15145550100">call</a><a href="/trust">trust</a>'
    expect(document.querySelectorAll(posthogOptions.session_recording.blockSelector)).toHaveLength(2)
  })

  it('records a page address without its reset token', () => {
    expect(posthogOptions.session_recording.maskCapturedNetworkRequestFn({
      name: 'https://www.towinly.com/reset-password?token=secret',
    }).name).toBe('https://www.towinly.com/reset-password')
  })

  it('still masks everything typed into a field', () => {
    expect(posthogOptions.session_recording.maskAllInputs).toBe(true)
  })
})

describe('events', () => {
  it('leave without query strings, codes or phone numbers', () => {
    const sent = JSON.stringify(cleanEvent({
      event: '$pageview',
      properties: {
        token: 'phc_project_key',
        $current_url: 'https://www.towinly.com/auth/callback?code=secret#secret',
        $external_click_url: 'tel:+15145550100',
        $set: { $current_url: 'https://www.towinly.com/verify-email?token=secret' },
      },
      $set_once: { $initial_current_url: 'https://www.towinly.com/reset-password?token=secret' },
    }))
    expect(sent).not.toContain('secret')
    expect(sent).not.toContain('5145550100')
    expect(sent).toContain('phc_project_key')
    expect(sent).toContain('https://www.towinly.com/auth/callback')
  })

  it('carry neither the words nor the attributes of what was clicked', () => {
    expect(posthogOptions.mask_all_text).toBe(true)
    expect(posthogOptions.mask_all_element_attributes).toBe(true)
  })
})

describe('autocapture', () => {
  const ignored = (url) => posthogOptions.autocapture.url_ignorelist.some(rule => rule.test(url))

  it('is switched off on the elder page', () => {
    expect(ignored('https://www.towinly.com/what-i-pass-on')).toBe(true)
    expect(ignored('https://www.towinly.com/what-i-pass-on?tab=sealed')).toBe(true)
  })

  it('is switched off on the saved copy', () => {
    expect(ignored('https://www.towinly.com/what-i-pass-on/sheet')).toBe(true)
  })

  it('is switched off on the page one visitor reads', () => {
    expect(ignored('https://www.towinly.com/passed-on/42')).toBe(true)
  })

  it('is left on everywhere else', () => {
    expect(ignored('https://www.towinly.com/dashboard')).toBe(false)
    expect(ignored('https://www.towinly.com/messages')).toBe(false)
    expect(ignored('https://www.towinly.com/my-family')).toBe(false)
  })

  it('uses the same list the routes are declared in', () => {
    expect(posthogOptions.autocapture.url_ignorelist).toBe(PASS_ON_ROUTES)
  })
})

describe('labels', () => {
  const sources = import.meta.glob('../{components,pages}/**/*.jsx', { query: '?raw', import: 'default', eager: true })
  const personal = /(?<!class)Name\b|\{ name|name:|\bwho\b|\btag\b|\b(item|n|need|story)\.title|institution/

  it('never carry a person or their words, because a recording keeps labels as they are', () => {
    const found = Object.entries(sources)
      .filter(([file, text]) => !file.includes('.test.') && !text.includes('field ${NO_CAPTURE}'))
      .flatMap(([file, text]) => [...text.matchAll(/(?:\b(?:aria-label|placeholder|alt)|<(?:SegmentedTabs|PersonPicker)\b(?:(?!\/>)[\s\S])*?\slabel)=\{([^\n]*)/g)]
        .filter(([, value]) => personal.test(value.replace(/'[^']*'|"[^"]*"/g, '')))
        .map(([, value]) => `${file}: ${value}`))

    expect(Object.keys(sources).length).toBeGreaterThan(50)
    expect(found).toEqual([])
  })
})
