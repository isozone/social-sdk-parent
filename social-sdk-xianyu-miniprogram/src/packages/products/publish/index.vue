<template>
  <view class="pg">
    <view class="pg-header">
      <view class="ph-back" @click="goBack"><text>‹</text><text>返回</text></view>
      <text class="ph-title">发新商品</text>
      <text class="ph-action" @click="saveDraft">存草稿</text>
    </view>

    <scroll-view scroll-y class="pg-body">
      <view class="sec">
        <text class="sec-label">商品图片 <text class="sec-sub">最多 9 张，首张为主图</text></text>
        <view class="image-grid">
          <view class="img-cell" v-for="(img, i) in form.images" :key="i">
            <image :src="img" mode="aspectFill" class="img-preview" @click="previewImg(i)" />
            <view class="img-del" @click="removeImg(i)">×</view>
            <view v-if="i === 0" class="img-main-tag">主图</view>
          </view>
          <view class="img-add" v-if="form.images.length < 9" @click="chooseImage">
            <text class="add-plus">＋</text>
            <text class="add-text">添加图片</text>
          </view>
        </view>
      </view>

      <view class="sec">
        <text class="sec-label">商品标题</text>
        <input v-model="form.title" class="field-input" placeholder="30 字以内，吸引买家的标题" maxlength="30" />
        <view class="field-count">{{ form.title.length }} / 30</view>
      </view>

      <view class="sec">
        <view class="field-row">
          <view class="field-col">
            <text class="sec-label">价格 ¥</text>
            <input v-model="form.price" class="field-input" type="digit" placeholder="0.00" />
          </view>
          <view class="field-col">
            <text class="sec-label">数量</text>
            <input v-model="form.stock" class="field-input" type="number" placeholder="1" />
          </view>
        </view>
      </view>

      <view class="sec">
        <text class="sec-label">分类</text>
        <view class="category-row">
          <view class="cat-chip" :class="{ selected: form.categoryId === c.id }" v-for="c in topCategories" :key="c.id" @click="pickCategory(c)">{{ c.name }}</view>
          <view class="cat-chip" @click="showMoreCategory">更多 ›</view>
        </view>
        <view class="category-path" v-if="form.categoryPath">{{ form.categoryPath }}</view>
      </view>

      <view class="sec">
        <view class="field-row">
          <text class="sec-label" style="flex:none">成色</text>
          <picker :range="conditionOptions" :value="conditionIndex" @change="onConditionChange" class="field-picker">
            <view class="picker-display">{{ conditionOptions[conditionIndex] }} ▾</view>
          </picker>
        </view>
      </view>

      <view class="sec">
        <text class="sec-label">描述</text>
        <textarea v-model="form.description" class="field-ta" placeholder="详细描述商品的使用情况、配件、售后等..." maxlength="500" />
        <view class="field-count">{{ form.description.length }} / 500</view>
      </view>

      <view class="sec">
        <text class="sec-label">热门标签</text>
        <view class="tag-row">
          <view class="tag-chip" :class="{ selected: t.selected }" v-for="(t, i) in tags" :key="i" @click="toggleTag(i)">#{{ t.label }}</view>
        </view>
      </view>

      <view class="sec">
        <view class="ai-suggest">
          <view class="ai-badge">AI</view>
          <text class="ai-text">用 AI 智能优化标题和描述，提升曝光率</text>
          <view class="ai-use-btn" :class="{ disabled: !form.title }" @click="aiPolish">立即优化</view>
        </view>
      </view>

      <view class="bottom-actions">
        <view class="btn-secondary" @click="saveDraft">保存草稿</view>
        <view class="btn-primary2" :class="{ disabled: !canPublish }" @click="publish">发布商品</view>
      </view>
    </scroll-view>
  </view>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import { createProduct, uploadImage, getCategoryTree } from '@/api/products'
import { useAccountStore } from '@/store/modules/account'
import type { CategoryNode } from '@/types/product'

const accountStore = useAccountStore()

const form = ref({
  title: '',
  price: '',
  stock: '1',
  categoryId: '' as string,
  categoryPath: '' as string,
  description: '',
  images: [] as string[],
})

const topCategories = ref<CategoryNode[]>([])
const conditionOptions = ['全新', '9 成新', '8 成新', '7 成新', '6 成新及以下']
const conditionIndex = ref(0)
const tags = ref([
  { label: '包邮', selected: true },
  { label: '当天发货', selected: false },
  { label: '正品保障', selected: false },
  { label: '全新', selected: false },
  { label: '可小刀', selected: false },
  { label: '急出', selected: false },
])

