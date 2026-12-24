import React, { Suspense, lazy } from 'react'
import { Routes, Route, Navigate } from 'react-router-dom'
import { ROLES } from '@/constants/routes'

// Guards & Error Boundary
import ProtectedRoute from './ProtectedRoute'
import RoleRoute from './RoleRoute'
import ChunkLoadErrorBoundary from '@/components/common/ChunkLoadErrorBoundary'

// Layouts
import CustomerLayout from '@/layouts/CustomerLayout'
import AccountLayout from '@/layouts/AccountLayout'
import SellerLayout from '@/layouts/SellerLayout'
import AdminLayout from '@/layouts/AdminLayout'

// Core eager entry pages
import LandingPage from '@/pages/public/LandingPage'
import PortalSelection from '@/pages/auth/PortalSelection'
import Forbidden from '@/pages/auth/Forbidden'
import NotFound from '@/pages/NotFound'

// Lazy-loaded Auth pages
const CustomerAuth = lazy(() => import('@/pages/auth/CustomerAuth'))
const SellerAuth = lazy(() => import('@/pages/auth/SellerAuth'))
const AdminAuth = lazy(() => import('@/pages/auth/AdminAuth'))
const ForgotPassword = lazy(() => import('@/pages/auth/ForgotPassword'))

// Lazy-loaded Customer pages
const CustomerDashboard = lazy(() => import('@/pages/customer/Dashboard'))
const CustomerAnalytics = lazy(() => import('@/pages/customer/CustomerAnalytics'))
const CustomerProfile = lazy(() => import('@/pages/customer/Profile'))
const Products = lazy(() => import('@/pages/customer/Products'))
const ProductDetails = lazy(() => import('@/pages/customer/ProductDetails'))
const Cart = lazy(() => import('@/pages/customer/Cart'))
const Wishlist = lazy(() => import('@/pages/customer/Wishlist'))
const Checkout = lazy(() => import('@/pages/customer/Checkout'))
const CustomerOrders = lazy(() => import('@/pages/customer/Orders'))
const CustomerOrderDetails = lazy(() => import('@/pages/customer/OrderDetails'))
const Payments = lazy(() => import('@/pages/customer/Payments'))
const CustomerReviews = lazy(() => import('@/pages/customer/Reviews'))
const Returns = lazy(() => import('@/pages/customer/Returns'))
const Refunds = lazy(() => import('@/pages/customer/Refunds'))
const CustomerNotifications = lazy(() => import('@/pages/customer/Notifications'))
const CustomerLoginActivity = lazy(() => import('@/pages/customer/LoginActivity'))

// Lazy-loaded Seller pages
const SellerDashboard = lazy(() => import('@/pages/seller/Dashboard'))
const SellerProfile = lazy(() => import('@/pages/seller/Profile'))
const SellerProducts = lazy(() => import('@/pages/seller/Products'))
const AddProduct = lazy(() => import('@/pages/seller/AddProduct'))
const EditProduct = lazy(() => import('@/pages/seller/EditProduct'))
const Inventory = lazy(() => import('@/pages/seller/Inventory'))
const SellerOrders = lazy(() => import('@/pages/seller/Orders'))
const SellerOrderDetails = lazy(() => import('@/pages/seller/OrderDetails'))
const SellerAnalytics = lazy(() => import('@/pages/seller/Analytics'))
const SellerReviews = lazy(() => import('@/pages/seller/Reviews'))
const SellerNotifications = lazy(() => import('@/pages/seller/Notifications'))
const SellerLoginActivity = lazy(() => import('@/pages/seller/LoginActivity'))
const SellerRefunds = lazy(() => import('@/pages/seller/Refunds'))

