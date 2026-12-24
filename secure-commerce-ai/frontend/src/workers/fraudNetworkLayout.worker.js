import { classifyGraphDensity, computeForceLayout, computeIncrementalLayout } from '../utils/fraudNetworkGraph.js'

/**
 * Isolated Web Worker for Fraud Network layout computation.
 * Accepts typed request payloads and returns serializable position entries + density diagnostics.
 */
self.onmessage = (event) => {
  const { requestId, topologyKey, nodes, edges, config, existingPositions, testDelayMs, forceError } = event.data || {}
  const t0 = performance.now()
  try {
    if (forceError) {
      throw new Error('Simulated worker runtime exception')
    }
    if (testDelayMs && Number(testDelayMs) > 0) {
      const end = performance.now() + Number(testDelayMs)
      while (performance.now() < end) {
        // controlled busy wait for cancellation/stale/timeout testing
      }
    }
    const width = config?.width ?? 920
    const height = config?.height ?? 560
    const iterations = config?.iterations ?? 65
    const allowViewportExpansion = config?.allowViewportExpansion ?? true
    const layoutDiagnostics = {}

    const existingMap = Array.isArray(existingPositions) ? new Map(existingPositions) : null
    const posMap =
      existingMap && existingMap.size > 0
        ? computeIncrementalLayout(nodes || [], edges || [], existingMap, config?.virtualWidth ?? width, config?.virtualHeight ?? height)
        : computeForceLayout(nodes || [], edges || [], width, height, iterations, {
            allowViewportExpansion,
            repulsionMode: config?.repulsionMode || 'AUTO',
            theta: config?.theta,
            adaptiveTheta: config?.adaptiveTheta ?? true,
            enableEarlyStop: config?.enableEarlyStop ?? true,
            layoutDiagnosticsOut: layoutDiagnostics,
          })

    const densityInfo = classifyGraphDensity({ nodes: nodes || [], edges: edges || [] })
    const durationMs = +(performance.now() - t0).toFixed(3)
    self.postMessage({
      requestId,
      topologyKey,
      positions: Array.from(posMap.entries()),
      densityClass: densityInfo.densityClass,
      virtualWidth: layoutDiagnostics.virtualWidth ?? config?.virtualWidth ?? width,
      virtualHeight: layoutDiagnostics.virtualHeight ?? config?.virtualHeight ?? height,
      expanded: Boolean(layoutDiagnostics.expanded),
      packingStatus: layoutDiagnostics.packingStatus ?? 'PACKED_OPTIMAL',
      repulsionMode: layoutDiagnostics.repulsionMode ?? 'exact',
      iterationsExecuted: layoutDiagnostics.iterationsExecuted ?? iterations,
      quadtreeReuses: layoutDiagnostics.quadtreeReuses ?? 0,
      durationMs,
      ok: true,
    })
  } catch (err) {
    self.postMessage({
      requestId,
      topologyKey,
      positions: [],
      durationMs: +(performance.now() - t0).toFixed(3),
      ok: false,
      error: err?.message || 'Worker layout failed',
    })
  }
}
