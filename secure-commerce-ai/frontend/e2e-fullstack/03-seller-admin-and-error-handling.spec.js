import { test, expect } from '@playwright/test'
import { installFullStackTargetGuard, apiRequestJson, E2E_API_URL } from './helpers/fullstackGuard.js'

const ADMIN_EMAIL = 's27_admin@shopivo.test'
const ADMIN_PASS = 'Admin@E2E2026!'

test.describe('Layer C — Real Seller Isolation, Admin Authorization & Error Handling', () => {
  test('seller isolation prevents cross-seller product access and blocks admin portals', async ({ page }) => {
    await installFullStackTargetGuard(page)
    const uniq = `${Date.now()}_${Math.floor(Math.random() * 1000)}`
    const sellerAEmail = `s27_sellera_${uniq}@shopivo.test`
    const sellerBEmail = `s27_sellerb_${uniq}@shopivo.test`
    const password = 'Sprint27!Pass123'

    await page.goto('/auth/portal-selection')

    // Register two synthetic sellers against real PostgreSQL
    const regA = await apiRequestJson(page, '/auth/register', {
      method: 'POST',
      body: { firstName: 'Seller', lastName: 'Alpha', email: sellerAEmail, password, role: 'SELLER' },
    })
    expect(regA.status).toBe(201)
    const tokenA = regA.json?.data?.accessToken

    const regB = await apiRequestJson(page, '/auth/register', {
      method: 'POST',
      body: { firstName: 'Seller', lastName: 'Beta', email: sellerBEmail, password, role: 'SELLER' },
    })
    expect(regB.status).toBe(201)
    const tokenB = regB.json?.data?.accessToken

    // Seller A creates a synthetic product (needs a valid categoryId from real DB)
    const cats = await apiRequestJson(page, '/categories')
    expect(cats.status).toBe(200)
    const catId = cats.json?.data?.[0]?.id
    expect(catId).toBeTruthy()

    const createdProd = await apiRequestJson(page, '/seller/products', {
      method: 'POST',
      token: tokenA,
      body: {
        name: `Sprint27 Isolated Widget ${uniq}`,
        description: 'Synthetic E2E seller isolation product',
        price: 499.0,
        stockQuantity: 15,
        categoryId: catId,
      },
    })
    expect([200, 201]).toContain(createdProd.status)
    const productId = createdProd.json?.data?.id
    expect(productId).toBeTruthy()

    // Cross-seller isolation: Seller B must NOT be able to access/modify Seller A's product
    const crossSellerGet = await apiRequestJson(page, `/seller/products/${productId}`, { token: tokenB })
    expect([403, 404]).toContain(crossSellerGet.status)

    // Seller UI login & portal check
    await page.goto('/auth/seller')
    await page.locator('input[type="email"]').fill(sellerAEmail)
    await page.locator('input[type="password"]').fill(password)
    const [loginRes] = await Promise.all([
      page.waitForResponse((r) => r.url() === `${E2E_API_URL}/auth/login` && r.request().method() === 'POST'),
      page.locator('button[type="submit"]').click(),
    ])
    expect(loginRes.status()).toBe(200)
    await expect(page).toHaveURL(/\/seller\/dashboard/)

    await page.goto('/seller/products')
    await expect(page.getByText(`Sprint27 Isolated Widget ${uniq}`)).toBeVisible()

    await page.goto('/seller/orders')
    await expect(page).toHaveURL(/\/seller\/orders/)

    // Seller blocked from Admin UI and Admin API
    await page.goto('/admin/dashboard')
    await expect(page).toHaveURL(/\/forbidden/)
    const sellerAdminApi = await apiRequestJson(page, '/admin/fraud/overview', { token: tokenA })
    expect(sellerAdminApi.status).toBe(403)
  })

  test('admin authenticates via real /auth/admin and accesses admin + fraud intelligence portals', async ({ page }) => {
    await installFullStackTargetGuard(page)

    await page.goto('/auth/admin')
    await page.locator('input[type="email"]').fill(ADMIN_EMAIL)
    await page.locator('input[type="password"]').fill(ADMIN_PASS)

    const [adminLoginRes] = await Promise.all([
      page.waitForResponse((r) => r.url() === `${E2E_API_URL}/auth/login` && r.request().method() === 'POST'),
      page.locator('button[type="submit"]').click(),
    ])
    expect(adminLoginRes.status()).toBe(200)
    await expect(page).toHaveURL(/\/admin\/dashboard/)

    await page.goto('/admin/users')
    await expect(page).toHaveURL(/\/admin\/users/)
    await expect(page.locator('#root')).not.toBeEmpty()

    await page.goto('/admin/sellers')
    await expect(page).toHaveURL(/\/admin\/sellers/)

    await page.goto('/admin/orders')
    await expect(page).toHaveURL(/\/admin\/orders/)

    const [fraudRes] = await Promise.all([
      page.waitForResponse((r) => r.url().includes('/admin/fraud/') && r.request().method() === 'GET'),
      page.goto('/admin/fraud-intelligence'),
    ])
    expect(fraudRes.status()).toBe(200)
    await expect(page.getByText(/Fraud Intelligence/i).first()).toBeVisible()
  })

  test('cross-layer 401/404/network error handling does not crash UI or leak secrets', async ({ page }) => {
    await installFullStackTargetGuard(page)
    await page.goto('/auth/portal-selection')

    // Unauthenticated admin API call -> real 401
    const unauth = await apiRequestJson(page, '/admin/fraud/deployment-readiness/overview')
    expect(unauth.status).toBe(401)

    // Non-existent product -> real 404
    const notFound = await apiRequestJson(page, '/products/99999999')
    expect(notFound.status).toBe(404)

    // UI resilience on simulated backend 503 on a non-mutating browse page
    await page.route(`${E2E_API_URL}/products*`, (route) =>
      route.fulfill({ status: 503, contentType: 'application/json', body: JSON.stringify({ message: 'Service unavailable' }) })
    )
    await page.goto('/auth/customer')
    await expect(page.locator('#root')).not.toBeEmpty()
    const bodyText = await page.locator('body').innerText()
    expect(bodyText).not.toMatch(/JWT_SECRET|DB_PASSWORD|RAZORPAY_KEY_SECRET|Exception:/i)
  })
})
