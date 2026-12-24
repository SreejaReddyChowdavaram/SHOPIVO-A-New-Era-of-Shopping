import { test, expect } from '@playwright/test'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { installIsolatedApiMocks, seedAuthSession } from './helpers/mockApi.js'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const OUT_DIR = path.resolve(__dirname, '../../ml/reports/graph_experiments/sprint72')
const SCREENSHOT_DIR = path.join(OUT_DIR, 'screenshots')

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
    if (url.endsWith('/summary')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', totalEntities: NODES.length, totalRelationships: EDGES.length, totalInvestigations: 1 } }) })
    if (url.endsWith('/graph')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', nodes: NODES, edges: EDGES, metadata: { bounded: true } } }) })
    if (url.endsWith('/clusters')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', clusterCount: 1, clusters: [] } }) })
    if (url.endsWith('/analytics')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', totalNodes: NODES.length, totalEdges: EDGES.length, connectedComponents: 31, isolatedNodeCount: 0, graphDensity: 0.01, averageDegree: 1.5, topDegreeEntities: [] } }) })
    if (url.endsWith('/investigations')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: [] }) })
    if (url.includes('/search')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: [NODES[0]] }) })
    if (url.includes('/entities/')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', entity: NODES[0], connectionCount: 19, connectedByType: {}, incidentEdges: [] } }) })
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: {} }) })
  })
}

