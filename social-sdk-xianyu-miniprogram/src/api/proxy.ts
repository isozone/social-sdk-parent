import { api } from './request'

// 后端真实端点：ProxyController /api/proxy + @GetMapping("/config")
export function getConfig() {
  return api.get('/api/mini/proxy/config')
}

// 后端真实端点：ProxyController /api/proxy + @PostMapping("/config")
export function saveConfig(data: any) {
  return api.post('/api/mini/proxy/config', data)
}

// 后端真实端点：ProxyController /api/proxy + @GetMapping("/status")
export function getStatus() {
  return api.get('/api/mini/proxy/status')
}

// 后端真实端点：ProxyController /api/proxy + @PostMapping("/reload")
export function reload() {
  return api.post('/api/mini/proxy/reload')
}

// 后端真实端点：ProxyController /api/proxy + @GetMapping("/health-check")
export function healthCheck() {
  return api.get('/api/mini/proxy/health-check')
}

// ===== 与 PC 端 proxy.js 对齐补加 =====
export function listConfigs() {
  return api.get<any>('/api/mini/proxy/config')
}
/** 保存厂商配置：body 必须是 { providerType, config }，与 PC 端一致 */
export function saveProviderConfig(providerType: string, data: any) {
  return api.post<any>('/api/mini/proxy/config', { providerType, config: data })
}
export function deleteConfig(providerType: string) {
  return api.delete<any>(`/api/mini/proxy/config/${providerType}`)
}
export function unbindAccount(accountId: number | string) {
  return api.delete<any>(`/api/mini/proxy/bindings/${accountId}`)
}
