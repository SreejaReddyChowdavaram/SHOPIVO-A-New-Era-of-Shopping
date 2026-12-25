import { test, expect } from '@playwright/test'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { installIsolatedApiMocks, seedAuthSession } from './helpers/mockApi.js'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const OUT_DIR = path.resolve(__dirname, '../../ml/reports/graph_experiments/sprint68')
const SCREENSHOT_DIR = path.join(OUT_DIR, 'screenshots')

const NODES = [
  { id: 'USER-108', type: 'user', label: 'User 108', properties: { synthetic: true } },
  { id: 'SELLER-204', type: 'seller', label: 'Seller 204', properties: { synthetic: true } },
  { id: 'ORD-406', type: 'order', label: 'Order 406', properties: { synthetic: true } },
  { id: 'DEV-504', type: 'device', label: 'DEV-504', properties: { synthetic: true } },
]
const EDGES = [
  { id: 'E-043', source: 'USER-108', target: 'DEV-504', type: 'uses_device', properties: { evidenceCount: 3 } },
  { id: 'E-033', source: 'USER-108', target: 'ORD-406', type: 'placed', properties: { evidenceCount: 2 } },
]

async function mockApis(page) {
  await installIsolatedApiMocks(page)
  await seedAuthSession(page, 'ADMIN')
  await page.route('**/api/admin/fraud-network/**', async (route) => {
    const url = route.request().url()
    if (url.endsWith('/summary')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', totalEntities: NODES.length, totalRelationships: EDGES.length, totalInvestigations: 1 } }) })
    if (url.endsWith('/graph')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', nodes: NODES, edges: EDGES, metadata: { bounded: true } } }) })
    if (url.endsWith('/clusters')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', clusterCount: 2, clusters: [] } }) })
    if (url.endsWith('/analytics')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', totalNodes: NODES.length, totalEdges: EDGES.length, connectedComponents: 2, isolatedNodeCount: 1, graphDensity: 0.33, averageDegree: 1.0, topDegreeEntities: [] } }) })
    if (url.endsWith('/investigations')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: [] }) })
    if (url.includes('/search')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: [NODES[0]] }) })
    if (url.includes('/neighbors')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', nodes: NODES, edges: EDGES, metadata: { bounded: true } } }) })
    if (url.includes('/entities/')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', entity: NODES[0], connectionCount: 2, connectedByType: {}, incidentEdges: [] } }) })
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: {} }) })
  })
}

test.describe('Sprint 68 Active Worker Cancellation, Stale Race & Visual Stability', () => {
  test('proves active worker cancellation (cancelled > 0) and stale-response rejection (staleRejected > 0)', async ({ browser }) => {
    // 1. Active cancellation via programmatic rapid 1-5ms filter bursts with 250ms worker delay
    const ctxCancel = await browser.newContext({ viewport: { width: 1440, height: 900 } })
    const p1 = await ctxCancel.newPage()
    await p1.addInitScript(() => { window.__S67_WORKER_DELAY_MS__ = 250 })
    await mockApis(p1)
    await p1.goto('/admin/fraud-network')
    await expect(p1.getByTestId('layout-mode-badge')).toContainText('Web Worker')

    // Trigger 5 rapid topology switches spaced by 25ms so React commits each render while worker (250ms delay) is in-flight
    await p1.evaluate(async () => {
      const labels = ['Users', 'Sellers', 'Orders', 'Devices', 'All']
      for (const lbl of labels) {
        const btn = Array.from(document.querySelectorAll('button')).find((b) => b.textContent?.trim() === lbl)
        btn?.click()
        await new Promise((r) => setTimeout(r, 25))
      }
    })
    await expect(p1.locator('[data-node-id="USER-108"]')).toBeVisible()
    await expect(p1.locator('[data-node-id="SELLER-204"]')).toBeVisible()
    await p1.waitForTimeout(400)
    const cancelDiag = await p1.evaluate(() => window.__S67_WORKER_DIAGNOSTICS__)
    expect(cancelDiag.cancelled).toBeGreaterThan(0)
    expect(cancelDiag.workersTerminated).toBeGreaterThan(0)
    await ctxCancel.close()

    // 2. Stale-response rejection when termination is skipped so older delayed worker finishes late
    const ctxRace = await browser.newContext({ viewport: { width: 1440, height: 900 } })
    const p2 = await ctxRace.newPage()
    await p2.addInitScript(() => {
      window.__S67_WORKER_DELAY_MS__ = 180
      window.__S68_SKIP_TERMINATE__ = true
    })
    await mockApis(p2)
    await p2.goto('/admin/fraud-network')
    await expect(p2.getByTestId('layout-mode-badge')).toContainText('Web Worker')
    await p2.evaluate(async () => {
      const labels = ['Users', 'All']
      for (const lbl of labels) {
        const btn = Array.from(document.querySelectorAll('button')).find((b) => b.textContent?.trim() === lbl)
        btn?.click()
        await new Promise((r) => setTimeout(r, 25))
      }
    })
    await p2.waitForTimeout(600)
    const raceDiag = await p2.evaluate(() => window.__S67_WORKER_DIAGNOSTICS__)
    expect(raceDiag.staleRejected).toBeGreaterThan(0)
    await expect(p2.locator('[data-node-id="USER-108"]')).toBeVisible()
    await expect(p2.locator('[data-node-id="SELLER-204"]')).toBeVisible()
    await ctxRace.close()

    fs.mkdirSync(OUT_DIR, { recursive: true })
    fs.writeFileSync(path.join(OUT_DIR, 'worker_cancellation_report.json'), JSON.stringify(cancelDiag, null, 2))
    fs.writeFileSync(path.join(OUT_DIR, 'worker_race_report.json'), JSON.stringify(raceDiag, null, 2))
  })

  test('interactive 12-step visual stability flow & screenshot capture', async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 })
    await mockApis(page)
    const t0 = Date.now()
    await page.goto('/admin/fraud-network')
    await expect(page.getByTestId('fraud-network-svg')).toBeVisible()
    const firstRenderMs = Date.now() - t0

    await page.locator('[data-node-id="USER-108"]').click()
    await page.getByLabel('Search synthetic entities').fill('USER-108')
    await page.getByRole('button', { name: 'Search & Focus' }).click()
    await page.getByRole('button', { name: 'Expand connections' }).click()
    await page.getByRole('button', { name: 'Zoom in' }).click()
    await page.getByRole('button', { name: 'Zoom out' }).click()
    await page.getByRole('button', { name: 'Users', exact: true }).click()
    await page.getByRole('button', { name: 'All', exact: true }).click()
    await page.locator('[data-node-id="DEV-504"]').click()
    await page.locator('[data-node-id="USER-108"]').click()
    await expect(page.locator('[data-node-id="USER-108"]')).toBeVisible()

    fs.mkdirSync(SCREENSHOT_DIR, { recursive: true })
    await page.screenshot({ path: path.join(SCREENSHOT_DIR, '01_sprint68_component_labels.png'), fullPage: true })
    fs.writeFileSync(path.join(OUT_DIR, 'browser_responsiveness.json'), JSON.stringify({ first_render_ms: firstRenderMs, build_mode: 'vite preview' }, null, 2))
  })
})
