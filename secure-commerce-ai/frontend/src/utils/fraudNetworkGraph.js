/**
 * Typed graph model, validation, bounded expansion, and deterministic layout utilities
 * for the Admin Fraud Network Intelligence workspace (SYNTHETIC_DEMO).
 */
import { buildBarnesHutQuadtree, createQuadtreeBufferPool } from './barnesHutQuadtree.js'

/** @typedef {'user'|'seller'|'order'|'product'|'device'|'ip'|'address'|'payment'} EntityType */
/** @typedef {'placed'|'contains'|'owns'|'paid_by'|'uses_device'|'uses_ip'|'ships_to'|'reviewed'} RelationshipType */

export const ENTITY_TYPES = [
  { key: 'user', label: 'Users', color: '#3b82f6', shape: 'circle' },
  { key: 'seller', label: 'Sellers', color: '#8b5cf6', shape: 'square' },
  { key: 'order', label: 'Orders', color: '#f59e0b', shape: 'diamond' },
  { key: 'product', label: 'Products', color: '#10b981', shape: 'rounded-rect' },
  { key: 'device', label: 'Devices', color: '#06b6d4', shape: 'hexagon' },
  { key: 'ip', label: 'IPs', color: '#6366f1', shape: 'octagon' },
  { key: 'address', label: 'Addresses', color: '#ec4899', shape: 'pentagon' },
  { key: 'payment', label: 'Payment methods', color: '#64748b', shape: 'small-circle' },
]

export const RELATIONSHIP_TYPES = [
  { key: 'placed', label: 'User placed order' },
  { key: 'contains', label: 'Order contains product' },
  { key: 'owns', label: 'Seller owns product' },
  { key: 'paid_by', label: 'Order used payment method' },
  { key: 'uses_device', label: 'User associated with device' },
  { key: 'uses_ip', label: 'User associated with IP' },
  { key: 'ships_to', label: 'Order associated with address' },
  { key: 'reviewed', label: 'User reviewed product' },
]

export const INVESTIGATION_STATUSES = [
  'OPEN',
  'UNDER_REVIEW',
  'EVIDENCE_COLLECTED',
  'ESCALATED',
  'RESOLVED',
  'CLOSED',
]

export const MAX_GRAPH_NODES = 150
export const MAX_GRAPH_EDGES = 300

const VALID_ENTITY_SET = new Set(ENTITY_TYPES.map((e) => e.key))
const VALID_REL_SET = new Set(RELATIONSHIP_TYPES.map((r) => r.key))

/**
 * Validates graph structural integrity and bounds.
 * @param {{nodes: Array, edges: Array}} graph
 * @returns {{valid: boolean, errors: string[]}}
 */
export function validateGraphPayload(graph) {
  const errors = []
  const nodes = Array.isArray(graph?.nodes) ? graph.nodes : []
  const edges = Array.isArray(graph?.edges) ? graph.edges : []

  if (nodes.length > MAX_GRAPH_NODES) {
    errors.push(`Node count ${nodes.length} exceeds limit ${MAX_GRAPH_NODES}`)
  }
  if (edges.length > MAX_GRAPH_EDGES) {
    errors.push(`Edge count ${edges.length} exceeds limit ${MAX_GRAPH_EDGES}`)
  }

  const validateProps = (owner, props) => {
    if (!props || typeof props !== 'object') return
    for (const [k, v] of Object.entries(props)) {
      if (typeof v === 'number' && !Number.isFinite(v)) {
        errors.push(`${owner} has non-finite numeric attribute: ${k}`)
      }
      if (k === 'direction' && v != null && !['FORWARD', 'REVERSE'].includes(String(v).toUpperCase())) {
        errors.push(`${owner} has invalid direction: ${v}`)
      }
      if (k === 'timestamp' && v != null && Number.isNaN(Date.parse(String(v)))) {
        errors.push(`${owner} has invalid timestamp: ${v}`)
      }
    }
  }

  const nodeIds = new Set()
  for (const n of nodes) {
    if (!n?.id || typeof n.id !== 'string') {
      errors.push('Invalid node id')
    } else if (nodeIds.has(n.id)) {
      errors.push(`Duplicate node id: ${n.id}`)
    } else {
      nodeIds.add(n.id)
    }
    if (!VALID_ENTITY_SET.has(n?.type)) {
      errors.push(`Invalid node type: ${n?.type}`)
    }
    validateProps(`Node ${n?.id}`, n?.properties)
  }

  const edgeIds = new Set()
  const relTriples = new Set()
  for (const e of edges) {
    if (!e?.id || typeof e.id !== 'string') {
      errors.push('Invalid edge id')
    } else if (edgeIds.has(e.id)) {
      errors.push(`Duplicate edge id: ${e.id}`)
    } else {
      edgeIds.add(e.id)
    }
    if (!VALID_REL_SET.has(e?.type)) {
      errors.push(`Invalid relationship type: ${e?.type}`)
    }
    if (!nodeIds.has(e?.source) || !nodeIds.has(e?.target)) {
      errors.push(`Edge ${e?.id} references missing endpoint(s)`)
    }
    if (e?.source && e?.target && e.source === e.target) {
      errors.push(`Edge ${e?.id} is a self-loop on ${e.source}`)
    }
    if (e?.source && e?.target && e?.type) {
      const triple = `${e.source}|${e.type}|${e.target}`
      if (relTriples.has(triple)) {
        errors.push(`Duplicate relationship triple: ${triple}`)
      } else {
        relTriples.add(triple)
      }
    }
    validateProps(`Edge ${e?.id}`, e?.properties)
  }

  return { valid: errors.length === 0, errors }
}

/**
 * Merges newly expanded neighbor nodes/edges into an existing graph without duplicates,
 * respecting MAX_GRAPH_NODES and MAX_GRAPH_EDGES.
 */
export function mergeSubgraph(currentGraph, incomingGraph) {
  const nodeMap = new Map()
  for (const n of currentGraph?.nodes || []) {
    nodeMap.set(n.id, n)
  }
  for (const n of incomingGraph?.nodes || []) {
    if (nodeMap.size >= MAX_GRAPH_NODES) break
    if (!nodeMap.has(n.id)) nodeMap.set(n.id, n)
  }

  const edgeMap = new Map()
  for (const e of currentGraph?.edges || []) {
    if (nodeMap.has(e.source) && nodeMap.has(e.target)) edgeMap.set(e.id, e)
  }
  for (const e of incomingGraph?.edges || []) {
    if (edgeMap.size >= MAX_GRAPH_EDGES) break
    if (!edgeMap.has(e.id) && nodeMap.has(e.source) && nodeMap.has(e.target)) {
      edgeMap.set(e.id, e)
    }
  }

  return {
    nodes: Array.from(nodeMap.values()),
    edges: Array.from(edgeMap.values()),
  }
}

/**
 * Filters a graph consistently by active entity types and relationship types
 * without leaving orphaned edges.
 */
export function filterGraphConsistent(graph, activeEntityTypes, activeRelTypes) {
  const eSet = activeEntityTypes instanceof Set ? activeEntityTypes : new Set(activeEntityTypes)
  const rSet = activeRelTypes instanceof Set ? activeRelTypes : new Set(activeRelTypes)
  const nodes = (graph?.nodes || []).filter((n) => eSet.has(n.type))
  const visibleIds = new Set(nodes.map((n) => n.id))
  const edges = (graph?.edges || []).filter(
    (e) => rSet.has(e.type) && visibleIds.has(e.source) && visibleIds.has(e.target)
  )
  return { nodes, edges }
}

/**
 * Deterministic graph-density classifier (SPARSE | MODERATE | DENSE | HIGHLY_DENSE).
 * Structural metric only — never implies fraud risk.
 */
export function classifyGraphDensity(graph) {
  const nodes = graph?.nodes || []
  const edges = graph?.edges || []
  const n = nodes.length
  const m = edges.length
  if (n <= 1) {
    return {
      densityClass: 'SPARSE',
      nodeCount: n,
      edgeCount: m,
      graphDensity: 0,
      avgDegree: 0,
      maxDegree: 0,
      hubConcentration: 0,
      componentCount: n,
      isolatedRatio: n === 1 ? 1 : 0,
    }
  }

  const deg = new Map(nodes.map((nd) => [nd.id, 0]))
  for (const e of edges) {
    if (deg.has(e.source)) deg.set(e.source, deg.get(e.source) + 1)
    if (deg.has(e.target)) deg.set(e.target, deg.get(e.target) + 1)
  }
  const degVals = Array.from(deg.values()).sort((a, b) => b - a)
  const maxDegree = degVals[0] || 0
  const isolatedCount = degVals.filter((d) => d === 0).length
  const top3Sum = (degVals[0] || 0) + (degVals[1] || 0) + (degVals[2] || 0)
  const hubConcentration = m > 0 ? +(Math.min(1, top3Sum / (2 * m))).toFixed(4) : 0
  const graphDensity = +((2 * m) / (n * (n - 1))).toFixed(4)
  const avgDegree = +((2 * m) / n).toFixed(2)
  const clusters = discoverClusters(graph)

  let densityClass = 'SPARSE'
  if (graphDensity >= 0.25 || avgDegree >= 6.0) {
    densityClass = 'HIGHLY_DENSE'
  } else if (graphDensity >= 0.08 || avgDegree >= 3.2) {
    densityClass = 'DENSE'
  } else if (graphDensity >= 0.025 || avgDegree >= 1.8) {
    densityClass = 'MODERATE'
  }

  return {
    densityClass,
    nodeCount: n,
    edgeCount: m,
    graphDensity,
    avgDegree,
    maxDegree,
    hubConcentration,
    componentCount: clusters.length,
    isolatedRatio: +(isolatedCount / n).toFixed(4),
  }
}

