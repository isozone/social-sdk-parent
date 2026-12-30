/**
 * 虚拟发货模块共享的展示层工具。
 * 目的：避免把英文枚举、原始 JSON 模板直接丢给运营，同时让各 tab 子组件复用同一套文案。
 */

export const PRODUCT_STATUS_LABELS = { ON_SALE: '在售', OFF_SALE: '已下架', DRAFT: '草稿' }

export const TASK_STATUS_LABELS = {
  PENDING: '待发货', SUCCESS: '发货成功', SHIPPED: '已发货', FAILED: '发货失败',
  MESSAGE_SENT: '消息已发待确认', CARD_ASSIGNED: '已分配卡密', CANCELLED: '已取消'
}

export const UPLOAD_STATUS_LABELS = { PENDING: '待上传', UPLOADING: '上传中', COMPLETED: '已完成', FAILED: '失败' }

export const productStatusLabel = (v) => PRODUCT_STATUS_LABELS[v] || v || '—'
export const taskStatusLabel = (v) => TASK_STATUS_LABELS[v] || v || '—'
export const uploadStatusLabel = (v) => UPLOAD_STATUS_LABELS[v] || v || '—'

/** 是否已配置发货：需同时具备发货类型与内容模板 */
export const isShipConfigured = (row) => Boolean(row && row.deliverType && row.deliverContentTemplate)

/** 模板摘要：JSON 模板展示类型与数量，纯文本走截断 */
export function templateSummary(tpl) {
  if (!tpl) return '未配置'
  const t = String(tpl)
  try {
    const o = JSON.parse(t)
    if (o && typeof o === 'object') {
      const bits = []
      if (o.type) bits.push(o.type)
      if (o.link) bits.push('链接')
      if (Array.isArray(o.cards)) bits.push(`卡密 ${o.cards.length} 条`)
      if (Array.isArray(o.accounts)) bits.push(`账号 ${o.accounts.length} 条`)
      if (o.filePath) bits.push('文件')
      return bits.join(' · ') || '已配置'
    }
  } catch (e) { /* 纯文本模板 */ }
  return t.length > 28 ? t.slice(0, 28) + '…' : t
}

export const deliverTypeLabel = (t) => ({ CARD: '卡密', ACCOUNT: '账号', LINK: '链接', FILE: '网盘' }[t] || '未配置')
export const deliverTypeTag = (t) => ({ CARD: 'primary', ACCOUNT: 'primary', LINK: 'success', FILE: 'warning' }[t] || 'info')

export const providerLabel = (p) => ({
  BAIDU_NETDISK: '百度网盘', QUARK_NETDISK: '夸克网盘', ALIYUN_DRIVE: '阿里云盘'
}[p] || p)

export const statusType = (s) => ({ COMPLETED: 'success', UPLOADING: 'warning', FAILED: 'danger', PENDING: 'info' }[s] || 'info')
export const taskStatusType = (s) => ({ SUCCESS: 'success', SHIPPED: 'success', FAILED: 'danger', PENDING: 'warning' }[s] || 'info')

export const formatTime = (t) => (t ? new Date(t).toLocaleString('zh-CN') : '—')

export function formatSize(b) {
  if (!b) return '0 B'
  const u = ['B', 'KB', 'MB', 'GB']
  let i = 0
  let n = b
  while (n >= 1024 && i < u.length - 1) { n /= 1024; i++ }
  return `${n.toFixed(1)} ${u[i]}`
}
