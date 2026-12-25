import { readFile } from 'node:fs/promises'
import { expect, test } from '@playwright/test'
import { openAs } from './people.js'

const SERVER_LOG = new URL('../../backend/target/journeys.log', import.meta.url)

const SHOWN_ONCE_PER_REQUEST = /^(Posted by|Looking for Help$|Helper Found$)/

async function requestCard(page, title, inside) {
  const card = page.locator('div').filter({ hasText: title }).filter(inside).last()
  await expect(card.getByText(SHOWN_ONCE_PER_REQUEST)).toHaveCount(1)
  return card
}

async function confirmationLinkFor(email) {
  const log = await readFile(SERVER_LOG, 'utf8')
  return log.split(`to ${email}:`)[1]?.match(/https?:\/\/\S+\/verify-email\S+/)?.[0]
}

test('a new elder signs up, confirms the email and logs in', async ({ page }) => {
  const username = `rosa_${Date.now().toString(36)}`
  const email = `${username}@example.com`
  const password = 'a-long-quiet-walk'

  await page.goto('/register')
  await page.getByRole('button', { name: 'Elder', exact: true }).click()
  await page.getByLabel('Username').fill(username)
  await page.getByLabel('Email').fill(email)
  await page.getByLabel('Password', { exact: true }).fill(password)
  await page.getByRole('checkbox').check()
  await page.getByRole('button', { name: 'Create Account', exact: true }).click()
  await expect(page.getByRole('heading', { name: 'Confirm your email' })).toBeVisible()

  await expect.poll(() => confirmationLinkFor(email)).toBeTruthy()
  await page.goto(await confirmationLinkFor(email))
  await expect(page.getByRole('heading', { name: 'Email verified' })).toBeVisible()

  await page.getByRole('link', { name: /Go to log in/ }).click()
  await page.getByLabel('Username, Gmail, or phone').fill(username)
  await page.getByLabel('Password', { exact: true }).fill(password)
  await page.getByRole('button', { name: 'Log in', exact: true }).click()
  await expect(page).toHaveURL(/\/streaks$/)
  await expect(page.getByRole('button', { name: 'Send SOS alert to your emergency contacts' })).toBeVisible()
})

test('an elder asks for help, a helper offers and the elder accepts', async ({ browser }) => {
  const title = `Carry the shopping ${Date.now()}`
  const margaret = await openAs(browser, 'margaret', '/dashboard')
  await margaret.getByRole('button', { name: 'Ask Help' }).click()
  await margaret.getByLabel('What do you need help with?').fill(title)
  await margaret.getByLabel('Add a few details').fill('Two bags, from the shop to my door.')
  await margaret.getByRole('radio', { name: 'Shopping' }).click()
  await margaret.getByRole('button', { name: 'Post Help' }).click()
  await requestCard(margaret, title, { hasText: 'No applicants yet' })

  const harsha = await openAs(browser, 'harsha', '/dashboard')
  await harsha.getByRole('tab', { name: /^Offer Help/ }).click()
  const offer = harsha.getByRole('button', { name: 'Offer to Help' })
  await (await requestCard(harsha, title, { has: offer })).getByRole('button', { name: 'Offer to Help' }).click()
  await harsha.getByRole('tab', { name: /^Applied/ }).click()
  await expect(harsha.getByText(title)).toBeVisible()

  await margaret.goto('/dashboard')
  await margaret.getByRole('tab', { name: /^Posted Help/ }).click()
  const accept = margaret.getByRole('button', { name: 'Accept' })
  await (await requestCard(margaret, title, { has: accept })).getByRole('button', { name: 'Accept' }).click()
  await expect(margaret.getByText('Helper accepted').first()).toBeVisible()
  await margaret.getByRole('tab', { name: /^In Progress/ }).click()
  await requestCard(margaret, title, { hasText: 'Harsha is helping you' })

  await harsha.goto('/dashboard')
  await harsha.getByRole('tab', { name: /^Offer Help/ }).click()
  await harsha.getByRole('tab', { name: /^Applied/ }).click()
  await requestCard(harsha, title, { hasText: "You're helping" })
})

test('a trust step moves only after both people confirm it', async ({ browser }) => {
  const videoReady = 'Trust ladder: stage 4 of 7, Video Ready'
  const socialMedia = 'Trust ladder: stage 5 of 7, Social Media'
  const buildingTrust = async (name) => {
    const page = await openAs(browser, name, '/dashboard')
    await page.getByRole('tab', { name: /^Building Trust/ }).click()
    return page
  }

  const waiting = await buildingTrust('harsha')
  await expect(waiting.getByRole('img', { name: videoReady })).toBeVisible()
  await expect(waiting.getByRole('button', { name: /^Accept/ })).toHaveCount(0)

  const david = await buildingTrust('david')
  await david.getByRole('button', { name: /^Advance/ }).click()
  await expect(david.getByText(/You asked to move to Social Media, waiting for Harsha/)).toBeVisible()
  await expect(david.getByRole('img', { name: videoReady })).toBeVisible()

  const harsha = await buildingTrust('harsha')
  await expect(harsha.getByRole('img', { name: videoReady })).toBeVisible()
  await harsha.getByRole('button', { name: /^Accept/ }).click()
  await expect(harsha.getByRole('img', { name: socialMedia, exact: true })).toBeVisible()
  await expect((await buildingTrust('david')).getByRole('img', { name: socialMedia, exact: true })).toBeVisible()
})

test('two friends send each other a message', async ({ browser }) => {
  const question = `Tea at four? ${Date.now()}`
  const answer = `I will bring the biscuits. ${Date.now()}`
  const inChat = (page, text) => page.locator('.chat-thread').getByText(text)
  const send = async (page, text) => {
    await page.getByRole('textbox', { name: 'Message', exact: true }).fill(text)
    await page.getByRole('button', { name: 'Send message' }).click()
    await expect(page.getByRole('textbox', { name: 'Message', exact: true })).toHaveValue('')
    await expect(inChat(page, text)).toBeVisible()
  }

  const margaret = await openAs(browser, 'margaret', '/messages')
  await margaret.getByRole('button', { name: /Tom Walker/ }).click()
  await send(margaret, question)

  const tom = await openAs(browser, 'tom', new URL(margaret.url()).pathname)
  await expect(inChat(tom, question)).toBeVisible()
  await send(tom, answer)
  await expect(inChat(margaret, answer)).toBeVisible({ timeout: 15_000 })
})

test('an elder presses SOS and the family is told', async ({ browser }) => {
  const alert = /Pressed the SOS button and may need help right away/i
  const familyNews = () => openAs(browser, 'sarah', '/family-home?tab=news')
  const before = await familyNews()
  await expect(before.getByRole('tab', { name: /^News/, selected: true })).toBeVisible()
  await before.waitForLoadState('networkidle')
  const alertsBefore = await before.getByText(alert).count()

  const margaret = await openAs(browser, 'margaret', '/dashboard')
  await margaret.getByRole('button', { name: 'Send SOS alert to your emergency contacts' }).click()
  await expect(margaret.getByRole('button', { name: /^Cancel SOS/ })).toBeVisible()
  await expect(margaret.getByText('Your family will see your alert in Towinly. No text message was sent.').first()).toBeVisible({ timeout: 15_000 })
  expect(await margaret.getByText('Help sent').count()).toBe(0)

  const after = await familyNews()
  await expect(after.getByText(alert)).toHaveCount(alertsBefore + 1)
})
