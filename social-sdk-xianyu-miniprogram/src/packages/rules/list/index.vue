<template>
  <view class="pg">
    <view class="pg-header">
      <view class="ph-back" @click="goBack"><text>‹</text><text>返回</text></view>
      <text class="ph-title">关键词规则</text>
      <text class="ph-add" @click="addRule">＋</text>
    </view>

    <view class="filter-bar">
      <input v-model="keyword" class="search-inp" placeholder="搜索关键词" confirm-type="search" @confirm="reload" />
      <view class="seg">
        <view class="seg-btn" :class="{ active: filter === 'ALL' }" @click="switchFilter('ALL')">全部</view>
        <view class="seg-btn" :class="{ active: filter === 'ON' }" @click="switchFilter('ON')">启用</view>
        <view class="seg-btn" :class="{ active: filter === 'OFF' }" @click="switchFilter('OFF')">停用</view>
      </view>
    </view>

    <scroll-view scroll-y class="list-area">
      <view v-if="loading && list.length === 0" class="hint">加载中...</view>
      <view v-if="!loading && list.length === 0" class="empty">
        <text class="empty-ico">🗂</text>
        <text class="empty-txt">暂无规则，新建一条自动回复规则</text>
        <view class="btn-ghost" @click="addRule">＋ 新建规则</view>
      </view>

      <view class="rule-card card-g" v-for="r in list" :key="r.id" @click="editRule(r)">
        <view class="rc-head">
          <text class="rc-kw">{{ r.keyword }}</text>
          <view class="rc-switch" :class="{ on: r.enabled }" @click.stop="toggle(r)">
            <view class="rc-knob" />
          </view>
        </view>
        <view class="rc-reply">{{ r.replyText }}</view>
        <view class="rc-meta">
          <text class="rc-tag">{{ matchTypeLabel(r.matchType) }}</text>
          <text class="rc-tag">优先级 {{ r.priority }}</text>
          <text class="rc-tag">命中 {{ r.hitCount }}</text>
          <text class="rc-account">{{ r.accountName || '全部账号' }}</text>
        </view>
      </view>

    </scroll-view>
  </view>
</template>
<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { getRules, toggleRule, deleteRule } from '@/api/rules'
import type { RuleItem } from '@/types/rule'
import { useAccountStore } from '@/store/modules/account'
const accountStore = useAccountStore()

const list = ref<RuleItem[]>([])
const loading = ref(false)
const keyword = ref('')
const filter = ref<'ALL' | 'ON' | 'OFF'>('ALL')

onMounted(() => reload())

async function reload() {
  list.value = []
  await load()
}

async function load() {
  loading.value = true
  try {
    // 后端 /api/rules 返回 List<RuleItem>（按 accountId 过滤），无分页
    const accountId = accountStore.current?.id
    const res: any = await getRules(accountId)
    const rows: any[] = Array.isArray(res) ? res : (res?.records || [])
    // 前端本地过滤（后端不接收 keyword/enabled 参数）
    let filtered = rows
    if (filter.value === 'ON') filtered = filtered.filter((r: any) => r.enabled)
    else if (filter.value === 'OFF') filtered = filtered.filter((r: any) => !r.enabled)
    if (keyword.value.trim()) filtered = filtered.filter((r: any) => (r.keyword || '').includes(keyword.value.trim()))
    list.value = filtered
  } catch (e: any) {
    uni.showToast({ title: e?.message || '加载失败', icon: 'none' })
  } finally {
    loading.value = false
  }
}

function switchFilter(f: 'ALL' | 'ON' | 'OFF') {
  if (filter.value === f) return
  filter.value = f
  reload()
}

async function toggle(r: RuleItem) {
  try {
    await toggleRule(r.id, !r.enabled)
    r.enabled = !r.enabled
    uni.showToast({ title: r.enabled ? '已启用' : '已停用', icon: 'none' })
  } catch (e: any) {
    uni.showToast({ title: e?.message || '操作失败', icon: 'none' })
  }
}

function matchTypeLabel(t: string) {
  return { CONTAINS: '包含', EXACT: '完全匹配', STARTS_WITH: '前缀匹配' }[t] || t
}

function addRule() {
  uni.navigateTo({ url: '/packages/rules/edit/index' })
}

function editRule(r: RuleItem) {
  uni.navigateTo({ url: `/packages/rules/edit/index?id=${r.id}` })
}

function goBack() { uni.navigateBack() }
</script>
<style scoped lang="scss">
.pg .ph-back { display: flex; align-items: center; gap: 6rpx; font-size: 28rpx; color: $primary; font-weight: 600; }
.pg .ph-title { font-size: 32rpx; font-weight: 700; color: $ink; }
.pg .ph-add { font-size: 44rpx; color: $primary; font-weight: 300; }

.filter-bar { padding: 20rpx 24rpx; background: $canvas; border-bottom: 1rpx solid $hairline; }
.search-inp { height: 72rpx; border: 1rpx solid $hairline-input; border-radius: $r-pill; padding: 0 28rpx; font-size: 26rpx; color: $ink; background: $canvas-soft; box-sizing: border-box; }
.seg { display: flex; gap: 8rpx; margin-top: 16rpx; }
.seg-btn { flex: 1; height: 64rpx; line-height: 64rpx; text-align: center; font-size: 24rpx; color: $ink-3; background: $canvas-soft; border-radius: $r-sm; }
.seg-btn.active { background: $primary; color: $on-primary; font-weight: 600; }

.list-area { flex: 1; padding: 20rpx 24rpx; }
.hint { text-align: center; font-size: 22rpx; color: $ink-3; padding: 30rpx 0; }
.empty .btn-ghost { margin-top: 20rpx; }

.rule-card { border: 1rpx solid $hairline; }
.rc-head { display: flex; align-items: center; justify-content: space-between; }
.rc-kw { font-size: 30rpx; font-weight: 700; color: $ink; }
.rc-switch { width: 80rpx; height: 44rpx; border-radius: 22rpx; background: $ink-4; position: relative; transition: background .2s; }
.rc-switch.on { background: $primary; }
.rc-knob { position: absolute; top: 4rpx; left: 4rpx; width: 36rpx; height: 36rpx; border-radius: 50%; background: $canvas; box-shadow: 0 1rpx 4rpx rgba(0,0,0,.2); transition: transform .2s; }
.rc-switch.on .rc-knob { transform: translateX(36rpx); }
.rc-reply { font-size: 26rpx; color: $ink-3; margin-top: 12rpx; line-height: 1.5; }
.rc-meta { display: flex; flex-wrap: wrap; gap: 12rpx; margin-top: 16rpx; align-items: center; }
.rc-tag { font-size: 20rpx; color: $ink-3; background: $canvas-soft; padding: 6rpx 16rpx; border-radius: $r-xs; }
.rc-account { font-size: 20rpx; color: $primary; margin-left: auto; }
</style>
