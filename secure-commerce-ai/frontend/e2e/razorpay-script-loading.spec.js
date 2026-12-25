import { test, expect } from '@playwright/test'
import { installIsolatedApiMocks, seedAuthSession } from './helpers/mockApi.js'

const RAZORPAY = '**://checkout.razorpay.com/**'
// Stands in for the real window: records that it was opened, never contacts Razorpay.
const FAKE_SDK = 'window.Razorpay = function () { this.on = () => {}; this.open = () => { window.__opened = true } }'

test.describe('Razorpay script loading', () => {
  test('pages open even when Razorpay does not answer', async ({ page }) => {
    await installIsolatedApiMocks(page)
    let asked = 0
    await page.route(RAZORPAY, () => { asked += 1 }) // left unanswered
    await page.goto('/auth/customer', { waitUntil: 'commit' })
    await expect(page.locator('input[type="email"]')).toBeVisible()
    expect(asked).toBe(0)
  })

  test('a payment can be retried after the Razorpay script failed to load', async ({ page }) => {
    await installIsolatedApiMocks(page)
    await seedAuthSession(page, 'CUSTOMER')
    await page.route('**/api/payments/create-gateway-order', (route) =>
      route.fulfill({
        contentType: 'application/json',
        body: JSON.stringify({ success: true, data: { gatewayOrderId: 'order_e2e', keyId: 'rzp_test_e2e_only', amount: 2999, amountInPaise: 299900, currency: 'INR' } }),
      }))
    let online = false
    await page.route(RAZORPAY, (route) =>
      online ? route.fulfill({ contentType: 'text/javascript', body: FAKE_SDK }) : route.abort())

    await page.goto('/customer/checkout')
    await page.locator('#place-order-button').click()
    await expect(page.getByText(/Could not load Razorpay SDK/)).toBeVisible()

    online = true
    await page.getByRole('button', { name: /retry/i }).first().click()
    await expect.poll(() => page.evaluate(() => window.__opened)).toBe(true)
  })
})
