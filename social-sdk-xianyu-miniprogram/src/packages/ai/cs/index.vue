<template>
  <view class="pg page-cs">
    <view class="pg-header">
      <view class="ph-back" @click="goBack"><text class="ph-arrow">‹</text><text>返回</text></view>
      <view class="ph-title-wrap"><text class="ph-title">AI 客服会话</text></view>
      <text class="sec-action" @click="reload">⟳</text>
    </view>
    <view class="filter-bar">
      <view class="account-pick" @click="pickAccount">
        <text class="ap-name">{{ accountName || '全部账号' }}</text>
        <text class="ap-arrow">▾</text>
      </view>
    </view>
    <scroll-view scroll-y class="list-area" @scrolltolower="loadMore">
      <view v-if="loading && list.length === 0" class="hint">加载中...</view>
      <view v-if="!loading && list.length === 0" class="empty">
        <text class="empty-ico">🎧</text>
        <text class="empty-txt">暂无 AI 客服接管记录</text>
      </view>
      <view class="card-g cs-card" v-for="(c, i) in list" :key="c.id || i" @click="openSession(c)">
        <view class="cc-head">
          <view class="cc-avatar">{{ (c.buyerNickname || c.buyerName || '买')[0] }}</view>
          <view class="cc-info">
            <view class="cc-name">{{ c.buyerNickname || c.buyerName || '闲鱼买家' }}</view>
            <view class="cc-sub">AI 已接管 <text class="num">{{ c.messageCount || c.totalCount || 0 }}</text> 条对话</view>
          </view>
          <view class="pill" :class="statusPillClass(c.status)"><text>{{ statusLabel(c.status) }}</text></view>
        </view>
        <view class="cc-last" v-if="c.lastMessage || c.latestMessage">{{ c.lastMessage || c.latestMessage }}</view>
        <view class="cc-time">{{ formatTime(c.lastMessageAt || c.updatedAt || c.createdAt) }}</view>
      </view>
      <view v-if="loadingMore" class="hint">加载中...</view>
      <view v-if="noMore && list.length > 0" class="hint">— 已到底 —</view>
    </scroll-view>
  </view>
</template>

<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { getCsSessions } from '@/api/ai'
import { useAccountStore } from '@/store/modules/account'

const accountStore = useAccountStore()
const list = ref<any[]>([])
const loading = ref(false)
const loadingMore = ref(false)
const noMore = ref(false)
const page = ref(1)
const pageSize = 20
const accountName = ref('')

function accountLabel(a: any) {
  return a?.nickname || a?.accountName || a?.username || `账号 ${a?.id ?? ''}`
}

const STATUS_MAP: Record<string, { label: string; cls: string }> = {
  ACTIVE: { label: '服务中', cls: 'pill-success' },
  CLOSED: { label: '已结束', cls: 'pill-muted' },
  BLOCKED: { label: '已拦截', cls: 'pill-warning' },
}
function statusLabel(s: any) { return STATUS_MAP[s]?.label || s || '未知' }
function statusPillClass(s: any) { return STATUS_MAP[s]?.cls || 'pill-muted' }

onMounted(async () => {
  if (!accountStore.list.length) {
    await accountStore.fetchList().catch(() => {})
  }
  if (accountStore.current) {
    accountName.value = accountLabel(accountStore.current)
  } else {
    accountName.value = '全部账号'
  }
  await reload()
})

async function reload() { page.value = 1; noMore.value = false; list.value = []; await load() }
async function load() {
  if (page.value === 1) loading.value = true; else loadingMore.value = true
  try {
    const acc = accountStore.current?.id
    const res: any = await getCsSessions(acc ? acc : undefined)
    const data = res?.data || res
    const rows = Array.isArray(data) ? data : (data?.records || [])
    if (page.value === 1) list.value = rows; else list.value.push(...rows)
    if (rows.length < pageSize) noMore.value = true
  } catch (e: any) { uni.showToast({ title: e?.message || '加载失败', icon: 'none' }) }
  finally { loading.value = false; loadingMore.value = false }
}
async function loadMore() { if (loadingMore.value || noMore.value) return; page.value += 1; await load() }

async function pickAccount() {
  try {
    if (!accountStore.list.length) {
      await accountStore.fetchList()
    }
  } catch (e: any) {
    uni.showToast({ title: e?.message || '账号列表加载失败', icon: 'none' })
    return
  }
  const items = accountStore.list || []
  if (!items.length) {
    uni.showToast({ title: '暂无可用账号', icon: 'none' })
    return
  }
  const labels = ['全部账号', ...items.map((a: any) => accountLabel(a))]
  uni.showActionSheet({
    itemList: labels,
    success: async (res) => {
      if (res.tapIndex === 0) {
        await accountStore.clearAccount()
        accountName.value = '全部账号'
        await reload()
        return
      }
      const picked = items[res.tapIndex - 1]
      if (!picked) return
      await accountStore.setCurrent(picked)
      accountName.value = accountLabel(picked)
      await reload()
    },
  })
}
function openSession(c: any) {
  const sessionId = c.sessionId || c.id
  const accountId = c.accountId
  if (sessionId && accountId) {
    uni.navigateTo({ url: `/packages/messages/chat/index?accountId=${accountId}&sessionId=${sessionId}&userName=${encodeURIComponent(c.buyerNickname || c.buyerName || '买家')}` })
  }
}
function formatTime(s: string) { return s ? s.replace('T', ' ').slice(0, 16) : '' }
function goBack() { uni.navigateBack() }
</script>

<style scoped lang="scss">
.page-cs { min-height: 100vh; background: $canvas-soft; display: flex; flex-direction: column; }
.ph-back { display: flex; align-items: center; gap: 8rpx; font-size: 28rpx; color: $primary; font-weight: 600; }
.ph-arrow { font-size: 36rpx; font-weight: 300; }
.ph-title-wrap { flex: 1; }
.filter-bar { padding: $s-md $s-lg; background: $canvas; border-bottom: 1rpx solid $hairline; flex-shrink: 0; }
.account-pick { display: flex; align-items: center; justify-content: space-between; padding: 16rpx 24rpx; background: $canvas-soft; border: 1rpx solid $hairline; border-radius: $r-md; }
.ap-name { font-size: 26rpx; color: $ink; }
.ap-arrow { font-size: 24rpx; color: $ink-3; }
.list-area { flex: 1; padding: $s-lg; }
.cs-card { padding: $s-lg; }
.cc-head { display: flex; align-items: center; gap: 20rpx; }
.cc-avatar { width: 72rpx; height: 72rpx; border-radius: 50%; background: $primary-tint; color: $primary; display: flex; align-items: center; justify-content: center; font-size: $text-md; font-weight: 600; flex-shrink: 0; }
.cc-info { flex: 1; }
.cc-name { font-size: $text-md; font-weight: 600; color: $ink; }
.cc-sub { font-size: $text-xs; color: $ink-3; margin-top: 6rpx; }
.cc-last { font-size: 24rpx; color: $ink-3; margin-top: $s-md; padding: $s-md 20rpx; background: $canvas-soft; border-radius: $r-sm; border-left: 4rpx solid $primary; }
.cc-time { font-size: 20rpx; color: $ink-4; margin-top: 12rpx; }
</style>