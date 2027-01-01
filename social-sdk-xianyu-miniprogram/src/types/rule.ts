// 后端 XianyuKeywordRule.matchType：CONTAINS / EXACT / STARTS_WITH
export interface RuleItem {
  id: number
  accountId: number
  accountName?: string
  ruleName?: string
  replyType?: string
  keyword: string
  matchType?: string
  replyText: string
  priority: number
  enabled: boolean
  action?: string
  createdAt: string
}

export interface CreateRuleParams {
  accountId?: number
  ruleName?: string
  replyType?: string
  keyword: string
  matchType?: string
  replyText: string
  priority?: number
  action?: string
  actionTargetItemId?: string
}

export interface TestRuleMatchParams {
  matchType: string
  keyword: string
  message: string
}

export interface TestRuleMatchResult {
  matched: boolean
  replyText?: string
}
