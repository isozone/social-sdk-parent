<template>
  <view class="pg">
    <view class="pg-header">
      <text class="ph-title">消息</text>
      <view class="ph-spacer"></view>
      <button class="btn-ghost" @click="syncMsg">同步消息</button>
    </view>

    <!-- 多账号 tab -->
    <scroll-view scroll-x class="account-tabs" v-if="accounts.length > 1">
      <view class="account-tab" v-for="a in accounts" :key="a.id" :class="{ active: a.id === currentAccountId }" @click="switchAccount(a.id)">
        <text>{{ a.nickname || a.username || ('账号' + a.id) }}</text>
      </view>
    </scroll-view>

    <scroll-view scroll-y class="session-list" @refresherpulling="onPullRefresh" :refresher-enabled="true" :refresher-triggered="loading">
      <view class="session-item" v-for="s in sessions" :key="s.sessionId" @click="goChat(s)">
        <image class="user-avatar" :src="s.counterpartyAvatar || '/static/tab/user.svg'" mode="aspectFill" />
        <view class="session-info">
          <text class="session-name">{{ s.counterpartyName || s.counterpartyId || '未知' }}</text>
          <text class="session-last">{{ s.lastContent || '…' }}</text>
        </view>
        <view class="session-meta">
          <text class="session-time">{{ fmtTime(s.lastTime) }}</text>
        </view>
      </view>
      <empty-state v-if="sessions.length === 0 && !loading" :text="accounts.length ? '该账号暂无会话' : '没有可用账号'" :action-text="accounts.length ? '同步消息' : ''" @action="syncMsg" />
    </scroll-view>
  </view>
</template>
<script setup lang="ts">
import { ref } from 'vue'
import { api } from '@/api/request'
import { useAccountStore } from '@/store/modules/account'
import EmptyState from '@/components/common/EmptyState.vue'

const accountStore = useAccountStore()
const accounts = ref<any[]>([])
const currentAccountId = ref<number>(0)
const sessions = ref<any[]>([])
const loading = ref(false)

async function ensureAccounts() {
  if (accounts.value.length) return
  await accountStore.fetchList(1, 50)
  accounts.value = accountStore.list
}
async function initAccount() {
  await ensureAccounts()
  const cur = accountStore.current
  const saved = String(uni.getStorageSync('aiyudb_accountId') || '')
  const savedAcc = accounts.value.find(a => String(a.id) === saved)
  if (savedAcc) { accountStore.setCurrent(savedAcc); currentAccountId.value = savedAcc.id }
  else if (cur) { currentAccountId.value = cur.id }
  else if (accounts.value.length) { accountStore.setCurrent(accounts.value[0]); currentAccountId.value = accounts.value[0].id }
  else { currentAccountId.value = 0 }
}
async function load() {
  if (!currentAccountId.value) return
  loading.value = true
  try {
    const res = await api.get<any[]>('/api/mini/messages/sessions', { accountId: currentAccountId.value }, false)
    sessions.value = Array.isArray(res) ? res : (res?.records || [])
  } catch (e: any) {
    sessions.value = []
    uni.showToast({ title: e?.message || '加载会话失败', icon: 'none' })
  } finally { loading.value = false }
}
function switchAccount(id: number) {
  if (id === currentAccountId.value) return
  currentAccountId.value = id
  const acc = accounts.value.find(a => a.id === id)
  if (acc) accountStore.setCurrent(acc)
  load()
}
async function syncMsg() {
  if (!currentAccountId.value) return
  uni.showLoading({ title: '同步中...' })
  try {
    await api.post('/api/mini/messages/sync?accountId=' + currentAccountId.value, undefined, false)
    uni.showToast({ title: '同步成功', icon: 'success' })
    load()
  } catch (e: any) {
    uni.showToast({ title: e?.message || '同步失败', icon: 'none' })
  } finally { uni.hideLoading() }
}
function goChat(s: any) {
  const name = s.counterpartyName || s.counterpartyId || '未知'
  uni.navigateTo({ url: '/packages/messages/chat/index?accountId=' + currentAccountId.value + '&sessionId=' + s.sessionId + '&userName=' + encodeURIComponent(name) })
}
function fmtTime(t: any) { if (!t) return ''; const s = String(t); return s.length >= 16 ? s.slice(5, 10) : s.slice(0, 10) }

initAccount().then(load)
function onPullRefresh() { load() }
</script>
<style scoped lang="scss">
.account-tabs { white-space: nowrap; padding: 16rpx 24rpx 8rpx; }
.account-tab { display: inline-block; margin-right: 12rpx; padding: 10rpx 24rpx; border-radius: $r-pill; background: $canvas; color: $ink-3; font-size: 24rpx; font-weight: 500; border: 1rpx solid $hairline; }
.account-tab.active { background: $primary; color: #fff; border-color: $primary; font-weight: 600; }
.session-list { padding: 8rpx 24rpx; }
.session-item { display: flex; align-items: center; gap: 20rpx; padding: 24rpx; margin-bottom: 16rpx; background: $canvas; border-radius: $r-lg; border: 1rpx solid $hairline; box-shadow: $shadow-sm; }
.user-avatar { width: 80rpx; height: 80rpx; border-radius: $r-pill; background: $canvas-soft; flex-shrink: 0; }
.session-info { flex: 1; min-width: 0; }
.session-name { font-size: 28rpx; font-weight: 600; color: $ink; display: block; }
.session-last { font-size: 22rpx; color: $ink-3; margin-top: 6rpx; display: block; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.session-meta { text-align: right; flex-shrink: 0; }
.session-time { font-size: 20rpx; color: $ink-4; display: block; }
</style>