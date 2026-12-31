<template>
  <view class="page">
    <view class="nav">
      <text class="nav-back" @tap="back">‹</text>
      <text class="nav-title">关闭平台通知</text>
      <text class="nav-refresh" @tap="reload">⟳</text>
    </view>

    <view class="hero">
      <view class="hero-main">
        <text class="hero-t">批量关闭平台通知</text>
        <text class="hero-d">手动触发一轮「已读/关闭」闲鱼平台系统通知，下方为历次执行日志。</text>
      </view>
      <button class="hero-btn" :loading="running" @tap="run">立即执行</button>
    </view>

    <view class="section-h">执行日志</view>

    <view v-for="l in logs" :key="l.id" class="log">
      <view class="log-top">
        <text class="log-name">批次 #{{ l.id }}</text>
        <text :class="['log-tag', statusClass(l.status || l.result)]">{{ statusLabel(l.status || l.result) }}</text>
      </view>
      <text class="log-msg" v-if="l.message || l.errorMsg">{{ l.message || l.errorMsg }}</text>
      <text class="log-time">{{ l.createdAt || l.startedAt || '' }}</text>
    </view>
    <view v-if="!logs.length" class="empty">{{ loading ? '加载中…' : '暂无关闭通知日志' }}</view>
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

<style scoped>
.page { min-height: 100vh; background: var(--bg-canvas, #f5f6f8); }
.nav { height: 88rpx; background: var(--bg-surface-1, #fff); display: flex; align-items: center; justify-content: space-between; padding: 0 24rpx; position: sticky; top: 0; z-index: 5; }
.nav-back { font-size: 48rpx; color: var(--el-text-color-secondary, #909399); width: 60rpx; }
.nav-title { font-size: 32rpx; font-weight: 700; flex: 1; text-align: center; }
.nav-refresh { font-size: 34rpx; color: var(--color-primary, #1890ff); width: 60rpx; text-align: right; }
.hero { margin: 24rpx 20rpx 0; padding: 32rpx; border-radius: 24rpx; background: linear-gradient(135deg, #f97316, #ef4444); color: #fff; display: flex; justify-content: space-between; align-items: center; gap: 20rpx; }
.hero-main { flex: 1; display: flex; flex-direction: column; gap: 10rpx; }
.hero-t { font-size: 32rpx; font-weight: 800; }
.hero-d { font-size: 23rpx; opacity: .9; line-height: 1.6; }
.hero-btn { background: #fff; color: #ef4444; border-radius: 32rpx; font-size: 26rpx; font-weight: 600; margin: 0; padding: 0 28rpx; flex-shrink: 0; }
.section-h { font-size: 26rpx; font-weight: 600; color: var(--text-2, #555); padding: 28rpx 24rpx 12rpx; }
.log { background: var(--bg-surface-1, #fff); border-radius: 16rpx; padding: 24rpx; margin: 0 20rpx 16rpx; display: flex; flex-direction: column; gap: 8rpx; border: 1rpx solid var(--border-hairline, #f0f0f0); }
.log-top { display: flex; justify-content: space-between; align-items: center; }
.log-name { font-weight: 700; color: var(--text-1, #222); font-size: 27rpx; }
.log-tag { font-size: 21rpx; padding: 4rpx 14rpx; border-radius: 999rpx; background: var(--bg-surface-2, #f2f3f5); color: var(--el-text-color-secondary, #909399); }
.log-tag.ok { background: #e8f8ee; color: #16a34a; }
.log-tag.fail { background: #fdeaea; color: #dc2626; }
.log-msg { font-size: 24rpx; color: var(--text-2, #666); line-height: 1.5; word-break: break-all; }
.log-time { font-size: 22rpx; color: var(--el-text-color-placeholder, #bbb); }
.empty { text-align: center; color: var(--el-text-color-placeholder, #bbb); font-size: 26rpx; padding: 60rpx 0; }
</style>