/**
 * Analyzes connected components and estimates minimum non-overlapping bounding boxes.
 */
export function analyzeComponentAreas(nodes, edges, precomputedClusters = null) {
  const clusters = precomputedClusters || discoverClusters({ nodes, edges })
  const deg = new Map(nodes.map((nd) => [nd.id, 0]))
  for (const e of edges) {
    if (deg.has(e.source)) deg.set(e.source, deg.get(e.source) + 1)
    if (deg.has(e.target)) deg.set(e.target, deg.get(e.target) + 1)
  }

  let totalRequiredArea = 0
  const components = clusters.map((comp) => {
    const cnt = comp.nodeCount
    let maxDeg = 0
    let sumDeg = 0
    for (const id of comp.nodeIds) {
      const d = deg.get(id) || 0
      if (d > maxDeg) maxDeg = d
      sumDeg += d
    }
    const avgDeg = cnt > 0 ? +(sumDeg / cnt).toFixed(2) : 0
    let reqWidth = 44
    let reqHeight = 44
    if (cnt === 2) {
      reqWidth = 88
      reqHeight = 48
    } else if (cnt >= 3) {
      const colsEst = Math.ceil(Math.sqrt(cnt))
      const rowsEst = Math.ceil(cnt / colsEst)
      const minSep = cnt <= 6 ? 48 : 42
      reqWidth = Math.max(96, colsEst * minSep + 36)
      reqHeight = Math.max(80, rowsEst * minSep + 36)
    }
    const reqArea = reqWidth * reqHeight
    totalRequiredArea += reqArea
    return {
      componentId: comp.clusterId,
      nodeCount: cnt,
      edgeCount: comp.edgeCount,
      density: comp.density,
      maxDegree: maxDeg,
      avgDegree: avgDeg,
      isIsolated: cnt === 1,
      reqWidth,
      reqHeight,
      reqArea,
      nodeIds: comp.nodeIds,
    }
  })

  return { components, totalRequiredArea }
}

/**
 * Deterministic area-aware shelf packing for disconnected components.
 * Supports fixed-canvas bounded packing (reporting compression/expansion status)
 * or virtual viewport expansion when allowViewportExpansion is true.
 */
export function packComponentRegions(nodes, edges, width = 920, height = 560, options = {}) {
  const gutter = options.gutter ?? 16
  const margin = options.margin ?? 32
  const allowViewportExpansion = Boolean(options.allowViewportExpansion)
  const { components, totalRequiredArea } = analyzeComponentAreas(nodes, edges, options.clusters)

  if (components.length === 0) {
    return {
      regions: [],
      virtualWidth: width,
      virtualHeight: height,
      expanded: false,
      packingStatus: 'PACKED_OPTIMAL',
      compressionRatio: 1,
      totalRequiredArea: 0,
    }
  }

  const ordered = [...components].sort(
    (a, b) =>
      b.reqHeight - a.reqHeight ||
      b.nodeCount - a.nodeCount ||
      (a.componentId < b.componentId ? -1 : a.componentId > b.componentId ? 1 : 0)
  )

  const runShelf = (targetW) => {
    const usableW = Math.max(160, targetW - margin * 2)
    let cursorX = margin
    let cursorY = margin
    let shelfH = 0
    const placed = []
    for (const comp of ordered) {
      const w = Math.min(comp.reqWidth, usableW)
      if (cursorX > margin && cursorX + w > margin + usableW) {
        cursorX = margin
        cursorY += shelfH + gutter
        shelfH = 0
      }
      placed.push({
        ...comp,
        x: cursorX,
        y: cursorY,
        w,
        h: comp.reqHeight,
      })
      cursorX += w + gutter
      if (comp.reqHeight > shelfH) shelfH = comp.reqHeight
    }
    const usedH = cursorY + shelfH - margin
    return { placed, usedH }
  }

  const availH = Math.max(160, height - margin * 2)
  let virtualWidth = width
  let virtualHeight = height
  let expanded = false
  let { placed, usedH } = runShelf(width)
  let packingStatus = 'PACKED_OPTIMAL'
  let compressionRatio = 1

  if (usedH > availH) {
    if (allowViewportExpansion) {
      const expandScale = Math.min(4, Math.max(1.1, Math.sqrt((usedH / availH) * 1.12)))
      virtualWidth = Math.ceil(width * expandScale)
      virtualHeight = Math.ceil(height * expandScale)
      const second = runShelf(virtualWidth)
      placed = second.placed
      usedH = second.usedH
      if (usedH > virtualHeight - margin * 2) {
        virtualHeight = Math.ceil(usedH + margin * 2)
      }
      expanded = true
      packingStatus = 'PACKED_OPTIMAL'
    } else {
      const scaleY = availH / usedH
      compressionRatio = +scaleY.toFixed(4)
      packingStatus =
        scaleY >= 0.72
          ? 'PACKED_WITH_COMPRESSION'
          : scaleY >= 0.45
            ? 'VIEWPORT_EXPANSION_REQUIRED'
            : 'LAYOUT_DEGRADED'
      placed = placed.map((r) => {
        const scaledY = margin + (r.y - margin) * scaleY
        const scaledH = Math.max(22, r.h * scaleY - Math.max(0, gutter * (1 - scaleY) * 0.5))
        return { ...r, y: scaledY, h: scaledH }
      })
    }
  }

  const regions = placed.map((r) => ({
    ...r,
    minX: r.x,
    maxX: r.x + r.w,
    minY: r.y,
    maxY: r.y + r.h,
    cx: r.x + r.w * 0.5,
    cy: r.y + r.h * 0.5,
  }))

  return {
    regions,
    virtualWidth,
    virtualHeight,
    expanded,
    packingStatus,
    compressionRatio,
    totalRequiredArea,
  }
}

/**
 * Evidence-based algorithm selector for graph repulsion:
 * EXACT (stride-based <= 1,500), SPATIAL_GRID (dense medium-large), BARNES_HUT (> 1,500).
 */
export function selectRepulsionAlgorithm(graphStats = {}, options = {}) {
  const raw = String(options?.repulsionMode || 'AUTO').toUpperCase()
  if (raw === 'EXACT') return 'EXACT'
  if (raw === 'SPATIAL' || raw === 'SPATIAL_GRID') return 'SPATIAL_GRID'
  if (raw === 'BARNES_HUT' || raw === 'BARNES-HUT') return 'BARNES_HUT'

  const n = graphStats.nodeCount || 0
  const density = graphStats.density || 0
  if (n <= 1500) return 'EXACT'
  if (n <= 3000 && density >= 0.08) return 'SPATIAL_GRID'
  return 'BARNES_HUT'
}

/**
 * Evidence-based renderer selector: SVG for small/medium graphs (<= 400 nodes),
 * CANVAS_2D for large graphs (> 400 nodes) with safe SVG fallback when Canvas2D is unavailable.
 */
export function selectRendererMode(nodeCount = 0, capabilities = {}, options = {}) {
  const requested = String(options?.rendererMode || 'AUTO').toUpperCase()
  const hasCanvas2D = capabilities.canvas2d !== false
  const hasWebGL = Boolean(capabilities.webgl)
  if (requested === 'SVG') return 'SVG'
  if (requested === 'CANVAS_2D') return hasCanvas2D ? 'CANVAS_2D' : 'SVG'
  if (requested === 'WEBGL') return hasWebGL ? 'WEBGL' : hasCanvas2D ? 'CANVAS_2D' : 'SVG'
  return nodeCount > 400 && hasCanvas2D ? 'CANVAS_2D' : 'SVG'
}

/**
 * Deterministic coarse-grid initial seeding for large graphs:
 * spreads nodes across grid cells with degree-aware center placement and deterministic jitter
 * so refinement starts with low initial overlap.
 */
