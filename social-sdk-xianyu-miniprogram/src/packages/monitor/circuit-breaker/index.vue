<template>
  <view class="page">
    <view class="nav">
      <text class="nav-back" @tap="back">‹</text>
      <text class="nav-title">熔断器</text>
      <text class="nav-refresh" @tap="load">⟳</text>
    </view>

    <view class="card form">
      <text class="title">服务熔断状态</text>
      <view class="fi"><text class="fk">服务名</text><input class="finput" v-model="serviceName" placeholder="message-sync" /></view>
      <view class="fi"><text class="fk">账号ID</text><input class="finput" type="number" v-model="accountId" placeholder="0为全局" /></view>
      <view class="btns">
        <button class="btn" size="mini" :loading="loading" @tap="load">查询</button>
        <button class="btn pri" size="mini" :loading="resetting" @tap="doReset">重置</button>
      </view>
    </view>

    <view v-if="status" class="card">
      <view class="top-row">
        <text class="svc">{{ status.serviceName || serviceName }}</text>
        <text :class="['state', stateClass(status.state)]">{{ status.state || 'UNKNOWN' }}</text>
      </view>
      <view class="stats">
        <view class="stat"><text class="stat-v">{{ status.failureCount ?? 0 }}</text><text class="stat-k">失败</text></view>
        <view class="stat"><text class="stat-v ok">{{ status.successCount ?? 0 }}</text><text class="stat-k">成功</text></view>
        <view class="stat"><text class="stat-v">{{ status.thresholdCount ?? 5 }}</text><text class="stat-k">阈值</text></view>
      </view>
      <view class="kv" v-if="status.cooldownSeconds != null"><text class="k">冷却秒数</text><text class="v">{{ status.cooldownSeconds }}</text></view>
      <view class="kv" v-if="status.halfOpenMaxSuccess != null"><text class="k">半开最大成功</text><text class="v">{{ status.halfOpenMaxSuccess }}</text></view>
      <view class="kv" v-if="status.lastFailureAt"><text class="k">最近失败</text><text class="v">{{ status.lastFailureAt }}</text></view>
      <view class="kv" v-if="status.lastFailureMessage"><text class="k">失败原因</text><text class="v">{{ status.lastFailureMessage }}</text></view>
      <view class="kv" v-if="status.lastSuccessAt"><text class="k">最近成功</text><text class="v">{{ status.lastSuccessAt }}</text></view>
      <view class="kv" v-if="status.cooldownUntil"><text class="k">冷却截止</text><text class="v">{{ status.cooldownUntil }}</text></view>
      <view class="kv" v-if="status.openedAt"><text class="k">开启时间</text><text class="v">{{ status.openedAt }}</text></view>
      <view class="raw-toggle" @tap="showRaw = !showRaw">{{ showRaw ? '收起原始JSON' : '查看原始JSON' }}</view>
      <view v-if="showRaw" class="raw">{{ JSON.stringify(status, null, 2) }}</view>
    </view>
    <view v-else-if="!loading" class="empty">填写服务名与账号ID后查询</view>
  </view>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { getStatus, reset, globalReset } from '@/api/circuitBreaker'

const accountId = ref('0')
const serviceName = ref('message-sync')
const status = ref<any>(null)
const loading = ref(false)
const resetting = ref(false)
const showRaw = ref(false)

function toast(t: string, icon: any = 'none') { uni.showToast({ title: t, icon }) }

function stateClass(s: any) {
  const v = String(s || '').toUpperCase()
  if (v === 'CLOSED') return 'closed'
  if (v === 'OPEN') return 'open'
  if (v === 'HALF_OPEN' || v === 'HALF-OPEN') return 'half'
  return ''
}

async function load() {
  loading.value = true
  showRaw.value = false
  try {
    const res: any = await getStatus(accountId.value || 0, serviceName.value)
    status.value = res?.data || res?.success === false ? null : (res?.data || res)
    if (res && res.success === false) { status.value = null; toast(res.message || '查询失败') }
  } catch (e: any) { status.value = null; toast('查询失败：' + (e?.message || e)) }
  finally { loading.value = false }
}

