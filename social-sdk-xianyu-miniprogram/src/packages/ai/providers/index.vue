<template>
  <view class="pg page-providers">
    <view class="pg-header">
      <view class="ph-back" @click="goBack"><text class="ph-arrow">‹</text><text>返回</text></view>
      <view class="ph-title-wrap"><text class="ph-title">AI 厂商</text></view>
      <text class="sec-action" @click="reload">⟳</text>
    </view>
    <view class="pg-body">
      <view v-if="loading" class="hint">加载中...</view>
      <view v-if="!loading && list.length === 0" class="empty">
        <text class="empty-ico">🤖</text>
        <text class="empty-txt">暂未配置任何 AI 厂商</text>
      </view>
      <view class="card-g provider-card" v-for="p in list" :key="p.id" @click="expand(p)">
        <view class="pc-head">
          <view class="pc-logo">{{ (p.name || '?')[0] }}</view>
          <view class="pc-info">
            <view class="pc-name">{{ p.name }}</view>
            <view class="pc-sub"><text class="num">{{ p.models?.length || 0 }}</text> 个模型 · {{ p.enabled ? '已启用' : '停用' }}</view>
          </view>
          <text class="pc-status" :class="{ on: p.enabled }">{{ p.enabled ? '●' : '○' }}</text>
        </view>
        <view class="pc-models" v-if="p.expanded && p.models?.length">
          <view class="model-chip" v-for="m in p.models" :key="m.id" :class="{ default: m.defaultModel === 1 }">
            <text class="mc-name">{{ m.displayName || m.modelName }}</text>
            <text class="mc-tag" v-if="m.defaultModel === 1">默认</text>
          </view>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { getProviders, getModels } from '@/api/ai'

const list = ref<any[]>([])
const loading = ref(false)

onMounted(() => reload())

async function reload() {
  loading.value = true
  try {
    const res: any = await getProviders()
    const records = res?.data?.records || res?.records || []
    list.value = records.map((p: any) => ({ ...p, expanded: false, models: [] as any[] }))
    // 预加载每个厂商的模型，保证列表上的模型数量准确
    await Promise.all(list.value.map(async (p: any) => {
      try {
        const mr: any = await getModels(p.id)
        p.models = mr?.data || (Array.isArray(mr) ? mr : [])
      } catch {}
    }))
  } catch (e: any) { uni.showToast({ title: e?.message || '加载失败', icon: 'none' }) }
  finally { loading.value = false }
}

async function expand(p: any) {
  if (p.expanded) { p.expanded = false; return }
  if (!p.models?.length) {
    try {
      const res: any = await getModels(p.id)
      p.models = res?.data || (Array.isArray(res) ? res : [])
    } catch {}
  }
  p.expanded = true
}

function goBack() { uni.navigateBack() }
</script>

<style scoped lang="scss">
.page-providers { min-height: 100vh; background: $canvas-soft; }
.ph-back { display: flex; align-items: center; gap: 8rpx; font-size: 28rpx; color: $primary; font-weight: 600; }
.ph-arrow { font-size: 36rpx; font-weight: 300; }
.ph-title-wrap { flex: 1; }
.provider-card { padding: $s-lg; }
.pc-head { display: flex; align-items: center; gap: 20rpx; }
.pc-logo { width: 72rpx; height: 72rpx; border-radius: $r-md; display: flex; align-items: center; justify-content: center; font-size: 32rpx; color: $primary; font-weight: 700; flex-shrink: 0; background: $primary-tint; }
.pc-info { flex: 1; }
.pc-name { font-size: 30rpx; font-weight: 700; color: $ink; }
.pc-sub { font-size: 22rpx; color: $ink-3; margin-top: 6rpx; }
.pc-status { font-size: 32rpx; color: $ink-4; }
.pc-status.on { color: $success; }
.pc-models { display: flex; flex-wrap: wrap; gap: 12rpx; margin-top: $s-lg; padding-top: $s-lg; border-top: 1rpx solid $hairline; }
.model-chip { display: flex; align-items: center; gap: 8rpx; padding: 12rpx 24rpx; border-radius: $r-md; background: $canvas-soft; font-size: 24rpx; color: $ink-3; }
.model-chip.default { background: $primary-tint; color: $primary; font-weight: 600; }
.mc-tag { font-size: 18rpx; background: $primary; color: $on-primary; padding: 2rpx 10rpx; border-radius: 8rpx; }
</style>