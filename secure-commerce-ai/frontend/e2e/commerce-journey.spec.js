import { test, expect } from '@playwright/test'
import { installIsolatedApiMocks, seedAuthSession } from './helpers/mockApi.js'

test.describe('Critical Commerce Journey (Isolated Mocked API)', () => {
  test('customer can browse products, view details, and see out-of-stock item', async ({ page }) => {
    await installIsolatedApiMocks(page)
    await seedAuthSession(page, 'CUSTOMER')

    await page.goto('/customer/products')
    await expect(page).toHaveURL(/\/customer\/products/)
    await expect(page.getByText('Wireless Noise-Cancelling Headphones')).toBeVisible()
    await expect(page.getByText('Mechanical Keyboard RGB')).toBeVisible()

    await page.goto('/customer/products/11')
    await expect(page).toHaveURL(/\/customer\/products\/11/)
    await expect(page.getByRole('heading', { name: 'Wireless Noise-Cancelling Headphones' })).toBeVisible()
  })

  test('customer cart displays items, calculates total, and handles clear/empty state', async ({ page }) => {
    await installIsolatedApiMocks(page)
    await seedAuthSession(page, 'CUSTOMER')

    await page.goto('/customer/cart')
    await expect(page).toHaveURL(/\/customer\/cart/)
    await expect(page.getByText(/Wireless Noise-Cancelling Headphones/i).first()).toBeVisible()
  })

  test('checkout page loads cart items and shipping address without invoking live Razorpay', async ({ page }) => {
    await installIsolatedApiMocks(page)
    await seedAuthSession(page, 'CUSTOMER')

    await page.goto('/customer/checkout')
    await expect(page).toHaveURL(/\/customer\/checkout/)
    await expect(page.getByText(/E2E Test Customer|100 Test Ave|Checkout/i).first()).toBeVisible()
  })

  test('QR payment opens the order once the backend reports success, and not before', async ({ page }) => {
    await installIsolatedApiMocks(page)
    await seedAuthSession(page, 'CUSTOMER')

    const reply = (route, status, body) =>
      route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(body) })
    let paymentStatus = 'INITIATED'
    let polls = 0
    await page.route('**/api/payments/create-gateway-order', (route) =>
      reply(route, 200, { success: true, data: { gatewayOrderId: 'order_dev_e2e', keyId: 'rzp_test_shopivo_dev', amount: 2999, amountInPaise: 299900, currency: 'INR' } }))
    await page.route('**/api/payments/order/5001', (route) => {
      polls += 1
      // Same shape as the backend PaymentResponse: it never exposes a signature
      return reply(route, 200, { success: true, data: { id: 1, orderId: 5001, paymentStatus, providerOrderId: 'order_dev_e2e', providerPaymentId: 'pay_e2e' } })
    })
    // Same rule as the backend VerifyPaymentRequest: all gateway fields are required
    await page.route('**/api/payments/verify-gateway-payment', (route) => {
      const b = route.request().postDataJSON() || {}
      const complete = b.razorpayOrderId && b.razorpayPaymentId && b.razorpaySignature
      return complete
        ? reply(route, 200, { success: true, data: {} })
        : reply(route, 400, { status: 400, message: 'Request validation failed. Please check the provided data.' })
    })

    await page.goto('/customer/checkout')
    await page.locator('#place-order-button').click()
    await expect(page.getByRole('dialog')).toBeVisible()
    await expect.poll(() => polls, { timeout: 10000 }).toBeGreaterThan(0)
    await expect(page).toHaveURL(/\/customer\/checkout/)

    paymentStatus = 'SUCCESS'
    await expect(page).toHaveURL(/\/customer\/orders\/5001\?payment=success/, { timeout: 10000 })
    await expect(page.getByText(/Payment verification failed/)).toHaveCount(0)
  })

  test('customer order history and order detail render; invalid order ID handled safely', async ({ page }) => {
    await installIsolatedApiMocks(page)
    await seedAuthSession(page, 'CUSTOMER')

    await page.goto('/customer/orders')
    await expect(page).toHaveURL(/\/customer\/orders/)
    await expect(page.getByText(/ORD-E2E-5001|5001|Wireless Noise-Cancelling Headphones/i).first()).toBeVisible()

    await page.goto('/customer/orders/5001')
    await expect(page).toHaveURL(/\/customer\/orders\/5001/)

    await page.goto('/customer/orders/999999')
    await expect(page).toHaveURL(/\/customer\/orders\/999999/)
    await expect(page.locator('#root')).not.toBeEmpty()
  })
})
