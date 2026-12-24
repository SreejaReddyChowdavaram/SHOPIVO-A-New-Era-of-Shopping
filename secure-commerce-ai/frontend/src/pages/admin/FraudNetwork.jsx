import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import {
  Network, Search, AlertTriangle, Filter, ClipboardList,
  Plus, MessageSquare, Info, Layers, Route, BarChart3, Clock,
} from 'lucide-react'
import FraudNetworkCanvas from '@/components/fraud/FraudNetworkCanvas'
import {
  ENTITY_TYPES,
  RELATIONSHIP_TYPES,
  INVESTIGATION_STATUSES,
  CLUSTER_PALETTE,
  filterGraphConsistent,
  mergeSubgraph,
  validateGraphPayload,
} from '@/utils/fraudNetworkGraph'
import {
  getFraudNetworkSummary,
  getFraudNetworkGraph,
  searchFraudNetworkEntities,
  getFraudNetworkEntityDetails,
  expandFraudNetworkNeighbors,
  listFraudNetworkInvestigations,
  createFraudNetworkInvestigation,
  updateFraudNetworkInvestigationStatus,
  addFraudNetworkInvestigationNote,
  getFraudNetworkClusters,
  getFraudNetworkAnalytics,
  findFraudNetworkPath,
  addFraudNetworkTimelineEvent,
} from '@/services/fraudNetworkService'

const ALL_ENTITY_KEYS = ENTITY_TYPES.map((e) => e.key)
const ALL_REL_KEYS = RELATIONSHIP_TYPES.map((r) => r.key)
const MAX_EXPANSIONS = 10

