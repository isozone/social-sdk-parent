<template>
  <view class="pg">
    <view class="pg-header">
      <text class="ph-back" @tap="back">‹</text>
      <text class="ph-title">商品擦亮</text>
      <text class="ph-refresh" @tap="reload">⟳</text>
    </view>

    <view class="pg-body">
      <view class="card-g hero">
        <view class="hero-main">
          <text class="hero-t">定时擦亮批次</text>
          <text class="hero-d">批量将账号下商品置为「刚刚擦亮」状态，提升曝光。</text>
        </view>
        <button class="hero-btn" :loading="running" @tap="run">立即执行</button>
      </view>

      <view class="sec"><text class="sec-title">执行日志</text></view>

      <view v-for="l in logs" :key="l.id" class="card-g log">
        <view class="log-top">
          <text class="log-name">批次 <text class="num">#{{ l.id }}</text></text>
          <text :class="['pill', 'log-' + statusClass(l.status || l.result)]">{{ statusLabel(l.status || l.result) }}</text>
        </view>
        <text class="log-msg" v-if="l.message || l.errorMsg">{{ l.message || l.errorMsg }}</text>
        <text class="log-time num">{{ fmtT(l.startedAt || l.createdAt) }}</text>
      </view>
      <view v-if="!logs.length" class="empty">
        <text class="empty-ico">✨</text>
        <text class="empty-txt">{{ loading ? '加载中…' : '暂无擦亮日志' }}</text>
      </view>
      <view style="height: 40rpx"></view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { runPolish, getPolishLogs } from '@/api/polish'
import { formatDateTime } from '@/utils/time'

function fmtT(t?: string | null) { return t ? formatDateTime(t) : '' }

const logs = ref<any[]>([])
const loading = ref(false)
const running = ref(false)

function toast(t: string, icon: any = 'none') { uni.showToast({ title: t, icon }) }

function statusClass(s: any) {
  const v = String(s || '').toUpperCase()
  if (v === 'SUCCESS' || v === 'OK' || v.includes('成功')) return 'ok'
  if (v === 'FAIL' || v === 'FAILED' || v === 'ERROR' || v.includes('失败')) return 'fail'
  return ''
}
function statusLabel(s: any) {
  const v = String(s || '').toUpperCase()
  if (v === 'SUCCESS' || v === 'OK') return '成功'
  if (v === 'FAIL' || v === 'FAILED' || v === 'ERROR') return '失败'
  return s || '-'
}

async function reload() {
  loading.value = true
  try {
    const r: any = await getPolishLogs({ page: 1, size: 50 })
    logs.value = r?.data?.records || r?.data || r?.records || (Array.isArray(r) ? r : [])
  } catch (e: any) { toast('读取失败：' + (e?.message || e)) }
  finally { loading.value = false }
}

async function run() {
  running.value = true
  try {
    const res: any = await runPolish()
    if (res && res.success === false) return toast(res.message || '执行失败')
    toast('已触发', 'success'); await reload()
  } catch (e: any) { toast('执行失败：' + (e?.message || e)) }
  finally { running.value = false }
}

function back() { uni.navigateBack({ fail: () => uni.switchTab({ url: '/pages/profile/index' }) }) }

onMounted(reload)
</script>

<style scoped lang="scss">
.pg { min-height: 100vh; background: $canvas-soft; }
.ph-back { font-size: 40rpx; color: $primary; width: 60rpx; }
.ph-title { font-size: 32rpx; font-weight: 700; color: $ink; flex: 1; text-align: center; }
.ph-refresh { font-size: 34rpx; color: $primary; width: 60rpx; text-align: right; }
.hero { padding: 32rpx; display: flex; justify-content: space-between; align-items: center; gap: 20rpx; }
.hero-main { flex: 1; display: flex; flex-direction: column; gap: 10rpx; }
.hero-t { font-size: 32rpx; font-weight: 800; color: $ink; }
.hero-d { font-size: 23rpx; color: $ink-3; line-height: 1.6; }
.hero-btn { background: $primary; color: $on-primary; border-radius: $r-pill; font-size: 26rpx; font-weight: 600; margin: 0; padding: 0 28rpx; flex-shrink: 0; }
.log { padding: 24rpx; margin: 0 0 16rpx; display: flex; flex-direction: column; gap: 8rpx; }
.log-top { display: flex; justify-content: space-between; align-items: center; }
.log-name { font-weight: 700; color: $ink; font-size: 27rpx; }
.log-msg { font-size: 24rpx; color: $ink-3; line-height: 1.5; word-break: break-all; }
.log-time { font-size: 22rpx; color: $ink-4; }
.pill.log- { background: $canvas-soft; color: $ink-3; }
.pill.log-ok { background: $success-tint; color: $success; }
.pill.log-fail { background: $danger-tint; color: $danger; }
</style>