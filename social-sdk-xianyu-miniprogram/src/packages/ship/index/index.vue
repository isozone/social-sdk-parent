<template>
  <view class="pg">
    <view class="pg-header">
      <text class="ph-title">发货管理</text>
      <view class="ph-spacer"></view>
      <text class="sec-action" @tap="loadAll">刷新</text>
    </view>

    <view class="pg-body">
      <view class="card-g sum-card">
        <view class="sum-item"><text class="sum-num num">{{ virtualTasks }}</text><text class="sum-label">虚拟发货任务</text></view>
        <view class="sum-item"><text class="sum-num num">{{ shipCards }}</text><text class="sum-label">发货卡密</text></view>
        <view class="sum-item"><text class="sum-num num">{{ deliveryRules }}</text><text class="sum-label">发货匹配规则</text></view>
      </view>

      <view class="sec"><text class="sec-title">发货任务</text></view>
      <navigator url="/packages/virtualShip/tasks/index" class="card-g entry-card">
        <view class="ec-icon tint-primary">🚚</view>
        <view class="ec-body"><text class="ec-title">虚拟发货任务</text><text class="ec-desc">卡密 / 网盘 / 直充 自动发货</text></view>
        <text class="ec-arrow">›</text>
      </navigator>
      <navigator url="/packages/bot/delivery-rules/index" class="card-g entry-card">
        <view class="ec-icon tint-primary">📐</view>
        <view class="ec-body"><text class="ec-title">发货匹配规则</text><text class="ec-desc">订单 → 发货内容匹配策略</text></view>
        <text class="ec-arrow">›</text>
      </navigator>
      <navigator url="/packages/storage/openlist/index" class="card-g entry-card">
        <view class="ec-icon tint-success">☁️</view>
        <view class="ec-body"><text class="ec-title">网盘素材库</text><text class="ec-desc">OpenList 发货素材管理</text></view>
        <text class="ec-arrow">›</text>
      </navigator>
      <view style="height: 40rpx"></view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { api } from '@/api/request'

const virtualTasks = ref(0)
const shipCards = ref(0)
const deliveryRules = ref(0)

async function loadAll() {
  const [v, s, d] = await Promise.allSettled([
    api.get('/api/mini/virtual-ship/tasks', undefined, false),
    api.get('/api/mini/ship-cards', undefined, false),
    api.get('/api/mini/delivery-rules', undefined, false)
  ])
  virtualTasks.value = norm(v)
  shipCards.value = norm(s)
  deliveryRules.value = norm(d)
}

/** 统计真实总数：MyBatis-Plus Page 返回 total；纯数组返回 length */
function norm(r: any): number {
  if (r.status !== 'fulfilled') return 0
  const d = r.value
  if (d && typeof d === 'object' && !Array.isArray(d)) {
    return Number(d.total ?? d.records?.length ?? d.list?.length ?? 0)
  }
  return Array.isArray(d) ? d.length : 0
}

onMounted(loadAll)
</script>

<style scoped lang="scss">
.pg { min-height: 100vh; background: $canvas-soft; }
.sum-card { display: flex; padding: $s-lg; }
.sum-item { flex: 1; display: flex; flex-direction: column; align-items: center; gap: 6rpx; }
.sum-num { font-size: 40rpx; font-weight: 700; color: $primary; }
.sum-label { font-size: 20rpx; color: $ink-3; }
.entry-card { display: flex; align-items: center; gap: 16rpx; padding: $s-lg; }
.ec-icon { width: 72rpx; height: 72rpx; border-radius: $r-md; display: flex; align-items: center; justify-content: center; font-size: 36rpx; flex-shrink: 0; }
.tint-primary { background: $primary-tint; }
.tint-success { background: $success-tint; }
.ec-body { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 4rpx; }
.ec-title { font-size: 28rpx; font-weight: 700; color: $ink; }
.ec-desc { font-size: 20rpx; color: $ink-3; }
.ec-arrow { font-size: 32rpx; color: $ink-4; }
</style>
