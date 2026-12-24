/**
 * Orders.jsx — Customer Order History Page (Light Marketplace Style)
 */

import { useState, useEffect } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { Package, ChevronRight, Loader2, AlertCircle, ShoppingBag, Ban, X, CheckCircle2 } from 'lucide-react'
import { getMyOrders, cancelOrder } from '@/services/orderService'
import { ROUTES } from '@/constants/routes'

const CANCELLATION_REASONS = [
  'Ordered by mistake',
  'Found a better price elsewhere',
  'Delivery time is too long',
  'Need to change shipping address',
  'Item is no longer needed',
  'Other reason',
]

const STATUS_BADGE = {
  PENDING:    { label: 'Pending',    color: '#e65100', bg: '#fff3e0', border: '#ffe0b2' },
  CONFIRMED:  { label: 'Confirmed',  color: '#0288d1', bg: '#e1f5fe', border: '#b3e5fc' },
  PROCESSING: { label: 'Processing', color: '#2874f0', bg: '#e8f0fe', border: '#bbdefb' },
  SHIPPED:    { label: 'Shipped',    color: '#0288d1', bg: '#e1f5fe', border: '#b3e5fc' },
  DELIVERED:  { label: 'Delivered',  color: '#388e3c', bg: '#e8f5e9', border: '#c8e6c9' },
  CANCELLED:  { label: 'Cancelled',  color: '#d32f2f', bg: '#ffebee', border: '#ffcdd2' },
  CANCELLATION_REQUESTED: { label: 'Cancellation Requested', color: '#d97706', bg: 'rgba(245, 158, 11, 0.12)', border: 'rgba(245, 158, 11, 0.3)' },
}

