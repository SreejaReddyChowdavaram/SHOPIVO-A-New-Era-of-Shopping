/**
 * CustomerAuth.jsx — Customer Portal Authentication Experience
 *
 * Provides dual-mode (Sign In & Sign Up) for Shoppers, fully styled in SHOPIVO CyberForge:
 * SHOPIVO – Customer Portal Authentication
 * CodeChatura-inspired green identity: Refined Green (#0F8F6B),
 * Theme-aware Surfaces, Crisp Borders, and Crisp Typography.
 * - Sign In mode: Email + Password + Google Sign-In with portalRole = 'CUSTOMER'
 * - Sign Up mode: Full Name, Email, Password, Confirm Password + Google Sign-In
 * - Enforces role compatibility: redirects to /customer/dashboard
 */

import React, { useState, useEffect } from 'react'
import { Link, useNavigate, useSearchParams, useLocation } from 'react-router-dom'
import { useDispatch, useSelector } from 'react-redux'
import {
  ShoppingBag,
  Mail,
  Lock,
  Eye,
  EyeOff,
  User,
  Phone,
  Check,
  ArrowRight,
  ArrowLeft,
  AlertCircle,
  Loader2,
  CheckCircle2,
  Sparkles,
} from 'lucide-react'
import { login } from '@/store/authSlice'
import authService from '@/services/authService'
import BrandLogo from '@/components/common/BrandLogo'
import ThemeToggle from '@/components/common/ThemeToggle'
import AuthAnimatedBackground from '@/components/auth/AuthAnimatedBackground'
import GoogleSignInButton from '@/components/auth/GoogleSignInButton'
import { ROUTES } from '@/constants/routes'

