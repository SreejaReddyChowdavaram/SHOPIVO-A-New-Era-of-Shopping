import { test, expect } from '@playwright/test'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { installIsolatedApiMocks, seedAuthSession } from './helpers/mockApi.js'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const SCREENSHOT_DIR = path.resolve(__dirname, '../../ml/reports/graph_experiments/sprint62/screenshots')

const DEMO_NODES = [
  { id: 'USER-108', type: 'user', label: 'User 108 (Cluster)', properties: { accountStatus: 'REVIEW_ELIGIBLE_SYNTHETIC', researchSignal: 'High-degree cluster — Needs review', synthetic: true } },
  { id: 'USER-109', type: 'user', label: 'User 109 (Cluster)', properties: { accountStatus: 'REVIEW_ELIGIBLE_SYNTHETIC', synthetic: true } },
  { id: 'SELLER-204', type: 'seller', label: 'Seller 204 (DemoCluster)', properties: { sellerStatus: 'ACTIVE_SYNTHETIC', category: 'Accessories', synthetic: true } },
  { id: 'PROD-305', type: 'product', label: 'Smartwatch Band', properties: { category: 'Accessories', synthetic: true } },
  { id: 'ORD-406', type: 'order', label: 'Order 406', properties: { orderStatus: 'PENDING_REVIEW_SYNTHETIC', synthetic: true } },
  { id: 'DEV-504', type: 'device', label: 'DEV-504 (Cluster)', properties: { deviceClass: 'MOBILE_WEB', researchSignal: 'Multi-account device edge', synthetic: true } },
  { id: 'IP-604', type: 'ip', label: '198.18.0.x/24', properties: { prefixRegion: 'SYNTHETIC_REGION_NORTH', synthetic: true } },
  { id: 'ADDR-704', type: 'address', label: 'addr_hash_f019', properties: { region: 'SYNTHETIC_ZONE_4', synthetic: true } },
  { id: 'PAY-805', type: 'payment', label: 'pay_tok_e505', properties: { methodType: 'CARD_SYNTHETIC', synthetic: true } },
]

const DEMO_EDGES = [
  { id: 'E-033', source: 'USER-108', target: 'ORD-406', type: 'placed', properties: { pattern: 'Pattern E' } },
  { id: 'E-036', source: 'ORD-406', target: 'PROD-305', type: 'contains', properties: { pattern: 'Pattern E' } },
  { id: 'E-039', source: 'SELLER-204', target: 'PROD-305', type: 'owns', properties: { pattern: 'Pattern D/E' } },
  { id: 'E-041', source: 'ORD-406', target: 'PAY-805', type: 'paid_by', properties: { pattern: 'Pattern E' } },
  { id: 'E-043', source: 'USER-108', target: 'DEV-504', type: 'uses_device', properties: { pattern: 'Pattern E' } },
  { id: 'E-044', source: 'USER-109', target: 'DEV-504', type: 'uses_device', properties: { pattern: 'Pattern E' } },
  { id: 'E-046', source: 'USER-108', target: 'IP-604', type: 'uses_ip', properties: { pattern: 'Pattern E' } },
  { id: 'E-048', source: 'ORD-406', target: 'ADDR-704', type: 'ships_to', properties: { pattern: 'Pattern E' } },
  { id: 'E-050', source: 'USER-108', target: 'PROD-305', type: 'reviewed', properties: { pattern: 'Pattern E' } },
]