test.describe('Sprint 72 Hybrid Rendering, Viewport Culling & Worker Concurrency', () => {
  test('hybrid Canvas2D + SVG rendering, DPR scaling, pan/zoom & viewport culling', async ({ browser }) => {
    // 1. SVG default mode for 140 nodes
    const ctxSvg = await browser.newContext({ viewport: { width: 1280, height: 800 } })
    const pSvg = await ctxSvg.newPage()
    await mockApis(pSvg)
    const tSvg0 = Date.now()
    await pSvg.goto('/admin/fraud-network')
    const svg = pSvg.getByTestId('fraud-network-svg')
    await expect(svg).toBeVisible()
    await expect(pSvg.getByTestId('layout-mode-badge')).toContainText('Web Worker')
    const svgRenderMs = Date.now() - tSvg0
    await pSvg.waitForTimeout(250)
    const svgRenderedNodes = Number(await svg.getAttribute('data-rendered-nodes'))
    await ctxSvg.close()

    // 2. Canvas2D mode with devicePixelRatio = 2
    const ctxCanv = await browser.newContext({ viewport: { width: 1280, height: 800 }, deviceScaleFactor: 2 })
    const pCanv = await ctxCanv.newPage()
    await pCanv.addInitScript(() => { window.__S72_RENDERER_MODE__ = 'CANVAS_2D' })
    await mockApis(pCanv)
    const tCanv0 = Date.now()
    await pCanv.goto('/admin/fraud-network')
    const canvas2d = pCanv.getByTestId('fraud-network-canvas2d')
    await expect(canvas2d).toBeVisible()
    await expect(pCanv.getByTestId('layout-mode-badge')).toContainText('Web Worker')
    const canvasRenderMs = Date.now() - tCanv0
    await pCanv.waitForTimeout(250)
    const canvasDims = await canvas2d.evaluate((el) => ({ width: el.width, height: el.height, renderedNodes: Number(el.getAttribute('data-rendered-nodes')) }))
    expect(canvasDims.width).toBeGreaterThan(920) // DPR = 2 scaled

    // Zoom in & Fit-to-screen in Canvas2D mode
    await pCanv.getByRole('button', { name: 'Zoom in' }).click()
    await pCanv.getByRole('button', { name: 'Zoom in' }).click()
    const zoomedCanvasNodes = Number(await canvas2d.getAttribute('data-rendered-nodes'))
    expect(zoomedCanvasNodes).toBeLessThanOrEqual(canvasDims.renderedNodes)
    await pCanv.getByRole('button', { name: 'Fit graph to screen' }).click()
    const fitCanvasNodes = Number(await canvas2d.getAttribute('data-rendered-nodes'))
    expect(fitCanvasNodes).toBe(140)

    fs.mkdirSync(SCREENSHOT_DIR, { recursive: true })
    await pCanv.screenshot({ path: path.join(SCREENSHOT_DIR, '01_sprint72_canvas2d_hybrid.png'), fullPage: false })
    await ctxCanv.close()

    fs.writeFileSync(
      path.join(OUT_DIR, 'viewport_rendering_report.json'),
      JSON.stringify({ timestamp: new Date().toISOString(), svgRenderedNodes, canvasInitialNodes: canvasDims.renderedNodes, canvasZoomedNodes: zoomedCanvasNodes, canvasFitNodes: fitCanvasNodes, dprCanvasWidth: canvasDims.width }, null, 2)
    )
    fs.writeFileSync(
      path.join(OUT_DIR, 'browser_rendering_performance.json'),
      JSON.stringify({ timestamp: new Date().toISOString(), build_mode: 'vite preview (mocked API)', svg_first_render_ms: svgRenderMs, canvas2d_first_render_ms: canvasRenderMs }, null, 2)
    )
  })

  test('worker concurrency regression: 5x/10x/20x/30x cancellation, stale race, timeout, error & unmount', async ({ browser }) => {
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
          await new Promise((r) => setTimeout(r, 15))
        }
      }, labels)
      await p.waitForTimeout(delayMs + 250)
      const diag = await p.evaluate(() => window.__S67_WORKER_DIAGNOSTICS__)
      await ctx.close()
      return diag
    }

    const cancel5 = await runBurst(['Users', 'Sellers', 'Orders', 'Devices', 'All'], 180)
    expect(cancel5.cancelled).toBeGreaterThanOrEqual(4)
    const cancel10 = await runBurst(Array.from({ length: 10 }, (_, i) => ['Users', 'Sellers', 'Orders', 'Devices', 'All'][i % 5]), 220)
    expect(cancel10.cancelled).toBeGreaterThanOrEqual(7)
    const cancel20 = await runBurst(Array.from({ length: 20 }, (_, i) => ['Users', 'Sellers', 'Orders', 'Devices', 'All'][i % 5]), 260)
    expect(cancel20.cancelled).toBeGreaterThanOrEqual(14)
    const cancel30 = await runBurst(Array.from({ length: 30 }, (_, i) => ['Users', 'Sellers', 'Orders', 'Devices', 'All'][i % 5]), 300)
    expect(cancel30.cancelled).toBeGreaterThanOrEqual(20)

    const ctxRace = await browser.newContext()
    const pRace = await ctxRace.newPage()
    await pRace.addInitScript(() => { window.__S67_WORKER_DELAY_MS__ = 180; window.__S68_SKIP_TERMINATE__ = true })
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

    const ctxTimeout = await browser.newContext()
    const pTimeout = await ctxTimeout.newPage()
    await pTimeout.addInitScript(() => { window.__S67_WORKER_TIMEOUT_MS__ = 30; window.__S67_WORKER_DELAY_MS__ = 200 })
    await mockApis(pTimeout)
    await pTimeout.goto('/admin/fraud-network')
    await expect(pTimeout.getByTestId('layout-mode-badge')).toContainText('Sync Fallback')
    const timeoutDiag = await pTimeout.evaluate(() => window.__S67_WORKER_DIAGNOSTICS__)
    expect(timeoutDiag.timeouts).toBeGreaterThan(0)
    await pTimeout.goto('about:blank')
    await ctxTimeout.close()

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
      JSON.stringify({ timestamp: new Date().toISOString(), cancel_5x: cancel5, cancel_10x: cancel10, cancel_20x: cancel20, cancel_30x: cancel30, stale_race: raceDiag, timeout_fallback: timeoutDiag, error_fallback: errDiag }, null, 2)
    )
    fs.writeFileSync(
      path.join(OUT_DIR, 'worker_performance_report.json'),
      JSON.stringify({ timestamp: new Date().toISOString(), nodeCount: NODES.length, edgeCount: EDGES.length, mode: 'Web Worker', cancel30_cancelled: cancel30.cancelled, cancel30_completed: cancel30.completed }, null, 2)
    )
  })
})
