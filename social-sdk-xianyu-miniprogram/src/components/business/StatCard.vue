<template>
  <view class="stat-card">
    <view class="stat-icon" :class="'icon-' + color">
      <text>{{ icon }}</text>
    </view>
    <view class="stat-value">{{ value }}</view>
    <view class="stat-unit">{{ unit }}</view>
    <view v-if="trend" class="stat-trend" :class="trendDir === 'up' ? 'trend-up' : 'trend-down'">
      {{ trend > 0 ? '↑' : '↓' }}{{ Math.abs(trend) }}%
    </view>
  </view>
</template>

<script setup lang="ts">
interface Props {
  icon: string
  value: number | string
  unit: string
  trend?: number
  trendDir?: 'up' | 'down'
  color?: 'purple' | 'cyan' | 'amber' | 'green'
}

const props = withDefaults(defineProps<Props>(), {
  trend: undefined,
  trendDir: 'up',
  color: 'purple'
})
</script>

<style scoped lang="scss">
.stat-card { background: $canvas; border-radius: $r-lg; padding: 24rpx; border: 1rpx solid $hairline; box-shadow: $shadow-sm; display: flex; flex-direction: column; align-items: center; }
.stat-card:active { opacity: .85; }
.stat-icon { width: 64rpx; height: 64rpx; border-radius: $r-md; display: flex; align-items: center; justify-content: center; font-size: 28rpx; margin-bottom: 16rpx; }
.stat-icon.icon-purple { background: $primary-tint; color: $primary-deep; }
.stat-icon.icon-cyan { background: #e6f4fb; color: $info; }
.stat-icon.icon-amber { background: $warning-tint; color: $warning; }
.stat-icon.icon-green { background: $success-tint; color: $success; }
.stat-value { font-size: 44rpx; font-weight: 800; color: $ink; line-height: 1.3; font-variant-numeric: tabular-nums; }
.stat-unit { font-size: 22rpx; color: $ink-3; margin-top: 4rpx; }
.stat-trend { font-size: 20rpx; margin-top: 8rpx; font-weight: 600; font-variant-numeric: tabular-nums; }
.stat-trend.trend-up { color: $success; }
.stat-trend.trend-down { color: $danger; }
</style>