export function applyCoarseGridSeeding(px, py, deg, n, width = 920, height = 560) {
  if (n <= 0) return
  const pad = 48
  const usableW = Math.max(80, width - pad * 2)
  const usableH = Math.max(80, height - pad * 2)
  const cols = Math.max(2, Math.ceil(Math.sqrt(n * (usableW / usableH))))
  const rows = Math.max(2, Math.ceil(n / cols))
  const cellW = usableW / cols
  const cellH = usableH / rows

  // Sort indices by degree desc (hubs first toward center) then index asc
  const order = new Int32Array(n)
  for (let i = 0; i < n; i++) order[i] = i
  order.sort((a, b) => deg[b] - deg[a] || a - b)

  const cx = width * 0.5
  const cy = height * 0.5
  // Pre-sort cells by distance to canvas center so hubs occupy central cells
  const cellOrder = []
  for (let r = 0; r < rows; r++) {
    for (let c = 0; c < cols; c++) {
      const gx = pad + (c + 0.5) * cellW
      const gy = pad + (r + 0.5) * cellH
      cellOrder.push({ gx, gy, distSq: (gx - cx) ** 2 + (gy - cy) ** 2 })
    }
  }
  cellOrder.sort((a, b) => a.distSq - b.distSq)

  for (let k = 0; k < n; k++) {
    const idx = order[k]
    const cell = cellOrder[k % cellOrder.length]
    const jitterX = (((idx * 37) % 11) - 5) * Math.min(1, cellW * 0.08)
    const jitterY = (((idx * 53) % 11) - 5) * Math.min(1, cellH * 0.08)
    px[idx] = Math.max(pad, Math.min(width - pad, cell.gx + jitterX))
    py[idx] = Math.max(pad, Math.min(height - pad, cell.gy + jitterY))
  }
}

/**
 * Deterministic spatial keyboard navigation helper for Canvas2D & SVG focus overlays.
 */
export function evaluateWebGLCapability() {
  if (typeof document === 'undefined') {
    return { supported: false, reason: 'NO_DOM' }
  }
  try {
    const canvas = document.createElement('canvas')
    const gl = canvas.getContext('webgl2') || canvas.getContext('webgl')
    return gl ? { supported: true, reason: 'WEBGL_AVAILABLE' } : { supported: false, reason: 'WEBGL_UNAVAILABLE' }
  } catch {
    return { supported: false, reason: 'WEBGL_ERROR' }
  }
}

export function computeNodeCenteringPan(pos, zoom = 1, viewportWidth = 920, viewportHeight = 560) {
  if (!pos || !Number.isFinite(pos.x) || !Number.isFinite(pos.y)) {
    return { x: 0, y: 0 }
  }
  const safeZoom = Math.max(0.25, Number(zoom) || 1)
  return {
    x: +(viewportWidth * 0.5 - pos.x * safeZoom).toFixed(2),
    y: +(viewportHeight * 0.5 - pos.y * safeZoom).toFixed(2),
  }
}

export function resolveLocalSearchMatches(nodes = [], query = '') {
  const q = String(query || '').trim().toLowerCase()
  if (!q) return []
  return nodes.filter(
    (n) =>
      String(n.id || '').toLowerCase().includes(q) ||
      String(n.label || '').toLowerCase().includes(q) ||
      String(n.type || '').toLowerCase().includes(q)
  )
}

export function findNextSpatialFocusNode(nodes = [], positions = new Map(), currentId = null, direction = 'ArrowRight') {
  if (!nodes || nodes.length === 0) return null
  if (!currentId || !positions.has(currentId)) return nodes[0].id
  const cur = positions.get(currentId)
  const dirVec =
    direction === 'ArrowUp'
      ? { x: 0, y: -1 }
      : direction === 'ArrowDown'
        ? { x: 0, y: 1 }
        : direction === 'ArrowLeft'
          ? { x: -1, y: 0 }
          : { x: 1, y: 0 }

  let bestId = null
  let bestScore = Infinity
  for (const nd of nodes) {
    if (nd.id === currentId) continue
    const p = positions.get(nd.id)
    if (!p) continue
    const vx = p.x - cur.x
    const vy = p.y - cur.y
    const dist = Math.hypot(vx, vy)
    if (dist < 0.001) continue
    const dot = (vx * dirVec.x + vy * dirVec.y) / dist
    if (dot <= 0.15) continue
    // Penalize off-axis deviation so directional navigation feels natural
    const score = dist * (2 - dot)
    if (score < bestScore || (score === bestScore && nd.id < bestId)) {
      bestScore = score
      bestId = nd.id
    }
  }
  if (bestId) return bestId

  // Fallback wrap: deterministic next/prev in ID order
  const sorted = [...nodes].sort((a, b) => (a.id < b.id ? -1 : a.id > b.id ? 1 : 0))
  const curIdx = sorted.findIndex((n) => n.id === currentId)
  const step = direction === 'ArrowLeft' || direction === 'ArrowUp' ? -1 : 1
  return sorted[(curIdx + step + sorted.length) % sorted.length].id
}

/**
 * Computes graph-space visible viewport bounds with configurable overscan margin.
 */
export function computeViewportBounds(viewportWidth = 920, viewportHeight = 560, pan = { x: 0, y: 0 }, zoom = 1, overscanRatio = 0.2) {
  const safeZoom = Math.max(0.25, Number(zoom) || 1)
  const rawMinX = -pan.x / safeZoom
  const rawMinY = -pan.y / safeZoom
  const rawW = viewportWidth / safeZoom
  const rawH = viewportHeight / safeZoom
  const padX = rawW * Math.max(0, overscanRatio)
  const padY = rawH * Math.max(0, overscanRatio)
  return {
    minX: rawMinX - padX,
    maxX: rawMinX + rawW + padX,
    minY: rawMinY - padY,
    maxY: rawMinY + rawH + padY,
  }
}

/**
 * Selects visible nodes and edges within viewportBounds while always retaining
 * priority entities (selected, searched, path, hovered, focused) and priority edges.
 */
export function selectVisibleGraphElements(
  nodes = [],
  edges = [],
  positions = new Map(),
  viewportBounds,
  priorityNodeIds = new Set(),
  priorityEdgeIds = new Set()
) {
  if (!viewportBounds || nodes.length === 0) {
    return { visibleNodes: nodes, visibleEdges: edges, visibleNodeIds: new Set(nodes.map((n) => n.id)) }
  }
  const { minX, maxX, minY, maxY } = viewportBounds
  const visibleNodes = []
  const visibleNodeIds = new Set()

  for (const node of nodes) {
    const pos = positions.get(node.id)
    if (!pos || !Number.isFinite(pos.x) || !Number.isFinite(pos.y)) continue
    const r = node.type === 'payment' ? 12 : 16
    const inView = pos.x + r >= minX && pos.x - r <= maxX && pos.y + r >= minY && pos.y - r <= maxY
    if (inView || priorityNodeIds.has(node.id)) {
      visibleNodes.push(node)
      visibleNodeIds.add(node.id)
    }
  }

  const visibleEdges = []
  for (const edge of edges) {
    if (priorityEdgeIds.has(edge.id) || visibleNodeIds.has(edge.source) || visibleNodeIds.has(edge.target)) {
      visibleEdges.push(edge)
      continue
    }
    const p1 = positions.get(edge.source)
    const p2 = positions.get(edge.target)
    if (!p1 || !p2) continue
    const eMinX = Math.min(p1.x, p2.x)
    const eMaxX = Math.max(p1.x, p2.x)
    const eMinY = Math.min(p1.y, p2.y)
    const eMaxY = Math.max(p1.y, p2.y)
    if (eMaxX >= minX && eMinX <= maxX && eMaxY >= minY && eMinY <= maxY) {
      visibleEdges.push(edge)
    }
  }

  return { visibleNodes, visibleEdges, visibleNodeIds }
}

/**
 * Deterministic flat-array Uniform Spatial Grid for O(1) cell insertion and fast
 * radius / region / neighbor queries without inner-loop allocations.
 */
