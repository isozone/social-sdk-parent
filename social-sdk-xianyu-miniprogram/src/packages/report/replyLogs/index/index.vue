<template>
  <view class="pg">
    <view class="pg-header">
      <view class="ph-back" @click="goBack"><text class="ph-arrow">‹</text><text>返回</text></view>
      <text class="ph-title">自动回复日志</text>
    </view>

    <view class="filter-bar">
      <input v-model="keyword" class="search-input" placeholder="搜索消息内容或会话 ID" confirm-type="search" @confirm="reload" />
    </view>

    <scroll-view scroll-y class="list-area" @scrolltolower="loadMore">
      <view v-if="loading && list.length === 0" class="hint">加载中...</view>
      <view v-if="!loading && list.length === 0" class="empty">
        <text class="empty-ico">🤖</text>
        <text class="empty-txt">暂无自动回复记录</text>
      </view>

      <view class="card-g log-card" v-for="l in list" :key="l.id">
        <view class="lc-head">
          <view class="lc-ai">AI</view>
          <text class="lc-session">会话 <text class="num">{{ l.sessionId }}</text></text>
          <text class="lc-time num">{{ formatTime(l.createdAt) }}</text>
        </view>
        <view class="lc-content">{{ l.replyContent }}</view>
        <view class="lc-meta">
          <text class="lc-tag">账号 <text class="num">{{ l.accountId }}</text></text>
          <text class="lc-tag" v-if="l.ruleId">规则 <text class="num">#{{ l.ruleId }}</text></text>
          <text class="lc-tag">消息 <text class="num">{{ l.messageId }}</text></text>
        </view>
      </view>

      <view v-if="loadingMore" class="hint">加载中...</view>
      <view v-if="noMore && list.length > 0" class="hint">— 已到底 —</view>
      <view style="height: 40rpx"></view>
    </scroll-view>
  </view>
</template>

<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { getList } from '@/api/replyLogs'
import type { ReplyLogItem } from '@/api/replyLogs'

const list = ref<ReplyLogItem[]>([])
const loading = ref(false)
const loadingMore = ref(false)
const noMore = ref(false)
const page = ref(1)
const pageSize = 20
const keyword = ref('')

onMounted(() => reload())

async function reload() { page.value = 1; noMore.value = false; list.value = []; await load() }
async function load() {
  if (page.value === 1) loading.value = true; else loadingMore.value = true
  try {
    const params: any = { page: page.value, pageSize }
    if (keyword.value) params.keyword = keyword.value
    const res = await getList(params)
    const rows = res?.records || []
    if (page.value === 1) list.value = rows; else list.value.push(...rows)
    if (rows.length < pageSize) noMore.value = true
  } catch (e: any) { uni.showToast({ title: e?.message || '加载失败', icon: 'none' }) }
  finally { loading.value = false; loadingMore.value = false }
}
async function loadMore() { if (loadingMore.value || noMore.value) return; page.value += 1; await load() }

function formatTime(s: string) { return s ? s.replace('T', ' ').slice(0, 16) : '' }
function goBack() { uni.navigateBack() }
</script>

<style scoped lang="scss">
.pg { min-height: 100vh; background: $canvas-soft; display: flex; flex-direction: column; }
.ph-back { display: flex; align-items: center; gap: 8rpx; font-size: 28rpx; color: $primary; font-weight: 600; }
.ph-arrow { font-size: 36rpx; font-weight: 300; }
.filter-bar { padding: 20rpx $s-lg; background: $canvas; border-bottom: 1rpx solid $hairline; flex-shrink: 0; }
.search-input { height: 72rpx; border: 1rpx solid $hairline; border-radius: $r-pill; padding: 0 28rpx; font-size: 26rpx; background: $canvas-soft; }
.list-area { flex: 1; padding: 20rpx $s-lg; }
.hint { text-align: center; font-size: 22rpx; color: $ink-3; padding: 30rpx 0; }
.empty { display: flex; flex-direction: column; align-items: center; padding: 80rpx 0; gap: 20rpx; }
.empty-ico { font-size: 80rpx; }
.empty-txt { font-size: 24rpx; color: $ink-3; }
.log-card { padding: 24rpx; margin-bottom: 16rpx; }
.lc-head { display: flex; align-items: center; gap: 12rpx; }
.lc-ai { width: 48rpx; height: 48rpx; border-radius: $r-sm; background: $primary-tint; color: $primary; display: flex; align-items: center; justify-content: center; font-size: 20rpx; font-weight: 700; flex-shrink: 0; }
.lc-session { font-size: 22rpx; color: $ink-2; flex: 1; }
.lc-time { font-size: 20rpx; color: $ink-4; }
.lc-content { font-size: 26rpx; color: $ink; margin-top: 16rpx; line-height: 1.5; padding: 16rpx 20rpx; background: $canvas-soft; border-radius: $r-sm; border-left: 4rpx solid $primary; }
.lc-meta { display: flex; flex-wrap: wrap; gap: 12rpx; margin-top: 16rpx; }
.lc-tag { font-size: 20rpx; color: $ink-3; background: $canvas-soft; padding: 4rpx 12rpx; border-radius: $r-xs; }
</style>
