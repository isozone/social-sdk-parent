<template>
  <view class="page">
    <view class="nav">
      <text class="nav-back" @tap="back">‹</text>
      <text class="nav-title">监控任务</text>
      <text class="nav-refresh" @tap="reload">⟳</text>
    </view>

    <view class="tip">调度中心任务列表，可单独启停或立即触发一次。</view>

    <view v-for="t in tasks" :key="t.taskKey" class="card">
      <view class="top">
        <view class="top-main">
          <text class="name">{{ t.taskName || t.taskKey }}</text>
          <text class="sub" v-if="t.taskKey && t.taskName">{{ t.taskKey }}</text>
        </view>
        <switch :checked="!!t.enabled" :disabled="busy" @change="toggle(t, $event)" style="transform: scale(.8)" />
      </view>
      <view class="row"><text class="k">分类</text><text class="v">{{ t.category || '-' }}</text></view>
      <view class="row"><text class="k">Cron</text><text class="v">{{ t.cron || '-' }}</text></view>
      <view class="row"><text class="k">上次结果</text><text class="v">{{ t.lastResult || '暂无执行结果' }}</text></view>
      <view class="btns">
        <button class="btn" size="mini" :loading="busy" @tap="run(t)">立即执行</button>
      </view>
    </view>
    <view v-if="!tasks.length" class="empty">{{ loading ? '加载中…' : '暂无任务' }}</view>
  </view>
</template>

<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { getTasks, toggleTask, runTask } from '@/api/scheduledTasks'

const tasks = ref<any[]>([])
const loading = ref(false)
const busy = ref(false)

function toast(t: string, icon: any = 'none') { uni.showToast({ title: t, icon }) }

async function reload() {
  loading.value = true
  try {
    const r: any = await getTasks({ page: 1, size: 100 })
    tasks.value = r?.data?.records || r?.data || r?.records || (Array.isArray(r) ? r : [])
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

<style scoped>
.page { min-height: 100vh; background: var(--bg-canvas, #f5f6f8); }
.nav { height: 88rpx; background: var(--bg-surface-1, #fff); display: flex; align-items: center; justify-content: space-between; padding: 0 24rpx; position: sticky; top: 0; z-index: 5; }
.nav-back { font-size: 48rpx; color: var(--el-text-color-secondary, #909399); width: 60rpx; }
.nav-title { font-size: 32rpx; font-weight: 700; flex: 1; text-align: center; }
.nav-refresh { font-size: 34rpx; color: var(--color-primary, #1890ff); width: 60rpx; text-align: right; }
.tip { font-size: 23rpx; color: var(--el-text-color-secondary, #909399); line-height: 1.7; padding: 12rpx 20rpx 4rpx; }
.card { background: var(--bg-surface-1, #fff); border-radius: 16rpx; padding: 24rpx; margin: 0 20rpx 16rpx; border: 1rpx solid var(--border-hairline, #f0f0f0); }
.top { display: flex; justify-content: space-between; align-items: center; margin-bottom: 12rpx; }
.top-main { display: flex; flex-direction: column; gap: 4rpx; }
.name { font-weight: 700; color: var(--text-1, #222); font-size: 28rpx; }
.sub { font-size: 22rpx; color: var(--el-text-color-secondary, #909399); }
.row { display: flex; justify-content: space-between; align-items: center; padding: 6rpx 0; font-size: 25rpx; }
.k { color: var(--el-text-color-secondary, #909399); }
.v { color: var(--text-1, #333); word-break: break-all; max-width: 60%; text-align: right; }
.btns { display: flex; gap: 12rpx; margin-top: 16rpx; }
.btn { background: var(--bg-surface-2, #f2f3f5); color: var(--text-1, #333); border-radius: 10rpx; font-size: 25rpx; margin: 0; }
.btn.pri { background: var(--color-primary, #1890ff); color: #fff; }
.empty { text-align: center; color: var(--el-text-color-placeholder, #bbb); font-size: 26rpx; padding: 60rpx 0; }
</style>