async function installFraudNetworkMocks(page) {
  await installIsolatedApiMocks(page)

  const investigations = [
    {
      id: 'INV-101',
      title: 'Example investigation: Multi-entity accessory cluster',
      description: 'Synthetic relationship cluster sharing DEV-504, PAY-805, and ADDR-704.',
      primaryEntityId: 'USER-108',
      relatedEntityIds: ['USER-109', 'DEV-504'],
      status: 'UNDER_REVIEW',
      createdAt: '2026-11-30T05:00:00Z',
      updatedAt: '2026-11-30T05:00:00Z',
      notes: [{ id: 'NOTE-0', author: 'system-demo', content: 'Seeded synthetic cluster.', createdAt: '2026-11-30T05:00:00Z' }],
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
          data: {
            source: 'SYNTHETIC_DEMO',
            seed: 6201,
            totalEntities: DEMO_NODES.length,
            totalRelationships: DEMO_EDGES.length,
            totalInvestigations: investigations.length,
            mlScoringEnabled: false,
            persistenceMode: 'IN_MEMORY_DEMO',
          },
        }),
      })
    }

    if (pathname.endsWith('/graph')) {
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          success: true,
          data: {
            source: 'SYNTHETIC_DEMO',
            nodes: DEMO_NODES,
            edges: DEMO_EDGES,
            metadata: { seed: 6201, bounded: true, maxNodes: 150, maxEdges: 300, maxDepth: 2 },
          },
        }),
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
            clusterCount: 1,
            clusters: [{ clusterId: 'CLUSTER-1', nodeCount: DEMO_NODES.length, edgeCount: DEMO_EDGES.length, density: 0.25, isolated: false, nodeIds: DEMO_NODES.map((n) => n.id), edgeIds: DEMO_EDGES.map((e) => e.id), entitiesByType: {} }],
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
            connectedComponents: 1,
            isolatedNodeCount: 0,
            graphDensity: 0.25,
            averageDegree: 2.0,
            topDegreeEntities: [],
            bounded: true,
          },
        }),
      })
    }

    if (pathname.endsWith('/search')) {
      const q = (url.searchParams.get('q') || '').toLowerCase()
      const matches = DEMO_NODES.filter((n) => n.id.toLowerCase().includes(q) || n.label.toLowerCase().includes(q))
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: matches }) })
    }

    if (pathname.includes('/entities/') && pathname.endsWith('/neighbors')) {
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          success: true,
          data: { source: 'SYNTHETIC_DEMO', nodes: DEMO_NODES, edges: DEMO_EDGES, metadata: { bounded: true } },
        }),
      })
    }

    if (pathname.includes('/entities/')) {
      const id = decodeURIComponent(pathname.split('/entities/')[1])
      const entity = DEMO_NODES.find((n) => n.id === id) || DEMO_NODES[0]
      const incident = DEMO_EDGES.filter((e) => e.source === entity.id || e.target === entity.id)
      const connectedByType = {}
      for (const e of incident) {
        const otherId = e.source === entity.id ? e.target : e.source
        const other = DEMO_NODES.find((n) => n.id === otherId)
        if (other) {
          connectedByType[other.type] = connectedByType[other.type] || []
          connectedByType[other.type].push(other)
        }
      }
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          success: true,
          data: { source: 'SYNTHETIC_DEMO', entity, connectionCount: incident.length, connectedByType, incidentEdges: incident },
        }),
      })
    }

    if (pathname.endsWith('/investigations') && req.method() === 'GET') {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: investigations }) })
    }

    if (pathname.endsWith('/investigations') && req.method() === 'POST') {
      const body = req.postDataJSON()
      const created = {
        id: `INV-${102 + investigations.length}`,
        title: body.title,
        description: body.description,
        primaryEntityId: body.primaryEntityId,
        relatedEntityIds: body.relatedEntityIds || [],
        status: 'OPEN',
        createdAt: '2026-11-30T05:10:00Z',
        updatedAt: '2026-11-30T05:10:00Z',
        notes: [{ id: 'NOTE-1', author: 'admin@shopivo.test', content: 'Synthetic demo investigation opened.', createdAt: '2026-11-30T05:10:00Z' }],
        source: 'SYNTHETIC_DEMO',
      }
      investigations.unshift(created)
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: created }) })
    }

    if (pathname.endsWith('/status') && req.method() === 'PATCH') {
      const parts = pathname.split('/')
      const id = parts[parts.length - 2]
      const body = req.postDataJSON()
      const idx = investigations.findIndex((i) => i.id === id)
      if (idx >= 0) investigations[idx] = { ...investigations[idx], status: body.status }
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: investigations[idx] }) })
    }

    if (pathname.endsWith('/notes') && req.method() === 'POST') {
      const parts = pathname.split('/')
      const id = parts[parts.length - 2]
      const body = req.postDataJSON()
      const idx = investigations.findIndex((i) => i.id === id)
      if (idx >= 0) {
        investigations[idx] = {
          ...investigations[idx],
          notes: [...investigations[idx].notes, { id: `NOTE-${Date.now()}`, author: 'admin@shopivo.test', content: body.content, createdAt: '2026-11-30T05:12:00Z' }],
        }
      }
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: investigations[idx] }) })
    }

    return route.fallback()
  })
}

