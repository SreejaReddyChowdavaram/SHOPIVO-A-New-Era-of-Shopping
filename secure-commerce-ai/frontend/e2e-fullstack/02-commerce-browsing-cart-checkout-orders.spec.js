import { test, expect } from '@playwright/test'
import { installFullStackTargetGuard, apiRequestJson, E2E_API_URL } from './helpers/fullstackGuard.js'

test.describe('Layer C — Real Browser-to-Backend Commerce, Cart, Checkout Boundary & Orders', () => {
  test('customer browses real catalog, persists cart in PostgreSQL, hits safe checkout boundary, and views orders', async ({ page }) => {
    const guard = await installFullStackTargetGuard(page)
    const uniq = `${Date.now()}_${Math.floor(Math.random() * 1000)}`
    const email = `s27_buyer_${uniq}@shopivo.test`
    const password = 'Sprint27!Pass123'

    // 1. Register & login synthetic customer via real UI
    await page.goto('/auth/customer?mode=signup')
    await page.locator('#customer-fname').fill('Sprint27')
    await page.locator('#customer-lname').fill('Buyer')
    await page.locator('#customer-signup-email').fill(email)
    await page.getByLabel(/Phone Number/i).fill('9876543210')
    const pw = page.locator('input[type="password"]')
    await pw.nth(0).fill(password)
    await pw.nth(1).fill(password)
    await page.getByRole('checkbox', { name: /Terms of Service/i }).check()
    await Promise.all([
      page.waitForResponse((r) => r.url() === `${E2E_API_URL}/auth/register` && r.status() === 201),
      page.locator('button[type="submit"]').click(),
    ])
    await expect(page).toHaveURL(/\/customer\/dashboard/)
    const token = await page.evaluate(() => localStorage.getItem('sc_access_token'))

    // 2. Real Product Browsing (GET /api/products & GET /api/categories)
    const [productsRes] = await Promise.all([
      page.waitForResponse((r) => r.url().startsWith(`${E2E_API_URL}/products`) && r.request().method() === 'GET'),
      page.goto('/customer/products'),
    ])
    expect(productsRes.status()).toBe(200)
    const productsJson = await productsRes.json()
    const list = productsJson?.data?.content || []
    expect(list.length).toBeGreaterThan(0)

    const inStockProduct = list.find((p) => (p.stockQuantity ?? 0) > 0) || list[0]
    await expect(page.getByText(inStockProduct.name).first()).toBeVisible()

    // 3. Real Product Details (GET /api/products/:id)
    const [detailRes] = await Promise.all([
      page.waitForResponse((r) => r.url() === `${E2E_API_URL}/products/${inStockProduct.id}` && r.request().method() === 'GET'),
      page.goto(`/customer/products/${inStockProduct.id}`),
    ])
    expect(detailRes.status()).toBe(200)
    await expect(page.getByRole('heading', { name: inStockProduct.name })).toBeVisible()

    // 4. Add to Cart via UI -> POST /api/cart/items -> PostgreSQL persistence
    const addToCartBtn = page.locator('#add-to-cart-btn')
    await expect(addToCartBtn).toBeVisible()
    const [addCartRes] = await Promise.all([
      page.waitForResponse((r) => r.url() === `${E2E_API_URL}/cart/items` && r.request().method() === 'POST'),
      addToCartBtn.click(),
    ])
    expect([200, 201]).toContain(addCartRes.status())

    // 5. Verify Cart Page & Reload Persistence (GET /api/cart)
    const [cartRes] = await Promise.all([
      page.waitForResponse((r) => r.url() === `${E2E_API_URL}/cart` && r.request().method() === 'GET'),
      page.goto('/customer/cart'),
    ])
    expect(cartRes.status()).toBe(200)
    await expect(page.getByText(inStockProduct.name).first()).toBeVisible()

    await page.reload()
    await expect(page.getByText(inStockProduct.name).first()).toBeVisible()

    // Invalid cart item contract (404/400 from real backend)
    const badCart = await apiRequestJson(page, '/cart/items', {
      method: 'POST',
      token,
      body: { productId: 9999999, quantity: 1 },
    })
    expect([400, 404]).toContain(badCart.status)

    // 6. Checkout Boundary (loads without invoking live Razorpay; missing addressId rejected 400)
    await page.goto('/customer/checkout')
    await expect(page).toHaveURL(/\/customer\/checkout/)
    await expect(page.locator('#root')).not.toBeEmpty()
    // Any external Razorpay SDK request is blocked by the localhost target guard; no live payment transaction runs
    expect(guard.blockedRequests.some((u) => u.includes('api.razorpay.com'))).toBe(false)
    expect(guard.backendResponses.every((r) => r.url.startsWith(E2E_API_URL))).toBe(true)

    const badCheckout = await apiRequestJson(page, '/orders', {
      method: 'POST',
      token,
      body: {},
    })
    expect(badCheckout.status).toBe(400)

    // 7. Order History & Invalid Order ID boundary
    const [ordersRes] = await Promise.all([
      page.waitForResponse((r) => r.url() === `${E2E_API_URL}/orders/mine` && r.request().method() === 'GET'),
      page.goto('/customer/orders'),
    ])
    expect(ordersRes.status()).toBe(200)

    await page.goto('/customer/orders/999999')
    await expect(page.locator('#root')).not.toBeEmpty()
    const bodyText = await page.locator('body').innerText()
    expect(bodyText).not.toMatch(/JWT_SECRET|DB_PASSWORD|RAZORPAY_KEY_SECRET/i)
  })
})
