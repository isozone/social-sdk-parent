// 对齐后端 MonitorController /api/monitor/dashboard 真实返回结构
export interface DashboardOverview {
  totalAccounts: number
  onlineAccounts: number
  offlineAccounts: number
  cookieExpiredAccounts: number
  totalProducts: number
  onSaleProducts: number
  offSaleProducts: number
  draftProducts: number
  todayReplies: number
  totalViews: number
  totalFavorites: number
}

export interface DashboardAccount {
  accountId: number
  accountName: string
  displayName: string
  avatar?: string
  status: string // ACTIVE | ...
  isOnline: boolean
  cookieExpiresAt?: string
  productCount: number
  onSaleCount: number
  offSaleCount: number
  draftCount: number
  viewCount: number
  favoriteCount: number
  todayReplies: number
}

export interface DashboardTrend {
  date: string
  sold: number
  bought: number
}

export interface DashboardMsgTrend {
  date: string
  incoming: number
  outgoing: number
}

export interface DashboardAccountStatus {
  name: string
  value: number
}

export interface DashboardRuleHit {
  accountId: number
  accountName: string
  ruleId: number
  ruleName: string
  hits: number
  matched: number
  rate: number
}

export interface DashboardData {
  overview: DashboardOverview
  accounts: DashboardAccount[]
  orderTrend: DashboardTrend[]
  messageActivity: DashboardMsgTrend[]
  accountStatus: DashboardAccountStatus[]
  ruleHitStats: DashboardRuleHit[]
}