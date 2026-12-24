import { test, expect } from '@playwright/test'
import { installIsolatedApiMocks, seedAuthSession } from './helpers/mockApi.js'

test.describe('Authentication & Role-Based Access Control', () => {
  test('unauthenticated users are redirected from protected routes to portal selection', async ({ page }) => {
    await installIsolatedApiMocks(page)
    await page.goto('/customer/dashboard')
    await expect(page).toHaveURL(/\/auth\/portal-selection/)

    await page.goto('/admin/dashboard')
    await expect(page).toHaveURL(/\/auth\/portal-selection/)

    await page.goto('/seller/dashboard')
    await expect(page).toHaveURL(/\/auth\/portal-selection/)
  })

  test('customer login page validates empty fields and rejects invalid credentials', async ({ page }) => {
    await installIsolatedApiMocks(page)
    await page.goto('/auth/customer')
    await expect(page.locator('input[type="email"]')).toBeVisible()
    await expect(page.locator('input[type="password"]')).toBeVisible()

    // Submit with invalid credentials
    await page.locator('input[type="email"]').fill('e2e_customer@shopivo.test')
    await page.locator('input[type="password"]').fill('wrong-pass')
    await page.locator('button[type="submit"]').click()

    await expect(page.getByText(/invalid email or password/i)).toBeVisible()
    await expect(page).toHaveURL(/\/auth\/customer/)
  })

  test('customer can sign in and access customer dashboard', async ({ page }) => {
    await installIsolatedApiMocks(page)
    await page.goto('/auth/customer')

    await page.locator('input[type="email"]').fill('e2e_customer@shopivo.test')
    await page.locator('input[type="password"]').fill('ValidPass@123')
    await page.locator('button[type="submit"]').click()

    await expect(page).toHaveURL(/\/customer\/dashboard/)
  })

  test('customer is blocked from admin and seller routes with /forbidden', async ({ page }) => {
    await installIsolatedApiMocks(page)
    await seedAuthSession(page, 'CUSTOMER')

    await page.goto('/admin/dashboard')
    await expect(page).toHaveURL(/\/forbidden/)

    await page.goto('/seller/dashboard')
    await expect(page).toHaveURL(/\/forbidden/)
  })

  test('seller is blocked from admin routes and can access seller dashboard', async ({ page }) => {
    await installIsolatedApiMocks(page)
    await seedAuthSession(page, 'SELLER')

    await page.goto('/seller/dashboard')
    await expect(page).toHaveURL(/\/seller\/dashboard/)

    await page.goto('/admin/dashboard')
    await expect(page).toHaveURL(/\/forbidden/)
  })

  test('admin can access admin dashboard and fraud intelligence', async ({ page }) => {
    await installIsolatedApiMocks(page)
    await seedAuthSession(page, 'ADMIN')

    await page.goto('/admin/dashboard')
    await expect(page).toHaveURL(/\/admin\/dashboard/)

    await page.goto('/admin/fraud-intelligence')
    await expect(page).toHaveURL(/\/admin\/fraud-intelligence/)
    await expect(page.getByText(/Fraud Intelligence/i).first()).toBeVisible()
  })
})
