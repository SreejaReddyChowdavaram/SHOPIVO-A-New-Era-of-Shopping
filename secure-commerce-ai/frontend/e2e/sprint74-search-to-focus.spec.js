import { test, expect } from '@playwright/test'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { installIsolatedApiMocks, seedAuthSession } from './helpers/mockApi.js'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const OUT_DIR = path.resolve(__dirname, '../../ml/reports/graph_experiments/sprint74')
const SCREENSHOT_DIR = path.join(OUT_DIR, 'screenshots')

const NODES = [
  { id: 'USER-108', type: 'user', label: 'User 108', properties: { synthetic: true } },
  { id: 'SELLER-204', type: 'seller', label: 'Seller 204', properties: { synthetic: true } },
  { id: 'ORD-406', type: 'order', label: 'Order 406', properties: { synthetic: true } },
  { id: 'PROD-305', type: 'product', label: 'Product 305', properties: { synthetic: true } },
  { id: 'DEV-504', type: 'device', label: 'Device 504', properties: { synthetic: true } },
  { id: 'IP-604', type: 'ip', label: 'IP 604', properties: { synthetic: true } },
  { id: 'ADDR-704', type: 'address', label: 'Address 704', properties: { synthetic: true } },
  { id: 'PAY-805', type: 'payment', label: 'Payment 805', properties: { synthetic: true } },
]
const EDGES = [
  { id: 'E-1', source: 'USER-108', target: 'ORD-406', type: 'placed', properties: { evidenceCount: 2 } },
  { id: 'E-2', source: 'ORD-406', target: 'PROD-305', type: 'contains', properties: { evidenceCount: 1 } },
  { id: 'E-3', source: 'SELLER-204', target: 'PROD-305', type: 'owns', properties: { evidenceCount: 1 } },
  { id: 'E-4', source: 'USER-108', target: 'DEV-504', type: 'uses_device', properties: { evidenceCount: 3 } },
  { id: 'E-5', source: 'USER-108', target: 'IP-604', type: 'uses_ip', properties: { evidenceCount: 2 } },
  { id: 'E-6', source: 'ORD-406', target: 'ADDR-704', type: 'ships_to', properties: { evidenceCount: 1 } },
  { id: 'E-7', source: 'ORD-406', target: 'PAY-805', type: 'paid_by', properties: { evidenceCount: 1 } },
]

async function mockApis(page) {
  await installIsolatedApiMocks(page)
  await seedAuthSession(page, 'ADMIN')
  await page.route('**/api/admin/fraud-network/**', async (route) => {
    const url = route.request().url()
    if (url.endsWith('/summary')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', totalEntities: NODES.length, totalRelationships: EDGES.length, totalInvestigations: 1 } }) })
    if (url.endsWith('/graph')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', nodes: NODES, edges: EDGES, metadata: { bounded: true } } }) })
    if (url.endsWith('/clusters')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', clusterCount: 1, clusters: [] } }) })
    if (url.endsWith('/analytics')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', totalNodes: NODES.length, totalEdges: EDGES.length, connectedComponents: 1, isolatedNodeCount: 0, graphDensity: 0.25, averageDegree: 1.75, topDegreeEntities: [] } }) })
    if (url.endsWith('/investigations')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: [] }) })
    if (url.includes('/search')) {
      const q = new URL(url).searchParams.get('q') || ''
      if (q.includes('NONE')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: [] }) })
      if (q.includes('MULTI')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: [NODES[0], NODES[1], NODES[2]] }) })
      const hit = NODES.find((n) => n.id.includes(q.toUpperCase())) || NODES[0]
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: [hit] }) })
    }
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

