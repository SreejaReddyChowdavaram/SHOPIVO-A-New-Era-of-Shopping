import { test, expect } from '@playwright/test'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { installIsolatedApiMocks, seedAuthSession } from './helpers/mockApi.js'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const METRICS_FILE = path.resolve(__dirname, '../../ml/reports/graph_experiments/sprint64/browser_render_metrics.json')
const SCREENSHOT_DIR = path.resolve(__dirname, '../../ml/reports/graph_experiments/sprint64/screenshots')

const DEMO_NODES = [
  { id: 'USER-112', type: 'user', label: 'User 112 (Bridge Start)', properties: { accountStatus: 'ACTIVE_SYNTHETIC', synthetic: true } },
  { id: 'ORD-409', type: 'order', label: 'Order 409', properties: { orderStatus: 'DELIVERED_SYNTHETIC', synthetic: true } },
  { id: 'PROD-308', type: 'product', label: 'Mechanical Keyboard', properties: { category: 'Electronics', synthetic: true } },
  { id: 'SELLER-205', type: 'seller', label: 'Seller 205 (TechGear)', properties: { sellerStatus: 'VERIFIED_SYNTHETIC', synthetic: true } },
  { id: 'PROD-309', type: 'product', label: 'Mouse Pad', properties: { category: 'Electronics', synthetic: true } },
  { id: 'ORD-410', type: 'order', label: 'Order 410', properties: { orderStatus: 'DELIVERED_SYNTHETIC', synthetic: true } },
  { id: 'USER-113', type: 'user', label: 'User 113 (Bridge End)', properties: { accountStatus: 'ACTIVE_SYNTHETIC', synthetic: true } },
]

const DEMO_EDGES = [
  { id: 'E-052', source: 'USER-112', target: 'ORD-409', type: 'placed', properties: { evidenceCount: 1, syntheticTimestamp: 'T+09d' } },
  { id: 'E-053', source: 'ORD-409', target: 'PROD-308', type: 'contains', properties: { evidenceCount: 1, syntheticTimestamp: 'T+09d' } },
  { id: 'E-054', source: 'SELLER-205', target: 'PROD-308', type: 'owns', properties: { evidenceCount: 2, syntheticTimestamp: 'T+00d' } },
  { id: 'E-055', source: 'SELLER-205', target: 'PROD-309', type: 'owns', properties: { evidenceCount: 2, syntheticTimestamp: 'T+00d' } },
  { id: 'E-056', source: 'ORD-410', target: 'PROD-309', type: 'contains', properties: { evidenceCount: 1, syntheticTimestamp: 'T+09d' } },
  { id: 'E-057', source: 'USER-113', target: 'ORD-410', type: 'placed', properties: { evidenceCount: 1, syntheticTimestamp: 'T+09d' } },
]

function summarize(arr) {
  const s = [...arr].sort((a, b) => a - b)
  const mid = Math.floor(s.length / 2)
  const median = s.length % 2 === 0 ? (s[mid - 1] + s[mid]) / 2 : s[mid]
  const p95 = s[Math.min(s.length - 1, Math.ceil(s.length * 0.95) - 1)]
  return { samples: s.length, median_ms: +median.toFixed(2), p95_ms: +p95.toFixed(2), min_ms: +s[0].toFixed(2), max_ms: +s[s.length - 1].toFixed(2) }
}

