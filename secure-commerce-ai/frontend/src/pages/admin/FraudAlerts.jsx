import React, { useState, useEffect } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import {
  ShieldAlert, ShieldCheck, AlertTriangle, CheckCircle2,
  Clock, Filter, Eye, RefreshCw, Loader2, ArrowUpRight,
  UserCheck, AlertOctagon, HelpCircle, X
} from 'lucide-react'
import { getFraudOverview, getFraudAlerts, resolveFraudAlert } from '@/services/fraudService'
import { ROUTES } from '@/constants/routes'

const SEVERITY_COLORS = {
  LOW: { bg: '#e0f2fe', text: '#0284c7', border: '#bae6fd' },
  MEDIUM: { bg: '#fef3c7', text: '#d97706', border: '#fde68a' },
  HIGH: { bg: '#ffedd5', text: '#ea580c', border: '#fed7aa' },
  CRITICAL: { bg: '#fee2e2', text: '#dc2626', border: '#fecaca' }
}

const STATUS_BADGES = {
  OPEN: { bg: '#fee2e2', text: '#b91c1c', label: 'Open' },
  INVESTIGATING: { bg: '#fef3c7', text: '#b45309', label: 'Investigating' },
  RESOLVED: { bg: '#dcfce7', text: '#15803d', label: 'Resolved' },
  FALSE_POSITIVE: { bg: '#f3f4f6', text: '#4b5563', label: 'False Positive' }
}