const FraudNetwork = () => {
  const [summary, setSummary] = useState(null)
  const [baseGraph, setBaseGraph] = useState({ nodes: [], edges: [] })
  const [rawGraph, setRawGraph] = useState({ nodes: [], edges: [] })
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)

  // Filters
  const [activeEntityFilter, setActiveEntityFilter] = useState('all')
  const [activeRelFilters, setActiveRelFilters] = useState(() => new Set(ALL_REL_KEYS))

  // Search, Selection & Multi-hop Expansion
  const [searchQuery, setSearchQuery] = useState('')
  const [searching, setSearching] = useState(false)
  const [searchResults, setSearchResults] = useState([])
  const [activeSearchIndex, setActiveSearchIndex] = useState(0)
  const [hasSearched, setHasSearched] = useState(false)
  const [searchError, setSearchError] = useState(null)
  const canvasRef = useRef(null)
  const [selectedNodeId, setSelectedNodeId] = useState(null)
  const [selectedEdge, setSelectedEdge] = useState(null)
  const [entityDetails, setEntityDetails] = useState(null)
  const [expanding, setExpanding] = useState(false)
  const [expansionDepth, setExpansionDepth] = useState(1)
  const [expansionCount, setExpansionCount] = useState(0)

  // Sprint 63 & 64: Clusters, Path Explorer (with explicit mode), Analytics
  const [clusters, setClusters] = useState([])
  const [selectedClusterId, setSelectedClusterId] = useState(null)
  const [analytics, setAnalytics] = useState(null)
  const [pathStart, setPathStart] = useState('USER-112')
  const [pathTarget, setPathTarget] = useState('USER-113')
  const [pathMode, setPathMode] = useState('UNDIRECTED')
  const [findingPath, setFindingPath] = useState(false)
  const [pathResult, setPathResult] = useState(null)
  const [pathError, setPathError] = useState(null)

  // Investigations & Evidence Timeline
  const [investigations, setInvestigations] = useState([])
  const [selectedInvId, setSelectedInvId] = useState(null)
  const [timelineFilter, setTimelineFilter] = useState('ALL')
  const [newInvTitle, setNewInvTitle] = useState('')
  const [newInvDesc, setNewInvDesc] = useState('')
  const [newNote, setNewNote] = useState('')
  const [invMessage, setInvMessage] = useState(null)

  const loadInitialData = useCallback(async () => {
    setLoading(true)
    setError(null)
    try {
      if (typeof performance !== 'undefined' && performance.mark) {
        performance.mark('graphRequestStart')
      }
      const [sumData, graphData, invData, clusterData, analyticsData] = await Promise.all([
        getFraudNetworkSummary(),
        getFraudNetworkGraph(),
        listFraudNetworkInvestigations(),
        getFraudNetworkClusters(),
        getFraudNetworkAnalytics(),
      ])
      if (typeof performance !== 'undefined' && performance.mark) {
        performance.mark('graphResponseReceived')
        try {
          performance.measure('graphApiDuration', 'graphRequestStart', 'graphResponseReceived')
        } catch {}
      }
      const check = validateGraphPayload(graphData)
      if (!check.valid) {
        throw new Error(`Graph integrity check failed: ${check.errors.join(', ')}`)
      }
      if (typeof performance !== 'undefined' && performance.mark) {
        performance.mark('graphValidationComplete')
        try {
          performance.measure('graphValidationDuration', 'graphResponseReceived', 'graphValidationComplete')
        } catch {}
      }
      const initial = { nodes: graphData.nodes || [], edges: graphData.edges || [] }
      setSummary(sumData)
      setBaseGraph(initial)
      setRawGraph(initial)
      setClusters(clusterData?.clusters || [])
      setAnalytics(analyticsData || null)
      setInvestigations(invData || [])
      setExpansionCount(0)
      if (invData?.length && !selectedInvId) {
        setSelectedInvId(invData[0].id)
      }
    } catch (err) {
      setError(err?.message || 'Failed to load synthetic fraud network data')
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    loadInitialData()
  }, [loadInitialData])

  const activeEntitySet = useMemo(() => {
    if (activeEntityFilter === 'all') return new Set(ALL_ENTITY_KEYS)
    return new Set([activeEntityFilter])
  }, [activeEntityFilter])

  const filteredGraph = useMemo(
    () => filterGraphConsistent(rawGraph, activeEntitySet, activeRelFilters),
    [rawGraph, activeEntitySet, activeRelFilters]
  )

  useEffect(() => {
    if (selectedNodeId && !filteredGraph.nodes.some((n) => n.id === selectedNodeId)) {
      setSelectedNodeId(null)
      setEntityDetails(null)
    }
    if (selectedEdge && !filteredGraph.edges.some((e) => e.id === selectedEdge.id)) {
      setSelectedEdge(null)
    }
  }, [filteredGraph, selectedNodeId, selectedEdge])

  const handleSelectNode = useCallback(async (node) => {
    setSelectedEdge(null)
    setSelectedNodeId(node.id)
    try {
      const details = await getFraudNetworkEntityDetails(node.id)
      setEntityDetails(details)
    } catch {
      setEntityDetails(null)
    }
  }, [])

  const handleSelectEdge = useCallback((edge) => {
    setSelectedEdge(edge)
    setSelectedNodeId(null)
    setEntityDetails(null)
  }, [])

  const handleSearch = async (e) => {
    e.preventDefault()
    const q = searchQuery.trim()
    if (!q) return
    setSearching(true)
    setSearchError(null)
    setHasSearched(true)
    try {
      const matches = await searchFraudNetworkEntities(q)
      const list = matches || []
      setSearchResults(list)
      setActiveSearchIndex(0)
      if (list.length > 0) {
        const first = list[0]
        setActiveEntityFilter('all')
        setActiveRelFilters(new Set(ALL_REL_KEYS))
        const sub = await expandFraudNetworkNeighbors(first.id, 1)
        setRawGraph((prev) => mergeSubgraph(prev, sub))
        await handleSelectNode(first)
        canvasRef.current?.focusNodeById(first.id, { animate: true, select: false })
      }
    } catch (err) {
      setSearchError(err?.message || 'Search failed')
    } finally {
      setSearching(false)
    }
  }

  const handleNavigateSearchResult = async (delta) => {
    if (searchResults.length === 0) return
    const nextIdx = (activeSearchIndex + delta + searchResults.length) % searchResults.length
    setActiveSearchIndex(nextIdx)
    const target = searchResults[nextIdx]
    const visible = filteredGraph.nodes.some((n) => n.id === target.id)
    if (!visible) {
      setSearchError(`Entity ${target.id} is hidden by active filters`)
      return
    }
    setSearchError(null)
    await handleSelectNode(target)
    canvasRef.current?.focusNodeById(target.id, { animate: true, select: false })
  }

  const handleClearSearch = () => {
    setSearchQuery('')
    setSearchResults([])
    setActiveSearchIndex(0)
    setHasSearched(false)
    setSearchError(null)
  }

  const handleExpandNode = useCallback(async (entityId, depth = 1) => {
    if (expansionCount >= MAX_EXPANSIONS) {
      setError(`Session expansion limit (${MAX_EXPANSIONS}) reached. Click Reset or Clear Expanded.`)
      return
    }
    setExpanding(true)
    setExpansionDepth(depth)
    setError(null)
    try {
      const sub = await expandFraudNetworkNeighbors(entityId, depth)
      setRawGraph((prev) => mergeSubgraph(prev, sub))
      setExpansionCount((c) => c + 1)
    } catch (err) {
      setError(err?.message || 'Failed to expand node connections')
    } finally {
      setExpanding(false)
    }
  }, [expansionCount])

  const handleCollapseExpanded = useCallback(() => {
    setRawGraph(baseGraph)
    setExpansionCount(0)
  }, [baseGraph])

  const handleResetGraph = useCallback(() => {
    setActiveEntityFilter('all')
    setActiveRelFilters(new Set(ALL_REL_KEYS))
    setSelectedNodeId(null)
    setSelectedEdge(null)
    setEntityDetails(null)
    setSearchResults([])
    setSelectedClusterId(null)
    setPathResult(null)
    setPathError(null)
    loadInitialData()
  }, [loadInitialData])

  const handleFindPath = async (e) => {
    e.preventDefault()
    if (!pathStart.trim() || !pathTarget.trim()) return
    setFindingPath(true)
    setPathError(null)
    try {
      const res = await findFraudNetworkPath(pathStart.trim(), pathTarget.trim(), pathMode)
      setPathResult(res)
      if (selectedInvId && res?.found) {
        const updated = await addFraudNetworkTimelineEvent(selectedInvId, {
          eventType: 'PATH_EXAMINED',
          entityId: pathStart.trim(),
          description: `Explored ${res.traversalMode || pathMode} ${res.pathLength}-hop path from ${res.startEntityId} to ${res.targetEntityId}`,
        })
        setInvestigations((prev) => prev.map((inv) => (inv.id === selectedInvId ? updated : inv)))
      }
    } catch (err) {
      setPathError(err?.message || 'Path evaluation failed')
      setPathResult(null)
    } finally {
      setFindingPath(false)
    }
  }

  const handleSelectCluster = async (cluster) => {
    const nextId = selectedClusterId === cluster.clusterId ? null : cluster.clusterId
    setSelectedClusterId(nextId)
    if (nextId && selectedInvId) {
      try {
        const updated = await addFraudNetworkTimelineEvent(selectedInvId, {
          eventType: 'CLUSTER_EXAMINED',
          entityId: cluster.nodeIds[0],
          description: `Examined ${cluster.clusterId} (${cluster.nodeCount} nodes, ${cluster.edgeCount} edges)`,
        })
        setInvestigations((prev) => prev.map((inv) => (inv.id === selectedInvId ? updated : inv)))
      } catch {
        // non-blocking timeline log
      }
    }
  }

  const toggleRelFilter = (key) => {
    setActiveRelFilters((prev) => {
      const next = new Set(prev)
      if (next.has(key)) next.delete(key)
      else next.add(key)
      return next
    })
  }

  const handleCreateInvestigation = async (e) => {
    e.preventDefault()
    const targetId = selectedNodeId || 'USER-108'
    if (!newInvTitle.trim() || !newInvDesc.trim()) return
    try {
      const created = await createFraudNetworkInvestigation({
        title: newInvTitle.trim(),
        description: newInvDesc.trim(),
        primaryEntityId: targetId,
        relatedEntityIds: entityDetails?.connectedByType
          ? Object.values(entityDetails.connectedByType).flat().slice(0, 5).map((n) => n.id)
          : [],
      })
      setInvestigations((prev) => [created, ...prev])
      setSelectedInvId(created.id)
      setNewInvTitle('')
      setNewInvDesc('')
      setInvMessage(`Created demo investigation ${created.id}`)
    } catch (err) {
      setInvMessage(err?.message || 'Failed to create investigation')
    }
  }

  const handleStatusChange = async (invId, status) => {
    try {
      const updated = await updateFraudNetworkInvestigationStatus(invId, status)
      setInvestigations((prev) => prev.map((inv) => (inv.id === invId ? updated : inv)))
      setInvMessage(`Updated ${invId} status to ${status}`)
    } catch (err) {
      setInvMessage(err?.message || 'Status update failed')
    }
  }

  const handleAddNote = async (e) => {
    e.preventDefault()
    if (!selectedInvId || !newNote.trim()) return
    try {
      const updated = await addFraudNetworkInvestigationNote(selectedInvId, newNote.trim())
      setInvestigations((prev) => prev.map((inv) => (inv.id === selectedInvId ? updated : inv)))
      setNewNote('')
      setInvMessage(`Added note to ${selectedInvId}`)
    } catch (err) {
      setInvMessage(err?.message || 'Failed to add note')
    }
  }

  const selectedInvestigation = investigations.find((i) => i.id === selectedInvId) || null
  const selectedClusterIndex = clusters.findIndex((c) => c.clusterId === selectedClusterId)
  const selectedCluster = selectedClusterIndex >= 0 ? clusters[selectedClusterIndex] : null
  const selectedClusterNodeIds = useMemo(
    () => (selectedCluster ? new Set(selectedCluster.nodeIds) : null),
    [selectedCluster]
  )
  const highlightedIds = useMemo(() => new Set(searchResults.map((r) => r.id)), [searchResults])

  const selectedConnectionsCount = useMemo(() => {
    if (!selectedNodeId) return 0
    return filteredGraph.edges.filter((e) => e.source === selectedNodeId || e.target === selectedNodeId).length
  }, [filteredGraph.edges, selectedNodeId])

  const filteredTimeline = useMemo(() => {
    const events = selectedInvestigation?.timeline || []
    if (timelineFilter === 'ALL') return events
    return events.filter((ev) => ev.eventType === timelineFilter)
  }, [selectedInvestigation, timelineFilter])

  return (
    <div className="fade-in" style={{ paddingBottom: '3rem' }}>
      {/* Header */}
      <div style={{ display: 'flex', flexWrap: 'wrap', justifyContent: 'space-between', alignItems: 'flex-start', gap: '1rem', marginBottom: '1.25rem' }}>
        <div>
          <div style={{ display: 'flex', alignItems: 'center', gap: '0.6rem', flexWrap: 'wrap' }}>
            <Network size={26} style={{ color: 'var(--color-primary)' }} />
            <h1 style={{ fontSize: '1.75rem', fontWeight: 700, color: 'var(--color-text-primary)', margin: 0 }}>
              Fraud Network Intelligence
            </h1>
            <span
              data-testid="synthetic-data-badge"
              style={{
                fontSize: '0.72rem',
                fontWeight: 700,
                padding: '0.2rem 0.6rem',
                borderRadius: '999px',
                background: 'rgba(245, 158, 11, 0.16)',
                color: '#f59e0b',
                border: '1px solid rgba(245, 158, 11, 0.4)',
                letterSpacing: '0.04em',
              }}
            >
              DEMO / SYNTHETIC DATA
            </span>
          </div>
          <p style={{ color: 'var(--color-text-secondary)', margin: '0.35rem 0 0', fontSize: '0.9rem' }}>
            Explore synthetic marketplace entity relationships, connected clusters, multi-hop paths, and evidence timelines.
          </p>
        </div>
      </div>

      {/* Research-only Disclaimer */}
      <div
        role="note"
        style={{
          display: 'flex',
          alignItems: 'center',
          gap: '0.75rem',
          padding: '0.75rem 1rem',
          borderRadius: '8px',
          background: 'rgba(59, 130, 246, 0.1)',
          border: '1px solid rgba(59, 130, 246, 0.3)',
          color: 'var(--color-text-primary)',
          fontSize: '0.85rem',
          marginBottom: '1.25rem',
        }}
      >
        <AlertTriangle size={18} style={{ color: '#3b82f6', flexShrink: 0 }} />
        <span>
          This graph contains synthetic research/demo data. Relationships do not establish fraud. No automated enforcement decisions are made from this visualization.
        </span>
      </div>

      {/* KPI Cards */}
      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(180px, 1fr))', gap: '1rem', marginBottom: '1.25rem' }}>
        <div className="card" style={{ padding: '1rem' }}>
          <div style={{ fontSize: '0.78rem', color: 'var(--color-text-secondary)' }}>Total Entities</div>
          <div style={{ fontSize: '1.5rem', fontWeight: 700, marginTop: '0.25rem' }}>{summary?.totalEntities ?? rawGraph.nodes.length}</div>
          <div style={{ fontSize: '0.72rem', color: 'var(--color-text-secondary)' }}>Visible: {filteredGraph.nodes.length}</div>
        </div>
        <div className="card" style={{ padding: '1rem' }}>
          <div style={{ fontSize: '0.78rem', color: 'var(--color-text-secondary)' }}>Total Relationships</div>
          <div style={{ fontSize: '1.5rem', fontWeight: 700, marginTop: '0.25rem' }}>{summary?.totalRelationships ?? rawGraph.edges.length}</div>
          <div style={{ fontSize: '0.72rem', color: 'var(--color-text-secondary)' }}>Visible: {filteredGraph.edges.length}</div>
        </div>
        <div className="card" style={{ padding: '1rem' }}>
          <div style={{ fontSize: '0.78rem', color: 'var(--color-text-secondary)' }}>Connected Clusters</div>
          <div style={{ fontSize: '1.5rem', fontWeight: 700, marginTop: '0.25rem' }}>{clusters.length}</div>
          <div style={{ fontSize: '0.72rem', color: 'var(--color-text-secondary)' }}>Isolated: {analytics?.isolatedNodeCount ?? 0}</div>
        </div>
        <div className="card" style={{ padding: '1rem' }}>
          <div style={{ fontSize: '0.78rem', color: 'var(--color-text-secondary)' }}>Investigations (Demo)</div>
          <div style={{ fontSize: '1.5rem', fontWeight: 700, marginTop: '0.25rem' }}>{investigations.length}</div>
          <div style={{ fontSize: '0.72rem', color: 'var(--color-text-secondary)' }}>Selected conn: {selectedConnectionsCount}</div>
        </div>
      </div>

      {/* Search, Filters & Path Explorer */}
      <div className="card" style={{ padding: '1rem', marginBottom: '1.25rem' }}>
        <form onSubmit={handleSearch} style={{ display: 'flex', flexWrap: 'wrap', gap: '0.6rem', marginBottom: '0.9rem' }}>
          <div style={{ position: 'relative', flex: '1 1 280px' }}>
            <Search size={16} style={{ position: 'absolute', left: '0.75rem', top: '50%', transform: 'translateY(-50%)', color: 'var(--color-text-secondary)' }} />
            <input
              type="text"
              aria-label="Search synthetic entities"
              placeholder="Search USER-108, SELLER-204, ORD-406, PROD-305, DEV-504, IP-604, ADDR-704, PAY-805..."
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              style={{
                width: '100%',
                padding: '0.5rem 0.75rem 0.5rem 2.25rem',
                borderRadius: '6px',
                border: '1px solid var(--color-border)',
                background: 'var(--color-bg)',
                color: 'var(--color-text-primary)',
              }}
            />
          </div>
          <button type="submit" className="btn btn-primary" disabled={searching || !searchQuery.trim()}>
            {searching ? 'Searching...' : 'Search & Focus'}
          </button>
        </form>

        {searchError && <div style={{ color: '#ef4444', fontSize: '0.82rem', marginBottom: '0.5rem' }}>{searchError}</div>}
        {hasSearched && !searching && !searchError && searchResults.length === 0 && (
          <div data-testid="search-empty-state" role="status" style={{ color: 'var(--color-text-secondary)', fontSize: '0.82rem', marginBottom: '0.6rem' }}>
            No matching entities found for &quot;{searchQuery.trim()}&quot;.
          </div>
        )}
        {searchResults.length > 0 && (
          <div
            data-testid="search-results-nav"
            style={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', gap: '0.5rem', marginBottom: '0.7rem', fontSize: '0.8rem' }}
          >
            <span data-testid="search-result-counter" style={{ fontWeight: 600 }}>
              Result {activeSearchIndex + 1} of {searchResults.length}: {searchResults[activeSearchIndex]?.id}
            </span>
            <button type="button" className="btn" aria-label="Previous search result" onClick={() => handleNavigateSearchResult(-1)} style={{ padding: '0.2rem 0.55rem', fontSize: '0.75rem', border: '1px solid var(--color-border)' }}>
              Prev
            </button>
            <button type="button" className="btn" aria-label="Next search result" onClick={() => handleNavigateSearchResult(1)} style={{ padding: '0.2rem 0.55rem', fontSize: '0.75rem', border: '1px solid var(--color-border)' }}>
              Next
            </button>
            <button type="button" className="btn" aria-label="Clear search" onClick={handleClearSearch} style={{ padding: '0.2rem 0.55rem', fontSize: '0.75rem', border: '1px solid var(--color-border)' }}>
              Clear
            </button>
          </div>
        )}

        <div style={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', gap: '0.4rem', marginBottom: '0.65rem' }}>
          <span style={{ fontSize: '0.78rem', fontWeight: 600, color: 'var(--color-text-secondary)', display: 'inline-flex', alignItems: 'center', gap: '0.25rem', marginRight: '0.25rem' }}>
            <Filter size={13} /> Entity:
          </span>
          <button type="button" className={`btn ${activeEntityFilter === 'all' ? 'btn-primary' : ''}`} onClick={() => setActiveEntityFilter('all')} style={{ padding: '0.25rem 0.6rem', fontSize: '0.75rem', border: '1px solid var(--color-border)' }}>
            All
          </button>
          {ENTITY_TYPES.map((t) => (
            <button key={t.key} type="button" className={`btn ${activeEntityFilter === t.key ? 'btn-primary' : ''}`} onClick={() => setActiveEntityFilter(t.key)} style={{ padding: '0.25rem 0.6rem', fontSize: '0.75rem', border: '1px solid var(--color-border)' }}>
              {t.label}
            </button>
          ))}
        </div>

        <div style={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', gap: '0.6rem', marginBottom: '0.85rem' }}>
          <span style={{ fontSize: '0.78rem', fontWeight: 600, color: 'var(--color-text-secondary)' }}>Relationships:</span>
          {RELATIONSHIP_TYPES.map((r) => (
            <label key={r.key} style={{ display: 'inline-flex', alignItems: 'center', gap: '0.3rem', fontSize: '0.75rem', cursor: 'pointer' }}>
              <input type="checkbox" checked={activeRelFilters.has(r.key)} onChange={() => toggleRelFilter(r.key)} />
              {r.label}
            </label>
          ))}
        </div>

        {/* Graph Path Explorer Bar */}
        <form onSubmit={handleFindPath} style={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', gap: '0.5rem', paddingTop: '0.75rem', borderTop: '1px solid var(--color-border)' }}>
          <span style={{ fontSize: '0.78rem', fontWeight: 600, display: 'inline-flex', alignItems: 'center', gap: '0.3rem' }}>
            <Route size={14} style={{ color: 'var(--color-primary)' }} /> Path Explorer:
          </span>
          <input
            type="text"
            aria-label="Path start entity"
            value={pathStart}
            onChange={(e) => setPathStart(e.target.value)}
            placeholder="Start ID (e.g. USER-112)"
            style={{ width: '150px', padding: '0.35rem 0.5rem', fontSize: '0.78rem', borderRadius: '4px', border: '1px solid var(--color-border)', background: 'var(--color-bg)', color: 'var(--color-text-primary)' }}
          />
          <span style={{ fontSize: '0.8rem' }}>→</span>
          <input
            type="text"
            aria-label="Path target entity"
            value={pathTarget}
            onChange={(e) => setPathTarget(e.target.value)}
            placeholder="Target ID (e.g. USER-113)"
            style={{ width: '150px', padding: '0.35rem 0.5rem', fontSize: '0.78rem', borderRadius: '4px', border: '1px solid var(--color-border)', background: 'var(--color-bg)', color: 'var(--color-text-primary)' }}
          />
          <select
            aria-label="Path traversal mode"
            value={pathMode}
            onChange={(e) => setPathMode(e.target.value)}
            style={{ padding: '0.35rem 0.45rem', fontSize: '0.78rem', borderRadius: '4px', border: '1px solid var(--color-border)', background: 'var(--color-bg)', color: 'var(--color-text-primary)' }}
          >
            <option value="UNDIRECTED">Undirected (Connectivity)</option>
            <option value="DIRECTED">Directed Only</option>
          </select>
          <button type="submit" className="btn btn-primary" disabled={findingPath} style={{ padding: '0.35rem 0.7rem', fontSize: '0.78rem' }}>
            {findingPath ? 'Finding...' : 'Find Path'}
          </button>
          {pathResult && (
            <button type="button" className="btn" onClick={() => setPathResult(null)} style={{ padding: '0.35rem 0.65rem', fontSize: '0.78rem', border: '1px solid var(--color-border)' }}>
              Clear Path
            </button>
          )}
          {pathError && <span style={{ color: '#ef4444', fontSize: '0.78rem' }}>{pathError}</span>}
          {pathResult && (
            <span data-testid="path-result-summary" style={{ fontSize: '0.78rem', color: pathResult.found ? '#10b981' : '#f59e0b', fontWeight: 600 }}>
              {pathResult.found
                ? (pathResult.steps && pathResult.steps.length > 0
                  ? `Path (${pathResult.traversalMode || pathMode}, ${pathResult.pathLength} hops): ${pathResult.steps[0].fromId} ${pathResult.steps.map((s) => `${s.direction === 'REVERSE' ? '←' : '→'} ${s.relationshipType} (${s.direction}) → ${s.toId}`).join(' ')}`
                  : `Path (${pathResult.traversalMode || pathMode}, ${pathResult.pathLength} hops): ${pathResult.pathNodeIds.join(' → ')}`)
                : `No ${pathResult.traversalMode || pathMode} path found between ${pathResult.startEntityId} and ${pathResult.targetEntityId}`}
            </span>
          )}
        </form>
      </div>

      {/* Main Workspace: Left Clusters + Center Canvas + Right Details/Investigation */}
      <div style={{ display: 'grid', gridTemplateColumns: 'minmax(220px, 260px) minmax(0, 1.8fr) minmax(300px, 1fr)', gap: '1rem', alignItems: 'start', marginBottom: '1.25rem' }}>
        {/* Left: Cluster Discovery */}
        <div className="card" style={{ padding: '1rem' }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '0.5rem' }}>
            <h2 style={{ fontSize: '0.95rem', fontWeight: 700, margin: 0, display: 'flex', alignItems: 'center', gap: '0.4rem' }}>
              <Layers size={15} style={{ color: 'var(--color-primary)' }} />
              Clusters ({clusters.length})
            </h2>
            {selectedClusterId && (
              <button type="button" className="btn" onClick={() => setSelectedClusterId(null)} style={{ padding: '0.15rem 0.45rem', fontSize: '0.7rem', border: '1px solid var(--color-border)' }}>
                Clear
              </button>
            )}
          </div>
          <p style={{ fontSize: '0.72rem', color: 'var(--color-text-secondary)', margin: '0 0 0.6rem' }}>
            Clusters represent connected entities in the synthetic graph. Connectivity alone does not establish fraud.
          </p>
          <div style={{ display: 'grid', gap: '0.45rem', maxHeight: '460px', overflowY: 'auto' }}>
            {clusters.map((c, idx) => {
              const color = CLUSTER_PALETTE[idx % CLUSTER_PALETTE.length]
              const active = c.clusterId === selectedClusterId
              return (
                <button
                  key={c.clusterId}
                  type="button"
                  data-testid={`cluster-btn-${c.clusterId}`}
                  onClick={() => handleSelectCluster(c)}
                  style={{
                    textAlign: 'left',
                    padding: '0.5rem 0.6rem',
                    borderRadius: '6px',
                    border: active ? `2px solid ${color}` : '1px solid var(--color-border)',
                    background: active ? 'rgba(59,130,246,0.08)' : 'transparent',
                    color: 'var(--color-text-primary)',
                    cursor: 'pointer',
                  }}
                >
                  <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', fontSize: '0.78rem', fontWeight: 700 }}>
                    <span style={{ display: 'inline-flex', alignItems: 'center', gap: '0.35rem' }}>
                      <span style={{ width: 9, height: 9, borderRadius: '999px', background: color, display: 'inline-block' }} />
                      {c.clusterId}
                    </span>
                    <span>{c.nodeCount}n / {c.edgeCount}e</span>
                  </div>
                  <div style={{ fontSize: '0.7rem', color: 'var(--color-text-secondary)', marginTop: '0.2rem' }}>
                    {c.isolated ? 'Isolated entity' : `Density: ${c.density}`}
                  </div>
                </button>
              )
            })}
          </div>
        </div>

        {/* Center: Graph Canvas */}
        <FraudNetworkCanvas
          ref={canvasRef}
          nodes={filteredGraph.nodes}
          edges={filteredGraph.edges}
          selectedNodeId={selectedNodeId}
          selectedEdgeId={selectedEdge?.id}
          highlightedIds={highlightedIds}
          activeSearchId={searchResults[activeSearchIndex]?.id || null}
          selectedClusterNodeIds={selectedClusterNodeIds}
          selectedClusterIndex={Math.max(0, selectedClusterIndex)}
          pathNodeIds={pathResult?.pathNodeIds || []}
          pathEdgeIds={pathResult?.pathEdgeIds || []}
          expansionDepth={expansionDepth}
          expansionCount={expansionCount}
          maxExpansions={MAX_EXPANSIONS}
          expanding={expanding}
          loading={loading}
          error={error}
          onSelectNode={handleSelectNode}
          onSelectEdge={handleSelectEdge}
          onExpandNode={handleExpandNode}
          onCollapseExpanded={handleCollapseExpanded}
          onResetGraph={handleResetGraph}
          onRetry={loadInitialData}
        />

        {/* Right: Details + Investigation Workflow */}
        <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
          <div className="card" style={{ padding: '1rem' }}>
            <h2 style={{ fontSize: '1rem', fontWeight: 700, margin: '0 0 0.75rem', display: 'flex', alignItems: 'center', gap: '0.4rem' }}>
              <Info size={16} style={{ color: 'var(--color-primary)' }} />
              {selectedEdge ? 'Relationship Details' : selectedCluster ? `Cluster ${selectedCluster.clusterId}` : 'Entity Details'}
            </h2>

            {!selectedNodeId && !selectedEdge && !selectedCluster && (
              <p style={{ color: 'var(--color-text-secondary)', fontSize: '0.85rem', margin: 0 }}>
                Select or search an entity to explore its relationships.
              </p>
            )}

            {selectedCluster && !selectedNodeId && !selectedEdge && (
              <div style={{ fontSize: '0.82rem', display: 'grid', gap: '0.35rem' }}>
                <div><strong>Cluster ID:</strong> {selectedCluster.clusterId}</div>
                <div><strong>Nodes:</strong> {selectedCluster.nodeCount} | <strong>Relationships:</strong> {selectedCluster.edgeCount}</div>
                <div><strong>Density:</strong> {selectedCluster.density}</div>
                <div style={{ fontSize: '0.75rem', color: 'var(--color-text-secondary)' }}>
                  Entities: {Object.entries(selectedCluster.entitiesByType || {}).filter(([, v]) => v > 0).map(([k, v]) => `${k}:${v}`).join(', ')}
                </div>
              </div>
            )}

            {selectedEdge && (
              <div style={{ fontSize: '0.84rem', display: 'grid', gap: '0.4rem' }}>
                <div><strong>Edge ID:</strong> {selectedEdge.id}</div>
                <div><strong>Relationship:</strong> {selectedEdge.type}</div>
                <div><strong>Direction:</strong> {selectedEdge.source} → {selectedEdge.target}</div>
                <div><strong>Evidence Count:</strong> {String(selectedEdge.properties?.evidenceCount || 1)}</div>
                <div><strong>Synthetic Timestamp:</strong> {String(selectedEdge.properties?.syntheticTimestamp || 'T+00d')}</div>
                <div><strong>Synthetic Pattern:</strong> {String(selectedEdge.properties?.pattern || 'SYNTHETIC_DEMO')}</div>
              </div>
            )}

            {selectedNodeId && entityDetails?.entity && (
              <div style={{ fontSize: '0.84rem', display: 'grid', gap: '0.5rem' }}>
                <div><strong>Entity ID:</strong> {entityDetails.entity.id}</div>
                <div><strong>Entity Type:</strong> {String(entityDetails.entity.type || '').toUpperCase()}</div>
                <div><strong>Label:</strong> {entityDetails.entity.label}</div>
                <div><strong>Total Connections:</strong> {entityDetails.connectionCount}</div>

                <div style={{ padding: '0.6rem', borderRadius: '6px', background: 'var(--color-surface)', border: '1px solid var(--color-border)' }}>
                  <div style={{ fontWeight: 600, fontSize: '0.78rem', marginBottom: '0.35rem' }}>Synthetic Attributes</div>
                  {Object.entries(entityDetails.entity.properties || {}).map(([k, v]) => (
                    <div key={k} style={{ fontSize: '0.76rem', color: 'var(--color-text-secondary)' }}>
                      <strong style={{ color: 'var(--color-text-primary)' }}>{k}:</strong> {String(v)}
                    </div>
                  ))}
                </div>

                <div>
                  <div style={{ fontWeight: 600, fontSize: '0.78rem', marginBottom: '0.35rem' }}>Connected Entities</div>
                  {Object.entries(entityDetails.connectedByType || {}).map(([typeKey, list]) => (
                    <div key={typeKey} style={{ marginBottom: '0.35rem', fontSize: '0.78rem' }}>
                      <span style={{ fontWeight: 600, textTransform: 'capitalize' }}>{typeKey}s ({list.length}): </span>
                      {list.map((n) => (
                        <button
                          key={n.id}
                          type="button"
                          onClick={() => handleSelectNode(n)}
                          style={{
                            marginRight: '0.3rem',
                            marginBottom: '0.2rem',
                            padding: '0.1rem 0.4rem',
                            fontSize: '0.72rem',
                            borderRadius: '4px',
                            border: '1px solid var(--color-border)',
                            background: 'transparent',
                            color: 'var(--color-primary)',
                            cursor: 'pointer',
                          }}
                        >
                          {n.id}
                        </button>
                      ))}
                    </div>
                  ))}
                </div>
              </div>
            )}
          </div>

          {/* Investigation Workflow */}
          <div className="card" style={{ padding: '1rem' }}>
            <h2 style={{ fontSize: '1rem', fontWeight: 700, margin: '0 0 0.6rem', display: 'flex', alignItems: 'center', gap: '0.4rem' }}>
              <ClipboardList size={16} style={{ color: 'var(--color-primary)' }} />
              Investigation Workflow (Demo)
            </h2>

            {invMessage && (
              <div style={{ fontSize: '0.76rem', padding: '0.4rem 0.6rem', borderRadius: '6px', background: 'rgba(16,185,129,0.12)', color: '#10b981', marginBottom: '0.6rem' }}>
                {invMessage}
              </div>
            )}

            <div style={{ display: 'grid', gap: '0.4rem', maxHeight: '140px', overflowY: 'auto', marginBottom: '0.75rem' }}>
              {investigations.map((inv) => (
                <button
                  key={inv.id}
                  type="button"
                  onClick={() => setSelectedInvId(inv.id)}
                  style={{
                    textAlign: 'left',
                    padding: '0.5rem 0.65rem',
                    borderRadius: '6px',
                    border: inv.id === selectedInvId ? '1px solid var(--color-primary)' : '1px solid var(--color-border)',
                    background: inv.id === selectedInvId ? 'rgba(59,130,246,0.08)' : 'transparent',
                    color: 'var(--color-text-primary)',
                    cursor: 'pointer',
                  }}
                >
                  <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.78rem', fontWeight: 600 }}>
                    <span>{inv.id}: {inv.title}</span>
                    <span>{inv.status}</span>
                  </div>
                  <div style={{ fontSize: '0.72rem', color: 'var(--color-text-secondary)' }}>
                    Primary: {inv.primaryEntityId}
                  </div>
                </button>
              ))}
            </div>

            {selectedInvestigation && (
              <div style={{ padding: '0.65rem', borderRadius: '6px', background: 'var(--color-surface)', border: '1px solid var(--color-border)', marginBottom: '0.75rem', fontSize: '0.78rem' }}>
                <div style={{ fontWeight: 700 }}>{selectedInvestigation.title}</div>
                <p style={{ margin: '0.3rem 0', color: 'var(--color-text-secondary)' }}>{selectedInvestigation.description}</p>
                <div style={{ display: 'flex', alignItems: 'center', gap: '0.4rem', marginTop: '0.4rem' }}>
                  <label htmlFor="inv-status-select" style={{ fontWeight: 600 }}>Status:</label>
                  <select
                    id="inv-status-select"
                    value={selectedInvestigation.status}
                    onChange={(e) => handleStatusChange(selectedInvestigation.id, e.target.value)}
                    style={{ padding: '0.25rem 0.4rem', borderRadius: '4px', border: '1px solid var(--color-border)', background: 'var(--color-bg)', color: 'var(--color-text-primary)' }}
                  >
                    {INVESTIGATION_STATUSES.map((st) => (
                      <option key={st} value={st}>{st}</option>
                    ))}
                  </select>
                </div>

                <div style={{ marginTop: '0.5rem' }}>
                  <div style={{ fontWeight: 600, marginBottom: '0.25rem' }}>Notes ({selectedInvestigation.notes?.length || 0}):</div>
                  {(selectedInvestigation.notes || []).map((n) => (
                    <div key={n.id} style={{ fontSize: '0.72rem', color: 'var(--color-text-secondary)', marginBottom: '0.2rem' }}>
                      • {n.content}
                    </div>
                  ))}
                  <form onSubmit={handleAddNote} style={{ display: 'flex', gap: '0.35rem', marginTop: '0.35rem' }}>
                    <input
                      type="text"
                      placeholder="Add investigation note..."
                      value={newNote}
                      onChange={(e) => setNewNote(e.target.value)}
                      style={{ flex: 1, padding: '0.3rem 0.5rem', fontSize: '0.75rem', borderRadius: '4px', border: '1px solid var(--color-border)', background: 'var(--color-bg)', color: 'var(--color-text-primary)' }}
                    />
                    <button type="submit" aria-label="Submit note" className="btn btn-primary" style={{ padding: '0.3rem 0.55rem', fontSize: '0.75rem' }}>
                      <MessageSquare size={13} />
                    </button>
                  </form>
                </div>
              </div>
            )}

            <form onSubmit={handleCreateInvestigation} style={{ display: 'grid', gap: '0.4rem', borderTop: '1px solid var(--color-border)', paddingTop: '0.65rem' }}>
              <div style={{ fontSize: '0.78rem', fontWeight: 600 }}>
                New Investigation ({selectedNodeId || 'USER-108'})
              </div>
              <input
                type="text"
                placeholder="Investigation title..."
                value={newInvTitle}
                onChange={(e) => setNewInvTitle(e.target.value)}
                style={{ padding: '0.35rem 0.5rem', fontSize: '0.78rem', borderRadius: '4px', border: '1px solid var(--color-border)', background: 'var(--color-bg)', color: 'var(--color-text-primary)' }}
              />
              <input
                type="text"
                placeholder="Description / relationship context..."
                value={newInvDesc}
                onChange={(e) => setNewInvDesc(e.target.value)}
                style={{ padding: '0.35rem 0.5rem', fontSize: '0.78rem', borderRadius: '4px', border: '1px solid var(--color-border)', background: 'var(--color-bg)', color: 'var(--color-text-primary)' }}
              />
              <button type="submit" className="btn btn-primary" style={{ fontSize: '0.78rem', display: 'inline-flex', alignItems: 'center', justifyContent: 'center', gap: '0.35rem' }}>
                <Plus size={14} /> Create Demo Investigation
              </button>
            </form>
          </div>
        </div>
      </div>

      {/* Bottom Panels: Graph Analytics & Investigation Evidence Timeline */}
      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(360px, 1fr))', gap: '1.25rem' }}>
        {/* Graph Analytics */}
        <div className="card" style={{ padding: '1rem' }} data-testid="graph-analytics-panel">
          <h2 style={{ fontSize: '1rem', fontWeight: 700, margin: '0 0 0.75rem', display: 'flex', alignItems: 'center', gap: '0.4rem' }}>
            <BarChart3 size={16} style={{ color: 'var(--color-primary)' }} />
            Synthetic Graph Analytics
          </h2>
          {analytics ? (
            <div style={{ display: 'grid', gap: '0.75rem', fontSize: '0.8rem' }}>
              <div style={{ display: 'flex', flexWrap: 'wrap', gap: '1rem', color: 'var(--color-text-secondary)' }}>
                <span><strong>Density:</strong> {analytics.graphDensity}</span>
                <span><strong>Avg Degree:</strong> {analytics.averageDegree}</span>
                <span><strong>Components:</strong> {analytics.connectedComponents}</span>
                <span><strong>Isolated:</strong> {analytics.isolatedNodeCount}</span>
              </div>
              <div>
                <div style={{ fontWeight: 600, marginBottom: '0.35rem' }}>Top-Degree Entities</div>
                <div style={{ display: 'grid', gap: '0.3rem' }}>
                  {(analytics.topDegreeEntities || []).slice(0, 6).map((ent) => (
                    <div key={ent.id} style={{ display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
                      <span style={{ width: '92px', fontWeight: 600 }}>{ent.id}</span>
                      <div style={{ flex: 1, height: '8px', borderRadius: '4px', background: 'var(--color-surface)', overflow: 'hidden' }}>
                        <div style={{ width: `${Math.min(100, ent.degree * 14)}%`, height: '100%', background: 'var(--color-primary)' }} />
                      </div>
                      <span style={{ fontSize: '0.72rem', color: 'var(--color-text-secondary)' }}>
                        deg={ent.degree} (bc={ent.betweennessCentrality})
                      </span>
                    </div>
                  ))}
                </div>
              </div>
            </div>
          ) : (
            <div style={{ fontSize: '0.82rem', color: 'var(--color-text-secondary)' }}>Analytics unavailable.</div>
          )}
        </div>

        {/* Investigation Evidence Timeline */}
        <div className="card" style={{ padding: '1rem' }} data-testid="evidence-timeline-panel">
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '0.75rem', gap: '0.5rem' }}>
            <h2 style={{ fontSize: '1rem', fontWeight: 700, margin: 0, display: 'flex', alignItems: 'center', gap: '0.4rem' }}>
              <Clock size={16} style={{ color: 'var(--color-primary)' }} />
              Investigation Evidence Timeline
            </h2>
            <select
              aria-label="Filter timeline events"
              value={timelineFilter}
              onChange={(e) => setTimelineFilter(e.target.value)}
              style={{ padding: '0.2rem 0.45rem', fontSize: '0.75rem', borderRadius: '4px', border: '1px solid var(--color-border)', background: 'var(--color-bg)', color: 'var(--color-text-primary)' }}
            >
              <option value="ALL">All Events</option>
              <option value="INVESTIGATION_CREATED">Created</option>
              <option value="STATUS_CHANGED">Status Changed</option>
              <option value="EVIDENCE_NOTE_ADDED">Note Added</option>
              <option value="CLUSTER_EXAMINED">Cluster Examined</option>
              <option value="PATH_EXAMINED">Path Examined</option>
            </select>
          </div>

          <div style={{ display: 'grid', gap: '0.5rem', maxHeight: '220px', overflowY: 'auto' }}>
            {filteredTimeline.length === 0 && (
              <div style={{ fontSize: '0.82rem', color: 'var(--color-text-secondary)' }}>No timeline events match this filter.</div>
            )}
            {filteredTimeline.map((ev) => (
              <div key={ev.id} style={{ padding: '0.5rem 0.65rem', borderRadius: '6px', background: 'var(--color-surface)', border: '1px solid var(--color-border)', fontSize: '0.76rem' }}>
                <div style={{ display: 'flex', justifyContent: 'space-between', fontWeight: 600 }}>
                  <span>{ev.eventType} ({ev.entityId})</span>
                  <span style={{ color: '#f59e0b' }}>{ev.source}</span>
                </div>
                <div style={{ color: 'var(--color-text-secondary)', marginTop: '0.15rem' }}>{ev.description}</div>
              </div>
            ))}
          </div>
        </div>
      </div>
    </div>
  )
}

export default FraudNetwork