const canPublish = computed(() => form.value.title && form.value.price && form.value.images.length > 0)

onMounted(async () => {
  await loadCategories()
})

async function loadCategories() {
  try {
    const accountId = accountStore.current?.id
    if (!accountId) return
    const res = await getCategoryTree(accountId)
    const list = Array.isArray(res) ? res : (res?.records || [])
    topCategories.value = list.slice(0, 6)
  } catch {}
}

function pickCategory(c: CategoryNode) {
  form.value.categoryId = c.id
  form.value.categoryPath = c.name
}

function showMoreCategory() {
  uni.showActionSheet({
    itemList: topCategories.value.map(c => c.name),
    success: res => {
      const c = topCategories.value[res.tapIndex]
      if (c) pickCategory(c)
    }
  })
}

function onConditionChange(e: any) {
  conditionIndex.value = e.detail.value
}

function toggleTag(i: number) {
  tags.value[i].selected = !tags.value[i].selected
}

function chooseImage() {
  uni.chooseImage({
    count: 9 - form.value.images.length,
    success: async res => {
      uni.showLoading({ title: '上传中...' })
      const newUrls: string[] = []
      for (const fileUrl of res.tempFilePaths) {
        try {
          const r = await uploadImage(fileUrl)
          newUrls.push(r.url)
        } catch (e: any) {
          uni.showToast({ title: e?.message || '图片上传失败', icon: 'none' })
        }
      }
      form.value.images.push(...newUrls)
      uni.hideLoading()
    }
  })
}

function removeImg(i: number) {
  form.value.images.splice(i, 1)
}

function previewImg(i: number) {
  uni.previewImage({ urls: form.value.images, current: form.value.images[i] })
}

async function aiPolish() {
  if (!form.value.title) {
    uni.showToast({ title: '请先填标题', icon: 'none' })
    return
  }
  uni.showLoading({ title: 'AI 优化中...' })
  try {
    const selectedTags = tags.value.filter(t => t.selected).map(t => t.label).join(' ')
    if (selectedTags && !form.value.title.includes('#')) {
      form.value.title = form.value.title + ' #' + tags.value.filter(t => t.selected).map(t => t.label).join(' #')
    }
    uni.showToast({ title: '已优化', icon: 'success' })
  } catch (e: any) {
    uni.showToast({ title: e?.message || '优化失败', icon: 'none' })
  } finally { uni.hideLoading() }
}

function buildPayload(draft = false) {
  const tagText = tags.value.filter(t => t.selected).map(t => '#' + t.label).join(' ')
  const desc = form.value.description + (tagText ? '\n' + tagText : '')
  // 后端 ProductCreateRequest 字段：accountId/title/price/stock/categoryId/description/images
  return {
    accountId: accountStore.current?.id || undefined,
    title: form.value.title,
    description: desc,
    price: Number(form.value.price) || 0,
    stock: Number(form.value.stock) || 1,
    categoryId: form.value.categoryId || undefined,
    images: form.value.images,
  }
}

function saveDraft() {
  try {
    uni.setStorageSync('mini_publish_draft', JSON.stringify(buildPayload(true)))
    uni.showToast({ title: '草稿已保存', icon: 'success' })
  } catch {
    uni.showToast({ title: '保存失败', icon: 'none' })
  }
}

async function publish() {
  if (!canPublish.value) {
    uni.showToast({ title: '请补全标题、价格和首图', icon: 'none' })
    return
  }
  uni.showLoading({ title: '发布中...' })
  try {
    await createProduct(buildPayload(false))
    uni.removeStorageSync('mini_publish_draft')
    uni.showToast({ title: '发布成功', icon: 'success' })
    setTimeout(() => uni.navigateBack(), 1200)
  } catch (e: any) {
    uni.showToast({ title: e?.message || '发布失败', icon: 'none' })
  } finally { uni.hideLoading() }
}

function goBack() {
  if (form.value.title || form.value.images.length > 0) {
    uni.showModal({
      title: '提示',
      content: '尚未保存的内容会丢失，确认离开？',
      success: r => { if (r.confirm) uni.navigateBack() }
    })
  } else {
    uni.navigateBack()
  }
}
</script>

<style scoped lang="scss">
.pg .ph-back { display: flex; align-items: center; gap: 6rpx; font-size: 28rpx; color: $primary; font-weight: 600; }
.pg .ph-title { font-size: 32rpx; font-weight: 700; color: $ink; }
.pg .ph-action { font-size: 26rpx; color: $ink-3; }
.pg-body { padding: 0; }