test.describe('Sprint 62 Admin Fraud Network Intelligence', () => {
  test('non-admin customer is blocked from /admin/fraud-network', async ({ page }) => {
    await installFraudNetworkMocks(page)
    await seedAuthSession(page, 'CUSTOMER')
    await page.goto('/admin/fraud-network')
    await expect(page).toHaveURL(/\/forbidden/)
  })

  test('admin explores graph, searches, filters, expands, updates investigations, and captures screenshots', async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 })
    await installFraudNetworkMocks(page)
    await seedAuthSession(page, 'ADMIN')

    await page.goto('/admin/fraud-network')
    await expect(page.getByRole('heading', { name: 'Fraud Network Intelligence' })).toBeVisible()
    await expect(page.getByTestId('synthetic-data-badge')).toHaveText('DEMO / SYNTHETIC DATA')
    await expect(page.getByText(/Select or search an entity to explore its relationships\./i)).toBeVisible()
    await expect(page.getByTestId('fraud-network-svg')).toBeVisible()

    await page.screenshot({ path: path.join(SCREENSHOT_DIR, '01_dashboard.png'), fullPage: true })

    // Search & Select USER-108
    await page.getByLabel('Search synthetic entities').fill('USER-108')
    await page.getByRole('button', { name: 'Search & Focus' }).click()
    await expect(page.getByText('Entity ID:')).toBeVisible()
    await expect(page.locator('[data-node-id="USER-108"]')).toBeVisible()

    await page.screenshot({ path: path.join(SCREENSHOT_DIR, '02_selected_entity.png'), fullPage: true })

    // Expand 1-hop
    await page.getByRole('button', { name: 'Expand connections' }).click()

    // Filter by Entity = Devices
    await page.getByRole('button', { name: 'Devices', exact: true }).click()
    await expect(page.locator('[data-node-id="DEV-504"]')).toBeVisible()
    await page.screenshot({ path: path.join(SCREENSHOT_DIR, '03_search_and_filter.png'), fullPage: true })

    // Reset graph
    await page.getByRole('button', { name: 'Reset graph' }).click()
    await expect(page.getByText(/Select or search an entity to explore its relationships\./i)).toBeVisible()

    // Investigation workflow: update status + add note + create new
    await page.locator('#inv-status-select').selectOption('EVIDENCE_COLLECTED')
    await expect(page.getByText(/Updated INV-101 status to EVIDENCE_COLLECTED/i)).toBeVisible()

    await page.getByPlaceholder('Add investigation note...').fill('Verified synthetic cluster connections.')
    await page.getByRole('button', { name: 'Submit note' }).click()

    await page.getByPlaceholder('Investigation title...').fill('Sprint 62 Demo Review')
    await page.getByPlaceholder('Description / relationship context...').fill('Synthetic review workflow verification')
    await page.getByRole('button', { name: /Create Demo Investigation/i }).click()
    await expect(page.getByText(/Created demo investigation/i)).toBeVisible()

    await page.screenshot({ path: path.join(SCREENSHOT_DIR, '04_investigation_workflow.png'), fullPage: true })
  })
})
