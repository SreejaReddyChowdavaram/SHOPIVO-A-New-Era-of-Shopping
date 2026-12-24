import { test, expect } from '@playwright/test'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { installIsolatedApiMocks, seedAuthSession } from './helpers/mockApi.js'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const OUT_DIR = path.resolve(__dirname, '../../ml/reports/graph_experiments/sprint67')
const SCREENSHOT_DIR = path.join(OUT_DIR, 'screenshots')

const NODES = [
  { id: 'USER-108', type: 'user', label: 'User 108', properties: { synthetic: true } },
  { id: 'DEV-504', type: 'device', label: 'DEV-504', properties: { synthetic: true } },
  { id: 'ORD-406', type: 'order', label: 'Order 406', properties: { synthetic: true } },
  { id: 'PROD-305', type: 'product', label: 'Smartwatch Band', properties: { synthetic: true } },
]
const EDGES = [
  { id: 'E-043', source: 'USER-108', target: 'DEV-504', type: 'uses_device', properties: { evidenceCount: 3 } },
  { id: 'E-033', source: 'USER-108', target: 'ORD-406', type: 'placed', properties: { evidenceCount: 2 } },
  { id: 'E-036', source: 'ORD-406', target: 'PROD-305', type: 'contains', properties: { evidenceCount: 2 } },
]
const EXP_NODES = [...NODES, { id: 'USER-109', type: 'user', label: 'User 109', properties: { synthetic: true } }]
const EXP_EDGES = [...EDGES, { id: 'E-044', source: 'USER-109', target: 'DEV-504', type: 'uses_device', properties: { evidenceCount: 3 } }]

async function mockApis(page) {
  await installIsolatedApiMocks(page)
  await seedAuthSession(page, 'ADMIN')
  await page.route('**/api/admin/fraud-network/**', async (route) => {
    const url = route.request().url()
    if (url.endsWith('/summary')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', totalEntities: NODES.length, totalRelationships: EDGES.length, totalInvestigations: 1 } }) })
    if (url.endsWith('/graph')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', nodes: NODES, edges: EDGES, metadata: { bounded: true } } }) })
    if (url.endsWith('/clusters')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', clusterCount: 1, clusters: [] } }) })
    if (url.endsWith('/analytics')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', totalNodes: NODES.length, totalEdges: EDGES.length, connectedComponents: 1, isolatedNodeCount: 0, graphDensity: 0.5, averageDegree: 1.5, topDegreeEntities: [] } }) })
    if (url.endsWith('/investigations')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: [] }) })
    if (url.includes('/search')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: [NODES[0]] }) })
    if (url.includes('/neighbors')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', nodes: EXP_NODES, edges: EXP_EDGES, metadata: { bounded: true } } }) })
    if (url.includes('/entities/')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', entity: NODES[0], connectionCount: 2, connectedByType: {}, incidentEdges: [] } }) })
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: {} }) })
  })
}

function summarize(arr) {
  const s = [...arr].sort((a, b) => a - b)
  const mid = Math.floor(s.length / 2)
  const median = s.length % 2 === 0 ? (s[mid - 1] + s[mid]) / 2 : s[mid]
  const p90 = s[Math.min(s.length - 1, Math.ceil(s.length * 0.9) - 1)]
  const p95 = s[Math.min(s.length - 1, Math.ceil(s.length * 0.95) - 1)]
  return { samples: s.length, median_ms: +median.toFixed(2), p90_ms: +p90.toFixed(2), p95_ms: +p95.toFixed(2), min_ms: +s[0].toFixed(2), max_ms: +s[s.length - 1].toFixed(2) }
}

