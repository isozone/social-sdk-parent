<template>
  <view class="pg">
    <view class="pg-header">
      <navigator url="/packages/monitor/audit-logs/index" hover-class="none" class="ph-back"><text class="ph-arrow">‹</text><text>返回</text></navigator>
      <text class="ph-title">监控面板</text>
      <text class="ph-refresh" @click="load">⟳</text>
    </view>

    <view class="pg-body">
      <view class="card-g grid">
        <view class="cell" v-for="s2 in stats" :key="s2.label">
          <text class="cv num">{{ s2.value }}</text>
          <text class="ck">{{ s2.label }}</text>
        </view>
      </view>

      <view class="sec"><text class="sec-title">账号维度</text><text class="sec-sub">点击行查看账号详情</text></view>

      <view class="card-g panel">
        <view class="row" v-for="a in accounts" :key="a.accountId ?? a.id" @click="goDetail(a.accountId ?? a.id)">
          <view class="row-main">
            <text class="row-name">{{ a.displayName || a.accountName || ('账号 ' + (a.accountId ?? a.id)) }}</text>
            <text class="row-sub num">#{{ a.accountId ?? a.id }} · 在售 {{ a.onSaleCount ?? 0 }} · 已下架 {{ a.offSaleCount ?? 0 }} · 今日回复 {{ a.todayReplies ?? 0 }}</text>
          </view>
          <text :class="['pill', statusPillClass(a.status)]">{{ statusLabel(a.status) }}</text>
        </view>
        <view v-if="!accounts.length" class="empty">
          <text class="empty-ico">📊</text>
          <text class="empty-txt">{{ loading ? '加载中…' : '暂无账号' }}</text>
        </view>
      </view>
      <view style="height: 40rpx"></view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { getDashboard, getAccountStats } from '@/api/dashboard'

const stats = ref<any[]>([])
const accounts = ref<any[]>([])
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    const [d, r]: any[] = await Promise.all([
      getDashboard().catch(() => null),
      getAccountStats({ page: 1, size: 20 }).catch(() => null),
    ])
    const o: any = d?.overview || d || {}
    stats.value = [
      { label: '账号', value: o.totalAccounts ?? 0 },
      { label: '商品', value: o.totalProducts ?? 0 },
      { label: '订单', value: d?.orderTrend?.reduce((sum: number, t: any) => sum + (Number(t.sold) || 0) + (Number(t.bought) || 0), 0) ?? 0 },
      { label: '消息', value: o.todayReplies ?? 0 },
    ]
    accounts.value = Array.isArray(r) ? r : (r?.records || [])
  } catch (e: any) { uni.showToast({ title: '加载失败', icon: 'none' }) }
  finally { loading.value = false }
}

function goDetail(id: number) { uni.navigateTo({ url: '/packages/accounts/detail/index?id=' + id }) }

const STATUS_LABEL: Record<string, string> = {
  ACTIVE: '运行中', ONLINE: '运行中',
  RENEW_FAILED: '续期失败',
  COOKIE_EXPIRED: 'Cookie 过期', EXPIRED: '已过期',
  INACTIVE: '离线', OFFLINE: '离线',
  BANNED: '已封禁',
}
function statusLabel(s: any) { const v = String(s || '').toUpperCase(); return STATUS_LABEL[v] || s || '-' }
function statusPillClass(s: any) { const v = String(s || '').toUpperCase();
  if (v === 'ACTIVE' || v === 'ONLINE') return 'pill-success'
  if (v === 'RENEW_FAILED') return 'pill-warning'
  if (v === 'COOKIE_EXPIRED' || v === 'EXPIRED' || v === 'BANNED') return 'pill-danger'
  return 'pill-muted' }

onMounted(load)
</script>

<style scoped lang="scss">
.pg { min-height: 100vh; background: $canvas-soft; }
.ph-back { display: flex; align-items: center; gap: 6rpx; font-size: 28rpx; color: $primary; font-weight: 600; }
.ph-arrow { font-size: 36rpx; font-weight: 300; }
.ph-refresh { font-size: 34rpx; color: $primary; width: 60rpx; text-align: right; }
.grid { display: grid; grid-template-columns: repeat(2, 1fr); gap: $s-md; }
.cell { background: $canvas-soft; border: 1rpx solid $hairline; border-radius: $r-sm; padding: $s-lg; text-align: center; }
.cv { display: block; font-size: 36rpx; font-weight: 700; color: $ink; }
.ck { font-size: 22rpx; color: $ink-3; display: block; margin-top: 6rpx; }
.sec-sub { font-size: 22rpx; color: $ink-3; font-weight: 400; }
.panel { padding: 0; }
.row { display: flex; align-items: center; justify-content: space-between; padding: $s-lg; border-bottom: 1rpx solid $hairline; }
.row:last-child { border-bottom: none; }
.row-main { display: flex; flex-direction: column; gap: 4rpx; min-width: 0; }
.row-name { font-size: 28rpx; font-weight: 600; color: $ink; }
.row-sub { font-size: 22rpx; color: $ink-3; }
</style>
