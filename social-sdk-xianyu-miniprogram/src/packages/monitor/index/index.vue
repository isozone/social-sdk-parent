<template>
  <view class="page-monitor">
    <view class="nav-bar">
      <navigator url="/packages/monitor/audit-logs/index" hover-class="none" class="nav-back"><text class="nav-arrow">‹</text><text>返回</text></navigator>
      <text class="nav-title">监控面板</text>
      <text class="nav-action" @click="load">⟳</text>
    </view>

    <view class="grid">
      <view class="cell" v-for="s in stats" :key="s.label">
        <text class="cv">{{ s.value }}</text>
        <text class="ck">{{ s.label }}</text>
      </view>
    </view>

    <view class="panel">
      <view class="panel-head"><text class="panel-title">账号维度</text><text class="panel-sub">点击行查看账号详情</text></view>
      <view class="row" v-for="a in accounts" :key="a.id" @click="goDetail(a.id)">
        <view class="row-main">
          <text class="row-name">{{ a.nickname || a.username || ('账号 ' + a.id) }}</text>
          <text class="row-sub">#{{ a.id }}</text>
        </view>
        <text :class="['badge', a.status === 'ACTIVE' ? 'on' : 'off']">{{ a.status === 'ACTIVE' ? '运行中' : (a.status || '-') }}</text>
      </view>
      <view v-if="!accounts.length" class="empty">{{ loading ? '加载中…' : '暂无账号' }}</view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { getDashboard, getAccountStats } from '@/api/dashboard'

const stats = ref<any[]>([])
const accounts = ref<any[]>([])
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    const [d, r]: any[] = await Promise.all([
      getDashboard().catch(() => null),
      getAccountStats({ page: 1, size: 20 }).catch(() => null),
    ])
    stats.value = [
      { label: '账号', value: d?.accountCount ?? d?.accounts ?? 0 },
      { label: '商品', value: d?.productCount ?? d?.products ?? 0 },
      { label: '订单', value: d?.orderCount ?? d?.orders ?? 0 },
      { label: '消息', value: d?.messageCount ?? d?.messages ?? 0 },
    ]
    accounts.value = Array.isArray(r) ? r : (r?.records || [])
  } catch (e: any) { uni.showToast({ title: '加载失败', icon: 'none' }) }
  finally { loading.value = false }
}

function goDetail(id: number) { uni.navigateTo({ url: '/packages/accounts/detail/index?id=' + id }) }

onMounted(load)
</script>

<style scoped lang="scss">
.page-monitor { min-height: 100vh; background: #f5f5f7; }
.nav-bar { display: flex; align-items: center; justify-content: space-between; height: 88rpx; padding: 0 24rpx; background: rgba(255,255,255,.92); backdrop-filter: blur(20rpx); border-bottom: 1rpx solid #e5e7eb; }
.nav-back { display: flex; align-items: center; gap: 8rpx; font-size: 28rpx; color: #4f46e5; font-weight: 600; }
.nav-arrow { font-size: 36rpx; font-weight: 300; }
.nav-title { font-size: 32rpx; font-weight: 700; color: #111827; }
.nav-action { font-size: 44rpx; color: #4f46e5; font-weight: 300; }
.grid { display: grid; grid-template-columns: 1fr 1fr; gap: 16rpx; padding: 24rpx; }
.cell { background: #fff; border-radius: 16rpx; padding: 28rpx; box-shadow: 0 2rpx 12rpx rgba(0,0,0,.03); display: flex; flex-direction: column; gap: 8rpx; }
.cv { font-size: 44rpx; font-weight: 800; color: #4f46e5; }
.ck { font-size: 22rpx; color: #9ca3af; }
.panel { background: #fff; border-radius: 16rpx; margin: 0 24rpx; padding: 24rpx; box-shadow: 0 2rpx 12rpx rgba(0,0,0,.03); }
.panel-head { display: flex; justify-content: space-between; align-items: baseline; margin-bottom: 8rpx; }
.panel-title { font-size: 30rpx; font-weight: 700; color: #111827; }
.panel-sub { font-size: 22rpx; color: #9ca3af; }
.row { display: flex; justify-content: space-between; align-items: center; padding: 20rpx 0; border-bottom: 1rpx solid #f3f4f6; }
.row:last-of-type { border-bottom: none; }
.row-main { display: flex; flex-direction: column; gap: 4rpx; }
.row-name { font-size: 28rpx; color: #111827; font-weight: 600; }
.row-sub { font-size: 22rpx; color: #9ca3af; }
.badge { font-size: 22rpx; padding: 4rpx 16rpx; border-radius: 999rpx; }
.badge.on { background: #dcfce7; color: #16a34a; }
.badge.off { background: #f3f4f6; color: #6b7280; }
.empty { text-align: center; color: #9ca3af; font-size: 24rpx; padding: 40rpx 0; }
</style>