// 对齐后端 NotifyMessage 实体：scenario（场景码）/ isRead，无 type/read 字段
export interface NotifyMessage {
  id: number
  accountId?: number
  scenario: string
  title: string
  content: string
  isRead: boolean
  createdAt: string
}

// 后端 /api/notify/messages/unread-count 返回 { unread: N }
export interface UnreadCount {
  unread: number
}

export interface NotifyChannel {
  id: number
  name: string
  type: 'EMAIL' | 'WEBHOOK' | 'SMS'
  enabled: boolean
  config: Record<string, any>
}

export interface NotifyTemplate {
  id: number
  name: string
  scenario: string
  subject: string
  body: string
}

export interface NotifySubscription {
  id: number
  name: string
  channelId: number
  scenario: string
  enabled: boolean
}

export interface NotifyDigestConfig {
  enabled: boolean
  schedule: string
  channels: string[]
}