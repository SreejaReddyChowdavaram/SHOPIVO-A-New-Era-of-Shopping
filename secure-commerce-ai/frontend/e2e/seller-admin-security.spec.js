import { test, expect } from '@playwright/test'
import { installIsolatedApiMocks, seedAuthSession } from './helpers/mockApi.js'

test.describe('Seller, Admin & Security Regression E2E', () => {
  test('seller can access products and orders portals', async ({ page }) => {
    await installIsolatedApiMocks(page)
    await seedAuthSession(page, 'SELLER')

    await page.goto('/seller/products')
    await expect(page).toHaveURL(/\/seller\/products/)
    await expect(page.getByText('Wireless Noise-Cancelling Headphones')).toBeVisible()

    await page.goto('/seller/orders')
    await expect(page).toHaveURL(/\/seller\/orders/)
    await expect(page.getByText(/ORD-E2E-5001|5001|Wireless Noise-Cancelling Headphones/i).first()).toBeVisible()
  })

  test('admin can navigate users, sellers, orders, and FraudIntelligence Tabs 20 & 21', async ({ page }) => {
    await installIsolatedApiMocks(page)
    await seedAuthSession(page, 'ADMIN')

    await page.goto('/admin/users')
    await expect(page).toHaveURL(/\/admin\/users/)
    await page.goto('/admin/sellers')
    await expect(page).toHaveURL(/\/admin\/sellers/)
    await page.goto('/admin/orders')
    await expect(page).toHaveURL(/\/admin\/orders/)

    await page.goto('/admin/fraud-intelligence')
    await expect(page).toHaveURL(/\/admin\/fraud-intelligence/)
    await page.getByRole('button', { name: /Operations & Recovery Center/i }).click()
    await expect(page.getByText(/Research Operations & Recovery Center/i)).toBeVisible()

    await page.getByRole('button', { name: /Deployment Readiness & Config/i }).click()
    await expect(page.getByText(/Deployment Readiness & Configuration Governance/i)).toBeVisible()
  })

  test('UI remains stable without blank screen on HTTP 500 API error', async ({ page }) => {
    await installIsolatedApiMocks(page, { forceErrorStatus: 500 })
    await seedAuthSession(page, 'CUSTOMER')

    await page.goto('/customer/products')
    await expect(page).toHaveURL(/\/customer\/products/)
    await expect(page.locator('#root')).not.toBeEmpty()
    // Ensure no raw stack traces or secret strings appear
    const bodyText = await page.locator('body').innerText()
    expect(bodyText).not.toMatch(/JWT_SECRET|DB_PASSWORD|RAZORPAY_KEY_SECRET/i)
  })
})
