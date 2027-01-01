<template>
  <view class="pg">
    <view class="pg-header">
      <text class="ph-title">订单管理</text>
      <view class="ph-spacer"></view>
      <button class="btn-ghost" @click="sync">同步</button>
    </view>

    <scroll-view scroll-y class="content-scroll">
      <view class="pg-body">
        <view class="tabs-row">
          <view class="tab-item" :class="{ active: currentType === 'all' }" @click="switchType('all')">全部</view>
          <view class="tab-item" :class="{ active: currentType === 'SOLD' }" @click="switchType('SOLD')">卖出</view>
          <view class="tab-item" :class="{ active: currentType === 'BOUGHT' }" @click="switchType('BOUGHT')">买入</view>
        </view>

        <view class="status-filter">
          <picker :range="statusOptions" :value="statusIndex" @change="onStatusChange">
            <view class="status-picker"><text>{{ statusLabel }}</text><text class="sp-icon">▾</text></view>
          </picker>
        </view>

        <view v-if='loading && filteredOrders.length === 0' class='hint'>加载中…</view>
        <view v-if='!loading && filteredOrders.length === 0' class='empty'>
          <text class='empty-ico'>📦</text>
          <text class='empty-txt'>暂无订单</text>
        </view>

        <view class='order-card' v-for='o in filteredOrders' :key='o.id' @click='goDetail(o.id)'>
          <view class='oc-top'>
            <text class='pill' :class='o.type === "SOLD" ? "pill-success" : ""'>{{ o.type === "SOLD" ? "卖出" : "买入" }}</text>
            <text class='oc-title' :class='{ closed: ["CLOSED","REFUNDED","REFUNDING"].includes(o.status) }'>{{ o.itemTitle || "商品订单" }}</text>
          </view>
          <view class='oc-mid'>
            <view class='oc-price-col'>
              <text class='oc-amount num'>¥{{ fmtAmount(o.amount) }}</text>
              <text class='oc-counterparty'>{{ o.counterpartyName || "未知对方" }}</text>
            </view>
            <view class='oc-info'>
              <text class='oc-id'>{{ o.orderId }}</text>
              <text class='oc-time'>{{ fmtTime(o.orderTime) }}</text>
              <text v-if='o.goodsType' class='oc-goods'>{{ o.goodsType === "VIRTUAL" ? "虚拟" : "实物" }}</text>
            </view>
          </view>
          <view class='oc-bottom'>
            <text class='oc-status pill' :class='statusPillCls(o.status)'>{{ statusText(o.status) }}</text>
            <text v-if='o.trackingNo' class='oc-tracking'>单号 {{ o.trackingNo }}</text>
            <text v-if='o.requireVirtualShip && o.type === "SOLD" && pendingStatuses.includes(o.status)' class='oc-virtual'>待虚拟发货 ›</text>
          </view>
        </view>

        <view v-if='loading' class='hint'>加载更多…</view>
        <view v-if='noMore && orders.length > 0' class='end-hint'>— 已到底 —</view>
        <view style='height: 40rpx'></view>
      </view>
    </scroll-view>

    <view v-if='showDeliveryModal' class='modal-mask' @click='showDeliveryModal = false'>
      <view class='modal-content' @click.stop>
        <text class='modal-title'>填写物流单号</text>
        <input v-model='deliveryOrderTracking' class='inp' placeholder='请输入快递单号' />
        <view class='modal-actions'>
          <button class='btn-secondary' @click='showDeliveryModal = false'>取消</button>
          <button class='btn-primary' @click='confirmDelivery'>确认发货</button>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup lang='ts'>
import { ref, computed, onMounted } from 'vue'
import { api } from '@/api/request'

const orders = ref<any[]>([])
const loading = ref(false)
const noMore = ref(false)
const currentType = ref<'all' | 'SOLD' | 'BOUGHT'>('all')
const statusFilter = ref<string>('')
const page = ref(1)
const pageSize = 20
const currentOrderId = ref(0)
const showDeliveryModal = ref(false)
const deliveryOrderTracking = ref('')

const statusOptions = ['全部状态', 'PENDING', 'PAID', 'SHIPPED', 'COMPLETED', 'REFUNDING', 'REFUNDED', 'CLOSED']
const statusIndex = computed(() => { const v = statusFilter.value === '' ? '全部状态' : statusFilter.value; return Math.max(0, statusOptions.indexOf(v)) })
const statusLabel = computed(() => statusFilter.value || '全部状态')

const statusMap: Record<string, string> = {
  PENDING: '待付款', PAID: '已付款', SHIPPED: '已发货', COMPLETED: '已完成',
  REFUNDING: '退款中', REFUNDED: '已退款', CLOSED: '交易关闭'
}
const pendingStatuses = ['PENDING', 'PAID']

function statusText(s: string): string { return statusMap[s] || s || '未知' }
function statusPillCls(s: string): string {
  if (['COMPLETED','SHIPPED'].includes(s)) return 'pill-success'
  if (['CLOSED','REFUNDING','REFUNDED'].includes(s)) return 'pill-muted'
  if (s === 'PENDING') return 'pill-warning'
  return '' // PAID -> primary tint
}
function fmtAmount(a: any): string { return a == null ? '0.00' : Number(a).toFixed(2) }
function fmtTime(t: any): string { return t ? String(t).slice(0,16).replace('T',' ') : '' }

const filteredOrders = computed(() => {
  if (!statusFilter.value) return orders.value
  return orders.value.filter(o => o.status === statusFilter.value)
})

