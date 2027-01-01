<template>
  <view class="pg">
    <view class="pg-header">
      <navigator url="/packages/accounts/list/index" hover-class="none" class="ph-back"><text>‹</text><text>返回</text></navigator>
      <text class="ph-title">账号详情</text>
      <view class="ph-spacer"></view>
    </view>

    <scroll-view scroll-y class="pg-body">
      <view class="profile-header">
        <view class="avatar-wrap">
          <image v-if="account.avatar" :src="account.avatar" class="avatar-img" mode="aspectFill" />
          <text v-else>{{ (account.displayName || account.accountName || '?').slice(0, 1) }}</text>
        </view>
        <text class="account-name">{{ account.displayName || account.accountName || '未命名账号' }}</text>
        <text class="pill status-tag" :class="statusCls(account)">{{ statusText(account) }}</text>
      </view>

      <view class="stats-row">
        <view class="stat-box"><text class="num">{{ account.onSaleCount ?? 0 }}</text><text class="lbl">在售</text></view>
        <view class="stat-box"><text class="num">{{ account.soldCount ?? 0 }}</text><text class="lbl">已售</text></view>
        <view class="stat-box"><text class="num">{{ account.purchaseCount ?? 0 }}</text><text class="lbl">购买</text></view>
        <view class="stat-box"><text class="num">{{ account.reviewNum ?? 0 }}</text><text class="lbl">评价</text></view>
      </view>

      <view class="card-g">
        <text class="sec-label">账号信息</text>
        <view class="info-row"><text class="k">账号</text><text class="v">@{{ account.accountName }}</text></view>
        <view class="info-row"><text class="k">闲鱼用户 ID</text><text class="v">{{ account.userId || '-' }}</text></view>
        <view class="info-row"><text class="k">卖家等级</text><text class="v">{{ account.shopLevel || '-' }}</text></view>
        <view class="info-row"><text class="k">IP 归属</text><text class="v">{{ account.ipLocation || '-' }}</text></view>
        <view class="info-row"><text class="k">粉丝 / 关注</text><text class="v">{{ account.followers ?? 0 }} / {{ account.following ?? 0 }}</text></view>
        <view class="info-row"><text class="k">简介</text><text class="v">{{ account.introduction || '-' }}</text></view>
        <view class="info-row last"><text class="k">备注</text><text class="v">{{ account.remark || '无' }}</text></view>
      </view>

      <view class="card-g">
        <text class="sec-label">运行状态</text>
        <view class="info-row"><text class="k">Chrome</text><text class="v">{{ chromeText(account.chromeStatus) }}</text></view>
        <view class="info-row"><text class="k">最近登录</text><text class="v">{{ fmtDate(account.lastLoginAt) }}</text></view>
        <view class="info-row"><text class="k">最近保活</text><text class="v">{{ fmtDate(account.lastKeepaliveAt) }}</text></view>
        <view class="info-row"><text class="k">IM 心跳</text><text class="v">{{ fmtDate(account.imTokenExpiresAt) }}</text></view>
        <view class="info-row"><text class="k">Cookie 到期</text><text class="v">{{ fmtDate(account.cookieExpiresAt) }}</text></view>
        <view class="info-row last" v-if="account.lastError"><text class="k">最近错误</text><text class="v err">{{ account.lastError }}</text></view>
      </view>

      <view class="btn-group">
        <button class="btn-primary" @click="syncProfile">同步资料</button>
        <button class="btn-secondary" @click="toggleStatus">{{ account.status === 'ACTIVE' ? '停用' : '启用' }}账号</button>
        <button class="btn-danger" @click="confirmDelete">删除账号</button>
      </view>
    </scroll-view>
  </view>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { api } from '@/api/request'
const account = ref<any>({})
onLoad(async (options: any) => { if (options?.id) await loadAccount(Number(options.id)) })

