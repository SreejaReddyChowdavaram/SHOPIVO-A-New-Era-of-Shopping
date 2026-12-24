import React, { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import {
  Gauge, ShieldCheck, ShieldAlert, Award, Search,
  CheckCircle2, AlertTriangle, ArrowRight, Loader2, Info
} from 'lucide-react'
import { getUserTrustScore } from '@/services/fraudService'

const TRUST_LEVELS = [
  { level: 'EXCELLENT', range: '90 - 100', color: '#15803d', bg: '#dcfce7', desc: 'Long-standing customer, frequent successful orders, zero payment failures or alerts.' },
  { level: 'GOOD', range: '75 - 89', color: '#0284c7', bg: '#e0f2fe', desc: 'Standard reputable account with consistent positive activity and verified identity.' },
  { level: 'MODERATE', range: '50 - 74', color: '#d97706', bg: '#fef3c7', desc: 'New accounts or occasional minor payment retries; monitored without restriction.' },
  { level: 'HIGH_RISK', range: '30 - 49', color: '#ea580c', bg: '#ffedd5', desc: 'Frequent payment failures, elevated cancellation rate, or active open fraud alerts.' },
  { level: 'CRITICAL', range: '0 - 29', color: '#dc2626', bg: '#fee2e2', desc: 'Bursts of failed transactions, impossible travel telemetry, or repetitive fraud alerts.' }
]

const TrustScores = () => {
  const navigate = useNavigate()
  const [searchUserId, setSearchUserId] = useState('')
  const [loading, setLoading] = useState(false)
  const [scoreResult, setScoreResult] = useState(null)
  const [error, setError] = useState(null)

  const handleLookup = async (e) => {
    e.preventDefault()
    if (!searchUserId.trim()) return
    setLoading(true)
    setError(null)
    try {
      const data = await getUserTrustScore(searchUserId.trim())
      setScoreResult(data)
    } catch (err) {
      setError(err?.message || 'Failed to fetch trust score')
      setScoreResult(null)
    } finally {
      setLoading(false)
    }
  }

  return (
    <div className="fade-in" style={{ paddingBottom: '3rem' }}>
      {/* Header */}
      <div style={{ marginBottom: '1.5rem' }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', marginBottom: '0.25rem' }}>
          <Gauge size={24} style={{ color: 'var(--color-primary)' }} />
          <h1 style={{ fontSize: '1.75rem', fontWeight: '700', color: 'var(--color-text-primary)', margin: 0 }}>
            Customer Trust Scoring Engine
          </h1>
        </div>
        <p style={{ color: 'var(--color-text-secondary)', margin: 0, fontSize: '0.9rem' }}>
          Transparent dynamic scoring (0–100) reflecting account tenure, successful transactions, and risk history.
        </p>
      </div>

      {/* Lookup Card */}
      <div className="card" style={{ padding: '1.5rem', marginBottom: '2rem' }}>
        <h3 style={{ margin: '0 0 1rem', fontSize: '1.1rem', fontWeight: '700' }}>
          Lookup User Trust Score
        </h3>
        <form onSubmit={handleLookup} style={{ display: 'flex', gap: '0.75rem', maxWidth: '480px' }}>
          <input
            type="text"
            placeholder="Enter User ID (e.g. 1, 2, 42)..."
            value={searchUserId}
            onChange={(e) => setSearchUserId(e.target.value)}
            style={{
              flex: 1,
              padding: '0.5rem 0.75rem',
              borderRadius: '6px',
              border: '1px solid var(--color-border)',
              background: 'var(--color-bg-card)',
              color: 'var(--color-text-primary)'
            }}
          />
          <button
            type="submit"
            disabled={loading || !searchUserId.trim()}
            className="btn btn-primary"
            style={{ display: 'flex', alignItems: 'center', gap: '0.4rem' }}
          >
            {loading ? <Loader2 size={16} className="spin" /> : <Search size={16} />}
            Evaluate
          </button>
        </form>

        {error && (
          <div style={{ padding: '0.75rem 1rem', background: '#fee2e2', color: '#b91c1c', borderRadius: '8px', marginTop: '1rem', fontSize: '0.9rem' }}>
            {error}
          </div>
        )}

        {scoreResult && (
          <div style={{
            marginTop: '1.5rem',
            padding: '1.25rem',
            borderRadius: '8px',
            border: '1px solid var(--color-border)',
            background: 'var(--color-bg-subtle, rgba(0,0,0,0.02))',
            display: 'flex',
            justifyContent: 'space-between',
            alignItems: 'center',
            flexWrap: 'wrap',
            gap: '1rem'
          }}>
            <div>
              <div style={{ fontSize: '1.1rem', fontWeight: '700', color: 'var(--color-text-primary)' }}>
                User #{scoreResult.userId} — {scoreResult.email}
              </div>
              <div style={{ color: 'var(--color-text-secondary)', fontSize: '0.85rem', marginTop: '0.2rem' }}>
                Total Orders: {scoreResult.totalOrders} • Lifetime Value: ₹{scoreResult.totalSpent?.toLocaleString('en-IN') || '0'}
              </div>
              <div style={{ color: 'var(--color-text-secondary)', fontSize: '0.85rem', marginTop: '0.1rem' }}>
                Account Age: {scoreResult.accountAgeDays} days • Payment Failures (24h): {scoreResult.failedPaymentsCount}
              </div>
            </div>

            <div style={{ display: 'flex', alignItems: 'center', gap: '1.5rem' }}>
              <div style={{ textAlign: 'center' }}>
                <div style={{ fontSize: '2.2rem', fontWeight: '800', color: 'var(--color-primary)' }}>
                  {scoreResult.trustScore}
                </div>
                <div style={{ fontSize: '0.8rem', fontWeight: '700', textTransform: 'uppercase' }}>
                  {scoreResult.trustLevel}
                </div>
              </div>

              <button
                onClick={() => navigate(`/admin/fraud-investigation?userId=${scoreResult.userId}`)}
                className="btn btn-secondary"
                style={{ display: 'flex', alignItems: 'center', gap: '0.3rem', fontSize: '0.85rem' }}
              >
                Full Dossier <ArrowRight size={14} />
              </button>
            </div>
          </div>
        )}
      </div>

      {/* Trust Score Architecture Guide */}
      <h3 style={{ margin: '0 0 1rem', fontSize: '1.15rem', fontWeight: '700', color: 'var(--color-text-primary)' }}>
        Trust Level Tier Reference
      </h3>
      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(280px, 1fr))', gap: '1rem', marginBottom: '2rem' }}>
        {TRUST_LEVELS.map((t) => (
          <div key={t.level} className="card" style={{ padding: '1.25rem', borderLeft: `4px solid ${t.color}` }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '0.5rem' }}>
              <span style={{ fontWeight: '700', color: t.color }}>{t.level}</span>
              <span style={{ fontSize: '0.8rem', fontWeight: '700', padding: '0.1rem 0.5rem', borderRadius: '4px', background: t.bg, color: t.color }}>
                {t.range}
              </span>
            </div>
            <p style={{ fontSize: '0.85rem', color: 'var(--color-text-secondary)', margin: 0 }}>
              {t.desc}
            </p>
          </div>
        ))}
      </div>

      {/* Algorithmic Factors */}
      <div className="card" style={{ padding: '1.5rem' }}>
        <h3 style={{ margin: '0 0 0.75rem', fontSize: '1.1rem', fontWeight: '700', display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
          <Info size={18} style={{ color: 'var(--color-primary)' }} />
          Scoring Methodology
        </h3>
        <p style={{ color: 'var(--color-text-secondary)', fontSize: '0.875rem', marginBottom: '1rem' }}>
          SHOPIVO dynamically calculates Trust Scores starting from a baseline score of 70, adjusting dynamically across five weighted signals:
        </p>
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(220px, 1fr))', gap: '1rem', fontSize: '0.85rem' }}>
          <div style={{ padding: '0.75rem', borderRadius: '6px', background: 'var(--color-bg-subtle, rgba(0,0,0,0.02))' }}>
            <div style={{ fontWeight: '600', color: '#15803d', marginBottom: '0.2rem' }}>+ Account Age Bonus</div>
            <div style={{ color: 'var(--color-text-secondary)' }}>Accounts over 30, 90, and 180 days receive incremental trust weight (+5 to +15 pts).</div>
          </div>
          <div style={{ padding: '0.75rem', borderRadius: '6px', background: 'var(--color-bg-subtle, rgba(0,0,0,0.02))' }}>
            <div style={{ fontWeight: '600', color: '#15803d', marginBottom: '0.2rem' }}>+ Order History Bonus</div>
            <div style={{ color: 'var(--color-text-secondary)' }}>Completed orders without dispute yield +2 pts per order (capped at +20 pts).</div>
          </div>
          <div style={{ padding: '0.75rem', borderRadius: '6px', background: 'var(--color-bg-subtle, rgba(0,0,0,0.02))' }}>
            <div style={{ fontWeight: '600', color: '#dc2626', marginBottom: '0.2rem' }}>- Payment Failure Penalty</div>
            <div style={{ color: 'var(--color-text-secondary)' }}>Bursts of failed payment attempts in 24 hours deduct -10 pts per incident.</div>
          </div>
          <div style={{ padding: '0.75rem', borderRadius: '6px', background: 'var(--color-bg-subtle, rgba(0,0,0,0.02))' }}>
            <div style={{ fontWeight: '600', color: '#dc2626', marginBottom: '0.2rem' }}>- Cancellation & Alert Penalty</div>
            <div style={{ color: 'var(--color-text-secondary)' }}>High cancellation ratios and active fraud alerts deduct -10 to -25 pts.</div>
          </div>
        </div>
      </div>
    </div>
  )
}

export default TrustScores
