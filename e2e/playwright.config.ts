// End-to-end tests against the whole app running in Docker Compose (DESIGN.md §9).
// Start it first: `docker compose up -d --build --wait` (from the repo root).

import { defineConfig, devices } from '@playwright/test'

import { BASE_URL } from './support/env.ts'

const ci = !!process.env.CI

export default defineConfig({
  testDir: './tests',
  forbidOnly: ci,
  retries: ci ? 1 : 0,
  reporter: ci ? [['github'], ['html', { open: 'never' }]] : [['list'], ['html', { open: 'never' }]],
  timeout: 60_000,
  expect: { timeout: 10_000 },
  use: {
    baseURL: BASE_URL,
    trace: 'on-first-retry',
    screenshot: 'only-on-failure',
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
})
