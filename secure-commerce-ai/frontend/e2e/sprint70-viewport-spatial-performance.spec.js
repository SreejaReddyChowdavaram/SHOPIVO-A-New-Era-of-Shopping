import { test, expect } from '@playwright/test'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { installIsolatedApiMocks, seedAuthSession } from './helpers/mockApi.js'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const OUT_DIR = path.resolve(__dirname, '../../ml/reports/graph_experiments/sprint70')
const SCREENSHOT_DIR = path.join(OUT_DIR, 'screenshots')

// 130-node multi-component synthetic graph to trigger virtual viewport expansion + spatial/fit-to-screen in UI
const NODES = Array.from({ length: 130 }, (_, i) => ({
  id: i === 0 ? 'USER-108' : i === 1 ? 'SELLER-204' : i === 2 ? 'ORD-406' : `ENT-${String(i).padStart(3, '0')}`,
  type: ['user', 'seller', 'order', 'device', 'payment'][i % 5],
  label: `Entity ${i}`,
  properties: { synthetic: true },
}))

const EDGES = []
for (let i = 1; i < 20; i++) {
  EDGES.push({ id: `E-HUB-${i}`, source: NODES[0].id, target: NODES[i].id, type: 'placed', properties: { evidenceCount: 2 } })
}
for (let i = 20; i + 3 < 130; i += 4) {
  EDGES.push({ id: `E-C1-${i}`, source: NODES[i].id, target: NODES[i + 1].id, type: 'uses_device', properties: { evidenceCount: 1 } })
  EDGES.push({ id: `E-C2-${i}`, source: NODES[i + 1].id, target: NODES[i + 2].id, type: 'paid_by', properties: { evidenceCount: 1 } })
  EDGES.push({ id: `E-C3-${i}`, source: NODES[i + 2].id, target: NODES[i + 3].id, type: 'placed', properties: { evidenceCount: 1 } })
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
        body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', totalEntities: NODES.length, totalRelationships: EDGES.length, totalInvestigations: 1 } }),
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
        body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', clusterCount: 1, clusters: [] } }),
      })
    }
    if (url.endsWith('/analytics')) {
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', totalNodes: NODES.length, totalEdges: EDGES.length, connectedComponents: 30, isolatedNodeCount: 2, graphDensity: 0.01, averageDegree: 1.5, topDegreeEntities: [] } }),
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
        body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', nodes: NODES.slice(0, 6), edges: EDGES.slice(0, 5), metadata: { bounded: true } } }),
      })
    }
    if (url.includes('/entities/')) {
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', entity: NODES[0], connectionCount: 19, connectedByType: {}, incidentEdges: [] } }),
      })
    }
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: {} }) })
  })
}

