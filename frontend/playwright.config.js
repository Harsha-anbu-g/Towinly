import { randomBytes } from 'node:crypto'
import { defineConfig } from '@playwright/test'

const SITE = 'http://localhost:15174'
const SERVER = 'http://localhost:18080'
const BUILT_SITE = 'node_modules/.journeys-site'
const UNREACHABLE = 'http://localhost:9'

const database = process.env.JOURNEYS_DATABASE_URL
if (!/^jdbc:postgresql:\/\/(localhost|127\.0\.0\.1)(:\d+)?\/\w+(\?user=\w+&password=\w+)?$/.test(database ?? '')) {
  throw new Error('Set JOURNEYS_DATABASE_URL to a throwaway database on this computer. The demo accounts in it are reset on every run.')
}

const serverSettings = {
  PORT: '18080',
  SPRING_DATASOURCE_URL: database,
  JWT_SECRET: randomBytes(32).toString('hex'),
  CORS_ALLOWED_ORIGINS: SITE,
  APP_VERIFY_BASE_URL: SITE,
  APP_DEMO_RESET_DELAY_MS: '86400000',
  LOGGING_FILE_NAME: 'target/journeys.log',
  NOMINATIM_BASE_URL: UNREACHABLE,
  ZIPPOPOTAM_BASE_URL: UNREACHABLE,
}
const settings = Object.entries(serverSettings).map(([name, value]) => `'${name}=${value}'`).join(' ')

export default defineConfig({
  testDir: './e2e',
  testMatch: '*.journey.js',
  workers: 1,
  forbidOnly: Boolean(process.env.CI),
  use: {
    baseURL: SITE,
    viewport: { width: 1280, height: 900 },
    trace: 'retain-on-failure',
    launchOptions: { args: ['--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE localhost'] },
  },
  webServer: [
    {
      name: 'server',
      cwd: '../backend',
      command: `exec env -i "PATH=$PATH" "JAVA_HOME=$JAVA_HOME" ${settings} java -jar target/backend-0.0.1-SNAPSHOT.jar`,
      wait: { stdout: /Demo data seeding complete/ },
      timeout: 120_000,
    },
    {
      name: 'website',
      command: `npx vite build --outDir ${BUILT_SITE} --emptyOutDir && exec npx vite preview --outDir ${BUILT_SITE} --port 15174 --strictPort`,
      env: { VITE_API_BASE_URL: `${SERVER}/api` },
      url: SITE,
      timeout: 120_000,
    },
  ],
})
