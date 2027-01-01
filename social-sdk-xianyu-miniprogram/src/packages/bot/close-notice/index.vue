<template>
  <view class="pg page">
    <view class="pg-header">
      <text class="ph-back" @tap="back">‹</text>
      <view class="ph-title-wrap"><text class="ph-title">关闭平台通知</text></view>
      <text class="sec-action" @tap="reload">⟳</text>
    </view>
    <view class="pg-body">
      <view class="card-g hero">
        <view class="hero-main">
          <text class="hero-t">批量关闭平台通知</text>
          <text class="hero-d">手动触发一轮「已读/关闭」闲鱼平台系统通知，下方为历次执行日志。</text>
        </view>
        <button class="btn-primary btn-hero" :loading="running" @tap="run">立即执行</button>
      </view>

      <view class="sec">
        <text class="sec-title">执行日志</text>
      </view>

      <view v-for="l in logs" :key="l.id" class="card-g log">
        <view class="log-top">
          <text class="log-name num">批次 #{{ l.id }}</text>
          <view class="pill" :class="statusClass(l.status)"><text>{{ statusLabel(l.status) }}</text></view>
        </view>
        <view class="log-stats">
          <text class="log-stat">总数 <text class="num">{{ l.totalCount || 0 }}</text></text>
          <text class="log-stat">成功 <text class="num">{{ l.successCount || 0 }}</text></text>
          <text class="log-stat">失败 <text class="num">{{ l.failedCount || 0 }}</text></text>
          <text class="log-stat">跳过 <text class="num">{{ l.skippedCount || 0 }}</text></text>
        </view>
        <text class="log-msg" v-if="l.failureSummary">{{ l.failureSummary }}</text>
        <text class="log-sub">触发方式：{{ l.triggerSource === 'MANUAL' ? '手动' : (l.triggerSource === 'SCHEDULED' ? '定时' : l.triggerSource || '未知') }}</text>
        <text class="log-time">{{ formatTime(l.startedAt || l.createdAt) }}</text>
      </view>
      <view v-if="!logs.length" class="empty"><text class="empty-txt">{{ loading ? '加载中…' : '暂无关闭通知日志' }}</text></view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { listCloseNoticeLogs, runCloseNoticeManually } from '@/api/bot'

const logs = ref<any[]>([])
const loading = ref(false)
const running = ref(false)

function toast(t: string, icon: any = 'none') { uni.showToast({ title: t, icon }) }

function statusClass(s: any) {
  const v = String(s || '').toUpperCase()
  if (v === 'SUCCESS' || v === 'OK') return 'pill-success'
  if (v === 'FAIL' || v === 'FAILED' || v === 'ERROR') return 'pill-danger'
  return 'pill-muted'
}
function statusLabel(s: any) {
  const v = String(s || '').toUpperCase()
  if (v === 'SUCCESS' || v === 'OK') return '成功'
  if (v === 'FAIL' || v === 'FAILED' || v === 'ERROR') return '失败'
  return s || '-'
}
function formatTime(s: string) { return s ? s.replace('T', ' ').slice(0, 16) : '' }

async function reload() {
  loading.value = true
  try {
    const r: any = await listCloseNoticeLogs({ page: 1, size: 50 })
    logs.value = r?.data?.records || r?.data || r?.records || (Array.isArray(r) ? r : [])
  } catch (e: any) { toast('读取失败：' + (e?.message || e)) }
  finally { loading.value = false }
}

async function run() {
  running.value = true
  try {
    const res: any = await runCloseNoticeManually()
    if (res && res.success === false) return toast(res.message || '执行失败')
    toast('已触发', 'success'); await reload()
  } catch (e: any) { toast('执行失败：' + (e?.message || e)) }
  finally { running.value = false }
}

function back() { uni.navigateBack({ fail: () => uni.switchTab({ url: '/pages/profile/index' }) }) }

onMounted(reload)
</script>

<style scoped lang="scss">
.page { min-height: 100vh; background: $canvas-soft; }
.ph-back { font-size: 48rpx; color: $ink-3; }
.hero { padding: $s-lg; display: flex; justify-content: space-between; align-items: center; gap: 20rpx; }
.hero-main { flex: 1; display: flex; flex-direction: column; gap: 10rpx; }
.hero-t { font-size: 32rpx; font-weight: 700; color: $ink; }
.hero-d { font-size: 23rpx; color: $ink-3; line-height: 1.6; }
.btn-hero { width: auto; padding: 0 28rpx; margin: 0; flex-shrink: 0; }
.log { padding: $s-lg; }
.log-top { display: flex; justify-content: space-between; align-items: center; }
.log-name { font-weight: 700; color: $ink; font-size: 27rpx; }
.log-stats { display: flex; gap: 20rpx; margin-top: 12rpx; flex-wrap: wrap; }
.log-stat { font-size: 22rpx; color: $ink-3; }
.log-msg { font-size: 24rpx; color: $danger; line-height: 1.5; word-break: break-all; display: block; margin-top: 12rpx; }
.log-sub { font-size: 22rpx; color: $ink-4; display: block; margin-top: 8rpx; }
.log-time { font-size: 22rpx; color: $ink-4; display: block; margin-top: 8rpx; }
.empty { padding: 60rpx 0; }
</style>