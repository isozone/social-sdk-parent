<template>
  <view class="pg">
    <view class="pg-header">
      <view class="ph-back" @click="goBack"><text class="ph-arrow">‹</text><text>返回</text></view>
      <text class="ph-title">评价详情</text>
    </view>

    <scroll-view scroll-y class="pg-body">
      <view v-if="loading" class="hint">加载中...</view>
      <view v-if="!loading && !data" class="hint">未找到该评价</view>
      <view v-if="!loading && data">
        <view class="card-g product-card">
          <view class="pc-title">{{ data.productTitle || '订单评价' }}</view>
          <view class="pc-sub">买家：{{ data.buyerName || '买家' }}<template v-if="data.orderId"> · 订单 <text class="num">#{{ data.orderId }}</text></template></view>
        </view>

        <view class="sec">
          <text class="sec-title">买家评价</text>
        </view>
        <view class="card-g">
          <view class="rating-row">
            <template v-if="data.rating > 0">
              <text v-for="i in 5" :key="i" class="star" :class="{ on: i <= data.rating }">★</text>
              <text class="rating-num num">{{ data.rating }}.0</text>
            </template>
            <text v-else class="rc-nostar">未评价 / 无评分</text>
          </view>
          <view class="review-content">{{ data.content || '买家未留言' }}</view>
          <view class="review-time num">{{ data.timeDesc || formatTime(data.createdAt) }}</view>
        </view>

        <view v-if="data.status === 'PENDING'">
          <view class="sec"><text class="sec-title">回复评价</text></view>
          <view class="card-g">
            <textarea v-model="replyContent" class="field-textarea" placeholder="感谢买家的支持，主动回复可提升复购..." maxlength="500" />
            <view class="field-count">{{ replyContent.length }} / 500</view>
            <view class="rating-pick">
              <text class="rp-label">卖家评分</text>
              <view class="rp-stars">
                <text v-for="i in 5" :key="i" class="star big" :class="{ on: i <= myRating }" @click="myRating = i">★</text>
              </view>
            </view>
            <view class="btn-primary" @click="submitReview">提交评价</view>
            <view class="hint" v-if="!data.orderId">未匹配到订单号，回复/退款功能不可用</view>
          </view>
        </view>

        <view v-if="data.status === 'PENDING' && data.orderId">
          <view class="sec"><text class="sec-title">申请退款</text></view>
          <view class="card-g">
            <input v-model="refundReason" class="field-input" placeholder="退款原因（如：商品瑕疵、买家协商）" />
            <view class="btn-danger" @click="applyRefund">申请退款</view>
          </view>
        </view>

        <view v-if="data.status === 'REVIEWED'">
          <view class="sec"><text class="sec-title">已回复</text></view>
          <view class="card-g"><view class="review-content">{{ data.content || '—' }}</view></view>
        </view>

        <view v-if="data.status === 'REFUNDED'">
          <view class="sec"><text class="sec-title">退款状态</text></view>
          <view class="card-g"><view class="refund-info">该订单已退款，评价已关闭</view></view>
        </view>
        <view style="height: 40rpx"></view>
      </view>
    </scroll-view>
  </view>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { getList, submitReview, refund } from '@/api/reviews'
import type { ReviewItem } from '@/api/reviews'
import { api } from '@/api/request'

const data = ref<ReviewItem | null>(null)
const loading = ref(false)
const reviewId = ref<number>(0)
const replyContent = ref('')
const myRating = ref(5)
const refundReason = ref('')

onLoad(async (options: any) => {
  reviewId.value = Number(options?.id || 0)
  await load()
})

async function load() {
  loading.value = true
  try {
    // 先取账号列表，取第一个账号的 id；按 accountId 拉全量评价列表，再在本地按 rateId 精确匹配
    let accountId = 0
    try {
      const accountsRes: any = await api.get('/api/mini/accounts', undefined, false)
      const accounts = Array.isArray(accountsRes) ? accountsRes : (accountsRes?.records || [])
      if (accounts.length) accountId = accounts[0]?.id || 0
    } catch {}
    if (!accountId) { loading.value = false; return }
    const res = await getList({ accountId, pageSize: 50 })
    const rows = res?.records || []
    data.value = rows.find((x: ReviewItem) => x.id === reviewId.value) || (rows.length ? rows[0] : null)
    if (data.value) replyContent.value = data.value.content || ''
  } catch (e: any) { uni.showToast({ title: e?.message || '加载失败', icon: 'none' }) }
  finally { loading.value = false }
}

