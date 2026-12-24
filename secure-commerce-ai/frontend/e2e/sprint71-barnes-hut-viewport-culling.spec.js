import { test, expect } from '@playwright/test'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { installIsolatedApiMocks, seedAuthSession } from './helpers/mockApi.js'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const OUT_DIR = path.resolve(__dirname, '../../ml/reports/graph_experiments/sprint71')
const SCREENSHOT_DIR = path.join(OUT_DIR, 'screenshots')

// 140-node multi-component synthetic graph for viewport culling, overscan, selection retention & worker testing
const NODES = Array.from({ length: 140 }, (_, i) => ({
  id: i === 0 ? 'USER-108' : i === 1 ? 'SELLER-204' : i === 2 ? 'ORD-406' : `ENT-${String(i).padStart(3, '0')}`,
  type: ['user', 'seller', 'order', 'device', 'payment'][i % 5],
  label: `Entity ${i}`,
  properties: { synthetic: true },
}))

const EDGES = []
for (let i = 1; i < 20; i++) {
  EDGES.push({ id: `E-HUB-${i}`, source: NODES[0].id, target: NODES[i].id, type: 'placed', properties: { evidenceCount: 2 } })
}
for (let i = 20; i + 3 < 140; i += 4) {
  EDGES.push({ id: `E-C1-${i}`, source: NODES[i].id, target: NODES[i + 1].id, type: 'uses_device', properties: { evidenceCount: 1 } })
  EDGES.push({ id: `E-C2-${i}`, source: NODES[i + 1].id, target: NODES[i + 2].id, type: 'paid_by', properties: { evidenceCount: 1 } })
  EDGES.push({ id: `E-C3-${i}`, source: NODES[i + 2].id, target: NODES[i + 3].id, type: 'placed', properties: { evidenceCount: 1 } })
}

async function mockApis(page) {
  await installIsolatedApiMocks(page)
  await seedAuthSession(page, 'ADMIN')
  await page.route('**/api/admin/fraud-network/**', async (route) => {
    const url = route.request().url()
    if (url.endsWith('/summary')) {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', totalEntities: NODES.length, totalRelationships: EDGES.length, totalInvestigations: 1 } }) })
    }
    if (url.endsWith('/graph')) {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', nodes: NODES, edges: EDGES, metadata: { bounded: true } } }) })
    }
    if (url.endsWith('/clusters')) {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', clusterCount: 1, clusters: [] } }) })
    }
    if (url.endsWith('/analytics')) {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', totalNodes: NODES.length, totalEdges: EDGES.length, connectedComponents: 31, isolatedNodeCount: 0, graphDensity: 0.01, averageDegree: 1.5, topDegreeEntities: [] } }) })
    }
    if (url.endsWith('/investigations')) {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: [] }) })
    }
    if (url.includes('/search')) {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: [NODES[0]] }) })
    }
    if (url.includes('/entities/')) {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', entity: NODES[0], connectionCount: 19, connectedByType: {}, incidentEdges: [] } }) })
    }
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: {} }) })
  })
}

