import api from './request'

// ===== 人工接管（对齐 Ydisks-Xianyu-Helper）=====

// 某账号当前处于人工接管（自动回复暂停中）的会话列表
export function listPausedTakeovers(accountId) {
  return api.get('/takeover/paused', { params: { accountId } })
}

// 手动解除某个会话的人工接管，立即恢复自动回复
export function releaseTakeover(data) {
  return api.post('/takeover/release', data)
}
