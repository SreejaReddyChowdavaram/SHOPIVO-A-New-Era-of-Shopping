import { defineConfig, devices } from '@playwright/test'

/**
 * Isolated Full-Stack Playwright Configuration (Layer C — Sprint 27).
 * Runs real Chromium browser tests against:
 *   - Real Vite production preview server (http://127.0.0.1:5173)
 *   - Real Spring Boot backend with 'e2e' profile (http://127.0.0.1:8085/api)
 *   - Isolated disposable PostgreSQL 16 database (127.0.0.1:55432/shopivo_e2e_test)
 *
 * Strictly blocks any non-localhost targets.
 */
const baseURL = process.env.PLAYWRIGHT_BASE_URL || 'http://127.0.0.1:5173'
const apiBaseURL = process.env.VITE_API_URL || 'http://127.0.0.1:8085/api'

if (!/^http:\/\/(127\.0\.0\.1|localhost)(:\d+)?$/i.test(baseURL)) {
  throw new Error(`SAFETY BLOCK: PLAYWRIGHT_BASE_URL must be localhost/127.0.0.1, got '${baseURL}'`)
}
if (!/^http:\/\/(127\.0\.0\.1|localhost)(:\d+)?\/api$/i.test(apiBaseURL)) {
  throw new Error(`SAFETY BLOCK: VITE_API_URL must be localhost/127.0.0.1 '/api', got '${apiBaseURL}'`)
}
if (process.env.PLAYWRIGHT_MOCK_API === 'true') {
  throw new Error('SAFETY BLOCK: API mocking is strictly prohibited in Layer C full-stack E2E tests.')
}

export default defineConfig({
  testDir: './e2e-fullstack',
  timeout: 60 * 1000,
  fullyParallel: false,
  forbidOnly: !!process.env.CI,
  retries: 0,
  workers: 1,
  reporter: [['list'], ['html', { open: 'never', outputFolder: 'playwright-report-fullstack' }]],
  use: {
    baseURL,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
    video: 'off',
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
  webServer: {
    command: 'npm run preview -- --host 127.0.0.1 --port 5173',
    url: baseURL,
    reuseExistingServer: false,
    timeout: 60 * 1000,
  },
})

