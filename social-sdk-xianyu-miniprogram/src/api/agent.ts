import { api } from './request'

// 外部 Agent 回复配置（对齐 PC 端 api/agent.js，走 mini 前缀重写）
export function listAgents(accountId?: number | string) {
  return api.get<any>('/api/mini/agents', accountId ? { accountId } : {})
}
export function createAgent(data: any) {
  return api.post<any>('/api/agents', data)
}
export function deleteAgent(id: number | string) {
  return api.delete<any>(`/api/mini/agents/${id}`)
}
export function testAgent(id: number | string, question: string) {
  return api.get<any>(`/api/mini/agents/${id}/test`, { question })
}
