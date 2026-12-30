<template>
  <el-drawer :model-value="modelValue" @update:model-value="v => emit('update:modelValue', v)"
             :title="detail && detail._source === 'local' ? '本地商品详情' : '商品详情'" size="50%" direction="rtl">
    <div v-if="detail" class="detail-body">
      <el-carousel v-if="detail.images && detail.images.length" height="260px" class="detail-carousel">
        <el-carousel-item v-for="(img, idx) in detail.images" :key="idx">
          <el-image :src="fn.normalizeImageUrl(img)" fit="contain" class="detail-carousel-img"
                    :preview-src-list="detail.images.map(fn.normalizeImageUrl)" />
        </el-carousel-item>
      </el-carousel>

      <el-descriptions :column="2" border>
        <el-descriptions-item label="ID">{{ detail.id }}</el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag :type="detail._source === 'local' ? fn.localStatusType(detail.status) : fn.statusType(detail.status)">
            {{ detail._source === 'local' ? fn.localStatusLabel(detail.status) : fn.statusLabel(detail.status) }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="标题" :span="2">{{ detail.title }}</el-descriptions-item>
        <el-descriptions-item label="价格">¥{{ detail.price }}</el-descriptions-item>
        <el-descriptions-item label="原价">¥{{ detail.originalPrice || '-' }}</el-descriptions-item>
        <el-descriptions-item label="库存">{{ detail.stock }}</el-descriptions-item>

        <template v-if="detail._source !== 'local'">
          <el-descriptions-item label="浏览">{{ detail.viewCount || 0 }}</el-descriptions-item>
          <el-descriptions-item label="收藏">{{ detail.favoriteCount || 0 }}</el-descriptions-item>
          <el-descriptions-item label="闲鱼 ID">{{ detail.itemId || '-' }}</el-descriptions-item>
          <el-descriptions-item label="品类">{{ detail.categoryId || '-' }}</el-descriptions-item>
        </template>
        <template v-else>
          <el-descriptions-item label="发布账号">{{ fn.accountName(detail.accountId) }}</el-descriptions-item>
          <el-descriptions-item label="创建时间">{{ detail.createdAt || '-' }}</el-descriptions-item>
          <el-descriptions-item label="更新时间">{{ detail.updatedAt || '-' }}</el-descriptions-item>
        </template>

        <el-descriptions-item label="商品类型">
          <el-tag size="small">{{ fn.goodsTypeLabel(detail.goodsType) }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="发货类型">
          <el-tag v-if="detail.deliverType" size="small">{{ fn.deliverTypeLabel(detail.deliverType) }}</el-tag>
          <span v-else class="muted">-</span>
        </el-descriptions-item>
      </el-descriptions>

      <el-alert v-if="detail._source === 'local' && detail.publishError" type="error" :closable="false" show-icon
                :title="`发布失败：${detail.publishError}`" class="detail-block">
        <template #default>
          <el-button size="small" type="primary" :loading="detail._retrying" class="retry-btn"
                     @click="emit('retry', detail)">
            <el-icon><Refresh /></el-icon> 重试发布
          </el-button>
        </template>
      </el-alert>

      <el-card v-if="detail.description" class="detail-block">
        <template #header><span>📝 商品描述</span></template>
        <div class="pre-wrap">{{ detail.description }}</div>
      </el-card>

      <el-card v-if="detail.deliverContentTemplate" class="detail-block">
        <template #header><span>📦 发货内容模板</span></template>
        <div class="pre-wrap mono">{{ detail.deliverContentTemplate }}</div>
      </el-card>

      <el-card v-if="detail.videos && detail.videos.length" class="detail-block">
        <template #header><span>🎥 视频列表</span></template>
        <div class="video-list">
          <div v-for="(v, idx) in detail.videos" :key="idx" class="video-row">
            <span class="video-label">视频 {{ idx + 1 }}</span>
            <el-link :href="v" target="_blank" type="primary" :underline="false">
              <el-icon><VideoPlay /></el-icon> {{ v }}
            </el-link>
          </div>
        </div>
      </el-card>

      <el-card v-if="detail.detailUrl" class="detail-block">
        <template #header><span>🔗 闲鱼详情</span></template>
        <el-link :href="detail.detailUrl" target="_blank" type="primary">
          <el-icon><Link /></el-icon> 在闲鱼打开
        </el-link>
      </el-card>
    </div>
    <el-empty v-else description="加载中..." />
  </el-drawer>
</template>

<script setup>
import { Refresh, VideoPlay, Link } from '@element-plus/icons-vue'

/**
 * 商品详情抽屉（从 products/Index.vue 拆出）。
 * 纯展示组件：标签与格式化函数由父级注入，保证抽屉文案与列表列完全一致，
 * 不在这里复制一份映射逻辑（否则两处会随时间漂移）。
 */
defineProps({
  modelValue: { type: Boolean, default: false },
  detail: { type: Object, default: null },
  fn: { type: Object, required: true }
})
const emit = defineEmits(['update:modelValue', 'retry'])
</script>

<style scoped>
.detail-body { padding: 0 20px 20px; }
.detail-carousel { margin-bottom: 16px; border-radius: 8px; overflow: hidden; }
.detail-carousel-img { width: 100%; height: 100%; }
.detail-block { margin-top: 16px; }
.retry-btn { margin-top: 8px; }
.pre-wrap { white-space: pre-wrap; line-height: 1.6; }
.mono { font-family: var(--font-mono, ui-monospace, monospace); }
.video-list { display: flex; flex-direction: column; gap: 8px; }
.video-row { display: flex; align-items: center; gap: 12px; }
.video-label { color: var(--text-3); min-width: 50px; }
.muted { color: var(--text-3); }
</style>
