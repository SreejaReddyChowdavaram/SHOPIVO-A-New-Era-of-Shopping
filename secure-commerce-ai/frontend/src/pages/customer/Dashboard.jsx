/**
 * Dashboard.jsx — Authenticated Customer Marketplace Homepage & Discovery Engine
 * Stage 1B UI/UX Redesign
 *
 * SPECIFICATION HIERARCHY:
 * 1. Compact Personalized Greeting & Quick-Action Bar
 * 2. Horizontally Swipeable (Mobile) / Grid (Desktop) Category Discovery
 * 3. Commercial Promotional Hero Banner with Authentic Marketplace Metadata
 * 4. Recent Order Quick-Access Tracking Card (with empty state fallback)
 * 5. Featured Marketplace Deals & Flash Selections
 * 6. Trending Marketplace Arrivals (Real Catalog Data)
 * 7. Recently Viewed History (Client-side localStorage)
 */

import { useState, useEffect, useCallback, useMemo } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { useDispatch, useSelector } from 'react-redux'
import {
  ShoppingBag,
  ArrowRight,
  Sparkles,
  Package,
  ShieldCheck,
  Truck,
  AlertCircle,
  Zap,
  Flame,
  ChevronRight,
  TrendingUp,
  History,
  Heart,
  RefreshCw,
  Clock,
  CheckCircle2,
} from 'lucide-react'
import { getProducts } from '@/services/productService'
import {
  getPersonalizedRecommendations,
  getTrendingProducts as getTrendingRecs,
  getRecentlyViewed as getRecentlyViewedRecs,
} from '@/services/recommendationService'
import { getMyOrders } from '@/services/orderService'
import { addItem as cartAdd } from '@/services/cartService'
import { addItem as wishlistAdd, removeItem as wishlistRemove, getWishlist } from '@/services/wishlistService'
import { updateCartSummary } from '@/store/cartSlice'
import { selectCurrentUser } from '@/store/authSlice'
import { ROUTES } from '@/constants/routes'
import ProductCard from '@/components/product/ProductCard'

// ── Category Icon Mapping ─────────────────────────────────────