export function createSpatialGrid(px, py, n, width = 920, height = 560, cellSize = 110) {
  if (!px || !py || !Number.isFinite(n) || n < 0 || cellSize <= 0) {
    throw new Error('Invalid spatial grid input')
  }
  const safeW = Math.max(1, width)
  const safeH = Math.max(1, height)
  const cols = Math.max(1, Math.ceil(safeW / cellSize))
  const rows = Math.max(1, Math.ceil(safeH / cellSize))
  const numCells = cols * rows
  const head = new Int32Array(numCells).fill(-1)
  const next = new Int32Array(n).fill(-1)
  const cellCount = new Int32Array(numCells)
  const cellSumX = new Float64Array(numCells)
  const cellSumY = new Float64Array(numCells)

  for (let i = 0; i < n; i++) {
    const c = Math.max(0, Math.min(cols - 1, Math.floor(px[i] / cellSize)))
    const r = Math.max(0, Math.min(rows - 1, Math.floor(py[i] / cellSize)))
    const cid = r * cols + c
    next[i] = head[cid]
    head[cid] = i
    cellCount[cid]++
    cellSumX[cid] += px[i]
    cellSumY[cid] += py[i]
  }

  const queryRegion = (minX, maxX, minY, maxY) => {
    const c0 = Math.max(0, Math.min(cols - 1, Math.floor(minX / cellSize)))
    const c1 = Math.max(0, Math.min(cols - 1, Math.floor(maxX / cellSize)))
    const r0 = Math.max(0, Math.min(rows - 1, Math.floor(minY / cellSize)))
    const r1 = Math.max(0, Math.min(rows - 1, Math.floor(maxY / cellSize)))
    const out = []
    for (let r = r0; r <= r1; r++) {
      const rowOff = r * cols
      for (let c = c0; c <= c1; c++) {
        let idx = head[rowOff + c]
        while (idx !== -1) {
          if (px[idx] >= minX && px[idx] <= maxX && py[idx] >= minY && py[idx] <= maxY) {
            out.push(idx)
          }
          idx = next[idx]
        }
      }
    }
    return out
  }

  const queryRadius = (x, y, radius) => {
    const rSq = radius * radius
    const candidates = queryRegion(x - radius, x + radius, y - radius, y + radius)
    return candidates.filter((idx) => {
      const dx = px[idx] - x
      const dy = py[idx] - y
      return dx * dx + dy * dy <= rSq
    })
  }

  return { cols, rows, cellSize, numCells, head, next, cellCount, cellSumX, cellSumY, queryRegion, queryRadius }
}

/**
 * Computes fit-to-screen zoom and pan transform covering all visible nodes and visible labels.
 */
export function computeFitToScreenTransform(
  nodes,
  positions,
  visibleLabelIds = new Set(),
  viewportWidth = 920,
  viewportHeight = 560,
  padding = 36
) {
  if (!nodes || nodes.length === 0 || !positions || positions.size === 0) {
    return { zoom: 1, pan: { x: 0, y: 0 }, bounds: null }
  }
  let minX = Infinity
  let maxX = -Infinity
  let minY = Infinity
  let maxY = -Infinity
  for (const nd of nodes) {
    const p = positions.get(nd.id)
    if (!p || !Number.isFinite(p.x) || !Number.isFinite(p.y)) continue
    const r = nd.type === 'payment' ? 12 : 16
    const hasLabel = visibleLabelIds instanceof Set ? visibleLabelIds.has(nd.id) : false
    const leftPad = hasLabel ? Math.max(r + 4, 30) : r + 4
    const rightPad = hasLabel ? Math.max(r + 4, 30) : r + 4
    const topPad = r + 6
    const bottomPad = hasLabel ? r + 20 : r + 6
    if (p.x - leftPad < minX) minX = p.x - leftPad
    if (p.x + rightPad > maxX) maxX = p.x + rightPad
    if (p.y - topPad < minY) minY = p.y - topPad
    if (p.y + bottomPad > maxY) maxY = p.y + bottomPad
  }
  if (!Number.isFinite(minX)) {
    return { zoom: 1, pan: { x: 0, y: 0 }, bounds: null }
  }
  const boxW = Math.max(40, maxX - minX)
  const boxH = Math.max(40, maxY - minY)
  const availW = Math.max(80, viewportWidth - padding * 2)
  const availH = Math.max(80, viewportHeight - padding * 2)
  const rawZoom = Math.min(availW / boxW, availH / boxH)
  const zoom = +Math.max(0.35, Math.min(1.5, rawZoom)).toFixed(3)
  const boxCx = (minX + maxX) * 0.5
  const boxCy = (minY + maxY) * 0.5
  const pan = {
    x: +(viewportWidth * 0.5 - boxCx * zoom).toFixed(2),
    y: +(viewportHeight * 0.5 - boxCy * zoom).toFixed(2),
  }
  return { zoom, pan, bounds: { minX, maxX, minY, maxY, boxW, boxH } }
}

/**
 * Measures mean and max positional deviation between two layouts (e.g., exact vs spatial approximation).
 */
export function computeLayoutDeviation(nodes, posA, posB) {
  const s = compareLayoutStability(nodes, posA, posB)
  return {
    comparedNodes: s.comparedNodes,
    meanDeviationPx: s.meanDriftPx,
    maxDeviationPx: s.maxDriftPx,
  }
}

/**
 * Deterministic force-directed layout using ID-sorted nodes/edges, flat Float64Arrays,
 * component-separated regional initialization, and degree-aware adaptive repulsion.
 */
