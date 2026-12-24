/**
 * Deterministic API mock layer for isolated E2E browser tests.
 * Intercepts `/api/**` so no live database or production payment endpoints are touched.
 */

export const TEST_USERS = {
  CUSTOMER: {
    id: 101,
    fullName: 'E2E Test Customer',
    email: 'e2e_customer@shopivo.test',
    role: 'CUSTOMER',
  },
  SELLER: {
    id: 202,
    fullName: 'E2E Test Seller',
    email: 'e2e_seller@shopivo.test',
    role: 'SELLER',
    businessName: 'E2E Electronics',
  },
  ADMIN: {
    id: 303,
    fullName: 'E2E Test Admin',
    email: 'e2e_admin@shopivo.test',
    role: 'ADMIN',
  },
}

export async function seedAuthSession(page, role = 'CUSTOMER') {
  const user = TEST_USERS[role]
  const token = `e2e-jwt-${role.toLowerCase()}-token`
  await page.addInitScript(({ t, u }) => {
    localStorage.setItem('sc_access_token', t)
    localStorage.setItem('sc_user', JSON.stringify(u))
  }, { t: token, u: user })
}

export async function installIsolatedApiMocks(page, options = {}) {
  const { forceErrorStatus = null } = options

  let cartItems = [
    {
      id: 1,
      productId: 11,
      productName: 'Wireless Noise-Cancelling Headphones',
      name: 'Wireless Noise-Cancelling Headphones',
      price: 2999,
      unitPrice: 2999,
      subtotal: 2999,
      quantity: 1,
      stock: 15,
      stockQuantity: 15,
      imageUrl: '',
      product: {
        id: 11,
        name: 'Wireless Noise-Cancelling Headphones',
        price: 2999,
        stockQuantity: 15,
      },
    },
  ]

  const products = [
    {
      id: 11,
      name: 'Wireless Noise-Cancelling Headphones',
      title: 'Wireless Noise-Cancelling Headphones',
      description: 'Studio-grade ANC wireless headphones for E2E testing.',
      price: 2999,
      stock: 15,
      stockQuantity: 15,
      categoryName: 'Electronics',
      sellerName: 'E2E Electronics',
      active: true,
      approvalStatus: 'APPROVED',
      averageRating: 4.7,
      reviewCount: 12,
    },
    {
      id: 12,
      name: 'Mechanical Keyboard RGB',
      title: 'Mechanical Keyboard RGB',
      description: 'Tactile mechanical keyboard.',
      price: 4499,
      stock: 0,
      stockQuantity: 0,
      categoryName: 'Electronics',
      sellerName: 'E2E Electronics',
      active: true,
      approvalStatus: 'APPROVED',
      averageRating: 4.5,
      reviewCount: 5,
    },
  ]

  const orders = [
    {
      id: 5001,
      orderReference: 'ORD-E2E-5001',
      status: 'CONFIRMED',
      paymentStatus: 'PAID',
      paymentMethod: 'RAZORPAY',
      totalAmount: 2999,
      createdAt: '2026-11-27T10:00:00Z',
      items: [{ id: 1, productId: 11, productName: 'Wireless Noise-Cancelling Headphones', quantity: 1, price: 2999, subtotal: 2999 }],
    },
  ]

  await page.route('**/api/**', async (route) => {
    const req = route.request()
    const url = new URL(req.url())
    const path = url.pathname.replace(/^\/api/, '')
    const method = req.method()

    if (forceErrorStatus && !path.startsWith('/auth')) {
      return route.fulfill({
        status: forceErrorStatus,
        contentType: 'application/json',
        body: JSON.stringify({ status: forceErrorStatus, error: 'Simulated Error', message: `Simulated HTTP ${forceErrorStatus}` }),
      })
    }

    const ok = (data) =>
      route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ success: true, message: 'OK', data }),
      })

    // Auth endpoints
    if (path === '/auth/login' && method === 'POST') {
      const body = req.postDataJSON() || {}
      if (body.password === 'wrong-pass') {
        return route.fulfill({
          status: 401,
          contentType: 'application/json',
          body: JSON.stringify({ status: 401, error: 'Unauthorized', message: 'Invalid email or password' }),
        })
      }
      const role = body.email?.includes('admin')
        ? 'ADMIN'
        : body.email?.includes('seller')
          ? 'SELLER'
          : 'CUSTOMER'
      return ok({ token: `e2e-jwt-${role.toLowerCase()}`, user: TEST_USERS[role] })
    }

    if (path === '/auth/me') {
      return ok(TEST_USERS.CUSTOMER)
    }

    // Categories, Wishlist & Products
    if (path.startsWith('/categories')) {
      return ok([{ id: 1, name: 'Electronics', slug: 'electronics' }])
    }
    if (path.startsWith('/wishlist')) {
      return ok({ items: [] })
    }
    if (path === '/products' || path.startsWith('/products/search')) {
      return ok({ content: products, totalElements: products.length, totalPages: 1, number: 0 })
    }
    if (path === '/products/11') {
      return ok(products[0])
    }
    if (path === '/products/12') {
      return ok(products[1])
    }
    if (path.startsWith('/reviews/product/') || path.startsWith('/recommendations')) {
      return ok([])
    }

    // Cart
    if (path === '/cart' && method === 'GET') {
      const total = cartItems.reduce((sum, i) => sum + i.price * i.quantity, 0)
      return ok({ items: cartItems, subtotal: total, totalAmount: total, total, totalItems: cartItems.reduce((s, i) => s + i.quantity, 0) })
    }
    if (path.startsWith('/cart') && method === 'POST') {
      const body = req.postDataJSON() || {}
      const existing = cartItems.find((i) => i.productId === body.productId)
      if (existing) existing.quantity += body.quantity || 1
      else cartItems.push({ id: Date.now(), productId: body.productId || 11, productName: 'Wireless Noise-Cancelling Headphones', name: 'Wireless Noise-Cancelling Headphones', price: 2999, unitPrice: 2999, subtotal: 2999, quantity: body.quantity || 1, stock: 15 })
      const total = cartItems.reduce((sum, i) => sum + i.price * i.quantity, 0)
      return ok({ items: cartItems, subtotal: total, totalAmount: total })
    }
    if (path.startsWith('/cart') && method === 'PUT') {
      const body = req.postDataJSON() || {}
      if (cartItems[0]) cartItems[0].quantity = body.quantity || 1
      const total = cartItems.reduce((sum, i) => sum + i.price * i.quantity, 0)
      return ok({ items: cartItems, subtotal: total, totalAmount: total })
    }
    if (path.startsWith('/cart') && method === 'DELETE') {
      cartItems = []
      return ok({ items: [], subtotal: 0, totalAmount: 0 })
    }

    // Addresses & Orders
    if (path.startsWith('/addresses')) {
      return ok([{ id: 1, fullName: 'E2E Test Customer', street: '100 Test Ave', city: 'Bengaluru', state: 'KA', postalCode: '560001', country: 'India', phone: '9999999999', isDefault: true }])
    }
    if ((path === '/orders/mine' || path === '/orders/seller') && method === 'GET') {
      return ok(orders)
    }
    if (path === '/orders' && method === 'GET') {
      return ok({ content: orders, totalElements: orders.length, totalPages: 1 })
    }
    if (path === '/orders/5001' && method === 'GET') {
      return ok(orders[0])
    }
    if (path === '/orders/999999' && method === 'GET') {
      return route.fulfill({
        status: 404,
        contentType: 'application/json',
        body: JSON.stringify({ status: 404, error: 'Not Found', message: 'Order not found: 999999' }),
      })
    }
    if (path === '/orders' && method === 'POST') {
      return ok(orders[0])
    }

    // Seller
    if (path.startsWith('/seller/products')) {
      return ok(products)
    }
    if (path.startsWith('/seller/orders')) {
      return ok(orders)
    }

    // Admin Fraud Intelligence (exact array vs object shapes)
    if (path === '/admin/fraud/intelligence/trends' || path === '/admin/fraud/intelligence/rule-performance' || path === '/admin/fraud/models') {
      return ok([])
    }
    if (path === '/admin/fraud/intelligence/overview') {
      return ok({ totalEvaluatedOrders: 10, totalFraudAlerts: 2, activeRules: 5, mlStatus: 'INACTIVE' })
    }
    if (path === '/admin/fraud/overview') {
      return ok({ totalAlerts: 0, openAlerts: 0, ruleEngineStatus: 'ACTIVE', mlScoringStatus: 'INACTIVE' })
    }
    if (path.startsWith('/admin/fraud/')) {
      return ok({
        advisoryOnly: true,
        deploymentAuthorized: false,
        activeProfile: 'test',
        content: [],
        mlSafety: { fraudRuleEngine: 'ACTIVE', mlScoring: 'INACTIVE', offlineMlResearch: 'AVAILABLE', liveMl: 'DISABLED', shadowMl: 'DISABLED', canaryMl: 'DISABLED', hybridMl: 'DISABLED' },
      })
    }
    if (path.startsWith('/admin/users') || path.startsWith('/admin/sellers') || path.startsWith('/admin/orders')) {
      return ok({ content: [], totalElements: 0, totalPages: 1 })
    }

    return ok({})
  })
}
