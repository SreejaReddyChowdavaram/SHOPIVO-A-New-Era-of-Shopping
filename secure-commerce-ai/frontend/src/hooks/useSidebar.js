/**
 * useSidebar — open/closed state of the admin and seller menu.
 *
 * Wide screens: the menu sits beside the page and its collapsed state is remembered.
 * Phones and tablets: the menu is a drawer over the page, closed until asked for and
 * closed again by choosing a page, pressing Escape or tapping outside.
 */

import { useCallback, useEffect, useState, useSyncExternalStore } from 'react'
import { useLocation } from 'react-router-dom'

// Keep in step with the 1024px breakpoint in index.css.
const DRAWER_QUERY = '(max-width: 1024px)'

const subscribe = (onChange) => {
  const query = window.matchMedia(DRAWER_QUERY)
  query.addEventListener('change', onChange)
  return () => query.removeEventListener('change', onChange)
}
const matchesDrawer = () => window.matchMedia(DRAWER_QUERY).matches

export const useSidebar = (storageKey) => {
  const { pathname } = useLocation()
  const isDrawer = useSyncExternalStore(subscribe, matchesDrawer)
  const [drawerOpenOn, setDrawerOpenOn] = useState(null)
  const [isPinnedCollapsed, setIsPinnedCollapsed] = useState(() => {
    try {
      return localStorage.getItem(storageKey) === 'true'
    } catch {
      return false
    }
  })

  const isCollapsed = isDrawer ? drawerOpenOn !== pathname : isPinnedCollapsed
  const close = useCallback(() => setDrawerOpenOn(null), [])

  const toggle = () => {
    if (isDrawer) {
      setDrawerOpenOn(isCollapsed ? pathname : null)
      return
    }
    setIsPinnedCollapsed(!isPinnedCollapsed)
    try {
      localStorage.setItem(storageKey, String(!isPinnedCollapsed))
    } catch {
      // Private browsing can refuse storage; the menu still works for this visit.
    }
  }

  const isDrawerOpen = isDrawer && !isCollapsed
  useEffect(() => {
    if (!isDrawerOpen) return undefined
    const onKeyDown = (e) => {
      if (e.key === 'Escape') close()
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [isDrawerOpen, close])

  return { isCollapsed, isDrawer, toggle, close }
}
