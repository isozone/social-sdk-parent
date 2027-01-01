<template>
  <view class="pg">
    <view class="pg-header"><text class="ph-title">订单详情</text></view>

    <scroll-view scroll-y class="content-scroll">
      <view class="pg-body">
        <view v-if="!order.id && !detail" class="hint">加载中…</view>

        <template v-if="order.id || detail">
          <view class="status-banner card-g" :class="statusBannerCls(order.status)">
            <text class="sb-label">{{ statusText(order.status) }}</text>
            <text class="sb-id num">#{{ order.orderId }}</text>
          </view>

          <view class="card-g">
            <text class="card-title">商品信息</text>
            <text class="item-title">{{ order.itemTitle || "-" }}</text>
            <view class="price-row">
              <text class="price num">¥{{ fmtAmount(order.amount) }}</text>
              <text class="pill" :class="order.type === 'SOLD' ? 'pill-success' : ''">{{ order.type === "SOLD" ? "卖出订单" : "买入订单" }}</text>
            </view>
            <view class="meta-row"><text class="k">对方</text><text class="v">{{ order.counterpartyName || "-" }}</text></view>
            <view class="meta-row"><text class="k">商品类型</text><text class="v">{{ order.goodsType === "VIRTUAL" ? "虚拟商品" : "实物商品" }}</text></view>
            <view class="meta-row"><text class="k">下单时间</text><text class="v">{{ fmtTime(order.orderTime) }}</text></view>
            <view class="meta-row" v-if="order.trackingNo"><text class="k">快递单号</text><text class="v">{{ order.trackingNo }}</text></view>
            <view class="meta-row" v-if="order.preRefundStatus"><text class="k">退款状态</text><text class="v">{{ order.preRefundStatus }}</text></view>
          </view>

          <view class="card-g" v-if="detail && detail.product">
            <text class="card-title">关联商品</text>
            <text class="item-title">{{ detail.product.title || detail.product.itemTitle || "-" }}</text>
            <view class="meta-row"><text class="k">价格</text><text class="v num">¥{{ fmtAmount(detail.product.price) }}</text></view>
            <view class="meta-row"><text class="k">状态</text><text class="v">{{ productStatusText(detail.product.status) }}</text></view>
          </view>

          <view class="card-g" v-if="detail && Array.isArray(detail.shipTasks) && detail.shipTasks.length">
            <text class="card-title">自动发货记录</text>
            <view class="ship-item" v-for="(t, i) in detail.shipTasks" :key="i">
              <text class="ship-status" :class="shCls(t.status)">{{ shipStatusText[t.status] || t.status }}</text>
              <text class="ship-time">{{ fmtTime(t.processedAt || t.executeAt) }}</text>
              <text class="ship-err" v-if="t.errorMessage">{{ t.errorMessage }}</text>
            </view>
          </view>

          <view class="btn-group">
            <button v-if="canDeliver" class="btn-primary" @click="openDelivery">填写发货单号</button>
            <button class="btn-secondary" @click="loadAll">刷新</button>
            <navigator url="/pages/orders/list" class="btn-back">返回列表</navigator>
          </view>
        </template>
        <view style="height: 40rpx"></view>
      </view>
    </scroll-view>

    <view v-if="showModal" class="modal-mask" @click="showModal = false">
      <view class="modal-content" @click.stop>
        <text class="modal-title">填写物流单号</text>
        <input v-model="trackingNo" class="inp" placeholder="请输入快递单号" />
        <view class="modal-actions">
          <button class="btn-secondary" @click="showModal = false">取消</button>
          <button class="btn-primary" @click="confirmDelivery">确认发货</button>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref, computed } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { api } from '@/api/request'

const oid = ref(0)
const order = ref<any>({})
const detail = ref<any>(null)
const showModal = ref(false)
const trackingNo = ref("")

onLoad((opt: any) => { oid.value = Number(opt.id); loadAll() })

async function loadAll() {
  if (!oid.value) return
  const [o, d] = await Promise.allSettled([
    api.get(`/api/mini/orders/${oid.value}`, undefined, false),
    api.get(`/api/mini/orders/${oid.value}/detail`, undefined, false)
  ])
  if (o.status === 'fulfilled') order.value = o.value || {}
  if (d.status === 'fulfilled') detail.value = d.value
}

