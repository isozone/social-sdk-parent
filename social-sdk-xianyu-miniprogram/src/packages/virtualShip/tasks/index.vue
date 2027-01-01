<template>
  <view class="pg">
    <view class="pg-header">
      <text class="ph-back" @click="goBack">‹</text>
      <text class="ph-title">虚拟发货</text>
      <text class="ph-refresh" @click="reload">⟳</text>
    </view>

    <scroll-view scroll-y class="pg-body" @scrolltolower="loadMore">
      <view class="card-g progress-card">
        <text class="pg-title">发货任务总览</text>
        <text class="pg-desc">共 <text class="num">{{ total }}</text> 条 · 待处理 <text class="num">{{ pendingCount }}</text> · 失败 <text class="num">{{ failedCount }}</text></text>
        <view class="pg-bar"><view class="pg-fill" :style="{ width: progressPercent + '%' }" /></view>
        <view class="pg-info">
          <text>完成率 <text class="num">{{ progressPercent }}%</text></text>
          <text class="link" @click="openConfig">配置 ›</text>
        </view>
      </view>

      <view class="filter-row">
        <view
          v-for="f in filters"
          :key="f.value"
          class="filter-chip"
          :class="{ active: status === f.value }"
          @click="switchStatus(f.value)"
        >{{ f.label }}</view>
      </view>

      <view v-if="loading && !list.length" class="hint">加载中...</view>
      <view v-else-if="!list.length" class="empty">
        <text class="empty-ico">📦</text>
        <text class="empty-txt">暂无虚拟发货任务</text>
      </view>

      <view class="card-g task-card" v-for="t in list" :key="t.id">
        <view class="task-top">
          <view>
            <text class="task-name">任务 <text class="num">#{{ t.id }}</text></text>
            <text class="task-order">订单 <text class="num">{{ t.orderId || '-' }}</text> · 商品 <text class="num">{{ t.productId || '-' }}</text></text>
          </view>
          <text :class="['pill', 'status-' + statusClass(t.status)]">{{ statusLabel(t.status) }}</text>
        </view>
        <view class="task-detail">
          <text>账号 <text class="num">{{ t.accountId || '-' }}</text> · 重试 <text class="num">{{ t.retryCount ?? 0 }}/{{ t.maxRetry ?? 0 }}</text></text>
          <text class="num">{{ t.processedAt ? '完成 ' + formatDateTime(t.processedAt) : (t.executeAt ? '计划 ' + formatDateTime(t.executeAt) : '') }}</text>
        </view>
        <view v-if="t.errorMessage" class="task-error">{{ t.errorMessage }}</view>
        <view class="task-actions">
          <view class="btn-ghost" @click="retry(t)" v-if="t.status === 'FAILED'">重试</view>
          <view class="btn-primary" @click="trigger(t)" v-if="t.status === 'PENDING' || t.status === 'FAILED'">立即发货</view>
          <view class="btn-ghost" @click="sendByOrder(t)" v-if="t.orderId">按订单触发</view>
        </view>
      </view>

      <view v-if="loadingMore" class="hint">加载更多...</view>
      <view v-if="noMore && list.length" class="hint">— 已到底 —</view>
      <view style="height: 40rpx;"></view>
    </scroll-view>
  </view>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { getTasks, retryTask, sendCard, triggerTask, getConfig, updateConfig } from '@/api/virtualShip'
import { useAccountStore } from '@/store/modules/account'
import { formatDateTime } from '@/utils/time'

const accountStore = useAccountStore()
const list = ref<any[]>([])
const loading = ref(false)
const loadingMore = ref(false)
const noMore = ref(false)
const page = ref(1)
const pageSize = 20
const total = ref(0)
const status = ref('')
const filters = [
  { label: '全部', value: '' },
  { label: '待处理', value: 'PENDING' },
  { label: '成功', value: 'SUCCESS' },
  { label: '失败', value: 'FAILED' },
]

const pendingCount = computed(() => list.value.filter(t => t.status === 'PENDING').length)
const failedCount = computed(() => list.value.filter(t => t.status === 'FAILED').length)
const progressPercent = computed(() => {
  if (!list.value.length) return 0
  const done = list.value.filter(t => t.status === 'SUCCESS' || t.status === 'COMPLETED').length
  return Math.round((done / list.value.length) * 100)
})

onMounted(() => reload())

async function reload() {
  page.value = 1
  noMore.value = false
  list.value = []
  await load()
}

