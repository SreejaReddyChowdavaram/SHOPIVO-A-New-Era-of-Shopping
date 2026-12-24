import { test, expect } from '@playwright/test'
import { installFullStackTargetGuard, apiRequestJson, E2E_API_URL } from './helpers/fullstackGuard.js'

test.describe('Layer C — Real Browser-to-Backend Auth & RBAC (PostgreSQL)', () => {
  test('unauthenticated protected routes redirect to portal selection and block external targets', async ({ page }) => {
    const guard = await installFullStackTargetGuard(page)

    await page.goto('/customer/dashboard')
    await expect(page).toHaveURL(/\/auth\/portal-selection/)

    await page.goto('/admin/dashboard')
    await expect(page).toHaveURL(/\/auth\/portal-selection/)

    await page.goto('/seller/dashboard')
    await expect(page).toHaveURL(/\/auth\/portal-selection/)

    // Verify target guard actively blocks non-localhost hosts if requested
    const blockedStatus = await page.evaluate(async () => {
      try {
        await fetch('https://shopivo-a-new-era-of-shopping.onrender.com/api/products')
        return 'allowed'
      } catch {
        return 'blocked'
      }
    })
    expect(blockedStatus).toBe('blocked')
    expect(guard.blockedRequests.some((u) => u.includes('onrender.com'))).toBe(true)
  })

  test('customer registration, session persistence, logout, and invalid login use real Spring Boot + PostgreSQL', async ({ page }) => {
    const guard = await installFullStackTargetGuard(page)
    const uniq = `${Date.now()}_${Math.floor(Math.random() * 1000)}`
    const email = `s27_cust_${uniq}@shopivo.test`
    const password = 'Sprint27!Pass123'

    // 1. Real Customer Registration via UI -> POST /api/auth/register -> 201 Created
    await page.goto('/auth/customer?mode=signup')
    await page.locator('#customer-fname').fill('Sprint27')
    await page.locator('#customer-lname').fill('Shopper')
    await page.locator('#customer-signup-email').fill(email)
    await page.getByLabel(/Phone Number/i).fill('9876543210')
    const passwordInputs = page.locator('input[type="password"]')
    await passwordInputs.nth(0).fill(password)
    await passwordInputs.nth(1).fill(password)
    await page.getByRole('checkbox', { name: /Terms of Service/i }).check()

    const [regRes] = await Promise.all([
      page.waitForResponse((r) => r.url() === `${E2E_API_URL}/auth/register` && r.request().method() === 'POST'),
      page.locator('button[type="submit"]').click(),
    ])
    expect(regRes.status()).toBe(201)
    await expect(page).toHaveURL(/\/customer\/dashboard/)

    // 2. Reload persistence -> verifies JWT + GET /api/auth/me against real PostgreSQL
    await page.reload()
    await expect(page).toHaveURL(/\/customer\/dashboard/)
    const token = await page.evaluate(() => localStorage.getItem('sc_access_token'))
    expect(token).toBeTruthy()
    const me = await apiRequestJson(page, '/auth/me', { token })
    expect(me.status).toBe(200)
    expect(me.json?.data?.email).toBe(email)

    // 3. Cross-role RBAC enforcement (UI + real backend 403)
    await page.goto('/admin/dashboard')
    await expect(page).toHaveURL(/\/forbidden/)

    await page.goto('/seller/dashboard')
    await expect(page).toHaveURL(/\/forbidden/)

    const adminOverview = await apiRequestJson(page, '/admin/fraud/overview', { token })
    expect(adminOverview.status).toBe(403)

    // 4. Logout / clear session -> protected route redirects to portal selection
    await page.evaluate(() => {
      localStorage.removeItem('sc_access_token')
      localStorage.removeItem('sc_user')
      localStorage.removeItem('sc_role')
    })
    await page.goto('/customer/dashboard')
    await expect(page).toHaveURL(/\/auth\/portal-selection/)

    // 5. Invalid login via UI -> real POST /api/auth/login -> 401 Unauthorized
    await page.goto('/auth/customer')
    await page.locator('input[type="email"]').fill(email)
    await page.locator('input[type="password"]').fill('WrongPass!999')
    const [badLoginRes] = await Promise.all([
      page.waitForResponse((r) => r.url() === `${E2E_API_URL}/auth/login` && r.request().method() === 'POST'),
      page.locator('button[type="submit"]').click(),
    ])
    expect(badLoginRes.status()).toBe(401)
    await expect(page).toHaveURL(/\/auth\/customer/)
    expect(guard.backendResponses.length).toBeGreaterThan(0)
  })
})
