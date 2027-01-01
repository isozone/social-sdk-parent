<template>
  <view class="pg">
    <view class="pg-header">
      <view class="tb-title">
        <text class="tb-name">账号管理</text>
        <text class="tb-sub">{{ list.length }} 个账号</text>
      </view>
      <navigator url="/packages/accounts/add/index" class="tb-add">＋ 添加</navigator>
    </view>

    <scroll-view scroll-y class="list-scroll" @refresherpulling="reload" :refresher-enabled="true" :refresher-triggered="loading">
      <view v-if="loading && list.length === 0" class="hint">加载中…</view>
      <view v-if="!loading && list.length === 0" class="empty">
        <text class="empty-ico">👤</text>
        <text class="empty-txt">暂未添加闲鱼账号</text>
        <navigator url="/packages/accounts/add/index" class="btn-ghost">＋ 添加账号</navigator>
      </view>

      <view class="account-card" v-for="a in list" :key="a.id" @click="openDetail(a)">
        <view class="ac-avatar">
          <image v-if="a.avatar" :src="a.avatar" class="ac-avatar-img" mode="aspectFill" />
          <text v-else class="ac-avatar-text">{{ (a.displayName || a.accountName || 'X').slice(0, 1) }}</text>
        </view>
        <view class="ac-body">
          <view class="ac-name-row">
            <text class="ac-name">{{ a.displayName || a.accountName }}</text>
            <text class="pill ac-status" :class="statusCls(a)">{{ statusText(a) }}</text>
          </view>
          <text class="ac-sub">@{{ a.accountName }} · Chrome {{ a.chromeStatus || '-' }} · L{{ a.shopLevel || '?' }}</text>
          <view class="ac-metrics">
            <text class="m">在售 {{ a.onSaleCount ?? 0 }}</text>
            <text class="m">已售 {{ a.soldCount ?? 0 }}</text>
            <text class="m">浏览 {{ a.reviewNum ?? 0 }}</text>
            <text class="m">Cookie {{ a.cookieExpiresAt ? fmtDate(a.cookieExpiresAt) : '未知' }}</text>
          </view>
        </view>
        <text class="ac-arrow">›</text>
      </view>
      <view style="height: 40rpx"></view>
    </scroll-view>
  </view>
</template>

<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { api } from '@/api/request'

const list = ref<any[]>([])
const loading = ref(false)

async function reload() {
  loading.value = true
  try {
    const res: any = await api.get('/api/mini/accounts', undefined, false)
    list.value = Array.isArray(res) ? res : (res?.records || [])
  } finally { loading.value = false }
}

function openDetail(a: any) { uni.navigateTo({ url: '/packages/accounts/detail/index?id=' + a.id }) }

function statusCls(a: any): string {
  if (a.status === 'ACTIVE') return 'pill-success'
  if (a.status === 'DISABLED') return 'pill-muted'
  return 'pill-warning'
}
function statusText(a: any): string {
  if (a.status === 'ACTIVE') return '在线'
  if (a.status === 'RENEW_FAILED') return '续期失败'
  if (a.status === 'COOKIE_EXPIRED') return 'Cookie 过期'
  if (a.status === 'DISABLED') return '停用'
  return 'Cookie 异常'
}
function fmtDate(d: string): string { return d.length >= 10 ? d.slice(5, 10).replace('-', '/') : d }

onMounted(reload)
</script>

<style scoped lang="scss">
.pg .tb-title { display: flex; flex-direction: column; gap: 4rpx; }
.tb-name { font-size: 36rpx; font-weight: 700; color: $ink; }
.tb-sub { font-size: 22rpx; color: $ink-3; }
.tb-add { height: 56rpx; padding: 0 24rpx; background: $primary; color: $on-primary; font-size: 24rpx; font-weight: 600; border-radius: $r-pill; line-height: 56rpx; }

.list-scroll { flex: 1; height: calc(100vh - 120rpx); padding: $s-lg; }
.hint { font-size: 24rpx; color: $ink-3; text-align: center; padding: 60rpx 0; }
.empty .btn-ghost { margin-top: 16rpx; }

.account-card { background: $canvas; border: 1rpx solid $hairline; border-radius: $r-lg; padding: 24rpx; margin-top: 16rpx; display: flex; align-items: center; gap: 16rpx; box-shadow: $shadow-sm; }
.account-card:first-of-type { margin-top: 0; }
.ac-avatar { width: 84rpx; height: 84rpx; border-radius: $r-md; background: $primary-tint; overflow: hidden; display: flex; align-items: center; justify-content: center; flex-shrink: 0; }
.ac-avatar-img { width: 100%; height: 100%; }
.ac-avatar-text { font-size: 38rpx; font-weight: 700; color: $primary-deep; }
.ac-body { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 6rpx; }
.ac-name-row { display: flex; align-items: center; gap: 10rpx; }
.ac-name { font-size: 30rpx; font-weight: 700; color: $ink; }
.ac-status { font-size: 18rpx; padding: 2rpx 10rpx; }
.ac-sub { font-size: 20rpx; color: $ink-3; }
.ac-metrics { display: flex; flex-wrap: wrap; gap: 12rpx; margin-top: 4rpx; }
.ac-metrics .m { font-size: 18rpx; color: $ink-3; background: $canvas-soft; padding: 4rpx 10rpx; border-radius: $r-xs; }
.ac-arrow { font-size: 34rpx; color: $ink-4; }
</style>
