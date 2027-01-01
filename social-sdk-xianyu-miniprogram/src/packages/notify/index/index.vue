<template>
  <view class="pg">
    <view class="pg-header">
      <view class="ph-back" @click="goBack"><text class="ph-arrow">‹</text><text>返回</text></view>
      <text class="ph-title">站内通知</text>
      <text class="ph-action" v-if="unreadCount > 0" @click="doMarkAllRead">全部已读</text>
    </view>

    <view class="seg-bar">
      <view class="seg-btn" :class="{ active: filter === 'ALL' }" @click="switchFilter('ALL')">全部</view>
      <view class="seg-btn" :class="{ active: filter === 'UNREAD' }" @click="switchFilter('UNREAD')">未读<text v-if="unreadCount > 0" class="badge num">{{ unreadCount }}</text></view>
      <view class="seg-btn" :class="{ active: filter === 'READ' }" @click="switchFilter('READ')">已读</view>
    </view>

    <scroll-view scroll-y class="list-area" @scrolltolower="loadMore">
      <view v-if="loading && list.length === 0" class="hint">加载中...</view>
      <view v-if="!loading && list.length === 0" class="empty">
        <text class="empty-ico">📭</text>
        <text class="empty-txt">暂无通知</text>
      </view>

      <view class="card-g notify-card" :class="{ unread: !n.isRead }" v-for="n in list" :key="n.id" @click="openItem(n)">
        <view class="nc-dot" v-if="!n.isRead" />
        <view class="nc-icon" :class="iconClass(n.scenario)">{{ iconEmoji(n.scenario) }}</view>
        <view class="nc-body">
          <view class="nc-title">{{ n.title }}</view>
          <view class="nc-content">{{ n.content }}</view>
          <view class="nc-meta">
            <text class="nc-type">{{ scenarioLabel(n.scenario) }}</text>
            <text class="nc-time num">{{ fmtTime(n.createdAt) }}</text>
          </view>
        </view>
        <view class="nc-action" v-if="!n.isRead" @click.stop="markItemRead(n)">✓</view>
      </view>

      <view v-if="loading && list.length > 0" class="hint">加载更多...</view>
      <view v-if="!loading && list.length > 0 && !hasMore" class="hint">已加载全部</view>
    </scroll-view>
  </view>
</template>

<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { onLoad, onPullDownRefresh } from '@dcloudio/uni-app'
import { getMessages, getUnreadCount, markRead, markAllRead } from '@/api/notify'
import type { NotifyMessage } from '@/types/notify'
import { timeAgo } from '@/utils/time'

const PAGE_SIZE = 20
const list = ref<NotifyMessage[]>([])
const page = ref(1)
const hasMore = ref(false)
const loading = ref(false)
const filter = ref<'ALL' | 'UNREAD' | 'READ'>('ALL')
const unreadCount = ref(0)

function fmtTime(t?: string) {
  if (!t) return ''
  return timeAgo(t)
}