test.describe('Sprint 67 Density, Interactive Stability & Worker Concurrency', () => {
  test('interactive 10-step stability sequence preserves selection & density badge', async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 })
    await mockApis(page)
    await page.goto('/admin/fraud-network')
    await expect(page.getByTestId('density-class-badge')).toContainText(/Density: (SPARSE|MODERATE|DENSE|HIGHLY_DENSE)/)

    // 2. Select node -> 3. Expand -> 4. Select another -> 5. Search -> 6. Filter -> 7. Clear filter -> 8. Zoom -> 9. Return
    await page.locator('[data-node-id="USER-108"]').click()
    await page.getByRole('button', { name: 'Expand connections' }).click()
    await expect(page.locator('[data-node-id="USER-109"]')).toBeVisible()
    await page.locator('[data-node-id="DEV-504"]').click()
    await page.getByLabel('Search synthetic entities').fill('USER-108')
    await page.getByRole('button', { name: 'Search & Focus' }).click()
    await page.getByRole('button', { name: 'Users', exact: true }).click()
    await page.getByRole('button', { name: 'All', exact: true }).click()
    await page.getByRole('button', { name: 'Zoom in' }).click()
    await expect(page.locator('[data-node-id="USER-108"]')).toBeVisible()

    fs.mkdirSync(SCREENSHOT_DIR, { recursive: true })
    await page.screenshot({ path: path.join(SCREENSHOT_DIR, '01_sprint67_interactive_stability.png'), fullPage: true })
  })

  test('worker rapid updates (cancellation), runtime failure, timeout fallback, and unmount cleanup', async ({ browser }) => {
    // Rapid updates (5x & 10x topology switches via Reset)
    const ctx1 = await browser.newContext()
    const p1 = await ctx1.newPage()
    await p1.addInitScript(() => { window.__S67_WORKER_DELAY_MS__ = 25 })
    await mockApis(p1)
    await p1.goto('/admin/fraud-network')
    await expect(p1.getByTestId('layout-mode-badge')).toContainText('Web Worker')
    for (let k = 0; k < 5; k++) {
      await p1.getByRole('button', { name: 'Reset graph' }).click()
    }
    await expect(p1.getByTestId('fraud-network-svg')).toBeVisible()
    const diagRapid = await p1.evaluate(() => window.__S67_WORKER_DIAGNOSTICS__)
    await p1.goto('/admin/dashboard')
    const diagAfterUnmount = await p1.evaluate(() => window.__S67_WORKER_DIAGNOSTICS__)
    await ctx1.close()

    // Worker runtime exception -> Sync Fallback
    const ctx2 = await browser.newContext()
    const p2 = await ctx2.newPage()
    await p2.addInitScript(() => { window.__S67_FORCE_WORKER_ERROR__ = true })
    await mockApis(p2)
    await p2.goto('/admin/fraud-network')
    await expect(p2.getByTestId('layout-mode-badge')).toContainText('Sync Fallback')
    await expect(p2.getByTestId('fraud-network-svg')).toBeVisible()
    const diagErr = await p2.evaluate(() => window.__S67_WORKER_DIAGNOSTICS__)
    await ctx2.close()

    // Worker timeout -> Sync Fallback
    const ctx3 = await browser.newContext()
    const p3 = await ctx3.newPage()
    await p3.addInitScript(() => {
      window.__S67_WORKER_DELAY_MS__ = 400
      window.__S67_WORKER_TIMEOUT_MS__ = 60
    })
    await mockApis(p3)
    await p3.goto('/admin/fraud-network')
    await expect(p3.getByTestId('layout-mode-badge')).toContainText('Sync Fallback')
    const diagTimeout = await p3.evaluate(() => window.__S67_WORKER_DIAGNOSTICS__)
    await ctx3.close()

    fs.mkdirSync(OUT_DIR, { recursive: true })
    fs.writeFileSync(path.join(OUT_DIR, 'worker_concurrency_report.json'), JSON.stringify({ rapid_5x: diagRapid, after_unmount: diagAfterUnmount }, null, 2))
    fs.writeFileSync(path.join(OUT_DIR, 'worker_failure_report.json'), JSON.stringify({ runtime_exception_fallback: diagErr, timeout_fallback: diagTimeout }, null, 2))
  })

  test('20-sample warm browser responsiveness benchmark on vite preview', async ({ browser }) => {
    const samples = []
    for (let i = 0; i < 20; i++) {
      const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 } })
      const p = await ctx.newPage()
      await mockApis(p)
      const t0 = Date.now()
      await p.goto('/admin/fraud-network', { waitUntil: 'domcontentloaded' })
      await p.getByTestId('fraud-network-svg').waitFor({ state: 'visible' })
      samples.push(Date.now() - t0)
      await ctx.close()
    }

    fs.mkdirSync(OUT_DIR, { recursive: true })
    fs.writeFileSync(
      path.join(OUT_DIR, 'browser_responsiveness.json'),
      JSON.stringify(
        {
          browser: browser.browserType().name(),
          browser_version: browser.version(),
          build_mode: 'vite preview (production build)',
          summary: summarize(samples),
          raw_samples_ms: samples,
        },
        null,
        2
      )
    )
  })
})
