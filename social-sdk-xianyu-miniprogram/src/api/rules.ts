import { api } from './request'
import type { RuleItem, CreateRuleParams, TestRuleMatchParams, TestRuleMatchResult } from '@/types/rule'
import type { PageResponse } from '@/types/common'

export function getRules(accountId?: number | string, params?: any) {
  return api.get<RuleItem[]>('/api/mini/rules', { accountId, ...params })
}

export function getRule(id: number | string) {
  return api.get<RuleItem>(`/api/mini/rules/${id}`)
}

export function createRule(data: CreateRuleParams) {
  return api.post<RuleItem>('/api/mini/rules', data)
}

export function updateRule(id: number | string, data: Partial<CreateRuleParams>) {
  return api.put<RuleItem>(`/api/mini/rules/${id}`, data)
}

export function deleteRule(id: number | string) {
  return api.delete(`/api/mini/rules/${id}`)
}

export function toggleRule(id: number | string, enabled: boolean) {
  return api.post<RuleItem>(`/api/mini/rules/${id}/toggle?enabled=${enabled}`)
}

export function testRule(data: TestRuleMatchParams) {
  return api.post<TestRuleMatchResult>('/api/mini/rules/test', data)
}
