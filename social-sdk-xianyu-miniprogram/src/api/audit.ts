import { api } from './request'
import type { PageResponse } from '@/types/common'

// 对齐后端 AuditLog 实体：operatorId/operatorName/action/resourceType(SUCCESS|FAILURE)/resourceId/detail/ipAddress/actionTime/createdAt
export interface AuditLog {
  id: number
  operatorId: number | null
  operatorName: string | null
  action: string
  resourceType: 'SUCCESS' | 'FAILURE' | string
  resourceId: number | string | null
  detail?: string
  ipAddress: string | null
  actionTime: string | null
  createdAt: string
}

export function getLogs(params?: { page?: number; size?: number }) {
  return api.get<PageResponse<AuditLog>>('/api/mini/audit/logs', params)
}