async function doReset() {
  resetting.value = true
  try {
    if (String(accountId.value) === '0') {
      const res: any = await globalReset(serviceName.value)
      if (res && res.success === false) { toast(res.message || '重置失败'); return }
    } else {
      const res: any = await reset(accountId.value, serviceName.value)
      if (res && res.success === false) { toast(res.message || '重置失败'); return }
    }
    toast('已重置', 'success'); await load()
  } catch (e: any) { toast('重置失败：' + (e?.message || e)) }
  finally { resetting.value = false }
}

function back() { uni.navigateBack({ fail: () => uni.switchTab({ url: '/pages/profile/index' }) }) }
</script>

<style scoped>
.page { min-height: 100vh; background: var(--bg-canvas, #f5f6f8); }
.nav { height: 88rpx; background: var(--bg-surface-1, #fff); display: flex; align-items: center; justify-content: space-between; padding: 0 24rpx; position: sticky; top: 0; z-index: 5; }
.nav-back { font-size: 48rpx; color: var(--el-text-color-secondary, #909399); width: 60rpx; }
.nav-title { font-size: 32rpx; font-weight: 700; flex: 1; text-align: center; }
.nav-refresh { font-size: 34rpx; color: var(--color-primary, #1890ff); width: 60rpx; text-align: right; }
.card { background: var(--bg-surface-1, #fff); border-radius: 16rpx; padding: 24rpx; margin: 0 20rpx 20rpx; border: 1rpx solid var(--border-hairline, #f0f0f0); }
.form { display: flex; flex-direction: column; gap: 4rpx; }
.title { font-size: 30rpx; font-weight: 700; color: var(--text-1, #222); margin-bottom: 8rpx; }
.fi { display: flex; align-items: center; justify-content: space-between; padding: 14rpx 0; border-bottom: 1rpx solid var(--border-hairline, #f2f2f2); }
.fk { color: var(--text-1, #333); font-size: 26rpx; }
.finput { flex: 1; text-align: right; font-size: 26rpx; color: var(--text-1, #222); }
.btns { display: flex; gap: 12rpx; margin-top: 16rpx; }
.btn { background: var(--bg-surface-2, #f2f3f5); color: var(--text-1, #333); border-radius: 10rpx; font-size: 25rpx; margin: 0; flex: 1; }
.btn.pri { background: var(--color-primary, #1890ff); color: #fff; }
.top-row { display: flex; justify-content: space-between; align-items: center; margin-bottom: 16rpx; }
.svc { font-size: 30rpx; font-weight: 700; color: var(--text-1, #222); }
.state { font-size: 24rpx; font-weight: 700; padding: 6rpx 16rpx; border-radius: 999rpx; background: var(--bg-surface-2, #f2f3f5); color: var(--el-text-color-secondary, #909399); }
.state.closed { background: #e8f8ee; color: #16a34a; }
.state.open { background: #fdeaea; color: #dc2626; }
.state.half { background: #fff7e0; color: #d97706; }
.stats { display: flex; gap: 12rpx; margin-bottom: 12rpx; }
.stat { flex: 1; background: var(--bg-canvas, #f8f9fa); border-radius: 12rpx; padding: 16rpx 0; display: flex; flex-direction: column; align-items: center; gap: 4rpx; }
.stat-v { font-size: 36rpx; font-weight: 800; color: var(--text-1, #222); }
.stat-v.ok { color: #16a34a; }
.stat-k { font-size: 22rpx; color: var(--el-text-color-secondary, #909399); }
.kv { display: flex; justify-content: space-between; padding: 8rpx 0; font-size: 25rpx; border-bottom: 1rpx solid var(--border-hairline, #f5f5f5); }
.kv:last-of-type { border-bottom: none; }
.k { color: var(--el-text-color-secondary, #909399); }
.v { color: var(--text-1, #333); word-break: break-all; max-width: 60%; text-align: right; }
.raw-toggle { text-align: center; color: var(--color-primary, #1890ff); font-size: 24rpx; padding: 16rpx 0; }
.raw { background: #1e293b; color: #e2e8f0; border-radius: 12rpx; padding: 16rpx; font-size: 20rpx; line-height: 1.6; white-space: pre-wrap; word-break: break-all; font-family: monospace; }
.empty { text-align: center; color: var(--el-text-color-placeholder, #bbb); font-size: 26rpx; padding: 60rpx 0; }
</style>