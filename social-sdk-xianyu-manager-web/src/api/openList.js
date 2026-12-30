import api from './request'

// ============== OpenList 管理 API ==============
export const getOpenListStatus = () => api.get('/cloud-storage/openlist/status')
export const installOpenList = () => api.post('/cloud-storage/openlist/install')
export const startOpenList = () => api.post('/cloud-storage/openlist/start')
export const stopOpenList = () => api.post('/cloud-storage/openlist/stop')
export const restartOpenList = () => api.post('/cloud-storage/openlist/restart')
export const getOpenListProgress = () => api.get('/cloud-storage/openlist/progress')

// ============== 存储挂载管理 API ==============
export const listStorages = () => api.get('/cloud-storage/openlist/storages')
export const createStorage = (data) => api.post('/cloud-storage/openlist/storages', data)
export const updateStorage = (data) => api.post('/cloud-storage/openlist/storages/update', data)
export const deleteStorage = (id) => api.post(`/cloud-storage/openlist/storages/delete?id=${id}`)
export const enableStorage = (id) => api.post(`/cloud-storage/openlist/storages/enable?id=${id}`)
export const disableStorage = (id) => api.post(`/cloud-storage/openlist/storages/disable?id=${id}`)
export const getDriverInfo = (driver) => api.get('/cloud-storage/openlist/drivers', { params: { driver } })
export const listDrivers = () => api.get('/cloud-storage/openlist/drivers/list')

// ============== 文件管理 API (通过 OpenList) ==============
// 传 page/perPage 时走 OpenList 服务端分页（响应 data 内含 total）
export const listOpenListFiles = (path, page, perPage) => api.get('/cloud-storage/openlist/files', {
  params: perPage ? { path, page, perPage } : { path }
})
export const uploadOpenListFile = (path, file) => {
  const fd = new FormData()
  fd.append('file', file)
  fd.append('path', path)
  return api.post('/cloud-storage/openlist/files/upload', fd, {
    headers: { 'Content-Type': 'multipart/form-data' }
  })
}
export const deleteOpenListFile = (path, filename) => {
  return api.post('/cloud-storage/openlist/files/delete', { path, filename })
}

export const openListMkdir = (path) => api.post('/cloud-storage/openlist/files/mkdir', { path })
export const openListRename = (path, newName) => api.post('/cloud-storage/openlist/files/rename', { path, newName })
export const openListMove = (paths, dstDir) => api.post('/cloud-storage/openlist/files/move', { paths, dstDir })
export const openListCopy = (paths, dstDir) => api.post('/cloud-storage/openlist/files/copy', { paths, dstDir })
export const openListRawUrl = (path) => api.get('/cloud-storage/openlist/files/raw', { params: { path } })
export const openListDownloadUrl = (path) => `/api/cloud-storage/openlist/files/download?path=${encodeURIComponent(path)}`

// ============== 账号管理 API ==============
// —— 存储挂载（对齐 OpenList 后台：分页 / 详情 / 全量驱动 / 重载） ——
export const listOpenListStoragesPaged = (params) => api.get('/cloud-storage/openlist/storages/list', { params })
export const getOpenListStorage = (id) => api.get('/cloud-storage/openlist/storages/detail', { params: { id } })
export const loadAllOpenListStorages = () => api.post('/cloud-storage/openlist/storages/load-all')
export const listAllOpenListDrivers = () => api.get('/cloud-storage/openlist/drivers/remote')
export const getOpenListDriverSchema = (driver) => api.get('/cloud-storage/openlist/drivers', { params: { driver } })
export const createOpenListStorage = (body) => api.post('/cloud-storage/openlist/storages', body)
export const updateOpenListStorage = (body) => api.post('/cloud-storage/openlist/storages/update', body)

export const enableAllOpenListStorages = () => api.post('/cloud-storage/openlist/storages/enable-all')
export const disableAllOpenListStorages = () => api.post('/cloud-storage/openlist/storages/disable-all')
export const importOpenListStorages = (items) => api.post('/cloud-storage/openlist/storages/import', items)

// —— 站点设置 / 用户管理（OpenList v4.2.9） ——
export const getOpenListSettings = (sgid) => api.get('/cloud-storage/openlist/settings', { params: { sgid: sgid ?? -1 } })
export const saveOpenListSettings = (items) => api.post('/cloud-storage/openlist/settings/save', items)
export const deleteOpenListSetting = (key) => api.post('/cloud-storage/openlist/settings/delete', null, { params: { key } })
export const listOpenListUsers = (params) => api.get('/cloud-storage/openlist/users', { params })
export const getOpenListUser = (id) => api.get('/cloud-storage/openlist/users/detail', { params: { id } })
export const createOpenListUser = (body) => api.post('/cloud-storage/openlist/users', body)
export const updateOpenListUser = (body) => api.post('/cloud-storage/openlist/users/update', body)
export const deleteOpenListUser = (id) => api.post('/cloud-storage/openlist/users/delete', null, { params: { id } })

export const listStorageAccounts = (accountId) => api.get('/cloud-storage/accounts', { params: accountId ? { accountId } : {} })
export const getStorageAccount = (id) => api.get(`/cloud-storage/accounts/${id}`)
export const deleteStorageAccount = (id) => api.delete(`/cloud-storage/accounts/${id}`)

// ============== 文件管理 API (旧接口，保留兼容) ==============
export const listStorageFiles = (storageAccountId) => api.get('/cloud-storage/files', { params: storageAccountId ? { storageAccountId } : {} })
export const uploadStorageFile = (storageAccountId, file) => {
  const fd = new FormData()
  fd.append('file', file)
  return api.post(`/cloud-storage/accounts/${storageAccountId}/files`, fd, {
    headers: { 'Content-Type': 'multipart/form-data' }
  })
}
export const shareStorageFile = (fileId) => api.post(`/cloud-storage/files/${fileId}/share`)
export const cancelShareStorageFile = (fileId) => api.delete(`/cloud-storage/files/${fileId}/share`)