export default function CustomerAuth() {
  const navigate = useNavigate()
  const location = useLocation()
  const dispatch = useDispatch()
  const [searchParams, setSearchParams] = useSearchParams()

  const { isAuthenticated, user } = useSelector((state) => state.auth)

  // Redirect if already authenticated as CUSTOMER
  useEffect(() => {
    if (isAuthenticated && user?.role) {
      if (user.role === 'ADMIN') {
        navigate(ROUTES.ADMIN_DASHBOARD, { replace: true })
      } else if (user.role === 'SELLER') {
        navigate(ROUTES.SELLER_DASHBOARD, { replace: true })
      } else {
        navigate(ROUTES.CUSTOMER_DASHBOARD, { replace: true })
      }
    }
  }, [isAuthenticated, user, navigate])

  const initialMode = searchParams.get('mode') === 'signup' ? 'signup' : 'signin'
  const [mode, setMode] = useState(initialMode)

  useEffect(() => {
    const urlMode = searchParams.get('mode')
    if (urlMode === 'signup' || urlMode === 'signin') {
      setMode(urlMode)
    }
  }, [searchParams])

  const switchMode = (newMode) => {
    setMode(newMode)
    setSearchParams({ mode: newMode })
    setError(null)
    setSuccessMsg(null)
  }

  // Form State
  const [signInData, setSignInData] = useState({
    email: '',
    password: '',
  })

  const [signUpData, setSignUpData] = useState({
    firstName: '',
    lastName: '',
    email: '',
    phoneNumber: '',
    password: '',
    confirmPassword: '',
    agreeTerms: false,
  })

  const [showPassword, setShowPassword] = useState(false)
  const [showConfirmPassword, setShowConfirmPassword] = useState(false)
  const [loading, setLoading] = useState(false)
  const [loadingElapsed, setLoadingElapsed] = useState(0)
  const [error, setError] = useState(null)
  const [successMsg, setSuccessMsg] = useState(null)

  // Track elapsed loading seconds to provide user reassurance during cloud cold starts
  useEffect(() => {
    let timer
    if (loading) {
      setLoadingElapsed(0)
      timer = setInterval(() => {
        setLoadingElapsed((prev) => prev + 1)
      }, 1000)
    } else {
      setLoadingElapsed(0)
    }
    return () => clearInterval(timer)
  }, [loading])

  // Handle Sign In Submit
  const handleSignInSubmit = async (e) => {
    e.preventDefault()
    setError(null)

    if (!signInData.email || !signInData.password) {
      setError('Please provide both email and password.')
      return
    }

    try {
      setLoading(true)
      const authData = await authService.login({
        email: signInData.email,
        password: signInData.password,
        portalRole: 'CUSTOMER',
      })

      dispatch(
        login({
          token: authData.accessToken,
          user: authData.user,
          role: authData.user.role,
        })
      )

      const from = location.state?.from?.pathname
      if (from && !from.startsWith('/admin') && !from.startsWith('/seller') && from !== ROUTES.FORBIDDEN) {
        navigate(from, { replace: true })
      } else {
        navigate(ROUTES.CUSTOMER_DASHBOARD, { replace: true })
      }
    } catch (err) {
      setError(err.response?.data?.message || err.message || 'Failed to sign in. Please check your credentials.')
    } finally {
      setLoading(false)
    }
  }

  // Handle Sign Up Submit
  const handleSignUpSubmit = async (e) => {
    e.preventDefault()
    setError(null)

    if (!signUpData.firstName.trim() || !signUpData.lastName.trim()) {
      setError('Please provide both first and last name.')
      return
    }
    if (!signUpData.email.trim()) {
      setError('Please provide a valid email address.')
      return
    }
    if (!signUpData.phoneNumber.trim()) {
      setError('Please provide your phone number.')
      return
    }
    const cleanedPhone = signUpData.phoneNumber.replace(/\D/g, '')
    if (cleanedPhone.length !== 10) {
      setError('Phone number must be exactly 10 digits.')
      return
    }
    if (!signUpData.password || signUpData.password.length < 8) {
      setError('Password must be at least 8 characters long.')
      return
    }
    if (!/[A-Z]/.test(signUpData.password)) {
      setError('Password must contain at least one uppercase letter (A-Z).')
      return
    }
    if (!/[0-9]/.test(signUpData.password)) {
      setError('Password must contain at least one number (0-9).')
      return
    }
    if (!/[!@#$%^&*()_+\-=[\]{};':"\\|,.<>/?`~]/.test(signUpData.password)) {
      setError('Password must contain at least one special character (e.g. @, #, $, %).')
      return
    }
    if (signUpData.password !== signUpData.confirmPassword) {
      setError('Passwords do not match.')
      return
    }
    if (!signUpData.agreeTerms) {
      setError('Please accept the Terms of Service to proceed.')
      return
    }

    try {
      setLoading(true)
      const authData = await authService.register({
        firstName: signUpData.firstName.trim(),
        lastName: signUpData.lastName.trim(),
        email: signUpData.email.trim(),
        phoneNumber: signUpData.phoneNumber.trim(),
        password: signUpData.password,
        role: 'CUSTOMER',
      })

      dispatch(
        login({
          token: authData.accessToken,
          user: authData.user,
          role: authData.user.role,
        })
      )

      navigate(ROUTES.CUSTOMER_DASHBOARD, { replace: true })
    } catch (err) {
      setError(err.response?.data?.message || err.message || 'Failed to create customer account. Email may already be registered.')
    } finally {
      setLoading(false)
    }
  }

  // Handle Google Credential Callback
  const handleGoogleCredential = async (credential) => {
    setError(null)
    try {
      setLoading(true)
      const authData = await authService.googleAuth({
        credential,
        portalRole: 'CUSTOMER',
      })

      dispatch(
        login({
          token: authData.accessToken,
          user: authData.user,
          role: authData.user.role,
        })
      )

      // Strict role-based redirection from backend source of truth
      const userRole = authData.user?.role
      if (userRole === 'ADMIN') {
        navigate(ROUTES.ADMIN_DASHBOARD, { replace: true })
      } else if (userRole === 'SELLER') {
        navigate(ROUTES.SELLER_DASHBOARD, { replace: true })
      } else {
        const from = location.state?.from?.pathname
        if (from && !from.startsWith('/admin') && !from.startsWith('/seller') && from !== ROUTES.FORBIDDEN) {
          navigate(from, { replace: true })
        } else {
          navigate(ROUTES.CUSTOMER_DASHBOARD, { replace: true })
        }
      }
    } catch (err) {
      setError(err.message || err.response?.data?.message || 'Google sign-in failed. Please try again.')
    } finally {
      setLoading(false)
    }
  }

  return (
    <div
      className="customer-auth-page"
      style={{
        minHeight: '100vh',
        backgroundColor: 'var(--color-bg)',
        color: 'var(--color-text-primary)',
        display: 'flex',
        flexDirection: 'column',
        position: 'relative',
        overflowX: 'hidden',
      }}
    >
      <AuthAnimatedBackground />

      {/* Top Navigation */}
      <header
        style={{
          width: '100%',
          maxWidth: '1200px',
          margin: '0 auto',
          padding: '1.25rem 1.25rem',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between',
          flexWrap: 'wrap',
          gap: '0.75rem',
          position: 'relative',
          zIndex: 10,
        }}
      >
        <BrandLogo size="lg" to="/" ariaLabel="Shopivo Home" />
        <div style={{ display: 'flex', alignItems: 'center', gap: '1rem' }}>
          <ThemeToggle />
          <Link
            to={ROUTES.PORTAL_SELECTION}
            style={{
              display: 'flex',
              alignItems: 'center',
              gap: '0.4rem',
              fontSize: '0.875rem',
              fontWeight: 500,
              color: 'var(--color-text-secondary)',
              textDecoration: 'none',
              padding: '0.5rem 0.875rem',
              borderRadius: '8px',
              border: '1px solid var(--color-border)',
              backgroundColor: 'var(--color-surface)',
              transition: 'all 0.15s ease',
            }}
            onMouseEnter={(e) => {
              e.currentTarget.style.color = 'var(--color-primary)'
              e.currentTarget.style.borderColor = 'var(--color-primary)'
            }}
            onMouseLeave={(e) => {
              e.currentTarget.style.color = 'var(--color-text-secondary)'
              e.currentTarget.style.borderColor = 'var(--color-border)'
            }}
          >
            <ArrowLeft size={15} />
            <span>Switch Portal</span>
          </Link>
        </div>
      </header>

      {/* Main Container */}
      <main
        style={{
          flex: 1,
          display: 'flex',
          flexDirection: 'column',
          alignItems: 'center',
          justifyContent: 'center',
          padding: '1.5rem 1rem 3rem',
          position: 'relative',
          zIndex: 10,
        }}
      >
        <div
          style={{
            width: '100%',
            maxWidth: '460px',
            backgroundColor: 'var(--color-surface)',
            border: '1px solid var(--color-border)',
            borderRadius: '16px',
            padding: '2.25rem 2rem',
            boxShadow: '0 8px 30px -4px rgba(0, 0, 0, 0.45)',
          }}
        >
          {/* Header Badge */}
          <div style={{ textAlign: 'center', marginBottom: '1.75rem' }}>
            <div
              style={{
                width: '48px',
                height: '48px',
                borderRadius: '12px',
                backgroundColor: 'var(--color-primary-subtle)',
                border: '1px solid rgba(15, 143, 107, 0.25)',
                display: 'inline-flex',
                alignItems: 'center',
                justifyContent: 'center',
                color: 'var(--color-primary)',
                marginBottom: '0.75rem',
              }}
            >
              <ShoppingBag size={24} strokeWidth={2.2} />
            </div>

            <h1
              style={{
                fontSize: '1.5rem',
                fontWeight: 700,
                color: 'var(--color-text-primary)',
                letterSpacing: '-0.02em',
                marginBottom: '0.25rem',
              }}
            >
              Customer Portal
            </h1>
            <p style={{ fontSize: '0.875rem', color: 'var(--color-text-secondary)' }}>
              {mode === 'signin'
                ? 'Sign in to access your orders, cart and recommendations.'
                : 'Create an account to start shopping and tracking your orders.'}
            </p>
          </div>

          {/* Mode Switcher Tabs */}
          <div
            style={{
              display: 'flex',
              backgroundColor: 'var(--color-bg)',
              border: '1px solid var(--color-border)',
              borderRadius: '10px',
              padding: '3px',
              marginBottom: '1.75rem',
            }}
          >
            <button
              type="button"
              onClick={() => switchMode('signin')}
              style={{
                flex: 1,
                padding: '0.625rem 0.5rem',
                borderRadius: '8px',
                fontSize: '0.875rem',
                fontWeight: 600,
                cursor: 'pointer',
                border: 'none',
                transition: 'all 0.2s ease',
                backgroundColor: mode === 'signin' ? 'var(--color-primary)' : 'transparent',
                color: mode === 'signin' ? '#FFFFFF' : 'var(--color-text-secondary)',
              }}
            >
              Sign In
            </button>
            <button
              type="button"
              onClick={() => switchMode('signup')}
              style={{
                flex: 1,
                padding: '0.625rem 0.5rem',
                borderRadius: '8px',
                fontSize: '0.875rem',
                fontWeight: 600,
                cursor: 'pointer',
                border: 'none',
                transition: 'all 0.2s ease',
                backgroundColor: mode === 'signup' ? 'var(--color-primary)' : 'transparent',
                color: mode === 'signup' ? '#FFFFFF' : 'var(--color-text-secondary)',
              }}
            >
              Create Account
            </button>
          </div>

          {/* Error Banner */}
          {error && (
            <div
              style={{
                display: 'flex',
                flexDirection: 'column',
                gap: '0.625rem',
                padding: '0.75rem 1rem',
                borderRadius: '8px',
                backgroundColor: 'rgba(239, 68, 68, 0.1)',
                border: '1px solid rgba(239, 68, 68, 0.3)',
                color: '#f87171',
                fontSize: '0.85rem',
                marginBottom: '1.25rem',
              }}
            >
              <div style={{ display: 'flex', alignItems: 'flex-start', gap: '0.625rem' }}>
                <AlertCircle size={16} style={{ flexShrink: 0, marginTop: '2px' }} />
                <span>{error}</span>
              </div>
              {(error.includes('standby') || error.includes('longer than expected') || error.includes('Cannot reach') || error.includes('spinning up') || error.includes('network connection')) && (
                <div style={{ marginTop: '0.35rem' }}>
                  <button
                    type="button"
                    onClick={async () => {
                      setError(null)
                      setSuccessMsg('Pinging backend server to wake it up...')
                      try {
                        await authService.checkHealth()
                        setSuccessMsg('Server is online and ready! Please click Sign In again.')
                      } catch {
                        setSuccessMsg(null)
                        setError('Server is still initializing. Please wait about 15–20 seconds and click Retry Connection.')
                      }
                    }}
                    className="btn"
                    style={{
                      width: '100%',
                      fontSize: '0.8125rem',
                      padding: '0.45rem 0.85rem',
                      backgroundColor: 'rgba(239, 68, 68, 0.15)',
                      border: '1px solid rgba(239, 68, 68, 0.4)',
                      color: '#f87171',
                      borderRadius: '6px',
                      cursor: 'pointer',
                      fontWeight: '600',
                    }}
                  >
                    Retry Connection
                  </button>
                </div>
              )}
              {error.includes('registered with Google') && (
                <div style={{ marginTop: '0.25rem' }}>
                  <button
                    type="button"
                    onClick={() => {
                      const btn = document.querySelector('.google-sign-in-btn') || document.querySelector('#google-signin-wrapper')
                      if (btn) btn.scrollIntoView({ behavior: 'smooth', block: 'center' })
                    }}
                    className="btn btn-primary"
                    style={{
                      width: '100%',
                      fontSize: '0.8125rem',
                      padding: '0.45rem 0.85rem',
                      backgroundColor: 'var(--color-primary)',
                      color: '#FFFFFF',
                      fontWeight: '700',
                    }}
                  >
                    Continue with Google Sign-In
                  </button>
                </div>
              )}
            </div>
          )}

          {/* Google Sign-In Button */}
          <div style={{ marginBottom: '1.5rem' }}>
            <GoogleSignInButton
              portalRole="CUSTOMER"
              buttonText={mode === 'signin' ? 'Sign in with Google' : 'Sign up with Google'}
              onCredentialReceived={handleGoogleCredential}
              onError={setError}
              disabled={loading}
            />
          </div>

          {/* Divider */}
          <div
            style={{
              display: 'flex',
              alignItems: 'center',
              gap: '0.75rem',
              marginBottom: '1.5rem',
              color: 'var(--color-text-muted)',
              fontSize: '0.75rem',
              textTransform: 'uppercase',
              letterSpacing: '0.05em',
            }}
          >
            <div style={{ flex: 1, height: '1px', backgroundColor: 'var(--color-border)' }} />
            <span>or continue with email</span>
            <div style={{ flex: 1, height: '1px', backgroundColor: 'var(--color-border)' }} />
          </div>

          {/* Sign In Form */}
          {mode === 'signin' ? (
            <form onSubmit={handleSignInSubmit}>
              <div style={{ marginBottom: '1.125rem' }}>
                <label
                  htmlFor="customer-email"
                  style={{
                    display: 'block',
                    fontSize: '0.8125rem',
                    fontWeight: 600,
                    marginBottom: '0.4rem',
                    color: 'var(--color-text-primary)',
                  }}
                >
                  Email Address
                </label>
                <div style={{ position: 'relative' }}>
                  <Mail
                    size={16}
                    style={{
                      position: 'absolute',
                      left: '0.875rem',
                      top: '50%',
                      transform: 'translateY(-50%)',
                      color: 'var(--color-text-muted)',
                    }}
                  />
                  <input
                    id="customer-email"
                    type="email"
                    required
                    value={signInData.email}
                    onChange={(e) => setSignInData({ ...signInData, email: e.target.value })}
                    placeholder="you@example.com"
                    style={{
                      width: '100%',
                      padding: '0.75rem 0.875rem 0.75rem 2.5rem',
                      borderRadius: '8px',
                      border: '1px solid var(--color-border)',
                      backgroundColor: 'var(--color-bg)',
                      color: 'var(--color-text-primary)',
                      fontSize: '0.875rem',
                      outline: 'none',
                      transition: 'border-color 0.15s ease',
                    }}
                    onFocus={(e) => (e.target.style.borderColor = 'var(--color-primary)')}
                    onBlur={(e) => (e.target.style.borderColor = 'var(--color-border)')}
                  />
                </div>
              </div>

              <div style={{ marginBottom: '1.25rem' }}>
                <div
                  style={{
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'space-between',
                    marginBottom: '0.4rem',
                  }}
                >
                  <label
                    htmlFor="customer-password"
                    style={{
                      fontSize: '0.8125rem',
                      fontWeight: 600,
                      color: 'var(--color-text-primary)',
                    }}
                  >
                    Password
                  </label>
                  <Link
                    to={`${ROUTES.FORGOT_PASSWORD}?portal=CUSTOMER`}
                    style={{
                      fontSize: '0.75rem',
                      color: 'var(--color-primary)',
                      textDecoration: 'none',
                      fontWeight: 500,
                    }}
                  >
                    Forgot password?
                  </Link>
                </div>
                <div style={{ position: 'relative' }}>
                  <Lock
                    size={16}
                    style={{
                      position: 'absolute',
                      left: '0.875rem',
                      top: '50%',
                      transform: 'translateY(-50%)',
                      color: 'var(--color-text-muted)',
                    }}
                  />
                  <input
                    id="customer-password"
                    type={showPassword ? 'text' : 'password'}
                    required
                    value={signInData.password}
                    onChange={(e) => setSignInData({ ...signInData, password: e.target.value })}
                    placeholder="••••••••"
                    style={{
                      width: '100%',
                      padding: '0.75rem 2.5rem 0.75rem 2.5rem',
                      borderRadius: '8px',
                      border: '1px solid var(--color-border)',
                      backgroundColor: 'var(--color-bg)',
                      color: 'var(--color-text-primary)',
                      fontSize: '0.875rem',
                      outline: 'none',
                      transition: 'border-color 0.15s ease',
                    }}
                    onFocus={(e) => (e.target.style.borderColor = 'var(--color-primary)')}
                    onBlur={(e) => (e.target.style.borderColor = 'var(--color-border)')}
                  />
                  <button
                    type="button"
                    onClick={() => setShowPassword(!showPassword)}
                    style={{
                      position: 'absolute',
                      right: '0.875rem',
                      top: '50%',
                      transform: 'translateY(-50%)',
                      background: 'none',
                      border: 'none',
                      cursor: 'pointer',
                      color: 'var(--color-text-muted)',
                      padding: 0,
                    }}
                  >
                    {showPassword ? <EyeOff size={16} /> : <Eye size={16} />}
                  </button>
                </div>
              </div>

              {/* Submit Button */}
              <button
                type="submit"
                disabled={loading}
                style={{
                  width: '100%',
                  padding: '0.8125rem',
                  borderRadius: '10px',
                  backgroundColor: 'var(--color-primary)',
                  color: '#FFFFFF',
                  fontWeight: 700,
                  fontSize: '0.875rem',
                  letterSpacing: '0.03em',
                  border: 'none',
                  cursor: loading ? 'not-allowed' : 'pointer',
                  opacity: loading ? 0.7 : 1,
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  gap: '0.5rem',
                  boxShadow: '0 2px 10px rgba(15, 143, 107, 0.25)',
                  transition: 'background-color 0.15s ease',
                }}
                onMouseEnter={(e) => !loading && (e.target.style.backgroundColor = 'var(--color-primary-hover, #0B7A5B)')}
                onMouseLeave={(e) => !loading && (e.target.style.backgroundColor = 'var(--color-primary)')}
              >
                {loading ? <Loader2 size={18} className="spin" /> : null}
                <span>
                  {loading
                    ? loadingElapsed >= 4
                      ? `Connecting (${loadingElapsed}s)... Waking up server`
                      : 'Signing In...'
                    : 'Sign In as Customer'}
                </span>
              </button>
              {loading && loadingElapsed >= 5 && (
                <div style={{ marginTop: '0.5rem', textAlign: 'center', fontSize: '0.785rem', color: 'var(--color-text-secondary)', lineHeight: 1.4 }}>
                  Cloud servers may take up to 60 seconds to wake from standby on first request. Please keep this tab open.
                </div>
              )}
            </form>
          ) : (
            /* Sign Up Form */
            <form onSubmit={handleSignUpSubmit}>
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0.75rem', marginBottom: '1.125rem' }}>
                <div>
                  <label
                    htmlFor="customer-fname"
                    style={{
                      display: 'block',
                      fontSize: '0.8125rem',
                      fontWeight: 600,
                      marginBottom: '0.4rem',
                      color: 'var(--color-text-primary)',
                    }}
                  >
                    First Name
                  </label>
                  <input
                    id="customer-fname"
                    type="text"
                    required
                    value={signUpData.firstName}
                    onChange={(e) => setSignUpData({ ...signUpData, firstName: e.target.value })}
                    placeholder="Ravi"
                    style={{
                      width: '100%',
                      padding: '0.75rem 0.875rem',
                      borderRadius: '8px',
                      border: '1px solid var(--color-border)',
                      backgroundColor: 'var(--color-bg)',
                      color: 'var(--color-text-primary)',
                      fontSize: '0.875rem',
                      outline: 'none',
                    }}
                    onFocus={(e) => (e.target.style.borderColor = 'var(--color-primary)')}
                    onBlur={(e) => (e.target.style.borderColor = 'var(--color-border)')}
                  />
                </div>
                <div>
                  <label
                    htmlFor="customer-lname"
                    style={{
                      display: 'block',
                      fontSize: '0.8125rem',
                      fontWeight: 600,
                      marginBottom: '0.4rem',
                      color: 'var(--color-text-primary)',
                    }}
                  >
                    Last Name
                  </label>
                  <input
                    id="customer-lname"
                    type="text"
                    required
                    value={signUpData.lastName}
                    onChange={(e) => setSignUpData({ ...signUpData, lastName: e.target.value })}
                    placeholder="Kumar"
                    style={{
                      width: '100%',
                      padding: '0.75rem 0.875rem',
                      borderRadius: '8px',
                      border: '1px solid var(--color-border)',
                      backgroundColor: 'var(--color-bg)',
                      color: 'var(--color-text-primary)',
                      fontSize: '0.875rem',
                      outline: 'none',
                    }}
                    onFocus={(e) => (e.target.style.borderColor = 'var(--color-primary)')}
                    onBlur={(e) => (e.target.style.borderColor = 'var(--color-border)')}
                  />
                </div>
              </div>

              <div style={{ marginBottom: '1.125rem' }}>
                <label
                  htmlFor="customer-signup-email"
                  style={{
                    display: 'block',
                    fontSize: '0.8125rem',
                    fontWeight: 600,
                    marginBottom: '0.4rem',
                    color: 'var(--color-text-primary)',
                  }}
                >
                  Email Address
                </label>
                <div style={{ position: 'relative' }}>
                  <Mail
                    size={16}
                    style={{
                      position: 'absolute',
                      left: '0.875rem',
                      top: '50%',
                      transform: 'translateY(-50%)',
                      color: 'var(--color-text-muted)',
                    }}
                  />
                  <input
                    id="customer-signup-email"
                    type="email"
                    required
                    value={signUpData.email}
                    onChange={(e) => setSignUpData({ ...signUpData, email: e.target.value })}
                    placeholder="you@example.com"
                    style={{
                      width: '100%',
                      padding: '0.75rem 0.875rem 0.75rem 2.5rem',
                      borderRadius: '8px',
                      border: '1px solid var(--color-border)',
                      backgroundColor: 'var(--color-bg)',
                      color: 'var(--color-text-primary)',
                      fontSize: '0.875rem',
                      outline: 'none',
                    }}
                    onFocus={(e) => (e.target.style.borderColor = 'var(--color-primary)')}
                    onBlur={(e) => (e.target.style.borderColor = 'var(--color-border)')}
                  />
                </div>
              </div>

              {/* Phone Number Field */}
              <div style={{ marginBottom: '1.125rem' }}>
                <label
                  htmlFor="customer-signup-phone"
                  style={{
                    display: 'block',
                    fontSize: '0.8125rem',
                    fontWeight: 600,
                    marginBottom: '0.4rem',
                    color: 'var(--color-text-primary)',
                  }}
                >
                  Phone Number (10 digits)
                </label>
                <div style={{ position: 'relative' }}>
                  <Phone
                    size={16}
                    style={{
                      position: 'absolute',
                      left: '0.875rem',
                      top: '50%',
                      transform: 'translateY(-50%)',
                      color: 'var(--color-text-muted)',
                    }}
                  />
                  <input
                    id="customer-signup-phone"
                    type="tel"
                    inputMode="numeric"
                    maxLength={10}
                    required
                    value={signUpData.phoneNumber}
                    onChange={(e) => setSignUpData({ ...signUpData, phoneNumber: e.target.value.replace(/\D/g, '').slice(0, 10) })}
                    placeholder="9876543210"
                    style={{
                      width: '100%',
                      padding: '0.75rem 0.875rem 0.75rem 2.5rem',
                      borderRadius: '8px',
                      border: '1px solid var(--color-border)',
                      backgroundColor: 'var(--color-bg)',
                      color: 'var(--color-text-primary)',
                      fontSize: '0.875rem',
                      outline: 'none',
                    }}
                    onFocus={(e) => (e.target.style.borderColor = 'var(--color-primary)')}
                    onBlur={(e) => (e.target.style.borderColor = 'var(--color-border)')}
                  />
                </div>
              </div>

              <div style={{ marginBottom: '1.125rem' }}>
                <label
                  htmlFor="customer-signup-password"
                  style={{
                    display: 'block',
                    fontSize: '0.8125rem',
                    fontWeight: 600,
                    marginBottom: '0.4rem',
                    color: 'var(--color-text-primary)',
                  }}
                >
                  Password
                </label>
                <div style={{ position: 'relative' }}>
                  <Lock
                    size={16}
                    style={{
                      position: 'absolute',
                      left: '0.875rem',
                      top: '50%',
                      transform: 'translateY(-50%)',
                      color: 'var(--color-text-muted)',
                    }}
                  />
                  <input
                    id="customer-signup-password"
                    type={showPassword ? 'text' : 'password'}
                    required
                    value={signUpData.password}
                    onChange={(e) => setSignUpData({ ...signUpData, password: e.target.value })}
                    placeholder="••••••••"
                    style={{
                      width: '100%',
                      padding: '0.75rem 2.5rem 0.75rem 2.5rem',
                      borderRadius: '8px',
                      border: '1px solid var(--color-border)',
                      backgroundColor: 'var(--color-bg)',
                      color: 'var(--color-text-primary)',
                      fontSize: '0.875rem',
                      outline: 'none',
                    }}
                    onFocus={(e) => (e.target.style.borderColor = 'var(--color-primary)')}
                    onBlur={(e) => (e.target.style.borderColor = 'var(--color-border)')}
                  />
                  <button
                    type="button"
                    onClick={() => setShowPassword(!showPassword)}
                    style={{
                      position: 'absolute',
                      right: '0.875rem',
                      top: '50%',
                      transform: 'translateY(-50%)',
                      background: 'none',
                      border: 'none',
                      cursor: 'pointer',
                      color: 'var(--color-text-muted)',
                      padding: 0,
                    }}
                  >
                    {showPassword ? <EyeOff size={16} /> : <Eye size={16} />}
                  </button>
                </div>

                {/* Password Criteria Checklist */}
                <div
                  style={{
                    marginTop: '0.5rem',
                    display: 'grid',
                    gridTemplateColumns: '1fr 1fr',
                    gap: '0.35rem 0.5rem',
                    fontSize: '0.72rem',
                    fontFamily: 'var(--font-sans)',
                  }}
                >
                  <div
                    style={{
                      display: 'flex',
                      alignItems: 'center',
                      gap: '0.3rem',
                      color: signUpData.password.length >= 8 ? '#00C982' : 'var(--color-text-muted)',
                      transition: 'color 0.15s ease',
                    }}
                  >
                    <Check size={12} strokeWidth={signUpData.password.length >= 8 ? 3 : 2} />
                    <span>8+ characters</span>
                  </div>
                  <div
                    style={{
                      display: 'flex',
                      alignItems: 'center',
                      gap: '0.3rem',
                      color: /[A-Z]/.test(signUpData.password) ? '#00C982' : 'var(--color-text-muted)',
                      transition: 'color 0.15s ease',
                    }}
                  >
                    <Check size={12} strokeWidth={/[A-Z]/.test(signUpData.password) ? 3 : 2} />
                    <span>1 uppercase (A-Z)</span>
                  </div>
                  <div
                    style={{
                      display: 'flex',
                      alignItems: 'center',
                      gap: '0.3rem',
                      color: /[0-9]/.test(signUpData.password) ? '#00C982' : 'var(--color-text-muted)',
                      transition: 'color 0.15s ease',
                    }}
                  >
                    <Check size={12} strokeWidth={/[0-9]/.test(signUpData.password) ? 3 : 2} />
                    <span>1 number (0-9)</span>
                  </div>
                  <div
                    style={{
                      display: 'flex',
                      alignItems: 'center',
                      gap: '0.3rem',
                      color: /[!@#$%^&*()_+\-=[\]{};':"\\|,.<>/?`~]/.test(signUpData.password) ? '#00C982' : 'var(--color-text-muted)',
                      transition: 'color 0.15s ease',
                    }}
                  >
                    <Check size={12} strokeWidth={/[!@#$%^&*()_+\-=[\]{};':"\\|,.<>/?`~]/.test(signUpData.password) ? 3 : 2} />
                    <span>1 special (@, #, $, etc.)</span>
                  </div>
                </div>
              </div>

              <div style={{ marginBottom: '1.25rem' }}>
                <label
                  htmlFor="customer-signup-confirm-password"
                  style={{
                    display: 'block',
                    fontSize: '0.8125rem',
                    fontWeight: 600,
                    marginBottom: '0.4rem',
                    color: 'var(--color-text-primary)',
                  }}
                >
                  Confirm Password
                </label>
                <div style={{ position: 'relative' }}>
                  <Lock
                    size={16}
                    style={{
                      position: 'absolute',
                      left: '0.875rem',
                      top: '50%',
                      transform: 'translateY(-50%)',
                      color: 'var(--color-text-muted)',
                    }}
                  />
                  <input
                    id="customer-signup-confirm-password"
                    type={showConfirmPassword ? 'text' : 'password'}
                    required
                    value={signUpData.confirmPassword}
                    onChange={(e) => setSignUpData({ ...signUpData, confirmPassword: e.target.value })}
                    placeholder="••••••••"
                    style={{
                      width: '100%',
                      padding: '0.75rem 2.5rem 0.75rem 2.5rem',
                      borderRadius: '8px',
                      border: '1px solid var(--color-border)',
                      backgroundColor: 'var(--color-bg)',
                      color: 'var(--color-text-primary)',
                      fontSize: '0.875rem',
                      outline: 'none',
                    }}
                    onFocus={(e) => (e.target.style.borderColor = 'var(--color-primary)')}
                    onBlur={(e) => (e.target.style.borderColor = 'var(--color-border)')}
                  />
                  <button
                    type="button"
                    onClick={() => setShowConfirmPassword(!showConfirmPassword)}
                    style={{
                      position: 'absolute',
                      right: '0.875rem',
                      top: '50%',
                      transform: 'translateY(-50%)',
                      background: 'none',
                      border: 'none',
                      cursor: 'pointer',
                      color: 'var(--color-text-muted)',
                      padding: 0,
                    }}
                  >
                    {showConfirmPassword ? <EyeOff size={16} /> : <Eye size={16} />}
                  </button>
                </div>
              </div>

              {/* Terms Checkbox */}
              <div style={{ display: 'flex', alignItems: 'flex-start', gap: '0.5rem', marginBottom: '1.5rem' }}>
                <input
                  id="agreeTerms"
                  type="checkbox"
                  checked={signUpData.agreeTerms}
                  onChange={(e) => setSignUpData({ ...signUpData, agreeTerms: e.target.checked })}
                  style={{ accentColor: 'var(--color-primary)', marginTop: '3px' }}
                />
                <label htmlFor="agreeTerms" style={{ fontSize: '0.75rem', color: 'var(--color-text-secondary)', lineHeight: 1.4 }}>
                  I agree to SHOPIVO's Terms of Service and Privacy Policy.
                </label>
              </div>

              {/* Submit Button */}
              <button
                type="submit"
                disabled={loading}
                style={{
                  width: '100%',
                  padding: '0.8125rem',
                  borderRadius: '10px',
                  backgroundColor: 'var(--color-primary)',
                  color: '#FFFFFF',
                  fontWeight: 700,
                  fontSize: '0.875rem',
                  letterSpacing: '0.03em',
                  border: 'none',
                  cursor: loading ? 'not-allowed' : 'pointer',
                  opacity: loading ? 0.7 : 1,
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  gap: '0.5rem',
                  boxShadow: '0 2px 10px rgba(15, 143, 107, 0.25)',
                  transition: 'background-color 0.15s ease',
                }}
                onMouseEnter={(e) => !loading && (e.target.style.backgroundColor = 'var(--color-primary-hover, #0B7A5B)')}
                onMouseLeave={(e) => !loading && (e.target.style.backgroundColor = 'var(--color-primary)')}
              >
                {loading ? <Loader2 size={18} className="spin" /> : null}
                <span>
                  {loading
                    ? loadingElapsed >= 4
                      ? `Creating Account (${loadingElapsed}s)... Waking up server`
                      : 'Creating Account...'
                    : 'Create Customer Account'}
                </span>
              </button>
              {loading && loadingElapsed >= 5 && (
                <div style={{ marginTop: '0.5rem', textAlign: 'center', fontSize: '0.785rem', color: 'var(--color-text-secondary)', lineHeight: 1.4 }}>
                  Cloud servers may take up to 60 seconds to wake from standby on first request. Please keep this tab open.
                </div>
              )}
            </form>
          )}

          {/* Quick Switch Link at Bottom */}
          <div
            style={{
              marginTop: '1.75rem',
              textAlign: 'center',
              fontSize: '0.8125rem',
              color: 'var(--color-text-secondary)',
            }}
          >
            {mode === 'signin' ? (
              <span>
                New customer?{' '}
                <button
                  type="button"
                  onClick={() => switchMode('signup')}
                  style={{
                    background: 'none',
                    border: 'none',
                    padding: 0,
                    color: 'var(--color-primary)',
                    fontWeight: 600,
                    cursor: 'pointer',
                  }}
                >
                  Create your account
                </button>
              </span>
            ) : (
              <span>
                Already have an account?{' '}
                <button
                  type="button"
                  onClick={() => switchMode('signin')}
                  style={{
                    background: 'none',
                    border: 'none',
                    padding: 0,
                    color: 'var(--color-primary)',
                    fontWeight: 600,
                    cursor: 'pointer',
                  }}
                >
                  Sign in here
                </button>
              </span>
            )}
          </div>
        </div>
      </main>
    </div>
  )
}