// Lazy-loaded Admin & Fraud Research pages
const AdminDashboard = lazy(() => import('@/pages/admin/Dashboard'))
const AdminProfile = lazy(() => import('@/pages/admin/Profile'))
const AdminUsers = lazy(() => import('@/pages/admin/Users'))
const AdminCustomers = lazy(() => import('@/pages/admin/Customers'))
const AdminSellers = lazy(() => import('@/pages/admin/Sellers'))
const AdminSellerDetails = lazy(() => import('@/pages/admin/SellerDetails'))
const SellerVerification = lazy(() => import('@/pages/admin/SellerVerification'))
const AdminProducts = lazy(() => import('@/pages/admin/Products'))
const AdminOrders = lazy(() => import('@/pages/admin/Orders'))
const AdminOrderDetails = lazy(() => import('@/pages/admin/OrderDetails'))
const AdminPayments = lazy(() => import('@/pages/admin/Payments'))
const AdminRefunds = lazy(() => import('@/pages/admin/Refunds'))
const AdminInventory = lazy(() => import('@/pages/admin/Inventory'))
const AdminReviews = lazy(() => import('@/pages/admin/Reviews'))
const Reports = lazy(() => import('@/pages/admin/Reports'))
const Analytics = lazy(() => import('@/pages/admin/Analytics'))
const AdminNotifications = lazy(() => import('@/pages/admin/Notifications'))
const LoginHistory = lazy(() => import('@/pages/admin/LoginHistory'))
const FraudAlerts = lazy(() => import('@/pages/admin/FraudAlerts'))
const FraudInvestigation = lazy(() => import('@/pages/admin/FraudInvestigation'))
const TrustScores = lazy(() => import('@/pages/admin/TrustScores'))
const FraudIntelligence = lazy(() => import('@/pages/admin/FraudIntelligence'))
const FraudNetwork = lazy(() => import('@/pages/admin/FraudNetwork'))

const RouteLoadingFallback = () => (
  <div
    style={{
      minHeight: '60vh',
      display: 'flex',
      alignItems: 'center',
      justifyContent: 'center',
      backgroundColor: 'var(--color-bg, #0B0F0E)',
      color: 'var(--color-text-secondary, #9CA3AF)',
      fontSize: '0.9rem',
    }}
  >
    Loading SHOPIVO module...
  </div>
)

