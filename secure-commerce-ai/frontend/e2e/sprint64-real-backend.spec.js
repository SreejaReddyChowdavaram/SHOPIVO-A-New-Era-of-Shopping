import { test, expect } from '@playwright/test'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const BACKEND_URL = process.env.S64_BACKEND_URL
const ADMIN_TOKEN = process.env.S64_ADMIN_TOKEN
const CUSTOMER_TOKEN = process.env.S64_CUSTOMER_TOKEN

if (!BACKEND_URL || !ADMIN_TOKEN || !CUSTOMER_TOKEN) {
  throw new Error('sprint64-real-backend.spec.js must be invoked via Sprint64RealBrowserE2eIntegrationTest with real backend env vars.')
}

async function wireToRealBackend(page, token, userObj) {
  // Forward browser API calls directly to the real isolated Spring Boot backend (zero mocked responses)
  await page.route('http://localhost:8080/api/**', async (route) => {
    const targetUrl = route.request().url().replace('http://localhost:8080/api', BACKEND_URL)
    await route.continue({ url: targetUrl })
  })
  await page.addInitScript(
    ({ tok, usr }) => {
      localStorage.setItem('sc_access_token', tok)
      localStorage.setItem('sc_user', JSON.stringify(usr))
    },
    { tok: token, usr: userObj }
  )
}

test.describe('Sprint 64 Real Browser-to-Real-Backend Fraud Network E2E (H2 Test Profile)', () => {
  test('customer is denied by both frontend guard and real Spring Boot backend', async ({ page }) => {
    await wireToRealBackend(page, CUSTOMER_TOKEN, {
      id: 2,
      email: 's64_cust@shopivo.test',
      role: 'CUSTOMER',
      firstName: 'Sprint64',
      lastName: 'Customer',
    })
    await page.goto('/admin/fraud-network')
    await expect(page).toHaveURL(/\/forbidden/)

    const resp = await page.evaluate(async (url) => {
      const tok = localStorage.getItem('sc_access_token')
      const r = await fetch(`${url}/admin/fraud-network/summary`, {
        headers: { Authorization: `Bearer ${tok}` },
      })
      return r.status
    }, BACKEND_URL)
    expect(resp).toBe(403)
  })

  test('admin exercises all Fraud Network workflows against real Spring Boot backend', async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 })
    await wireToRealBackend(page, ADMIN_TOKEN, {
      id: 1,
      email: 's64_admin@shopivo.test',
      role: 'ADMIN',
      firstName: 'Sprint64',
      lastName: 'Admin',
    })

    const [summaryResp, graphResp, clustersResp, analyticsResp, invResp] = await Promise.all([
      page.waitForResponse((r) => r.url().includes('/admin/fraud-network/summary')),
      page.waitForResponse((r) => r.url().includes('/admin/fraud-network/graph')),
      page.waitForResponse((r) => r.url().includes('/admin/fraud-network/clusters')),
      page.waitForResponse((r) => r.url().includes('/admin/fraud-network/analytics')),
      page.waitForResponse((r) => r.url().includes('/admin/fraud-network/investigations')),
      page.goto('/admin/fraud-network'),
    ])

    expect(summaryResp.status()).toBe(200)
    expect(graphResp.status()).toBe(200)
    expect(clustersResp.status()).toBe(200)
    expect(analyticsResp.status()).toBe(200)
    expect(invResp.status()).toBe(200)

    await expect(page.getByTestId('fraud-network-svg')).toBeVisible()
    await expect(page.getByTestId('synthetic-data-badge')).toHaveText('DEMO / SYNTHETIC DATA')

    // Search & entity details via real backend
    await page.getByLabel('Search synthetic entities').fill('USER-108')
    const [searchResp] = await Promise.all([
      page.waitForResponse((r) => r.url().includes('/admin/fraud-network/search')),
      page.getByRole('button', { name: 'Search & Focus' }).click(),
    ])
    expect(searchResp.status()).toBe(200)
    await expect(page.getByText('Entity ID:')).toBeVisible()

    // Expand 2-hop via real backend
    const [expandResp] = await Promise.all([
      page.waitForResponse((r) => r.url().includes('/neighbors')),
      page.getByRole('button', { name: 'Expand 2-hop connections' }).click(),
    ])
    expect(expandResp.status()).toBe(200)

    // Shortest path via real backend (UNDIRECTED)
    await page.getByLabel('Path start entity').fill('USER-112')
    await page.getByLabel('Path target entity').fill('USER-113')
    const [pathResp] = await Promise.all([
      page.waitForResponse((r) => r.url().includes('/admin/fraud-network/path')),
      page.getByRole('button', { name: 'Find Path' }).click(),
    ])
    expect(pathResp.status()).toBe(200)
    await expect(page.getByTestId('path-result-summary')).toContainText('REVERSE')

    // Create investigation, update status, and verify timeline via real backend
    await page.getByPlaceholder('Investigation title...').fill('Sprint 64 Real Backend E2E')
    await page.getByPlaceholder('Description / relationship context...').fill('Verified over HTTP against Spring Boot')
    const [createInvResp] = await Promise.all([
      page.waitForResponse((r) => r.url().includes('/admin/fraud-network/investigations') && r.request().method() === 'POST'),
      page.getByRole('button', { name: /Create Demo Investigation/i }).click(),
    ])
    expect(createInvResp.status()).toBe(200)

    const [statusResp] = await Promise.all([
      page.waitForResponse((r) => r.url().includes('/status') && r.request().method() === 'PATCH'),
      page.locator('#inv-status-select').selectOption('ESCALATED'),
    ])
    expect(statusResp.status()).toBe(200)
    await expect(page.getByTestId('evidence-timeline-panel')).toContainText('STATUS_CHANGED')

    const outPath = path.resolve(__dirname, '../../ml/reports/graph_experiments/sprint64/api_integration_test_results.json')
    fs.mkdirSync(path.dirname(outPath), { recursive: true })
    fs.writeFileSync(
      outPath,
      JSON.stringify(
        {
          test_type: 'REAL_BROWSER_TO_REAL_BACKEND',
          backend_url: BACKEND_URL,
          profile: 'test (H2 in-memory)',
          status: 'PASS',
          verified_endpoints: [
            '/admin/fraud-network/summary (200)',
            '/admin/fraud-network/graph (200)',
            '/admin/fraud-network/clusters (200)',
            '/admin/fraud-network/analytics (200)',
            '/admin/fraud-network/search (200)',
            '/admin/fraud-network/entities/{id}/neighbors (200)',
            '/admin/fraud-network/path (200)',
            '/admin/fraud-network/investigations POST (200)',
            '/admin/fraud-network/investigations/{id}/status PATCH (200)',
            'CUSTOMER RBAC /summary (403)',
          ],
        },
        null,
        2
      )
    )
  })
})
