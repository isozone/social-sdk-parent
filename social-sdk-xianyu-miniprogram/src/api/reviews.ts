import { api } from './request'
import type { PageResponse } from '@/types/common'

// 对齐后端 /api/reviews（rate.list，MTOP）返回：data.data.cardList[].cardData
// 卡片字段：rateId / rate(-1=无评分 1~5) / feedback / gmtCreate / gmtCreateStr / raterUserNick，
// 并富化 itemTitle / orderId / buyerName / sellerName（匹配到订单时）
export interface ReviewItem {
  id: number
  orderId?: string
  productTitle?: string
  buyerName?: string
  content?: string
  rating: number
  status: 'PENDING' | 'REVIEWED' | 'REFUNDED'
  createdAt?: string
  timeDesc?: string
}

// 把 MTOP cardData 归一化成页面可直接渲染的 ReviewItem
function normalizeCard(c: any): ReviewItem {
  const d = (c && c.cardData) ? c.cardData : (c || {})
  const rate = Number(d.rate ?? 0)
  // rateStatus: 0=未评价 1=已评价；rate=-1 表示买家未留言/无评分
  const status: ReviewItem['status'] = (d.rateStatus === 1 || rate >= 1) ? 'REVIEWED' : 'PENDING'
  return {
    id: Number(d.rateId ?? d.id ?? 0),
    orderId: d.orderId ? String(d.orderId) : undefined,
    productTitle: d.itemTitle || d.productTitle,
    buyerName: d.buyerName || d.raterUserNick,
    content: d.feedback || d.content || undefined,
    rating: rate > 0 ? rate : 0,
    status,
    createdAt: d.gmtCreate || d.gmtCreateStr,
    timeDesc: d.timeDesc,
  }
}

// 后端真实端点：ReviewController /api/reviews（GET，拉买家评价列表 rate.list）
export async function getList(params?: any): Promise<PageResponse<ReviewItem>> {
  const raw: any = await api.get('/api/mini/reviews', {
    accountId: params?.accountId,
    page: (params && params.page) || 1,
    pageSize: (params && params.pageSize) || 20,
  })
  // 兼容：直接数组 / records / MTOP 嵌套 cardList
  let rows: any[] = []
  if (Array.isArray(raw)) rows = raw
  else if (Array.isArray(raw?.records)) rows = raw.records
  else {
    const mtop = (raw && raw.data) || raw
    const cardList = (mtop && mtop.cardList) || (mtop && mtop.data && mtop.data.cardList)
    rows = Array.isArray(cardList) ? cardList : []
  }
  const normalized = rows.map(normalizeCard)
  return { records: normalized, total: normalized.length, page: (params && params.page) || 1, size: (params && params.pageSize) || 20 }
}

export interface SubmitReviewParams {
  reviewId?: number
  content?: string
  rating: number
}

// 后端真实端点：ReviewController /api/reviews + @PostMapping("/orders/{orderId}")，rating 为 query 参数
export function submitReview(orderId: number, data: SubmitReviewParams) {
  const query: Record<string, any> = { rating: String(data.rating) }
  if (data.content) query.content = data.content
  return api.post('/api/mini/reviews/orders/' + orderId, query)
}

export interface RefundParams {
  reviewId?: number
  orderId: string
  reason: string
  amount?: string
}

// 后端真实端点：ReviewController /api/reviews + @PostMapping("/refunds")，实参 accountId/orderId/reason/amount
export function refund(data: RefundParams) {
  return api.post('/api/mini/reviews/refunds', data)
}