const AppRoutes = () => {
  return (
    <ChunkLoadErrorBoundary>
      <Suspense fallback={<RouteLoadingFallback />}>
        <Routes>
          {/* Public Landing Page */}
          <Route path="/" element={<LandingPage />} />

          {/* ── Role-Based Authentication & Portal Selection ─── */}
          <Route path="/auth/portal-selection" element={<PortalSelection />} />
          <Route path="/auth/customer"         element={<CustomerAuth />} />
          <Route path="/auth/seller"           element={<SellerAuth />} />
          <Route path="/auth/admin"            element={<AdminAuth />} />
          <Route path="/forgot-password"       element={<ForgotPassword />} />

          {/* Aliases & Direct Redirects for Portals */}
          <Route path="/login"          element={<Navigate to="/auth/portal-selection" replace />} />
          <Route path="/register"       element={<Navigate to="/auth/portal-selection" replace />} />
          <Route path="/signup"         element={<Navigate to="/auth/portal-selection" replace />} />
          <Route path="/admin/login"    element={<Navigate to="/auth/admin" replace />} />
          <Route path="/seller/login"   element={<Navigate to="/auth/seller" replace />} />
          <Route path="/verify-otp"     element={<Navigate to="/forgot-password" replace />} />
          <Route path="/reset-password" element={<Navigate to="/forgot-password" replace />} />

          {/* Forbidden — standalone, no layout */}
          <Route path="/forbidden" element={<Forbidden />} />
          <Route path="/403" element={<Navigate to="/forbidden" replace />} />
          <Route path="/unauthorized" element={<Navigate to="/forbidden" replace />} />

          {/* ── Customer Routes ───────────────────────────── */}
          <Route element={<RoleRoute allowedRoles={[ROLES.CUSTOMER]} />}>
            <Route element={<CustomerLayout />}>
              <Route path="/customer"                  element={<Navigate to="/customer/dashboard" replace />} />
              <Route path="/customer/dashboard"        element={<CustomerDashboard />} />
              <Route path="/customer/products"         element={<Products />} />
              <Route path="/customer/products/:id"     element={<ProductDetails />} />
              <Route path="/customer/cart"             element={<Cart />} />
              <Route path="/customer/checkout"         element={<Checkout />} />

              <Route element={<AccountLayout />}>
                <Route path="/customer/analytics"        element={<CustomerAnalytics />} />
                <Route path="/customer/profile"          element={<CustomerProfile />} />
                <Route path="/customer/wishlist"         element={<Wishlist />} />
                <Route path="/customer/orders"           element={<CustomerOrders />} />
                <Route path="/customer/orders/:id"       element={<CustomerOrderDetails />} />
                <Route path="/customer/payments"         element={<Payments />} />
                <Route path="/customer/reviews"          element={<CustomerReviews />} />
                <Route path="/customer/returns"          element={<Returns />} />
                <Route path="/customer/refunds"          element={<Refunds />} />
                <Route path="/customer/notifications"    element={<CustomerNotifications />} />
                <Route path="/customer/login-activity"   element={<CustomerLoginActivity />} />
              </Route>
            </Route>
          </Route>

          {/* ── Seller Routes ─────────────────────────────── */}
          <Route element={<RoleRoute allowedRoles={[ROLES.SELLER]} />}>
            <Route element={<SellerLayout />}>
              <Route path="/seller"                    element={<Navigate to="/seller/dashboard" replace />} />
              <Route path="/seller/dashboard"          element={<SellerDashboard />} />
              <Route path="/seller/profile"            element={<SellerProfile />} />
              <Route path="/seller/products"           element={<SellerProducts />} />
              <Route path="/seller/products/add"       element={<AddProduct />} />
              <Route path="/seller/products/:id/edit"  element={<EditProduct />} />
              <Route path="/seller/inventory"          element={<Inventory />} />
              <Route path="/seller/orders"             element={<SellerOrders />} />
              <Route path="/seller/orders/:id"         element={<SellerOrderDetails />} />
              <Route path="/seller/refunds"            element={<SellerRefunds />} />
              <Route path="/seller/revenue"            element={<Navigate to="/seller/analytics" replace />} />
              <Route path="/seller/analytics"          element={<SellerAnalytics />} />
              <Route path="/seller/reviews"            element={<SellerReviews />} />
              <Route path="/seller/notifications"      element={<SellerNotifications />} />
              <Route path="/seller/login-activity"     element={<SellerLoginActivity />} />
            </Route>
          </Route>

          {/* ── Admin Routes ──────────────────────────────── */}
          <Route element={<RoleRoute allowedRoles={[ROLES.ADMIN]} />}>
            <Route element={<AdminLayout />}>
              <Route path="/admin"                        element={<Navigate to="/admin/dashboard" replace />} />
              <Route path="/admin/profile"                element={<AdminProfile />} />
              <Route path="/admin/dashboard"              element={<AdminDashboard />} />
              <Route path="/admin/users"                  element={<AdminUsers />} />
              <Route path="/admin/customers"              element={<AdminCustomers />} />
              <Route path="/admin/sellers"                element={<AdminSellers />} />
              <Route path="/admin/sellers/:id"            element={<AdminSellerDetails />} />
              <Route path="/admin/sellers/verification"   element={<SellerVerification />} />
              <Route path="/admin/login-history"          element={<LoginHistory />} />
              <Route path="/admin/products"               element={<AdminProducts />} />
              <Route path="/admin/orders"                 element={<AdminOrders />} />
              <Route path="/admin/orders/:id"             element={<AdminOrderDetails />} />
              <Route path="/admin/payments"               element={<AdminPayments />} />
              <Route path="/admin/refunds"                element={<AdminRefunds />} />
              <Route path="/admin/inventory"              element={<AdminInventory />} />
              <Route path="/admin/reviews"                element={<AdminReviews />} />
              <Route path="/admin/reports"                element={<Reports />} />
              <Route path="/admin/analytics"              element={<Analytics />} />
              <Route path="/admin/notifications"          element={<AdminNotifications />} />
              <Route path="/admin/fraud-alerts"           element={<FraudAlerts />} />
              <Route path="/admin/fraud-investigation"     element={<FraudInvestigation />} />
              <Route path="/admin/trust-scores"           element={<TrustScores />} />
              <Route path="/admin/fraud-intelligence"      element={<FraudIntelligence />} />
              <Route path="/admin/fraud-network"           element={<FraudNetwork />} />
            </Route>
          </Route>

          {/* Catch-all */}
          <Route path="*" element={<NotFound />} />
        </Routes>
      </Suspense>
    </ChunkLoadErrorBoundary>
  )
}

export default AppRoutes
