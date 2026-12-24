import React from 'react'

/**
 * Sprint 30 — Bounded Chunk Load & Lazy Route Error Boundary.
 * Catches dynamic import / chunk load failures without infinite reload loops.
 */
export default class ChunkLoadErrorBoundary extends React.Component {
  constructor(props) {
    super(props)
    this.state = {
      hasError: false,
      isChunkError: false,
      retryCount: 0,
    }
  }

  static getDerivedStateFromError(error) {
    const msg = error?.message || ''
    const isChunkError =
      error?.name === 'ChunkLoadError' ||
      /loading chunk|failed to fetch dynamically imported module|importing a module script failed/i.test(msg)
    return { hasError: true, isChunkError }
  }

  handleRetry = () => {
    const count = Number(sessionStorage.getItem('sc_chunk_retry_count') || '0')
    if (count >= 2) {
      this.setState({ retryCount: 2 })
      return
    }
    sessionStorage.setItem('sc_chunk_retry_count', String(count + 1))
    window.location.reload()
  }

  render() {
    if (this.state.hasError) {
      const exhausted = this.state.retryCount >= 2
      return (
        <div
          style={{
            minHeight: '100vh',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            backgroundColor: 'var(--color-bg, #0B0F0E)',
            color: 'var(--color-text-primary, #F9FAFB)',
            padding: '1.5rem',
          }}
        >
          <div
            style={{
              maxWidth: '440px',
              width: '100%',
              backgroundColor: 'var(--color-surface, #111815)',
              border: '1px solid var(--color-border, #1F2937)',
              borderRadius: '12px',
              padding: '2rem',
              textAlign: 'center',
            }}
          >
            <h2 style={{ fontSize: '1.25rem', fontWeight: 700, marginBottom: '0.75rem' }}>
              {this.state.isChunkError ? 'Page Module Failed to Load' : 'Something Went Wrong'}
            </h2>
            <p style={{ fontSize: '0.9rem', opacity: 0.8, marginBottom: '1.5rem' }}>
              {exhausted
                ? 'Multiple load attempts failed. Please check your connection or return to the portal.'
                : 'A network interruption prevented this page module from loading. You can safely retry.'}
            </p>
            <div style={{ display: 'flex', gap: '0.75rem', justifyContent: 'center' }}>
              {!exhausted && (
                <button
                  type="button"
                  onClick={this.handleRetry}
                  style={{
                    backgroundColor: 'var(--color-primary, #0F8F6B)',
                    color: '#FFFFFF',
                    border: 'none',
                    borderRadius: '8px',
                    padding: '0.6rem 1.2rem',
                    fontWeight: 600,
                    cursor: 'pointer',
                  }}
                >
                  Retry Loading Page
                </button>
              )}
              <a
                href="/auth/portal-selection"
                style={{
                  border: '1px solid var(--color-border, #374151)',
                  color: 'var(--color-text-primary, #F9FAFB)',
                  borderRadius: '8px',
                  padding: '0.6rem 1.2rem',
                  textDecoration: 'none',
                  fontWeight: 500,
                }}
              >
                Portal Home
              </a>
            </div>
          </div>
        </div>
      )
    }

    return this.props.children
  }
}
