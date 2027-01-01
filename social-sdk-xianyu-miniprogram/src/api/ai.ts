import { api } from './request'

// 后端真实端点：AiChatController /api/ai/chat + @PostMapping("/test")
// 请求体 { modelId, systemPrompt, userMessage }；返回 { reply, modelId }
export function testChat(body: { modelId: number | string; systemPrompt: string; userMessage: string }) {
  return api.post('/api/mini/ai/chat/test', body)
}

// 后端真实端点：AiDemoController /api/ai/demo + @PostMapping("/generate-title")
// 请求体 { modelId, keywords: string[], category }；返回 { keywords, generatedTitle }
export function generateTitle(body: { modelId: number | string; keywords: string[]; category?: string }) {
  return api.post('/api/mini/ai/demo/generate-title', body)
}

// 后端真实端点：AiProviderController /api/ai/providers
// 返回 Page：{ records, total, size, current, pages }
export function getProviders() {
  return api.get('/api/mini/ai/providers')
}

// 后端真实端点：AiProviderController /api/ai/providers/{id}/models
// 返回 Page
export function getModels(providerId: number | string) {
  return api.get(`/api/mini/ai/providers/${providerId}/models`)
}

// 后端真实端点：AiCsController /api/ai/cs + @GetMapping("/sessions")
// 返回 Page；每条 { id, providerId, buyerNickname, status: ACTIVE|CLOSED|BLOCKED, lastMessageAt, ... }
export function getCsSessions(accountId?: number | string) {
  return api.get('/api/mini/ai/cs/sessions', accountId !== undefined && accountId !== null && accountId !== '' ? { accountId } : undefined)
}

// 后端真实端点：AiOpsController /api/ai/ops + @GetMapping("/tasks")
// 返回 Page；用于页面聚合统计（无专用统计接口）
export function getOpsStats(accountId?: number | string) {
  return api.get('/api/mini/ai/ops/tasks', { accountId, status: 'COMPLETED', page: 1, size: 100 })
}
