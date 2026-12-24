import api from './api'

/**
 * Admin-only Synthetic Fraud Network Intelligence API client.
 * Explicitly serves SYNTHETIC_DEMO data with zero production ML inference.
 */

export const getFraudNetworkSummary = async () => {
  const res = await api.get('/admin/fraud-network/summary')
  return res.data.data
}

export const getFraudNetworkGraph = async (params = {}) => {
  const res = await api.get('/admin/fraud-network/graph', { params })
  return res.data.data
}

export const searchFraudNetworkEntities = async (q) => {
  const res = await api.get('/admin/fraud-network/search', { params: { q } })
  return res.data.data
}

export const getFraudNetworkEntityDetails = async (entityId) => {
  const res = await api.get(`/admin/fraud-network/entities/${encodeURIComponent(entityId)}`)
  return res.data.data
}

export const expandFraudNetworkNeighbors = async (entityId, depth = 1) => {
  const res = await api.get(`/admin/fraud-network/entities/${encodeURIComponent(entityId)}/neighbors`, {
    params: { depth },
  })
  return res.data.data
}

export const listFraudNetworkInvestigations = async () => {
  const res = await api.get('/admin/fraud-network/investigations')
  return res.data.data
}

export const createFraudNetworkInvestigation = async (payload) => {
  const res = await api.post('/admin/fraud-network/investigations', payload)
  return res.data.data
}

export const updateFraudNetworkInvestigationStatus = async (id, status) => {
  const res = await api.patch(`/admin/fraud-network/investigations/${encodeURIComponent(id)}/status`, {
    status,
  })
  return res.data.data
}

export const addFraudNetworkInvestigationNote = async (id, content) => {
  const res = await api.post(`/admin/fraud-network/investigations/${encodeURIComponent(id)}/notes`, {
    content,
  })
  return res.data.data
}

export const getFraudNetworkClusters = async () => {
  const res = await api.get('/admin/fraud-network/clusters')
  return res.data.data
}

export const getFraudNetworkAnalytics = async () => {
  const res = await api.get('/admin/fraud-network/analytics')
  return res.data.data
}

export const findFraudNetworkPath = async (source, target, mode = 'UNDIRECTED') => {
  const res = await api.get('/admin/fraud-network/path', { params: { source, target, mode } })
  return res.data.data
}

export const addFraudNetworkTimelineEvent = async (id, payload) => {
  const res = await api.post(`/admin/fraud-network/investigations/${encodeURIComponent(id)}/timeline`, payload)
  return res.data.data
}
