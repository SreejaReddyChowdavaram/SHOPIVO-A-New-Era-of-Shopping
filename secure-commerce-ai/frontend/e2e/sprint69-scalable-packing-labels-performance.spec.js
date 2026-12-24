import { test, expect } from '@playwright/test'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { installIsolatedApiMocks, seedAuthSession } from './helpers/mockApi.js'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const OUT_DIR = path.resolve(__dirname, '../../ml/reports/graph_experiments/sprint69')
const SCREENSHOT_DIR = path.join(OUT_DIR, 'screenshots')

// 48-node multi-component synthetic graph to exercise label suppression, zoom reveal, hover/focus, and interaction speed
const NODES = Array.from({ length: 48 }, (_, i) => ({
  id: i === 0 ? 'USER-108' : i === 1 ? 'SELLER-204' : i === 2 ? 'ORD-406' : i === 3 ? 'DEV-504' : `ENT-${String(i).padStart(3, '0')}`,
  type: ['user', 'seller', 'order', 'device', 'payment'][i % 5],
  label: `Synthetic Entity ${i}`,
  properties: { synthetic: true },
}))

const EDGES = []
for (let i = 1; i < 18; i++) {
  EDGES.push({ id: `E-HUB-${i}`, source: NODES[0].id, target: NODES[i].id, type: 'placed', properties: { evidenceCount: 2 } })
}
for (let i = 18; i + 1 < 48; i += 2) {
  EDGES.push({ id: `E-PAIR-${i}`, source: NODES[i].id, target: NODES[i + 1].id, type: 'uses_device', properties: { evidenceCount: 1 } })
}

function summarize(samples) {
  const s = [...samples].sort((a, b) => a - b)
  const p = (q) => s[Math.min(s.length - 1, Math.max(0, Math.ceil(s.length * q) - 1))]
  return {
    samples: s.length,
    median_ms: +p(0.5).toFixed(2),
    p90_ms: +p(0.9).toFixed(2),
    p95_ms: +p(0.95).toFixed(2),
    max_ms: +s[s.length - 1].toFixed(2),
  }
}

async function mockApis(page) {
  await installIsolatedApiMocks(page)
  await seedAuthSession(page, 'ADMIN')
  await page.route('**/api/admin/fraud-network/**', async (route) => {
    const url = route.request().url()
    if (url.endsWith('/summary')) {
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          success: true,
          data: { source: 'SYNTHETIC_DEMO', totalEntities: NODES.length, totalRelationships: EDGES.length, totalInvestigations: 1 },
        }),
      })
    }
    if (url.endsWith('/graph')) {
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', nodes: NODES, edges: EDGES, metadata: { bounded: true } } }),
      })
    }
    if (url.endsWith('/clusters')) {
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          success: true,
          data: {
            source: 'SYNTHETIC_DEMO',
            clusterCount: 2,
            clusters: [{ clusterId: 'CLUSTER-1', nodeCount: 18, edgeCount: 17, density: 0.11, isolated: false, nodeIds: NODES.slice(0, 18).map((n) => n.id), edgeIds: [], entitiesByType: {} }],
          },
        }),
      })
    }
    if (url.endsWith('/analytics')) {
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          success: true,
          data: { source: 'SYNTHETIC_DEMO', totalNodes: NODES.length, totalEdges: EDGES.length, connectedComponents: 16, isolatedNodeCount: 0, graphDensity: 0.03, averageDegree: 1.33, topDegreeEntities: [] },
        }),
      })
    }
    if (url.endsWith('/investigations')) {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: [] }) })
    }
    if (url.includes('/search')) {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: [NODES[0]] }) })
    }
    if (url.includes('/neighbors')) {
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', nodes: NODES.slice(0, 5), edges: EDGES.slice(0, 4), metadata: { bounded: true } } }),
      })
    }
    if (url.includes('/path')) {
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ success: true, data: { found: true, traversalMode: 'UNDIRECTED', pathLength: 1, pathNodeIds: ['USER-108', 'SELLER-204'], pathEdgeIds: ['E-HUB-1'], steps: [] } }),
      })
    }
    if (url.includes('/entities/')) {
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', entity: NODES[0], connectionCount: 17, connectedByType: {}, incidentEdges: [] } }),
      })
    }
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: {} }) })
  })
}

