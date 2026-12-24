import { test, expect } from '@playwright/test'
import { installIsolatedApiMocks, seedAuthSession } from './helpers/mockApi.js'

test.describe('Sprint 30 — Lazy Route Splitting & Chunk Failure Recovery', () => {
  test('lazy-loaded routes render cleanly and recover safely from transient chunk load failure', async ({ page }) => {
    await installIsolatedApiMocks(page)
    await seedAuthSession(page, 'CUSTOMER')

    let failChunkOnce = true
    await page.route('**/assets/Products-*.js', async (route) => {
      if (failChunkOnce) {
        failChunkOnce = false
        await route.abort('failed')
        return
      }
      await route.continue()
    })

    // First navigation aborts lazy chunk -> ChunkLoadErrorBoundary catches and shows recovery UI
    await page.goto('/customer/products')
    await expect(page.getByText(/Page Module Failed to Load/i)).toBeVisible()

    // Bounded retry loads the route cleanly
    await page.getByRole('button', { name: /Retry Loading Page/i }).click()
    await expect(page.getByText('Wireless Noise-Cancelling Headphones')).toBeVisible()
  })
})
