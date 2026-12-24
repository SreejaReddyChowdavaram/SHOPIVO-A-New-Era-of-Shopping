import React, { forwardRef, memo, useEffect, useImperativeHandle, useMemo, useRef, useState } from 'react'
import { ZoomIn, ZoomOut, Maximize2, RotateCcw, Sparkles, GitBranch, Minimize2 } from 'lucide-react'
import {
  ENTITY_TYPES,
  CLUSTER_PALETTE,
  classifyGraphDensity,
  computeFitToScreenTransform,
  computeForceLayout,
  computeIncrementalLayout,
  computeNodeCenteringPan,
  computeViewportBounds,
  computeVisibleLabels,
  findNextSpatialFocusNode,
  selectRendererMode,
  selectVisibleGraphElements,
} from '@/utils/fraudNetworkGraph'

const TYPE_META = Object.fromEntries(ENTITY_TYPES.map((t) => [t.key, t]))

function polygonPoints(cx, cy, r, sides, rotationDeg = -90) {
  const pts = []
  for (let i = 0; i < sides; i++) {
    const rad = ((rotationDeg + (360 * i) / sides) * Math.PI) / 180
    pts.push(`${(cx + r * Math.cos(rad)).toFixed(1)},${(cy + r * Math.sin(rad)).toFixed(1)}`)
  }
  return pts.join(' ')
}

function renderNodeShape(node, x, y, isSelected, isHighlighted, isInPath, clusterRingColor, showResearchLayer) {
  const meta = TYPE_META[node.type] || { color: '#64748b', shape: 'circle' }
  const r = node.type === 'payment' ? 12 : 16
  const stroke = isSelected
    ? '#ffffff'
    : isInPath
      ? '#10b981'
      : isHighlighted
        ? '#facc15'
        : clusterRingColor || 'rgba(15,23,42,0.5)'
  const strokeWidth = isSelected || isInPath ? 3 : isHighlighted || clusterRingColor ? 2.5 : 1.5
  const fill = meta.color
  const hasSignal = Boolean(node.properties?.researchSignal)

  return (
    <g>
      {clusterRingColor && (
        <circle cx={x} cy={y} r={r + 5} fill="none" stroke={clusterRingColor} strokeWidth={1.6} strokeDasharray="3 2" opacity={0.85} />
      )}
      {meta.shape === 'circle' && <circle cx={x} cy={y} r={r} fill={fill} stroke={stroke} strokeWidth={strokeWidth} />}
      {meta.shape === 'small-circle' && <circle cx={x} cy={y} r={11} fill={fill} stroke={stroke} strokeWidth={strokeWidth} />}
      {meta.shape === 'square' && (
        <rect x={x - r + 2} y={y - r + 2} width={(r - 2) * 2} height={(r - 2) * 2} rx={2} fill={fill} stroke={stroke} strokeWidth={strokeWidth} />
      )}
      {meta.shape === 'rounded-rect' && (
        <rect x={x - r} y={y - r + 4} width={r * 2} height={(r - 4) * 2} rx={6} fill={fill} stroke={stroke} strokeWidth={strokeWidth} />
      )}
      {meta.shape === 'diamond' && <polygon points={polygonPoints(x, y, r + 2, 4, -90)} fill={fill} stroke={stroke} strokeWidth={strokeWidth} />}
      {meta.shape === 'hexagon' && <polygon points={polygonPoints(x, y, r, 6, -30)} fill={fill} stroke={stroke} strokeWidth={strokeWidth} />}
      {meta.shape === 'octagon' && <polygon points={polygonPoints(x, y, r, 8, -22.5)} fill={fill} stroke={stroke} strokeWidth={strokeWidth} />}
      {meta.shape === 'pentagon' && <polygon points={polygonPoints(x, y, r, 5, -90)} fill={fill} stroke={stroke} strokeWidth={strokeWidth} />}
      {showResearchLayer && hasSignal && (
        <circle
          cx={x + r - 1}
          cy={y - r + 1}
          r={5}
          fill="#f59e0b"
          stroke="#0f172a"
          strokeWidth={1.2}
          aria-label="Research signal indicator"
        />
      )}
    </g>
  )
}

const GraphEdgeItem = memo(function GraphEdgeItem({
  edge,
  p1,
  p2,
  isEdgeSelected,
  isInPath,
  isInCluster,
  isNeighborEdge,
  clusterColor,
  isDenseGraph,
  dim,
  onSelectEdge,
}) {
  const evidenceCount = Number(edge.properties?.evidenceCount || 1)
  const baseWidth = 1.1 + Math.min(3, evidenceCount - 1) * 0.9
  const defaultStroke = isDenseGraph ? 'rgba(148,163,184,0.24)' : 'rgba(148,163,184,0.45)'

  return (
    <g
      data-graph-element="true"
      onClick={() => onSelectEdge?.(edge)}
      style={{ cursor: 'pointer' }}
    >
      <line
        x1={p1.x}
        y1={p1.y}
        x2={p2.x}
        y2={p2.y}
        stroke={isInPath ? '#10b981' : isEdgeSelected ? '#facc15' : isNeighborEdge ? '#38bdf8' : isInCluster ? clusterColor : defaultStroke}
        strokeWidth={isInPath || isEdgeSelected ? baseWidth + 1.5 : isNeighborEdge ? baseWidth + 0.8 : baseWidth}
        markerEnd={isInPath ? 'url(#arrow-active)' : undefined}
        opacity={dim ? 0.14 : 0.9}
      />
      {(isEdgeSelected || isNeighborEdge || isInPath) && (
        <text
          x={(p1.x + p2.x) / 2}
          y={(p1.y + p2.y) / 2 - 4}
          fontSize="9"
          fill="var(--color-text-secondary)"
          textAnchor="middle"
        >
          {edge.type} ({evidenceCount})
        </text>
      )}
    </g>
  )
})

