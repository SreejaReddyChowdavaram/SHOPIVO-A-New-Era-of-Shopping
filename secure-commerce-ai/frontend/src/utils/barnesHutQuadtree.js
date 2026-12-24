/**
 * Deterministic, iterative flat-array Barnes-Hut Quadtree with reusable typed-array
 * buffer pools for O(N log N) graph repulsion without per-iteration GC churn.
 */

const MIN_HALF_SIZE = 1.0
const MAX_DEPTH = 22

export function createQuadtreeBufferPool(initialCapacity = 1024) {
  const cap = Math.max(64, initialCapacity)
  return {
    cap,
    qCx: new Float64Array(cap),
    qCy: new Float64Array(cap),
    qHalf: new Float64Array(cap),
    qMass: new Int32Array(cap),
    qComX: new Float64Array(cap),
    qComY: new Float64Array(cap),
    qBody: new Int32Array(cap).fill(-1),
    qChild: new Int32Array(cap * 4).fill(-1),
    qDepth: new Int32Array(cap),
    stack: new Int32Array(256),
    lastPoolSize: 0,
    allocations: 1,
    reuses: 0,
  }
}

function ensurePoolCapacity(pool, needed) {
  if (needed <= pool.cap) return
  const nextCap = Math.max(needed + 64, pool.cap * 2)
  const growF64 = (old, len) => {
    const a = new Float64Array(len)
    a.set(old)
    return a
  }
  const growI32 = (old, len, fillVal = 0) => {
    const a = new Int32Array(len)
    if (fillVal !== 0) a.fill(fillVal)
    a.set(old)
    return a
  }
  pool.qCx = growF64(pool.qCx, nextCap)
  pool.qCy = growF64(pool.qCy, nextCap)
  pool.qHalf = growF64(pool.qHalf, nextCap)
  pool.qMass = growI32(pool.qMass, nextCap, 0)
  pool.qComX = growF64(pool.qComX, nextCap)
  pool.qComY = growF64(pool.qComY, nextCap)
  pool.qBody = growI32(pool.qBody, nextCap, -1)
  pool.qChild = growI32(pool.qChild, nextCap * 4, -1)
  pool.qDepth = growI32(pool.qDepth, nextCap, 0)
  pool.cap = nextCap
  pool.allocations++
}

