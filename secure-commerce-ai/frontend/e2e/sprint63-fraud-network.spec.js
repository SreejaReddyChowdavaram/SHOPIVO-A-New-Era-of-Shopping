import { test, expect } from '@playwright/test'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { installIsolatedApiMocks, seedAuthSession } from './helpers/mockApi.js'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const SCREENSHOT_DIR = path.resolve(__dirname, '../../ml/reports/graph_experiments/sprint63/screenshots')

const DEMO_NODES = [
  { id: 'USER-108', type: 'user', label: 'User 108 (Cluster)', properties: { accountStatus: 'REVIEW_ELIGIBLE_SYNTHETIC', researchSignal: 'High-degree cluster', synthetic: true } },
  { id: 'USER-109', type: 'user', label: 'User 109 (Cluster)', properties: { accountStatus: 'REVIEW_ELIGIBLE_SYNTHETIC', synthetic: true } },
  { id: 'DEV-504', type: 'device', label: 'DEV-504 (Cluster)', properties: { deviceClass: 'MOBILE_WEB', researchSignal: 'Multi-account device edge', synthetic: true } },
  { id: 'USER-111', type: 'user', label: 'User 111 (Isolated)', properties: { accountStatus: 'ACTIVE_SYNTHETIC', synthetic: true } },
  { id: 'USER-112', type: 'user', label: 'User 112 (Bridge Start)', properties: { accountStatus: 'ACTIVE_SYNTHETIC', synthetic: true } },
  { id: 'ORD-409', type: 'order', label: 'Order 409', properties: { orderStatus: 'DELIVERED_SYNTHETIC', synthetic: true } },
  { id: 'PROD-308', type: 'product', label: 'Mechanical Keyboard', properties: { category: 'Electronics', synthetic: true } },
  { id: 'SELLER-205', type: 'seller', label: 'Seller 205 (TechGear)', properties: { sellerStatus: 'VERIFIED_SYNTHETIC', synthetic: true } },
  { id: 'PROD-309', type: 'product', label: 'Mouse Pad', properties: { category: 'Electronics', synthetic: true } },
  { id: 'ORD-410', type: 'order', label: 'Order 410', properties: { orderStatus: 'DELIVERED_SYNTHETIC', synthetic: true } },
  { id: 'USER-113', type: 'user', label: 'User 113 (Bridge End)', properties: { accountStatus: 'ACTIVE_SYNTHETIC', synthetic: true } },
]

const DEMO_EDGES = [
  { id: 'E-043', source: 'USER-108', target: 'DEV-504', type: 'uses_device', properties: { pattern: 'Pattern E', evidenceCount: 3, syntheticTimestamp: 'T+07d' } },
  { id: 'E-044', source: 'USER-109', target: 'DEV-504', type: 'uses_device', properties: { pattern: 'Pattern E', evidenceCount: 3, syntheticTimestamp: 'T+07d' } },
  { id: 'E-052', source: 'USER-112', target: 'ORD-409', type: 'placed', properties: { pattern: 'Pattern F', evidenceCount: 1, syntheticTimestamp: 'T+09d' } },
  { id: 'E-053', source: 'ORD-409', target: 'PROD-308', type: 'contains', properties: { pattern: 'Pattern F', evidenceCount: 1, syntheticTimestamp: 'T+09d' } },
  { id: 'E-054', source: 'SELLER-205', target: 'PROD-308', type: 'owns', properties: { pattern: 'Pattern F', evidenceCount: 2, syntheticTimestamp: 'T+00d' } },
  { id: 'E-055', source: 'SELLER-205', target: 'PROD-309', type: 'owns', properties: { pattern: 'Pattern F', evidenceCount: 2, syntheticTimestamp: 'T+00d' } },
  { id: 'E-056', source: 'ORD-410', target: 'PROD-309', type: 'contains', properties: { pattern: 'Pattern F', evidenceCount: 1, syntheticTimestamp: 'T+09d' } },
  { id: 'E-057', source: 'USER-113', target: 'ORD-410', type: 'placed', properties: { pattern: 'Pattern F', evidenceCount: 1, syntheticTimestamp: 'T+09d' } },
]

