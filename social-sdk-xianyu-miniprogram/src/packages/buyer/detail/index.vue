<template>
  <view class="pg">
    <view class="pg-header">
      <text class="ph-back" @click="goBack">‹</text>
      <text class="ph-title">买家画像</text>
      <text class="ph-act" @click="load">⟳</text>
    </view>

    <view class="bar">
      <input v-model="keyword" class="inp" placeholder="搜索买家" confirm-type="search" @confirm="load" />
      <text class="bar-go" @click="load">搜索</text>
    </view>

    <scroll-view scroll-y class="list">
      <view v-if="loading" class="hint">加载中...</view>
      <view v-if="!loading && !items.length" class="empty">
        <text class="empty-ico">👥</text>
        <text class="empty-txt">暂无买家画像</text>
      </view>
      <view v-for="b in items" :key="b.buyerId || b.id" class="card-g">
        <view class="top">
          <view class="who">
            <text class="name">{{ b.nickname || b.buyerName || b.buyerId || '买家' }}</text>
            <text class="sub">消费 ¥{{ b.totalSpent ?? 0 }} · 成交 {{ b.totalOrders ?? 0 }}</text>
          </view>
          <view class="score-box">
            <text class="score num">{{ b.credibilityScore ?? '—' }}</text>
            <text class="score-lbl">可信度</text>
          </view>
        </view>
        <view class="tags" v-if="b.tags">
          <text v-for="t in parseTags(b.tags)" :key="t" class="pill tag-pill">{{ t }}</text>
        </view>
        <view class="notes">{{ b.notes || '暂无备注' }}</view>
        <view class="actions">
          <button class="btn-secondary" size="mini" @click="addTag(b)">打标</button>
          <button class="btn-ghost" size="mini" @click="editNote(b)">备注</button>
        </view>
      </view>
      <view style="height: 40rpx"></view>
    </scroll-view>
  </view>
</template>
<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { getList, tag, updateNote } from '@/api/buyer'
const keyword=ref(''); const items=ref<any[]>([]); const loading=ref(false)
function buyerId(b:any){return b.buyerId || b.id}
function parseTags(t:any){if(!t)return[];if(Array.isArray(t))return t;try{const p=JSON.parse(t);if(Array.isArray(p))return p;}catch(e){}return String(t).split(',').filter(Boolean)}
async function load(){loading.value=true;try{const r:any=await getList({keyword:keyword.value,page:0,size:50});items.value=Array.isArray(r)?r:(r?.records||r?.list||[])}catch(e:any){uni.showToast({title:e?.message||'加载失败',icon:'none'})}finally{loading.value=false}}
function addTag(b:any){uni.showModal({title:'添加标签',editable:true,placeholderText:'请输入标签',success:async m=>{if(!m.confirm||!m.content)return;try{await tag({buyerId:buyerId(b),tag:m.content});uni.showToast({title:'已打标',icon:'success'});load()}catch(e:any){uni.showToast({title:e?.message||'打标失败',icon:'none'})}}})}
function editNote(b:any){uni.showModal({title:'买家备注',editable:true,content:b.notes||'',placeholderText:'请输入备注',success:async m=>{if(!m.confirm)return;try{await updateNote({buyerId:buyerId(b),note:m.content||''});uni.showToast({title:'已保存',icon:'success'});load()}catch(e:any){uni.showToast({title:e?.message||'保存失败',icon:'none'})}}})}
function goBack(){uni.navigateBack({fail:()=>uni.switchTab({url:'/pages/profile/index'})})}
onMounted(load)
</script>
<style scoped lang="scss">
.pg .ph-back { font-size: 44rpx; color: $ink-3; padding-right: 8rpx; line-height: 1; }
.pg .ph-title { font-size: 32rpx; font-weight: 700; color: $ink; flex: 1; margin-left: 8rpx; }
.pg .ph-act { font-size: 34rpx; color: $primary; }

.bar { display: flex; gap: 16rpx; padding: 20rpx 24rpx; background: $canvas; border-bottom: 1rpx solid $hairline; align-items: center; }
.inp { flex: 1; height: 72rpx; background: $canvas-soft; border: 1rpx solid $hairline; border-radius: $r-pill; padding: 0 28rpx; font-size: 26rpx; color: $ink; }
.bar-go { height: 72rpx; line-height: 72rpx; padding: 0 32rpx; border-radius: $r-pill; background: $primary; color: $on-primary; font-size: 26rpx; font-weight: 600; }

.list { flex: 1; padding: 20rpx 24rpx; }
.hint { text-align: center; color: $ink-3; padding: 40rpx 0; font-size: 24rpx; }

.card-g { border: 1rpx solid $hairline; }
.top { display: flex; justify-content: space-between; align-items: flex-start; }
.who { flex: 1; min-width: 0; }
.name { display: block; font-size: 30rpx; font-weight: 700; color: $ink; }
.sub { display: block; font-size: 22rpx; color: $ink-3; margin-top: 8rpx; }
.score-box { display: flex; flex-direction: column; align-items: center; background: $success-tint; border-radius: $r-md; padding: 8rpx 16rpx; flex-shrink: 0; }
.score { font-size: 38rpx; font-weight: 700; color: $success; line-height: 1.1; }
.score-lbl { font-size: 18rpx; color: $success; margin-top: 2rpx; }
.tags { display: flex; gap: 10rpx; flex-wrap: wrap; margin-top: 16rpx; }
.tag-pill { background: $primary-tint; color: $primary-deep; padding: 6rpx 16rpx; font-size: 20rpx; border: none; }
.notes { margin-top: 16rpx; padding: 16rpx; background: $canvas-soft; border-radius: $r-md; color: $ink-3; font-size: 24rpx; line-height: 1.5; }
.actions { display: flex; gap: 16rpx; margin-top: 16rpx; }
.actions .btn-secondary, .actions .btn-ghost { flex: 1; }
</style>
