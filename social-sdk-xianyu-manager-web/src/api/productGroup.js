import api from './request'

// ===== 商品分组 + 分组级回复/Agent 绑定 =====

export function listProductGroups(accountId) {
  return api.get('/product-groups', { params: { accountId } })
}

export function saveProductGroup(data) {
  return api.post('/product-groups', data)
}

export function deleteProductGroup(id) {
  return api.delete(`/product-groups/${id}`)
}

export function clearProductGroupField(id, field) {
  return api.delete(`/product-groups/${id}/${field}`)
}

export function assignProducts(data) {
  return api.post('/product-groups/assign', data)
}
