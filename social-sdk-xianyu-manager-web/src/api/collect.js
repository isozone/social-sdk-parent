import api from './request'

// ===== 收藏列表 =====
export function listCollects(params) {
  return api.get('/collect', { params })
}

// ===== 添加收藏 =====
export function addCollect(data) {
  return api.post('/collect', data)
}

// ===== 移除收藏 =====
export function removeCollect(id) {
  return api.delete(`/collect/${id}`)
}

// ===== 同步闲鱼收藏列表 =====
export function syncCollects(accountId) {
  return api.post('/collect/sync', null, { params: { accountId } })
}

// ===== 搜索闲鱼商品（用于添加收藏弹窗） =====
export function searchCollectItems(accountId, keyword) {
  return api.get('/collect/search', { params: { accountId, keyword } })
}

// ===== 根据类型和ID自动查询目标名称（用于添加收藏弹窗的自动识别） =====
export function lookupCollectTarget(accountId, targetType, targetId) {
  return api.get('/collect/lookup', { params: { accountId, targetType, targetId } })
}

// ===== 收藏统计 =====
export function getCollectStats(accountId) {
  return api.get('/collect/stats', { params: { accountId } })
}

// ===== 收藏变动记录 =====
export function listCollectEvents(params) {
  return api.get('/collect/events', { params })
}

// ===== 开关降价/下架跟踪 =====
export function setCollectTrack(id, enabled) {
  return api.post(`/collect/${id}/track`, null, { params: { enabled } })
}

// ===== 批量开关跟踪 =====
export function batchTrackCollects(ids, enabled) {
  return api.post('/collect/batch-track', { ids, enabled })
}

// ===== 批量删除收藏 =====
export function batchDeleteCollects(ids) {
  return api.post('/collect/batch-delete', { ids })
}

// ===== 立即执行一次跟踪检查 =====
export function runCollectTrack(accountId) {
  return api.post('/collect/track/run', null, { params: { accountId } })
}

// ===== 刷新关注状态 =====
export function refreshCollectFollows(accountId) {
  return api.post('/collect/follow/refresh', null, { params: { accountId } })
}

// ===== G2 期望价阈值（null 清除） =====
export function setCollectTargetPrice(id, targetPrice) {
  return api.post(`/collect/${id}/target-price`, null, { params: { targetPrice } })
}

// ===== G2 价格历史（曲线） =====
export function getCollectPriceHistory(id, accountId, limit = 100) {
  return api.get(`/collect/${id}/price-history`, { params: { accountId, limit } })
}

// ===== G4 分组标签 =====
export function listCollectGroups(accountId) {
  return api.get('/collect/groups', { params: { accountId } })
}

export function setCollectGroup(id, groupName) {
  return api.post(`/collect/${id}/group`, null, { params: { groupName } })
}

// ===== G5 事件类型统计（近 days 天） =====
export function getCollectEventStats(accountId, days = 7) {
  return api.get('/collect/events/stats', { params: { accountId, days } })
}
