import api from './api'

/**
 * inventoryService.js — Advanced Inventory Management & Audit Trail API calls
 */

export const getSellerInventoryHistory = async (params = {}) => {
  const res = await api.get('/seller/inventory/history', { params })
  return res.data.data
}

export const getProductInventoryHistory = async (productId, params = {}) => {
  const res = await api.get(`/seller/inventory/${productId}/history`, { params })
  return res.data.data
}

export const batchUpdateStock = async (items) => {
  const res = await api.post('/seller/inventory/batch-update', { items })
  return res.data.data
}

export const adjustSellerStock = async (productId, newQuantity, reason) => {
  const res = await api.patch(`/seller/inventory/${productId}`, {
    newQuantity,
    reason
  })
  return res.data.data
}

export const getAdminInventoryHistory = async (params = {}) => {
  const res = await api.get('/admin/inventory/history', { params })
  return res.data.data
}

export const getAdminProductInventoryHistory = async (productId, params = {}) => {
  const res = await api.get(`/admin/inventory/${productId}/history`, { params })
  return res.data.data
}

export const adjustAdminStock = async (productId, newQuantity, reason) => {
  const res = await api.patch(`/admin/inventory/${productId}`, {
    newQuantity,
    reason
  })
  return res.data.data
}
