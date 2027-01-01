<template>
  <view class="pg">
    <view class="pg-header">
      <view class="ph-back" @tap="back"><text class="ph-arrow">‹</text><text>返回</text></view>
      <text class="ph-title">熔断器</text>
      <text class="ph-refresh" @tap="load">⟳</text>
    </view>

    <view class="pg-body">
      <view class="card-g form">
        <text class="card-title">服务熔断状态</text>
        <view class="field"><text class="field-label">服务名</text><input class="field-input" v-model="serviceName" placeholder="message-sync" /></view>
        <view class="field"><text class="field-label">账号ID</text><input class="field-input" type="number" v-model="accountId" placeholder="0为全局" /></view>
        <view class="btns">
          <button class="btn-secondary" :loading="loading" @tap="load">查询</button>
          <button class="btn-primary" :loading="resetting" @tap="doReset">重置</button>
        </view>
      </view>

      <view v-if="status" class="card-g">
        <view class="top-row">
          <text class="svc">{{ status.serviceName || serviceName }}</text>
          <text :class="['pill', stateClass(status.state)]">{{ status.state || 'UNKNOWN' }}</text>
        </view>
        <view class="stats">
          <view class="stat"><text class="stat-v num">{{ status.failureCount ?? 0 }}</text><text class="stat-k">失败</text></view>
          <view class="stat"><text class="stat-v ok num">{{ status.successCount ?? 0 }}</text><text class="stat-k">成功</text></view>
          <view class="stat"><text class="stat-v num">{{ status.thresholdCount ?? 5 }}</text><text class="stat-k">阈值</text></view>
        </view>
        <view class="kv" v-if="status.cooldownSeconds != null"><text class="k">冷却秒数</text><text class="v num">{{ status.cooldownSeconds }}</text></view>
        <view class="kv" v-if="status.halfOpenMaxSuccess != null"><text class="k">半开最大成功</text><text class="v num">{{ status.halfOpenMaxSuccess }}</text></view>
        <view class="kv" v-if="status.lastFailureAt"><text class="k">最近失败</text><text class="v num">{{ fmtTime(status.lastFailureAt) }}</text></view>
        <view class="kv" v-if="status.lastFailureMessage"><text class="k">失败原因</text><text class="v">{{ status.lastFailureMessage }}</text></view>
        <view class="kv" v-if="status.lastSuccessAt"><text class="k">最近成功</text><text class="v num">{{ fmtTime(status.lastSuccessAt) }}</text></view>
        <view class="kv" v-if="status.cooldownUntil"><text class="k">冷却截止</text><text class="v num">{{ fmtTime(status.cooldownUntil) }}</text></view>
        <view class="kv" v-if="status.openedAt"><text class="k">开启时间</text><text class="v num">{{ fmtTime(status.openedAt) }}</text></view>
        <view class="kv" v-if="status.updatedAt"><text class="k">状态更新</text><text class="v num">{{ fmtTime(status.updatedAt) }}</text></view>
        <view class="raw-toggle" @tap="showRaw = !showRaw">{{ showRaw ? '收起原始JSON' : '查看原始JSON' }}</view>
        <view v-if="showRaw" class="raw">{{ JSON.stringify(status, null, 2) }}</view>
      </view>
      <view v-else-if="!loading" class="empty">
        <text class="empty-ico">🛡️</text>
        <text class="empty-txt">填写服务名与账号ID后查询</text>
      </view>
      <view style="height: 40rpx"></view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { getStatus, reset, globalReset } from '@/api/circuitBreaker'
import { formatDateTime } from '@/utils/time'

const accountId = ref('0')
const serviceName = ref('message-sync')
const status = ref<any>(null)

function fmtTime(t?: string | null) { return t ? formatDateTime(t) : '' }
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
    // request.ts 已解包 data；res 即熔断状态对象本身
    status.value = res && typeof res === 'object' && Object.keys(res).length ? res : null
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

<style scoped lang="scss">
.pg { min-height: 100vh; background: $canvas-soft; }
.ph-back { display: flex; align-items: center; gap: 6rpx; font-size: 28rpx; color: $primary; font-weight: 600; }
.ph-arrow { font-size: 36rpx; font-weight: 300; }
.ph-refresh { font-size: 34rpx; color: $primary; width: 60rpx; text-align: right; }
.card-title { font-size: 28rpx; font-weight: 700; color: $ink; display: block; margin-bottom: 20rpx; }
.field { margin-bottom: 20rpx; }
.top-row { display: flex; justify-content: space-between; align-items: center; margin-bottom: 20rpx; }
.svc { font-size: 28rpx; font-weight: 700; color: $ink; }
.stats { display: flex; gap: 16rpx; margin-bottom: 20rpx; }
.stat { flex: 1; background: $canvas-soft; border: 1rpx solid $hairline; border-radius: $r-sm; padding: 16rpx; text-align: center; }
.stat-v { display: block; font-size: 32rpx; font-weight: 700; color: $danger; }
.stat-v.ok { color: $success; }
.stat-k { font-size: 20rpx; color: $ink-3; display: block; margin-top: 4rpx; }
.kv { display: flex; justify-content: space-between; padding: 12rpx 0; border-top: 1rpx solid $hairline; font-size: 24rpx; }
.k { color: $ink-3; }
.v { color: $ink; }
.pill.closed { background: $success-tint; color: $success; }
.pill.open { background: $danger-tint; color: $danger; }
.pill.half { background: $warning-tint; color: $warning; }
.raw-toggle { margin-top: 16rpx; font-size: 24rpx; color: $primary; font-weight: 600; }
.raw { margin-top: 12rpx; background: $canvas-soft; border: 1rpx solid $hairline; border-radius: $r-sm; padding: 16rpx; font-size: 20rpx; color: $ink-3; white-space: pre-wrap; word-break: break-all; }
.btns { display: flex; gap: 16rpx; margin-top: 24rpx; }
.btns .btn-secondary { flex: 1; }
.btns .btn-primary { flex: 1; }
</style>
