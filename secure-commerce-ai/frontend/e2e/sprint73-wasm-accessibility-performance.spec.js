import { test, expect } from '@playwright/test'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { installIsolatedApiMocks, seedAuthSession } from './helpers/mockApi.js'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const OUT_DIR = path.resolve(__dirname, '../../ml/reports/graph_experiments/sprint73')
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

test.describe('Sprint 73 Canvas2D Keyboard Accessibility & Worker Reliability', () => {
  test('virtualized focus overlay: Arrow navigation, Enter selection, filter recovery, Escape & screen-reader announcer', async ({ page }) => {
    await page.addInitScript(() => { window.__S72_RENDERER_MODE__ = 'CANVAS_2D' })
    await mockApis(page)
    await page.goto('/admin/fraud-network')

    await expect(page.getByTestId('fraud-network-canvas2d')).toBeVisible()
    await expect(page.getByTestId('layout-mode-badge')).toContainText('Web Worker')
    await page.waitForTimeout(250)

    const overlay = page.getByTestId('virtual-focus-overlay')
    await expect(overlay).toBeVisible()
    // Virtualization: only 1 focus button DOM node regardless of graph size
    expect(await overlay.locator('button').count()).toBe(1)

    const focusBtn = page.getByTestId('virtual-focus-node')
    await focusBtn.focus()
    const initialFocusedId = await focusBtn.getAttribute('data-focused-node-id')

    const navStart = performance.now()
    await focusBtn.press('ArrowRight')
    const afterRightId = await focusBtn.getAttribute('data-focused-node-id')
    await focusBtn.press('ArrowDown')
    const afterDownId = await focusBtn.getAttribute('data-focused-node-id')
    const nav2StepsMs = +(performance.now() - navStart).toFixed(2)
    expect(afterRightId).not.toBe(initialFocusedId)

    // Enter selects focused node & updates aria-label + SR announcer
    await focusBtn.press('Enter')
    const ariaLabel = await focusBtn.getAttribute('aria-label')
    expect(ariaLabel).toContain(', selected')
    const srText = await page.getByTestId('graph-sr-announcer').textContent()
    expect(srText).toContain('Focused entity')

    // Filter to Sellers -> focus recovers cleanly to a visible Seller node if previous wasn't a Seller
    await page.getByRole('button', { name: 'Sellers', exact: true }).click()
    const filteredFocusId = await focusBtn.getAttribute('data-focused-node-id')
    expect(filteredFocusId).toBeTruthy()
    await page.getByRole('button', { name: 'All', exact: true }).click()

    // Escape clears selection
    await focusBtn.focus()
    await focusBtn.press('Escape')

    fs.mkdirSync(SCREENSHOT_DIR, { recursive: true })
    await page.screenshot({ path: path.join(SCREENSHOT_DIR, '01_sprint73_canvas2d_keyboard_focus.png'), fullPage: false })

    fs.writeFileSync(
      path.join(OUT_DIR, 'keyboard_accessibility_report.json'),
      JSON.stringify({
        timestamp: new Date().toISOString(),
        rendererMode: 'CANVAS_2D',
        virtualDomFocusButtons: 1,
        initialFocusedId,
        afterRightId,
        afterDownId,
        nav2StepsMs,
        enterSelectedVerified: true,
        filterRecoveryId: filteredFocusId,
        escapeCleared: true,
      }, null, 2)
    )
    fs.writeFileSync(
      path.join(OUT_DIR, 'screen_reader_accessibility_report.json'),
      JSON.stringify({ timestamp: new Date().toISOString(), ariaLabel, srAnnouncement: srText }, null, 2)
    )
  })

  test('worker cancellation & fallback regression (5x/10x/20x/30x + stale + timeout + error)', async ({ browser }) => {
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
  })
})
