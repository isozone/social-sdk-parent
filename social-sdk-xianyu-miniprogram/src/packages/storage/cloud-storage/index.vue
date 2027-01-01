<template>
  <view class="pg">
    <view class="pg-header">
      <text class="ph-back" @click="goBack">‹</text>
      <text class="ph-title">网盘存储</text>
      <text class="ph-refresh" @click="load">⟳</text>
    </view>

    <scroll-view scroll-y class="pg-body">
      <view v-if="loading" class="hint">加载中...</view>
      <view v-if="!loading && !accounts.length" class="empty">
        <text class="empty-ico">🗄️</text>
        <text class="empty-txt">暂无网盘账号</text>
      </view>

      <view class="card-g" v-for="a in accounts" :key="a.id">
        <view class="row">
          <text class="name">{{ a.name || a.provider || ('账号 ' + a.id) }}</text>
          <text class="pill" :class="a.status === '停用' || a.enabled === false ? 'pill-off' : 'pill-ok'">{{ a.status || (a.enabled ? '启用' : '停用') }}</text>
        </view>
        <text class="meta">ID <text class="num">{{ a.id }}</text> · {{ a.type || a.driver || '-' }}</text>
        <view class="actions">
          <button class="btn-ghost" @click="openAuth(a)">授权</button>
          <button class="btn-ghost" @click="listFiles(a)">文件</button>
        </view>
      </view>
      <view style="height: 40rpx"></view>
    </scroll-view>
  </view>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { getAccounts, getAuthUrl, getFiles } from '@/api/cloudStorage'

const accounts = ref<any[]>([])
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    const res: any = await getAccounts({ page: 1, size: 50 })
    accounts.value = Array.isArray(res) ? res : (res?.records || res?.list || [])
  } catch (e: any) {
    uni.showToast({ title: e?.message || '加载失败', icon: 'none' })
  } finally {
    loading.value = false
  }
}

async function openAuth(a: any) {
  try {
    const res: any = await getAuthUrl({ accountId: a.id, storageAccountId: a.id })
    const url = res?.url || res?.authUrl || res
    if (typeof url === 'string' && url) {
      uni.setClipboardData({ data: url })
      uni.showToast({ title: '授权链接已复制', icon: 'none' })
    } else {
      uni.showToast({ title: '无授权链接', icon: 'none' })
    }
  } catch (e: any) {
    uni.showToast({ title: e?.message || '获取授权失败', icon: 'none' })
  }
}

async function listFiles(a: any) {
  try {
    const res: any = await getFiles({ storageAccountId: a.id, page: 1, size: 20 })
    const rows = Array.isArray(res) ? res : (res?.records || [])
    uni.showModal({
      title: '文件列表',
      content: rows.length ? rows.slice(0, 8).map((f: any) => f.name || f.fileName || f.id).join('\n') : '暂无文件',
      showCancel: false,
    })
  } catch (e: any) {
    uni.showToast({ title: e?.message || '读取文件失败', icon: 'none' })
  }
}

function goBack() {
  uni.navigateBack({ fail: () => uni.switchTab({ url: '/pages/profile/index' }) })
}

onMounted(load)
</script>

<style scoped lang="scss">
.pg { min-height: 100vh; background: $canvas-soft; display: flex; flex-direction: column; }
.ph-back { font-size: 44rpx; color: $ink-3; width: 60rpx; }
.ph-title { font-size: 32rpx; font-weight: 700; color: $ink; flex: 1; text-align: center; }
.ph-refresh { font-size: 34rpx; color: $primary; width: 60rpx; text-align: right; }
.hint { text-align: center; color: $ink-3; padding: 40rpx 0; }
.empty { text-align: center; padding: 60rpx 0; }
.card-g { padding: 28rpx; margin-bottom: 16rpx; }
.row { display: flex; justify-content: space-between; align-items: center; }
.name { font-size: 30rpx; font-weight: 700; color: $ink; }
.pill { font-size: 22rpx; padding: 4rpx 14rpx; border-radius: $r-pill; }
.pill-ok { background: $success-tint; color: $success; }
.pill-off { background: $canvas-soft; color: $ink-3; }
.meta { display: block; margin-top: 10rpx; color: $ink-3; font-size: 22rpx; }
.actions { display: flex; gap: 16rpx; margin-top: 18rpx; }
.actions button { flex: 1; }
</style>