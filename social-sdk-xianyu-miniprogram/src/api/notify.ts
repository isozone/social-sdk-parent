import { api } from './request'
import type { NotifyMessage, UnreadCount } from '@/types/notify'
import type { PageResponse } from '@/types/common'

// 后端分页参数为 page/size（NotifyMessageController list 方法）
export function getMessages(params?: { page?: number; size?: number }) {
  return api.get<PageResponse<NotifyMessage>>('/api/mini/notify/messages', params)
}

// 后端真实端点：NotifyMessageController /api/notify/messages + @GetMapping("/unread-count") → { unread: N }
export function getUnreadCount() {
  return api.get<UnreadCount>('/api/mini/notify/messages/unread-count')
}

export function markRead(id: number | string) {
  // 后端真实端点：NotifyMessageController /api/notify/messages + @PostMapping("/{id}/read")
  return api.post(`/api/mini/notify/messages/${id}/read`)
}

// 后端真实端点：NotifyMessageController /api/notify/messages + @PostMapping("/read-all")
export function markAllRead() {
  return api.post('/api/mini/notify/messages/read-all')
}
