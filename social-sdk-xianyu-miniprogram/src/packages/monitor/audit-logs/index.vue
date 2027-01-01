<template>
  <view class="pg">
    <view class="pg-header">
      <view class="ph-back" @click="back"><text class="ph-arrow">‹</text><text>返回</text></view>
      <text class="ph-title">审计日志</text>
      <text class="ph-refresh" @click="load">⟳</text>
    </view>

    <view class="toolbar">
      <view class="search-input"><input class="si" v-model="keyword" placeholder="搜索操作/资源/操作人" confirm-type="search" @confirm="reload" /></view>
      <view class="seg">
        <view class="seg-btn" :class="{ active: filter === '' }" @click="switchFilter('')">全部</view>
        <view class="seg-btn" :class="{ active: filter === 'SUCCESS' }" @click="switchFilter('SUCCESS')">成功</view>
        <view class="seg-btn" :class="{ active: filter === 'FAILURE' }" @click="switchFilter('FAILURE')">失败</view>
      </view>
    </view>

    <scroll-view scroll-y class="list-area">
      <view v-if="loading" class="hint">加载中…</view>
      <view v-for="l in filtered" :key="l.id" class="card-g log-card">
        <view class="row">
          <text class="act">{{ l.action }}</text>
          <text :class="['pill', l.resourceType === 'FAILURE' ? 'pill-fail' : 'pill-ok']">{{ l.resourceType === 'FAILURE' ? '失败' : '成功' }}</text>
        </view>
        <text class="target" v-if="l.detail">{{ shortDetail(l.detail) }}</text>
        <view class="meta">
          <text v-if="l.resourceId != null">资源: {{ l.resourceId }}</text>
          <text v-if="l.operatorName">{{ l.operatorName }}</text>
          <text v-if="l.ipAddress">{{ l.ipAddress }}</text>
          <text class="num">{{ fmtTime(l.actionTime || l.createdAt) }}</text>
        </view>
      </view>
      <view v-if="!loading && !filtered.length" class="empty">
        <text class="empty-ico">📋</text>
        <text class="empty-txt">暂无日志</text>
      </view>
      <view v-if="!loading && filtered.length" class="hint">共 {{ logs.length }} 条</view>
    </scroll-view>
  </view>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import { getLogs } from '@/api/audit'
import type { AuditLog } from '@/api/audit'
import { formatDateTime } from '@/utils/time'

const logs = ref<AuditLog[]>([])
const loading = ref(false)
const keyword = ref('')
const filter = ref('')

function fmtTime(t?: string) { return t ? formatDateTime(t) : '' }

// detail 字段可能很长（含完整参数/堆栈），展示时截断避免撑爆卡片
function shortDetail(d?: string) {
  if (!d) return ''
  const clean = d.split('|')[0].trim()
  return clean.length > 80 ? clean.slice(0, 80) + '…' : clean
}

const filtered = computed(() => logs.value.filter(l => {
  if (filter.value && l.resourceType !== filter.value) return false
  const kw = keyword.value.trim().toLowerCase()
  if (!kw) return true
  return [l.action, l.operatorName, l.detail, String(l.resourceId ?? '')].some(v => String(v || '').toLowerCase().includes(kw))
}))

async function load() {
  loading.value = true
  try {
    const r: any = await getLogs({ page: 1, size: 100 })
    logs.value = Array.isArray(r) ? r : (r?.records || [])
  } catch (e: any) { uni.showToast({ title: '加载失败', icon: 'none' }) }
  finally { loading.value = false }
}

function switchFilter(v: string) { filter.value = v }
function reload() { load() }
function back() { uni.navigateBack({ fail: () => uni.switchTab({ url: '/pages/profile/index' }) }) }

onMounted(load)
</script>

<style scoped lang="scss">
.pg { min-height: 100vh; background: $canvas-soft; display: flex; flex-direction: column; }
.ph-back { display: flex; align-items: center; gap: 6rpx; font-size: 28rpx; color: $primary; font-weight: 600; }
.ph-arrow { font-size: 36rpx; font-weight: 300; }
.ph-refresh { font-size: 34rpx; color: $primary; width: 60rpx; text-align: right; }
.toolbar { padding: 20rpx $s-lg; background: $canvas; border-bottom: 1rpx solid $hairline; }
.search-input { height: 72rpx; border: 1rpx solid $hairline; border-radius: $r-pill; padding: 0 28rpx; background: $canvas-soft; display: flex; align-items: center; }
.si { font-size: 26rpx; flex: 1; }
.seg { display: flex; gap: 8rpx; margin-top: 16rpx; }
.seg-btn { flex: 1; height: 60rpx; line-height: 60rpx; text-align: center; font-size: 24rpx; color: $ink-3; background: $canvas-soft; border-radius: $r-sm; }
.seg-btn.active { background: $primary; color: $on-primary; font-weight: 600; }
.list-area { flex: 1; padding: 20rpx $s-lg; }
.hint { text-align: center; padding: 40rpx 0; font-size: 24rpx; color: $ink-3; }
.log-card { padding: 24rpx; }
.row { display: flex; justify-content: space-between; align-items: center; }
.act { font-size: 28rpx; font-weight: 700; color: $ink; }
.pill-ok { background: $success-tint; color: $success; }
.pill-fail { background: $danger-tint; color: $danger; }
.target { display: block; font-size: 25rpx; color: $ink-3; margin-top: 10rpx; word-break: break-all; }
.meta { display: flex; gap: 12rpx; flex-wrap: wrap; font-size: 22rpx; color: $ink-3; margin-top: 12rpx; }
.empty { text-align: center; padding: 80rpx 0; }
.empty-ico { font-size: 64rpx; display: block; margin-bottom: 12rpx; }
.empty-txt { font-size: 26rpx; color: $ink-3; }
</style>
