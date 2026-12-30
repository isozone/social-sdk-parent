import { api } from './request'

// 后端真实端点：OpenListController /api/cloud-storage/openlist + @GetMapping("/status")
export function getStatus() {
  return api.get<any>('/api/mini/cloud-storage/openlist/status')
}

// 后端真实端点：OpenListController /api/cloud-storage/openlist + @PostMapping("/install")
export function install() {
  return api.post('/api/mini/cloud-storage/openlist/install')
}

// 后端真实端点：OpenListController /api/cloud-storage/openlist + @PostMapping("/start")
export function start() {
  return api.post('/api/mini/cloud-storage/openlist/start')
}

// 后端真实端点：OpenListController /api/cloud-storage/openlist + @PostMapping("/stop")
export function stop() {
  return api.post('/api/mini/cloud-storage/openlist/stop')
}

// 后端真实端点：OpenListController /api/cloud-storage/openlist + @PostMapping("/restart")
export function restart() {
  return api.post('/api/mini/cloud-storage/openlist/restart')
}

// 后端真实端点：OpenListController /api/cloud-storage/openlist + @GetMapping("/progress")
export function getProgress() {
  return api.get('/api/mini/cloud-storage/openlist/progress')
}

// 后端真实端点：OpenListController /api/cloud-storage/openlist + @GetMapping("/events")
export function getEvents(params?: any) {
  return api.get<any[]>('/api/mini/cloud-storage/openlist/events', params)
}

// 后端真实端点：OpenListController /api/cloud-storage/openlist + @GetMapping("/storages")
export function getStorages() {
  return api.get<any[]>('/api/mini/cloud-storage/openlist/storages')
}

// 后端真实端点：OpenListController /api/cloud-storage/openlist + @PostMapping("/storages")
export function addStorage(data: any) {
  return api.post('/api/mini/cloud-storage/openlist/storages', data)
}

// 后端真实端点：OpenListController /api/cloud-storage/openlist + @GetMapping("/drivers")
export function getDrivers() {
  return api.get<any[]>('/api/mini/cloud-storage/openlist/drivers')
}

// 后端真实端点：OpenListController /api/cloud-storage/openlist + @GetMapping("/drivers/list")
export function getDriversList() {
  return api.get<any[]>('/api/mini/cloud-storage/openlist/drivers/list')
}

// 后端真实端点：OpenListController /api/cloud-storage/openlist + @GetMapping("/files")
export function getFiles(params?: any) {
  return api.get<any[]>('/api/mini/cloud-storage/openlist/files', params)
}

// ===== 以下为与 PC 端后台对齐新增的 OpenList v4.2.9 接口 =====

// —— 文件管理 ——
export function listFiles(params: { path: string; page?: number; perPage?: number }) {
  return api.get<any>('/api/mini/cloud-storage/openlist/files', params)
}
export function mkdir(path: string) {
  return api.post<any>('/api/mini/cloud-storage/openlist/files/mkdir', { path })
}
export function renameFile(path: string, newName: string) {
  return api.post<any>('/api/mini/cloud-storage/openlist/files/rename', { path, newName })
}
export function moveFiles(paths: string[], dstDir: string) {
  return api.post<any>('/api/mini/cloud-storage/openlist/files/move', { paths, dstDir })
}
export function copyFiles(paths: string[], dstDir: string) {
  return api.post<any>('/api/mini/cloud-storage/openlist/files/copy', { paths, dstDir })
}
export function deleteFile(path: string, filename: string) {
  return api.post<any>('/api/mini/cloud-storage/openlist/files/delete', { path, filename })
}
export function rawUrl(path: string) {
  return api.get<any>('/api/mini/cloud-storage/openlist/files/raw', { path })
}
export const downloadUrl = (path: string) =>
  `/api/cloud-storage/openlist/files/download?path=${encodeURIComponent(path)}`

// —— 存储挂载 ——
export function listStoragesPaged(params: any) {
  return api.get<any>('/api/mini/cloud-storage/openlist/storages/list', params)
}
export function getStorage(id: number | string) {
  return api.get<any>('/api/mini/cloud-storage/openlist/storages/detail', { id })
}
export function loadAllStorages() {
  return api.post<any>('/api/mini/cloud-storage/openlist/storages/load-all', {})
}
export function enableAllStorages() {
  return api.post<any>('/api/mini/cloud-storage/openlist/storages/enable-all', {})
}
export function disableAllStorages() {
  return api.post<any>('/api/mini/cloud-storage/openlist/storages/disable-all', {})
}
export function createStorage(data: any) {
  return api.post<any>('/api/mini/cloud-storage/openlist/storages', data)
}
export function updateStorage(data: any) {
  return api.post<any>('/api/mini/cloud-storage/openlist/storages/update', data)
}
export function deleteStorage(id: number | string) {
  return api.post<any>(`/api/mini/cloud-storage/openlist/storages/delete?id=${id}`, {})
}
export function enableStorage(id: number | string) {
  return api.post<any>(`/api/mini/cloud-storage/openlist/storages/enable?id=${id}`, {})
}
export function disableStorage(id: number | string) {
  return api.post<any>(`/api/mini/cloud-storage/openlist/storages/disable?id=${id}`, {})
}
export function remoteDrivers() {
  return api.get<any>('/api/mini/cloud-storage/openlist/drivers/remote', {})
}
export function driverSchema(driver: string) {
  return api.get<any>('/api/mini/cloud-storage/openlist/drivers', { driver })
}

// —— 站点设置 / 用户管理 ——
export function getSettings(sgid?: number) {
  return api.get<any>('/api/mini/cloud-storage/openlist/settings', { sgid: sgid ?? -1 })
}
export function saveSettings(items: any[]) {
  return api.post<any>('/api/mini/cloud-storage/openlist/settings/save', items)
}
export function deleteSetting(key: string) {
  return api.post<any>(`/api/mini/cloud-storage/openlist/settings/delete?key=${encodeURIComponent(key)}`, {})
}
export function listUsers(params: any) {
  return api.get<any>('/api/mini/cloud-storage/openlist/users', params)
}
export function getUser(id: number | string) {
  return api.get<any>('/api/mini/cloud-storage/openlist/users/detail', { id })
}
export function createUser(data: any) {
  return api.post<any>('/api/mini/cloud-storage/openlist/users', data)
}
export function updateUser(data: any) {
  return api.post<any>('/api/mini/cloud-storage/openlist/users/update', data)
}
export function deleteUser(id: number | string) {
  return api.post<any>(`/api/mini/cloud-storage/openlist/users/delete?id=${id}`, {})
}