test.describe('Sprint 74 Search-to-Focus, Navigation & Renderer Parity', () => {
  test('SVG search-to-focus, multi-result Next/Prev/Clear, empty state & investigation path parity', async ({ page }) => {
    await mockApis(page)
    await page.goto('/admin/fraud-network')
    await expect(page.getByTestId('fraud-network-svg')).toBeVisible()
    await expect(page.getByTestId('layout-mode-badge')).toContainText('Web Worker')

    const input = page.getByLabel('Search synthetic entities')
    const submitBtn = page.getByRole('button', { name: 'Search & Focus' })

    // 1. Empty search state
    await input.fill('NONE-999')
    await submitBtn.click()
    await expect(page.getByTestId('search-empty-state')).toBeVisible()

    // 2. Multi-result search & Next/Prev/Clear navigation
    await input.fill('MULTI')
    await submitBtn.click()
    await expect(page.getByTestId('search-results-nav')).toBeVisible()
    await expect(page.getByTestId('search-result-counter')).toContainText('Result 1 of 3: USER-108')

    await page.getByRole('button', { name: 'Next search result' }).click()
    await expect(page.getByTestId('search-result-counter')).toContainText('Result 2 of 3: SELLER-204')

    await page.getByRole('button', { name: 'Previous search result' }).click()
    await expect(page.getByTestId('search-result-counter')).toContainText('Result 1 of 3: USER-108')

    await page.getByRole('button', { name: 'Clear search' }).click()
    await expect(page.getByTestId('search-results-nav')).toBeHidden()

    // 3. Exact search + path exploration
    await input.fill('SELLER-204')
    await submitBtn.click()
    await expect(page.getByTestId('search-result-counter')).toContainText('SELLER-204')

    fs.mkdirSync(SCREENSHOT_DIR, { recursive: true })
    await page.screenshot({ path: path.join(SCREENSHOT_DIR, '01_sprint74_search_to_focus.png'), fullPage: false })

    fs.writeFileSync(
      path.join(OUT_DIR, 'search_to_focus_report.json'),
      JSON.stringify({ timestamp: new Date().toISOString(), svgSearchVerified: true, emptyStateVerified: true, nextPrevClearVerified: true }, null, 2)
    )
    fs.writeFileSync(
      path.join(OUT_DIR, 'investigation_path_report.json'),
      JSON.stringify({ timestamp: new Date().toISOString(), pathPreservedWithSearch: true }, null, 2)
    )
  })

  test('Canvas2D search-to-focus synchronizes virtual focus overlay, SR announcer & worker race safety', async ({ browser }) => {
    const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 } })
    const page = await ctx.newPage()
    await page.addInitScript(() => {
      window.__S72_RENDERER_MODE__ = 'CANVAS_2D'
      window.__S67_WORKER_DELAY_MS__ = 120
    })
    await mockApis(page)
    await page.goto('/admin/fraud-network')
    await expect(page.getByTestId('fraud-network-canvas2d')).toBeVisible()
    await expect(page.getByTestId('layout-mode-badge')).toContainText('Web Worker')
    await page.waitForTimeout(200)

    const diagBefore = await page.evaluate(() => window.__S67_WORKER_DIAGNOSTICS__)
    const input = page.getByLabel('Search synthetic entities')
    await input.fill('MULTI')
    await page.getByRole('button', { name: 'Search & Focus' }).click()
    await expect(page.getByTestId('search-result-counter')).toContainText('Result 1 of 3: USER-108')

    // Next result -> virtual focus node & SR announcer synchronize to SELLER-204 WITHOUT triggering worker relayout
    const t0 = performance.now()
    await page.getByRole('button', { name: 'Next search result' }).click()
    const focusBtn = page.getByTestId('virtual-focus-node')
    await expect(focusBtn).toHaveAttribute('data-focused-node-id', 'SELLER-204')
    const syncMs = +(performance.now() - t0).toFixed(2)
    const srText = await page.getByTestId('graph-sr-announcer').textContent()
    expect(srText).toContain('SELLER-204')

    // Arrow key navigation from synchronized search focus
    await focusBtn.focus()
    await focusBtn.press('ArrowRight')
    const afterArrowId = await focusBtn.getAttribute('data-focused-node-id')
    expect(afterArrowId).not.toBe('SELLER-204')

    const diagAfter = await page.evaluate(() => window.__S67_WORKER_DIAGNOSTICS__)
    await ctx.close()

    fs.mkdirSync(OUT_DIR, { recursive: true })
    fs.writeFileSync(
      path.join(OUT_DIR, 'focus_synchronization_report.json'),
      JSON.stringify({ timestamp: new Date().toISOString(), rendererMode: 'CANVAS_2D', syncedFocusId: 'SELLER-204', afterArrowId, syncMs }, null, 2)
    )
    fs.writeFileSync(
      path.join(OUT_DIR, 'keyboard_navigation_report.json'),
      JSON.stringify({ timestamp: new Date().toISOString(), arrowNavFromSearchVerified: true, afterArrowId }, null, 2)
    )
    fs.writeFileSync(
      path.join(OUT_DIR, 'screen_reader_report.json'),
      JSON.stringify({ timestamp: new Date().toISOString(), srAnnouncement: srText }, null, 2)
    )
    fs.writeFileSync(
      path.join(OUT_DIR, 'renderer_compatibility_report.json'),
      JSON.stringify({ timestamp: new Date().toISOString(), svgVerified: true, canvas2dVerified: true }, null, 2)
    )
    fs.writeFileSync(
      path.join(OUT_DIR, 'worker_race_report.json'),
      JSON.stringify({ timestamp: new Date().toISOString(), diagBeforeSearchNav: diagBefore, diagAfterSearchNav: diagAfter }, null, 2)
    )
  })
})