export function computeForceLayout(nodes, edges, width = 920, height = 560, iterations = 65, options = {}) {
  const n = nodes.length
  if (n === 0) return new Map()

  const cx = width / 2
  const cy = height / 2
  const radius = Math.min(width, height) * 0.36

  // Sort nodes & edges by ID for 100% permutation-invariant determinism
  const sortedNodes = [...nodes].sort((a, b) => (a.id < b.id ? -1 : a.id > b.id ? 1 : 0))
  const sortedEdges = [...edges].sort((a, b) => (a.id < b.id ? -1 : a.id > b.id ? 1 : 0))

  const px = new Float64Array(n)
  const py = new Float64Array(n)
  const dx = new Float64Array(n)
  const dy = new Float64Array(n)
  const deg = new Int32Array(n)
  const idToIdx = new Map()

  for (let i = 0; i < n; i++) {
    idToIdx.set(sortedNodes[i].id, i)
  }

  const edgeSrc = []
  const edgeDst = []
  for (let e = 0; e < sortedEdges.length; e++) {
    const si = idToIdx.get(sortedEdges[e].source)
    const ti = idToIdx.get(sortedEdges[e].target)
    if (si !== undefined && ti !== undefined && si !== ti) {
      edgeSrc.push(si)
      edgeDst.push(ti)
      deg[si]++
      deg[ti]++
    }
  }
  const m = edgeSrc.length
  const avgDeg = n > 0 ? (2 * m) / n : 0
  const isDense = avgDeg >= 3.2 || (n > 1 && (2 * m) / (n * (n - 1)) >= 0.08)

  // Component-local centering & area-aware non-overlapping shelf bounds
  const enableComponentPacking = options?.enableComponentPacking ?? n <= 500
  const clusters = enableComponentPacking ? discoverClusters({ nodes: sortedNodes, edges: sortedEdges }) : null
  const packing =
    clusters && clusters.length > 1
      ? packComponentRegions(sortedNodes, sortedEdges, width, height, {
          clusters,
          allowViewportExpansion: Boolean(options?.allowViewportExpansion),
        })
      : null

  const effW = packing ? packing.virtualWidth : width
  const effH = packing ? packing.virtualHeight : height
  const targetCx = new Float64Array(n).fill(effW / 2)
  const targetCy = new Float64Array(n).fill(effH / 2)
  const boundMinX = new Float64Array(n).fill(46)
  const boundMaxX = new Float64Array(n).fill(effW - 46)
  const boundMinY = new Float64Array(n).fill(46)
  const boundMaxY = new Float64Array(n).fill(effH - 46)

  if (packing && packing.regions.length > 1) {
    for (const region of packing.regions) {
      const compCx = region.cx
      const compCy = region.cy
      const padX = Math.min(12, Math.max(4, region.w * 0.12))
      const padY = Math.min(12, Math.max(4, region.h * 0.12))
      const bMinX = Math.min(compCx, region.minX + padX)
      const bMaxX = Math.max(compCx, region.maxX - padX)
      const bMinY = Math.min(compCy, region.minY + padY)
      const bMaxY = Math.max(compCy, region.maxY - padY)
      const rx = Math.max(2, (bMaxX - bMinX) * 0.42)
      const ry = Math.max(2, (bMaxY - bMinY) * 0.42)
      const cIds = [...region.nodeIds].sort()
      cIds.forEach((nid, k) => {
        const idx = idToIdx.get(nid)
        targetCx[idx] = compCx
        targetCy[idx] = compCy
        boundMinX[idx] = bMinX
        boundMaxX[idx] = bMaxX
        boundMinY[idx] = bMinY
        boundMaxY[idx] = bMaxY
        if (cIds.length === 1) {
          px[idx] = compCx
          py[idx] = compCy
        } else if (cIds.length === 2) {
          px[idx] = compCx + (k === 0 ? -rx * 0.75 : rx * 0.75)
          py[idx] = compCy
        } else {
          const angle = (2 * Math.PI * k) / cIds.length
          px[idx] = compCx + Math.cos(angle) * rx * 0.85
          py[idx] = compCy + Math.sin(angle) * ry * 0.85
        }
      })
    }
    if (options?.layoutDiagnosticsOut) {
      Object.assign(options.layoutDiagnosticsOut, {
        packingStatus: packing.packingStatus,
        virtualWidth: packing.virtualWidth,
        virtualHeight: packing.virtualHeight,
        expanded: packing.expanded,
        compressionRatio: packing.compressionRatio,
        componentCount: packing.regions.length,
      })
    }
  } else {
    const useCoarseSeeding = options?.useCoarseSeeding ?? n > 1500
    if (useCoarseSeeding) {
      applyCoarseGridSeeding(px, py, deg, n, width, height)
    } else {
      for (let i = 0; i < n; i++) {
        const angle = (2 * Math.PI * i) / n
        const ring = deg[i] >= 4 ? 0.38 : 0.68 + (i % 3) * 0.14
        px[i] = cx + Math.cos(angle) * radius * ring
        py[i] = cy + Math.sin(angle) * radius * ring
      }
    }
    if (options?.layoutDiagnosticsOut) {
      Object.assign(options.layoutDiagnosticsOut, {
        packingStatus: 'SINGLE_OR_UNPACKED',
        seedingMode: useCoarseSeeding ? 'COARSE_GRID' : 'RING',
        virtualWidth: width,
        virtualHeight: height,
        expanded: false,
        compressionRatio: 1,
        componentCount: clusters ? clusters.length : null,
      })
    }
  }

  const forcedStep = options?.stride
  const effectiveIters =
    options?.effectiveItersOverride ??
    (n > 5000 && (options?.useCoarseSeeding ?? true) ? 10 : n > 1500 ? 14 : n > 300 ? 22 : iterations)
  const step = forcedStep ?? (n > 2000 ? 8 : n > 800 ? 4 : n > 250 ? 2 : 1)
  const densityBoost = isDense ? 1.35 : 1.0
  const kRepulse = (n > 200 ? 1800 : 3200) * step * densityBoost
  const kAttract = isDense ? 0.045 : 0.06
  const idealLen = isDense ? 120 : n > 120 ? 75 : 105

  // Cap hub exact repulsion to 8 hubs for N > 800 to preserve 1k/2k speed
  const maxHubs = n > 800 ? 8 : 16
  const hubIndices = []
  if (step > 1) {
    for (let i = 0; i < n; i++) {
      if (deg[i] >= 3) hubIndices.push(i)
    }
    if (hubIndices.length > maxHubs) {
      hubIndices.sort((a, b) => deg[b] - deg[a])
      hubIndices.length = maxHubs
    }
  }
  const hubSet = new Set(hubIndices)

  const graphDensity = n > 1 ? (2 * m) / (n * (n - 1)) : 0
  const selectedAlgo = selectRepulsionAlgorithm({ nodeCount: n, density: graphDensity }, options)
  const useBarnesHut = selectedAlgo === 'BARNES_HUT'
  const useSpatialGrid = selectedAlgo === 'SPATIAL_GRID'
  const bhTheta = Number.isFinite(options?.theta) ? options.theta : n > 5000 ? 0.85 : 0.7
  const adaptiveTheta = Boolean(options?.adaptiveTheta) && !Number.isFinite(options?.theta)
  const useReusableQuadtree = options?.useReusableQuadtree !== false
  const qtPool = useBarnesHut && useReusableQuadtree ? createQuadtreeBufferPool(Math.max(64, n * 3 + 16)) : null
  const enableEarlyStop = Boolean(options?.enableEarlyStop)
  const convergenceThreshold = Number.isFinite(options?.convergenceThreshold) ? options.convergenceThreshold : 0.65
  const minEarlyStopIter = Math.min(8, effectiveIters)
  const cellSize = n > 2000 ? 48 : n > 800 ? 64 : 96
  const gridCols = useSpatialGrid ? Math.max(1, Math.ceil(effW / cellSize)) : 1
  const gridRows = useSpatialGrid ? Math.max(1, Math.ceil(effH / cellSize)) : 1
  const gridNumCells = gridCols * gridRows
  const gridHead = useSpatialGrid ? new Int32Array(gridNumCells) : null
  const gridNext = useSpatialGrid ? new Int32Array(n) : null
  const cellCount = useSpatialGrid ? new Int32Array(gridNumCells) : null
  const cellSumX = useSpatialGrid ? new Float64Array(gridNumCells) : null
  const cellSumY = useSpatialGrid ? new Float64Array(gridNumCells) : null
  const nonEmptyCells = useSpatialGrid ? new Int32Array(gridNumCells) : null
  const nodeCellCol = useSpatialGrid ? new Int32Array(n) : null
  const nodeCellRow = useSpatialGrid ? new Int32Array(n) : null
  const nonEmptyCol = useSpatialGrid ? new Int32Array(gridNumCells) : null
  const nonEmptyRow = useSpatialGrid ? new Int32Array(gridNumCells) : null

  if (options?.layoutDiagnosticsOut) {
    options.layoutDiagnosticsOut.repulsionMode = selectedAlgo
  }

  let iterationsExecuted = 0
  for (let iter = 0; iter < effectiveIters; iter++) {
    iterationsExecuted++
    dx.fill(0)
    dy.fill(0)
    const phase = step > 1 ? iter % step : 0

    if (useBarnesHut) {
      const baseRepulse = (n > 200 ? 1800 : 3200) * densityBoost
      const iterTheta = adaptiveTheta ? (iter < effectiveIters * 0.5 ? 0.85 : 0.7) : bhTheta
      const tree = buildBarnesHutQuadtree(px, py, n, qtPool)
      tree.computeForces(dx, dy, baseRepulse, iterTheta)
    } else if (useSpatialGrid) {
      gridHead.fill(-1)
      cellCount.fill(0)
      cellSumX.fill(0)
      cellSumY.fill(0)
      for (let i = 0; i < n; i++) {
        const c = Math.max(0, Math.min(gridCols - 1, Math.floor(px[i] / cellSize)))
        const r = Math.max(0, Math.min(gridRows - 1, Math.floor(py[i] / cellSize)))
        nodeCellCol[i] = c
        nodeCellRow[i] = r
        const cid = r * gridCols + c
        gridNext[i] = gridHead[cid]
        gridHead[cid] = i
        cellCount[cid]++
        cellSumX[cid] += px[i]
        cellSumY[cid] += py[i]
      }
      let activeCount = 0
      for (let r = 0; r < gridRows; r++) {
        const rowOff = r * gridCols
        for (let c = 0; c < gridCols; c++) {
          const cid = rowOff + c
          if (cellCount[cid] > 0) {
            nonEmptyCells[activeCount] = cid
            nonEmptyCol[activeCount] = c
            nonEmptyRow[activeCount] = r
            activeCount++
          }
        }
      }
      const baseRepulse = (n > 200 ? 1800 : 3200) * densityBoost
      for (let i = 0; i < n; i++) {
        const xi = px[i]
        const yi = py[i]
        const ci = nodeCellCol[i]
        const ri = nodeCellRow[i]
        let dxi = 0
        let dyi = 0
        const r0 = Math.max(0, ri - 1)
        const r1 = Math.min(gridRows - 1, ri + 1)
        const c0 = Math.max(0, ci - 1)
        const c1 = Math.min(gridCols - 1, ci + 1)
        // Near-field exact repulsion (3x3 neighborhood)
        for (let rr = r0; rr <= r1; rr++) {
          const rowOff = rr * gridCols
          for (let cc = c0; cc <= c1; cc++) {
            let j = gridHead[rowOff + cc]
            while (j !== -1) {
              if (j > i) {
                const rx = xi - px[j]
                const ry = yi - py[j]
                const distSq = rx * rx + ry * ry + 0.01
                const invDist = 1 / Math.sqrt(distSq)
                const force = baseRepulse / distSq
                const fx = rx * invDist * force
                const fy = ry * invDist * force
                dxi += fx
                dyi += fy
                dx[j] -= fx
                dy[j] -= fy
              }
              j = gridNext[j]
            }
          }
        }
        // Far-field cell-centroid approximation (every 4th iteration to avoid O(N*C) bottleneck)
        if ((iter & 3) === 0) {
          for (let a = 0; a < activeCount; a++) {
            if (Math.abs(nonEmptyCol[a] - ci) <= 1 && Math.abs(nonEmptyRow[a] - ri) <= 1) continue
            const cid = nonEmptyCells[a]
            const cnt = cellCount[cid]
            const rx = xi - cellSumX[cid] / cnt
            const ry = yi - cellSumY[cid] / cnt
            const distSq = rx * rx + ry * ry + 0.01
            const invDist = 1 / Math.sqrt(distSq)
            const force = (baseRepulse * cnt) / distSq
            dxi += rx * invDist * force
            dyi += ry * invDist * force
          }
        }
        dx[i] += dxi
        dy[i] += dyi
      }
    } else {
      for (let i = 0; i < n; i++) {
        const xi = px[i]
        const yi = py[i]
        let dxi = dx[i]
        let dyi = dy[i]
        const startJ = i + 1 + ((phase + i) % step)
        for (let j = startJ; j < n; j += step) {
          const rx = xi - px[j]
          const ry = yi - py[j]
          const distSq = rx * rx + ry * ry + 0.01
          const invDist = 1 / Math.sqrt(distSq)
          const force = kRepulse / distSq
          const fx = rx * invDist * force
          const fy = ry * invDist * force
          dxi += fx
          dyi += fy
          dx[j] -= fx
          dy[j] -= fy
        }
        if (hubIndices.length > 0 && !hubSet.has(i)) {
          const hubForceBase = (n > 200 ? 1800 : 3200) * densityBoost
          for (let h = 0; h < hubIndices.length; h++) {
            const j = hubIndices[h]
            const rx = xi - px[j]
            const ry = yi - py[j]
            const distSq = rx * rx + ry * ry + 0.01
            const invDist = 1 / Math.sqrt(distSq)
            const force = hubForceBase / distSq
            dxi += rx * invDist * force
            dyi += ry * invDist * force
          }
        }
        dx[i] = dxi
        dy[i] = dyi
      }
    }

    for (let e = 0; e < m; e++) {
      const si = edgeSrc[e]
      const ti = edgeDst[e]
      const rx = px[ti] - px[si]
      const ry = py[ti] - py[si]
      const dist = Math.sqrt(rx * rx + ry * ry) + 0.01
      const delta = ((dist - idealLen) * kAttract) / dist
      const fx = rx * delta
      const fy = ry * delta
      dx[si] += fx
      dy[si] += fy
      dx[ti] -= fx
      dy[ti] -= fy
    }

    const maxStep = Math.max(4, 18 * (1 - iter / effectiveIters))
    const centerPull = clusters && clusters.length > 1 ? 0.035 : 0.015
    let maxMove = 0
    for (let i = 0; i < n; i++) {
      const vx = dx[i] + (targetCx[i] - px[i]) * centerPull
      const vy = dy[i] + (targetCy[i] - py[i]) * centerPull
      const mag = Math.sqrt(vx * vx + vy * vy) || 1
      const scale = mag > maxStep ? maxStep / mag : 1
      const stepX = vx * scale
      const stepY = vy * scale
      const nx = px[i] + stepX
      const ny = py[i] + stepY
      const cxClamped = nx < boundMinX[i] ? boundMinX[i] : nx > boundMaxX[i] ? boundMaxX[i] : nx
      const cyClamped = ny < boundMinY[i] ? boundMinY[i] : ny > boundMaxY[i] ? boundMaxY[i] : ny
      const moveDist = Math.abs(cxClamped - px[i]) + Math.abs(cyClamped - py[i])
      if (moveDist > maxMove) maxMove = moveDist
      px[i] = cxClamped
      py[i] = cyClamped
    }
    if (enableEarlyStop && iter + 1 >= minEarlyStopIter && maxMove < convergenceThreshold) {
      break
    }
  }

  if (options?.layoutDiagnosticsOut) {
    options.layoutDiagnosticsOut.iterationsExecuted = iterationsExecuted
    options.layoutDiagnosticsOut.thetaUsed = bhTheta
    options.layoutDiagnosticsOut.quadtreeReuses = qtPool ? qtPool.reuses : 0
    options.layoutDiagnosticsOut.quadtreeAllocations = qtPool ? qtPool.allocations : 0
  }

  const positions = new Map()
  for (let i = 0; i < n; i++) {
    positions.set(sortedNodes[i].id, { x: px[i], y: py[i] })
  }
  return positions
}