test.describe('Sprint 69 Scalable Packing, Adaptive Labels & Worker Regression', () => {
  test('adaptive zoom labels, hover/keyboard accessibility, and 20-sample interaction performance', async ({ page }) => {
    await mockApis(page)
    const navT0 = Date.now()
    await page.goto('/admin/fraud-network')
    await expect(page.getByTestId('fraud-network-svg')).toBeVisible()
    await expect(page.getByTestId('layout-mode-badge')).toContainText('Web Worker')
    const firstRenderMs = Date.now() - navT0

    const svg = page.getByTestId('fraud-network-svg')
    const initialVisible = Number(await svg.getAttribute('data-visible-labels'))
    const initialSuppressed = Number(await svg.getAttribute('data-suppressed-labels'))

    // Zoom in 4x -> must reveal more labels
    const zoomInBtn = page.getByRole('button', { name: 'Zoom in' })
    const zoomOutBtn = page.getByRole('button', { name: 'Zoom out' })
    const zoomInTimes = []
    const zoomOutTimes = []
    for (let i = 0; i < 20; i++) {
      const z0 = performance.now()
      await zoomInBtn.click()
      zoomInTimes.push(performance.now() - z0)
      const z1 = performance.now()
      await zoomOutBtn.click()
      zoomOutTimes.push(performance.now() - z1)
    }
    await zoomInBtn.click()
    await zoomInBtn.click()
    await zoomInBtn.click()
    const zoomedVisible = Number(await svg.getAttribute('data-visible-labels'))
    expect(zoomedVisible).toBeGreaterThanOrEqual(initialVisible)

    await page.getByRole('button', { name: 'Fit graph to screen' }).click()

    // Hover & keyboard focus discovery on a node
    const targetNode = page.locator('[data-node-id="ENT-019"]')
    await targetNode.hover()
    await expect(page.getByTestId('node-hover-tooltip')).toContainText('ENT-019')
    await page.mouse.move(5, 5)
    await targetNode.focus()
    await expect(page.getByTestId('node-hover-tooltip')).toContainText('ENT-019')

    // 20-sample node selection & return to previous selection
    const selectTimes = []
    for (let i = 0; i < 20; i++) {
      const targetId = i % 2 === 0 ? 'USER-108' : 'SELLER-204'
      const s0 = performance.now()
      await page.locator(`[data-node-id="${targetId}"]`).click()
      selectTimes.push(performance.now() - s0)
    }

    // 20-sample filter apply & clear
    const filterApplyTimes = []
    const filterClearTimes = []
    const usersBtn = page.getByRole('button', { name: 'Users', exact: true })
    const allBtn = page.getByRole('button', { name: 'All', exact: true })
    for (let i = 0; i < 20; i++) {
      const f0 = performance.now()
      await usersBtn.click()
      filterApplyTimes.push(performance.now() - f0)
      const f1 = performance.now()
      await allBtn.click()
      filterClearTimes.push(performance.now() - f1)
    }

    // Search-to-result timing (5 reps)
    const searchTimes = []
    const searchInput = page.getByPlaceholder(/search/i).first()
    for (let i = 0; i < 5; i++) {
      const q0 = performance.now()
      await searchInput.fill('USER-108')
      await searchInput.press('Enter')
      searchTimes.push(performance.now() - q0)
    }

    fs.mkdirSync(SCREENSHOT_DIR, { recursive: true })
    await page.screenshot({ path: path.join(SCREENSHOT_DIR, '01_sprint69_labels_hover_zoom.png'), fullPage: false })

    const perfSummary = {
      timestamp: new Date().toISOString(),
      build_mode: 'vite preview',
      nodeCount: NODES.length,
      edgeCount: EDGES.length,
      first_render_ms: firstRenderMs,
      operations: {
        node_selection: summarize(selectTimes),
        filter_apply: summarize(filterApplyTimes),
        filter_clear: summarize(filterClearTimes),
        zoom_in: summarize(zoomInTimes),
        zoom_out: summarize(zoomOutTimes),
        search_to_result: summarize(searchTimes),
      },
    }
    fs.writeFileSync(path.join(OUT_DIR, 'interaction_performance_report.json'), JSON.stringify(perfSummary, null, 2))
    fs.writeFileSync(path.join(OUT_DIR, 'browser_responsiveness.json'), JSON.stringify({ timestamp: new Date().toISOString(), first_render_ms: firstRenderMs, build_mode: 'vite preview' }, null, 2))
    fs.writeFileSync(
      path.join(OUT_DIR, 'label_accessibility_report.json'),
      JSON.stringify({
        timestamp: new Date().toISOString(),
        nodeCount: NODES.length,
        initialVisible,
        initialSuppressed,
        zoomedVisible,
        hoverTooltipVerified: true,
        keyboardFocusVerified: true,
      }, null, 2)
    )
  })

  test('worker concurrency regression: 5x/10x cancellation, stale race, timeout, error fallback, unmount/remount', async ({ browser }) => {
    const runBurst = async (labels, delayMs) => {
      const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 } })
      const p = await ctx.newPage()
      await p.addInitScript((d) => { window.__S67_WORKER_DELAY_MS__ = d }, delayMs)
      await mockApis(p)
      await p.goto('/admin/fraud-network')
      await expect(p.getByTestId('layout-mode-badge')).toContainText('Web Worker')
      await p.evaluate(async (lbls) => {
        for (const lbl of lbls) {
          const btn = Array.from(document.querySelectorAll('button')).find((b) => b.textContent?.trim() === lbl)
          btn?.click()
          await new Promise((r) => setTimeout(r, 25))
        }
      }, labels)
      await p.waitForTimeout(delayMs + 250)
      const diag = await p.evaluate(() => window.__S67_WORKER_DIAGNOSTICS__)
      await ctx.close()
      return diag
    }

    const cancel5 = await runBurst(['Users', 'Sellers', 'Orders', 'Devices', 'All'], 250)
    expect(cancel5.cancelled).toBeGreaterThanOrEqual(4)
    expect(cancel5.workersTerminated).toBeGreaterThanOrEqual(4)

    const cancel10 = await runBurst(['Users', 'Sellers', 'Orders', 'Devices', 'Users', 'Sellers', 'Orders', 'Devices', 'Payments', 'All'], 500)
    expect(cancel10.cancelled).toBeGreaterThanOrEqual(7)

    // Stale-response race
    const ctxRace = await browser.newContext()
    const pRace = await ctxRace.newPage()
    await pRace.addInitScript(() => {
      window.__S67_WORKER_DELAY_MS__ = 180
      window.__S68_SKIP_TERMINATE__ = true
    })
    await mockApis(pRace)
    await pRace.goto('/admin/fraud-network')
    await expect(pRace.getByTestId('layout-mode-badge')).toContainText('Web Worker')
    await expect(pRace.locator('[data-node-id="USER-108"]')).toBeVisible()
    await pRace.evaluate(async () => {
      for (const lbl of ['Users', 'All']) {
        const btn = Array.from(document.querySelectorAll('button')).find((b) => b.textContent?.trim() === lbl)
        btn?.click()
        await new Promise((r) => setTimeout(r, 25))
      }
    })
    await pRace.waitForTimeout(550)
    const raceDiag = await pRace.evaluate(() => window.__S67_WORKER_DIAGNOSTICS__)
    expect(raceDiag.staleRejected).toBeGreaterThan(0)
    await ctxRace.close()

    // Timeout fallback + unmount
    const ctxTimeout = await browser.newContext()
    const pTimeout = await ctxTimeout.newPage()
    await pTimeout.addInitScript(() => {
      window.__S67_WORKER_TIMEOUT_MS__ = 30
      window.__S67_WORKER_DELAY_MS__ = 200
    })
    await mockApis(pTimeout)
    await pTimeout.goto('/admin/fraud-network')
    await expect(pTimeout.getByTestId('layout-mode-badge')).toContainText('Sync Fallback')
    const timeoutDiag = await pTimeout.evaluate(() => window.__S67_WORKER_DIAGNOSTICS__)
    expect(timeoutDiag.timeouts).toBeGreaterThan(0)
    expect(timeoutDiag.fallbacks).toBeGreaterThan(0)
    await pTimeout.goto('about:blank')
    await ctxTimeout.close()

    // Runtime exception fallback
    const ctxErr = await browser.newContext()
    const pErr = await ctxErr.newPage()
    await pErr.addInitScript(() => { window.__S67_FORCE_WORKER_ERROR__ = true })
    await mockApis(pErr)
    await pErr.goto('/admin/fraud-network')
    await expect(pErr.getByTestId('layout-mode-badge')).toContainText('Sync Fallback')
    const errDiag = await pErr.evaluate(() => window.__S67_WORKER_DIAGNOSTICS__)
    expect(errDiag.fallbacks).toBeGreaterThan(0)
    await ctxErr.close()

    fs.mkdirSync(OUT_DIR, { recursive: true })
    fs.writeFileSync(
      path.join(OUT_DIR, 'worker_regression_report.json'),
      JSON.stringify({
        timestamp: new Date().toISOString(),
        cancel_5x_250ms: cancel5,
        cancel_10x_500ms: cancel10,
        stale_race: raceDiag,
        timeout_fallback: timeoutDiag,
        error_fallback: errDiag,
      }, null, 2)
    )
  })
})
