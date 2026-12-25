const SERVER = 'http://localhost:18080/api'

const PEOPLE = {
  margaret: { identifier: 'elder@gmail.com', password: '12345678' },
  harsha: { identifier: 'helper@gmail.com', password: '123456789' },
  david: { identifier: 'demo.david@towin.app', password: 'DemoDavid!2026' },
  tom: { identifier: 'demo.tom@towin.app', password: 'DemoTom!2026' },
  sarah: { identifier: 'demo.sarah@towin.app', password: 'DemoSarah!2026' },
}

const tokens = new Map()

async function logIn(request, name) {
  const reply = await request.post(`${SERVER}/auth/login`, { data: PEOPLE[name] })
  if (!reply.ok()) throw new Error(`${name} could not log in: ${reply.status()} ${await reply.text()}`)
  return (await reply.json()).token
}

export async function openAs(browser, name, path) {
  const context = await browser.newContext()
  if (!tokens.has(name)) tokens.set(name, await logIn(context.request, name))
  await context.addInitScript(token => localStorage.setItem('token', token), tokens.get(name))
  const page = await context.newPage()
  await page.goto(path)
  return page
}
