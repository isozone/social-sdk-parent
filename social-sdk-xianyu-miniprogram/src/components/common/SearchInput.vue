<template>
  <view class="search-input">
    <text class="search-icon">🔍</text>
    <input class="si" v-model="localValue" :placeholder="placeholder" @confirm="$emit('search', localValue)" />
  </view>
</template>

<script setup lang="ts">
import { ref } from 'vue'

withDefaults(defineProps<{
  placeholder?: string
  modelValue?: string
}>(), {
  placeholder: '搜索...',
  modelValue: ''
})

const emit = defineEmits<{
  'update:modelValue': [value: string]
  search: [value: string]
}>()

const localValue = ref('')
</script>

<style scoped lang="scss">
.search-input { display: flex; align-items: center; gap: 12rpx; background: $canvas; border: 1rpx solid $hairline-input; border-radius: $r-md; padding: 16rpx 20rpx; }
.search-icon { font-size: 28rpx; }
.si { flex: 1; font-size: 26rpx; color: $ink; }
</style>