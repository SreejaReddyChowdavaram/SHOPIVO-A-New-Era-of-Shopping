/**
 * Sprint 27 — Full-Stack Target Blocking & Real-Backend Verification Helper.
 *
 * 1. Blocks all non-localhost network requests (e.g. production Render, live Razorpay, external hosts).
 * 2. Never mocks /api/** responses — lets real HTTP traffic reach http://127.0.0.1:8085/api.
 * 3. Records observed real backend API responses for test assertions.
 */
export const E2E_API_URL = process.env.VITE_API_URL || 'http://127.0.0.1:8085/api'

export async function installFullStackTargetGuard(page) {
  const blockedRequests = []
  const backendResponses = []

  await page.route('**/*', async (route) => {
    const url = route.request().url()
    if (
      url.startsWith('http://127.0.0.1:') ||
      url.startsWith('http://localhost:') ||
      url.startsWith('data:') ||
      url.startsWith('blob:')
    ) {
      await route.continue()
      return
    }
    blockedRequests.push(url)
    await route.abort('blockedbyclient')
  })

  page.on('response', (res) => {
    const url = res.url()
    if (url.startsWith(E2E_API_URL)) {
      backendResponses.push({
        url,
        status: res.status(),
        method: res.request().method(),
      })
    }
  })

  return {
    blockedRequests,
    backendResponses,
  }
}

export async function apiRequestJson(page, path, { method = 'GET', token = null, body = null } = {}) {
  return page.evaluate(
    async ({ apiUrl, path, method, token, body }) => {
      const headers = { 'Content-Type': 'application/json' }
      if (token) headers.Authorization = `Bearer ${token}`
      const res = await fetch(`${apiUrl}${path}`, {
        method,
        headers,
        body: body ? JSON.stringify(body) : undefined,
      })
      const text = await res.text()
      let json = null
      try {
        json = JSON.parse(text)
      } catch {
        json = { raw: text }
      }
      return { status: res.status, ok: res.ok, json }
    },
    { apiUrl: E2E_API_URL, path, method, token, body }
  )
}