async function load() {
  if (page.value === 1) loading.value = true
  else loadingMore.value = true
  try {
    const params: any = { page: page.value, size: pageSize }
    if (status.value) params.status = status.value
    const res: any = await getTasks(params)
    const rows = Array.isArray(res) ? res : (res?.records || res?.list || [])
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

function switchStatus(v: string) {
  if (status.value === v) return
  status.value = v
  reload()
}

async function trigger(t: any) {
  try {
    await triggerTask(t.id)
    uni.showToast({ title: '已触发', icon: 'success' })
    await reload()
  } catch (e: any) {
    uni.showToast({ title: e?.message || '触发失败', icon: 'none' })
  }
}

async function retry(t: any) {
  try {
    await retryTask(t.id)
    uni.showToast({ title: '已重试', icon: 'success' })
    await reload()
  } catch (e: any) {
    uni.showToast({ title: e?.message || '重试失败', icon: 'none' })
  }
}

async function sendByOrder(t: any) {
  try {
    await sendCard({ orderId: t.orderId, taskId: t.id })
    uni.showToast({ title: '已按订单触发', icon: 'success' })
    await reload()
  } catch (e: any) {
    uni.showToast({ title: e?.message || '操作失败', icon: 'none' })
  }
}

async function openConfig() {
  const accountId = accountStore.current?.id
  if (!accountId) {
    uni.showToast({ title: '请先选择账号', icon: 'none' })
    return
  }
  try {
    const cfg: any = await getConfig(accountId)
    uni.showModal({
      title: '虚拟发货配置',
      content: `账号 ${accountId}\n启用: ${cfg?.enabled ? '是' : '否'}\n延迟: ${cfg?.delaySeconds ?? 0}s\n自动确认: ${cfg?.autoConfirmDays ?? 7}天`,
      confirmText: '切换启用',
      success: async (r) => {
        if (!r.confirm) return
        try {
          await updateConfig({
            id: cfg?.id,
            accountId,
            enabled: !cfg?.enabled,
            delaySeconds: cfg?.delaySeconds ?? 0,
            autoConfirmDays: cfg?.autoConfirmDays ?? 7,
            notifyAfterShip: cfg?.notifyAfterShip ?? true,
          })
          uni.showToast({ title: '配置已更新', icon: 'success' })
        } catch (e: any) {
          uni.showToast({ title: e?.message || '更新失败', icon: 'none' })
        }
      }
    })
  } catch (e: any) {
    uni.showToast({ title: e?.message || '读取配置失败', icon: 'none' })
  }
}

function statusLabel(s?: string) {
  return ({ PENDING: '待处理', SUCCESS: '成功', COMPLETED: '完成', FAILED: '失败', SENDING: '发送中' } as any)[s || ''] || (s || '未知')
}
function statusClass(s?: string) {
  return ({ PENDING: 'pending', SUCCESS: 'done', COMPLETED: 'done', FAILED: 'fail', SENDING: 'sending' } as any)[s || ''] || 'pending'
}
function goBack() {
  uni.navigateBack({ fail: () => uni.switchTab({ url: '/pages/profile/index' }) })
}
</script>

<style scoped lang="scss">
.pg { min-height: 100vh; background: $canvas-soft; display: flex; flex-direction: column; }
.ph-back { font-size: 40rpx; color: $primary; width: 48rpx; }
.ph-title { font-size: 32rpx; font-weight: 700; color: $ink; }
.ph-refresh { font-size: 34rpx; color: $primary; width: 48rpx; text-align: right; }
.progress-card { margin: 0 0 20rpx; padding: $s-lg; }
.pg-title { display: block; font-size: 30rpx; font-weight: 700; color: $ink; }
.pg-desc { display: block; font-size: 22rpx; color: $ink-3; margin: 8rpx 0 18rpx; }
.pg-bar { height: 16rpx; background: $canvas-soft; border: 1rpx solid $hairline; border-radius: 12rpx; overflow: hidden; }
.pg-fill { height: 100%; background: $primary; }
.pg-info { display: flex; justify-content: space-between; margin-top: 12rpx; font-size: 22rpx; color: $ink-3; }
.link { color: $primary; font-weight: 600; }
.filter-row { display: flex; gap: 12rpx; padding: 0 0 16rpx; flex-wrap: wrap; }
.filter-chip { padding: 10rpx 22rpx; border-radius: 24rpx; background: $canvas; color: $ink-3; font-size: 22rpx; border: 1rpx solid $hairline; }
.filter-chip.active { background: $primary; color: $on-primary; border-color: $primary; }
.hint { text-align: center; color: $ink-3; font-size: 22rpx; padding: 24rpx 0; }
.empty { text-align: center; padding: 40rpx 0; }
.task-card { margin: 0 0 16rpx; padding: $s-lg; }
.task-top { display: flex; justify-content: space-between; align-items: flex-start; gap: 16rpx; }
.task-name { display: block; font-size: 28rpx; font-weight: 700; color: $ink; }
.task-order { display: block; font-size: 20rpx; color: $ink-3; margin-top: 6rpx; }
.task-detail { display: flex; gap: 16rpx; font-size: 22rpx; color: $ink-3; margin: 12rpx 0; }
.task-error { font-size: 22rpx; color: $danger; background: $danger-tint; border-radius: $r-sm; padding: 12rpx; margin: 12rpx 0; }
.task-actions { display: flex; gap: 12rpx; margin-top: 12rpx; flex-wrap: wrap; }
.task-actions .btn-ghost { flex: 1; min-width: 160rpx; }
.task-actions .btn-primary { flex: 1; min-width: 160rpx; }
.pill.status-pending { background: $canvas-soft; color: $ink-3; }
.pill.status-sending { background: $primary-tint; color: $primary; }
.pill.status-done { background: $success-tint; color: $success; }
.pill.status-fail { background: $danger-tint; color: $danger; }
</style>