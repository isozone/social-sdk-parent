<template>
  <view class="pg">
    <view class="pg-header">
      <view class="ph-back" @click="goBack"><text class="ph-arrow">‹</text><text>返回</text></view>
      <text class="ph-title">钱包</text>
      <text class="ph-refresh" @click="reload">⟳</text>
    </view>

    <scroll-view scroll-y class="pg-body" @scrolltolower="loadMore">
      <view class="card-g" v-if="overview">
        <view class="ov-label">可用余额</view>
        <view class="ov-amount num">¥ {{ formatMoney(overview.withdrawableAmount) }}</view>
        <view class="ov-row">
          <view class="ov-cell">
            <text class="ov-cell-label">总余额</text>
            <text class="ov-cell-value num">¥ {{ formatMoney(overview.balance) }}</text>
          </view>
          <view class="ov-cell">
            <text class="ov-cell-label">冻结</text>
            <text class="ov-cell-value num">¥ {{ formatMoney(overview.frozenAmount) }}</text>
          </view>
        </view>
        <view class="ov-sync" v-if="overview.lastSyncedAt">同步于 {{ formatTime(overview.lastSyncedAt) }}</view>
      </view>

      <view class="sec">
        <text class="sec-title">交易明细</text>
        <text class="sec-action num" v-if="list.length">共 {{ total }} 条</text>
      </view>

      <view v-if="loading && list.length === 0" class="hint">加载中...</view>
      <view v-if="!loading && list.length === 0" class="empty">
        <text class="empty-ico">💰</text>
        <text class="empty-txt">暂无交易记录</text>
      </view>

      <view class="card-g tx-card" v-for="t in list" :key="t.id">
        <view class="tx-icon" :class="t.amount >= 0 ? 'in' : 'out'">{{ t.amount >= 0 ? '↓' : '↑' }}</view>
        <view class="tx-info">
          <view class="tx-top">
            <text class="tx-type">{{ typeLabel(t.type) }}<text v-if="t.bizType" class="tx-biz"> · {{ t.bizType }}</text></text>
            <text class="tx-amount num" :class="t.amount >= 0 ? 'in' : 'out'">{{ t.amount >= 0 ? '+' : '' }}¥ {{ formatMoney(t.amount) }}</text>
          </view>
          <view class="tx-bottom">
            <text class="tx-desc">{{ t.description || '—' }}</text>
            <text class="tx-time">{{ formatTime(t.transactionTime || t.occurredAt) }}</text>
          </view>
        </view>
      </view>

      <view v-if="loadingMore" class="hint">加载中...</view>
      <view v-if="noMore && list.length > 0" class="hint">— 已到底 —</view>
      <view style="height: 40rpx"></view>
    </scroll-view>
  </view>
</template>

<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { getWalletOverview, getTransactions } from '@/api/wallet'
import type { WalletOverview, TransactionItem } from '@/types/wallet'

const overview = ref<WalletOverview | null>(null)
const list = ref<TransactionItem[]>([])
const loading = ref(false)
const loadingMore = ref(false)
const noMore = ref(false)
const total = ref(0)
const page = ref(1)
const pageSize = 20

onMounted(() => reload())

async function reload() {
  page.value = 1
  noMore.value = false
  list.value = []
  await Promise.all([loadOverview(), load()])
}

async function loadOverview() {
  try {
    overview.value = await getWalletOverview()
  } catch {}
}

async function load() {
  if (page.value === 1) loading.value = true
  else loadingMore.value = true
  try {
    const res = await getTransactions({ page: page.value, pageSize })
    const rows = res?.records || []
    total.value = res?.total || rows.length
    if (page.value === 1) list.value = rows
    else list.value.push(...rows)
    if (rows.length < pageSize) noMore.value = true
  } catch (e: any) {
    uni.showToast({ title: e?.message || '加载失败', icon: 'none' })
  } finally {
    loading.value = false
    loadingMore.value = false
  }
}

async function loadMore() {
  if (loadingMore.value || noMore.value) return
  page.value += 1
  await load()
}

function formatMoney(n: number) {
  return (Number(n) || 0).toFixed(2)
}

function formatTime(s: string) {
  if (!s) return ''
  return s.replace('T', ' ').slice(0, 16)
}

function typeLabel(t?: string) {
  if (!t || t === 'UNKNOWN') return '交易'
  const m: Record<string, string> = { INCOME: '收入', EXPENSE: '支出', TRANSFER: '转账', REFUND: '退款', WITHDRAW: '提现', ADJUST: '调整' }
  return m[t] || t
}

function goBack() { uni.navigateBack() }
</script>

<style scoped lang="scss">
.pg { min-height: 100vh; background: $canvas-soft; }
.ph-back { display: flex; align-items: center; gap: 6rpx; font-size: 28rpx; color: $primary; font-weight: 600; }
.ph-arrow { font-size: 36rpx; font-weight: 300; }
.ph-refresh { font-size: 34rpx; color: $primary; width: 60rpx; text-align: right; }
.ov-label { font-size: 24rpx; color: $ink-3; }
.ov-amount { font-size: 56rpx; font-weight: 700; color: $ink; margin: 8rpx 0 20rpx; }
.ov-row { display: flex; gap: 16rpx; }
.ov-cell { flex: 1; background: $canvas-soft; border: 1rpx solid $hairline; border-radius: $r-sm; padding: 16rpx; }
.ov-cell-label { font-size: 20rpx; color: $ink-3; display: block; margin-bottom: 4rpx; }
.ov-cell-value { font-size: 28rpx; font-weight: 700; color: $ink; }
.ov-sync { font-size: 20rpx; color: $ink-4; margin-top: 16rpx; }
.tx-card { display: flex; align-items: center; gap: 16rpx; padding: $s-lg; }
.tx-icon { width: 64rpx; height: 64rpx; border-radius: $r-md; display: flex; align-items: center; justify-content: center; font-size: 32rpx; flex-shrink: 0; }
.tx-icon.in { background: $success-tint; color: $success; }
.tx-icon.out { background: $danger-tint; color: $danger; }
.tx-info { flex: 1; min-width: 0; }
.tx-top { display: flex; justify-content: space-between; align-items: center; }
.tx-type { font-size: 24rpx; color: $ink-2; font-weight: 600; }
.tx-amount { font-size: 30rpx; font-weight: 700; }
.tx-amount.in { color: $success; }
.tx-amount.out { color: $ink; }
.tx-bottom { display: flex; justify-content: space-between; margin-top: 6rpx; }
.tx-desc { font-size: 22rpx; color: $ink-3; flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.tx-time { font-size: 20rpx; color: $ink-4; margin-left: 12rpx; }
</style>
