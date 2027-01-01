<template>
  <view v-if="visible" class="confirm-mask" @click="$emit('cancel')">
    <view class="confirm-dialog" @click.stop>
      <text class="confirm-title">{{ title }}</text>
      <text class="confirm-content">{{ content }}</text>
      <view class="confirm-actions">
        <button class="btn-cancel" @click="$emit('cancel')">{{ cancelText }}</button>
        <button class="btn-confirm" :style="{ background: confirmColor }" @click="$emit('confirm')">{{ confirmText }}</button>
      </view>
    </view>
  </view>
</template>

<script setup lang="ts">
withDefaults(defineProps<{
  visible: boolean
  title: string
  content: string
  confirmText?: string
  cancelText?: string
  confirmColor?: string
}>(), {
  confirmText: '确认',
  cancelText: '取消',
  confirmColor: '#533afd'
})

defineEmits<{
  confirm: []
  cancel: []
}>()
</script>

<style scoped lang="scss">
.confirm-mask { position: fixed; inset: 0; background: rgba(13,37,61,.45); display: flex; align-items: center; justify-content: center; z-index: 999; }
.confirm-dialog { width: 600rpx; background: $canvas; border-radius: $r-lg; padding: 40rpx; box-shadow: $shadow-md; }
.confirm-title { font-size: 32rpx; font-weight: 700; color: $ink; display: block; margin-bottom: 12rpx; }
.confirm-content { font-size: 28rpx; color: $ink-3; display: block; margin-bottom: 32rpx; line-height: 1.6; }
.confirm-actions { display: flex; gap: 20rpx; }
.btn-cancel, .btn-confirm { flex: 1; height: 80rpx; border-radius: $r-md; font-size: 28rpx; border: none; }
.btn-cancel { background: $canvas-soft; color: $ink-2; }
.btn-confirm { color: #fff; font-weight: 600; }
</style>