// 场景码 → 图标/标签映射（对齐后端 scenario 枚举）
const SCENARIO_META: Record<string, { emoji: string; label: string; cls: string }> = {
  ACCOUNT_COOKIE_EXPIRED: { emoji: '⏰', label: '账号过期', cls: 's-acct' },
  ACCOUNT_COOKIE_RECOVERED: { emoji: '✅', label: '账号恢复', cls: 's-task' },
  ACCOUNT_OFFLINE: { emoji: '⚠️', label: '账号离线', cls: 's-acct' },
  ACCOUNT_QR_LOGIN_REQUIRED: { emoji: '📱', label: '扫码登录', cls: 's-acct' },
  ACCOUNT_LOGIN_FAILED: { emoji: '🚫', label: '登录失败', cls: 's-acct' },
  PRODUCT_TAKE_DOWN: { emoji: '📦', label: '商品下架', cls: 's-order' },
  NEW_ORDER: { emoji: '🧾', label: '新订单', cls: 's-order' },
  ORDER_STATUS_CHANGED: { emoji: '🔁', label: '订单变更', cls: 's-order' },
  ORDER_UPDATED: { emoji: '✏️', label: '订单更新', cls: 's-order' },
  NEW_MESSAGE: { emoji: '💬', label: '新消息', cls: 's-msg' },
  CAPTCHA_REQUIRED: { emoji: '🛡️', label: '风控', cls: 's-risk' },
  WALLET_LOW_BALANCE: { emoji: '💰', label: '余额预警', cls: 's-risk' },
  WALLET_LARGE_TXN: { emoji: '💸', label: '大额交易', cls: 's-risk' },
  MONITOR_MATCH: { emoji: '🎯', label: '监控匹配', cls: 's-task' },
  AI_CS_DEAL_CLOSED: { emoji: '🤝', label: 'AI成交', cls: 's-msg' },
  AI_CS_DEAL_LOST: { emoji: '😔', label: 'AI丢单', cls: 's-msg' },
  AI_CS_AUTO_REPLIED: { emoji: '🤖', label: 'AI回复', cls: 's-msg' },
  ACCOUNT_HEALTH_DROP: { emoji: '📉', label: '健康度下降', cls: 's-acct' },
  CIRCUIT_BREAKER_OPENED: { emoji: '⚡', label: '熔断开启', cls: 's-cb' },
  CIRCUIT_BREAKER_RECOVERED: { emoji: '♻️', label: '熔断恢复', cls: 's-cb' },
  MARKET_PRICE_DROP: { emoji: '📈', label: '价格下降', cls: 's-order' },
  AUTO_REPLY_SENT: { emoji: '📨', label: '自动回复', cls: 's-msg' },
  AUTO_REPLY_FAILED: { emoji: '❌', label: '回复失败', cls: 's-msg' },
  VIRTUAL_SHIP_SUCCESS: { emoji: '📬', label: '发货成功', cls: 's-task' },
  VIRTUAL_SHIP_FAILED: { emoji: '📭', label: '发货失败', cls: 's-task' },
  AUTO_SHIP_BLOCKED: { emoji: '🚧', label: '发货拦截', cls: 's-task' },
  AUTO_SHIP_NOTIFY_ONLY: { emoji: '🔔', label: '发货提醒', cls: 's-task' },
  AUTO_SHIP_NO_CARD: { emoji: '🎫', label: '缺卡券', cls: 's-task' },
  AUTO_SHIP_DUMMY_FAILED: { emoji: '💥', label: '平台确认失败', cls: 's-task' },
  ORDER_REFUND_REQUESTED: { emoji: '↩️', label: '退款申请', cls: 's-order' },
  COLLECT_PRICE_DROP: { emoji: '💔', label: '收藏降价', cls: 's-order' },
  COLLECT_OFF_SALE: { emoji: '📴', label: '收藏下架', cls: 's-order' },
}
function iconClass(s?: string) { return SCENARIO_META[s || '']?.cls || 's-default' }
function iconEmoji(s?: string) { return SCENARIO_META[s || '']?.emoji || '🔔' }
function scenarioLabel(s?: string) { return SCENARIO_META[s || '']?.label || s || '通知' }

async function load(reset = false) {
  if (loading.value) return
  if (reset) { page.value = 1; list.value = []; hasMore.value = false }
  loading.value = true
  try {
    const r: any = await getMessages({ page: page.value, size: PAGE_SIZE })
    let records: NotifyMessage[] = Array.isArray(r) ? r : (r?.records || [])
    if (filter.value === 'UNREAD') records = records.filter((n) => !n.isRead)
    if (filter.value === 'READ') records = records.filter((n) => n.isRead)
    list.value = list.value.concat(records)
    const total: number = Array.isArray(r) ? r.length : (r?.total ?? records.length)
    hasMore.value = list.value.length < total && page.value < (r?.pages || 9999)
    page.value += 1
  } catch (e: any) {
    uni.showToast({ title: e?.message || '加载失败', icon: 'none' })
  } finally {
    loading.value = false
  }
}

function loadMore() { if (hasMore.value && !loading.value) load() }

async function refreshUnread() {
  try {
    const r: any = await getUnreadCount()
    unreadCount.value = Number(r?.unread ?? 0) || 0
  } catch {}
}

async function markItemRead(n: NotifyMessage) {
  if (n.isRead) return
  try {
    await markRead(n.id)
    n.isRead = true
    unreadCount.value = Math.max(0, unreadCount.value - 1)
  } catch (e: any) {
    uni.showToast({ title: e?.message || '操作失败', icon: 'none' })
  }
}

