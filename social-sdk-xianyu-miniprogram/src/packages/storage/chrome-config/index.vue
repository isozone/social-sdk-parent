<template>
  <view class="pg">
    <view class="pg-header">
      <text class="ph-back" @click="goBack">‹</text>
      <text class="ph-title">Chrome 配置</text>
      <text class="ph-refresh" @click="detectAll">⟳</text>
    </view>

    <view class="pg-body">
      <view class="card-g" v-if="loading && !current && !result">
        <text class="card-title">当前配置</text>
        <text class="json" style="color:$ink-4">加载中…</text>
      </view>

      <view class="card-g" v-if="!loading && !current && !result">
        <text class="card-title">当前配置</text>
        <text class="json" style="color:$ink-4">暂无已保存的 Chrome 配置（可点击"检测当前环境"探测）</text>
      </view>

      <view class="card-g" v-if="current">
        <text class="card-title">当前配置</text>
        <text class="json">{{ prettyCurrent }}</text>
      </view>

      <view class="card-g">
        <text class="card-title">检测与保存</text>
        <view class="btns">
          <button class="btn-ghost" @click="detectOne">检测当前环境</button>
          <button class="btn-ghost" @click="detectAll">检测全部账号</button>
          <button class="btn-ghost" @click="saveCfg">保存配置</button>
          <button class="btn-ghost" @click="validateCfg">校验配置</button>
        </view>
      </view>

      <view class="card-g" v-if="result">
        <text class="card-title">检测结果</text>
        <text class="json">{{ pretty }}</text>
      </view>
      <view style="height: 40rpx"></view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { detect, detectAll as detectAllApi, getConfig, save, validate } from '@/api/chromeConfig'

const result = ref<any>(null)
const current = ref<any>(null)  // 已保存的配置（首屏展示）
const loading = ref(false)
const pretty = computed(() => {
  try { return JSON.stringify(result.value, null, 2) } catch { return String(result.value) }
})
const prettyCurrent = computed(() => {
  try { return JSON.stringify(current.value, null, 2) } catch { return String(current.value) }
})

onMounted(async () => {
  loading.value = true
  try { current.value = await getConfig() } catch { /* 暂无配置 */ }
  finally { loading.value = false }
})

async function detectOne() {
  try {
    result.value = await detect()
    uni.showToast({ title: '检测完成', icon: 'success' })
  } catch (e: any) {
    uni.showToast({ title: e?.message || '检测失败', icon: 'none' })
  }
}

async function detectAll() {
  try {
    result.value = await detectAllApi()
    uni.showToast({ title: '检测完成', icon: 'success' })
  } catch (e: any) {
    uni.showToast({ title: e?.message || '检测失败', icon: 'none' })
  }
}

async function saveCfg() {
  try {
    result.value = await save(result.value || {})
    uni.showToast({ title: '已保存', icon: 'success' })
  } catch (e: any) {
    uni.showToast({ title: e?.message || '保存失败', icon: 'none' })
  }
}

async function validateCfg() {
  try {
    result.value = await validate(result.value || {})
    uni.showToast({ title: '校验完成', icon: 'success' })
  } catch (e: any) {
    uni.showToast({ title: e?.message || '校验失败', icon: 'none' })
  }
}

function goBack() {
  uni.navigateBack({ fail: () => uni.switchTab({ url: '/pages/profile/index' }) })
}
</script>

<style scoped lang="scss">
.pg { min-height: 100vh; background: $canvas-soft; }
.ph-back { font-size: 44rpx; color: $ink-3; width: 60rpx; }
.ph-title { font-size: 32rpx; font-weight: 700; color: $ink; flex: 1; text-align: center; }
.ph-refresh { font-size: 34rpx; color: $primary; width: 60rpx; text-align: right; }
.card-title { font-size: 30rpx; font-weight: 700; color: $ink; display: block; margin-bottom: 16rpx; }
.btns { display: flex; flex-wrap: wrap; gap: 12rpx; }
.btns button { flex: 1; min-width: 200rpx; }
.json { white-space: pre-wrap; word-break: break-all; font-size: 22rpx; color: $ink-3; display: block; }
</style>