async function submitReview() {
  if (!data.value?.orderId) { uni.showToast({ title: '缺少订单号', icon: 'none' }); return }
  if (!replyContent.value && myRating.value === 5) { uni.showToast({ title: '请设置评分或填写内容', icon: 'none' }); return }
  uni.showLoading({ title: '提交中...' })
  try {
    await submitReview(Number(data.value.orderId), { reviewId: reviewId.value, content: replyContent.value || undefined, rating: myRating.value })
    uni.showToast({ title: '已提交', icon: 'success' })
    await load()
  } catch (e: any) { uni.showToast({ title: e?.message || '提交失败', icon: 'none' }) }
  finally { uni.hideLoading() }
}

async function applyRefund() {
  if (!data.value?.orderId) { uni.showToast({ title: '缺少订单号', icon: 'none' }); return }
  if (!refundReason.value) { uni.showToast({ title: '请填写退款原因', icon: 'none' }); return }
  uni.showModal({
    title: '确认退款', content: '退款后评价将关闭，且无法撤销', success: async r => {
      if (!r.confirm) return
      uni.showLoading({ title: '处理中...' })
      try {
        await refund({ orderId: String(data.value!.orderId), reason: refundReason.value })
        uni.showToast({ title: '退款已申请', icon: 'success' })
        await load()
      } catch (e: any) { uni.showToast({ title: e?.message || '操作失败', icon: 'none' }) }
      finally { uni.hideLoading() }
    }
  })
}

function formatTime(s?: string) { return s ? String(s).replace('T', ' ').slice(0, 16) : '' }
function goBack() { uni.navigateBack() }
</script>

<style scoped lang="scss">
.pg { min-height: 100vh; background: $canvas-soft; display: flex; flex-direction: column; }
.ph-back { display: flex; align-items: center; gap: 6rpx; font-size: 28rpx; color: $primary; font-weight: 600; }
.ph-arrow { font-size: 36rpx; font-weight: 300; }
.pg-body { flex: 1; padding: 20rpx $s-lg; }
.hint { text-align: center; font-size: 22rpx; color: $ink-3; padding: 40rpx 0; }
.product-card { padding: 24rpx; }
.pc-title { font-size: 30rpx; font-weight: 600; color: $ink; }
.pc-sub { font-size: 22rpx; color: $ink-3; margin-top: 8rpx; }
.sec { margin: 24rpx 0 12rpx; }
.sec-title { font-size: 24rpx; color: $ink-2; font-weight: 600; }
.rating-row { display: flex; align-items: center; gap: 8rpx; }
.star { font-size: 28rpx; color: $ink-4; }
.star.on { color: $warning; }
.star.big { font-size: 40rpx; }
.rating-num { font-size: 28rpx; font-weight: 600; color: $warning; margin-left: 8rpx; }
.rc-nostar { font-size: 24rpx; color: $ink-3; }
.review-content { font-size: 26rpx; color: $ink; margin-top: 12rpx; line-height: 1.6; }
.review-time { font-size: 20rpx; color: $ink-4; margin-top: 12rpx; }
.field-textarea { width: 100%; min-height: 120rpx; padding: 16rpx; background: $canvas-soft; border-radius: $r-sm; font-size: 26rpx; }
.field-count { font-size: 20rpx; color: $ink-4; text-align: right; margin-top: 4rpx; }
.rating-pick { display: flex; align-items: center; gap: 12rpx; margin-top: 16rpx; }
.rp-label { font-size: 24rpx; color: $ink-2; }
.rp-stars { display: flex; gap: 4rpx; }
.btn-primary { margin-top: 20rpx; height: 72rpx; line-height: 72rpx; text-align: center; background: $primary; color: $on-primary; border-radius: $r-md; font-size: 28rpx; font-weight: 600; }
.btn-danger { margin-top: 20rpx; height: 72rpx; line-height: 72rpx; text-align: center; background: $danger-tint; color: $danger; border-radius: $r-md; font-size: 28rpx; font-weight: 600; }
.field-input { width: 100%; height: 72rpx; padding: 0 20rpx; background: $canvas-soft; border-radius: $r-sm; font-size: 26rpx; box-sizing: border-box; }
.refund-info { font-size: 26rpx; color: $danger; padding: 20rpx; background: $danger-tint; border-radius: $r-md; }
</style>
