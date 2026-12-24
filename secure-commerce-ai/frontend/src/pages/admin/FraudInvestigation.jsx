import React, { useState, useEffect } from 'react'
import { useSearchParams, useNavigate } from 'react-router-dom'
import {
  Search, ShieldAlert, ShieldCheck, UserCheck, AlertTriangle,
  Clock, MapPin, Globe, Laptop, ArrowLeft, Loader2,
  Activity, ShoppingBag, CreditCard, AlertOctagon, CheckCircle2
} from 'lucide-react'
import { getUserInvestigation, getUserTrustScore } from '@/services/fraudService'

const TRUST_LEVEL_COLORS = {
  EXCELLENT: { bg: '#dcfce7', text: '#15803d', border: '#bbf7d0' },
  GOOD: { bg: '#e0f2fe', text: '#0284c7', border: '#bae6fd' },
  MODERATE: { bg: '#fef3c7', text: '#d97706', border: '#fde68a' },
  HIGH_RISK: { bg: '#ffedd5', text: '#ea580c', border: '#fed7aa' },
  CRITICAL: { bg: '#fee2e2', text: '#dc2626', border: '#fecaca' }
}

const FraudInvestigation = () => {
  const [searchParams, setSearchParams] = useSearchParams()
  const navigate = useNavigate()
  const initialUserId = searchParams.get('userId') || ''

  const [userIdInput, setUserIdInput] = useState(initialUserId)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState(null)
  const [investigationData, setInvestigationData] = useState(null)
  const [trustScoreData, setTrustScoreData] = useState(null)

  const handleSearch = async (targetId) => {
    const id = targetId || userIdInput.trim()
    if (!id) return
    setLoading(true)
    setError(null)
    try {
      const [inv, trust] = await Promise.all([
        getUserInvestigation(id),
        getUserTrustScore(id)
      ])
      setInvestigationData(inv)
      setTrustScoreData(trust)
      setSearchParams({ userId: id })
    } catch (err) {
      setError(err?.message || 'Failed to retrieve fraud investigation dossier')
      setInvestigationData(null)
      setTrustScoreData(null)
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    if (initialUserId) {
      handleSearch(initialUserId)
    }
  }, [initialUserId])

  const onFormSubmit = (e) => {
    e.preventDefault()
    handleSearch(userIdInput)
  }

  const trustColor = trustScoreData
    ? (TRUST_LEVEL_COLORS[trustScoreData.trustLevel] || TRUST_LEVEL_COLORS.MODERATE)
    : TRUST_LEVEL_COLORS.MODERATE

  return (
    <div className="fade-in" style={{ paddingBottom: '3rem' }}>
      {/* Header */}
      <div style={{ display: 'flex', alignItems: 'center', gap: '1rem', marginBottom: '1.5rem', flexWrap: 'wrap' }}>
        <button
          onClick={() => navigate('/admin/fraud-alerts')}
          className="btn btn-secondary"
          style={{ padding: '0.4rem 0.6rem', display: 'flex', alignItems: 'center', gap: '0.3rem', fontSize: '0.85rem' }}
        >
          <ArrowLeft size={16} /> Back to Alerts
        </button>
        <div>
          <h1 style={{ fontSize: '1.75rem', fontWeight: '700', color: 'var(--color-text-primary)', margin: 0 }}>
            Fraud Dossier & User Investigation
          </h1>
          <p style={{ color: 'var(--color-text-secondary)', margin: 0, fontSize: '0.9rem' }}>
            Multi-dimensional risk analysis: login history, telemetry, order patterns, and trust score.
          </p>
        </div>
      </div>

      {/* Search Bar */}
      <div className="card" style={{ padding: '1rem', marginBottom: '1.5rem' }}>
        <form onSubmit={onFormSubmit} style={{ display: 'flex', gap: '0.75rem', alignItems: 'center', flexWrap: 'wrap' }}>
          <div style={{ position: 'relative', flex: '1 1 300px' }}>
            <Search size={16} style={{ position: 'absolute', left: '0.75rem', top: '50%', transform: 'translateY(-50%)', color: 'var(--color-text-secondary)' }} />
            <input
              type="text"
              placeholder="Enter User ID (e.g. 1, 2, 42)..."
              value={userIdInput}
              onChange={(e) => setUserIdInput(e.target.value)}
              style={{
                width: '100%',
                padding: '0.5rem 0.75rem 0.5rem 2.25rem',
                borderRadius: '6px',
                border: '1px solid var(--color-border)',
                background: 'var(--color-bg-card)',
                color: 'var(--color-text-primary)'
              }}
            />
          </div>
          <button
            type="submit"
            disabled={loading || !userIdInput.trim()}
            className="btn btn-primary"
            style={{ display: 'flex', alignItems: 'center', gap: '0.4rem' }}
          >
            {loading ? <Loader2 size={16} className="spin" /> : <Search size={16} />}
            Investigate
          </button>
        </form>
      </div>

      {error && (
        <div style={{ padding: '0.75rem 1rem', background: '#fee2e2', color: '#b91c1c', borderRadius: '8px', marginBottom: '1.25rem', fontSize: '0.9rem' }}>
          {error}
        </div>
      )}

      {/* Investigation Content */}
      {investigationData && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: '1.5rem' }}>
          {/* Identity & Trust Banner */}
          <div className="card" style={{ padding: '1.5rem', display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: '1.5rem' }}>
            <div>
              <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem', marginBottom: '0.25rem' }}>
                <span style={{ fontSize: '1.35rem', fontWeight: '700', color: 'var(--color-text-primary)' }}>
                  {investigationData.fullName}
                </span>
                <span style={{
                  padding: '0.2rem 0.6rem',
                  borderRadius: '9999px',
                  fontSize: '0.75rem',
                  fontWeight: '700',
                  background: investigationData.userStatus === 'ACTIVE' ? '#dcfce7' : '#fee2e2',
                  color: investigationData.userStatus === 'ACTIVE' ? '#15803d' : '#b91c1c'
                }}>
                  {investigationData.userStatus}
                </span>
              </div>
              <div style={{ color: 'var(--color-text-secondary)', fontSize: '0.875rem' }}>
                User ID: #{investigationData.userId} • {investigationData.email} • Role: {investigationData.role}
              </div>
              <div style={{ color: 'var(--color-text-secondary)', fontSize: '0.8rem', marginTop: '0.25rem' }}>
                Account created: {investigationData.accountCreatedAt ? new Date(investigationData.accountCreatedAt).toLocaleString() : 'N/A'}
              </div>
            </div>

            {/* Trust Score Pill */}
            {trustScoreData && (
              <div style={{
                padding: '1rem 1.5rem',
                borderRadius: '8px',
                background: trustColor.bg,
                border: `1px solid ${trustColor.border}`,
                textAlign: 'center'
              }}>
                <div style={{ fontSize: '0.75rem', fontWeight: '700', color: trustColor.text, textTransform: 'uppercase', letterSpacing: '0.05em' }}>
                  Platform Trust Score
                </div>
                <div style={{ fontSize: '2rem', fontWeight: '800', color: trustColor.text }}>
                  {trustScoreData.trustScore} / 100
                </div>
                <div style={{ fontSize: '0.8rem', fontWeight: '600', color: trustColor.text }}>
                  {trustScoreData.trustLevel}
                </div>
              </div>
            )}
          </div>

          {/* Quick Metrics Grid */}
          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(180px, 1fr))', gap: '1rem' }}>
            <div className="card" style={{ padding: '1rem' }}>
              <div style={{ fontSize: '0.8rem', color: 'var(--color-text-secondary)', marginBottom: '0.3rem' }}>Total Orders</div>
              <div style={{ fontSize: '1.4rem', fontWeight: '700', color: 'var(--color-text-primary)' }}>
                {investigationData.totalOrders}
              </div>
            </div>
            <div className="card" style={{ padding: '1rem' }}>
              <div style={{ fontSize: '0.8rem', color: 'var(--color-text-secondary)', marginBottom: '0.3rem' }}>Lifetime Spend</div>
              <div style={{ fontSize: '1.4rem', fontWeight: '700', color: 'var(--color-text-primary)' }}>
                ₹{investigationData.totalSpent?.toLocaleString('en-IN') || '0'}
              </div>
            </div>
            <div className="card" style={{ padding: '1rem' }}>
              <div style={{ fontSize: '0.8rem', color: 'var(--color-text-secondary)', marginBottom: '0.3rem' }}>Cancelled Orders</div>
              <div style={{ fontSize: '1.4rem', fontWeight: '700', color: investigationData.cancelledOrders > 0 ? '#ea580c' : 'var(--color-text-primary)' }}>
                {investigationData.cancelledOrders}
              </div>
            </div>
            <div className="card" style={{ padding: '1rem' }}>
              <div style={{ fontSize: '0.8rem', color: 'var(--color-text-secondary)', marginBottom: '0.3rem' }}>Failed Payments (24h)</div>
              <div style={{ fontSize: '1.4rem', fontWeight: '700', color: investigationData.failedPaymentsLast24h > 0 ? '#dc2626' : 'var(--color-text-primary)' }}>
                {investigationData.failedPaymentsLast24h}
              </div>
            </div>
            <div className="card" style={{ padding: '1rem' }}>
              <div style={{ fontSize: '0.8rem', color: 'var(--color-text-secondary)', marginBottom: '0.3rem' }}>Total Alerts Triggered</div>
              <div style={{ fontSize: '1.4rem', fontWeight: '700', color: investigationData.alertsCount > 0 ? '#dc2626' : 'var(--color-text-primary)' }}>
                {investigationData.alertsCount}
              </div>
            </div>
          </div>

          {/* Two-Column Telemetry & Alerts */}
          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(400px, 1fr))', gap: '1.5rem' }}>
            {/* Recent Login Telemetry */}
            <div className="card" style={{ padding: '1.25rem' }}>
              <h3 style={{ margin: '0 0 1rem', fontSize: '1.1rem', fontWeight: '700', display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
                <Laptop size={18} style={{ color: 'var(--color-primary)' }} />
                Recent Login Telemetry ({investigationData.recentLogins?.length || 0})
              </h3>
              {(!investigationData.recentLogins || investigationData.recentLogins.length === 0) ? (
                <p style={{ color: 'var(--color-text-secondary)', fontSize: '0.85rem' }}>No recent login records available.</p>
              ) : (
                <div style={{ display: 'flex', flexDirection: 'column', gap: '0.75rem' }}>
                  {investigationData.recentLogins.slice(0, 8).map((l, idx) => (
                    <div key={idx} style={{
                      padding: '0.75rem',
                      borderRadius: '6px',
                      background: 'var(--color-bg-subtle, rgba(0,0,0,0.02))',
                      border: '1px solid var(--color-border)',
                      fontSize: '0.85rem'
                    }}>
                      <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '0.25rem' }}>
                        <span style={{ fontWeight: '600' }}>{l.ipAddress || 'IP N/A'}</span>
                        <span style={{
                          padding: '0.1rem 0.4rem',
                          borderRadius: '4px',
                          fontSize: '0.7rem',
                          fontWeight: '700',
                          background: l.loginResult === 'SUCCESS' ? '#dcfce7' : '#fee2e2',
                          color: l.loginResult === 'SUCCESS' ? '#15803d' : '#b91c1c'
                        }}>
                          {l.loginResult}
                        </span>
                      </div>
                      <div style={{ color: 'var(--color-text-secondary)', fontSize: '0.78rem' }}>
                        Location: {l.city || 'Unknown City'}, {l.country || 'Unknown Country'} • {l.device || 'Web Browser'}
                      </div>
                      <div style={{ color: 'var(--color-text-disabled)', fontSize: '0.75rem', marginTop: '0.2rem' }}>
                        {l.timestamp ? new Date(l.timestamp).toLocaleString() : ''}
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </div>

            {/* Fraud History & Alerts */}
            <div className="card" style={{ padding: '1.25rem' }}>
              <h3 style={{ margin: '0 0 1rem', fontSize: '1.1rem', fontWeight: '700', display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
                <ShieldAlert size={18} style={{ color: '#ea580c' }} />
                User Fraud Alerts ({investigationData.alerts?.length || 0})
              </h3>
              {(!investigationData.alerts || investigationData.alerts.length === 0) ? (
                <div style={{ textAlign: 'center', padding: '2rem 1rem' }}>
                  <ShieldCheck size={32} style={{ color: '#15803d', margin: '0 auto 0.5rem' }} />
                  <p style={{ fontWeight: '600', color: 'var(--color-text-primary)' }}>Clean Record</p>
                  <p style={{ color: 'var(--color-text-secondary)', fontSize: '0.85rem' }}>This user has never triggered any security or fraud alerts.</p>
                </div>
              ) : (
                <div style={{ display: 'flex', flexDirection: 'column', gap: '0.75rem' }}>
                  {investigationData.alerts.map((a) => (
                    <div key={a.id} style={{
                      padding: '0.75rem',
                      borderRadius: '6px',
                      background: 'var(--color-bg-subtle, rgba(0,0,0,0.02))',
                      border: '1px solid var(--color-border)',
                      fontSize: '0.85rem'
                    }}>
                      <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '0.25rem' }}>
                        <span style={{ fontWeight: '700' }}>Alert #{a.id} • {a.severity}</span>
                        <span style={{
                          padding: '0.1rem 0.4rem',
                          borderRadius: '4px',
                          fontSize: '0.7rem',
                          fontWeight: '700',
                          background: a.status === 'RESOLVED' ? '#dcfce7' : '#fee2e2',
                          color: a.status === 'RESOLVED' ? '#15803d' : '#b91c1c'
                        }}>
                          {a.status}
                        </span>
                      </div>
                      <div style={{ color: 'var(--color-text-primary)', fontWeight: '500' }}>
                        {a.triggerReason}
                      </div>
                      <div style={{ color: 'var(--color-text-secondary)', fontSize: '0.78rem', marginTop: '0.2rem' }}>
                        Order: {a.orderReference || `#${a.orderId}`} • Risk: {a.riskScore}/100
                      </div>
                      {a.resolutionNotes && (
                        <div style={{ marginTop: '0.3rem', padding: '0.3rem 0.5rem', background: 'rgba(0,0,0,0.04)', borderRadius: '4px', fontSize: '0.75rem', fontStyle: 'italic' }}>
                          Resolution: {a.resolutionNotes}
                        </div>
                      )}
                    </div>
                  ))}
                </div>
              )}
            </div>
          </div>
        </div>
      )}
    </div>
  )
}

export default FraudInvestigation