function switchType(t: 'all' | 'SOLD' | 'BOUGHT') {
  currentType.value = t; statusFilter.value = ''; page.value = 1; noMore.value = false; loadOrders(true)
}
function onStatusChange(e: any) {
  const v = statusOptions[Number(e.detail.value)]
  statusFilter.value = v === '全部状态' ? '' : v
}

async function loadOrders(replace = false) {
  if (noMore.value && !replace) return
  loading.value = true
  try {
    const params: Record<string, any> = { page: page.value, size: pageSize }
    if (currentType.value !== 'all') params.type = currentType.value
    const res: any = await api.get('/api/mini/orders', params, false)
    const rows = res?.records || res?.data?.records || (Array.isArray(res) ? res : [])
    if (replace || page.value === 1) orders.value = rows; else orders.value.push(...rows)
    if (rows.length < pageSize) noMore.value = true
    page.value += 1
  } catch (e: any) { uni.showToast({ title: e?.message || '加载失败', icon: 'none' }) }
  finally { loading.value = false }
}

async function sync() {
  uni.showLoading({ title: '同步中…' })
  try {
    const accts: any = await api.get('/api/mini/accounts', undefined, false)
    const list = Array.isArray(accts) ? accts : []
    await Promise.allSettled(list.map((a: any) => api.post(`/api/mini/orders/accounts/${a.id}/sync`, {}, false)))
    uni.hideLoading()
    page.value = 1; noMore.value = false; await loadOrders(true)
    uni.showToast({ title: '同步完成', icon: 'success' })
  } catch (e: any) { uni.hideLoading(); uni.showToast({ title: e?.message || '同步失败', icon: 'none' }) }
}

function goDetail(id: number) {
  currentOrderId.value = id
  uni.navigateTo({ url: '/pages/orders/detail?id=' + id })
}

function confirmDelivery() {
  if (!deliveryOrderTracking.value) { uni.showToast({ title: '请填写单号', icon: 'none' }); return }
  uni.showLoading({ title: '发货中…' })
  api.post(`/api/mini/orders/${currentOrderId.value}/delivery?trackingNo=${encodeURIComponent(deliveryOrderTracking.value)}`, undefined, false)
    .then(() => { uni.hideLoading(); showDeliveryModal.value = false; loadOrders(true); uni.showToast({ title: '发货成功', icon: 'success' }) })
    .catch((e: any) => { uni.hideLoading(); uni.showToast({ title: e?.message || '发货失败', icon: 'none' }) })
}

onMounted(() => loadOrders(true))
</script>

<style scoped lang='scss'>
.pg-header { background: $canvas; }
.content-scroll { height: calc(100vh - 120rpx); }
.tabs-row { display: flex; gap: 12rpx; margin-bottom: 20rpx; }
.tab-item { padding: 12rpx 28rpx; border-radius: $r-pill; font-size: 26rpx; font-weight: 600; background: $canvas; color: $ink-3; border: 1rpx solid $hairline; }
.tab-item.active { background: $primary; color: #fff; border-color: $primary; }
.status-filter { margin-bottom: 20rpx; }
.status-picker { display: inline-flex; align-items: center; gap: 8rpx; padding: 12rpx 24rpx; background: $canvas; border: 1rpx solid $hairline; border-radius: $r-md; font-size: 24rpx; color: $ink-2; }
.sp-icon { font-size: 20rpx; color: $ink-4; }

.order-card { background: $canvas; border-radius: $r-lg; padding: 24rpx; margin-bottom: 16rpx; box-shadow: $shadow-sm; border: 1rpx solid $hairline; }
.oc-top { display: flex; align-items: center; gap: 12rpx; margin-bottom: 12rpx; }
.oc-title { font-size: 28rpx; font-weight: 700; color: $ink; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; max-width: 420rpx; }
.oc-title.closed { color: $ink-3; }
.oc-mid { display: flex; justify-content: space-between; margin-bottom: 12rpx; }
.oc-price-col { display: flex; flex-direction: column; gap: 6rpx; }
.oc-amount { font-size: 36rpx; font-weight: 800; color: $danger; font-variant-numeric: tabular-nums; }
.oc-counterparty { font-size: 22rpx; color: $ink-3; }
.oc-info { display: flex; flex-direction: column; gap: 6rpx; align-items: flex-end; }
.oc-id { font-size: 22rpx; color: $ink-3; }
.oc-time { font-size: 22rpx; color: $ink-4; }
.oc-goods { font-size: 20rpx; color: $ink-4; }
.oc-bottom { display: flex; align-items: center; gap: 16rpx; }
.oc-status { font-weight: 600; }
.oc-tracking { font-size: 20rpx; color: $ink-3; }
.oc-virtual { font-size: 22rpx; color: $primary; font-weight: 600; }
.end-hint { font-size: 22rpx; color: $ink-3; text-align: center; padding: 20rpx 0; }

.modal-mask { position: fixed; inset: 0; background: rgba(13,37,61,.45); display: flex; align-items: center; justify-content: center; z-index: 999; }
.modal-content { width: 82%; background: $canvas; border-radius: $r-lg; padding: 36rpx; box-shadow: $shadow-md; }
.modal-title { font-size: 32rpx; font-weight: 700; color: $ink; margin-bottom: 24rpx; display: block; }
.modal-actions { display: flex; gap: 16rpx; margin-top: 28rpx; }
.modal-actions button { flex: 1; }
</style>