async function installSprint63Mocks(page) {
  await installIsolatedApiMocks(page)

  const investigations = [
    {
      id: 'INV-101',
      title: 'Example investigation: Multi-entity cluster',
      description: 'Synthetic relationship cluster.',
      primaryEntityId: 'USER-108',
      relatedEntityIds: ['USER-109', 'DEV-504'],
      status: 'UNDER_REVIEW',
      createdAt: '2026-11-30T05:00:00Z',
      updatedAt: '2026-11-30T05:00:00Z',
      notes: [{ id: 'NOTE-0', author: 'system-demo', content: 'Seeded cluster.', createdAt: '2026-11-30T05:00:00Z' }],
      timeline: [
        { id: 'EVT-0', timestamp: '2026-11-30T05:00:00Z', eventType: 'INVESTIGATION_CREATED', entityId: 'USER-108', actor: 'system-demo', description: 'Opened synthetic cluster review', source: 'SYNTHETIC_DEMO' },
      ],
      source: 'SYNTHETIC_DEMO',
    },
  ]

  await page.route('**/api/admin/fraud-network/**', async (route) => {
    const req = route.request()
    const url = new URL(req.url())
    const pathname = url.pathname

    if (pathname.endsWith('/summary')) {
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          success: true,
          data: { source: 'SYNTHETIC_DEMO', seed: 6201, totalEntities: DEMO_NODES.length, totalRelationships: DEMO_EDGES.length, totalInvestigations: investigations.length, mlScoringEnabled: false, persistenceMode: 'IN_MEMORY_DEMO' },
        }),
      })
    }

    if (pathname.endsWith('/graph')) {
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', nodes: DEMO_NODES, edges: DEMO_EDGES, metadata: { bounded: true } } }),
      })
    }

    if (pathname.endsWith('/clusters')) {
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          success: true,
          data: {
            source: 'SYNTHETIC_DEMO',
            clusterCount: 3,
            clusters: [
              { clusterId: 'CLUSTER-1', nodeCount: 7, edgeCount: 6, density: 0.2857, isolated: false, nodeIds: ['USER-112', 'ORD-409', 'PROD-308', 'SELLER-205', 'PROD-309', 'ORD-410', 'USER-113'], edgeIds: ['E-052', 'E-053', 'E-054', 'E-055', 'E-056', 'E-057'], entitiesByType: { user: 2, order: 2, product: 2, seller: 1 } },
              { clusterId: 'CLUSTER-2', nodeCount: 3, edgeCount: 2, density: 0.6667, isolated: false, nodeIds: ['USER-108', 'USER-109', 'DEV-504'], edgeIds: ['E-043', 'E-044'], entitiesByType: { user: 2, device: 1 } },
              { clusterId: 'CLUSTER-3', nodeCount: 1, edgeCount: 0, density: 0.0, isolated: true, nodeIds: ['USER-111'], edgeIds: [], entitiesByType: { user: 1 } },
            ],
          },
        }),
      })
    }

    if (pathname.endsWith('/analytics')) {
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          success: true,
          data: {
            source: 'SYNTHETIC_DEMO',
            totalNodes: DEMO_NODES.length,
            totalEdges: DEMO_EDGES.length,
            connectedComponents: 3,
            isolatedNodeCount: 1,
            graphDensity: 0.1455,
            averageDegree: 1.45,
            topDegreeEntities: [
              { id: 'DEV-504', type: 'device', label: 'DEV-504', degree: 2, degreeCentrality: 0.2, betweennessCentrality: 0.0222 },
              { id: 'SELLER-205', type: 'seller', label: 'Seller 205', degree: 2, degreeCentrality: 0.2, betweennessCentrality: 0.2 },
            ],
            bounded: true,
          },
        }),
      })
    }

    if (pathname.endsWith('/path')) {
      const s = url.searchParams.get('source')
      const t = url.searchParams.get('target')
      if (s === 'USER-112' && t === 'USER-113') {
        return route.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify({
            success: true,
            data: {
              source: 'SYNTHETIC_DEMO',
              startEntityId: s,
              targetEntityId: t,
              found: true,
              pathLength: 6,
              pathNodeIds: ['USER-112', 'ORD-409', 'PROD-308', 'SELLER-205', 'PROD-309', 'ORD-410', 'USER-113'],
              pathEdgeIds: ['E-052', 'E-053', 'E-054', 'E-055', 'E-056', 'E-057'],
              steps: [],
            },
          }),
        })
      }
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', startEntityId: s, targetEntityId: t, found: false, pathLength: 0, pathNodeIds: [], pathEdgeIds: [], steps: [] } }),
      })
    }

    if (pathname.endsWith('/neighbors')) {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', nodes: DEMO_NODES, edges: DEMO_EDGES, metadata: { bounded: true } } }) })
    }

    if (pathname.includes('/entities/')) {
      const id = decodeURIComponent(pathname.split('/entities/')[1])
      const entity = DEMO_NODES.find((n) => n.id === id) || DEMO_NODES[0]
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: { source: 'SYNTHETIC_DEMO', entity, connectionCount: 2, connectedByType: {}, incidentEdges: [] } }) })
    }

    if (pathname.endsWith('/investigations') && req.method() === 'GET') {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: investigations }) })
    }

    if (pathname.endsWith('/timeline') && req.method() === 'POST') {
      const body = req.postDataJSON()
      investigations[0] = {
        ...investigations[0],
        timeline: [...investigations[0].timeline, { id: `EVT-${Date.now()}`, timestamp: '2026-11-30T05:15:00Z', eventType: body.eventType, entityId: body.entityId || 'USER-108', actor: 'admin@shopivo.test', description: body.description, source: 'SYNTHETIC_DEMO' }],
      }
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: investigations[0] }) })
    }

    return route.fallback()
  })
}

