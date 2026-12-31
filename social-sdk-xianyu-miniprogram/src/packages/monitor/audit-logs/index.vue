<template>
  <view class="page-audit">
    <view class="nav-bar">
      <view class="nav-back" @click="back"><text class="nav-arrow">‹</text><text>返回</text></view>
      <text class="nav-title">审计日志</text>
      <text class="nav-action" @click="load">⟳</text>
    </view>

    <view class="toolbar">
      <view class="search-input"><input v-model="keyword" placeholder="搜索操作/目标/用户名" confirm-type="search" @confirm="reload" /></view>
      <view class="seg">
        <view class="seg-btn" :class="{ active: filter === '' }" @click="switchFilter('')">全部</view>
        <view class="seg-btn" :class="{ active: filter === 'success' }" @click="switchFilter('success')">成功</view>
        <view class="seg-btn" :class="{ active: filter === 'failed' }" @click="switchFilter('failed')">失败</view>
      </view>
    </view>

    <scroll-view scroll-y class="list-area">
      <view v-if="loading" class="hint">加载中…</view>
      <view v-for="l in filtered" :key="l.id" class="log-card">
        <view class="row">
          <text class="act">{{ l.action }}</text>
          <text :class="['badge', l.result === 'failed' ? 'fail' : 'ok']">{{ l.result === 'failed' ? '失败' : '成功' }}</text>
        </view>
        <text class="target" v-if="l.target">{{ l.target }}</text>
        <view class="meta">
          <text v-if="l.username">{{ l.username }}</text>
          <text v-if="l.ip">{{ l.ip }}</text>
          <text>{{ l.createdAt }}</text>
        </view>
      </view>
      <view v-if="!loading && !filtered.length" class="hint">暂无日志</view>
    </scroll-view>
  </view>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import { getLogs } from '@/api/audit'

const logs = ref<any[]>([])
const loading = ref(false)
const keyword = ref('')
const filter = ref('')

const filtered = computed(() => logs.value.filter(l => {
  if (filter.value && l.result !== filter.value) return false
  const kw = keyword.value.trim().toLowerCase()
  if (!kw) return true
  return [l.action, l.target, l.username].some(v => String(v || '').toLowerCase().includes(kw))
}))

async function load() {
  loading.value = true
  try {
    const r: any = await getLogs({ page: 1, size: 100 })
    logs.value = Array.isArray(r) ? r : (r?.records || [])
  } catch (e: any) { uni.showToast({ title: '加载失败', icon: 'none' }) }
  finally { loading.value = false }
}

function switchFilter(v: string) { filter.value = v }
function reload() { load() }
function back() { uni.navigateBack({ fail: () => uni.switchTab({ url: '/pages/profile/index' }) }) }

onMounted(load)
</script>

<style scoped lang="scss">
.page-audit { min-height: 100vh; background: #f5f5f7; display: flex; flex-direction: column; }
.nav-bar { display: flex; align-items: center; justify-content: space-between; height: 88rpx; padding: 0 24rpx; background: rgba(255,255,255,.92); backdrop-filter: blur(20rpx); border-bottom: 1rpx solid #e5e7eb; }
.nav-back { display: flex; align-items: center; gap: 8rpx; font-size: 28rpx; color: #4f46e5; font-weight: 600; }
.nav-arrow { font-size: 36rpx; font-weight: 300; }
.nav-title { font-size: 32rpx; font-weight: 700; color: #111827; }
.nav-action { font-size: 44rpx; color: #4f46e5; font-weight: 300; }
.toolbar { padding: 20rpx 24rpx; background: #fff; border-bottom: 1rpx solid #e5e7eb; }
.search-input { height: 72rpx; border: 1rpx solid #e5e7eb; border-radius: 36rpx; padding: 0 28rpx; font-size: 26rpx; background: #f9fafb; }
.seg { display: flex; gap: 8rpx; margin-top: 16rpx; }
.seg-btn { flex: 1; height: 60rpx; line-height: 60rpx; text-align: center; font-size: 24rpx; color: #6b7280; background: #f3f4f6; border-radius: 12rpx; }
.seg-btn.active { background: linear-gradient(135deg,#4f46e5,#7c3aed); color: #fff; font-weight: 600; }
.list-area { flex: 1; padding: 20rpx 24rpx; }
.log-card { background: #fff; border-radius: 20rpx; padding: 24rpx; margin-bottom: 16rpx; box-shadow: 0 2rpx 12rpx rgba(0,0,0,.03); }
.row { display: flex; justify-content: space-between; align-items: center; }
.act { font-size: 28rpx; font-weight: 700; color: #111827; }
.badge { font-size: 22rpx; padding: 4rpx 16rpx; border-radius: 999rpx; }
.badge.ok { background: #dcfce7; color: #16a34a; }
.badge.fail { background: #fee2e2; color: #dc2626; }
.target { display: block; font-size: 25rpx; color: #4b5563; margin-top: 10rpx; word-break: break-all; }
.meta { display: flex; gap: 12rpx; flex-wrap: wrap; font-size: 22rpx; color: #9ca3af; margin-top: 12rpx; }
.hint { text-align: center; font-size: 24rpx; color: #9ca3af; padding: 60rpx 0; }
</style>