test.describe('Sprint 71 Barnes-Hut, Viewport Culling & Worker Reliability', () => {
  test('viewport-culled SVG rendering, overscan, selection retention & fit-to-screen', async ({ page }) => {
    await mockApis(page)
    const navT0 = Date.now()
    await page.goto('/admin/fraud-network')
    const svg = page.getByTestId('fraud-network-svg')
    await expect(svg).toBeVisible()
    await expect(page.getByTestId('layout-mode-badge')).toContainText('Web Worker')
    const firstRenderMs = Date.now() - navT0

    await page.waitForTimeout(300)
    const totalNodes = Number(await svg.getAttribute('data-total-nodes'))
    const totalEdges = Number(await svg.getAttribute('data-total-edges'))
    const initialRenderedNodes = Number(await svg.getAttribute('data-rendered-nodes'))
    const initialRenderedEdges = Number(await svg.getAttribute('data-rendered-edges'))
    expect(totalNodes).toBe(140)
    expect(initialRenderedNodes).toBeLessThan(totalNodes)

    // Zoom in 3x -> rendered count shrinks further while selected node stays visible
    const zoomInBtn = page.getByRole('button', { name: 'Zoom in' })
    for (let i = 0; i < 3; i++) await zoomInBtn.click()
    const zoomedRenderedNodes = Number(await svg.getAttribute('data-rendered-nodes'))
    const zoomedRenderedEdges = Number(await svg.getAttribute('data-rendered-edges'))
    expect(zoomedRenderedNodes).toBeLessThanOrEqual(initialRenderedNodes)

    // Select USER-108 and pan away -> USER-108 must remain rendered & accessible
    await page.locator('[data-node-id="USER-108"]').click()
    const box = await svg.boundingBox()
    await page.mouse.move(box.x + 200, box.y + 200)
    await page.mouse.down()
    await page.mouse.move(box.x + 650, box.y + 450)
    await page.mouse.up()
    await expect(page.locator('[data-node-id="USER-108"]')).toBeVisible()

    // Fit-to-screen brings all nodes back into view
    const fitT0 = performance.now()
    await page.getByRole('button', { name: 'Fit graph to screen' }).click()
    const fitMs = +(performance.now() - fitT0).toFixed(2)
    const fitRenderedNodes = Number(await svg.getAttribute('data-rendered-nodes'))
    expect(fitRenderedNodes).toBe(140)

    fs.mkdirSync(SCREENSHOT_DIR, { recursive: true })
    await page.screenshot({ path: path.join(SCREENSHOT_DIR, '01_sprint71_culling_and_fit.png'), fullPage: false })

    fs.writeFileSync(
      path.join(OUT_DIR, 'viewport_culling_report.json'),
      JSON.stringify({
        timestamp: new Date().toISOString(),
        totalNodes,
        totalEdges,
        initialRenderedNodes,
        initialRenderedEdges,
        zoomedRenderedNodes,
        zoomedRenderedEdges,
        fitRenderedNodes,
        selectedRetainedDuringPan: true,
        overscanRatio: 0.2,
      }, null, 2)
    )
    fs.writeFileSync(
      path.join(OUT_DIR, 'visible_node_edge_report.json'),
      JSON.stringify({ timestamp: new Date().toISOString(), totalNodes, totalEdges, zoomedRenderedNodes, zoomedRenderedEdges, fitRenderedNodes }, null, 2)
    )
    fs.writeFileSync(
      path.join(OUT_DIR, 'browser_rendering_performance.json'),
      JSON.stringify({ timestamp: new Date().toISOString(), build_mode: 'vite preview (mocked API)', first_render_ms: firstRenderMs, fit_to_screen_ms: fitMs }, null, 2)
    )
  })

  test('worker concurrency regression: 5x/10x/20x cancellation, stale race, timeout, error fallback & unmount', async ({ browser }) => {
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
          await new Promise((r) => setTimeout(r, 20))
        }
      }, labels)
      await p.waitForTimeout(delayMs + 250)
      const diag = await p.evaluate(() => window.__S67_WORKER_DIAGNOSTICS__)
      await ctx.close()
      return diag
    }

    const cancel5 = await runBurst(['Users', 'Sellers', 'Orders', 'Devices', 'All'], 200)
    expect(cancel5.cancelled).toBeGreaterThanOrEqual(4)

    const cancel10 = await runBurst(['Users', 'Sellers', 'Orders', 'Devices', 'Payments', 'Users', 'Sellers', 'Orders', 'Devices', 'All'], 300)
    expect(cancel10.cancelled).toBeGreaterThanOrEqual(7)

    const cancel20 = await runBurst(Array.from({ length: 20 }, (_, i) => ['Users', 'Sellers', 'Orders', 'Devices', 'All'][i % 5]), 350)
    expect(cancel20.cancelled).toBeGreaterThanOrEqual(14)

    // Stale race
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
    await pTimeout.goto('about:blank')
    await ctxTimeout.close()

    // Error fallback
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
      JSON.stringify({ timestamp: new Date().toISOString(), cancel_5x: cancel5, cancel_10x: cancel10, cancel_20x: cancel20, stale_race: raceDiag, timeout_fallback: timeoutDiag, error_fallback: errDiag }, null, 2)
    )
    fs.writeFileSync(
      path.join(OUT_DIR, 'worker_performance_report.json'),
      JSON.stringify({ timestamp: new Date().toISOString(), nodeCount: NODES.length, edgeCount: EDGES.length, mode: 'Web Worker', cancel5_completed: cancel5.completed, cancel20_completed: cancel20.completed }, null, 2)
    )
  })
})
