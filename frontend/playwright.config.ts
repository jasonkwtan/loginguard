import { randomUUID } from 'node:crypto'
import { defineConfig, devices } from '@playwright/test'

const email =
  (process.env.LOGINGUARD_E2E_EMAIL ??= `browser-${randomUUID()}@example.test`)
const password = (process.env.LOGINGUARD_E2E_PASSWORD ??= randomUUID())

export default defineConfig({
  testDir: './e2e',
  reporter: [['list'], ['html', { open: 'never' }]],
  forbidOnly: Boolean(process.env.CI),
  use: {
    baseURL: 'http://127.0.0.1:15174',
    trace: 'retain-on-failure',
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
  webServer: [
    {
      command: '../backend/mvnw -f ../backend/pom.xml spring-boot:run',
      env: {
        SERVER_ADDRESS: '127.0.0.1',
        SPRING_PROFILES_ACTIVE: process.env.LOGINGUARD_LAB_ADMIN_ID
          ? 'local-demo,lab-admin'
          : 'local-demo',
        LOGINGUARD_DEMO_EMAIL: email,
        LOGINGUARD_DEMO_PASSWORD: password,
      },
      url: 'http://127.0.0.1:8080/api/health',
      timeout: 120_000,
    },
    {
      command: 'npm run preview -- --host 127.0.0.1 --port 15174 --strictPort',
      url: 'http://127.0.0.1:15174',
    },
  ],
})
