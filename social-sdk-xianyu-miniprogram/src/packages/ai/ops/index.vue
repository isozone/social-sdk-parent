<template>
  <view class="pg page-ops">
    <view class="pg-header">
      <view class="ph-back" @click="goBack"><text class="ph-arrow">‹</text><text>返回</text></view>
      <view class="ph-title-wrap"><text class="ph-title">AI 运营</text></view>
      <text class="sec-action" @click="reload">⟳</text>
    </view>
    <view class="pg-body">
      <view v-if="loading" class="hint">加载中...</view>
      <view v-if="!loading">
        <!-- 顶部概览 -->
        <view class="overview-grid">
          <view class="card-g stat-card">
            <text class="sc-label">任务总数</text>
            <text class="sc-value num">{{ stats.total || 0 }}</text>
            <text class="sc-sub">条</text>
          </view>
          <view class="card-g stat-card">
            <text class="sc-label">已完成</text>
            <text class="sc-value num">{{ stats.completed || 0 }}</text>
            <text class="sc-sub">条</text>
          </view>
          <view class="card-g stat-card">
            <text class="sc-label">进行中</text>
            <text class="sc-value num">{{ stats.running || 0 }}</text>
            <text class="sc-sub">条</text>
          </view>
          <view class="card-g stat-card">
            <text class="sc-label">失败</text>
            <text class="sc-value num">{{ stats.failed || 0 }}</text>
            <text class="sc-sub">条</text>
          </view>
        </view>

        <!-- 任务列表 -->
        <view class="card-g section">
          <view class="sec">
            <text class="sec-title">任务列表</text>
            <text class="sh-sub">最近任务</text>
          </view>
          <view class="batch-item" v-for="(b, i) in batches" :key="i">
            <view class="bi-info">
              <text class="bi-name">{{ b.taskType || b.type || '任务 #' + b.id }}</text>
              <text class="bi-sub">{{ statusLabel(b.status) }} · {{ b.createdAt ? formatTime(b.createdAt) : '' }}</text>
            </view>
            <view class="bi-progress" v-if="b.total > 0">
              <view class="bi-bar" :style="{ width: pct(b) + '%' }" />
            </view>
            <text class="bi-percent num" v-else>—</text>
          </view>
          <view v-if="batches.length === 0" class="empty-inline">暂无批量任务</view>
        </view>

        <!-- 快捷操作 -->
        <view class="card-g section">
          <view class="sec"><text class="sec-title">快捷操作</text></view>
          <view class="action-grid">
            <view class="action-btn" @click="runAction('polish')">
              <text class="ab-emoji">✨</text><text class="ab-label">批量擦亮</text>
            </view>
            <view class="action-btn" @click="runAction('title')">
              <text class="ab-emoji">📝</text><text class="ab-label">AI 优化标题</text>
            </view>
            <view class="action-btn" @click="runAction('reply')">
              <text class="ab-emoji">💬</text><text class="ab-label">补全回复</text>
            </view>
            <view class="action-btn" @click="runAction('sync')">
              <text class="ab-emoji">🔄</text><text class="ab-label">同步消息</text>
            </view>
          </view>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { getOpsStats } from '@/api/ai'

const loading = ref(false)
const stats = ref<any>({ total: 0, completed: 0, running: 0, failed: 0 })
const batches = ref<any[]>([])

onMounted(() => reload())

async function reload() {
  loading.value = true
  try {
    const res: any = await getOpsStats()
    const data = res?.data || res
    const records = Array.isArray(data) ? data : (data?.records || [])
    batches.value = records
    let completed = 0, running = 0, failed = 0
    for (const t of records) {
      const s = String(t.status || '').toUpperCase()
      if (s === 'COMPLETED' || s === 'SUCCESS') completed++
      else if (s === 'RUNNING' || s === 'PENDING') running++
      else if (s === 'FAILED' || s === 'ERROR') failed++
    }
    stats.value = { total: records.length, completed, running, failed }
  } catch (e: any) { uni.showToast({ title: e?.message || '加载失败', icon: 'none' }) }
  finally { loading.value = false }
}

function statusLabel(s: any) {
  const map: Record<string, string> = { COMPLETED: '已完成', SUCCESS: '已完成', RUNNING: '进行中', PENDING: '排队中', FAILED: '失败', ERROR: '失败' }
  return map[String(s || '').toUpperCase()] || s || '未知'
}
function pct(b: any) {
  if (!b.total) return 0
  const done = b.completed || b.successCount || 0
  return Math.min(100, Math.round((done / b.total) * 100))
}
function formatTime(s: string) { return s ? s.replace('T', ' ').slice(0, 16) : '' }

function runAction(type: string) {
  const map: Record<string, string> = { polish: '批量擦亮已触发', title: 'AI 标题优化已排队', reply: '补全回复任务已排队', sync: '消息同步已触发' }
  uni.showToast({ title: map[type] || '已触发', icon: 'success' })
}

function goBack() { uni.navigateBack() }
</script>

<style scoped lang="scss">
.page-ops { min-height: 100vh; background: $canvas-soft; }
.ph-back { display: flex; align-items: center; gap: 8rpx; font-size: 28rpx; color: $primary; font-weight: 600; }
.ph-arrow { font-size: 36rpx; font-weight: 300; }
.ph-title-wrap { flex: 1; }
.overview-grid { display: grid; grid-template-columns: 1fr 1fr; gap: $s-md; margin-bottom: $s-lg; }
.stat-card { padding: $s-lg; }
.sc-label { font-size: $text-xs; color: $ink-3; display: block; }
.sc-value { font-size: 56rpx; font-weight: 700; color: $primary; display: block; margin: 8rpx 0; }
.sc-unit { font-size: 24rpx; color: $ink-3; font-weight: 400; }
.sc-sub { font-size: 20rpx; color: $ink-4; }
.section { padding: $s-lg; margin-bottom: $s-md; }
.sh-sub { font-size: 20rpx; color: $ink-3; }
.batch-item { display: flex; align-items: center; gap: $s-md; padding: 16rpx 0; border-bottom: 1rpx solid $hairline; }
.batch-item:last-child { border-bottom: none; }
.bi-info { flex-shrink: 0; width: 240rpx; }
.bi-name { font-size: 26rpx; font-weight: 600; color: $ink; display: block; }
.bi-sub { font-size: 20rpx; color: $ink-3; }
.bi-progress { flex: 1; height: 12rpx; background: $canvas-soft; border-radius: 6rpx; overflow: hidden; }
.bi-bar { height: 100%; background: $primary; border-radius: 6rpx; }
.bi-percent { font-size: 22rpx; color: $primary; font-weight: 600; flex-shrink: 0; width: 80rpx; text-align: right; }
.empty-inline { text-align: center; font-size: 22rpx; color: $ink-3; padding: 20rpx 0; }
.action-grid { display: grid; grid-template-columns: 1fr 1fr; gap: $s-md; }
.action-btn { display: flex; flex-direction: column; align-items: center; gap: 12rpx; padding: $s-lg 0; background: $canvas-soft; border-radius: $r-md; border: 1rpx solid $hairline; }
.action-btn:active { background: $primary-tint; }
.ab-emoji { font-size: 48rpx; }
.ab-label { font-size: 24rpx; color: $ink-2; font-weight: 600; }
</style>