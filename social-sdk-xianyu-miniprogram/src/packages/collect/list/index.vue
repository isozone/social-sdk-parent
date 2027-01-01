<template>
  <view class="pg">
    <view class="pg-header">
      <text class="ph-title">收藏关注</text>
      <view class="ph-spacer"></view>
      <button class="ph-refresh" size="mini" @tap="load(true)">刷新</button>
    </view>
 
    <scroll-view v-if="loaded" scroll-y class="pg-body" :scroll-into-view="scrollInto" :scroll-with-animation="true">
      <view class="card-g" id="sec-account">
        <view class="card-title-row"><text class="sec-title">账号</text><text class="sub-hint">{{ accounts.length }} 个</text></view>
        <view class="acc-chips" v-if="accounts.length">
          <view v-for="a in accounts" :key="a.accountId" class="acc-chip" :class="{ active: a.accountId === currentAccountId }" @tap="switchAccount(a.accountId)"><text>{{ a.displayName || a.accountName || a.accountId }}</text></view>
        </view>
        <view v-else class="hint-line">未找到可用账号</view>
      </view>
 
      <view class="card-g" id="sec-stats">
        <text class="sec-title">概览</text>
        <view class="hero-grid">
          <view class="hero-cell"><text class="hero-num num">{{ stats.items ?? 0 }}</text><text class="hero-label">商品</text></view>
          <view class="hero-cell"><text class="hero-num num">{{ stats.users ?? 0 }}</text><text class="hero-label">用户</text></view>
          <view class="hero-cell"><text class="hero-num num">{{ stats.shops ?? 0 }}</text><text class="hero-label">店铺</text></view>
          <view class="hero-cell"><text class="hero-num num">{{ stats.priceDrop ?? 0 }}</text><text class="hero-label">降价</text></view>
          <view class="hero-cell"><text class="hero-num num">{{ stats.offSale ?? 0 }}</text><text class="hero-label">下架</text></view>
          <view class="hero-cell"><text class="hero-num num">{{ stats.trackingEnabled ?? 0 }}</text><text class="hero-label">跟踪中</text></view>
        </view>
      </view>
 
      <view class="card-g" id="sec-list">
        <view class="card-title-row"><text class="sec-title">收藏列表</text><text class="sub-hint">共 {{ total }}</text></view>
        <view v-if="loadingList" class="hint-line">加载中…</view>
        <view v-else-if="!list.length" class="hint-line">暂无收藏记录</view>
        <view v-else class="list-wrap">
          <view class="fav-item" v-for="it in list" :key="it.id">
            <image v-if="it.targetImage" :src="it.targetImage" class="fav-img" mode="aspectFill" />
            <view class="fav-body">
              <view class="fav-top"><text class="fav-name">{{ it.targetName || it.targetId }}</text><text class="pill" :class="favStatusCls(it)">{{ favStatusText(it) }}</text></view>
              <text class="fav-meta">¥{{ it.currentPrice ?? it.targetPrice ?? "-" }} · 更新于 {{ shortTime(it.lastTrackedAt || it.priceUpdatedAt || it.updatedAt) }}</text>
            </view>
          </view>
        </view>
      </view>
 
      <view class="card-g" id="sec-events">
        <text class="sec-title">变动记录</text>
        <view v-if="!events.length" class="hint-line">暂无变动</view>
        <view v-else class="event-list"><view class="event-row" v-for="ev in events" :key="ev.id"><text class="ev-type">{{ eventLabel(ev.eventType) }}</text><text class="ev-detail">{{ ev.detail || ev.message || "-" }}</text><text class="ev-time num">{{ shortTime(ev.createdAt) }}</text></view></view>
      </view>
      <view style="height:40rpx"></view>
    </scroll-view>
 
    <view v-else class="pg-body"><view class="empty"><text class="empty-ico">📦</text><text class="empty-txt">加载中…</text></view></view>
  </view>
</template>
 
<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { api } from '@/api/request'

const accounts = ref<any[]>([])
const currentAccountId = ref<number>(0)
const stats = ref<any>({})
const list = ref<any[]>([])
const events = ref<any[]>([])
const total = ref(0)
const loadingList = ref(false)
const loaded = ref(false)
const scrollInto = ref("")

async function loadAccounts() {
  try {
    const res: any = await api.get('/api/mini/accounts', undefined, false)
    accounts.value = Array.isArray(res) ? res : (res?.records || [])
    if (accounts.value.length && !currentAccountId.value) currentAccountId.value = accounts.value[0].id
  } catch { accounts.value = [] }
}

async function loadAll() {
  if (!currentAccountId.value) { loaded.value = true; return }
  const [s, l, e] = await Promise.all([
    api.get('/api/mini/collect/stats', { accountId: currentAccountId.value }, false).catch(() => ({})),
    api.get('/api/mini/collect', { accountId: currentAccountId.value, page: 1, size: 20 }, false).catch(() => ({ records: [], total: 0 })),
    api.get('/api/mini/collect/events', { accountId: currentAccountId.value, page: 1, size: 10 }, false).catch(() => ({ records: [] })),
  ])
  stats.value = s || {}
  list.value = l?.records || (Array.isArray(l) ? l : [])
  total.value = l?.total ?? list.value.length
  events.value = e?.records || (Array.isArray(e) ? e : [])
}

