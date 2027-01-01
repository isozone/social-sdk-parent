<template>
  <view class="pg">
    <view class="pg-header">
      <navigator url="/packages/products/list/index" hover-class="none" class="ph-back"><text>‹</text><text>返回</text></navigator>
      <text class="ph-title">商品详情</text>
      <view class="ph-spacer"></view>
    </view>

    <scroll-view scroll-y class="pg-body">
      <view v-if="loading" class="loading-hint">加载中…</view>
      <template v-else-if="loaded">
      <view class="carousel">
        <image v-if="product.images?.length" :src="product.images[0]" mode="aspectFill" class="carousel-img" />
        <view v-else class="carousel-placeholder">🐟</view>
        <view class="dots"><text v-for="(img,i) in product.images" :key="i" class="dot" :class="{active:i===0}" /></view>
      </view>
      <view class="info-card card-g">
        <view class="tags">
          <text class="pill" :class="product.status==='ON_SALE'?'pill-success':product.status==='OFF_SALE'?'pill-muted':'pill-warning'">{{ statusText }}</text>
          <text class="pill">闲鱼商品</text>
        </view>
        <text class="p-title">{{ product.itemTitle || product.title }}</text>
        <view class="price-row"><text class="price num">¥{{ product.price }}</text><text v-if="product.originalPrice" class="original num">¥{{ product.originalPrice }}</text></view>
        <view class="stats-grid">
          <view class="stat-cell"><text class="val num">{{ product.viewCount || 0 }}</text><text class="lbl">浏览</text></view>
          <view class="stat-cell"><text class="val num">{{ product.favoriteCount || 0 }}</text><text class="lbl">收藏</text></view>
          <view class="stat-cell"><text class="val num">{{ product.stock }}</text><text class="lbl">库存</text></view>
          <view class="stat-cell"><text class="val">{{ product.categoryName || '--' }}</text><text class="lbl">分类</text></view>
        </view>
        <view v-if="product.description" class="desc-box"><text class="desc-title">商品描述</text><text class="desc-text">{{ product.description }}</text></view>
      </view>
      <view class="action-panel">
        <view class="a-btn" @click="polish"><text class="a-icon">✨</text><text>擦亮</text></view>
        <view class="a-btn" @click="shelfToggle"><text class="a-icon">{{ product.status === 'ON_SALE' ? '⏸' : '▶' }}</text><text>{{ product.status === 'ON_SALE' ? '下架' : '上架' }}</text></view>
        <view class="a-btn" @click="editProduct"><text class="a-icon">✏️</text><text>编辑</text></view>
        <view class="a-btn" @click="deleteProduct"><text class="a-icon">🗑</text><text class="del-text">删除</text></view>
      </view>
      </template>
      <view v-else class="loading-hint empty">未找到商品</view>
    </scroll-view>
  </view>