const CustomerDashboard = () => {
  const navigate = useNavigate()
  const dispatch = useDispatch()
  const user = useSelector(selectCurrentUser)

  const [products, setProducts] = useState([])
  const [recommendedProducts, setRecommendedProducts] = useState([])
  const [wishlistItems, setWishlistItems] = useState([])
  const [recentOrders, setRecentOrders] = useState([])
  const [recentlyViewed, setRecentlyViewed] = useState([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)
  const [retrying, setRetrying] = useState(false)

  // ── Fetch Homepage Data ──────────────────────────────────────
  const loadHomepageData = useCallback(async (isRetry = false) => {
    if (isRetry) setRetrying(true)
    else setLoading(true)
    setError(null)

    try {
      let clientViewedIds = []
      try {
        const stored = JSON.parse(localStorage.getItem('sc_recently_viewed') || '[]')
        clientViewedIds = Array.isArray(stored) ? stored.map((p) => p.id || p) : []
      } catch {}

      const [productPage, recsData, orderList, wishlistData, viewedRecs] = await Promise.allSettled([
        getTrendingRecs(12).catch(() => getProducts({ page: 0, size: 12 })),
        getPersonalizedRecommendations(8),
        user ? getMyOrders() : Promise.resolve([]),
        user ? getWishlist() : Promise.resolve({ items: [] }),
        getRecentlyViewedRecs(clientViewedIds, 6),
      ])

      // Handle Products / Trending
      if (productPage.status === 'fulfilled') {
        const val = productPage.value
        if (Array.isArray(val)) {
          setProducts(val)
        } else if (val && val.content && Array.isArray(val.content)) {
          setProducts(val.content)
        }
      }

      // Handle Personalized Recommendations
      if (recsData.status === 'fulfilled' && Array.isArray(recsData.value)) {
        setRecommendedProducts(recsData.value)
      }

      // Handle Orders
      if (orderList.status === 'fulfilled' && Array.isArray(orderList.value)) {
        setRecentOrders(orderList.value.slice(0, 2))
      }

      // Handle Wishlist
      if (wishlistData.status === 'fulfilled' && wishlistData.value?.items) {
        setWishlistItems(wishlistData.value.items)
      }

      // Handle Recently Viewed
      if (viewedRecs.status === 'fulfilled' && Array.isArray(viewedRecs.value) && viewedRecs.value.length > 0) {
        setRecentlyViewed(viewedRecs.value)
      } else {
        try {
          const storedViewed = JSON.parse(localStorage.getItem('sc_recently_viewed') || '[]')
          setRecentlyViewed(Array.isArray(storedViewed) ? storedViewed.slice(0, 6) : [])
        } catch {
          setRecentlyViewed([])
        }
      }
    } catch (err) {
      setError(err?.response?.data?.message || err.message || 'Failed to load marketplace dashboard.')
    } finally {
      setLoading(false)
      setRetrying(false)
    }
  }, [user])

  useEffect(() => {
    loadHomepageData()
  }, [loadHomepageData])

  // ── Cart Action Handler ─────────────────────────────────────
  const handleAddToCart = async (productId) => {
    if (!user) {
      navigate(ROUTES.LOGIN)
      return
    }
    const updatedCart = await cartAdd(productId, 1)
    if (updatedCart) {
      dispatch(
        updateCartSummary({
          itemCount: updatedCart.totalItems ?? updatedCart.itemCount ?? 0,
          subtotal: updatedCart.totalAmount ?? updatedCart.subtotal ?? 0,
        })
      )
    }
  }

  // ── Wishlist Action Handler ─────────────────────────────────
  const handleWishlistToggle = async (productId, currentWishlistItemId) => {
    if (!user) {
      navigate(ROUTES.LOGIN)
      return
    }
    if (currentWishlistItemId) {
      await wishlistRemove(productId)
      setWishlistItems((prev) =>
        prev.filter((item) => (item.product?.id || item.productId) !== productId && item.itemId !== currentWishlistItemId)
      )
    } else {
      const updatedWishlist = await wishlistAdd(productId)
      if (updatedWishlist?.items) {
        setWishlistItems(updatedWishlist.items)
      } else {
        const refreshed = await getWishlist()
        setWishlistItems(refreshed?.items || [])
      }
    }
  }

  const clearRecentlyViewed = (e) => {
    e.stopPropagation()
    try {
      localStorage.removeItem('sc_recently_viewed')
      setRecentlyViewed([])
    } catch {}
  }

  const formatPrice = (price) =>
    new Intl.NumberFormat('en-IN', {
      style: 'currency',
      currency: 'INR',
      maximumFractionDigits: 0,
    }).format(price || 0)

  const formatDate = (dateStr) => {
    if (!dateStr) return ''
    return new Date(dateStr).toLocaleDateString('en-IN', {
      month: 'short',
      day: 'numeric',
      year: 'numeric',
    })
  }

  // Split products for deals and trending sections
  const dealsProducts = useMemo(() => products.slice(0, 4), [products])
  const trendingProducts = useMemo(
    () => (products.length > 4 ? products.slice(4, 12) : products),
    [products]
  )

  const customerFirstName = user?.firstName || 'Valued Customer'

  // Dynamic greeting based on Indian Standard Time (IST)
  const greeting = useMemo(() => {
    try {
      const istHour = parseInt(
        new Intl.DateTimeFormat('en-US', {
          timeZone: 'Asia/Kolkata',
          hour: 'numeric',
          hour12: false,
        }).format(new Date()),
        10
      )
      if (istHour >= 4 && istHour < 12) return 'Good morning'
      if (istHour >= 12 && istHour < 17) return 'Good afternoon'
      return 'Good evening'
    } catch {
      const h = new Date().getHours()
      if (h >= 4 && h < 12) return 'Good morning'
      if (h >= 12 && h < 17) return 'Good afternoon'
      return 'Good evening'
    }
  }, [])

  // Order status badge styling (case-safe)
  const getOrderStatusBadge = (status) => {
    const s = String(status || '').trim().toUpperCase()
    switch (s) {
      case 'DELIVERED':
        return { label: 'Delivered', bg: 'var(--color-success-subtle)', color: 'var(--color-success)', icon: CheckCircle2 }
      case 'SHIPPED':
        return { label: 'Shipped', bg: 'var(--color-info-subtle)', color: 'var(--color-info)', icon: Truck }
      case 'OUT_FOR_DELIVERY':
        return { label: 'Out for Delivery', bg: 'var(--color-primary-subtle)', color: 'var(--color-primary)', icon: Truck }
      case 'CONFIRMED':
        return { label: 'Confirmed', bg: 'var(--color-info-subtle)', color: 'var(--color-info)', icon: CheckCircle2 }
      case 'PROCESSING':
        return { label: 'Processing', bg: 'var(--color-primary-subtle)', color: 'var(--color-primary)', icon: Clock }
      case 'CANCELLED':
        return { label: 'Cancelled', bg: 'var(--color-danger-subtle)', color: 'var(--color-danger)', icon: AlertCircle }
      case 'RETURNED':
        return { label: 'Returned', bg: 'var(--color-danger-subtle)', color: 'var(--color-danger)', icon: AlertCircle }
      case 'REFUNDED':
        return { label: 'Refunded', bg: 'var(--color-success-subtle)', color: 'var(--color-success)', icon: CheckCircle2 }
      default:
        return { label: status || 'Pending', bg: 'var(--color-warning-subtle)', color: 'var(--color-warning)', icon: Clock }
    }
  }

  // Determine if order status qualifies for active Track Order action
  const isOrderTrackable = (status) => {
    if (!status) return false
    const s = String(status).trim().toUpperCase()
    // Explicit non-trackable terminal statuses:
    // CANCELLED, DELIVERED, RETURNED, REFUNDED -> Hide Track Order
    if (['CANCELLED', 'DELIVERED', 'RETURNED', 'REFUNDED'].includes(s)) {
      return false
    }
    // Supported active statuses:
    // PENDING, CONFIRMED, PROCESSING, SHIPPED, OUT_FOR_DELIVERY -> Show Track Order
    return ['PENDING', 'CONFIRMED', 'PROCESSING', 'SHIPPED', 'OUT_FOR_DELIVERY'].includes(s)
  }

  return (
    <div className="dashboard-root fade-in">

      {/* ── Error Banner if API Fails ── */}
      {error && (
        <div
          style={{
            padding: '1rem 1.25rem',
            borderRadius: 'var(--radius-md)',
            backgroundColor: 'var(--color-danger-subtle)',
            border: '1px solid rgba(239, 68, 68, 0.25)',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            gap: '1rem',
            color: 'var(--color-danger)',
          }}
        >
          <div style={{ display: 'flex', alignItems: 'center', gap: '0.65rem' }}>
            <AlertCircle size={20} />
            <span style={{ fontSize: '0.875rem', fontWeight: '600' }}>{error}</span>
          </div>
          <button
            onClick={() => loadHomepageData(true)}
            disabled={retrying}
            className="btn btn-secondary"
            style={{ fontSize: '0.8125rem', padding: '0.35rem 0.75rem', gap: '0.35rem' }}
          >
            <RefreshCw size={14} className={retrying ? 'spin' : ''} />
            <span>{retrying ? 'Retrying...' : 'Retry'}</span>
          </button>
        </div>
      )}

      {/* ── 1. Compact Personalized Greeting & Quick-Action Bar ── */}
      <div
        style={{
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between',
          flexWrap: 'wrap',
          gap: '1rem',
          padding: '0.25rem 0 0.5rem 0',
          backgroundColor: 'transparent',
          border: 'none',
          boxShadow: 'none',
        }}
      >
        <div style={{ minWidth: 0 }}>
          <h1
            style={{
              fontFamily: 'var(--font-heading)',
              fontSize: 'clamp(1.25rem, 2.2vw, 1.55rem)',
              fontWeight: '700',
              color: 'var(--color-text-primary)',
              margin: '0 0 0.25rem 0',
              display: 'flex',
              alignItems: 'center',
              gap: '0.45rem',
              letterSpacing: '-0.02em',
              lineHeight: 1.15,
            }}
          >
            <span>{greeting}, {customerFirstName}</span>
            <span style={{ fontSize: '1.25rem' }}>👋</span>
          </h1>
          <p
            style={{
              fontSize: '0.8125rem',
              color: 'var(--color-text-secondary)',
              margin: 0,
              lineHeight: 1.4,
            }}
          >
            Explore real-time marketplace arrivals, track live orders, and manage your saved items.
          </p>
        </div>

        {/* Quick action buttons */}
        <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', flexWrap: 'wrap' }}>
          <Link
            to={ROUTES.CUSTOMER_PRODUCTS}
            className="btn btn-secondary"
            style={{
              fontSize: '0.8125rem',
              padding: '0.5rem 0.95rem',
              borderRadius: 'var(--radius-md)',
              fontWeight: '600',
              gap: '0.35rem',
            }}
          >
            <ShoppingBag size={15} color="var(--color-primary)" />
            <span>Browse Catalog</span>
          </Link>

          <Link
            to={ROUTES.CUSTOMER_ORDERS}
            className="btn btn-secondary"
            style={{
              fontSize: '0.8125rem',
              padding: '0.5rem 0.95rem',
              borderRadius: 'var(--radius-md)',
              fontWeight: '600',
              gap: '0.35rem',
            }}
          >
            <Package size={15} />
            <span>My Orders</span>
          </Link>

          <Link
            to={ROUTES.CUSTOMER_WISHLIST}
            className="btn btn-secondary"
            style={{
              fontSize: '0.8125rem',
              padding: '0.5rem 0.95rem',
              borderRadius: 'var(--radius-md)',
              fontWeight: '600',
              gap: '0.35rem',
            }}
          >
            <Heart size={15} color="var(--color-deal)" />
            <span>Saved ({wishlistItems.length})</span>
          </Link>
        </div>
      </div>

      {/* ── 2. Promotional Hero Banner ── */}
      <div className="dashboard-hero-banner">
        <div style={{ position: 'relative', zIndex: 2, maxWidth: '620px' }}>
          <div
            style={{
              display: 'inline-flex',
              alignItems: 'center',
              gap: '0.45rem',
              backgroundColor: 'rgba(255, 255, 255, 0.15)',
              padding: '0.3rem 0.85rem',
              borderRadius: 'var(--radius-full)',
              fontSize: '0.725rem',
              fontWeight: '700',
              letterSpacing: '0.04em',
              textTransform: 'uppercase',
              marginBottom: '0.75rem',
              backdropFilter: 'blur(4px)',
            }}
          >
            <Sparkles size={13} color="#fde047" />
            <span>Curated Marketplace Catalog</span>
          </div>

          <h2
            style={{
              fontFamily: 'var(--font-heading)',
              fontSize: 'clamp(1.4rem, 3.2vw, 2.15rem)',
              fontWeight: '700',
              lineHeight: 1.15,
              margin: '0 0 0.65rem 0',
              letterSpacing: '-0.02em',
              color: '#FFFFFF',
            }}
          >
            Discover Tech, Fashion &amp; Everyday Essentials
          </h2>

          <p
            style={{
              fontFamily: 'var(--font-sans)',
              fontSize: '15px',
              color: '#CBD5E1',
              margin: '0 0 1.25rem 0',
              lineHeight: 1.55,
            }}
          >
            Explore curated multi-vendor listings, live stock updates, and seamless order tracking.
          </p>

          <div style={{ display: 'flex', gap: '0.65rem', flexWrap: 'wrap' }}>
            <Link
              to={ROUTES.CUSTOMER_PRODUCTS}
              style={{
                backgroundColor: '#ffffff',
                color: '#0F8F6B',
                border: 'none',
                fontWeight: '700',
                fontSize: '0.84rem',
                padding: '0.6rem 1.25rem',
                borderRadius: 'var(--radius-md)',
                display: 'inline-flex',
                alignItems: 'center',
                gap: '0.45rem',
                textDecoration: 'none',
                boxShadow: '0 2px 6px rgba(0, 0, 0, 0.15)',
                transition: 'transform var(--transition-fast)',
              }}
              onMouseEnter={(e) => (e.currentTarget.style.transform = 'translateY(-1px)')}
              onMouseLeave={(e) => (e.currentTarget.style.transform = 'translateY(0)')}
            >
              <span>Explore Full Catalog</span>
              <ArrowRight size={15} />
            </Link>

            <Link
              to={ROUTES.CUSTOMER_ANALYTICS}
              style={{
                backgroundColor: 'rgba(255, 255, 255, 0.12)',
                color: '#ffffff',
                border: '1px solid rgba(255, 255, 255, 0.25)',
                fontWeight: '600',
                fontSize: '0.84rem',
                padding: '0.6rem 1.15rem',
                borderRadius: 'var(--radius-md)',
                display: 'inline-flex',
                alignItems: 'center',
                gap: '0.45rem',
                textDecoration: 'none',
                backdropFilter: 'blur(4px)',
                transition: 'background-color var(--transition-fast)',
              }}
              onMouseEnter={(e) => (e.currentTarget.style.backgroundColor = 'rgba(255, 255, 255, 0.2)')}
              onMouseLeave={(e) => (e.currentTarget.style.backgroundColor = 'rgba(255, 255, 255, 0.12)')}
            >
              <TrendingUp size={15} color="var(--color-primary)" />
              <span>Spending Insights</span>
            </Link>
          </div>
        </div>

        {/* Decorative Watermark Shield */}
        <div
          className="dashboard-hero-watermark"
          style={{
            position: 'absolute',
            right: 0,
            bottom: '-25px',
            opacity: 0.08,
            pointerEvents: 'none',
            overflow: 'hidden',
          }}
          aria-hidden="true"
        >
          <ShieldCheck size={240} color="#ffffff" />
        </div>
      </div>

      {/* ── 3. Recent Order Quick-Access Strip ── */}
      {recentOrders.length > 0 ? (
        <div
          style={{
            backgroundColor: 'var(--color-surface)',
            borderRadius: 'var(--radius-md)',
            border: '1px solid var(--color-border)',
            padding: '1rem 1.35rem',
            boxShadow: 'var(--shadow-xs)',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            flexWrap: 'wrap',
            gap: '1rem',
            transition: 'background-color var(--transition-normal), border-color var(--transition-normal)',
          }}
        >
          {(() => {
            const latest = recentOrders[0]
            const badge = getOrderStatusBadge(latest.status)
            const BadgeIcon = badge.icon

            return (
              <>
                <div style={{ display: 'flex', alignItems: 'center', gap: '0.85rem' }}>
                  <div
                    style={{
                      width: '42px',
                      height: '42px',
                      borderRadius: 'var(--radius-md)',
                      backgroundColor: 'var(--color-primary-subtle)',
                      color: 'var(--color-primary)',
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'center',
                      flexShrink: 0,
                    }}
                  >
                    <Package size={20} />
                  </div>

                  <div>
                    <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', flexWrap: 'wrap' }}>
                      <Link
                        to={`/customer/orders/${latest.id}`}
                        style={{
                          fontSize: '0.875rem',
                          fontWeight: '700',
                          color: 'var(--color-text-primary)',
                          textDecoration: 'none',
                        }}
                      >
                        Recent Order #{latest.id}
                      </Link>
                      <span
                        style={{
                          fontSize: '0.6875rem',
                          fontWeight: '700',
                          padding: '0.15rem 0.55rem',
                          borderRadius: 'var(--radius-full)',
                          backgroundColor: badge.bg,
                          color: badge.color,
                          display: 'inline-flex',
                          alignItems: 'center',
                          gap: '0.25rem',
                          textTransform: 'uppercase',
                        }}
                      >
                        <BadgeIcon size={11} strokeWidth={2.5} />
                        <span>{badge.label}</span>
                      </span>
                    </div>

                    <p style={{ fontSize: '0.75rem', color: 'var(--color-text-secondary)', margin: '0.2rem 0 0' }}>
                      Placed {formatDate(latest.createdAt)} · {latest.totalItems} item{latest.totalItems !== 1 ? 's' : ''} · Total: <strong style={{ color: 'var(--color-text-primary)' }}>{formatPrice(latest.totalAmount)}</strong>
                    </p>
                  </div>
                </div>

                <div style={{ display: 'flex', alignItems: 'center', gap: '0.85rem' }}>
                  {isOrderTrackable(latest.status) && (
                    <>
                      <Link
                        to={`/customer/orders/${latest.id}`}
                        style={{
                          fontSize: '0.8125rem',
                          fontWeight: '700',
                          color: 'var(--color-primary)',
                          textDecoration: 'none',
                          display: 'inline-flex',
                          alignItems: 'center',
                          gap: '0.35rem',
                        }}
                      >
                        <span>Track Order</span>
                        <ArrowRight size={14} />
                      </Link>

                      <span style={{ color: 'var(--color-border)' }}>|</span>
                    </>
                  )}

                  <Link
                    to={ROUTES.CUSTOMER_ORDERS}
                    style={{
                      fontSize: '0.8125rem',
                      fontWeight: '600',
                      color: 'var(--color-text-secondary)',
                      textDecoration: 'none',
                    }}
                  >
                    View All Orders
                  </Link>
                </div>
              </>
            )
          })()}
        </div>
      ) : (
        <div
          style={{
            backgroundColor: 'var(--color-surface)',
            borderRadius: 'var(--radius-md)',
            border: '1px solid var(--color-border)',
            padding: '1rem 1.35rem',
            boxShadow: 'var(--shadow-xs)',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            flexWrap: 'wrap',
            gap: '0.75rem',
          }}
        >
          <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem' }}>
            <div
              style={{
                width: '36px',
                height: '36px',
                borderRadius: 'var(--radius-md)',
                backgroundColor: 'var(--color-surface-raised)',
                color: 'var(--color-text-muted)',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center',
              }}
            >
              <Package size={18} />
            </div>
            <div>
              <div style={{ fontSize: '0.84rem', fontWeight: '700', color: 'var(--color-text-primary)' }}>
                No active orders placed yet
              </div>
              <div style={{ fontSize: '0.75rem', color: 'var(--color-text-secondary)' }}>
                When you make a purchase, real-time tracking will appear right here.
              </div>
            </div>
          </div>

          <Link
            to={ROUTES.CUSTOMER_PRODUCTS}
            style={{
              fontSize: '0.8125rem',
              fontWeight: '700',
              color: 'var(--color-primary)',
              textDecoration: 'none',
              display: 'inline-flex',
              alignItems: 'center',
              gap: '0.35rem',
            }}
          >
            <span>Start Shopping</span>
            <ArrowRight size={14} />
          </Link>
        </div>
      )}

      {/* ── 4. Featured Deals Section ── */}
      <section id="deals-section" aria-labelledby="featured-deals-heading">
        <div className="dashboard-section-header">
          <div style={{ display: 'flex', alignItems: 'center', gap: '0.6rem' }}>
            <div
              style={{
                width: '32px',
                height: '32px',
                borderRadius: 'var(--radius-md)',
                backgroundColor: 'rgba(239, 68, 68, 0.1)',
                color: 'var(--color-danger)',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center',
              }}
            >
              <Flame size={18} />
            </div>
            <div>
              <h2
                id="featured-deals-heading"
                style={{
                  fontSize: '1.25rem',
                  fontWeight: '700',
                  color: 'var(--color-text-primary)',
                  margin: 0,
                  letterSpacing: '-0.02em',
                  fontFamily: 'var(--font-heading)',
                  lineHeight: 1.2,
                }}
              >
                Today's Featured Deals
              </h2>
              <p style={{ fontSize: '0.785rem', color: 'var(--color-text-secondary)', margin: 0 }}>
                Limited inventory spotlight selections from genuine sellers
              </p>
            </div>
          </div>

          <Link
            to={ROUTES.CUSTOMER_PRODUCTS}
            style={{
              fontSize: '0.8125rem',
              fontWeight: '700',
              color: 'var(--color-primary)',
              textDecoration: 'none',
              display: 'inline-flex',
              alignItems: 'center',
              gap: '0.25rem',
            }}
          >
            <span>See All Products</span>
            <ChevronRight size={14} />
          </Link>
        </div>

        {loading ? (
          <div className="dashboard-product-grid">
            {[1, 2, 3, 4].map((i) => (
              <div key={i} className="skeleton" style={{ height: '340px', borderRadius: 'var(--radius-md)' }} />
            ))}
          </div>
        ) : dealsProducts.length === 0 ? (
          <div
            style={{
              padding: '1.15rem 1.35rem',
              backgroundColor: 'var(--color-surface)',
              borderRadius: 'var(--radius-md)',
              border: '1px solid var(--color-border)',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'space-between',
              flexWrap: 'wrap',
              gap: '0.75rem',
            }}
          >
            <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem' }}>
              <div
                style={{
                  width: '36px',
                  height: '36px',
                  borderRadius: 'var(--radius-md)',
                  backgroundColor: 'rgba(239, 68, 68, 0.08)',
                  color: 'var(--color-danger)',
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  flexShrink: 0,
                }}
              >
                <Flame size={18} />
              </div>
              <div>
                <p style={{ margin: 0, fontSize: '0.84rem', fontWeight: '700', color: 'var(--color-text-primary)' }}>
                  Spotlight Deals Refreshing
                </p>
                <p style={{ margin: 0, fontSize: '0.75rem', color: 'var(--color-text-secondary)' }}>
                  Explore the full catalog while seller inventory updates.
                </p>
              </div>
            </div>

            <Link
              to={ROUTES.CUSTOMER_PRODUCTS}
              className="btn btn-secondary"
              style={{ fontSize: '0.8125rem', padding: '0.4rem 0.85rem', gap: '0.35rem' }}
            >
              <ShoppingBag size={14} />
              <span>Explore All Products</span>
            </Link>
          </div>
        ) : (
          <div className="dashboard-product-grid">
            {dealsProducts.map((p) => {
              const wishItem = wishlistItems.find((w) => (w.product?.id || w.productId) === p.id)
              return (
                <ProductCard
                  key={p.id}
                  product={p}
                  wishlistItemId={wishItem?.itemId || null}
                  onAddToCart={handleAddToCart}
                  onWishlistToggle={handleWishlistToggle}
                />
              )
            })}
          </div>
        )}
      </section>

      {/* ── 5B. Recommended For You (Explainable Personalized Engine) ── */}
      {recommendedProducts.length > 0 && (
        <section aria-labelledby="recommended-products-heading" style={{ marginTop: '2.5rem' }}>
          <div className="dashboard-section-header">
            <div style={{ display: 'flex', alignItems: 'center', gap: '0.6rem' }}>
              <div
                style={{
                  width: '32px',
                  height: '32px',
                  borderRadius: 'var(--radius-md)',
                  backgroundColor: 'var(--color-primary-subtle)',
                  color: 'var(--color-primary)',
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                }}
              >
                <Sparkles size={18} />
              </div>
              <div>
                <h2
                  id="recommended-products-heading"
                  style={{
                    fontSize: '1.25rem',
                    fontWeight: '700',
                    color: 'var(--color-text-primary)',
                    margin: 0,
                    letterSpacing: '-0.02em',
                    fontFamily: 'var(--font-heading)',
                    lineHeight: 1.2,
                  }}
                >
                  Recommended for You
                </h2>
                <p style={{ fontSize: '0.785rem', color: 'var(--color-text-secondary)', margin: 0 }}>
                  Personalized selections based on your browsing interests, cart, and orders
                </p>
              </div>
            </div>

            <Link
              to={ROUTES.CUSTOMER_PRODUCTS}
              style={{
                fontSize: '0.8125rem',
                fontWeight: '700',
                color: 'var(--color-primary)',
                textDecoration: 'none',
                display: 'inline-flex',
                alignItems: 'center',
                gap: '0.25rem',
              }}
            >
              <span>Explore All</span>
              <ChevronRight size={14} />
            </Link>
          </div>

          <div className="dashboard-product-grid">
            {recommendedProducts.map((p) => {
              const wishItem = wishlistItems.find((w) => (w.product?.id || w.productId) === p.id)
              return (
                <ProductCard
                  key={p.id}
                  product={p}
                  wishlistItemId={wishItem?.itemId || null}
                  onAddToCart={handleAddToCart}
                  onWishlistToggle={handleWishlistToggle}
                />
              )
            })}
          </div>
        </section>
      )}

      {/* ── 6. Trending Marketplace Arrivals ── */}
      <section aria-labelledby="trending-products-heading">
        <div className="dashboard-section-header">
          <div style={{ display: 'flex', alignItems: 'center', gap: '0.6rem' }}>
            <div
              style={{
                width: '32px',
                height: '32px',
                borderRadius: 'var(--radius-md)',
                backgroundColor: 'var(--color-primary-subtle)',
                color: 'var(--color-primary)',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center',
              }}
            >
              <TrendingUp size={18} />
            </div>
            <div>
              <h2
                id="trending-products-heading"
                style={{
                  fontSize: '1.25rem',
                  fontWeight: '700',
                  color: 'var(--color-text-primary)',
                  margin: 0,
                  letterSpacing: '-0.02em',
                  fontFamily: 'var(--font-heading)',
                  lineHeight: 1.2,
                }}
              >
                Trending Marketplace Arrivals
              </h2>
              <p style={{ fontSize: '0.785rem', color: 'var(--color-text-secondary)', margin: 0 }}>
                Popular and newly listed products across all departments
              </p>
            </div>
          </div>

          <Link
            to={ROUTES.CUSTOMER_PRODUCTS}
            style={{
              fontSize: '0.8125rem',
              fontWeight: '700',
              color: 'var(--color-primary)',
              textDecoration: 'none',
              display: 'inline-flex',
              alignItems: 'center',
              gap: '0.25rem',
            }}
          >
            <span>View All ({products.length})</span>
            <ChevronRight size={14} />
          </Link>
        </div>

        {loading ? (
          <div className="dashboard-product-grid">
            {[1, 2, 3, 4, 5, 6, 7, 8].map((i) => (
              <div key={i} className="skeleton" style={{ height: '340px', borderRadius: 'var(--radius-md)' }} />
            ))}
          </div>
        ) : trendingProducts.length === 0 ? (
          <div
            style={{
              padding: '1.15rem 1.35rem',
              backgroundColor: 'var(--color-surface)',
              borderRadius: 'var(--radius-md)',
              border: '1px solid var(--color-border)',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'space-between',
              flexWrap: 'wrap',
              gap: '0.75rem',
            }}
          >
            <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem' }}>
              <div
                style={{
                  width: '36px',
                  height: '36px',
                  borderRadius: 'var(--radius-md)',
                  backgroundColor: 'var(--color-primary-subtle)',
                  color: 'var(--color-primary)',
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  flexShrink: 0,
                }}
              >
                <TrendingUp size={18} />
              </div>
              <div>
                <p style={{ margin: 0, fontSize: '0.84rem', fontWeight: '700', color: 'var(--color-text-primary)' }}>
                  Catalog Updating
                </p>
                <p style={{ margin: 0, fontSize: '0.75rem', color: 'var(--color-text-secondary)' }}>
                  New seller inventory is actively being cataloged.
                </p>
              </div>
            </div>

            <div style={{ display: 'flex', gap: '0.5rem' }}>
              <button
                type="button"
                onClick={() => loadHomepageData(true)}
                disabled={retrying}
                className="btn btn-secondary"
                style={{ fontSize: '0.8125rem', padding: '0.4rem 0.85rem', gap: '0.35rem' }}
              >
                <RefreshCw size={13} className={retrying ? 'spin' : ''} />
                <span>{retrying ? 'Checking...' : 'Refresh'}</span>
              </button>
              <Link
                to={ROUTES.CUSTOMER_PRODUCTS}
                className="btn btn-primary"
                style={{ fontSize: '0.8125rem', padding: '0.4rem 0.85rem' }}
              >
                Browse Catalog
              </Link>
            </div>
          </div>
        ) : (
          <div className="dashboard-product-grid">
            {trendingProducts.map((p) => {
              const wishItem = wishlistItems.find((w) => (w.product?.id || w.productId) === p.id)
              return (
                <ProductCard
                  key={p.id}
                  product={p}
                  wishlistItemId={wishItem?.itemId || null}
                  onAddToCart={handleAddToCart}
                  onWishlistToggle={handleWishlistToggle}
                />
              )
            })}
          </div>
        )}
      </section>

      {/* ── 7. Recently Viewed Products (Client-Side Storage) ── */}
      {recentlyViewed.length > 0 && (
        <section aria-labelledby="recently-viewed-heading">
          <div
            style={{
              backgroundColor: 'var(--color-surface)',
              borderRadius: 'var(--radius-lg)',
              border: '1px solid var(--color-border)',
              padding: '1.35rem 1.5rem',
              boxShadow: 'var(--shadow-xs)',
              transition: 'background-color var(--transition-normal), border-color var(--transition-normal)',
            }}
          >
            <div
              style={{
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'space-between',
                marginBottom: '1rem',
              }}
            >
              <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
                <History size={18} color="var(--color-primary)" />
                <h2
                  id="recently-viewed-heading"
                  style={{
                    fontSize: '1.25rem',
                    fontWeight: '700',
                    color: 'var(--color-text-primary)',
                    margin: 0,
                    letterSpacing: '-0.02em',
                    fontFamily: 'var(--font-heading)',
                    lineHeight: 1.2,
                  }}
                >
                  Recently Viewed by You
                </h2>
              </div>

              <button
                type="button"
                onClick={clearRecentlyViewed}
                style={{
                  background: 'none',
                  border: 'none',
                  fontSize: '0.75rem',
                  fontWeight: '600',
                  color: 'var(--color-text-muted)',
                  cursor: 'pointer',
                  padding: '2px 4px',
                }}
              >
                Clear History
              </button>
            </div>

            <div
              style={{
                display: 'grid',
                gridTemplateColumns: 'repeat(auto-fill, minmax(160px, 1fr))',
                gap: '0.85rem',
              }}
            >
              {recentlyViewed.map((item) => (
                <div
                  key={item.id}
                  onClick={() => navigate(`/customer/products/${item.id}`)}
                  className="card card-interactive"
                  style={{
                    padding: '0.75rem',
                    display: 'flex',
                    flexDirection: 'column',
                    gap: '0.5rem',
                    backgroundColor: 'var(--color-surface-raised)',
                    border: '1px solid var(--color-border)',
                    borderRadius: 'var(--radius-md)',
                    cursor: 'pointer',
                    transition: 'transform var(--transition-fast), border-color var(--transition-fast)',
                  }}
                >
                  <div
                    style={{
                      width: '100%',
                      aspectRatio: '1/1',
                      backgroundColor: 'var(--color-surface)',
                      borderRadius: 'var(--radius-sm)',
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'center',
                      overflow: 'hidden',
                    }}
                  >
                    <img
                      src={item.imageUrl || `https://placehold.co/200x200/ffffff/087847?text=${encodeURIComponent(item.name ? item.name.slice(0, 10) : 'Product')}`}
                      alt={item.name || 'Product'}
                      style={{ width: '100%', height: '100%', objectFit: 'contain' }}
                      onError={(e) => {
                        e.target.src = `https://placehold.co/200x200/ffffff/087847?text=${encodeURIComponent(item.name ? item.name.slice(0, 8) : 'Item')}`
                      }}
                    />
                  </div>
                  <h4
                    style={{
                      fontSize: '0.8125rem',
                      fontWeight: '600',
                      color: 'var(--color-text-primary)',
                      margin: 0,
                      lineHeight: 1.3,
                      display: '-webkit-box',
                      WebkitLineClamp: 2,
                      WebkitBoxOrient: 'vertical',
                      overflow: 'hidden',
                    }}
                  >
                    {item.name}
                  </h4>
                  <span style={{ fontSize: '0.9rem', fontWeight: '800', color: 'var(--color-text-primary)' }}>
                    {formatPrice(item.price)}
                  </span>
                </div>
              ))}
            </div>
          </div>
        </section>
      )}
    </div>
  )
}

export default CustomerDashboard