/**
 * Incremental deterministic layout for neighborhood expansion:
 * preserves existing node positions (0 px drift) and places newly added nodes
 * around their parent entity using overlap-minimizing candidate search.
 */
export function computeIncrementalLayout(nodes, edges, existingPositions, width = 920, height = 560, diagnosticsOut = null, options = {}) {
  if (!existingPositions || existingPositions.size === 0) {
    return computeForceLayout(nodes, edges, width, height, 65, options)
  }

  const allowViewportExpansion = options?.allowViewportExpansion !== false
  const sortedNodes = [...nodes].sort((a, b) => (a.id < b.id ? -1 : a.id > b.id ? 1 : 0))
  const sortedEdges = [...edges].sort((a, b) => (a.id < b.id ? -1 : a.id > b.id ? 1 : 0))

  const positions = new Map()
  const newNodes = []
  for (const node of sortedNodes) {
    const prev = existingPositions.get(node.id)
    if (prev && Number.isFinite(prev.x) && Number.isFinite(prev.y)) {
      positions.set(node.id, { x: prev.x, y: prev.y })
    } else {
      newNodes.push(node)
    }
  }

  if (newNodes.length === 0) {
    if (diagnosticsOut) Object.assign(diagnosticsOut, { placementStatus: 'NO_NEW_NODES', overlapPlacedCount: 0, virtualWidth: width, virtualHeight: height })
    return positions
  }

  const parentPositions = new Map()
  for (const e of sortedEdges) {
    if (!positions.has(e.source) && positions.has(e.target)) {
      if (!parentPositions.has(e.source)) parentPositions.set(e.source, [])
      parentPositions.get(e.source).push(positions.get(e.target))
    } else if (!positions.has(e.target) && positions.has(e.source)) {
      if (!parentPositions.has(e.target)) parentPositions.set(e.target, [])
      parentPositions.get(e.target).push(positions.get(e.source))
    }
  }

  let effW = width
  let effH = height
  let expandedViewport = false
  const cx = width / 2
  const cy = height / 2
  const placedCoords = Array.from(positions.values())
  let overlapPlacedCount = 0

  const searchRings = (anchor, baseAngle, boundW, boundH, rings) => {
    let bestPos = null
    let bestMinDist = -1
    for (const r of rings) {
      for (let aStep = 0; aStep < 16; aStep++) {
        const angle = baseAngle + (aStep * Math.PI) / 8
        const candX = Math.max(46, Math.min(boundW - 46, anchor.x + Math.cos(angle) * r))
        const candY = Math.max(46, Math.min(boundH - 46, anchor.y + Math.sin(angle) * r))
        let minD = Infinity
        for (let p = 0; p < placedCoords.length; p++) {
          const d = Math.hypot(candX - placedCoords[p].x, candY - placedCoords[p].y)
          if (d < minD) minD = d
        }
        if (minD > bestMinDist) {
          bestMinDist = minD
          bestPos = { x: candX, y: candY }
        }
        if (minD >= 40) return { bestPos, bestMinDist }
      }
    }
    return { bestPos, bestMinDist }
  }

  newNodes.forEach((node, idx) => {
    const parents = parentPositions.get(node.id)
    let anchor = { x: cx, y: cy }
    if (parents && parents.length > 0) {
      anchor = {
        x: parents.reduce((s, p) => s + p.x, 0) / parents.length,
        y: parents.reduce((s, p) => s + p.y, 0) / parents.length,
      }
    }
    const baseAngle = (2 * Math.PI * idx) / Math.max(1, newNodes.length)
    let { bestPos, bestMinDist } = searchRings(anchor, baseAngle, effW, effH, [56, 88, 122, 160, 210])

    // If dense region has no collision-free slot within current bounds, expand virtual viewport and retry
    if (bestMinDist < 32 && allowViewportExpansion) {
      for (const scale of [1.35, 1.8]) {
        const tryW = Math.ceil(width * scale)
        const tryH = Math.ceil(height * scale)
        const perimeterAnchor = { x: tryW - 76, y: 76 + ((idx * 44) % Math.max(100, tryH - 152)) }
        const retry = searchRings(perimeterAnchor, baseAngle, tryW, tryH, [0, 44, 88, 140])
        if (retry.bestMinDist > bestMinDist) {
          bestMinDist = retry.bestMinDist
          bestPos = retry.bestPos
        }
        if (retry.bestMinDist >= 32) {
          effW = Math.max(effW, tryW)
          effH = Math.max(effH, tryH)
          expandedViewport = true
          break
        }
      }
    }

    if (bestMinDist < 32) overlapPlacedCount++
    positions.set(node.id, bestPos)
    placedCoords.push(bestPos)
  })

  if (diagnosticsOut) {
    const placementStatus =
      overlapPlacedCount === 0
        ? expandedViewport
          ? 'PLACED_EXPANDED_VIEWPORT'
          : 'PLACED_OPTIMAL'
        : overlapPlacedCount <= 2
          ? 'PLACED_FALLBACK_BOUNDED'
          : 'PLACEMENT_REQUIRES_RELAYOUT'
    Object.assign(diagnosticsOut, {
      placementStatus,
      newNodesCount: newNodes.length,
      overlapPlacedCount,
      virtualWidth: effW,
      virtualHeight: effH,
      expanded: expandedViewport,
    })
  }

  return positions
}

