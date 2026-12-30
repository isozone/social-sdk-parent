import { api } from './request'

// 商品分组（对齐 PC 端 api/productGroup.js）
export function listGroups(accountId?: number | string) {
  return api.get<any>('/api/mini/product-groups', accountId ? { accountId } : {})
}
export function createGroup(data: any) {
  return api.post<any>('/api/mini/product-groups', data)
}
export function deleteGroup(id: number | string) {
  return api.delete<any>(`/api/mini/product-groups/${id}`)
}
export function clearGroupField(id: number | string, field: string) {
  return api.delete<any>(`/api/mini/product-groups/${id}/${field}`)
}
export function assignGroup(data: any) {
  return api.post<any>('/api/mini/product-groups/assign', data)
}
