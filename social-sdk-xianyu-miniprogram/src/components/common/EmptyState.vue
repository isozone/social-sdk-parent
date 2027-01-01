<template>
  <view class="empty">
    <text class="empty-ico">{{ icon || '📭' }}</text>
    <text class="empty-txt">{{ text || '暂无数据' }}</text>
    <button v-if="actionText" class="btn-ghost" style="margin-top: 32rpx;" @click="$emit('action')">{{ actionText }}</button>
  </view>
</template>

<script setup lang="ts">
withDefaults(defineProps<{
  text?: string
  actionText?: string
  icon?: string
}>(), {
  text: '暂无数据',
  actionText: '',
  icon: ''
})

defineEmits<{
  action: []
}>()
</script>

<style scoped>
</style>