async function loadAccount(id: number) {
  try { const r: any = await api.get(`/api/mini/accounts/${id}`, undefined, false); account.value = r }
  catch (e: any) { uni.showToast({ title: e?.message || '加载失败', icon: 'none' }) }
}
async function syncProfile() {
  try { await api.post(`/api/mini/accounts/${account.value.id}/profile/sync`, {}, false); uni.showToast({ title: '同步成功', icon: 'success' }); await loadAccount(account.value.id) }
  catch (e: any) { uni.showToast({ title: e?.message || '同步失败', icon: 'none' }) }
}
async function toggleStatus() {
  const target = account.value.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE'
  uni.showModal({ title: '提示', content: target === 'DISABLED' ? '确定停用此账号？' : '确定启用此账号？', success: async res => {
    if (!res.confirm) return
    try { await api.put(`/api/mini/accounts/${account.value.id}/status`, { status: target }, false); uni.showToast({ title: '已更新', icon: 'success' }); await loadAccount(account.value.id) }
    catch (e: any) { uni.showToast({ title: e?.message || '操作失败', icon: 'none' }) }
  }})
}
function confirmDelete() {
  uni.showModal({ title: '删除确认', content: '确定删除此账号？', confirmColor: '#ef4444', success: async res => {
    if (!res.confirm) return
    try { await api.delete(`/api/mini/accounts/${account.value.id}`, undefined, false); uni.showToast({ title: '已删除', icon: 'success' }); setTimeout(() => uni.navigateBack(), 500) } catch {}
  }})
}

function statusCls(a: any): string {
  if (a.status === 'ACTIVE') return 'pill-success'
  if (a.status === 'DISABLED') return 'pill-muted'
  return 'pill-warning'
}
function statusText(a: any): string {
  if (a.status === 'ACTIVE') return '运行中'
  if (a.status === 'RENEW_FAILED') return '续期失败'
  if (a.status === 'COOKIE_EXPIRED') return 'Cookie 过期'
  if (a.status === 'DISABLED') return '已停用'
  return 'Cookie 异常'
}
function chromeText(s: any): string {
  if (!s) return '未启动'
  const m: Record<string, string> = { RUNNING: '● 运行中', STOPPED: '○ 已停止', CRASHED: '✕ 已崩溃' }
  return m[s] || s
}
function fmtDate(d: any): string {
  if (!d) return '-'
  return d.length >= 19 ? d.slice(0, 19).replace('T', ' ') : d
}
</script>

<style scoped lang="scss">
.pg .ph-back { display: flex; align-items: center; gap: 6rpx; font-size: 28rpx; color: $primary; font-weight: 600; }
.pg .ph-title { font-size: 32rpx; font-weight: 700; color: $ink; }
.pg .ph-spacer { flex: 1; }

.profile-header { display: flex; flex-direction: column; align-items: center; gap: 12rpx; padding: 24rpx 0; }
.avatar-wrap { width: 120rpx; height: 120rpx; border-radius: $r-lg; background: $primary-tint; display: flex; align-items: center; justify-content: center; overflow: hidden; font-size: 56rpx; font-weight: 700; color: $primary-deep; }
.avatar-img { width: 100%; height: 100%; }
.account-name { font-size: 32rpx; font-weight: 700; color: $ink; }
.status-tag { margin-top: 4rpx; }

.stats-row { display: grid; grid-template-columns: repeat(4,1fr); gap: 16rpx; margin-bottom: 20rpx; }
.stat-box { background: $canvas; border: 1rpx solid $hairline; border-radius: $r-md; padding: 20rpx 0; display: flex; flex-direction: column; align-items: center; gap: 6rpx; box-shadow: $shadow-sm; }
.stat-box .num { font-size: 32rpx; font-weight: 700; color: $primary; }
.stat-box .lbl { font-size: 20rpx; color: $ink-3; }

.sec-label { font-size: 26rpx; font-weight: 600; color: $ink; display: block; margin-bottom: 16rpx; }
.info-row { display: flex; justify-content: space-between; padding: 12rpx 0; border-bottom: 1rpx solid $hairline; font-size: 24rpx; }
.info-row.last { border-bottom: none; }
.info-row .k { color: $ink-3; }
.info-row .v { color: $ink; font-weight: 500; }
.info-row .v.err { color: $danger; }

.btn-group { display: flex; flex-direction: column; gap: 16rpx; padding: 8rpx 0 24rpx; }
.btn-danger { width: 100%; text-align: center; background: $canvas; color: $danger; font-size: 28rpx; font-weight: 600; border-radius: $r-pill; padding: 22rpx; border: 1rpx solid $danger-tint; }
</style>
