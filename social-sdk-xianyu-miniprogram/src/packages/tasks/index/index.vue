<template>
  <view class="pg">
    <view class="pg-header">
      <text class="ph-back" @tap="back">‹</text>
      <text class="ph-title">监控任务</text>
      <text class="ph-refresh" @tap="reload">⟳</text>
    </view>

    <view class="pg-body">
      <view class="tip">调度中心任务列表，可单独启停或立即触发一次。</view>

      <view v-for="t in tasks" :key="t.taskKey" class="card-g">
        <view class="top">
          <view class="top-main">
            <text class="name">{{ t.taskName || t.taskKey }}</text>
            <text class="sub num" v-if="t.taskKey && t.taskName">{{ t.taskKey }}</text>
          </view>
          <switch :checked="!!t.enabled" :disabled="busy" @change="toggle(t, $event)" style="transform: scale(.8)" />
        </view>
        <view class="row"><text class="k">分类</text><text class="v">{{ t.category || '-' }}</text></view>
        <view class="row"><text class="k">Cron</text><text class="v num">{{ t.cron || '-' }}</text></view>
        <view class="row"><text class="k">上次结果</text><text :class="['v', t.lastError ? 'v-err' : '']">{{ t.lastResult || '暂无执行结果' }}<text class="sub dur" v-if="lastDuration(t)">（耗时 {{ lastDuration(t) }}）</text></text></view>
        <view class="row" v-if="t.lastRunAt"><text class="k">上次运行</text><text class="v num">{{ fmtTime(t.lastRunAt) }}</text></view>
        <view class="row" v-if="t.lastError"><text class="k">失败原因</text><text class="v err">{{ t.lastError }}</text></view>
        <view class="btns">
          <button class="btn-primary" :loading="busy" @tap="run(t)">立即执行</button>
        </view>
      </view>
      <view v-if="!tasks.length" class="empty">
        <text class="empty-ico">🗓️</text>
        <text class="empty-txt">{{ loading ? '加载中…' : '暂无任务' }}</text>
      </view>
      <view style="height: 40rpx"></view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { getTasks, toggleTask, runTask } from '@/api/scheduledTasks'
import { formatDateTime } from '@/utils/time'

const tasks = ref<any[]>([])

function fmtTime(t?: string | null) { return t ? formatDateTime(t) : '' }
function lastDuration(t: any) { return t.lastDurationMs != null ? Math.round(t.lastDurationMs / 1000) + 's' : '' }
const loading = ref(false)
const busy = ref(false)

function toast(t: string, icon: any = 'none') { uni.showToast({ title: t, icon }) }

async function reload() {
  loading.value = true
  try {
    const r: any = await getTasks({ page: 1, size: 100 })
    // request.ts 已解包 data；r 即 { records, total, ... }
    tasks.value = r?.records || (Array.isArray(r) ? r : [])
  } catch (e: any) { toast('读取失败：' + (e?.message || e)) }
  finally { loading.value = false }
}

async function toggle(t: any, e: any) {
  const enabled = !!e.detail.value
  busy.value = true
  try {
    const res: any = await toggleTask(t.taskKey, enabled)
    if (res && res.success === false) { toast(res.message || '切换失败'); t.enabled = !enabled; return }
    t.enabled = enabled; toast(enabled ? '已启用' : '已停用', 'success')
  } catch (err: any) { toast('操作失败：' + (err?.message || err)) }
  finally { busy.value = false }
}

async function run(t: any) {
  busy.value = true
  try {
    const res: any = await runTask(t.taskKey)
    if (res && res.success === false) return toast(res.message || '执行失败')
    toast('已触发', 'success'); await reload()
  } catch (e: any) { toast('执行失败：' + (e?.message || e)) }
  finally { busy.value = false }
}

function back() { uni.navigateBack({ fail: () => uni.switchTab({ url: '/pages/profile/index' }) }) }

onMounted(reload)
</script>

<style scoped lang="scss">
.pg { min-height: 100vh; background: $canvas-soft; }
.ph-back { font-size: 40rpx; color: $primary; width: 60rpx; }
.ph-title { font-size: 32rpx; font-weight: 700; color: $ink; flex: 1; text-align: center; }
.ph-refresh { font-size: 34rpx; color: $primary; width: 60rpx; text-align: right; }
.tip { font-size: 23rpx; color: $ink-3; line-height: 1.7; padding: 0 0 12rpx; }
.card-g { margin: 0 0 16rpx; padding: 24rpx; }
.top { display: flex; justify-content: space-between; align-items: center; margin-bottom: 12rpx; }
.top-main { display: flex; flex-direction: column; gap: 4rpx; }
.name { font-weight: 700; color: $ink; font-size: 28rpx; }
.sub { font-size: 22rpx; color: $ink-3; }
.sub.dur { font-size: 20rpx; color: $ink-3; margin-left: 8rpx; }
.row { display: flex; justify-content: space-between; align-items: center; padding: 6rpx 0; font-size: 25rpx; }
.v-err { color: $danger; }
.v.err { color: $danger; font-weight: 600; }
.k { color: $ink-3; }
.v { color: $ink-2; word-break: break-all; max-width: 60%; text-align: right; }
.btns { display: flex; gap: 12rpx; margin-top: 16rpx; }
.empty { text-align: center; padding: 60rpx 0; }
</style>
