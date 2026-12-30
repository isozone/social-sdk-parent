import api from './request'

/**
 * 虚拟发货「网盘素材池」API —— 直接对接 OpenList 实例 /xianyu-virtual-ship 目录。
 * 与 cloudStorage.js 的旧账号/文件表接口并存：旧表降级为历史审计，新链路走这里。
 */

/** 列出素材池目录下的全部条目（文件+子目录）。
 * @returns {{root:string, files:Array, total:number, provider:string}}
 */
export function listShipMaterial() {
  return api.get('/cloud-storage/openlist/ship-material')
}

/** 上传单个文件到素材池。 */
export function uploadShipMaterial(file) {
  const fd = new FormData()
  fd.append('file', file)
  return api.post('/cloud-storage/openlist/ship-material/upload', fd, {
    headers: { 'Content-Type': 'multipart/form-data' }
  })
}

/** 生成素材池文件的外链（/d/ 直链，无提取码）。 */
export function shareShipMaterial(path) {
  return api.post('/cloud-storage/openlist/ship-material/share', { path })
}

/** 删除素材池内文件/目录。 */
export function deleteShipMaterial(path) {
  return api.post('/cloud-storage/openlist/ship-material/delete', { path })
}