// 调用导入的 api.markAllRead，避免本地函数名遮蔽导致无限递归
async function doMarkAllRead() {
  try {
    await markAllRead()
    list.value = list.value.map((n) => ({ ...n, isRead: true }))
    unreadCount.value = 0
    uni.showToast({ title: '已全部标记已读', icon: 'success' })
  } catch (e: any) {
    uni.showToast({ title: e?.message || '操作失败', icon: 'none' })
  }
}

function switchFilter(f: 'ALL' | 'UNREAD' | 'READ') {
  if (filter.value === f) return
  filter.value = f
  load(true)
}

function openItem(n: NotifyMessage) {
  if (!n.isRead) markItemRead(n)
  // 通知详情可在站内展开，无需跳页
}

function goBack() { uni.navigateBack() }

onMounted(() => { load(); refreshUnread() })
onLoad(async () => { uni.showShareMenu && uni.showShareMenu({}); })
onPullDownRefresh(async () => { await Promise.all([load(true), refreshUnread()]); uni.stopPullDownRefresh() })
</script>

<style scoped lang="scss">
.pg { min-height: 100vh; background: $canvas-soft; }
.ph-back { display: flex; align-items: center; gap: 6rpx; font-size: 28rpx; color: $primary; font-weight: 600; }
.ph-arrow { font-size: 36rpx; font-weight: 300; }
.ph-action { font-size: 26rpx; color: $primary; font-weight: 600; }
.seg-bar { display: flex; background: $canvas; border-bottom: 1rpx solid $hairline; position: sticky; top: 0; z-index: 5; }
.seg-btn { flex: 1; text-align: center; padding: 24rpx 0; font-size: 27rpx; color: $ink-3; display: flex; align-items: center; justify-content: center; gap: 8rpx; }
.seg-btn.active { color: $primary; font-weight: 600; border-bottom: 4rpx solid $primary; }
.badge { background: $danger; color: #fff; border-radius: 16rpx; padding: 2rpx 10rpx; font-size: 20rpx; }
.list-area { height: calc(100vh - 220rpx); }
.hint { text-align: center; padding: 40rpx 0; font-size: 26rpx; color: $ink-3; }
.empty { text-align: center; padding: 80rpx 0; }
.empty-ico { font-size: 64rpx; display: block; margin-bottom: 12rpx; }
.empty-txt { font-size: 26rpx; color: $ink-3; }
.notify-card { display: flex; gap: 16rpx; margin: 16rpx; position: relative; }
.notify-card.unread { background: $primary-tint-2; }
.nc-dot { width: 12rpx; height: 12rpx; border-radius: 50%; background: $danger; margin-top: 20rpx; flex-shrink: 0; }
.nc-icon { width: 64rpx; height: 64rpx; border-radius: 16rpx; background: $primary-tint; display: flex; align-items: center; justify-content: center; font-size: 32rpx; flex-shrink: 0; }
.nc-icon.s-order { background: $primary-tint; }
.nc-icon.s-msg { background: $primary-tint; }
.nc-icon.s-acct { background: $warning-tint; }
.nc-icon.s-cb { background: $danger-tint; }
.nc-icon.s-task { background: $success-tint; }
.nc-icon.s-risk { background: $danger-tint; }
.nc-icon.s-default { background: $primary-tint; }
.nc-body { flex: 1; min-width: 0; }
.nc-title { font-size: 28rpx; font-weight: 600; color: $ink; margin-bottom: 8rpx; }
.nc-content { font-size: 24rpx; color: $ink-3; line-height: 1.5; margin-bottom: 12rpx; display: -webkit-box; -webkit-line-clamp: 3; -webkit-box-orient: vertical; overflow: hidden; }
.nc-meta { display: flex; justify-content: space-between; align-items: center; }
.nc-type { font-size: 20rpx; color: $primary; background: $primary-tint; padding: 4rpx 12rpx; border-radius: $r-xs; }
.nc-time { font-size: 20rpx; color: $ink-3; }
.nc-action { width: 56rpx; height: 56rpx; border-radius: 50%; background: $primary-tint; color: $primary; display: flex; align-items: center; justify-content: center; font-size: 28rpx; flex-shrink: 0; }
.nc-action:active { background: $primary-tint-2; }
</style>