const CustomerOrders = () => {
  const navigate = useNavigate()
  const [orders, setOrders] = useState([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)

  // Cancel Modal State
  const [showCancelModal, setShowCancelModal] = useState(false)
  const [selectedOrderToCancel, setSelectedOrderToCancel] = useState(null)
  const [selectedReason, setSelectedReason] = useState(CANCELLATION_REASONS[0])
  const [customReason, setCustomReason] = useState('')
  const [cancelling, setCancelling] = useState(false)
  const [cancelError, setCancelError] = useState(null)
  const [cancelSuccessMsg, setCancelSuccessMsg] = useState(null)

  const handleConfirmCancel = async () => {
    if (!selectedOrderToCancel) return
    const finalReason = selectedReason === 'Other reason' && customReason.trim()
      ? customReason.trim()
      : selectedReason

    setCancelling(true)
    setCancelError(null)
    try {
      const updatedOrder = await cancelOrder(selectedOrderToCancel.id, finalReason)
      setOrders((prev) => prev.map((o) => (o.id === updatedOrder.id ? updatedOrder : o)))
      setShowCancelModal(false)
      if (updatedOrder.status === 'CANCELLATION_REQUESTED') {
        setCancelSuccessMsg(`Cancellation request submitted for Order #${updatedOrder.id}. The seller has been notified to review and approve the refund.`)
      } else {
        setCancelSuccessMsg(`Order #${updatedOrder.id} has been cancelled successfully. Reserved items have been restored to inventory.`)
      }
    } catch (err) {
      setCancelError(err.response?.data?.message || err.message || 'Failed to cancel order.')
    } finally {
      setCancelling(false)
    }
  }

  useEffect(() => {
    getMyOrders()
      .then(setOrders)
      .catch((err) => setError(err.response?.data?.message || err.message || 'Failed to load your orders'))
      .finally(() => setLoading(false))
  }, [])

  const formatPrice = (price) =>
    new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', maximumFractionDigits: 0 }).format(price)

  const formatDate = (dateStr) => {
    if (!dateStr) return ''
    return new Date(dateStr).toLocaleDateString('en-IN', {
      year: 'numeric', month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit',
    })
  }

  if (loading) {
    return (
      <div className="fade-in" style={{ display: 'flex', justifyContent: 'center', alignItems: 'center', minHeight: '40vh', flexDirection: 'column', gap: '0.75rem', color: 'var(--color-text-secondary)' }}>
        <Loader2 size={32} style={{ animation: 'spin 0.8s linear infinite', color: 'var(--color-primary)' }} />
        <span>Loading orders...</span>
      </div>
    )
  }

  if (error) {
    return (
      <div className="card fade-in" style={{ color: 'var(--color-danger)', backgroundColor: 'var(--color-danger-subtle)', display: 'flex', alignItems: 'center', gap: '0.75rem', padding: '1rem', borderRadius: 'var(--radius-xs)' }}>
        <AlertCircle size={20} />
        <span>{error}</span>
      </div>
    )
  }

  const isEmpty = orders.length === 0

  return (
    <div className="fade-in">
      {/* Header */}
      <div
        className="card"
        style={{
          padding: '1.25rem 1.5rem',
          marginBottom: '1.25rem',
          display: 'flex',
          justifyContent: 'space-between',
          alignItems: 'center',
        }}
      >
        <h1 style={{ fontSize: '1.25rem', fontWeight: '800', color: 'var(--color-text-primary)', margin: 0 }}>
          My Orders ({isEmpty ? 0 : orders.length})
        </h1>
      </div>

      {/* Cancellation Success Toast */}
      {cancelSuccessMsg && (
        <div
          className="fade-in"
          style={{
            backgroundColor: 'var(--color-discount-subtle)',
            border: '1px solid rgba(56, 142, 60, 0.3)',
            color: 'var(--color-discount)',
            padding: '0.85rem 1.25rem',
            borderRadius: 'var(--radius-xs)',
            marginBottom: '1.25rem',
            display: 'flex',
            alignItems: 'center',
            gap: '0.65rem',
            fontSize: '0.875rem',
            fontWeight: '600',
          }}
        >
          <CheckCircle2 size={20} />
          <div>{cancelSuccessMsg}</div>
        </div>
      )}

      {isEmpty ? (
        <div
          className="card"
          style={{
            textAlign: 'center',
            padding: '4rem 1.5rem',
          }}
        >
          <div style={{ width: '56px', height: '56px', borderRadius: '50%', backgroundColor: 'var(--color-bg)', display: 'flex', alignItems: 'center', justifyContent: 'center', margin: '0 auto 1rem', color: 'var(--color-text-muted)' }}>
            <ShoppingBag size={28} />
          </div>
          <h2 style={{ fontSize: '1.25rem', fontWeight: '700', marginBottom: '0.35rem', color: 'var(--color-text-primary)' }}>No orders placed yet</h2>
          <p style={{ color: 'var(--color-text-secondary)', marginBottom: '1.5rem', fontSize: '0.875rem' }}>
            Check out our catalog to place your first order.
          </p>
          <Link to={ROUTES.CUSTOMER_PRODUCTS} className="btn btn-primary" style={{ padding: '0.6rem 1.5rem' }}>
            Start Shopping
          </Link>
        </div>
      ) : (
        <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
          {orders.map((order) => {
            const badge = STATUS_BADGE[order.status] || STATUS_BADGE.PENDING
            return (
              <div
                key={order.id}
                onClick={() => navigate(`/customer/orders/${order.id}`)}
                className="card card-interactive"
                style={{
                  padding: '1.25rem 1.5rem',
                }}
              >
                {/* Top Info */}
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: '0.5rem', paddingBottom: '0.85rem', borderBottom: '1px solid var(--color-border-subtle)', marginBottom: '0.85rem' }}>
                  <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem', flexWrap: 'wrap' }}>
                    <div style={{ display: 'flex', alignItems: 'center', gap: '0.4rem' }}>
                      <Package size={17} color="var(--color-primary)" />
                      <span style={{ fontWeight: '800', fontSize: '0.9375rem', color: 'var(--color-text-primary)' }}>Order #{order.id}</span>
                    </div>
                    <span style={{ fontSize: '0.75rem', color: 'var(--color-text-secondary)' }}>
                      Placed on {formatDate(order.createdAt)}
                    </span>
                  </div>

                  <div style={{ display: 'flex', alignItems: 'center', gap: '0.85rem' }}>
                    <span
                      style={{
                        color: badge.color,
                        backgroundColor: badge.bg,
                        border: `1px solid ${badge.border}`,
                        padding: '0.2rem 0.6rem',
                        borderRadius: 'var(--radius-xs)',
                        fontSize: '0.7rem',
                        fontWeight: '800',
                        textTransform: 'uppercase',
                        letterSpacing: '0.04em',
                      }}
                    >
                      {badge.label}
                    </span>
                    <span style={{ fontSize: '1.1rem', fontWeight: '800', color: 'var(--color-text-primary)' }}>
                      {formatPrice(order.totalAmount)}
                    </span>
                  </div>
                </div>

                {/* Items Preview */}
                <div style={{ display: 'grid', gridTemplateColumns: 'minmax(0, 1fr) auto', gap: '1rem', alignItems: 'center' }}>
                  <div style={{ display: 'flex', gap: '0.75rem', overflowX: 'auto', paddingBottom: '0.35rem' }}>
                    {order.items.map((item, idx) => (
                      <div
                        key={idx}
                        style={{
                          display: 'flex',
                          alignItems: 'center',
                          gap: '0.65rem',
                          backgroundColor: 'var(--color-bg)',
                          padding: '0.45rem 0.75rem',
                          borderRadius: 'var(--radius-sm)',
                          border: '1px solid var(--color-border-subtle)',
                          flexShrink: 0,
                        }}
                      >
                        <img
                          src={item.imageUrl || `https://placehold.co/40x40/ffffff/2874f0?text=P`}
                          alt={item.productName}
                          style={{ width: '40px', height: '40px', objectFit: 'contain', backgroundColor: 'var(--color-surface)', borderRadius: 'var(--radius-xs)', padding: '0.1rem', border: '1px solid var(--color-border-subtle)' }}
                          onError={(e) => { e.target.src = `https://placehold.co/40x40/ffffff/2874f0?text=P` }}
                        />
                        <div>
                          <p style={{ fontSize: '0.8125rem', fontWeight: '600', maxWidth: '200px', whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis', color: 'var(--color-text-primary)', margin: 0 }}>
                            {item.productName}
                          </p>
                          <p style={{ fontSize: '0.725rem', color: 'var(--color-text-secondary)', margin: '0.1rem 0 0' }}>
                            Qty: {item.quantity} × {formatPrice(item.unitPrice)}
                          </p>
                        </div>
                      </div>
                    ))}
                  </div>

                  <div style={{ display: 'flex', gap: '0.5rem', flexWrap: 'wrap', alignItems: 'center' }}>
                    {(order.status === 'PENDING' || order.status === 'CONFIRMED') && (
                      <button
                        className="btn btn-danger-outline"
                        style={{ fontSize: '0.8125rem', display: 'flex', alignItems: 'center', gap: '0.3rem', padding: '0.45rem 0.85rem' }}
                        onClick={(e) => {
                          e.stopPropagation()
                          setSelectedOrderToCancel(order)
                          setSelectedReason(CANCELLATION_REASONS[0])
                          setCustomReason('')
                          setCancelError(null)
                          setShowCancelModal(true)
                        }}
                      >
                        <Ban size={13} /> Cancel Order
                      </button>
                    )}
                    <button
                      className="btn btn-secondary"
                      style={{ fontSize: '0.8125rem', display: 'flex', alignItems: 'center', gap: '0.3rem', padding: '0.45rem 0.85rem' }}
                      onClick={(e) => { e.stopPropagation(); navigate(`/customer/orders/${order.id}`) }}
                    >
                      Details <ChevronRight size={14} />
                    </button>
                  </div>
                </div>
              </div>
            )
          })}
        </div>
      )}

      {/* ── Cancel Order Confirmation Modal ── */}
      {showCancelModal && selectedOrderToCancel && (
        <div
          style={{
            position: 'fixed',
            inset: 0,
            backgroundColor: 'rgba(15, 23, 42, 0.6)',
            backdropFilter: 'blur(4px)',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            zIndex: 1000,
            padding: '1rem',
            overflowY: 'auto',
          }}
          onClick={() => !cancelling && setShowCancelModal(false)}
        >
          <div
            className="fade-in card"
            style={{
              maxWidth: '480px',
              width: '100%',
              maxHeight: 'min(90vh, 90dvh)',
              overflowY: 'auto',
              margin: 'auto',
              padding: 0,
            }}
            onClick={(e) => e.stopPropagation()}
          >
            {/* Modal Header */}
            <div
              style={{
                padding: '1.25rem 1.5rem',
                borderBottom: '1px solid var(--color-border-subtle)',
                display: 'flex',
                justifyContent: 'space-between',
                alignItems: 'center',
              }}
            >
              <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', color: 'var(--color-danger)' }}>
                <Ban size={20} />
                <h3 style={{ fontSize: '1.1rem', fontWeight: '700', margin: 0, color: 'var(--color-text-primary)' }}>
                  Cancel Order #{selectedOrderToCancel.id}
                </h3>
              </div>
              <button
                disabled={cancelling}
                onClick={() => setShowCancelModal(false)}
                style={{ background: 'none', border: 'none', cursor: 'pointer', color: 'var(--color-text-muted)', padding: '0.25rem' }}
              >
                <X size={20} />
              </button>
            </div>

            {/* Modal Body */}
            <div style={{ padding: '1.5rem', display: 'flex', flexDirection: 'column', gap: '1rem' }}>
              {cancelError && (
                <div
                  style={{
                    backgroundColor: 'var(--color-danger-subtle)',
                    color: 'var(--color-danger)',
                    padding: '0.75rem',
                    borderRadius: 'var(--radius-sm)',
                    fontSize: '0.8125rem',
                    display: 'flex',
                    alignItems: 'center',
                    gap: '0.5rem',
                  }}
                >
                  <AlertCircle size={16} />
                  <span>{cancelError}</span>
                </div>
              )}

              <p style={{ fontSize: '0.875rem', color: 'var(--color-text-secondary)', margin: 0, lineHeight: 1.5 }}>
                Are you sure you want to cancel this order? Your cancellation will be processed according to the order's fulfillment and refund policy.
              </p>

              {/* Order & Items Summary in Modal */}
              <div
                style={{
                  backgroundColor: 'var(--color-bg)',
                  padding: '0.85rem 1rem',
                  borderRadius: 'var(--radius-sm)',
                  border: '1px solid var(--color-border-subtle)',
                  fontSize: '0.8125rem',
                }}
              >
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '0.5rem', borderBottom: '1px solid var(--color-border-subtle)', paddingBottom: '0.4rem' }}>
                  <span style={{ fontWeight: '700', color: 'var(--color-text-primary)' }}>
                    Order #{selectedOrderToCancel.id} ({selectedOrderToCancel.orderReference || `SHV-${selectedOrderToCancel.id}`})
                  </span>
                  <span style={{ fontWeight: '800', color: 'var(--color-primary)', fontSize: '0.9375rem' }}>
                    {formatPrice(selectedOrderToCancel.totalAmount)}
                  </span>
                </div>
                <div style={{ display: 'flex', flexDirection: 'column', gap: '0.35rem' }}>
                  {selectedOrderToCancel.items.map((item, idx) => (
                    <div key={idx} style={{ display: 'flex', justifyContent: 'space-between', color: 'var(--color-text-primary)' }}>
                      <span style={{ fontWeight: '500', maxWidth: '260px', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                        • {item.productName}
                      </span>
                      <span style={{ color: 'var(--color-text-secondary)', flexShrink: 0 }}>
                        Qty: {item.quantity} ({formatPrice(item.lineTotal || item.unitPrice * item.quantity)})
                      </span>
                    </div>
                  ))}
                </div>
              </div>

              {/* Reason Selector */}
              <div>
                <label style={{ display: 'block', fontSize: '0.8125rem', fontWeight: '700', color: 'var(--color-text-primary)', marginBottom: '0.45rem' }}>
                  Reason for Cancellation *
                </label>
                <div style={{ display: 'flex', flexDirection: 'column', gap: '0.4rem' }}>
                  {CANCELLATION_REASONS.map((reason) => (
                    <label
                      key={reason}
                      style={{
                        display: 'flex',
                        alignItems: 'center',
                        gap: '0.6rem',
                        fontSize: '0.8125rem',
                        color: 'var(--color-text-primary)',
                        cursor: 'pointer',
                        padding: '0.45rem 0.65rem',
                        borderRadius: 'var(--radius-sm)',
                        backgroundColor: selectedReason === reason ? 'var(--color-primary-subtle)' : 'transparent',
                        transition: 'background-color var(--transition-fast)',
                      }}
                    >
                      <input
                        type="radio"
                        name="orderCancellationReason"
                        value={reason}
                        checked={selectedReason === reason}
                        onChange={(e) => setSelectedReason(e.target.value)}
                        disabled={cancelling}
                        style={{ accentColor: 'var(--color-primary)' }}
                      />
                      <span>{reason}</span>
                    </label>
                  ))}
                </div>

                {selectedReason === 'Other reason' && (
                  <div style={{ marginTop: '0.65rem' }}>
                    <textarea
                      value={customReason}
                      onChange={(e) => setCustomReason(e.target.value)}
                      placeholder="Please specify your reason for cancelling..."
                      disabled={cancelling}
                      rows={3}
                      style={{
                        width: '100%',
                        padding: '0.6rem 0.75rem',
                        fontSize: '0.8125rem',
                        borderRadius: 'var(--radius-sm)',
                        border: '1px solid var(--color-border)',
                        backgroundColor: 'var(--color-surface)',
                        color: 'var(--color-text-primary)',
                        resize: 'vertical',
                      }}
                    />
                  </div>
                )}
              </div>
            </div>

            {/* Modal Actions */}
            <div
              style={{
                padding: '1rem 1.5rem',
                borderTop: '1px solid var(--color-border-subtle)',
                display: 'flex',
                justifyContent: 'flex-end',
                gap: '0.65rem',
                backgroundColor: 'var(--color-bg)',
              }}
            >
              <button
                type="button"
                className="btn btn-secondary"
                onClick={() => setShowCancelModal(false)}
                disabled={cancelling}
                style={{ fontSize: '0.8125rem' }}
              >
                Keep Order
              </button>
              <button
                type="button"
                className="btn btn-danger"
                onClick={handleConfirmCancel}
                disabled={cancelling}
                style={{ fontSize: '0.8125rem', display: 'inline-flex', alignItems: 'center', gap: '0.35rem' }}
              >
                {cancelling ? (
                  <>
                    <Loader2 size={14} style={{ animation: 'spin 0.8s linear infinite' }} /> Cancelling...
                  </>
                ) : (
                  <>
                    <Ban size={14} /> Confirm Cancellation
                  </>
                )}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  )
}

export default CustomerOrders
