import { defineConfig } from '@playwright/test'

export default defineConfig({
  workers: process.env.M3_COMPOSE_PROJECT ? 1 : undefined,
  testDir: './tests/e2e',
  use: {
    baseURL: process.env.PLAYWRIGHT_BASE_URL ?? 'https://localhost:8443',
  },
})
