/**
 * Reviews.jsx — Customer Product Reviews & Ratings History
 * Fetches and displays all verified product reviews submitted by the current customer,
 * with options to view products, edit reviews, and delete reviews.
 */

import { useState, useEffect } from 'react'
import { Link } from 'react-router-dom'
import {
  Star,
  CheckCircle2,
  AlertCircle,
  Loader2,
  Package,
  ExternalLink,
  Edit3,
  Trash2,
  RefreshCw,
  ShoppingBag,
  X
} from 'lucide-react'
import { getMyReviews, updateReview, deleteReview } from '@/services/reviewService'
import { resolveImageUrl } from '@/utils/imageUtils'

const CustomerReviews = () => {
  const [reviews, setReviews] = useState([])
  const [loading, setLoading] = useState(true)
  const [refreshing, setRefreshing] = useState(false)
  const [error, setError] = useState(null)
  const [successMsg, setSuccessMsg] = useState(null)

  // Edit review state
  const [editingReview, setEditingReview] = useState(null)
  const [editRating, setEditRating] = useState(5)
  const [editHoverRating, setEditHoverRating] = useState(0)
  const [editText, setEditText] = useState('')
  const [editSubmitting, setEditSubmitting] = useState(false)
  const [editError, setEditError] = useState(null)

  // Delete review state
  const [deletingReview, setDeletingReview] = useState(null)
  const [deleteSubmitting, setDeleteSubmitting] = useState(false)

  const loadReviews = async (isManualRefresh = false) => {
    if (isManualRefresh) setRefreshing(true)
    else setLoading(true)
    setError(null)

    try {
      const data = await getMyReviews()
      setReviews(Array.isArray(data) ? data : [])
    } catch (err) {
      console.error('Failed to load customer reviews:', err)
      setError(err.response?.data?.message || err.message || 'Failed to load your reviews')
    } finally {
      setLoading(false)
      setRefreshing(false)
    }
  }

  useEffect(() => {
    loadReviews()
  }, [])

  const formatDate = (dateStr) => {
    if (!dateStr) return ''
    return new Date(dateStr).toLocaleDateString('en-IN', {
      year: 'numeric',
      month: 'short',
      day: 'numeric',
      hour: '2-digit',
      minute: '2-digit',
    })
  }

  const handleStartEdit = (review) => {
    setEditingReview(review)
    setEditRating(review.rating)
    setEditHoverRating(0)
    setEditText(review.reviewText)
    setEditError(null)
  }

  const handleSaveEdit = async (e) => {
    e.preventDefault()
    if (!editText.trim()) {
      setEditError('Review feedback cannot be blank.')
      return
    }
    if (editRating < 1 || editRating > 5) {
      setEditError('Please select a star rating between 1 and 5.')
      return
    }

    setEditSubmitting(true)
    setEditError(null)

    try {
      const updated = await updateReview(editingReview.id, {
        rating: editRating,
        reviewText: editText.trim(),
      })

      setReviews((prev) =>
        prev.map((r) => (r.id === editingReview.id ? { ...r, ...updated } : r))
      )
      setEditingReview(null)
      setSuccessMsg('Your review has been successfully updated!')
      setTimeout(() => setSuccessMsg(null), 4000)
    } catch (err) {
      setEditError(err.response?.data?.message || err.message || 'Failed to update review.')
    } finally {
      setEditSubmitting(false)
    }
  }

  const handleConfirmDelete = async () => {
    if (!deletingReview) return
    setDeleteSubmitting(true)

    try {
      await deleteReview(deletingReview.id)
      setReviews((prev) => prev.filter((r) => r.id !== deletingReview.id))
      setDeletingReview(null)
      setSuccessMsg('Your review has been deleted.')
      setTimeout(() => setSuccessMsg(null), 4000)
    } catch (err) {
      alert(err.response?.data?.message || err.message || 'Failed to delete review.')
    } finally {
      setDeleteSubmitting(false)
    }
  }

  return (
    <div className="fade-in" style={{ maxWidth: '960px', margin: '0 auto', paddingBottom: '3rem' }}>
      {/* ── Top Header Bar ── */}
      <div
        style={{
          backgroundColor: 'var(--color-surface)',
          border: '1px solid var(--color-border)',
          borderRadius: 'var(--radius-md)',
          padding: '1.25rem 1.5rem',
          marginBottom: '1.5rem',
          boxShadow: 'var(--shadow-sm)',
          display: 'flex',
          justifyContent: 'space-between',
          alignItems: 'center',
          flexWrap: 'wrap',
          gap: '1rem',
        }}
      >
        <div>
          <h1 style={{ fontSize: '1.35rem', fontWeight: '700', color: 'var(--color-text-primary)', margin: 0 }}>
            My Reviews &amp; Ratings
          </h1>
          <p style={{ fontSize: '0.8125rem', color: 'var(--color-text-secondary)', margin: '0.25rem 0 0' }}>
            Authoritative history of your verified ratings and product feedback
          </p>
        </div>

        <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem' }}>
          <span
            style={{
              fontSize: '0.8125rem',
              fontWeight: '600',
              padding: '0.35rem 0.75rem',
              borderRadius: '9999px',
              backgroundColor: 'var(--color-surface-hover, rgba(255, 255, 255, 0.05))',
              border: '1px solid var(--color-border)',
              color: 'var(--color-text-secondary)',
            }}
          >
            Total: {reviews.length}
          </span>
          <button
            onClick={() => loadReviews(true)}
            disabled={loading || refreshing}
            title="Refresh reviews"
            style={{
              display: 'inline-flex',
              alignItems: 'center',
              gap: '0.4rem',
              padding: '0.45rem 0.85rem',
              fontSize: '0.8125rem',
              fontWeight: '600',
              borderRadius: 'var(--radius-md)',
              border: '1px solid var(--color-border)',
              backgroundColor: 'var(--color-surface)',
              color: 'var(--color-text-primary)',
              cursor: (loading || refreshing) ? 'not-allowed' : 'pointer',
              transition: 'background-color var(--transition-fast)',
            }}
          >
            <RefreshCw size={14} className={refreshing ? 'spin' : ''} />
            Refresh
          </button>
        </div>
      </div>

      {/* ── Alerts ── */}
      {successMsg && (
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            gap: '0.6rem',
            padding: '0.85rem 1.25rem',
            borderRadius: 'var(--radius-md)',
            backgroundColor: 'rgba(16, 185, 129, 0.1)',
            border: '1px solid rgba(16, 185, 129, 0.3)',
            color: '#10b981',
            fontSize: '0.875rem',
            marginBottom: '1.25rem',
          }}
        >
          <CheckCircle2 size={18} />
          <span>{successMsg}</span>
        </div>
      )}

      {error && (
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            gap: '0.6rem',
            padding: '0.85rem 1.25rem',
            borderRadius: 'var(--radius-md)',
            backgroundColor: 'rgba(239, 68, 68, 0.1)',
            border: '1px solid rgba(239, 68, 68, 0.3)',
            color: '#ef4444',
            fontSize: '0.875rem',
            marginBottom: '1.25rem',
          }}
        >
          <AlertCircle size={18} />
          <span style={{ flex: 1 }}>{error}</span>
          <button
            onClick={() => loadReviews()}
            style={{
              padding: '0.25rem 0.65rem',
              borderRadius: 'var(--radius-sm)',
              border: '1px solid rgba(239, 68, 68, 0.4)',
              background: 'transparent',
              color: '#ef4444',
              cursor: 'pointer',
              fontSize: '0.75rem',
              fontWeight: '600',
            }}
          >
            Retry
          </button>
        </div>
      )}

      {/* ── Content Area ── */}
      {loading ? (
        <div
          style={{
            backgroundColor: 'var(--color-surface)',
            border: '1px solid var(--color-border)',
            borderRadius: 'var(--radius-md)',
            padding: '4rem 1.5rem',
            textAlign: 'center',
            color: 'var(--color-text-secondary)',
          }}
        >
          <Loader2 size={32} className="spin" style={{ margin: '0 auto 1rem', color: 'var(--color-primary)' }} />
          <p style={{ margin: 0, fontSize: '0.9rem' }}>Loading your product reviews...</p>
        </div>
      ) : reviews.length === 0 ? (
        <div
          style={{
            backgroundColor: 'var(--color-surface)',
            border: '1px solid var(--color-border)',
            borderRadius: 'var(--radius-md)',
            boxShadow: 'var(--shadow-sm)',
            padding: '4rem 1.5rem',
            textAlign: 'center',
          }}
        >
          <div
            style={{
              width: '56px',
              height: '56px',
              borderRadius: '50%',
              backgroundColor: 'rgba(245, 158, 11, 0.12)',
              color: '#f59e0b',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
              margin: '0 auto 1.25rem',
            }}
          >
            <Star size={28} />
          </div>
          <h3 style={{ fontSize: '1.15rem', fontWeight: '700', marginBottom: '0.35rem', color: 'var(--color-text-primary)' }}>
            No Reviews Submitted Yet
          </h3>
          <p style={{ color: 'var(--color-text-secondary)', fontSize: '0.875rem', maxWidth: '460px', margin: '0 auto 1.5rem', lineHeight: 1.5 }}>
            Once your orders are delivered, you can rate items, write reviews, and share your product experience with the marketplace community.
          </p>
          <Link
            to="/customer/orders"
            style={{
              display: 'inline-flex',
              alignItems: 'center',
              gap: '0.5rem',
              padding: '0.65rem 1.25rem',
              backgroundColor: 'var(--color-primary)',
              color: '#ffffff',
              borderRadius: 'var(--radius-md)',
              fontWeight: '600',
              fontSize: '0.875rem',
              textDecoration: 'none',
              boxShadow: '0 2px 4px rgba(0,0,0,0.1)',
            }}
          >
            <ShoppingBag size={16} />
            View My Orders
          </Link>
        </div>
      ) : (
        <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
          {reviews.map((rev) => {
            const hasUpdated = rev.updatedAt && rev.createdAt && new Date(rev.updatedAt).getTime() > new Date(rev.createdAt).getTime() + 1000

            return (
              <div
                key={rev.id}
                style={{
                  backgroundColor: 'var(--color-surface)',
                  border: '1px solid var(--color-border)',
                  borderRadius: 'var(--radius-md)',
                  padding: '1.25rem 1.5rem',
                  boxShadow: 'var(--shadow-sm)',
                  transition: 'border-color var(--transition-fast)',
                }}
              >
                {/* ── Card Header: Product Info & Actions ── */}
                <div
                  style={{
                    display: 'flex',
                    justifyContent: 'space-between',
                    alignItems: 'flex-start',
                    gap: '1rem',
                    flexWrap: 'wrap',
                    paddingBottom: '1rem',
                    borderBottom: '1px solid var(--color-border)',
                    marginBottom: '1rem',
                  }}
                >
                  <div style={{ display: 'flex', alignItems: 'center', gap: '0.85rem', flex: 1, minWidth: '240px' }}>
                    {/* Thumbnail */}
                    <div
                      style={{
                        width: '52px',
                        height: '52px',
                        borderRadius: 'var(--radius-sm)',
                        backgroundColor: 'rgba(255, 255, 255, 0.03)',
                        border: '1px solid var(--color-border)',
                        overflow: 'hidden',
                        display: 'flex',
                        alignItems: 'center',
                        justifyContent: 'center',
                        flexShrink: 0,
                      }}
                    >
                      {rev.productImageUrl ? (
                        <img
                          src={resolveImageUrl(rev.productImageUrl)}
                          alt={rev.productName || 'Product'}
                          style={{ width: '100%', height: '100%', objectFit: 'contain' }}
                          onError={(e) => {
                            e.target.style.display = 'none'
                          }}
                        />
                      ) : (
                        <Package size={22} color="var(--color-text-secondary)" />
                      )}
                    </div>

                    {/* Product Name & Date */}
                    <div>
                      <Link
                        to={`/product/${rev.productId}`}
                        style={{
                          fontSize: '1rem',
                          fontWeight: '700',
                          color: 'var(--color-text-primary)',
                          textDecoration: 'none',
                          lineHeight: 1.3,
                          display: 'inline-block',
                        }}
                      >
                        {rev.productName || `Product #${rev.productId}`}
                      </Link>
                      <div
                        style={{
                          fontSize: '0.75rem',
                          color: 'var(--color-text-secondary)',
                          marginTop: '0.2rem',
                          display: 'flex',
                          alignItems: 'center',
                          gap: '0.5rem',
                          flexWrap: 'wrap',
                        }}
                      >
                        <span>Reviewed on {formatDate(rev.createdAt)}</span>
                        {hasUpdated && (
                          <span style={{ fontStyle: 'italic', opacity: 0.8 }}>
                            (Updated {formatDate(rev.updatedAt)})
                          </span>
                        )}
                      </div>
                    </div>
                  </div>

                  {/* Top Right Action Buttons */}
                  <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
                    <Link
                      to={`/product/${rev.productId}`}
                      title="View product page"
                      style={{
                        display: 'inline-flex',
                        alignItems: 'center',
                        gap: '0.3rem',
                        fontSize: '0.75rem',
                        fontWeight: '600',
                        padding: '0.35rem 0.65rem',
                        borderRadius: 'var(--radius-sm)',
                        border: '1px solid var(--color-border)',
                        backgroundColor: 'transparent',
                        color: 'var(--color-text-secondary)',
                        textDecoration: 'none',
                      }}
                    >
                      <ExternalLink size={13} />
                      View Product
                    </Link>
                    <button
                      onClick={() => handleStartEdit(rev)}
                      title="Edit this review"
                      style={{
                        display: 'inline-flex',
                        alignItems: 'center',
                        gap: '0.3rem',
                        fontSize: '0.75rem',
                        fontWeight: '600',
                        padding: '0.35rem 0.65rem',
                        borderRadius: 'var(--radius-sm)',
                        border: '1px solid var(--color-border)',
                        backgroundColor: 'transparent',
                        color: 'var(--color-text-primary)',
                        cursor: 'pointer',
                      }}
                    >
                      <Edit3 size={13} />
                      Edit
                    </button>
                    <button
                      onClick={() => setDeletingReview(rev)}
                      title="Delete this review"
                      style={{
                        display: 'inline-flex',
                        alignItems: 'center',
                        gap: '0.3rem',
                        fontSize: '0.75rem',
                        fontWeight: '600',
                        padding: '0.35rem 0.65rem',
                        borderRadius: 'var(--radius-sm)',
                        border: '1px solid rgba(239, 68, 68, 0.3)',
                        backgroundColor: 'rgba(239, 68, 68, 0.08)',
                        color: '#ef4444',
                        cursor: 'pointer',
                      }}
                    >
                      <Trash2 size={13} />
                      Delete
                    </button>
                  </div>
                </div>

                {/* ── Star Rating & Verified Badge ── */}
                <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem', marginBottom: '0.65rem', flexWrap: 'wrap' }}>
                  <div style={{ display: 'flex', alignItems: 'center', gap: '2px' }}>
                    {[1, 2, 3, 4, 5].map((star) => (
                      <Star
                        key={star}
                        size={16}
                        fill={star <= rev.rating ? '#f59e0b' : 'none'}
                        color={star <= rev.rating ? '#f59e0b' : 'var(--color-border)'}
                      />
                    ))}
                  </div>
                  <span style={{ fontSize: '0.875rem', fontWeight: '700', color: 'var(--color-text-primary)' }}>
                    {rev.rating}.0 / 5
                  </span>
                  {rev.verifiedPurchase && (
                    <span
                      style={{
                        display: 'inline-flex',
                        alignItems: 'center',
                        gap: '0.3rem',
                        fontSize: '0.75rem',
                        fontWeight: '600',
                        padding: '0.2rem 0.55rem',
                        borderRadius: '9999px',
                        backgroundColor: 'rgba(16, 185, 129, 0.12)',
                        color: '#10b981',
                        border: '1px solid rgba(16, 185, 129, 0.25)',
                      }}
                    >
                      <CheckCircle2 size={12} />
                      Verified Purchase
                    </span>
                  )}
                </div>

                {/* ── Review Body Text ── */}
                <p
                  style={{
                    fontSize: '0.9rem',
                    color: 'var(--color-text-primary)',
                    lineHeight: 1.55,
                    margin: 0,
                    whiteSpace: 'pre-line',
                  }}
                >
                  {rev.reviewText}
                </p>
              </div>
            )
          })}
        </div>
      )}

      {/* ── Edit Review Modal ── */}
      {editingReview && (
        <div
          style={{
            position: 'fixed',
            inset: 0,
            backgroundColor: 'rgba(0, 0, 0, 0.7)',
            backdropFilter: 'blur(3px)',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            zIndex: 1000,
            padding: '1rem',
          }}
          onClick={() => !editSubmitting && setEditingReview(null)}
        >
          <div
            style={{
              backgroundColor: 'var(--color-surface)',
              border: '1px solid var(--color-border)',
              borderRadius: 'var(--radius-lg, 12px)',
              padding: '1.75rem',
              width: '100%',
              maxWidth: '520px',
              boxShadow: 'var(--shadow-xl, 0 20px 25px -5px rgba(0,0,0,0.4))',
            }}
            onClick={(e) => e.stopPropagation()}
          >
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '1.25rem' }}>
              <h2 style={{ fontSize: '1.15rem', fontWeight: '700', color: 'var(--color-text-primary)', margin: 0 }}>
                Edit Your Review
              </h2>
              <button
                onClick={() => setEditingReview(null)}
                disabled={editSubmitting}
                style={{
                  background: 'none',
                  border: 'none',
                  color: 'var(--color-text-secondary)',
                  cursor: 'pointer',
                  padding: '4px',
                }}
              >
                <X size={20} />
              </button>
            </div>

            <p style={{ fontSize: '0.85rem', color: 'var(--color-text-secondary)', marginTop: 0, marginBottom: '1.25rem' }}>
              Updating review for: <strong style={{ color: 'var(--color-text-primary)' }}>{editingReview.productName}</strong>
            </p>

            {editError && (
              <div
                style={{
                  padding: '0.65rem 0.85rem',
                  borderRadius: 'var(--radius-sm)',
                  backgroundColor: 'rgba(239, 68, 68, 0.1)',
                  border: '1px solid rgba(239, 68, 68, 0.3)',
                  color: '#ef4444',
                  fontSize: '0.8125rem',
                  marginBottom: '1rem',
                }}
              >
                {editError}
              </div>
            )}

            <form onSubmit={handleSaveEdit}>
              {/* Star Rating Selector */}
              <div style={{ marginBottom: '1.25rem' }}>
                <label style={{ display: 'block', fontSize: '0.8125rem', fontWeight: '600', color: 'var(--color-text-secondary)', marginBottom: '0.4rem' }}>
                  Rating Score:
                </label>
                <div style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
                  {[1, 2, 3, 4, 5].map((star) => (
                    <button
                      type="button"
                      key={star}
                      onClick={() => setEditRating(star)}
                      onMouseEnter={() => setEditHoverRating(star)}
                      onMouseLeave={() => setEditHoverRating(0)}
                      style={{
                        background: 'none',
                        border: 'none',
                        cursor: 'pointer',
                        padding: '2px',
                        display: 'flex',
                        alignItems: 'center',
                      }}
                    >
                      <Star
                        size={24}
                        fill={(editHoverRating || editRating) >= star ? '#f59e0b' : 'none'}
                        color={(editHoverRating || editRating) >= star ? '#f59e0b' : 'var(--color-border)'}
                      />
                    </button>
                  ))}
                  <span style={{ fontSize: '0.875rem', fontWeight: '700', marginLeft: '0.5rem', color: 'var(--color-text-primary)' }}>
                    {editHoverRating || editRating} Star{(editHoverRating || editRating) > 1 ? 's' : ''}
                  </span>
                </div>
              </div>

              {/* Review Textarea */}
              <div style={{ marginBottom: '1.5rem' }}>
                <label style={{ display: 'block', fontSize: '0.8125rem', fontWeight: '600', color: 'var(--color-text-secondary)', marginBottom: '0.4rem' }}>
                  Your Feedback:
                </label>
                <textarea
                  rows={4}
                  value={editText}
                  onChange={(e) => setEditText(e.target.value)}
                  placeholder="Share details about the product quality, shipping, or overall experience..."
                  required
                  style={{
                    width: '100%',
                    padding: '0.75rem',
                    borderRadius: 'var(--radius-sm)',
                    border: '1px solid var(--color-border)',
                    backgroundColor: 'var(--color-background, rgba(0, 0, 0, 0.2))',
                    color: 'var(--color-text-primary)',
                    fontSize: '0.875rem',
                    fontFamily: 'inherit',
                    resize: 'vertical',
                    boxSizing: 'border-box',
                  }}
                />
              </div>

              {/* Action Buttons */}
              <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.75rem' }}>
                <button
                  type="button"
                  onClick={() => setEditingReview(null)}
                  disabled={editSubmitting}
                  style={{
                    padding: '0.55rem 1rem',
                    fontSize: '0.875rem',
                    fontWeight: '600',
                    borderRadius: 'var(--radius-md)',
                    border: '1px solid var(--color-border)',
                    backgroundColor: 'transparent',
                    color: 'var(--color-text-secondary)',
                    cursor: 'pointer',
                  }}
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  disabled={editSubmitting}
                  style={{
                    display: 'inline-flex',
                    alignItems: 'center',
                    gap: '0.4rem',
                    padding: '0.55rem 1.25rem',
                    fontSize: '0.875rem',
                    fontWeight: '600',
                    borderRadius: 'var(--radius-md)',
                    border: 'none',
                    backgroundColor: 'var(--color-primary)',
                    color: '#ffffff',
                    cursor: editSubmitting ? 'not-allowed' : 'pointer',
                  }}
                >
                  {editSubmitting ? <Loader2 size={16} className="spin" /> : null}
                  Save Changes
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* ── Delete Confirmation Modal ── */}
      {deletingReview && (
        <div
          style={{
            position: 'fixed',
            inset: 0,
            backgroundColor: 'rgba(0, 0, 0, 0.7)',
            backdropFilter: 'blur(3px)',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            zIndex: 1000,
            padding: '1rem',
          }}
          onClick={() => !deleteSubmitting && setDeletingReview(null)}
        >
          <div
            style={{
              backgroundColor: 'var(--color-surface)',
              border: '1px solid var(--color-border)',
              borderRadius: 'var(--radius-lg, 12px)',
              padding: '1.75rem',
              width: '100%',
              maxWidth: '440px',
              boxShadow: 'var(--shadow-xl)',
            }}
            onClick={(e) => e.stopPropagation()}
          >
            <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem', marginBottom: '1rem', color: '#ef4444' }}>
              <Trash2 size={24} />
              <h2 style={{ fontSize: '1.15rem', fontWeight: '700', margin: 0, color: 'var(--color-text-primary)' }}>
                Delete Review?
              </h2>
            </div>
            <p style={{ fontSize: '0.875rem', color: 'var(--color-text-secondary)', lineHeight: 1.5, margin: '0 0 1.5rem' }}>
              Are you sure you want to permanently delete your review for{' '}
              <strong style={{ color: 'var(--color-text-primary)' }}>{deletingReview.productName}</strong>? This action cannot be undone.
            </p>
            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.75rem' }}>
              <button
                type="button"
                onClick={() => setDeletingReview(null)}
                disabled={deleteSubmitting}
                style={{
                  padding: '0.55rem 1rem',
                  fontSize: '0.875rem',
                  fontWeight: '600',
                  borderRadius: 'var(--radius-md)',
                  border: '1px solid var(--color-border)',
                  backgroundColor: 'transparent',
                  color: 'var(--color-text-secondary)',
                  cursor: 'pointer',
                }}
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={handleConfirmDelete}
                disabled={deleteSubmitting}
                style={{
                  display: 'inline-flex',
                  alignItems: 'center',
                  gap: '0.4rem',
                  padding: '0.55rem 1.25rem',
                  fontSize: '0.875rem',
                  fontWeight: '600',
                  borderRadius: 'var(--radius-md)',
                  border: 'none',
                  backgroundColor: '#ef4444',
                  color: '#ffffff',
                  cursor: deleteSubmitting ? 'not-allowed' : 'pointer',
                }}
              >
                {deleteSubmitting ? <Loader2 size={16} className="spin" /> : null}
                Delete
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  )
}

export default CustomerReviews