function segmentsIntersect(ax, ay, bx, by, cx, cy, dx, dy) {
  const ccw = (p1x, p1y, p2x, p2y, p3x, p3y) => (p3y - p1y) * (p2x - p1x) > (p2y - p1y) * (p3x - p1x)
  return ccw(ax, ay, cx, cy, dx, dy) !== ccw(bx, by, cx, cy, dx, dy) && ccw(ax, ay, bx, by, cx, cy) !== ccw(ax, ay, bx, by, dx, dy)
}

/**
 * Computes quantitative layout quality metrics:
 * node overlaps, min/avg node distance, edge crossings, edge lengths,
 * boundary violations, and component separation.
 */
export function computeLayoutQualityMetrics(nodes, edges, positions, width = 920, height = 560, overlapRadius = 16) {
  const n = nodes.length
  const tolerance = overlapRadius * 2
  let overlapCount = 0
  let minNodeDist = Infinity
  let sumNodeDist = 0
  let pairCount = 0
  let boundaryViolations = 0

  const coords = []
  for (const node of nodes) {
    const p = positions.get(node.id)
    if (!p || !Number.isFinite(p.x) || !Number.isFinite(p.y)) continue
    coords.push({ id: node.id, x: p.x, y: p.y })
    if (p.x < 20 || p.x > width - 20 || p.y < 20 || p.y > height - 20) {
      boundaryViolations++
    }
  }

  const sampleStep = coords.length > 500 ? Math.ceil(coords.length / 250) : 1
  const nnDists = new Float64Array(coords.length).fill(Infinity)
  let labelCollisionCount = 0
  for (let i = 0; i < coords.length; i++) {
    for (let j = i + 1; j < coords.length; j += sampleStep) {
      const d = Math.hypot(coords[i].x - coords[j].x, coords[i].y - coords[j].y)
      if (d < tolerance) overlapCount++
      if (d < minNodeDist) minNodeDist = d
      if (d < nnDists[i]) nnDists[i] = d
      if (d < nnDists[j]) nnDists[j] = d
      sumNodeDist += d
      pairCount++
      // Label bounding box collision: ~56px wide x 14px tall centered at (x, y+24)
      if (sampleStep === 1 && Math.abs(coords[i].x - coords[j].x) < 56 && Math.abs(coords[i].y - coords[j].y) < 14) {
        labelCollisionCount++
      }
    }
  }
  let nnSum = 0
  let nnCount = 0
  for (let i = 0; i < coords.length; i++) {
    if (Number.isFinite(nnDists[i])) {
      nnSum += nnDists[i]
      nnCount++
    }
  }

  const edgeLengths = []
  const resolvedEdges = []
  const adj = new Map(nodes.map((nd) => [nd.id, []]))
  for (const e of edges) {
    const p1 = positions.get(e.source)
    const p2 = positions.get(e.target)
    if (!p1 || !p2) continue
    edgeLengths.push(Math.hypot(p2.x - p1.x, p2.y - p1.y))
    resolvedEdges.push({ source: e.source, target: e.target, p1, p2 })
    if (adj.has(e.source)) adj.get(e.source).push(e.target)
    if (adj.has(e.target)) adj.get(e.target).push(e.source)
  }

  let hubNeighborOverlapCount = 0
  for (const [, nbrs] of adj.entries()) {
    if (nbrs.length < 4) continue
    for (let i = 0; i < nbrs.length; i++) {
      const pi = positions.get(nbrs[i])
      if (!pi) continue
      for (let j = i + 1; j < nbrs.length; j++) {
        const pj = positions.get(nbrs[j])
        if (pj && Math.hypot(pi.x - pj.x, pi.y - pj.y) < tolerance) hubNeighborOverlapCount++
      }
    }
  }

  let componentOverlapCount = 0
  if (n <= 500) {
    const comps = discoverClusters({ nodes, edges })
    if (comps.length > 1) {
      const boxes = comps.map((c) => {
        let minX = Infinity, maxX = -Infinity, minY = Infinity, maxY = -Infinity
        for (const id of c.nodeIds) {
          const p = positions.get(id)
          if (!p) continue
          if (p.x < minX) minX = p.x
          if (p.x > maxX) maxX = p.x
          if (p.y < minY) minY = p.y
          if (p.y > maxY) maxY = p.y
        }
        return { minX: minX - overlapRadius, maxX: maxX + overlapRadius, minY: minY - overlapRadius, maxY: maxY + overlapRadius }
      })
      for (let i = 0; i < boxes.length; i++) {
        for (let j = i + 1; j < boxes.length; j++) {
          const a = boxes[i], b = boxes[j]
          if (a.minX < b.maxX && a.maxX > b.minX && a.minY < b.maxY && a.maxY > b.minY) componentOverlapCount++
        }
      }
    }
  }

  let edgeCrossings = 0
  if (resolvedEdges.length <= 400) {
    for (let i = 0; i < resolvedEdges.length; i++) {
      const e1 = resolvedEdges[i]
      for (let j = i + 1; j < resolvedEdges.length; j++) {
        const e2 = resolvedEdges[j]
        if (e1.source === e2.source || e1.source === e2.target || e1.target === e2.source || e1.target === e2.target) continue
        if (segmentsIntersect(e1.p1.x, e1.p1.y, e1.p2.x, e1.p2.y, e2.p1.x, e2.p1.y, e2.p2.x, e2.p2.y)) {
          edgeCrossings++
        }
      }
    }
  }

  edgeLengths.sort((a, b) => a - b)
  const meanEdgeLen = edgeLengths.length > 0 ? edgeLengths.reduce((s, v) => s + v, 0) / edgeLengths.length : 0
  const medianEdgeLen = edgeLengths.length > 0 ? edgeLengths[Math.floor(edgeLengths.length / 2)] : 0
  const maxEdgeLen = edgeLengths.length > 0 ? edgeLengths[edgeLengths.length - 1] : 0

  return {
    nodeCount: n,
    edgeCount: resolvedEdges.length,
    overlapCount,
    minNodeDistancePx: minNodeDist === Infinity ? 0 : +minNodeDist.toFixed(2),
    meanNearestNeighborDistancePx: nnCount > 0 ? +(nnSum / nnCount).toFixed(2) : 0,
    avgNodeDistancePx: pairCount > 0 ? +(sumNodeDist / pairCount).toFixed(2) : 0,
    edgeCrossings: resolvedEdges.length <= 400 ? edgeCrossings : null,
    meanEdgeLengthPx: +meanEdgeLen.toFixed(2),
    medianEdgeLengthPx: +medianEdgeLen.toFixed(2),
    maxEdgeLengthPx: +maxEdgeLen.toFixed(2),
    componentOverlapCount,
    labelCollisionCount,
    hubNeighborOverlapCount,
    boundaryViolations,
  }
}

export function compareLayoutStability(nodes, posA, posB) {
  let maxDrift = 0
  let sumDrift = 0
  let count = 0
  for (const n of nodes) {
    const a = posA.get(n.id)
    const b = posB.get(n.id)
    if (!a || !b) continue
    const d = Math.hypot(a.x - b.x, a.y - b.y)
    if (d > maxDrift) maxDrift = d
    sumDrift += d
    count++
  }
  return {
    comparedNodes: count,
    maxDriftPx: +maxDrift.toFixed(4),
    meanDriftPx: count > 0 ? +(sumDrift / count).toFixed(4) : 0,
  }
}

/**
 * Deterministic priority-based label collision resolution.
 * Always keeps selected, searched, and path labels visible; suppresses lower-priority
 * colliding labels so entity names stay readable without hiding critical nodes.
 */
