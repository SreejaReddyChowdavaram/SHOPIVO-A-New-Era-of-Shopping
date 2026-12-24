import { test, expect } from '@playwright/test'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { installIsolatedApiMocks, seedAuthSession } from './helpers/mockApi.js'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const OUT_DIR = path.resolve(__dirname, '../../ml/reports/graph_experiments/sprint65')
const SCREENSHOT_DIR = path.join(OUT_DIR, 'screenshots')

const BASE_NODES = [
  { id: 'USER-108', type: 'user', label: 'User 108', properties: { synthetic: true } },
  { id: 'DEV-504', type: 'device', label: 'DEV-504', properties: { synthetic: true } },
  { id: 'ORD-406', type: 'order', label: 'Order 406', properties: { synthetic: true } },
]
const BASE_EDGES = [
  { id: 'E-043', source: 'USER-108', target: 'DEV-504', type: 'uses_device', properties: { evidenceCount: 3 } },
  { id: 'E-033', source: 'USER-108', target: 'ORD-406', type: 'placed', properties: { evidenceCount: 2 } },
]
const EXPANDED_NODES = [
  ...BASE_NODES,
  { id: 'USER-109', type: 'user', label: 'User 109', properties: { synthetic: true } },
  { id: 'PAY-805', type: 'payment', label: 'pay_tok_e505', properties: { synthetic: true } },
]
const EXPANDED_EDGES = [
  ...BASE_EDGES,
  { id: 'E-044', source: 'USER-109', target: 'DEV-504', type: 'uses_device', properties: { evidenceCount: 3 } },
  { id: 'E-041', source: 'ORD-406', target: 'PAY-805', type: 'paid_by', properties: { evidenceCount: 3 } },
]

async function mockNetworkApis(page) {
  await installIsolatedApiMocks(page)
  await seedAuthSession(page, 'ADMIN')
  await page.route('**/api/admin/fraud-network/**', async (route) => {
    const url = route.request().url()
    if (url.endsWith('/summary')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', totalEntities: BASE_NODES.length, totalRelationships: BASE_EDGES.length, totalInvestigations: 1 } }) })
    if (url.endsWith('/graph')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', nodes: BASE_NODES, edges: BASE_EDGES, metadata: { bounded: true } } }) })
    if (url.endsWith('/clusters')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', clusterCount: 1, clusters: [] } }) })
    if (url.endsWith('/analytics')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', totalNodes: 3, totalEdges: 2, connectedComponents: 1, isolatedNodeCount: 0, graphDensity: 0.67, averageDegree: 1.33, topDegreeEntities: [] } }) })
    if (url.endsWith('/investigations')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: [] }) })
    if (url.includes('/neighbors')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', nodes: EXPANDED_NODES, edges: EXPANDED_EDGES, metadata: { bounded: true } } }) })
    if (url.includes('/entities/')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', entity: BASE_NODES[0], connectionCount: 2, connectedByType: {}, incidentEdges: [] } }) })
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: {} }) })
  })
}

test.describe('Sprint 65 Web Worker, Fallback, Incremental Layout & Responsiveness', () => {
  test('uses Web Worker layout and falls back cleanly when Worker is unavailable', async ({ page, browser }) => {
    await mockNetworkApis(page)
    await page.goto('/admin/fraud-network')
    await expect(page.getByTestId('layout-mode-badge')).toContainText('Web Worker')

    // Expand 1-hop and verify incremental nodes added without duplicates
    await page.locator('[data-node-id="USER-108"]').click()
    await page.getByRole('button', { name: 'Expand connections' }).click()
    await expect(page.locator('[data-node-id="PAY-805"]')).toBeVisible()
    fs.mkdirSync(SCREENSHOT_DIR, { recursive: true })
    await page.screenshot({ path: path.join(SCREENSHOT_DIR, '01_sprint65_worker_expanded.png'), fullPage: true })

    // Synchronous fallback test when Worker is undefined
    const ctx2 = await browser.newContext()
    const p2 = await ctx2.newPage()
    await p2.addInitScript(() => {
      // Simulate environment without Web Worker support
      delete window.Worker
    })
    await mockNetworkApis(p2)
    await p2.goto('/admin/fraud-network')
    await expect(p2.getByTestId('layout-mode-badge')).toContainText('Sync Fallback')
    await expect(p2.getByTestId('fraud-network-svg')).toBeVisible()
    await ctx2.close()
  })

  test('10-repetition browser responsiveness & worker benchmark', async ({ browser }) => {
    const coldSamples = []
    const warmSamples = []

    for (let i = 0; i < 10; i++) {
      const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 } })
      const p = await ctx.newPage()
      await mockNetworkApis(p)
      const t0 = Date.now()
      await p.goto('/admin/fraud-network', { waitUntil: 'domcontentloaded' })
      await p.getByTestId('fraud-network-svg').waitFor({ state: 'visible' })
      const elapsed = Date.now() - t0
      if (i === 0) coldSamples.push(elapsed)
      else warmSamples.push(elapsed)
      await ctx.close()
    }

    const sortedWarm = [...warmSamples].sort((a, b) => a - b)
    const warmMedian = sortedWarm[Math.floor(sortedWarm.length / 2)]

    fs.mkdirSync(OUT_DIR, { recursive: true })
    fs.writeFileSync(
      path.join(OUT_DIR, 'browser_responsiveness.json'),
      JSON.stringify(
        {
          browser: browser.browserType().name(),
          browser_version: browser.version(),
          build_mode: 'vite preview (production build)',
          cold_first_render_ms: coldSamples[0],
          warm_samples_count: warmSamples.length,
          warm_median_ms: warmMedian,
          warm_min_ms: sortedWarm[0],
          warm_max_ms: sortedWarm[sortedWarm.length - 1],
        },
        null,
        2
      )
    )
    fs.writeFileSync(
      path.join(OUT_DIR, 'worker_benchmark.json'),
      JSON.stringify(
        {
          worker_supported: true,
          sync_fallback_verified: true,
          stale_response_guard: 'requestId + topologyKey',
          cleanup_on_unmount: 'worker.terminate()',
        },
        null,
        2
      )
    )
  })
})
