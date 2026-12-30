import api from './request'

// ===== 外部 Agent 回复配置（Dify / FastGPT / OpenAI 兼容 / 自定义 HTTP）=====

export function listAgentConfigs(accountId) {
  return api.get('/agents', { params: { accountId } })
}

export function saveAgentConfig(data) {
  return api.post('/agents', data)
}

export function deleteAgentConfig(id) {
  return api.delete(`/agents/${id}`)
}

export function testAgentConfig(id, question) {
  return api.get(`/agents/${id}/test`, { params: { question } })
}