const FraudAlerts = () => {
  const navigate = useNavigate()
  const [overview, setOverview] = useState(null)
  const [alerts, setAlerts] = useState([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)
  const [successMsg, setSuccessMsg] = useState(null)

  // Filters & Pagination
  const [statusFilter, setStatusFilter] = useState('')
  const [severityFilter, setSeverityFilter] = useState('')
  const [page, setPage] = useState(0)
  const [totalPages, setTotalPages] = useState(1)
  const [totalAlerts, setTotalAlerts] = useState(0)

  // Resolution Modal
  const [resolvingAlert, setResolvingAlert] = useState(null)
  const [resolveStatus, setResolveStatus] = useState('RESOLVED')
  const [adjudicationOutcome, setAdjudicationOutcome] = useState('LEGITIMATE_TRANSACTION')
  const [resolveNotes, setResolveNotes] = useState('')
  const [submittingResolution, setSubmittingResolution] = useState(false)

  const fetchData = async () => {
    setLoading(true)
    setError(null)
    try {
      const [overviewData, alertsData] = await Promise.all([
        getFraudOverview(),
        getFraudAlerts({
          status: statusFilter || undefined,
          severity: severityFilter || undefined,
          page,
          size: 15
        })
      ])
      setOverview(overviewData)
      setAlerts(alertsData?.content || [])
      setTotalPages(alertsData?.totalPages || 1)
      setTotalAlerts(alertsData?.totalElements || 0)
    } catch (err) {
      setError(err?.message || 'Failed to fetch fraud alerts data')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    fetchData()
  }, [statusFilter, severityFilter, page])

  const handleOpenResolve = (alert) => {
    setResolvingAlert(alert)
    setResolveStatus('RESOLVED')
    setAdjudicationOutcome(alert.adjudicationOutcome && alert.adjudicationOutcome !== 'UNVERIFIED' ? alert.adjudicationOutcome : 'LEGITIMATE_TRANSACTION')
    setResolveNotes(alert.resolutionNote || '')
  }

  const handleCloseResolve = () => {
    setResolvingAlert(null)
    setResolveNotes('')
  }

  const handleSubmitResolve = async (e) => {
    e.preventDefault()
    if (!resolvingAlert) return
    setSubmittingResolution(true)
    try {
      await resolveFraudAlert(resolvingAlert.id, {
        status: resolveStatus,
        resolutionNotes: resolveNotes.trim(),
        adjudicationOutcome
      })
      setSuccessMsg(`Alert #${resolvingAlert.id} resolved as ${resolveStatus.replace('_', ' ')} (Adjudication: ${adjudicationOutcome.replace('_', ' ')}).`)
      handleCloseResolve()
      fetchData()
      setTimeout(() => setSuccessMsg(null), 4000)
    } catch (err) {
      setError(err?.message || 'Failed to resolve alert')
    } finally {
      setSubmittingResolution(false)
    }
  }

  return (
    <div className="fade-in" style={{ paddingBottom: '3rem' }}>
      {/* Header */}
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '1.5rem', flexWrap: 'wrap', gap: '1rem' }}>
        <div>
          <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', marginBottom: '0.25rem' }}>
            <ShieldAlert size={24} style={{ color: 'var(--color-primary)' }} />
            <h1 style={{ fontSize: '1.75rem', fontWeight: '700', color: 'var(--color-text-primary)', margin: 0 }}>
              Fraud & Risk Monitoring
            </h1>
          </div>
          <p style={{ color: 'var(--color-text-secondary)', margin: 0, fontSize: '0.9rem' }}>
            Rule-based transaction risk scoring and anomaly surveillance (Monitoring Mode: non-blocking).
          </p>
        </div>
        <button
          onClick={fetchData}
          disabled={loading}
          className="btn btn-secondary"
          style={{ display: 'flex', alignItems: 'center', gap: '0.5rem' }}
        >
          <RefreshCw size={16} className={loading ? 'spin' : ''} />
          Refresh
        </button>
      </div>

      {/* Notifications */}
      {error && (
        <div style={{ padding: '0.75rem 1rem', background: '#fee2e2', color: '#b91c1c', borderRadius: '8px', marginBottom: '1.25rem', fontSize: '0.9rem' }}>
          {error}
        </div>
      )}
      {successMsg && (
        <div style={{ padding: '0.75rem 1rem', background: '#dcfce7', color: '#15803d', borderRadius: '8px', marginBottom: '1.25rem', fontSize: '0.9rem' }}>
          {successMsg}
        </div>
      )}

      {/* Metric Cards */}
      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(200px, 1fr))', gap: '1rem', marginBottom: '1.75rem' }}>
        <div className="card" style={{ padding: '1.25rem' }}>
          <div style={{ color: 'var(--color-text-secondary)', fontSize: '0.85rem', marginBottom: '0.4rem' }}>Total Alerts</div>
          <div style={{ fontSize: '1.75rem', fontWeight: '700', color: 'var(--color-text-primary)' }}>
            {overview?.totalAlerts ?? '—'}
          </div>
        </div>
        <div className="card" style={{ padding: '1.25rem' }}>
          <div style={{ color: '#ea580c', fontSize: '0.85rem', marginBottom: '0.4rem', display: 'flex', alignItems: 'center', gap: '0.3rem' }}>
            <Clock size={15} /> Pending Action
          </div>
          <div style={{ fontSize: '1.75rem', fontWeight: '700', color: '#ea580c' }}>
            {overview?.pendingAlerts ?? '—'}
          </div>
        </div>
        <div className="card" style={{ padding: '1.25rem' }}>
          <div style={{ color: '#dc2626', fontSize: '0.85rem', marginBottom: '0.4rem', display: 'flex', alignItems: 'center', gap: '0.3rem' }}>
            <AlertOctagon size={15} /> Critical Severity
          </div>
          <div style={{ fontSize: '1.75rem', fontWeight: '700', color: '#dc2626' }}>
            {overview?.criticalAlerts ?? '—'}
          </div>
        </div>
        <div className="card" style={{ padding: '1.25rem' }}>
          <div style={{ color: '#15803d', fontSize: '0.85rem', marginBottom: '0.4rem', display: 'flex', alignItems: 'center', gap: '0.3rem' }}>
            <CheckCircle2 size={15} /> Resolved
          </div>
          <div style={{ fontSize: '1.75rem', fontWeight: '700', color: '#15803d' }}>
            {overview?.resolvedAlerts ?? '—'}
          </div>
        </div>
        <div className="card" style={{ padding: '1.25rem' }}>
          <div style={{ color: 'var(--color-text-secondary)', fontSize: '0.85rem', marginBottom: '0.4rem' }}>Platform Avg Risk</div>
          <div style={{ fontSize: '1.75rem', fontWeight: '700', color: 'var(--color-primary)' }}>
            {overview ? `${overview.averageRiskScore} / 100` : '—'}
          </div>
        </div>
      </div>

      {/* Filter Bar */}
      <div className="card" style={{ padding: '1rem', marginBottom: '1.5rem', display: 'flex', gap: '1rem', flexWrap: 'wrap', alignItems: 'center' }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
          <Filter size={16} style={{ color: 'var(--color-text-secondary)' }} />
          <span style={{ fontSize: '0.9rem', fontWeight: '600' }}>Filters:</span>
        </div>
        <select
          value={statusFilter}
          onChange={(e) => { setStatusFilter(e.target.value); setPage(0) }}
          style={{ padding: '0.4rem 0.8rem', borderRadius: '6px', border: '1px solid var(--color-border)', background: 'var(--color-bg-card)', color: 'var(--color-text-primary)' }}
        >
          <option value="">All Statuses</option>
          <option value="OPEN">Open</option>
          <option value="INVESTIGATING">Investigating</option>
          <option value="RESOLVED">Resolved</option>
          <option value="FALSE_POSITIVE">False Positive</option>
        </select>
        <select
          value={severityFilter}
          onChange={(e) => { setSeverityFilter(e.target.value); setPage(0) }}
          style={{ padding: '0.4rem 0.8rem', borderRadius: '6px', border: '1px solid var(--color-border)', background: 'var(--color-bg-card)', color: 'var(--color-text-primary)' }}
        >
          <option value="">All Severities</option>
          <option value="LOW">Low</option>
          <option value="MEDIUM">Medium</option>
          <option value="HIGH">High</option>
          <option value="CRITICAL">Critical</option>
        </select>
        <span style={{ marginLeft: 'auto', fontSize: '0.85rem', color: 'var(--color-text-secondary)' }}>
          Showing {alerts.length} of {totalAlerts} alerts
        </span>
      </div>

      {/* Alerts Table */}
      <div className="card" style={{ overflow: 'hidden' }}>
        <div style={{ overflowX: 'auto' }}>
          <table style={{ width: '100%', borderCollapse: 'collapse', textAlign: 'left', fontSize: '0.9rem' }}>
            <thead>
              <tr style={{ background: 'var(--color-bg-subtle, rgba(0,0,0,0.02))', borderBottom: '1px solid var(--color-border)' }}>
                <th style={{ padding: '0.85rem 1rem' }}>Alert</th>
                <th style={{ padding: '0.85rem 1rem' }}>Severity & Risk</th>
                <th style={{ padding: '0.85rem 1rem' }}>Order / User</th>
                <th style={{ padding: '0.85rem 1rem' }}>Reason & Details</th>
                <th style={{ padding: '0.85rem 1rem' }}>Status</th>
                <th style={{ padding: '0.85rem 1rem' }}>Created</th>
                <th style={{ padding: '0.85rem 1rem', textAlign: 'right' }}>Actions</th>
              </tr>
            </thead>
            <tbody>
              {loading && alerts.length === 0 ? (
                <tr>
                  <td colSpan={7} style={{ textAlign: 'center', padding: '3rem' }}>
                    <Loader2 size={24} className="spin" style={{ margin: '0 auto', color: 'var(--color-primary)' }} />
                    <p style={{ marginTop: '0.5rem', color: 'var(--color-text-secondary)' }}>Loading alerts...</p>
                  </td>
                </tr>
              ) : alerts.length === 0 ? (
                <tr>
                  <td colSpan={7} style={{ textAlign: 'center', padding: '3rem' }}>
                    <ShieldCheck size={36} style={{ margin: '0 auto', color: '#16a34a', display: 'block', marginBottom: '0.5rem' }} />
                    <p style={{ fontWeight: '600', color: 'var(--color-text-primary)' }}>No fraud alerts found</p>
                    <p style={{ color: 'var(--color-text-secondary)', fontSize: '0.85rem' }}>Platform transactions are healthy with no matching risk thresholds.</p>
                  </td>
                </tr>
              ) : (
                alerts.map((alert) => {
                  const sevStyle = SEVERITY_COLORS[alert.severity] || SEVERITY_COLORS.LOW
                  const statBadge = STATUS_BADGES[alert.status] || STATUS_BADGES.OPEN
                  return (
                    <tr key={alert.id} style={{ borderBottom: '1px solid var(--color-border)' }}>
                      <td style={{ padding: '0.85rem 1rem', fontWeight: '600' }}>
                        #{alert.id}
                      </td>
                      <td style={{ padding: '0.85rem 1rem' }}>
                        <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
                          <span style={{
                            padding: '0.2rem 0.5rem',
                            borderRadius: '4px',
                            fontSize: '0.75rem',
                            fontWeight: '700',
                            background: sevStyle.bg,
                            color: sevStyle.text,
                            border: `1px solid ${sevStyle.border}`
                          }}>
                            {alert.severity}
                          </span>
                          <span style={{ fontWeight: '700', color: 'var(--color-text-primary)' }}>
                            {alert.riskScore}/100
                          </span>
                        </div>
                      </td>
                      <td style={{ padding: '0.85rem 1rem' }}>
                        <div style={{ fontWeight: '600', color: 'var(--color-text-primary)' }}>
                          {alert.orderReference || `Order #${alert.orderId}`}
                        </div>
                        <div style={{ fontSize: '0.8rem', color: 'var(--color-text-secondary)' }}>
                          {alert.userEmail || `User #${alert.userId}`}
                        </div>
                      </td>
                      <td style={{ padding: '0.85rem 1rem', maxWidth: '320px' }}>
                        <div style={{ fontWeight: '500', color: 'var(--color-text-primary)', whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>
                          {alert.triggerReason}
                        </div>
                        {alert.metadataSummary && (
                          <div style={{ fontSize: '0.78rem', color: 'var(--color-text-secondary)', whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>
                            {alert.metadataSummary}
                          </div>
                        )}
                      </td>
                      <td style={{ padding: '0.85rem 1rem' }}>
                        <div style={{ display: 'flex', flexDirection: 'column', gap: '0.25rem' }}>
                          <span style={{
                            padding: '0.2rem 0.6rem',
                            borderRadius: '9999px',
                            fontSize: '0.75rem',
                            fontWeight: '600',
                            background: statBadge.bg,
                            color: statBadge.text,
                            width: 'fit-content'
                          }}>
                            {statBadge.label}
                          </span>
                          {alert.adjudicationOutcome && alert.adjudicationOutcome !== 'UNVERIFIED' && (
                            <span style={{
                              fontSize: '0.72rem',
                              fontWeight: '600',
                              color: alert.adjudicationOutcome === 'CONFIRMED_FRAUD' ? '#dc2626' : (alert.adjudicationOutcome === 'LEGITIMATE_TRANSACTION' ? '#15803d' : '#4b5563')
                            }}>
                              ● {alert.adjudicationOutcome.replace(/_/g, ' ')}
                            </span>
                          )}
                        </div>
                      </td>
                      <td style={{ padding: '0.85rem 1rem', fontSize: '0.8rem', color: 'var(--color-text-secondary)' }}>
                        {alert.createdAt ? new Date(alert.createdAt).toLocaleString() : '—'}
                      </td>
                      <td style={{ padding: '0.85rem 1rem', textAlign: 'right' }}>
                        <div style={{ display: 'inline-flex', gap: '0.5rem' }}>
                          <button
                            onClick={() => navigate(`/admin/fraud-investigation?userId=${alert.userId}`)}
                            title="Investigate Customer"
                            className="btn btn-secondary"
                            style={{ padding: '0.35rem 0.6rem', fontSize: '0.8rem', display: 'flex', alignItems: 'center', gap: '0.25rem' }}
                          >
                            <Eye size={13} /> Investigate
                          </button>
                          <button
                            onClick={() => handleOpenResolve(alert)}
                            title="Resolve Alert"
                            className="btn btn-primary"
                            style={{ padding: '0.35rem 0.6rem', fontSize: '0.8rem' }}
                          >
                            Resolve
                          </button>
                        </div>
                      </td>
                    </tr>
                  )
                })
              )}
            </tbody>
          </table>
        </div>

        {/* Pagination */}
        {totalPages > 1 && (
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', padding: '1rem', borderTop: '1px solid var(--color-border)' }}>
            <span style={{ fontSize: '0.85rem', color: 'var(--color-text-secondary)' }}>
              Page {page + 1} of {totalPages}
            </span>
            <div style={{ display: 'flex', gap: '0.5rem' }}>
              <button
                disabled={page === 0}
                onClick={() => setPage(p => Math.max(0, p - 1))}
                className="btn btn-secondary"
                style={{ padding: '0.3rem 0.75rem', fontSize: '0.85rem' }}
              >
                Previous
              </button>
              <button
                disabled={page >= totalPages - 1}
                onClick={() => setPage(p => p + 1)}
                className="btn btn-secondary"
                style={{ padding: '0.3rem 0.75rem', fontSize: '0.85rem' }}
              >
                Next
              </button>
            </div>
          </div>
        )}
      </div>

      {/* Resolve Alert Modal */}
      {resolvingAlert && (
        <div style={{
          position: 'fixed', top: 0, left: 0, right: 0, bottom: 0,
          background: 'rgba(0,0,0,0.5)', zIndex: 1000,
          display: 'flex', alignItems: 'center', justifyContent: 'center', padding: '1rem'
        }}>
          <div className="card" style={{ maxWidth: '500px', width: '100%', padding: '1.5rem', position: 'relative' }}>
            <button
              onClick={handleCloseResolve}
              style={{ position: 'absolute', top: '1rem', right: '1rem', background: 'none', border: 'none', cursor: 'pointer', color: 'var(--color-text-secondary)' }}
            >
              <X size={20} />
            </button>
            <h3 style={{ margin: '0 0 1rem', fontSize: '1.25rem', fontWeight: '700' }}>
              Resolve Alert #{resolvingAlert.id}
            </h3>
            <p style={{ fontSize: '0.85rem', color: 'var(--color-text-secondary)', marginBottom: '1rem' }}>
              <strong>Trigger:</strong> {resolvingAlert.triggerReason}
            </p>
            <form onSubmit={handleSubmitResolve}>
              <div style={{ marginBottom: '1rem' }}>
                <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: '600', marginBottom: '0.3rem' }}>
                  Resolution Status (Workflow)
                </label>
                <select
                  value={resolveStatus}
                  onChange={(e) => setResolveStatus(e.target.value)}
                  style={{ width: '100%', padding: '0.5rem', borderRadius: '6px', border: '1px solid var(--color-border)', background: 'var(--color-bg-card)', color: 'var(--color-text-primary)' }}
                >
                  <option value="RESOLVED">Resolved (Action Taken / Complete)</option>
                  <option value="FALSE_POSITIVE">False Positive (Benign Traffic)</option>
                  <option value="INVESTIGATING">Mark as Under Investigation</option>
                </select>
              </div>
              <div style={{ marginBottom: '1rem' }}>
                <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: '600', marginBottom: '0.3rem' }}>
                  Ground-Truth Fraud Adjudication
                </label>
                <select
                  value={adjudicationOutcome}
                  onChange={(e) => setAdjudicationOutcome(e.target.value)}
                  style={{ width: '100%', padding: '0.5rem', borderRadius: '6px', border: '1px solid var(--color-border)', background: 'var(--color-bg-card)', color: 'var(--color-text-primary)' }}
                >
                  <option value="UNVERIFIED">UNVERIFIED (Pending evidence / no ground truth)</option>
                  <option value="LEGITIMATE_TRANSACTION">LEGITIMATE_TRANSACTION (Verified genuine customer)</option>
                  <option value="CONFIRMED_FRAUD">CONFIRMED_FRAUD (Verified fraudulent order)</option>
                  <option value="FALSE_POSITIVE_ALERT">FALSE_POSITIVE_ALERT (Model / heuristic false alarm)</option>
                  <option value="INSUFFICIENT_EVIDENCE">INSUFFICIENT_EVIDENCE (Inconclusive)</option>
                </select>
              </div>
              <div style={{ marginBottom: '1.5rem' }}>
                <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: '600', marginBottom: '0.3rem' }}>
                  Resolution Notes
                </label>
                <textarea
                  rows={3}
                  value={resolveNotes}
                  onChange={(e) => setResolveNotes(e.target.value)}
                  placeholder="Reasoning, customer contact outcome, or observation notes..."
                  style={{ width: '100%', padding: '0.5rem', borderRadius: '6px', border: '1px solid var(--color-border)', background: 'var(--color-bg-card)', color: 'var(--color-text-primary)', resize: 'vertical' }}
                />
              </div>
              <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.75rem' }}>
                <button
                  type="button"
                  onClick={handleCloseResolve}
                  className="btn btn-secondary"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  disabled={submittingResolution}
                  className="btn btn-primary"
                  style={{ display: 'flex', alignItems: 'center', gap: '0.5rem' }}
                >
                  {submittingResolution && <Loader2 size={16} className="spin" />}
                  Confirm Resolution
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  )
}

export default FraudAlerts
