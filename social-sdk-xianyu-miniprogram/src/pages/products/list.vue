<template>
  <view class="pg">
    <view class="pg-header">
      <text class="ph-title">商品</text>
      <view class="ph-spacer"></view>
      <navigator url="/packages/products/publish/index"><button class="btn-ghost primary-ghost">＋ 发布</button></navigator>
    </view>

    <view class="pg-body">
      <view class="tabs-row">
        <view class="tab-item" :class="{ active: currentTab === 'xianyu' }" @click="currentTab = 'xianyu'">闲鱼</view>
        <view class="tab-item" :class="{ active: currentTab === 'local' }" @click="currentTab = 'local'">本地</view>
      </view>

      <view class="search-bar">
        <search-input v-model="keyword" placeholder="搜索商品" @search="loadProducts" />
      </view>

      <scroll-view scroll-y class="main-scroll" @refresherpulling="onPullRefresh" :refresher-enabled="true" :refresher-triggered="loading">
        <view class="product-card" v-for="product in products" :key="product.id" @click="goDetail(product.id)">
          <image class="product-image" :src="product.images?.[0] || '/static/tab/home.svg'" mode="aspectFill" />
          <view class="product-info">
            <text class="product-title">{{ product.itemTitle || product.title }}</text>
            <text class="product-price num">¥ {{ product.price }}</text>
            <text class="product-meta">库存 {{ product.stock }} · {{ product.viewCount || 0 }} 浏览</text>
          </view>
          <view class="product-actions">
            <button class="action-btn" v-if="product.status !== 'ON_SALE'" @click.stop="shelfOn(product.id)">上架</button>
            <button class="action-btn" v-else @click.stop="shelfOff(product.id)">下架</button>
            <button class="action-btn polish" @click.stop="polish(product.id)">擦亮</button>
          </view>
        </view>
        <empty-state v-if="products.length === 0 && !loading" text="暂无商品" action-text="发布商品" @action="() => uni.navigateTo({ url: '/packages/products/publish/index' })" />
      </scroll-view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import { api } from '@/api/request'
import type { ProductItem } from '@/types/product'
import SearchInput from '@/components/common/SearchInput.vue'
import EmptyState from '@/components/common/EmptyState.vue'

const products = ref<ProductItem[]>([])
const loading = ref(false)
const currentTab = ref('xianyu')
const keyword = ref('')

async function loadProducts() {
  loading.value = true
  try {
    const res = await api.get('/api/mini/products', { keyword: keyword.value, page: 1, size: 50 }, false)
    if (Array.isArray(res)) products.value = res
    else if (res?.records) products.value = res.records
  } finally {
    loading.value = false
  }
}

async function shelfOn(id: number) {
  try { await api.post(`/api/mini/products/${id}/shelf-on`) ; await loadProducts(); uni.showToast({ title: '已上架', icon: 'success' }) } catch { uni.showToast({ title: '操作失败', icon: 'none' }) }
}

async function shelfOff(id: number) {
  try { await api.post(`/api/mini/products/${id}/shelf-off`) ; await loadProducts(); uni.showToast({ title: '已下架', icon: 'success' }) } catch { uni.showToast({ title: '操作失败', icon: 'none' }) }
}

async function polish(id: number) {
  try { await api.post(`/api/mini/products/${id}/polish`); uni.showToast({ title: '擦亮成功', icon: 'success' }) } catch { uni.showToast({ title: '擦亮失败', icon: 'none' }) }
}

function goDetail(id: number) {
  uni.navigateTo({ url: `/packages/products/detail/index?id=${id}` })
}

function onPullRefresh() {
  loadProducts()
}

onMounted(() => loadProducts())
</script>

<style scoped lang="scss">
.primary-ghost { color: $primary; border-color: $primary-tint-2; background: $primary-tint; }
.tabs-row { display: flex; gap: 8rpx; padding: 4rpx; background: $canvas; border: 1rpx solid $hairline; border-radius: $r-pill; margin-bottom: 16rpx; }
.tab-item { flex: 1; text-align: center; padding: 14rpx 0; border-radius: $r-pill; font-size: 26rpx; color: $ink-3; font-weight: 500; }
.tab-item.active { background: $primary; color: #fff; font-weight: 600; }
.search-bar { margin-bottom: 16rpx; }
.main-scroll { height: calc(100vh - 420rpx); }
.product-card { background: $canvas; border-radius: $r-lg; margin-bottom: 16rpx; padding: 20rpx; box-shadow: $shadow-sm; border: 1rpx solid $hairline; display: flex; gap: 20rpx; align-items: center; }
.product-image { width: 140rpx; height: 140rpx; border-radius: $r-md; background: $canvas-soft; flex-shrink: 0; }
.product-info { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 6rpx; }
.product-title { font-size: 28rpx; font-weight: 600; color: $ink; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.product-price { font-size: 32rpx; font-weight: 800; color: $danger; font-variant-numeric: tabular-nums; }
.product-meta { font-size: 22rpx; color: $ink-3; }
.product-actions { display: flex; flex-direction: column; gap: 10rpx; flex-shrink: 0; }
.action-btn { height: 54rpx; line-height: 54rpx; padding: 0 24rpx; border-radius: $r-pill; font-size: 22rpx; background: $canvas-soft; color: $ink-2; border: 1rpx solid $hairline; }
.action-btn.polish { background: $primary-tint; color: $primary-deep; border-color: transparent; }
</style>