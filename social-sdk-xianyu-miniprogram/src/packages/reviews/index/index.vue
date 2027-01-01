<template>
  <view class="pg">
    <view class="pg-header">
      <view class="ph-back" @click="goBack"><text class="ph-arrow">‹</text><text>返回</text></view>
      <text class="ph-title">评价退款</text>
    </view>

    <view class="seg-bar">
      <view class="seg-btn" :class="{ active: filter === 'ALL' }" @click="switchFilter('ALL')">全部</view>
      <view class="seg-btn" :class="{ active: filter === 'PENDING' }" @click="switchFilter('PENDING')">待处理</view>
      <view class="seg-btn" :class="{ active: filter === 'REVIEWED' }" @click="switchFilter('REVIEWED')">已评价</view>
      <view class="seg-btn" :class="{ active: filter === 'REFUNDED' }" @click="switchFilter('REFUNDED')">已退款</view>
    </view>

    <scroll-view scroll-y class="list-area" @scrolltolower="loadMore">
      <view v-if="loading && list.length === 0" class="hint">加载中...</view>
      <view v-if="!loading && list.length === 0" class="empty">
        <text class="empty-ico">💬</text>
        <text class="empty-txt">{{ filter === 'ALL' ? '暂无评价记录' : '该筛选下暂无评价' }}</text>
      </view>

      <view class="card-g review-card" v-for="r in list" :key="r.id" @click="openDetail(r)">
        <view class="rc-head">
          <view class="rc-rating">
            <template v-if="r.rating > 0">
              <text v-for="i in 5" :key="i" class="star" :class="{ on: i <= r.rating }">★</text>
            </template>
            <text v-else class="rc-nostar">未评价</text>
          </view>
          <view :class="['pill', 'rc-' + r.status.toLowerCase()]">{{ statusLabel(r.status) }}</view>
        </view>
        <view class="rc-product">{{ r.productTitle || '订单评价' }}</view>
        <view class="rc-content" v-if="r.content">「{{ r.content }}」</view>
        <view class="rc-content empty" v-else>买家未留言</view>
        <view class="rc-meta">
          <text class="rc-buyer">{{ r.buyerName || '买家' }}</text>
          <text class="rc-time num">{{ r.timeDesc || formatTime(r.createdAt) }}</text>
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
import { getList } from '@/api/reviews'
import type { ReviewItem } from '@/api/reviews'

const list = ref<ReviewItem[]>([])
const loading = ref(false)
const loadingMore = ref(false)
const noMore = ref(false)
const page = ref(1)
const pageSize = 20
const filter = ref<'ALL' | 'PENDING' | 'REVIEWED' | 'REFUNDED'>('ALL')

onMounted(() => reload())

async function reload() {
  page.value = 1; noMore.value = false; list.value = []
  await load()
}

async function load() {
  if (page.value === 1) loading.value = true; else loadingMore.value = true
  try {
    const params: any = { page: page.value, pageSize }
    const res = await getList(params)
    let rows = res?.records || []
    // 后端 /reviews 列表不支持 status 过滤，客户端过滤
    if (filter.value !== 'ALL') rows = rows.filter((x: any) => x.status === filter.value)
    if (page.value === 1) list.value = rows; else list.value.push(...rows)
    noMore.value = true // rate.list 不分页透传，按单页拉取
  } catch (e: any) { uni.showToast({ title: e?.message || '加载失败', icon: 'none' }) }
  finally { loading.value = false; loadingMore.value = false }
}

async function loadMore() { if (loadingMore.value || noMore.value) return; page.value += 1; await load() }

function switchFilter(f: any) { if (filter.value === f) return; filter.value = f; reload() }

function openDetail(r: ReviewItem) { uni.navigateTo({ url: `/packages/reviews/detail/index?id=${r.id}` }) }
function statusLabel(s: string) { return { PENDING: '待评价', REVIEWED: '已评价', REFUNDED: '已退款' }[s] || s }
function formatTime(s: string) { return s ? s.replace('T', ' ').slice(0, 16) : '' }
function goBack() { uni.navigateBack() }
</script>

<style scoped lang="scss">
.pg { min-height: 100vh; background: $canvas-soft; display: flex; flex-direction: column; }
.ph-back { display: flex; align-items: center; gap: 6rpx; font-size: 28rpx; color: $primary; font-weight: 600; }
.ph-arrow { font-size: 36rpx; font-weight: 300; }
.seg-bar { display: flex; gap: 8rpx; padding: 20rpx $s-lg; background: $canvas; border-bottom: 1rpx solid $hairline; flex-shrink: 0; }
.seg-btn { flex: 1; height: 64rpx; line-height: 64rpx; text-align: center; font-size: 22rpx; color: $ink-3; background: $canvas-soft; border-radius: $r-sm; }
.seg-btn.active { background: $primary; color: $on-primary; font-weight: 600; }
.list-area { flex: 1; padding: 20rpx $s-lg; }
.hint { text-align: center; font-size: 22rpx; color: $ink-3; padding: 30rpx 0; }
.empty { display: flex; flex-direction: column; align-items: center; padding: 80rpx 0; gap: 20rpx; }
.empty-ico { font-size: 80rpx; }
.empty-txt { font-size: 24rpx; color: $ink-3; }
.review-card { padding: 28rpx 24rpx; margin-bottom: 16rpx; }
.rc-head { display: flex; align-items: center; justify-content: space-between; }
.rc-rating { display: flex; gap: 4rpx; }
.star { font-size: 28rpx; color: $ink-4; }
.star.on { color: $warning; }
.rc-pending { background: $warning-tint; color: $warning; }
.rc-reviewed { background: $success-tint; color: $success; }
.rc-refunded { background: $danger-tint; color: $danger; }
.rc-product { font-size: 28rpx; font-weight: 600; color: $ink; margin-top: 16rpx; }
.rc-content { font-size: 24rpx; color: $ink-3; margin-top: 8rpx; line-height: 1.5; }
.rc-content.empty { color: $ink-3; font-style: italic; }
.rc-meta { display: flex; align-items: center; justify-content: space-between; margin-top: 16rpx; }
.rc-buyer { font-size: 20rpx; color: $primary; }
.rc-time { font-size: 20rpx; color: $ink-4; }
</style>