async function switchAccount(id: number) {
  if (id === currentAccountId.value) return
  currentAccountId.value = id
  loadingList.value = true
  await loadAll()
  loadingList.value = false
}

function favStatusCls(it: any): string { const s = it.targetStatus; if (s === "ON_SALE") return "pill-success"; if (s === "OFF_SALE" || s === "SOLD" || s === "DELETED") return "pill-warning"; return "pill-muted" }
function favStatusText(it: any): string { const m: Record<string, string> = { ON_SALE: "在售", OFF_SALE: "已下架", SOLD: "已售出", DELETED: "已删除", UNKNOWN: "状态未知", FOLLOWING: "关注中", MUTUAL: "互相关注", NOT_FOLLOWING: "未关注" }; return m[it.targetStatus] || it.targetStatus || "未知" }
function eventLabel(t: string) { const m: Record<string, string> = { PRICE_DROP: "降价", PRICE_RISE: "涨价", OFF_SALE: "下架", BACK_ON_SALE: "恢复在售", SOLD: "已售出", DELETED: "已删除", FOLLOW_CHANGED: "关注变化" }; return m[t] || t || "变动" }
function shortTime(d: string) { if (!d) return "-"; return String(d).replace("T", " ").slice(5, 16) }

async function load(force = false) {
  if (force) { loadingList.value = true }
  if (!accounts.value.length) await loadAccounts()
  await loadAll()
  loadingList.value = false
  loaded.value = true
}

onMounted(() => load(true))
</script>
 
<style scoped lang="scss">
.pg .ph-title { font-size: 32rpx; font-weight: 700; color: $ink; }
.pg .ph-spacer { flex: 1; }
.pg .ph-refresh { font-size: 24rpx; color: $primary; background: $canvas; border: 1rpx solid $hairline; border-radius: $r-pill; padding: 8rpx 24rpx; }
.pg-body { padding: $s-lg; height: calc(100vh - 120rpx); }
.card-g { background: $canvas; border: 1rpx solid $hairline; border-radius: $r-lg; padding: 24rpx; margin-top: 16rpx; box-shadow: $shadow-sm; }
.card-g:first-of-type { margin-top: 0; }
.card-title-row { display: flex; justify-content: space-between; align-items: center; margin-bottom: 16rpx; }
.sec-title { font-size: 28rpx; font-weight: 600; color: $ink; }
.sub-hint { font-size: 22rpx; color: $ink-3; }
.acc-chips { display: flex; gap: 12rpx; flex-wrap: wrap; }
.acc-chip { padding: 10rpx 20rpx; border-radius: $r-pill; background: $canvas-soft; font-size: 24rpx; color: $ink-2; }
.acc-chip.active { background: $primary; color: $on-primary; font-weight: 600; }
.hero-grid { display: grid; grid-template-columns: repeat(3,1fr); gap: 16rpx; margin-top: 12rpx; }
.hero-cell { background: $canvas-soft; border-radius: $r-md; padding: 20rpx; display: flex; flex-direction: column; align-items: center; gap: 6rpx; }
.hero-num { font-size: 40rpx; font-weight: 700; color: $ink; }
.hero-label { font-size: 24rpx; color: $ink-3; }
.hint-line { font-size: 24rpx; color: $ink-3; padding: 20rpx 0; text-align: center; }
.fav-item { display: flex; gap: 16rpx; padding: 16rpx 0; border-bottom: 1rpx solid $hairline; }
.fav-item:last-child { border-bottom: none; }
.fav-img { width: 96rpx; height: 96rpx; border-radius: $r-sm; flex-shrink: 0; background: $canvas-soft; }
.fav-body { flex: 1; min-width: 0; }
.fav-top { display: flex; align-items: center; gap: 8rpx; margin-bottom: 6rpx; }
.fav-name { font-size: 26rpx; font-weight: 600; color: $ink; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; flex: 1; }
.fav-meta { font-size: 22rpx; color: $ink-3; }
.event-row { display: flex; gap: 12rpx; align-items: center; padding: 12rpx 0; border-bottom: 1rpx solid $hairline; font-size: 24rpx; }
.event-row:last-child { border-bottom: none; }
.ev-type { font-weight: 600; color: $primary; width: 120rpx; flex-shrink: 0; }
.ev-detail { flex: 1; color: $ink-2; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.ev-time { color: $ink-3; font-size: 22rpx; }
.empty { text-align: center; padding: 80rpx 0; }
.empty-ico { font-size: 72rpx; display: block; margin-bottom: 16rpx; }
.empty-txt { font-size: 26rpx; color: $ink-3; }
</style>