const GraphNodeItem = memo(function GraphNodeItem({
  node,
  pos,
  isSelected,
  isHighlighted,
  isInPath,
  clusterRingColor,
  showResearchLayer,
  showLabel,
  dim,
  onSelectNode,
  onHoverNode,
}) {
  return (
    <g
      data-graph-element="true"
      data-node-id={node.id}
      data-label-visible={showLabel ? 'true' : 'false'}
      role="button"
      tabIndex={0}
      aria-label={`${node.type} ${node.id} ${node.label}`}
      aria-pressed={isSelected}
      onClick={() => onSelectNode?.(node)}
      onMouseEnter={() => onHoverNode?.(node)}
      onMouseLeave={() => onHoverNode?.(null)}
      onFocus={() => onHoverNode?.(node)}
      onBlur={() => onHoverNode?.(null)}
      onKeyDown={(e) => {
        if (e.key === 'Enter' || e.key === ' ') {
          e.preventDefault()
          onSelectNode?.(node)
        }
      }}
      style={{ cursor: 'pointer', opacity: dim ? 0.22 : 1, outline: 'none' }}
    >
      <title>{`${node.id} (${node.type}) — ${node.label}`}</title>
      {renderNodeShape(node, pos.x, pos.y, isSelected, isHighlighted, isInPath, clusterRingColor, showResearchLayer)}
      {showLabel && (
        <text
          x={pos.x}
          y={pos.y + 27}
          fontSize="10"
          fontWeight={isSelected || isInPath ? '700' : '500'}
          fill="var(--color-text-primary)"
          textAnchor="middle"
        >
          {node.id}
        </text>
      )}
    </g>
  )
})