test('Sprint 64 browser stage profiling on vite preview (5 repetitions) & directional path UI', async ({ page, browser }) => {
  const samples = []

  for (let i = 0; i < 5; i++) {
    const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 } })
    const p = await ctx.newPage()
    await installIsolatedApiMocks(p)
    await seedAuthSession(p, 'ADMIN')
    await p.route('**/api/admin/fraud-network/**', async (route) => {
      const url = route.request().url()
      if (url.endsWith('/summary')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', totalEntities: DEMO_NODES.length, totalRelationships: DEMO_EDGES.length, totalInvestigations: 1 } }) })
      if (url.endsWith('/graph')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', nodes: DEMO_NODES, edges: DEMO_EDGES, metadata: { bounded: true } } }) })
      if (url.endsWith('/clusters')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', clusterCount: 1, clusters: [] } }) })
      if (url.endsWith('/analytics')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', totalNodes: DEMO_NODES.length, totalEdges: DEMO_EDGES.length, connectedComponents: 1, isolatedNodeCount: 0, graphDensity: 0.2857, averageDegree: 1.71, topDegreeEntities: [] } }) })
      if (url.endsWith('/investigations')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: [] }) })
      if (url.includes('/path')) {
        return route.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify({
            success: true,
            data: {
              source: 'SYNTHETIC_DEMO',
              startEntityId: 'USER-112',
              targetEntityId: 'USER-113',
              traversalMode: 'UNDIRECTED',
              found: true,
              pathLength: 6,
              pathNodeIds: ['USER-112', 'ORD-409', 'PROD-308', 'SELLER-205', 'PROD-309', 'ORD-410', 'USER-113'],
              pathEdgeIds: ['E-052', 'E-053', 'E-054', 'E-055', 'E-056', 'E-057'],
              steps: [
                { fromId: 'USER-112', edgeId: 'E-052', relationshipType: 'placed', direction: 'FORWARD', toId: 'ORD-409' },
                { fromId: 'ORD-409', edgeId: 'E-053', relationshipType: 'contains', direction: 'FORWARD', toId: 'PROD-308' },
                { fromId: 'PROD-308', edgeId: 'E-054', relationshipType: 'owns', direction: 'REVERSE', toId: 'SELLER-205' },
                { fromId: 'SELLER-205', edgeId: 'E-055', relationshipType: 'owns', direction: 'FORWARD', toId: 'PROD-309' },
                { fromId: 'PROD-309', edgeId: 'E-056', relationshipType: 'contains', direction: 'REVERSE', toId: 'ORD-410' },
                { fromId: 'ORD-410', edgeId: 'E-057', relationshipType: 'placed', direction: 'REVERSE', toId: 'USER-113' },
              ],
            },
          }),
        })
      }
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: {} }) })
    })

    const t0 = Date.now()
    await p.goto('/admin/fraud-network', { waitUntil: 'domcontentloaded' })
    const navDone = Date.now()
    await p.getByTestId('fraud-network-svg').waitFor({ state: 'visible' })
    const interactiveDone = Date.now()

    const marks = await p.evaluate(() => {
      const measures = {}
      for (const m of performance.getEntriesByType('measure')) {
        measures[m.name] = +m.duration.toFixed(2)
      }
      return {
        measures,
        usedJSHeapSizeMB: performance.memory ? +(performance.memory.usedJSHeapSize / (1024 * 1024)).toFixed(2) : null,
      }
    })

    samples.push({
      run: i + 1,
      route_navigation_ms: navDone - t0,
      api_loading_ms: marks.measures.graphApiDuration || 0,
      validation_ms: marks.measures.graphValidationDuration || 0,
      layout_ms: marks.measures.graphLayoutDuration || 0,
      svg_rendering_ms: marks.measures.svgRenderDuration || 0,
      total_first_render_ms: interactiveDone - t0,
      used_js_heap_mb: marks.usedJSHeapSizeMB,
    })

    if (i === 4) {
      await p.getByRole('button', { name: 'Find Path' }).click()
      await expect(p.getByTestId('path-result-summary')).toContainText('REVERSE')
      fs.mkdirSync(SCREENSHOT_DIR, { recursive: true })
      await p.screenshot({ path: path.join(SCREENSHOT_DIR, '01_sprint64_directional_path.png'), fullPage: true })
    }
    await ctx.close()
  }

  fs.mkdirSync(path.dirname(METRICS_FILE), { recursive: true })
  fs.writeFileSync(
    METRICS_FILE,
    JSON.stringify(
      {
        measured_at: new Date().toISOString(),
        build_mode: 'vite preview (production build)',
        browser: browser.browserType().name(),
        browser_version: browser.version(),
        sprint63_dev_server_reference_ms: 11987,
        summary: {
          route_navigation: summarize(samples.map((s) => s.route_navigation_ms)),
          api_loading: summarize(samples.map((s) => s.api_loading_ms)),
          validation: summarize(samples.map((s) => s.validation_ms)),
          layout: summarize(samples.map((s) => s.layout_ms)),
          svg_rendering: summarize(samples.map((s) => s.svg_rendering_ms)),
          total_first_render: summarize(samples.map((s) => s.total_first_render_ms)),
        },
        samples,
      },
      null,
      2
    )
  )
})
