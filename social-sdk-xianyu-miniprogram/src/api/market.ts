import { api } from './request'

// 对齐后端 MarketController GET /api/market/keywords → MarketKeyword 真实字段
export interface MarketKeyword {
  id?: number
  keyword: string
  status?: string
  crawlIntervalMinutes?: number
  lastCrawlAt?: string
  lastCrawlResultCount?: number
}

// 后端真实端点：MarketController /api/market/keywords（GET，全部追踪关键词）
export function getKeywords(_keyword?: string) {
  return api.get<MarketKeyword[]>('/api/mini/market/keywords')
}

// 单关键词价格趋势 → MarketDailyStat[]
export function getTrend(keyword: string, days = 30) {
  return api.get<any[]>('/api/mini/market/trend/' + encodeURIComponent(keyword), { days })
}