const statusMap: Record<string, string> = {
  CREATED: '待付款', PENDING: '待付款', PAID: '已付款', SHIPPED: '已发货',
  DELIVERED: '已收货', COMPLETED: '已完成', CLOSED: '交易关闭',
  REFUNDING: '退款中', REFUNDED: '已退款'
}
function statusText(s: any) { return statusMap[s] || s || '未知' }
const productStatusMap: Record<string,string> = { ON_SALE:'在售', OFF_SALE:'已下架', SOLD:'已售出', DRAFT:'草稿' }
function productStatusText(s: any) { return productStatusMap[s] || s || '-' }
function statusBannerCls(s: any) {
  if (['COMPLETED','SHIPPED','DELIVERED'].includes(s)) return 'sb-ok'
  if (['CLOSED','REFUNDING','REFUNDED'].includes(s)) return 'sb-close'
  if (['PENDING','CREATED'].includes(s)) return 'sb-pending'
  return 'sb-paid'
}
const canDeliver = computed(() => ['CREATED','PENDING','PAID'].includes(order.value.status) && order.value.type === 'SOLD')

function fmtAmount(a: any) { return a == null ? '0.00' : Number(a).toFixed(2) }
function fmtTime(t: any) { return t ? String(t).slice(0, 16).replace('T', ' ') : '-' }

function shCls(s: string) {
  if (s === 'SUCCESS' || s === 'SENT_PENDING_ACK') return 'sh-ok'
  if (s === 'FAILED' || s === 'RETRY_EXHAUSTED') return 'sh-fail'
  if (s === 'PENDING' || s === 'PROCESSING' || s === 'SKIPPED') return 'sh-pending'
  return ''
}
const shipStatusText: Record<string, string> = {
  PENDING: '待发货', PROCESSING: '处理中', SENT_PENDING_ACK: '已发送待确认',
  SUCCESS: '已发货', FAILED: '发货失败', SKIPPED: '已跳过', RETRY_EXHAUSTED: '重试耗尽'
}

function openDelivery() { trackingNo.value = ''; showModal.value = true }
async function confirmDelivery() {
  if (!trackingNo.value) { uni.showToast({ title: '请填写单号', icon: 'none' }); return }
  try {
    await api.post(`/api/mini/orders/${oid.value}/delivery?trackingNo=${encodeURIComponent(trackingNo.value)}`, undefined, false)
    uni.showToast({ title: '发货成功', icon: 'success' })
    showModal.value = false; await loadAll()
  } catch (e: any) { uni.showToast({ title: e?.message || '发货失败', icon: 'none' }) }
}
</script>

<style scoped lang="scss">
.status-banner { display: flex; align-items: center; justify-content: space-between; }
.sb-label { font-size: 32rpx; font-weight: 800; color: $ink; }
.sb-ok .sb-label { color: $success; }
.sb-close .sb-label { color: $ink-3; }
.sb-pending .sb-label { color: $warning; }
.sb-paid .sb-label { color: $primary; }
.sb-id { font-size: 22rpx; color: $ink-4; font-variant-numeric: tabular-nums; }

.card-title { font-size: 24rpx; font-weight: 700; color: $ink-3; display: block; margin-bottom: 12rpx; letter-spacing: .4rpx; }
.item-title { font-size: 32rpx; font-weight: 700; color: $ink; }
.price-row { display: flex; align-items: center; gap: 12rpx; margin: 12rpx 0; }
.price { font-size: 44rpx; font-weight: 800; color: $danger; font-variant-numeric: tabular-nums; }

.meta-row { display: flex; justify-content: space-between; padding: 14rpx 0; border-bottom: 1rpx solid $hairline; font-size: 24rpx; }
.meta-row:last-child { border-bottom: none; }
.meta-row .k { color: $ink-3; }
.meta-row .v { color: $ink; font-weight: 500; }

.ship-item { display: flex; align-items: center; gap: 16rpx; padding: 10rpx 0; font-size: 24rpx; }
.ship-status { font-size: 20rpx; font-weight: 700; padding: 4rpx 14rpx; border-radius: $r-pill; }
.sh-ok { background: $success-tint; color: $success; }
.sh-fail { background: $danger-tint; color: $danger; }
.sh-pending { background: $warning-tint; color: $warning; }
.ship-time { color: $ink-3; flex: 1; }
.ship-err { color: $danger; font-size: 20rpx; }

.btn-group { display: flex; flex-direction: column; gap: 16rpx; margin-top: 8rpx; }
.btn-back { height: 88rpx; line-height: 88rpx; background: transparent; color: $primary; font-size: 28rpx; font-weight: 600; text-align: center; }

.modal-mask { position: fixed; inset: 0; background: rgba(13,37,61,.45); display: flex; align-items: center; justify-content: center; z-index: 999; }
.modal-content { width: 82%; background: $canvas; border-radius: $r-lg; padding: 36rpx; box-shadow: $shadow-md; }
.modal-title { font-size: 32rpx; font-weight: 700; color: $ink; margin-bottom: 24rpx; display: block; }
.modal-actions { display: flex; gap: 16rpx; margin-top: 28rpx; }
.modal-actions button { flex: 1; }
</style>