test.describe('Sprint 70 Virtual Viewport, Spatial Worker & Interactive Performance', () => {
  test('virtual viewport integration, fit-to-screen, pan/zoom, labels & 20-sample interactions', async ({ page }) => {
    await mockApis(page)
    const navT0 = Date.now()
    await page.goto('/admin/fraud-network')
    const svg = page.getByTestId('fraud-network-svg')
    await expect(svg).toBeVisible()
    await expect(page.getByTestId('layout-mode-badge')).toContainText('Web Worker')
    const firstRenderMs = Date.now() - navT0

    // Wait for worker completion to apply virtual dimensions
    await page.waitForTimeout(300)
    const virtualWidth = Number(await svg.getAttribute('data-virtual-width'))
    const virtualHeight = Number(await svg.getAttribute('data-virtual-height'))
    const packingStatus = await svg.getAttribute('data-packing-status')
    expect(virtualWidth).toBeGreaterThanOrEqual(920)
    expect(virtualHeight).toBeGreaterThanOrEqual(560)

    // Fit-to-screen
    const fitBtn = page.getByRole('button', { name: 'Fit graph to screen' })
    const fitTimes = []
    for (let i = 0; i < 5; i++) {
      const f0 = performance.now()
      await fitBtn.click()
      fitTimes.push(performance.now() - f0)
    }

    // Zoom in / out (20 samples)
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

    // Pan drag test (5 samples)
    const box = await svg.boundingBox()
    const panTimes = []
    for (let i = 0; i < 5; i++) {
      const p0 = performance.now()
      await page.mouse.move(box.x + 200, box.y + 200)
      await page.mouse.down()
      await page.mouse.move(box.x + 260, box.y + 240)
      await page.mouse.up()
      panTimes.push(performance.now() - p0)
    }

    // Label hover & focus check
    const targetNode = page.locator('[data-node-id="ENT-025"]')
    await targetNode.hover()
    await expect(page.getByTestId('node-hover-tooltip')).toContainText('ENT-025')
    await page.mouse.move(5, 5)
    await targetNode.focus()
    await expect(page.getByTestId('node-hover-tooltip')).toContainText('ENT-025')

    // 20-sample node selection
    const selectTimes = []
    for (let i = 0; i < 20; i++) {
      const id = i % 2 === 0 ? 'USER-108' : 'SELLER-204'
      const s0 = performance.now()
      await page.locator(`[data-node-id="${id}"]`).click()
      selectTimes.push(performance.now() - s0)
    }

    // 20-sample filter apply / clear
    const filterApplyTimes = []
    const filterClearTimes = []
    const usersBtn = page.getByRole('button', { name: 'Users', exact: true })
    const allBtn = page.getByRole('button', { name: 'All', exact: true })
    for (let i = 0; i < 20; i++) {
      const fa0 = performance.now()
      await usersBtn.click()
      filterApplyTimes.push(performance.now() - fa0)
      const fc0 = performance.now()
      await allBtn.click()
      filterClearTimes.push(performance.now() - fc0)
    }

    await fitBtn.click()
    fs.mkdirSync(SCREENSHOT_DIR, { recursive: true })
    await page.screenshot({ path: path.join(SCREENSHOT_DIR, '01_sprint70_viewport_fit.png'), fullPage: false })

    fs.writeFileSync(
      path.join(OUT_DIR, 'viewport_integration_report.json'),
      JSON.stringify({ timestamp: new Date().toISOString(), nodeCount: NODES.length, edgeCount: EDGES.length, virtualWidth, virtualHeight, packingStatus, expanded: virtualWidth > 920 || virtualHeight > 560 }, null, 2)
    )
    fs.writeFileSync(
      path.join(OUT_DIR, 'zoom_to_fit_report.json'),
      JSON.stringify({ timestamp: new Date().toISOString(), fit_to_screen: summarize(fitTimes), virtualWidth, virtualHeight }, null, 2)
    )
    fs.writeFileSync(
      path.join(OUT_DIR, 'pan_zoom_report.json'),
      JSON.stringify({ timestamp: new Date().toISOString(), zoom_in: summarize(zoomInTimes), zoom_out: summarize(zoomOutTimes), pan: summarize(panTimes) }, null, 2)
    )
    fs.writeFileSync(
      path.join(OUT_DIR, 'label_accessibility_report.json'),
      JSON.stringify({ timestamp: new Date().toISOString(), hoverTooltipVerified: true, keyboardFocusVerified: true, visibleLabels: Number(await svg.getAttribute('data-visible-labels')), suppressedLabels: Number(await svg.getAttribute('data-suppressed-labels')) }, null, 2)
    )
    fs.writeFileSync(
      path.join(OUT_DIR, 'interaction_performance_report.json'),
      JSON.stringify({
        timestamp: new Date().toISOString(),
        build_mode: 'vite preview (mocked API)',
        first_render_ms: firstRenderMs,
        operations: {
          fit_to_screen: summarize(fitTimes),
          zoom_in: summarize(zoomInTimes),
          zoom_out: summarize(zoomOutTimes),
          pan: summarize(panTimes),
          node_selection: summarize(selectTimes),
          filter_apply: summarize(filterApplyTimes),
          filter_clear: summarize(filterClearTimes),
        },
      }, null, 2)
    )
    fs.writeFileSync(
      path.join(OUT_DIR, 'browser_responsiveness.json'),
      JSON.stringify({ timestamp: new Date().toISOString(), first_render_ms: firstRenderMs, build_mode: 'vite preview (mocked API)' }, null, 2)
    )
  })

  test('worker performance & concurrency regression (5x/10x cancel, stale race, timeout, error, unmount)', async ({ browser }) => {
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

    const cancel10 = await runBurst(['Users', 'Sellers', 'Orders', 'Devices', 'Users', 'Sellers', 'Orders', 'Devices', 'Payments', 'All'], 450)
    expect(cancel10.cancelled).toBeGreaterThanOrEqual(7)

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
      JSON.stringify({ timestamp: new Date().toISOString(), cancel_5x: cancel5, cancel_10x: cancel10, stale_race: raceDiag, timeout_fallback: timeoutDiag, error_fallback: errDiag }, null, 2)
    )
    fs.writeFileSync(
      path.join(OUT_DIR, 'worker_performance_report.json'),
      JSON.stringify({ timestamp: new Date().toISOString(), nodeCount: NODES.length, edgeCount: EDGES.length, mode: 'Web Worker', cancel5_completed: cancel5.completed, cancel10_completed: cancel10.completed }, null, 2)
    )
  })
})
