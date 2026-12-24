/**
 * recommendationService.js — Explainable Recommendation API calls
 */

import api from './api'

export const getPersonalizedRecommendations = async (limit = 8) => {
  const res = await api.get('/recommendations/personalized', { params: { limit } })
  return res.data.data
}

export const getTrendingProducts = async (limit = 8) => {
  const res = await api.get('/recommendations/trending', { params: { limit } })
  return res.data.data
}

export const getPopularProducts = async (categoryId = null, limit = 8) => {
  const params = { limit }
  if (categoryId) params.categoryId = categoryId
  const res = await api.get('/recommendations/popular', { params })
  return res.data.data
}

export const getSimilarProducts = async (productId, limit = 6) => {
  const res = await api.get(`/recommendations/similar/${productId}`, { params: { limit } })
  return res.data.data
}

export const getFrequentlyBoughtTogether = async (productIds, limit = 4) => {
  if (!productIds || productIds.length === 0) return []
  const res = await api.get('/recommendations/frequently-bought-together', {
    params: { productIds: productIds.join(','), limit },
  })
  return res.data.data
}

export const getRecentlyViewed = async (clientProductIds = [], limit = 8) => {
  const params = { limit }
  if (clientProductIds && clientProductIds.length > 0) {
    params.clientProductIds = clientProductIds.join(',')
  }
  const res = await api.get('/recommendations/recently-viewed', { params })
  return res.data.data
}

export const trackInteraction = async (recommendationType, productId, interactionType) => {
  try {
    await api.post('/recommendations/track', {
      recommendationType,
      productId,
      interactionType,
    })
  } catch {
    // Non-blocking telemetry
  }
}