</template>
<script setup lang="ts">
import { ref, computed } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { api } from '@/api/request'
const product = ref<any>({})
const loading = ref(false)
const loaded = ref(false)
const statusText = computed(() => ({ ON_SALE: '在售', OFF_SALE: '已下架', DRAFT: '草稿' }[product.value.status] || product.value.status))
onLoad(async (options: any) => {
  if (options?.id) await loadDetail(Number(options.id))
})
function norm(p: any) {
  if (!p || typeof p !== 'object') return p
  // 后端 images/videos 以 JSON 字符串返回，解析为数组；categoryName 缺失时兜底
  for (const k of ['images', 'videos']) {
    const v = p[k]
    if (typeof v === 'string' && v) { try { p[k] = JSON.parse(v) } catch { p[k] = [] } }
    if (!Array.isArray(p[k])) p[k] = []
  }
  if (!p.categoryName) p.categoryName = p.categoryPath || ''
  return p
}
async function loadDetail(id: number) {
  loading.value = true
  try { product.value = norm(await api.get(`/api/mini/products/${id}`, undefined, false)); loaded.value = true }
  catch (e: any) { uni.showToast({ title: e?.message || '加载失败', icon: 'none' }) }
  finally { loading.value = false }
}
async function polish() { try { await api.post(`/api/mini/products/${product.value.id}/polish`); uni.showToast({ title: '擦亮成功', icon: 'success' }) } catch {} }
async function shelfToggle() {
  const action = product.value.status === 'ON_SALE' ? 'off' : 'on'
  try { await api.post(`/api/mini/products/${product.value.id}/shelf-${action}`); uni.showToast({ title: action === 'on' ? '已上架' : '已下架', icon: 'success' }); await loadDetail(product.value.id) }
  catch (e: any) { uni.showToast({ title: e?.message || '操作失败', icon: 'none' }) }
}
function editProduct() { uni.showToast({ title: '编辑功能开发中', icon: 'none' }) }
function deleteProduct() {
  uni.showModal({ title: '删除确认', content: '确定删除此商品？', confirmColor: '#ef4444', success: async res => {
    if (!res.confirm) return
    try { await api.delete(`/api/mini/products/${product.value.id}`); uni.navigateBack() } catch {}
  }})
}
</script>
<style scoped lang="scss">
.pg .ph-back { display: flex; align-items: center; gap: 6rpx; font-size: 28rpx; color: $primary; font-weight: 600; }
.pg .ph-title { font-size: 32rpx; font-weight: 700; color: $ink; }
.pg .ph-spacer { flex: 1; }
.pg-body { padding: 0; }

.loading-hint { text-align: center; font-size: 24rpx; color: $ink-3; padding: 60rpx 0; }
.carousel { height: 480rpx; background: $canvas-soft; display: flex; align-items: center; justify-content: center; position: relative; }
.carousel-img { width: 100%; height: 100%; }
.carousel-placeholder { font-size: 120rpx; opacity: .6; }
.dots { position: absolute; bottom: 20rpx; left: 50%; transform: translateX(-50%); display: flex; gap: 10rpx; }
.dot { width: 12rpx; height: 12rpx; border-radius: 6rpx; background: rgba(255,255,255,.5); }
.dot.active { width: 32rpx; background: $on-primary; border-radius: 8rpx; }

.info-card { background: $canvas; border-radius: $r-lg $r-lg 0 0; margin-top: -24rpx; padding: 28rpx 24rpx; position: relative; z-index: 1; border-bottom: 1rpx solid $hairline; box-shadow: $shadow-sm; }
.tags { display: flex; gap: 10rpx; margin-bottom: 16rpx; }
.p-title { font-size: 34rpx; font-weight: 700; color: $ink; line-height: 1.5; display: block; margin-bottom: 14rpx; }
.price-row { display: flex; align-items: baseline; gap: 12rpx; margin-bottom: 24rpx; }
.price { font-size: 44rpx; font-weight: 700; color: $danger; }
.original { font-size: 26rpx; color: $ink-3; text-decoration: line-through; }
.stats-grid { display: grid; grid-template-columns: repeat(4,1fr); gap: 12rpx; margin-bottom: 20rpx; }
.stat-cell { text-align: center; background: $canvas-soft; border-radius: $r-sm; padding: 16rpx 8rpx; }
.stat-cell .val { font-size: 28rpx; font-weight: 700; color: $ink; line-height: 1; display: block; }
.stat-cell .lbl { font-size: 20rpx; color: $ink-3; margin-top: 6rpx; display: block; }
.desc-box { background: $canvas-soft; border-radius: $r-md; padding: 20rpx; }
.desc-title { font-size: 26rpx; font-weight: 600; color: $ink; display: block; margin-bottom: 10rpx; }
.desc-text { font-size: 24rpx; color: $ink-3; line-height: 1.7; display: block; }
.action-panel { display: grid; grid-template-columns: repeat(4,1fr); gap: 12rpx; padding: 20rpx 24rpx 40rpx; }
.a-btn { display: flex; flex-direction: column; align-items: center; gap: 8rpx; background: $canvas; border: 1rpx solid $hairline; border-radius: $r-md; padding: 24rpx 8rpx; font-size: 22rpx; color: $ink; }
.a-btn:active { background: $primary-tint; }
.a-icon { font-size: 32rpx; }
.del-text { color: $danger; }
</style>
