import { chromium } from '@playwright/test'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { spawn } from 'node:child_process'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const OUT_FILE = path.resolve(__dirname, '../../../ml/reports/graph_experiments/sprint64/performance_baseline.json')

const previewProc = spawn('npm', ['run', 'preview', '--', '--host', '127.0.0.1', '--port', '5174'], {
  cwd: path.resolve(__dirname, '../../'),
  shell: true,
  stdio: 'ignore',
})

async function waitForServer(url, retries = 30) {
  for (let i = 0; i < retries; i++) {
    try {
      const r = await fetch(url)
      if (r.ok) return
    } catch {}
    await new Promise((r) => setTimeout(r, 400))
  }
  throw new Error('Preview server did not start')
}

try {
  await waitForServer('http://127.0.0.1:5174')
  const browser = await chromium.launch()
  const samples = []

  for (let run = 0; run < 3; run++) {
    const context = await browser.newContext()
    const page = await context.newPage()
    await page.addInitScript(() => {
      localStorage.setItem('sc_access_token', 'header.payload.sig')
      localStorage.setItem('sc_auth_user', JSON.stringify({ id: 1, email: 'admin@shopivo.test', role: 'ADMIN', firstName: 'Admin', lastName: 'User' }))
    })
    await page.route('**/api/auth/me', (r) => r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { id: 1, email: 'admin@shopivo.test', role: 'ADMIN' } }) }))
    await page.route('**/api/admin/fraud-network/**', async (route) => {
      const url = route.request().url()
      if (url.endsWith('/summary')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', totalEntities: 10, totalRelationships: 9, totalInvestigations: 1 } }) })
      if (url.endsWith('/graph')) {
        const nodes = Array.from({ length: 10 }, (_, i) => ({ id: `USER-${i}`, type: 'user', label: `User ${i}`, properties: { synthetic: true } }))
        const edges = Array.from({ length: 9 }, (_, i) => ({ id: `E-${i}`, source: `USER-${i}`, target: `USER-${i + 1}`, type: 'placed', properties: { evidenceCount: 1 } }))
        return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', nodes, edges, metadata: { bounded: true } } }) })
      }
      if (url.endsWith('/clusters')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', clusterCount: 1, clusters: [] } }) })
      if (url.endsWith('/analytics')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', totalNodes: 10, totalEdges: 9, connectedComponents: 1, isolatedNodeCount: 0, graphDensity: 0.2, averageDegree: 1.8, topDegreeEntities: [] } }) })
      if (url.endsWith('/investigations')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: [] }) })
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: {} }) })
    })

    const t0 = performance.now()
    await page.goto('http://127.0.0.1:5174/admin/fraud-network', { waitUntil: 'domcontentloaded' })
    const navDone = performance.now()
    await page.locator('[data-testid="fraud-network-svg"]').waitFor({ state: 'visible' })
    const svgDone = performance.now()
    samples.push({
      run: run + 1,
      route_navigation_ms: +(navDone - t0).toFixed(2),
      total_first_render_ms: +(svgDone - t0).toFixed(2),
    })
    await context.close()
  }

  await browser.close()
  fs.mkdirSync(path.dirname(OUT_FILE), { recursive: true })
  fs.writeFileSync(OUT_FILE, JSON.stringify({ measured_at: new Date().toISOString(), server: 'vite preview (production build)', sprint63_dev_server_reference_ms: 11987, samples }, null, 2))
  console.log('BASELINE_SAMPLES:', JSON.stringify(samples))
} finally {
  previewProc.kill()
}