const FraudNetworkCanvas = memo(forwardRef(function FraudNetworkCanvas({
  nodes = [],
  edges = [],
  selectedNodeId = null,
  selectedEdgeId = null,
  highlightedIds = new Set(),
  activeSearchId = null,
  selectedClusterNodeIds = null,
  selectedClusterIndex = 0,
  pathNodeIds = [],
  pathEdgeIds = [],
  expansionDepth = 1,
  expansionCount = 0,
  maxExpansions = 10,
  expanding = false,
  loading = false,
  error = null,
  onSelectNode,
  onSelectEdge,
  onExpandNode,
  onCollapseExpanded,
  onResetGraph,
  onRetry,
}, ref) {
  const width = 920
  const height = 560
  const [zoom, setZoom] = useState(1)
  const [pan, setPan] = useState({ x: 0, y: 0 })
  const [dragging, setDragging] = useState(false)
  const [layoutSeed, setLayoutSeed] = useState(0)
  const [showResearchLayer, setShowResearchLayer] = useState(true)
  const [hoveredNode, setHoveredNode] = useState(null)
  const [focusedNodeId, setFocusedNodeId] = useState(null)
  const [srStatusMsg, setSrStatusMsg] = useState('')
  const dragStartRef = useRef({ x: 0, y: 0, panX: 0, panY: 0 })
  const canvas2dRef = useRef(null)
  const animFrameRef = useRef(null)
  const panRef = useRef(pan)
  panRef.current = pan

  const cancelPanAnimation = () => {
    if (animFrameRef.current && typeof cancelAnimationFrame === 'function') {
      cancelAnimationFrame(animFrameRef.current)
      animFrameRef.current = null
    }
  }

  const requestedRenderer = typeof window !== 'undefined' && window.__S72_RENDERER_MODE__ ? window.__S72_RENDERER_MODE__ : 'AUTO'
  const rendererMode = selectRendererMode(
    nodes.length,
    { canvas2d: typeof document !== 'undefined' },
    { rendererMode: requestedRenderer }
  )

  // Topology key prevents layout recalculation when selecting nodes/edges or typing in side panels
  const topologyKey = useMemo(
    () => `${nodes.map((n) => n.id).join(',')}|${edges.map((e) => e.id).join(',')}|${layoutSeed}`,
    [nodes, edges, layoutSeed]
  )

  const [layoutMode, setLayoutMode] = useState('worker')
  const [workerPositions, setWorkerPositions] = useState(() => new Map())
  const [virtualDims, setVirtualDims] = useState({
    width: 920,
    height: 560,
    expanded: false,
    packingStatus: 'PACKED_OPTIMAL',
    repulsionMode: 'exact',
  })
  const workerRef = useRef(null)
  const latestReqIdRef = useRef(0)
  const latestTopologyRef = useRef('')
  const prevPositionsRef = useRef(new Map())
  const isMountedRef = useRef(true)
  const pendingReqRef = useRef(false)
  const timeoutRef = useRef(null)

  const densityInfo = useMemo(() => classifyGraphDensity({ nodes, edges }), [topologyKey])
  const isDenseGraph = densityInfo.densityClass === 'DENSE' || densityInfo.densityClass === 'HIGHLY_DENSE'

  const bumpDiag = (key) => {
    if (typeof window === 'undefined') return
    window.__S67_WORKER_DIAGNOSTICS__ = window.__S67_WORKER_DIAGNOSTICS__ || {
      started: 0,
      completed: 0,
      cancelled: 0,
      staleRejected: 0,
      fallbacks: 0,
      timeouts: 0,
      unmounts: 0,
      workersCreated: 0,
      workersTerminated: 0,
    }
    window.__S67_WORKER_DIAGNOSTICS__[key] = (window.__S67_WORKER_DIAGNOSTICS__[key] || 0) + 1
  }

  const initWorker = () => {
    if (typeof Worker === 'undefined') {
      bumpDiag('fallbacks')
      if (isMountedRef.current) setLayoutMode('sync-fallback')
      return null
    }
    try {
      const worker = new Worker(new URL('../../workers/fraudNetworkLayout.worker.js', import.meta.url), { type: 'module' })
      bumpDiag('workersCreated')
      worker.onmessage = (event) => {
        if (!isMountedRef.current) return
        const { requestId, topologyKey: resKey, positions: entries, ok, virtualWidth, virtualHeight, expanded, packingStatus, repulsionMode } = event.data || {}
        // Race-condition guard: reject stale or mismatched topology responses
        if (requestId !== latestReqIdRef.current || resKey !== latestTopologyRef.current) {
          bumpDiag('staleRejected')
          return
        }
        pendingReqRef.current = false
        if (timeoutRef.current) {
          clearTimeout(timeoutRef.current)
          timeoutRef.current = null
        }
        if (!ok || !Array.isArray(entries)) {
          bumpDiag('fallbacks')
          setLayoutMode('sync-fallback')
          return
        }
        const nextMap = new Map()
        for (const [id, pt] of entries) {
          if (!pt || !Number.isFinite(pt.x) || !Number.isFinite(pt.y)) {
            bumpDiag('fallbacks')
            setLayoutMode('sync-fallback')
            return
          }
          nextMap.set(id, pt)
        }
        bumpDiag('completed')
        prevPositionsRef.current = nextMap
        setWorkerPositions(nextMap)
        if (Number.isFinite(virtualWidth) && Number.isFinite(virtualHeight)) {
          setVirtualDims({
            width: virtualWidth,
            height: virtualHeight,
            expanded: Boolean(expanded),
            packingStatus: packingStatus || 'PACKED_OPTIMAL',
            repulsionMode: repulsionMode || 'exact',
          })
        }
        if (typeof performance !== 'undefined' && performance.mark) {
          performance.mark('graphLayoutComplete')
          try {
            performance.measure('graphLayoutDuration', 'graphLayoutStart', 'graphLayoutComplete')
          } catch {}
        }
      }
      worker.onerror = () => {
        pendingReqRef.current = false
        if (timeoutRef.current) clearTimeout(timeoutRef.current)
        bumpDiag('fallbacks')
        if (isMountedRef.current) setLayoutMode('sync-fallback')
      }
      workerRef.current = worker
      return worker
    } catch {
      bumpDiag('fallbacks')
      if (isMountedRef.current) setLayoutMode('sync-fallback')
      return null
    }
  }

  useEffect(() => {
    isMountedRef.current = true
    initWorker()
    return () => {
      isMountedRef.current = false
      pendingReqRef.current = false
      bumpDiag('unmounts')
      if (timeoutRef.current) clearTimeout(timeoutRef.current)
      if (workerRef.current) {
        bumpDiag('workersTerminated')
        workerRef.current.terminate()
        workerRef.current = null
      }
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  // Synchronous fallback / lightweight initial seed (avoids O(N^2) work on main thread when Worker is active)
  const syncPositions = useMemo(() => {
    if (nodes.length === 0) return new Map()
    if (layoutMode === 'worker') {
      const seedMap = new Map()
      const cx = width / 2
      const cy = height / 2
      const radius = Math.min(width, height) * 0.36
      for (let i = 0; i < nodes.length; i++) {
        const prev = prevPositionsRef.current.get(nodes[i].id)
        if (prev) {
          seedMap.set(nodes[i].id, prev)
        } else {
          const angle = (2 * Math.PI * i) / nodes.length
          seedMap.set(nodes[i].id, {
            x: cx + Math.cos(angle) * radius * 0.75,
            y: cy + Math.sin(angle) * radius * 0.75,
          })
        }
      }
      return seedMap
    }
    if (typeof performance !== 'undefined' && performance.mark) {
      performance.mark('graphLayoutStart')
    }
    const useIncremental = expansionCount > 0 && prevPositionsRef.current.size > 0
    const layoutMap = useIncremental
      ? computeIncrementalLayout(nodes, edges, prevPositionsRef.current, width, height)
      : computeForceLayout(nodes, edges, width, height)
    prevPositionsRef.current = layoutMap
    if (typeof performance !== 'undefined' && performance.mark) {
      performance.mark('graphLayoutComplete')
      try {
        performance.measure('graphLayoutDuration', 'graphLayoutStart', 'graphLayoutComplete')
      } catch {}
    }
    return layoutMap
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [topologyKey, layoutMode])

  useEffect(() => {
    latestTopologyRef.current = topologyKey
    if (nodes.length === 0 || layoutMode !== 'worker') return

    // Cooperative cancellation via terminate & recreate if an obsolete computation is still running
    const skipTerminate = typeof window !== 'undefined' && Boolean(window.__S68_SKIP_TERMINATE__)
    if (pendingReqRef.current && workerRef.current && !skipTerminate) {
      bumpDiag('cancelled')
      bumpDiag('workersTerminated')
      workerRef.current.terminate()
      workerRef.current = null
      initWorker()
    }
    const activeWorker = workerRef.current
    if (!activeWorker) return

    const reqId = ++latestReqIdRef.current
    pendingReqRef.current = true
    bumpDiag('started')
    const timeoutMs = typeof window !== 'undefined' && window.__S67_WORKER_TIMEOUT_MS__ ? Number(window.__S67_WORKER_TIMEOUT_MS__) : 5000
    if (timeoutRef.current) clearTimeout(timeoutRef.current)
    timeoutRef.current = setTimeout(() => {
      if (pendingReqRef.current && isMountedRef.current && latestReqIdRef.current === reqId) {
        pendingReqRef.current = false
        bumpDiag('timeouts')
        bumpDiag('fallbacks')
        if (workerRef.current) {
          workerRef.current.terminate()
          workerRef.current = null
        }
        setLayoutMode('sync-fallback')
      }
    }, timeoutMs)

    if (typeof performance !== 'undefined' && performance.mark) {
      performance.mark('graphLayoutStart')
    }
    const useIncremental = expansionCount > 0 && prevPositionsRef.current.size > 0
    activeWorker.postMessage({
      requestId: reqId,
      topologyKey,
      nodes,
      edges,
      config: {
        width,
        height,
        virtualWidth: virtualDims.width,
        virtualHeight: virtualDims.height,
        iterations: 65,
        seed: 6201,
        allowViewportExpansion: true,
      },
      existingPositions: useIncremental ? Array.from(prevPositionsRef.current.entries()) : null,
      testDelayMs: typeof window !== 'undefined' ? window.__S67_WORKER_DELAY_MS__ || 0 : 0,
      forceError: typeof window !== 'undefined' ? Boolean(window.__S67_FORCE_WORKER_ERROR__) : false,
    })
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [topologyKey, layoutMode])

  const positions = layoutMode === 'worker' && workerPositions.size === nodes.length ? workerPositions : syncPositions

  const labelVisibility = useMemo(
    () => computeVisibleLabels(nodes, edges, positions, { selectedNodeId, highlightedIds, pathNodeIds, zoom }),
    [nodes, edges, positions, selectedNodeId, highlightedIds, pathNodeIds, zoom]
  )

  useEffect(() => {
    if (!loading && nodes.length > 0 && typeof performance !== 'undefined' && performance.mark) {
      performance.mark('svgRenderComplete')
      performance.mark('graphInteractive')
      try {
        performance.measure('svgRenderDuration', 'graphLayoutComplete', 'svgRenderComplete')
      } catch {}
    }
  }, [loading, nodes.length, topologyKey])

  useEffect(() => {
    if (!selectedNodeId) return
    const pos = positions.get(selectedNodeId)
    if (!pos) return
    cancelPanAnimation()
    setFocusedNodeId(selectedNodeId)
    setPan(computeNodeCenteringPan(pos, zoom, width, height))
  }, [selectedNodeId, positions])

  const focusNodeById = (nodeId, options = {}) => {
    const targetNode = nodes.find((n) => n.id === nodeId)
    const pos = positions.get(nodeId)
    if (!targetNode || !pos) {
      setSrStatusMsg(`Entity ${nodeId || ''} not found in current graph`)
      return { found: false, reason: 'NOT_FOUND' }
    }
    setFocusedNodeId(nodeId)
    if (options.select !== false) onSelectNode?.(targetNode)
    const targetPan = computeNodeCenteringPan(pos, zoom, width, height)
    cancelPanAnimation()
    const reducedMotion =
      typeof window !== 'undefined' &&
      typeof window.matchMedia === 'function' &&
      window.matchMedia('(prefers-reduced-motion: reduce)').matches
    if (options.animate && !reducedMotion && typeof requestAnimationFrame === 'function') {
      const startPan = { ...panRef.current }
      const t0 = performance.now()
      const duration = 160
      const step = (now) => {
        const t = Math.min(1, (now - t0) / duration)
        const ease = 1 - (1 - t) * (1 - t)
        setPan({
          x: startPan.x + (targetPan.x - startPan.x) * ease,
          y: startPan.y + (targetPan.y - startPan.y) * ease,
        })
        if (t < 1) {
          animFrameRef.current = requestAnimationFrame(step)
        } else {
          animFrameRef.current = null
        }
      }
      animFrameRef.current = requestAnimationFrame(step)
    } else {
      setPan(targetPan)
    }
    setSrStatusMsg(`Focused entity ${targetNode.id} (${targetNode.type}) — ${targetNode.label}`)
    return { found: true, nodeId, targetPan }
  }

  useImperativeHandle(ref, () => ({ focusNodeById }), [nodes, positions, zoom, onSelectNode])

  const pathNodeSet = useMemo(() => new Set(pathNodeIds || []), [pathNodeIds])
  const pathEdgeSet = useMemo(() => new Set(pathEdgeIds || []), [pathEdgeIds])

  const overscanRatio = typeof window !== 'undefined' && window.__S71_OVERSCAN_RATIO__ != null ? Number(window.__S71_OVERSCAN_RATIO__) : 0.2
  const visibleElements = useMemo(() => {
    if (nodes.length === 0) return { visibleNodes: [], visibleEdges: [] }
    const priorityNodes = new Set(highlightedIds)
    if (selectedNodeId) priorityNodes.add(selectedNodeId)
    if (hoveredNode?.id) priorityNodes.add(hoveredNode.id)
    for (const id of pathNodeSet) priorityNodes.add(id)
    const priorityEdges = new Set(pathEdgeSet)
    if (selectedEdgeId) priorityEdges.add(selectedEdgeId)
    const bounds = computeViewportBounds(width, height, pan, zoom, overscanRatio)
    return selectVisibleGraphElements(nodes, edges, positions, bounds, priorityNodes, priorityEdges)
  }, [nodes, edges, positions, width, height, pan, zoom, overscanRatio, selectedNodeId, selectedEdgeId, highlightedIds, hoveredNode, pathNodeSet, pathEdgeSet])

  const connectedToSelected = useMemo(() => {
    const s = new Set()
    if (!selectedNodeId) return s
    s.add(selectedNodeId)
    for (const e of edges) {
      if (e.source === selectedNodeId) s.add(e.target)
      if (e.target === selectedNodeId) s.add(e.source)
    }
    return s
  }, [selectedNodeId, edges])

  const handleFitScreen = () => {
    cancelPanAnimation()
    const fit = computeFitToScreenTransform(nodes, positions, labelVisibility.visibleIds, width, height)
    setZoom(fit.zoom)
    setPan(fit.pan)
  }

  const handleMouseDown = (e) => {
    if (e.target.closest('[data-graph-element="true"]')) return
    cancelPanAnimation()
    setDragging(true)
    dragStartRef.current = { x: e.clientX, y: e.clientY, panX: pan.x, panY: pan.y }
  }

  const handleMouseMove = (e) => {
    if (!dragging) return
    setPan({
      x: dragStartRef.current.panX + (e.clientX - dragStartRef.current.x),
      y: dragStartRef.current.panY + (e.clientY - dragStartRef.current.y),
    })
  }

  const handleMouseUp = () => setDragging(false)

  const clusterColor = CLUSTER_PALETTE[selectedClusterIndex % CLUSTER_PALETTE.length]
  const hasFocusMode = Boolean(selectedNodeId || pathNodeSet.size > 0 || (selectedClusterNodeIds && selectedClusterNodeIds.size > 0))

  // Recover virtual focus if the focused node is filtered out
  useEffect(() => {
    if (nodes.length === 0) {
      if (focusedNodeId !== null) setFocusedNodeId(null)
      return
    }
    if (focusedNodeId && !nodes.some((n) => n.id === focusedNodeId)) {
      setFocusedNodeId(selectedNodeId && nodes.some((n) => n.id === selectedNodeId) ? selectedNodeId : nodes[0].id)
    }
  }, [nodes, focusedNodeId, selectedNodeId])

  const activeFocusId =
    (focusedNodeId && nodes.some((n) => n.id === focusedNodeId) ? focusedNodeId : null) ||
    (selectedNodeId && nodes.some((n) => n.id === selectedNodeId) ? selectedNodeId : null) ||
    nodes[0]?.id ||
    null
  const activeFocusNode = useMemo(() => nodes.find((n) => n.id === activeFocusId) || null, [nodes, activeFocusId])
  const activeFocusDegree = useMemo(() => {
    if (!activeFocusId) return 0
    let cnt = 0
    for (const e of edges) {
      if (e.source === activeFocusId || e.target === activeFocusId) cnt++
    }
    return cnt
  }, [edges, activeFocusId])

  useEffect(() => {
    if (rendererMode !== 'CANVAS_2D' || loading || error || nodes.length === 0) return
    const canvas = canvas2dRef.current
    if (!canvas) return
    const dpr = typeof window !== 'undefined' ? window.devicePixelRatio || 1 : 1
    canvas.width = Math.round(width * dpr)
    canvas.height = Math.round(height * dpr)
    const ctx = canvas.getContext('2d')
    if (!ctx) return
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0)
    ctx.clearRect(0, 0, width, height)
    ctx.save()
    ctx.translate(pan.x, pan.y)
    ctx.scale(zoom, zoom)

    for (const edge of visibleElements.visibleEdges) {
      const p1 = positions.get(edge.source)
      const p2 = positions.get(edge.target)
      if (!p1 || !p2) continue
      const isInPath = pathEdgeSet.has(edge.id)
      const isEdgeSelected = edge.id === selectedEdgeId
      ctx.beginPath()
      ctx.moveTo(p1.x, p1.y)
      ctx.lineTo(p2.x, p2.y)
      ctx.strokeStyle = isInPath ? '#10b981' : isEdgeSelected ? '#facc15' : isDenseGraph ? 'rgba(148,163,184,0.24)' : 'rgba(148,163,184,0.45)'
      ctx.lineWidth = isInPath || isEdgeSelected ? 2.5 : 1.2
      ctx.stroke()
    }

    for (const node of visibleElements.visibleNodes) {
      const pos = positions.get(node.id)
      if (!pos) continue
      const meta = TYPE_META[node.type] || { color: '#64748b' }
      const r = node.type === 'payment' ? 11 : 15
      const isSelected = node.id === selectedNodeId
      const isHighlighted = highlightedIds.has(node.id)
      const isInPath = pathNodeSet.has(node.id)
      ctx.beginPath()
      ctx.arc(pos.x, pos.y, r, 0, Math.PI * 2)
      ctx.fillStyle = meta.color
      ctx.fill()
      ctx.lineWidth = isSelected || isInPath ? 3 : 1.5
      ctx.strokeStyle = isSelected ? '#ffffff' : isInPath ? '#10b981' : isHighlighted ? '#facc15' : 'rgba(15,23,42,0.6)'
      ctx.stroke()
      if (node.id === activeSearchId) {
        ctx.beginPath()
        ctx.setLineDash([4, 2])
        ctx.arc(pos.x, pos.y, r + 8, 0, Math.PI * 2)
        ctx.strokeStyle = '#f59e0b'
        ctx.lineWidth = 2
        ctx.stroke()
        ctx.setLineDash([])
      }
      if (node.id === activeFocusId) {
        ctx.beginPath()
        ctx.arc(pos.x, pos.y, r + 5, 0, Math.PI * 2)
        ctx.strokeStyle = '#38bdf8'
        ctx.lineWidth = 2.5
        ctx.stroke()
      }
      if (labelVisibility.visibleIds.has(node.id) || hoveredNode?.id === node.id || node.id === activeFocusId) {
        ctx.fillStyle = '#e2e8f0'
        ctx.font = '10px sans-serif'
        ctx.textAlign = 'center'
        ctx.fillText(node.id, pos.x, pos.y + 26)
      }
    }
    ctx.restore()
    return () => {
      ctx.clearRect(0, 0, width, height)
    }
  }, [rendererMode, loading, error, nodes.length, visibleElements, positions, pan, zoom, selectedNodeId, selectedEdgeId, highlightedIds, hoveredNode, activeFocusId, pathNodeSet, pathEdgeSet, isDenseGraph, labelVisibility])

  return (
    <div
      className="card"
      role="region"
      aria-label="Interactive Fraud Network Graph Canvas"
      style={{
        position: 'relative',
        overflow: 'hidden',
        border: '1px solid var(--color-border)',
        borderRadius: '10px',
        background: 'var(--color-bg-card)',
        minHeight: '560px',
      }}
    >
      {/* Canvas Toolbar */}
      <div
        style={{
          display: 'flex',
          flexWrap: 'wrap',
          alignItems: 'center',
          justifyContent: 'space-between',
          gap: '0.5rem',
          padding: '0.75rem 1rem',
          borderBottom: '1px solid var(--color-border)',
          background: 'var(--color-surface)',
        }}
      >
        <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', fontSize: '0.8rem', color: 'var(--color-text-secondary)' }}>
          <span style={{ fontWeight: 600, color: 'var(--color-text-primary)' }}>
            Interactive Network ({nodes.length} nodes, {edges.length} edges)
          </span>
          <span>• Zoom {Math.round(zoom * 100)}%</span>
          <span>• Expansions {expansionCount}/{maxExpansions}</span>
          <span data-testid="layout-mode-badge">• Layout: {layoutMode === 'worker' ? 'Web Worker' : 'Sync Fallback'}</span>
          <span data-testid="density-class-badge">• Density: {densityInfo.densityClass}</span>
        </div>

        <div style={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', gap: '0.4rem' }}>
          <button
            type="button"
            className="btn"
            onClick={() => setShowResearchLayer((v) => !v)}
            aria-label="Toggle research signal layer"
            aria-pressed={showResearchLayer}
            style={{
              padding: '0.35rem 0.6rem',
              fontSize: '0.75rem',
              display: 'inline-flex',
              alignItems: 'center',
              gap: '0.3rem',
              border: '1px solid var(--color-border)',
              background: showResearchLayer ? 'rgba(245, 158, 11, 0.14)' : 'transparent',
              color: 'var(--color-text-primary)',
            }}
          >
            <Sparkles size={14} />
            Research Signals {showResearchLayer ? 'On' : 'Off'}
          </button>

          {selectedNodeId && onExpandNode && (
            <>
              <button
                type="button"
                className="btn btn-primary"
                disabled={expanding || expansionCount >= maxExpansions}
                onClick={() => onExpandNode(selectedNodeId, 1)}
                aria-label="Expand connections"
                style={{ padding: '0.35rem 0.65rem', fontSize: '0.75rem', display: 'inline-flex', alignItems: 'center', gap: '0.3rem' }}
              >
                <GitBranch size={14} />
                {expanding && expansionDepth === 1 ? 'Expanding...' : 'Expand 1-Hop'}
              </button>
              <button
                type="button"
                className="btn"
                disabled={expanding || expansionCount >= maxExpansions}
                onClick={() => onExpandNode(selectedNodeId, 2)}
                aria-label="Expand 2-hop connections"
                style={{ padding: '0.35rem 0.65rem', fontSize: '0.75rem', display: 'inline-flex', alignItems: 'center', gap: '0.3rem', border: '1px solid var(--color-border)' }}
              >
                <GitBranch size={14} />
                {expanding && expansionDepth === 2 ? 'Expanding...' : 'Expand 2-Hop'}
              </button>
            </>
          )}

          {expansionCount > 0 && onCollapseExpanded && (
            <button
              type="button"
              className="btn"
              onClick={onCollapseExpanded}
              aria-label="Collapse expanded nodes"
              style={{ padding: '0.35rem 0.6rem', fontSize: '0.75rem', display: 'inline-flex', alignItems: 'center', gap: '0.3rem', border: '1px solid var(--color-border)' }}
            >
              <Minimize2 size={14} />
              Clear Expanded
            </button>
          )}

          <button type="button" className="btn" onClick={() => setZoom((z) => Math.min(2.5, +(z + 0.2).toFixed(2)))} aria-label="Zoom in" style={{ padding: '0.35rem 0.5rem', border: '1px solid var(--color-border)' }}>
            <ZoomIn size={15} />
          </button>
          <button type="button" className="btn" onClick={() => setZoom((z) => Math.max(0.4, +(z - 0.2).toFixed(2)))} aria-label="Zoom out" style={{ padding: '0.35rem 0.5rem', border: '1px solid var(--color-border)' }}>
            <ZoomOut size={15} />
          </button>
          <button type="button" className="btn" onClick={handleFitScreen} aria-label="Fit graph to screen" style={{ padding: '0.35rem 0.5rem', border: '1px solid var(--color-border)' }}>
            <Maximize2 size={15} />
          </button>
          <button
            type="button"
            className="btn"
            onClick={() => {
              handleFitScreen()
              setLayoutSeed((s) => s + 1)
              onResetGraph?.()
            }}
            aria-label="Reset graph"
            style={{ padding: '0.35rem 0.6rem', fontSize: '0.75rem', display: 'inline-flex', alignItems: 'center', gap: '0.3rem', border: '1px solid var(--color-border)' }}
          >
            <RotateCcw size={14} />
            Reset
          </button>
        </div>
      </div>

      {loading && (
        <div role="status" aria-live="polite" style={{ padding: '3rem', textAlign: 'center', color: 'var(--color-text-secondary)' }}>
          Loading synthetic fraud network graph...
        </div>
      )}

      {!loading && error && (
        <div role="alert" style={{ padding: '2rem', textAlign: 'center', color: '#ef4444' }}>
          <p style={{ marginBottom: '0.75rem' }}>{error}</p>
          {onRetry && (
            <button type="button" className="btn btn-primary" onClick={onRetry} aria-label="Retry loading graph">
              Retry
            </button>
          )}
        </div>
      )}

      {!loading && !error && nodes.length === 0 && (
        <div style={{ padding: '4rem 1.5rem', textAlign: 'center', color: 'var(--color-text-secondary)' }}>
          No synthetic entities match the active filters. Click Reset to restore the graph.
        </div>
      )}

      {!loading && !error && nodes.length > 0 && rendererMode === 'CANVAS_2D' && (
        <div style={{ position: 'relative', width: '100%', height: '560px' }}>
          <canvas
            ref={canvas2dRef}
            data-testid="fraud-network-canvas2d"
            data-renderer-mode={rendererMode}
            data-rendered-nodes={visibleElements.visibleNodes.length}
            data-total-nodes={nodes.length}
            data-rendered-edges={visibleElements.visibleEdges.length}
            data-total-edges={edges.length}
            role="img"
            aria-label={`Synthetic fraud network Canvas2D graph showing ${nodes.length} entities and ${edges.length} relationships`}
            style={{ width: '100%', height: '560px', display: 'block', cursor: dragging ? 'grabbing' : 'grab' }}
            onMouseDown={handleMouseDown}
            onMouseMove={handleMouseMove}
            onMouseUp={handleMouseUp}
            onMouseLeave={handleMouseUp}
            onClick={(e) => {
              const rect = e.currentTarget.getBoundingClientRect()
              const gx = ((e.clientX - rect.left) * (width / rect.width) - pan.x) / zoom
              const gy = ((e.clientY - rect.top) * (height / rect.height) - pan.y) / zoom
              let best = null
              let bestD = 22 / zoom
              for (const nd of visibleElements.visibleNodes) {
                const p = positions.get(nd.id)
                if (!p) continue
                const d = Math.hypot(gx - p.x, gy - p.y)
                if (d < bestD) { bestD = d; best = nd }
              }
              if (best) onSelectNode?.(best)
            }}
          />
          <div style={{ position: 'absolute', top: '8px', right: '10px', fontSize: '0.72rem', padding: '2px 8px', borderRadius: '4px', background: 'rgba(15,23,42,0.8)', color: '#cbd5e1' }}>
            Renderer: Canvas2D ({visibleElements.visibleNodes.length}/{nodes.length} nodes)
          </div>
          {activeFocusNode && (
            <div data-testid="virtual-focus-overlay" style={{ position: 'absolute', inset: 0, pointerEvents: 'none' }}>
              {(() => {
                const fPos = positions.get(activeFocusNode.id)
                const sx = fPos ? Math.max(18, Math.min(width - 18, pan.x + fPos.x * zoom)) : width / 2
                const sy = fPos ? Math.max(18, Math.min(height - 18, pan.y + fPos.y * zoom)) : height / 2
                return (
                  <button
                    type="button"
                    data-testid="virtual-focus-node"
                    data-focused-node-id={activeFocusNode.id}
                    aria-label={`${activeFocusNode.id}, ${activeFocusNode.type}, ${activeFocusNode.label}, ${activeFocusDegree} connections, ${activeFocusNode.id === selectedNodeId ? 'selected' : 'not selected'}`}
                    onFocus={() => setFocusedNodeId(activeFocusNode.id)}
                    onKeyDown={(e) => {
                      if (e.key === 'ArrowUp' || e.key === 'ArrowDown' || e.key === 'ArrowLeft' || e.key === 'ArrowRight') {
                        e.preventDefault()
                        const nextId = findNextSpatialFocusNode(nodes, positions, activeFocusNode.id, e.key)
                        if (nextId) setFocusedNodeId(nextId)
                      } else if (e.key === 'Enter' || e.key === ' ') {
                        e.preventDefault()
                        onSelectNode?.(activeFocusNode)
                      } else if (e.key === 'Escape') {
                        e.preventDefault()
                        setFocusedNodeId(null)
                        if (selectedNodeId) onSelectNode?.(null)
                      }
                    }}
                    style={{
                      position: 'absolute',
                      left: `${(sx / width) * 100}%`,
                      top: `${(sy / height) * 100}%`,
                      transform: 'translate(-50%, -50%)',
                      width: '32px',
                      height: '32px',
                      borderRadius: '999px',
                      border: '2px solid #38bdf8',
                      background: 'transparent',
                      pointerEvents: 'auto',
                      cursor: 'pointer',
                    }}
                  />
                )
              })()}
              <div data-testid="graph-sr-announcer" role="status" aria-live="polite" style={{ position: 'absolute', width: '1px', height: '1px', overflow: 'hidden', clip: 'rect(0 0 0 0)' }}>
                {srStatusMsg || `Focused entity ${activeFocusNode.id} (${activeFocusNode.type}) — ${activeFocusNode.label}, ${activeFocusDegree} connections`}
              </div>
            </div>
          )}
        </div>
      )}

      {!loading && !error && nodes.length > 0 && rendererMode === 'SVG' && (
        <svg
          data-testid="fraud-network-svg"
          data-renderer-mode={rendererMode}
          data-visible-labels={labelVisibility.stats.visibleLabels}
          data-suppressed-labels={labelVisibility.stats.suppressedLabels}
          data-virtual-width={virtualDims.width}
          data-virtual-height={virtualDims.height}
          data-packing-status={virtualDims.packingStatus}
          data-repulsion-mode={virtualDims.repulsionMode}
          data-rendered-nodes={visibleElements.visibleNodes.length}
          data-total-nodes={nodes.length}
          data-rendered-edges={visibleElements.visibleEdges.length}
          data-total-edges={edges.length}
          data-overscan-ratio={overscanRatio}
          role="img"
          aria-label={`Synthetic fraud network graph showing ${nodes.length} entities and ${edges.length} relationships`}
          viewBox={`0 0 ${width} ${height}`}
          style={{
            width: '100%',
            height: '560px',
            display: 'block',
            cursor: dragging ? 'grabbing' : 'grab',
            userSelect: 'none',
          }}
          onMouseDown={handleMouseDown}
          onMouseMove={handleMouseMove}
          onMouseUp={handleMouseUp}
          onMouseLeave={handleMouseUp}
          onWheel={(e) => {
            e.preventDefault()
            const delta = e.deltaY < 0 ? 0.1 : -0.1
            setZoom((z) => Math.max(0.4, Math.min(2.5, +(z + delta).toFixed(2))))
          }}
        >
          <defs>
            <marker id="arrow-active" markerWidth="8" markerHeight="8" refX="18" refY="3" orient="auto">
              <path d="M0,0 L0,6 L6,3 z" fill="#10b981" />
            </marker>
          </defs>
          <g transform={`translate(${pan.x}, ${pan.y}) scale(${zoom})`}>
            {visibleElements.visibleEdges.map((edge) => {
              const p1 = positions.get(edge.source)
              const p2 = positions.get(edge.target)
              if (!p1 || !p2) return null
              const isEdgeSelected = edge.id === selectedEdgeId
              const isInPath = pathEdgeSet.has(edge.id)
              const isInCluster = Boolean(selectedClusterNodeIds && selectedClusterNodeIds.has(edge.source) && selectedClusterNodeIds.has(edge.target))
              const isNeighborEdge = Boolean(selectedNodeId && (edge.source === selectedNodeId || edge.target === selectedNodeId))
              const dim = hasFocusMode && !isEdgeSelected && !isInPath && !isInCluster && !isNeighborEdge

              return (
                <GraphEdgeItem
                  key={edge.id}
                  edge={edge}
                  p1={p1}
                  p2={p2}
                  isEdgeSelected={isEdgeSelected}
                  isInPath={isInPath}
                  isInCluster={isInCluster}
                  isNeighborEdge={isNeighborEdge}
                  clusterColor={clusterColor}
                  isDenseGraph={isDenseGraph}
                  dim={dim}
                  onSelectEdge={onSelectEdge}
                />
              )
            })}

            {visibleElements.visibleNodes.map((node) => {
              const pos = positions.get(node.id)
              if (!pos) return null
              const isSelected = node.id === selectedNodeId
              const isHighlighted = highlightedIds.has(node.id)
              const isInPath = pathNodeSet.has(node.id)
              const isInCluster = selectedClusterNodeIds ? selectedClusterNodeIds.has(node.id) : false
              const dim = hasFocusMode && !connectedToSelected.has(node.id) && !isHighlighted && !isInPath && !isInCluster

              return (
                <GraphNodeItem
                  key={node.id}
                  node={node}
                  pos={pos}
                  isSelected={isSelected}
                  isHighlighted={isHighlighted}
                  isInPath={isInPath}
                  clusterRingColor={isInCluster ? clusterColor : null}
                  showResearchLayer={showResearchLayer}
                  showLabel={labelVisibility.visibleIds.has(node.id) || hoveredNode?.id === node.id}
                  dim={dim}
                  onSelectNode={onSelectNode}
                  onHoverNode={setHoveredNode}
                />
              )
            })}
          </g>
        </svg>
      )}

      {hoveredNode && (
        <div
          data-testid="node-hover-tooltip"
          role="status"
          aria-live="polite"
          style={{
            position: 'absolute',
            left: '12px',
            bottom: '44px',
            padding: '0.35rem 0.65rem',
            borderRadius: '6px',
            background: 'rgba(15, 23, 42, 0.92)',
            color: '#f8fafc',
            border: '1px solid rgba(148, 163, 184, 0.35)',
            fontSize: '0.78rem',
            pointerEvents: 'none',
          }}
        >
          <strong>{hoveredNode.id}</strong> ({hoveredNode.type}) — {hoveredNode.label}
        </div>
      )}

      {/* Legend Footer (Shape + Color so color is never sole indicator) */}
      <div
        style={{
          display: 'flex',
          flexWrap: 'wrap',
          gap: '0.75rem',
          padding: '0.6rem 1rem',
          borderTop: '1px solid var(--color-border)',
          fontSize: '0.75rem',
          color: 'var(--color-text-secondary)',
        }}
      >
        {ENTITY_TYPES.map((t) => (
          <span key={t.key} style={{ display: 'inline-flex', alignItems: 'center', gap: '0.35rem' }}>
            <span style={{ width: 10, height: 10, borderRadius: t.shape.includes('circle') ? '999px' : '2px', background: t.color, display: 'inline-block' }} />
            {t.label} ({t.shape})
          </span>
        ))}
      </div>
    </div>
  )
}))

export default FraudNetworkCanvas
