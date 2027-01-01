<template>
  <view class="pg">
    <view class="pg-header">
      <text class="ph-back" @click="goBack">‹</text>
      <text class="ph-title">市场情报</text>
      <text class="ph-act" @click="load">⟳</text>
    </view>

    <view class="hero card-g">
      <text class="hero-title">追踪关键词</text>
      <text class="hero-sub">后台市场情报抓取关键词及其状态</text>
    </view>

    <view class="bar">
      <input v-model="keyword" class="inp" placeholder="筛选关键词" confirm-type="search" @confirm="applyFilter" />
      <text class="bar-go" @click="applyFilter">筛选</text>
    </view>

    <scroll-view scroll-y class="list">
      <view v-if="loading" class="hint">加载中...</view>
      <view v-if="!loading && !shown.length" class="empty">
        <text class="empty-ico">📈</text>
        <text class="empty-txt">{{ keyword ? '该筛选下暂无关键词' : '暂无追踪关键词' }}</text>
      </view>
      <view class="card-g m-card" v-for="it in shown" :key="it.id || it.keyword">
        <view class="row">
          <text class="name">{{ it.keyword }}</text>
          <text class="pill" :class="it.status === 'ACTIVE' ? 'ok' : 'pause'">{{ statusLabel(it.status) }}</text>
        </view>
        <view class="meta">
          <text>上次抓取 <text class="num">{{ it.lastCrawlResultCount ?? 0 }}</text> 件</text>
          <text>间隔 {{ it.crawlIntervalMinutes ?? '-' }} 分钟</text>
        </view>
        <view class="meta crawl-time" v-if="it.lastCrawlAt">抓取时间：{{ formatTime(it.lastCrawlAt) }}</view>
      </view>
      <view style="height: 40rpx"></view>
    </scroll-view>
  </view>
</template>
<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { getKeywords } from '@/api/market'
import type { MarketKeyword } from '@/api/market'
const keyword = ref('')
const items = ref<MarketKeyword[]>([])
const loading = ref(false)
const shown = computed(() => {
  const k = keyword.value.trim().toLowerCase()
  if (!k) return items.value
  return items.value.filter((x) => (x.keyword || '').toLowerCase().includes(k))
})
async function load(){ loading.value=true; try{ const r:any=await getKeywords(); items.value=Array.isArray(r)?r:(r||[]) }catch(e:any){uni.showToast({title:e?.message||'加载失败',icon:'none'})}finally{loading.value=false} }
function applyFilter(){ /* client filter, no extra fetch */ }
function statusLabel(s?:string){ if(s==='ACTIVE')return '追踪中'; if(s==='PAUSED')return '已暂停'; return s||'未知' }
function formatTime(s?:string){ return s?String(s).replace('T',' ').slice(0,16):'' }
function goBack(){uni.navigateBack({fail:()=>uni.switchTab({url:'/pages/profile/index'})})}
onMounted(load)
</script>
<style scoped lang="scss">
.pg .ph-back { font-size: 44rpx; color: $ink-3; padding-right: 8rpx; line-height: 1; }
.pg .ph-title { font-size: 32rpx; font-weight: 700; color: $ink; flex: 1; margin-left: 8rpx; }
.pg .ph-act { font-size: 34rpx; color: $primary; }

.hero { background: $primary-tint; border: 1rpx solid $primary-tint-2; }
.hero-title { display: block; font-size: 34rpx; font-weight: 700; color: $primary-deep; }
.hero-sub { display: block; margin-top: 8rpx; font-size: 22rpx; color: $ink-2; }

.bar { display: flex; gap: 16rpx; margin: 0 24rpx 20rpx; align-items: center; }
.inp { flex: 1; height: 72rpx; background: $canvas; border: 1rpx solid $hairline; border-radius: $r-pill; padding: 0 28rpx; font-size: 26rpx; color: $ink; }
.bar-go { height: 72rpx; line-height: 72rpx; padding: 0 32rpx; border-radius: $r-pill; background: $primary; color: $on-primary; font-size: 26rpx; font-weight: 600; }

.list { flex: 1; padding: 0 24rpx; }
.hint { text-align: center; color: $ink-3; padding: 40rpx 0; font-size: 24rpx; }
.empty { display: flex; flex-direction: column; align-items: center; padding: 60rpx 0; gap: 16rpx; }
.empty-ico { font-size: 72rpx; }
.empty-txt { font-size: 24rpx; color: $ink-3; }
.m-card { border: 1rpx solid $hairline; box-shadow: $shadow-sm; padding: 20rpx; margin-bottom: 16rpx; }
.row { display: flex; justify-content: space-between; align-items: center; }
.name { font-size: 30rpx; font-weight: 700; color: $ink; }
.pill { font-size: 20rpx; padding: 4rpx 14rpx; border-radius: $r-pill; }
.pill.ok { background: $success-tint; color: $success; }
.pill.pause { background: $canvas-soft; color: $ink-3; }
.meta { display: flex; justify-content: space-between; margin-top: 16rpx; color: $ink-3; font-size: 22rpx; }
.crawl-time { margin-top: 8rpx; }
</style>