export function computeVisibleLabels(nodes, edges, positions, options = {}) {
  const {
    selectedNodeId = null,
    highlightedIds = new Set(),
    pathNodeIds = [],
    investigationNodeIds = [],
    zoom = 1,
  } = options
  const pathSet = new Set(pathNodeIds || [])
  const invSet = new Set(investigationNodeIds || [])
  const deg = new Map(nodes.map((nd) => [nd.id, 0]))
  for (const e of edges) {
    if (deg.has(e.source)) deg.set(e.source, deg.get(e.source) + 1)
    if (deg.has(e.target)) deg.set(e.target, deg.get(e.target) + 1)
  }

  const scored = nodes.map((nd) => {
    const d = deg.get(nd.id) || 0
    const isCritical = nd.id === selectedNodeId || highlightedIds.has(nd.id) || pathSet.has(nd.id)
    const isInv = invSet.has(nd.id)
    const isPriority = isCritical || isInv
    const priorityScore = isCritical ? 10000 : isInv ? 5000 : d >= 3 ? 1000 + d : d
    return { id: nd.id, deg: d, isPriority, priorityScore }
  })
  scored.sort((a, b) => b.priorityScore - a.priorityScore || (a.id < b.id ? -1 : a.id > b.id ? 1 : 0))

  const effZoom = Math.max(0.5, zoom)
  const zoomFactor = effZoom <= 0.75 ? effZoom * 0.9 : effZoom
  const boxW = 56 / zoomFactor
  const boxH = 14 / zoomFactor
  const acceptedBoxes = []
  const visibleIds = new Set()
  let labelCollisionsAfter = 0

  for (const item of scored) {
    const p = positions.get(item.id)
    if (!p) continue
    const x = p.x
    const y = p.y + 24
    let collides = false
    for (let k = 0; k < acceptedBoxes.length; k++) {
      const b = acceptedBoxes[k]
      if (Math.abs(x - b.x) < boxW && Math.abs(y - b.y) < boxH) {
        collides = true
        break
      }
    }
    if (!collides || item.isPriority) {
      if (collides) labelCollisionsAfter++
      visibleIds.add(item.id)
      acceptedBoxes.push({ x, y })
    }
  }

  return {
    visibleIds,
    stats: {
      totalLabels: nodes.length,
      visibleLabels: visibleIds.size,
      suppressedLabels: nodes.length - visibleIds.size,
      labelCollisionsAfter,
      zoomLevel: +effZoom.toFixed(2),
      selectedVisible: selectedNodeId ? visibleIds.has(selectedNodeId) : true,
      searchVisible: Array.from(highlightedIds).every((id) => visibleIds.has(id)),
      hubVisible: scored.filter((s) => s.deg >= 3).every((s) => visibleIds.has(s.id)),
    },
  }
}

export const CLUSTER_PALETTE = [
  '#38bdf8',
  '#a78bfa',
  '#34d399',
  '#fbbf24',
  '#f472b6',
  '#818cf8',
  '#2dd4bf',
]

/**
 * Deterministic BFS connected-components cluster discovery.
 */
export function discoverClusters(graph) {
  const nodes = graph?.nodes || []
  const edges = graph?.edges || []
  const nodeMap = new Map(nodes.map((n) => [n.id, n]))
  const adj = new Map()
  for (const n of nodes) adj.set(n.id, [])
  for (const e of edges) {
    if (adj.has(e.source) && adj.has(e.target)) {
      adj.get(e.source).push(e)
      adj.get(e.target).push(e)
    }
  }

  const visited = new Set()
  const clusters = []
  let idx = 1

  for (const n of nodes) {
    if (visited.has(n.id)) continue
    const compIds = []
    const queue = [n.id]
    visited.add(n.id)
    while (queue.length > 0) {
      const curr = queue.shift()
      compIds.push(curr)
      for (const e of adj.get(curr) || []) {
        const other = e.source === curr ? e.target : e.source
        if (!visited.has(other)) {
          visited.add(other)
          queue.push(other)
        }
      }
    }

    const compSet = new Set(compIds)
    const compEdges = edges.filter((e) => compSet.has(e.source) && compSet.has(e.target))
    const cnt = compIds.length
    const m = compEdges.length
    const density = cnt > 1 ? +((2 * m) / (cnt * (cnt - 1))).toFixed(4) : 0
    const entitiesByType = {}
    for (const id of compIds) {
      const t = nodeMap.get(id)?.type || 'unknown'
      entitiesByType[t] = (entitiesByType[t] || 0) + 1
    }

    clusters.push({
      clusterId: `CLUSTER-${idx++}`,
      nodeCount: cnt,
      edgeCount: m,
      density,
      isolated: cnt === 1 && m === 0,
      nodeIds: compIds,
      edgeIds: compEdges.map((e) => e.id),
      entitiesByType,
    })
  }

  clusters.sort((a, b) => b.nodeCount - a.nodeCount)
  return clusters
}

/**
 * Deterministic BFS shortest path between startId and targetId.
 */
export function findShortestPath(graph, startId, targetId, mode = 'UNDIRECTED') {
  const traversalMode = String(mode || 'UNDIRECTED').toUpperCase()
  const nodes = graph?.nodes || []
  const edges = graph?.edges || []
  const nodeIds = new Set(nodes.map((n) => n.id))
  if (!nodeIds.has(startId) || !nodeIds.has(targetId)) {
    return { traversalMode, found: false, pathLength: 0, pathNodeIds: [], pathEdgeIds: [], steps: [] }
  }
  if (startId === targetId) {
    return { traversalMode, found: true, pathLength: 0, pathNodeIds: [startId], pathEdgeIds: [], steps: [] }
  }

  const adj = new Map()
  for (const id of nodeIds) adj.set(id, [])
  for (const e of edges) {
    if (adj.has(e.source) && adj.has(e.target)) {
      adj.get(e.source).push(e)
      adj.get(e.target).push(e)
    }
  }

  const prevNode = new Map()
  const prevEdge = new Map()
  const prevDir = new Map()
  const visited = new Set([startId])
  const queue = [startId]
  let found = false

  while (queue.length > 0 && !found) {
    const curr = queue.shift()
    for (const e of adj.get(curr) || []) {
      const isForward = e.source === curr
      if (traversalMode === 'DIRECTED' && !isForward) continue
      const next = isForward ? e.target : e.source
      if (!visited.has(next)) {
        visited.add(next)
        prevNode.set(next, curr)
        prevEdge.set(next, e)
        prevDir.set(next, isForward ? 'FORWARD' : 'REVERSE')
        if (next === targetId) {
          found = true
          break
        }
        queue.push(next)
      }
    }
  }

  if (!found) {
    return { traversalMode, found: false, pathLength: 0, pathNodeIds: [], pathEdgeIds: [], steps: [] }
  }

  const pathNodeIds = []
  const pathEdgeIds = []
  const steps = []
  let curr = targetId
  while (curr !== startId) {
    pathNodeIds.push(curr)
    const parent = prevNode.get(curr)
    const edge = prevEdge.get(curr)
    const direction = prevDir.get(curr)
    pathEdgeIds.push(edge.id)
    steps.push({ fromId: parent, edgeId: edge.id, relationshipType: edge.type, direction, toId: curr })
    curr = parent
  }
  pathNodeIds.push(startId)
  pathNodeIds.reverse()
  pathEdgeIds.reverse()
  steps.reverse()

  return { traversalMode, found: true, pathLength: pathEdgeIds.length, pathNodeIds, pathEdgeIds, steps }
}

/**
 * Computes graph analytics (degree distribution, in/out degree, density, isolated count, top-degree entities).
 */
export function computeGraphAnalytics(graph) {
  const nodes = graph?.nodes || []
  const edges = graph?.edges || []
  const n = nodes.length
  const m = edges.length
  const clusters = discoverClusters(graph)
  const degrees = new Map(nodes.map((node) => [node.id, 0]))
  const inDegrees = new Map(nodes.map((node) => [node.id, 0]))
  const outDegrees = new Map(nodes.map((node) => [node.id, 0]))
  for (const e of edges) {
    if (degrees.has(e.source)) {
      degrees.set(e.source, degrees.get(e.source) + 1)
      outDegrees.set(e.source, outDegrees.get(e.source) + 1)
    }
    if (degrees.has(e.target)) {
      degrees.set(e.target, degrees.get(e.target) + 1)
      inDegrees.set(e.target, inDegrees.get(e.target) + 1)
    }
  }

  let isolatedNodeCount = 0
  for (const deg of degrees.values()) {
    if (deg === 0) isolatedNodeCount++
  }

  const topDegreeEntities = nodes
    .map((node) => {
      const degree = degrees.get(node.id) || 0
      return {
        id: node.id,
        type: node.type,
        label: node.label,
        degree,
        inDegree: inDegrees.get(node.id) || 0,
        outDegree: outDegrees.get(node.id) || 0,
        degreeCentrality: n > 1 ? +(degree / (n - 1)).toFixed(4) : 0,
      }
    })
    .sort((a, b) => b.degree - a.degree)
    .slice(0, 10)

  return {
    totalNodes: n,
    totalEdges: m,
    connectedComponents: clusters.length,
    isolatedNodeCount,
    graphDensity: n > 1 ? +((2 * m) / (n * (n - 1))).toFixed(4) : 0,
    averageDegree: n > 0 ? +((2 * m) / n).toFixed(2) : 0,
    topDegreeEntities,
  }
}