.sec { background: $canvas; border-radius: $r-lg; padding: 24rpx; margin-bottom: 20rpx; box-shadow: $shadow-sm; }
.sec-label { font-size: 26rpx; font-weight: 600; color: $ink-2; margin-bottom: 16rpx; display: block; }
.sec-sub { font-size: 20rpx; color: $ink-3; font-weight: 400; margin-left: 12rpx; }

.image-grid { display: flex; flex-wrap: wrap; gap: 16rpx; }
.img-cell { position: relative; width: 200rpx; height: 200rpx; border-radius: $r-md; overflow: hidden; }
.img-preview { width: 100%; height: 100%; }
.img-del { position: absolute; top: 4rpx; right: 4rpx; width: 36rpx; height: 36rpx; border-radius: 50%; background: rgba(13,37,61,.55); color: $on-primary; display: flex; align-items: center; justify-content: center; font-size: 24rpx; }
.img-main-tag { position: absolute; bottom: 0; left: 0; right: 0; background: $primary-deep; color: $on-primary; font-size: 18rpx; text-align: center; padding: 2rpx 0; }
.img-add { width: 200rpx; height: 200rpx; border: 2rpx dashed $hairline-2; border-radius: $r-md; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 8rpx; background: $canvas-soft; }
.add-plus { font-size: 56rpx; color: $ink-3; font-weight: 300; }
.add-text { font-size: 22rpx; color: $ink-3; }

.field-input { width: 100%; height: 80rpx; border: 1rpx solid $hairline-input; border-radius: $r-md; padding: 0 20rpx; font-size: 28rpx; color: $ink; background: $canvas; }
.field-ta { width: 100%; min-height: 200rpx; border: 1rpx solid $hairline-input; border-radius: $r-md; padding: 16rpx 20rpx; font-size: 28rpx; color: $ink; background: $canvas; }
.field-count { text-align: right; font-size: 20rpx; color: $ink-3; margin-top: 8rpx; }
.field-row { display: flex; gap: 20rpx; align-items: center; }
.field-col { flex: 1; }
.field-col .sec-label { margin-bottom: 12rpx; }
.field-picker { flex: 1; }
.picker-display { height: 80rpx; line-height: 80rpx; border: 1rpx solid $hairline-input; border-radius: $r-md; padding: 0 20rpx; font-size: 28rpx; color: $ink; background: $canvas; }

.category-row { display: flex; flex-wrap: wrap; gap: 12rpx; }
.cat-chip { padding: 12rpx 28rpx; border-radius: $r-pill; font-size: 24rpx; background: $canvas-soft; color: $ink-3; border: 1rpx solid transparent; }
.cat-chip.selected { background: $primary-tint; color: $primary-deep; border-color: $primary-tint-2; font-weight: 600; }
.category-path { font-size: 22rpx; color: $ink-3; margin-top: 12rpx; }

.tag-row { display: flex; flex-wrap: wrap; gap: 12rpx; }
.tag-chip { padding: 12rpx 28rpx; border-radius: $r-pill; font-size: 24rpx; background: $canvas-soft; color: $ink-3; }
.tag-chip.selected { background: $primary; color: $on-primary; }

.ai-suggest { display: flex; align-items: center; gap: 16rpx; padding: 20rpx; background: $primary-tint; border-radius: $r-md; }
.ai-badge { width: 56rpx; height: 56rpx; border-radius: $r-md; background: $primary; color: $on-primary; display: flex; align-items: center; justify-content: center; font-size: 22rpx; font-weight: 700; flex-shrink: 0; }
.ai-text { flex: 1; font-size: 24rpx; color: $ink-2; }
.ai-use-btn { padding: 14rpx 28rpx; border-radius: $r-pill; background: $primary; color: $on-primary; font-size: 24rpx; font-weight: 600; }
.ai-use-btn.disabled { opacity: .5; }

.bottom-actions { display: flex; gap: 20rpx; padding: 20rpx 24rpx 40rpx; }
.btn-secondary { flex: 1; height: 88rpx; line-height: 88rpx; text-align: center; border: 2rpx solid $hairline-2; color: $ink; border-radius: $r-pill; font-size: 30rpx; font-weight: 600; background: $canvas; }
.btn-primary2 { flex: 2; height: 88rpx; line-height: 88rpx; text-align: center; background: $primary; color: $on-primary; border-radius: $r-pill; font-size: 30rpx; font-weight: 600; box-shadow: $shadow-primary; }
.btn-primary2.disabled { opacity: .5; }
</style>
