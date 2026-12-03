import { defineConfig, devices } from '@playwright/test'
import { seed } from './tests/seed.js'

// Runs against the app smoke.RoleSmokeIT started from the jar; start it with ./mvnw verify -Psmoke (README).
export default defineConfig({
  testDir: './tests',
  forbidOnly: true,
  retries: 0,
  reporter: [['list']],
  use: {
    baseURL: seed.baseUrl,
    trace: 'retain-on-failure',
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
})