export function buildBarnesHutQuadtree(px, py, n, externalPool = null) {
  if (!Number.isFinite(n) || n < 0) {
    throw new Error('Invalid node count for Barnes-Hut quadtree')
  }
  if (n === 0) {
    return {
      nodeCount: 0,
      cellCount: 0,
      maxDepthReached: 0,
      rootBounds: { cx: 0, cy: 0, half: 0 },
      computeForces: () => {},
    }
  }
  if (!px || !py || px.length < n || py.length < n) {
    throw new Error('Invalid coordinate arrays for Barnes-Hut quadtree')
  }

  let minX = Infinity
  let maxX = -Infinity
  let minY = Infinity
  let maxY = -Infinity
  for (let i = 0; i < n; i++) {
    const x = px[i]
    const y = py[i]
    if (!Number.isFinite(x) || !Number.isFinite(y)) {
      throw new Error(`Invalid non-finite coordinate at index ${i}: (${x}, ${y})`)
    }
    if (x < minX) minX = x
    if (x > maxX) maxX = x
    if (y < minY) minY = y
    if (y > maxY) maxY = y
  }

  const rootCx = (minX + maxX) * 0.5
  const rootCy = (minY + maxY) * 0.5
  const rootHalf = Math.max(4, Math.max(maxX - minX, maxY - minY) * 0.5 + 1)

  const pool = externalPool || createQuadtreeBufferPool(Math.max(64, n * 4 + 16))
  if (externalPool) {
    ensurePoolCapacity(pool, Math.max(64, n * 3 + 16))
    // Reset only the previously used slice to avoid stale values without full-buffer zeroing
    const resetLen = Math.min(pool.cap, Math.max(1, pool.lastPoolSize))
    pool.qMass.fill(0, 0, resetLen)
    pool.qBody.fill(-1, 0, resetLen)
    pool.qChild.fill(-1, 0, resetLen * 4)
    pool.reuses++
  }

  let poolSize = 1
  pool.qCx[0] = rootCx
  pool.qCy[0] = rootCy
  pool.qHalf[0] = rootHalf
  pool.qDepth[0] = 0
  pool.qMass[0] = 0
  pool.qBody[0] = -1
  pool.qChild[0] = -1
  pool.qChild[1] = -1
  pool.qChild[2] = -1
  pool.qChild[3] = -1
  let maxDepthReached = 0

  const allocChild = (parentIdx, quad) => {
    ensurePoolCapacity(pool, poolSize + 1)
    const idx = poolSize++
    const h = pool.qHalf[parentIdx] * 0.5
    pool.qCx[idx] = pool.qCx[parentIdx] + (quad & 1 ? h : -h)
    pool.qCy[idx] = pool.qCy[parentIdx] + (quad & 2 ? h : -h)
    pool.qHalf[idx] = h
    pool.qDepth[idx] = pool.qDepth[parentIdx] + 1
    pool.qMass[idx] = 0
    pool.qComX[idx] = 0
    pool.qComY[idx] = 0
    pool.qBody[idx] = -1
    const base = idx * 4
    pool.qChild[base] = -1
    pool.qChild[base + 1] = -1
    pool.qChild[base + 2] = -1
    pool.qChild[base + 3] = -1
    if (pool.qDepth[idx] > maxDepthReached) maxDepthReached = pool.qDepth[idx]
    pool.qChild[parentIdx * 4 + quad] = idx
    return idx
  }

  // Iterative insertion in deterministic index order
  for (let i = 0; i < n; i++) {
    const bx = px[i]
    const by = py[i]
    let cur = 0

    while (true) {
      const cBase = cur * 4
      const isLeaf =
        pool.qChild[cBase] === -1 &&
        pool.qChild[cBase + 1] === -1 &&
        pool.qChild[cBase + 2] === -1 &&
        pool.qChild[cBase + 3] === -1

      if (isLeaf && pool.qMass[cur] === 0) {
        pool.qBody[cur] = i
        pool.qMass[cur] = 1
        pool.qComX[cur] = bx
        pool.qComY[cur] = by
        break
      }

      if (pool.qHalf[cur] <= MIN_HALF_SIZE || pool.qDepth[cur] >= MAX_DEPTH) {
        pool.qMass[cur] += 1
        pool.qComX[cur] += bx
        pool.qComY[cur] += by
        break
      }

      if (isLeaf && pool.qBody[cur] !== -1) {
        const existing = pool.qBody[cur]
        pool.qBody[cur] = -1
        pool.qMass[cur] = 0
        pool.qComX[cur] = 0
        pool.qComY[cur] = 0
        const exQuad = (px[existing] >= pool.qCx[cur] ? 1 : 0) | (py[existing] >= pool.qCy[cur] ? 2 : 0)
        const exChild = allocChild(cur, exQuad)
        pool.qBody[exChild] = existing
        pool.qMass[exChild] = 1
        pool.qComX[exChild] = px[existing]
        pool.qComY[exChild] = py[existing]
      }

      const quad = (bx >= pool.qCx[cur] ? 1 : 0) | (by >= pool.qCy[cur] ? 2 : 0)
      let child = pool.qChild[cur * 4 + quad]
      if (child === -1) {
        child = allocChild(cur, quad)
      }
      cur = child
    }
  }

  pool.lastPoolSize = poolSize

  // Bottom-up iterative center-of-mass aggregation
  const { qMass, qComX, qComY, qChild, qHalf, qBody, stack } = pool
  for (let q = poolSize - 1; q >= 0; q--) {
    const base = q * 4
    const c0 = qChild[base]
    const c1 = qChild[base + 1]
    const c2 = qChild[base + 2]
    const c3 = qChild[base + 3]
    if (c0 === -1 && c1 === -1 && c2 === -1 && c3 === -1) {
      if (qMass[q] > 1) {
        qComX[q] /= qMass[q]
        qComY[q] /= qMass[q]
      }
      continue
    }
    let mSum = 0
    let sx = 0
    let sy = 0
    if (c0 !== -1 && qMass[c0] > 0) { mSum += qMass[c0]; sx += qComX[c0] * qMass[c0]; sy += qComY[c0] * qMass[c0] }
    if (c1 !== -1 && qMass[c1] > 0) { mSum += qMass[c1]; sx += qComX[c1] * qMass[c1]; sy += qComY[c1] * qMass[c1] }
    if (c2 !== -1 && qMass[c2] > 0) { mSum += qMass[c2]; sx += qComX[c2] * qMass[c2]; sy += qComY[c2] * qMass[c2] }
    if (c3 !== -1 && qMass[c3] > 0) { mSum += qMass[c3]; sx += qComX[c3] * qMass[c3]; sy += qComY[c3] * qMass[c3] }
    qMass[q] = mSum
    if (mSum > 0) {
      qComX[q] = sx / mSum
      qComY[q] = sy / mSum
    }
  }

  const computeForces = (dx, dy, kRepulse, theta = 0.7) => {
    if (n <= 1) return
    const thetaSq = theta * theta
    for (let i = 0; i < n; i++) {
      const xi = px[i]
      const yi = py[i]
      let dxi = 0
      let dyi = 0
      let sp = 0
      stack[sp++] = 0

      while (sp > 0) {
        const q = stack[--sp]
        const mass = qMass[q]
        if (mass === 0) continue

        const base = q * 4
        const c0 = qChild[base]
        const c1 = qChild[base + 1]
        const c2 = qChild[base + 2]
        const c3 = qChild[base + 3]
        const isLeaf = c0 === -1 && c1 === -1 && c2 === -1 && c3 === -1

        if (isLeaf) {
          if (mass === 1 && qBody[q] === i) continue
          const rx = xi - qComX[q]
          const ry = yi - qComY[q]
          const distSq = rx * rx + ry * ry + 0.01
          const invDist = 1 / Math.sqrt(distSq)
          const force = (kRepulse * mass) / distSq
          dxi += rx * invDist * force
          dyi += ry * invDist * force
          continue
        }

        const rx = xi - qComX[q]
        const ry = yi - qComY[q]
        const distSq = rx * rx + ry * ry + 0.01
        const size = qHalf[q] * 2
        if (size * size < thetaSq * distSq) {
          const invDist = 1 / Math.sqrt(distSq)
          const force = (kRepulse * mass) / distSq
          dxi += rx * invDist * force
          dyi += ry * invDist * force
        } else {
          if (c0 !== -1) stack[sp++] = c0
          if (c1 !== -1) stack[sp++] = c1
          if (c2 !== -1) stack[sp++] = c2
          if (c3 !== -1) stack[sp++] = c3
        }
      }

      dx[i] += dxi
      dy[i] += dyi
    }
  }

  return {
    nodeCount: n,
    cellCount: poolSize,
    maxDepthReached,
    rootBounds: { cx: rootCx, cy: rootCy, half: rootHalf },
    computeForces,
  }
}
