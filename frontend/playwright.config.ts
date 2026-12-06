import { defineConfig } from '@playwright/test'

export default defineConfig({
  testDir: './e2e',
  outputDir: './test-results/e2e',
  workers: 1,
  timeout: 120_000,
  globalTimeout: 300_000,
  use: {
    baseURL: process.env.RITUNEX_E2E_ORIGIN || 'http://127.0.0.1:5179',
    browserName: 'chromium',
    ignoreHTTPSErrors: process.env.RITUNEX_E2E_SELF_SIGNED === 'true',
  },
})