test.describe('Sprint 63 Multi-Hop, Clusters, Path & Timeline', () => {
  test('non-admin customer is blocked from /admin/fraud-network', async ({ page }) => {
    await installSprint63Mocks(page)
    await seedAuthSession(page, 'CUSTOMER')
    await page.goto('/admin/fraud-network')
    await expect(page).toHaveURL(/\/forbidden/)
  })

  test('admin explores clusters, multi-hop expansion, shortest path, analytics, and evidence timeline', async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 })
    await installSprint63Mocks(page)
    await seedAuthSession(page, 'ADMIN')

    const t0 = Date.now()
    await page.goto('/admin/fraud-network')
    await expect(page.getByTestId('fraud-network-svg')).toBeVisible()
    const uiRenderMs = Date.now() - t0
    console.log(`BROWSER_UI_RENDER_MS=${uiRenderMs}`)

    // Cluster discovery & highlighting
    await page.getByTestId('cluster-btn-CLUSTER-1').click()
    await expect(page.getByText(/Cluster CLUSTER-1/i)).toBeVisible()
    await page.screenshot({ path: path.join(SCREENSHOT_DIR, '01_cluster_discovery.png'), fullPage: true })

    // Shortest path exploration (found)
    await page.getByLabel('Path start entity').fill('USER-112')
    await page.getByLabel('Path target entity').fill('USER-113')
    await page.getByRole('button', { name: 'Find Path' }).click()
    await expect(page.getByTestId('path-result-summary')).toContainText('6 hops): USER-112')
    await page.screenshot({ path: path.join(SCREENSHOT_DIR, '02_path_exploration.png'), fullPage: true })

    // No-path state
    await page.getByLabel('Path start entity').fill('USER-111')
    await page.getByLabel('Path target entity').fill('USER-108')
    await page.getByRole('button', { name: 'Find Path' }).click()
    await expect(page.getByTestId('path-result-summary')).toContainText(/No .*path found/i)

    // Select node & 2-hop expansion
    await page.locator('[data-node-id="USER-108"]').click()
    await page.getByRole('button', { name: 'Expand 2-hop connections' }).click()
    await expect(page.getByText(/Expansions 1\/10/i)).toBeVisible()

    // Analytics & Timeline visible
    await expect(page.getByTestId('graph-analytics-panel')).toBeVisible()
    await expect(page.getByTestId('evidence-timeline-panel')).toContainText('PATH_EXAMINED')
    await page.screenshot({ path: path.join(SCREENSHOT_DIR, '03_analytics_and_timeline.png'), fullPage: true })
  })
})
