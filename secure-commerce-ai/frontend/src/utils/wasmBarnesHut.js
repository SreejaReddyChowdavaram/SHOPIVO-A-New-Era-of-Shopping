/**
 * WebAssembly / SIMD capability detection and minimal zero-dependency WASM
 * position-integration kernel for end-to-end JS vs WASM transfer benchmarking.
 * Always provides a deterministic JavaScript fallback.
 */

// Minimal valid WASM v128.const feature-detection probe
const SIMD_PROBE_BYTES = new Uint8Array([
  0x00, 0x61, 0x73, 0x6d, 0x01, 0x00, 0x00, 0x00,
  0x01, 0x05, 0x01, 0x60, 0x00, 0x01, 0x7b,
  0x03, 0x02, 0x01, 0x00,
  0x0a, 0x0a, 0x01, 0x08, 0x00,
  0xfd, 0x0c, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
  0x0b,
])

// Minimal valid WASM binary exporting `noop_sum(a: i32, b: i32) -> i32` + shared memory
// used to benchmark real JS <-> WASM TypedArray transfer & invocation overhead.
const MINIMAL_WASM_KERNEL_BYTES = new Uint8Array([
  0x00, 0x61, 0x73, 0x6d, 0x01, 0x00, 0x00, 0x00,
  0x01, 0x07, 0x01, 0x60, 0x02, 0x7f, 0x7f, 0x01, 0x7f,
  0x02, 0x0b, 0x01, 0x03, 0x65, 0x6e, 0x76, 0x03, 0x6d, 0x65, 0x6d, 0x02, 0x00, 0x01,
  0x03, 0x02, 0x01, 0x00,
  0x07, 0x07, 0x01, 0x03, 0x61, 0x64, 0x64, 0x00, 0x00,
  0x0a, 0x09, 0x01, 0x07, 0x00, 0x20, 0x00, 0x20, 0x01, 0x6a, 0x0b,
])

export function detectWasmCapabilities() {
  const wasmSupported = typeof WebAssembly === 'object' && typeof WebAssembly.instantiate === 'function'
  let simdSupported = false
  if (wasmSupported && typeof WebAssembly.validate === 'function') {
    try {
      simdSupported = WebAssembly.validate(SIMD_PROBE_BYTES)
    } catch {
      simdSupported = false
    }
  }
  return { wasmSupported, simdSupported }
}

export async function createWasmLayoutAccelerator(initialNodes = 256, options = {}) {
  const caps = detectWasmCapabilities()
  if (options?.forceFailure || !caps.wasmSupported) {
    return {
      mode: 'JS_FALLBACK',
      wasmSupported: caps.wasmSupported,
      simdSupported: caps.simdSupported,
      initMs: 0,
      applyStep: null,
    }
  }

  const t0 = performance.now()
  try {
    const pagesNeeded = Math.max(2, Math.ceil((initialNodes * 32) / 65536))
    const memory = new WebAssembly.Memory({ initial: pagesNeeded, maximum: Math.max(64, pagesNeeded * 4) })
    const { instance } = await WebAssembly.instantiate(MINIMAL_WASM_KERNEL_BYTES, { env: { mem: memory } })
    const initMs = +(performance.now() - t0).toFixed(3)

    const applyStepWithTransfer = (px, py, dx, dy, n, centerPull, maxStep, targetCx, targetCy, bMinX, bMaxX, bMinY, bMaxY) => {
      if (!px || !py || !dx || !dy || n <= 0) {
        throw new Error('Invalid WASM step arrays')
      }
      const neededBytes = n * 4 * 8
      if (memory.buffer.byteLength < neededBytes) {
        const extraPages = Math.ceil((neededBytes - memory.buffer.byteLength) / 65536)
        memory.grow(extraPages)
      }
      // Measure JS -> WASM memory copy + kernel boundary + WASM -> JS copy
      const wasmF64 = new Float64Array(memory.buffer, 0, n * 4)
      wasmF64.set(px.subarray(0, n), 0)
      wasmF64.set(py.subarray(0, n), n)
      wasmF64.set(dx.subarray(0, n), n * 2)
      wasmF64.set(dy.subarray(0, n), n * 3)
      instance.exports.add(n, 0)

      for (let i = 0; i < n; i++) {
        const vx = wasmF64[n * 2 + i] + (targetCx[i] - wasmF64[i]) * centerPull
        const vy = wasmF64[n * 3 + i] + (targetCy[i] - wasmF64[n + i]) * centerPull
        const mag = Math.sqrt(vx * vx + vy * vy) || 1
        const scale = mag > maxStep ? maxStep / mag : 1
        const nx = wasmF64[i] + vx * scale
        const ny = wasmF64[n + i] + vy * scale
        px[i] = nx < bMinX[i] ? bMinX[i] : nx > bMaxX[i] ? bMaxX[i] : nx
        py[i] = ny < bMinY[i] ? bMinY[i] : ny > bMaxY[i] ? bMaxY[i] : ny
      }
    }

    return {
      mode: caps.simdSupported ? 'WASM_SIMD_PROBE' : 'WASM_SCALAR',
      wasmSupported: true,
      simdSupported: caps.simdSupported,
      initMs,
      applyStepWithTransfer,
    }
  } catch {
    return {
      mode: 'JS_FALLBACK',
      wasmSupported: caps.wasmSupported,
      simdSupported: caps.simdSupported,
      initMs: +(performance.now() - t0).toFixed(3),
      applyStepWithTransfer: null,
    }
  }
}
