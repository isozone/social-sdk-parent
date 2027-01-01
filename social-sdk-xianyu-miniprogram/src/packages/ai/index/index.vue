<template>
  <view class="pg page-ai-center">
    <view class="pg-header">
      <text class="ph-back" @click="goBack">‹</text>
      <view class="ph-title-wrap"><text class="ph-title">AI 管理中心</text></view>
      <text class="ph-spacer" />
    </view>

    <view class="pg-body">
      <view class="hero">
        <view class="hero-icon">🤖</view>
        <text class="hero-title">AI 管理中心</text>
        <text class="hero-sub">智能助手 · 自动客服 · 运营加速</text>
      </view>

      <view class="card-g stats-card">
        <view class="stat-cell">
          <text class="stat-val num">{{ stats.providers }}</text>
          <text class="stat-label">AI 厂商</text>
        </view>
        <view class="stat-cell">
          <text class="stat-val num">{{ stats.models }}</text>
          <text class="stat-label">可用模型</text>
        </view>
        <view class="stat-cell">
          <text class="stat-val num">{{ stats.calls }}</text>
          <text class="stat-label">本月任务</text>
        </view>
      </view>

      <view class="sec">
        <text class="sec-title">AI 功能中心</text>
      </view>

      <view class="ai-grid">
        <view class="card-g ai-card" v-for="item in entries" :key="item.path" @click="go(item.path)">
          <view class="ai-card-icon" :class="item.iconClass">{{ item.icon }}</view>
          <text class="ai-card-title">{{ item.title }}</text>
          <text class="ai-card-desc">{{ item.desc }}</text>
          <view class="pill" :class="item.badgeClass"><text>{{ item.badge }}</text></view>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { getOpsStats, getProviders, getModels } from '@/api/ai'

const stats = ref({ providers: '—', models: '—', calls: '—' })

onMounted(async () => {
  try {
    const res: any = await getProviders()
    const records = res?.data?.records || res?.records || []
    stats.value.providers = String(records.length || 0)
    if (records.length) {
      const mres: any = await getModels(records[0].id)
      const mlist = mres?.data || (Array.isArray(mres) ? mres : [])
      stats.value.models = String(mlist.filter((m: any) => m.enabled !== false).length || 0)
    } else {
      stats.value.models = '0'
    }
  } catch { stats.value.providers = '0'; stats.value.models = '0' }

  try {
    const ops: any = await getOpsStats()
    const records = ops?.data?.records || ops?.records || []
    stats.value.calls = String(records.length || 0)
  } catch { stats.value.calls = '0' }
})

const entries = [
  {
    title: 'AI 对话测试',
    desc: '接入模型后实时预览生成效果，适合调试提示词',
    icon: '💬',
    iconClass: 'chat',
    badge: '常用',
    badgeClass: 'badge-success',
    path: '/packages/ai/chat/index',
  },
  {
    title: 'AI 客服会话',
    desc: '自动接待买家咨询，接管聊天记录并生成回复建议',
    icon: '🎧',
    iconClass: 'cs',
    badge: '已上线',
    badgeClass: 'badge-primary',
    path: '/packages/ai/cs/index',
  },
  {
    title: 'AI 运营',
    desc: '批量文案生成、标题优化、商品图识别等运营工具',
    icon: '📈',
    iconClass: 'ops',
    badge: '进阶',
    badgeClass: 'badge-warning',
    path: '/packages/ai/ops/index',
  },
  {
    title: 'AI 厂商 & 模型',
    desc: '管理第三方大模型接入，切换默认模型',
    icon: '🧩',
    iconClass: 'model',
    badge: '配置',
    badgeClass: 'badge-muted',
    path: '/packages/ai/providers/index',
  },
]

function go(path: string) { uni.navigateTo({ url: path }) }
function goBack() { uni.navigateBack() }
</script>

<style scoped lang="scss">
.page-ai-center { min-height: 100vh; background: $canvas-soft; }
.ph-back { font-size: 36rpx; color: $ink-3; font-weight: 300; }
.ph-spacer { flex: 1; }
.hero { text-align: center; padding: 48rpx 0 32rpx; }
.hero-icon { font-size: 88rpx; }
.hero-title { display: block; font-size: 28rpx; font-weight: 700; color: $ink; margin-top: 16rpx; }
.hero-sub { display: block; font-size: 22rpx; color: $ink-3; margin-top: 8rpx; }
.stats-card { display: grid; grid-template-columns: 1fr 1fr 1fr; gap: 16rpx; padding: 28rpx 20rpx; margin-bottom: $s-lg; }
.stat-cell { text-align: center; }
.stat-val { font-size: 40rpx; font-weight: 800; color: $primary; }
.stat-label { display: block; font-size: 20rpx; color: $ink-3; margin-top: 6rpx; }
.sec { display: flex; align-items: center; gap: 12rpx; margin: 28rpx 0 20rpx; }
.sec-title { font-size: 26rpx; font-weight: 700; color: $ink; }
.ai-grid { display: grid; grid-template-columns: 1fr 1fr; gap: $s-md; }
.ai-card { padding: 28rpx 24rpx; }
.ai-card-icon { width: 64rpx; height: 64rpx; border-radius: $r-md; display: flex; align-items: center; justify-content: center; font-size: 32rpx; }
.ai-card-icon.chat { background: $primary-tint; }
.ai-card-icon.cs { background: $success-tint; }
.ai-card-icon.ops { background: $warning-tint; }
.ai-card-icon.model { background: $primary-tint-2; }
.ai-card-title { display: block; font-size: 24rpx; font-weight: 700; color: $ink; }
.ai-card-desc { display: block; font-size: 20rpx; color: $ink-3; margin-top: 8rpx; line-height: 1.4; }
.pill { margin-top: 14rpx; font-size: 18rpx; }
</style>