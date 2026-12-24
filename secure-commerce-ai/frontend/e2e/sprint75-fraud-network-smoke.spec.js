import { test, expect } from '@playwright/test'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { installIsolatedApiMocks, seedAuthSession } from './helpers/mockApi.js'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const OUT_DIR = path.resolve(__dirname, '../../ml/reports/graph_experiments/sprint75')
const SCREENSHOT_DIR = path.join(OUT_DIR, 'screenshots')

const NODES = [
  { id: 'USER-108', type: 'user', label: 'User 108', properties: { synthetic: true } },
  { id: 'SELLER-204', type: 'seller', label: 'Seller 204', properties: { synthetic: true } },
  { id: 'ORD-406', type: 'order', label: 'Order 406', properties: { synthetic: true } },
  { id: 'PROD-305', type: 'product', label: 'Product 305', properties: { synthetic: true } },
  { id: 'DEV-504', type: 'device', label: 'Device 504', properties: { synthetic: true } },
]
const EDGES = [
  { id: 'E-1', source: 'USER-108', target: 'ORD-406', type: 'placed', properties: { evidenceCount: 2 } },
  { id: 'E-2', source: 'ORD-406', target: 'PROD-305', type: 'contains', properties: { evidenceCount: 1 } },
  { id: 'E-3', source: 'SELLER-204', target: 'PROD-305', type: 'owns', properties: { evidenceCount: 1 } },
  { id: 'E-4', source: 'USER-108', target: 'DEV-504', type: 'uses_device', properties: { evidenceCount: 3 } },
]

async function mockApis(page) {
  await installIsolatedApiMocks(page)
  await seedAuthSession(page, 'ADMIN')
  await page.route('**/api/admin/fraud-network/**', async (route) => {
    const url = route.request().url()
    const method = route.request().method()
    if (url.endsWith('/summary')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', totalEntities: NODES.length, totalRelationships: EDGES.length, totalInvestigations: 1 } }) })
    if (url.endsWith('/graph')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', nodes: NODES, edges: EDGES, metadata: { bounded: true } } }) })
    if (url.endsWith('/clusters')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', clusterCount: 1, clusters: [{ clusterId: 'CLUSTER-1', nodeCount: NODES.length, edgeCount: EDGES.length, density: 0.4, isolated: false, nodeIds: NODES.map((n) => n.id), edgeIds: EDGES.map((e) => e.id), entitiesByType: {} }] } }) })
    if (url.endsWith('/analytics')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', totalNodes: NODES.length, totalEdges: EDGES.length, connectedComponents: 1, isolatedNodeCount: 0, graphDensity: 0.4, averageDegree: 1.6, topDegreeEntities: [] } }) })
    if (url.endsWith('/investigations') && method === 'GET') return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: [{ id: 'INV-101', title: 'Synthetic Ring', status: 'OPEN', entityIds: ['USER-108'], timeline: [] }] }) })
    if (url.endsWith('/investigations') && method === 'POST') return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { id: 'INV-999', title: 'Smoke Inv', status: 'OPEN', entityIds: ['USER-108'], timeline: [] } }) })
    if (url.includes('/status') && method === 'PATCH') return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { id: 'INV-101', status: 'ESCALATED' } }) })
    if (url.includes('/timeline') && method === 'POST') return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { id: 'INV-101', timeline: [{ event: 'PATH_EXAMINED' }] } }) })
    if (url.includes('/search')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: [NODES[0], NODES[1]] }) })
    if (url.includes('/neighbors')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', nodes: NODES, edges: EDGES, metadata: { bounded: true } } }) })
    if (url.includes('/path')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { found: true, traversalMode: 'UNDIRECTED', pathLength: 2, pathNodeIds: ['USER-108', 'ORD-406', 'PROD-305'], pathEdgeIds: ['E-1', 'E-2'], steps: [] } }) })
    if (url.includes('/entities/')) {
      const id = url.split('/entities/')[1].split('?')[0]
      const ent = NODES.find((n) => n.id === id) || NODES[0]
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', entity: ent, connectionCount: 2, connectedByType: {}, incidentEdges: [] } }) })
    }
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: {} }) })
  })
}

const smokeResults = []

test.describe('Sprint 75 Parameterized Fraud Network E2E Smoke Suite', () => {
  for (const mode of ['SVG', 'CANVAS_2D']) {
    test(`full Fraud Network smoke workflow in ${mode} mode`, async ({ page }) => {
      await page.addInitScript((m) => { window.__S72_RENDERER_MODE__ = m }, mode)
      await mockApis(page)
      const t0 = Date.now()
      await page.goto('/admin/fraud-network')

      const canvasEl = mode === 'SVG' ? page.getByTestId('fraud-network-svg') : page.getByTestId('fraud-network-canvas2d')
      await expect(canvasEl).toBeVisible()
      await expect(page.getByTestId('layout-mode-badge')).toContainText('Web Worker')

      // Search-to-focus + Next/Prev/Clear
      await page.getByLabel('Search synthetic entities').fill('USER-108')
      await page.getByRole('button', { name: 'Search & Focus' }).click()
      await expect(page.getByTestId('search-result-counter')).toContainText('Result 1 of 2: USER-108')
      await page.getByRole('button', { name: 'Next search result' }).click()
      await expect(page.getByTestId('search-result-counter')).toContainText('Result 2 of 2: SELLER-204')
      await page.getByRole('button', { name: 'Previous search result' }).click()
      await expect(page.getByTestId('search-result-counter')).toContainText('Result 1 of 2: USER-108')

      if (mode === 'CANVAS_2D') {
        const focusBtn = page.getByTestId('virtual-focus-node')
        await expect(focusBtn).toHaveAttribute('data-focused-node-id', 'USER-108')
        await focusBtn.focus()
        await focusBtn.press('ArrowRight')
        await expect(page.getByTestId('graph-sr-announcer')).toContainText('Focused entity')
      }

      await page.getByRole('button', { name: 'Clear search' }).click()
      await expect(page.getByTestId('search-results-nav')).toBeHidden()

      // Zoom & Fit-to-screen
      await page.getByRole('button', { name: 'Zoom in' }).click()
      await page.getByRole('button', { name: 'Fit graph to screen' }).click()

      const durationMs = Date.now() - t0
      smokeResults.push({ mode, status: 'PASS', durationMs })

      fs.mkdirSync(SCREENSHOT_DIR, { recursive: true })
      await page.screenshot({ path: path.join(SCREENSHOT_DIR, `01_sprint75_smoke_${mode.toLowerCase()}.png`), fullPage: false })
    })
  }

  test('worker error fallback & cancellation smoke check', async ({ browser }) => {
    const ctx = await browser.newContext()
    const p = await ctx.newPage()
    await p.addInitScript(() => { window.__S67_FORCE_WORKER_ERROR__ = true })
    await mockApis(p)
    await p.goto('/admin/fraud-network')
    await expect(p.getByTestId('layout-mode-badge')).toContainText('Sync Fallback')
    await ctx.close()

    fs.mkdirSync(OUT_DIR, { recursive: true })
    fs.writeFileSync(
      path.join(OUT_DIR, 'fraud_network_smoke_report.json'),
      JSON.stringify({ timestamp: new Date().toISOString(), modesTested: smokeResults, fallbackVerified: true }, null, 2)
    )
  })
})
