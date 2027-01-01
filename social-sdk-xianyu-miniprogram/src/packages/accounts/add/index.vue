<template>
  <view class="pg">
    <view class="pg-header">
      <navigator url="/packages/accounts/list/index" hover-class="none" class="ph-back"><text>‹</text><text>返回</text></navigator>
      <text class="ph-title">添加账号</text>
      <view class="ph-spacer"></view>
    </view>

    <scroll-view scroll-y class="pg-body">
      <view class="tip">
        <text class="tip-t">添加方式</text>
        <text class="tip-x">粘贴 Cookie 立即添加，或走 PC 端「扫码登录」生成 QR 会话后扫码。当前小程序端支持粘贴 Cookie。</text>
      </view>

      <view class="card-g">
        <text class="field-label">账号名称</text>
        <input v-model="form.accountName" class="field-input" placeholder="如：闲鱼主力号 / 001" />
      </view>

      <view class="card-g">
        <text class="field-label">Cookie（必填）</text>
        <textarea v-model="form.cookieHeader" class="field-ta" placeholder="从浏览器复制闲鱼登录后的完整 Cookie 字符串" />
      </view>

      <view class="card-g">
        <text class="field-label">备注（可选）</text>
        <input v-model="form.remark" class="field-input" placeholder="便于区分账号用途" />
      </view>

      <button class="btn-primary" :disabled="!canSubmit" @click="createAccount">保存账号</button>
      <view style="height: 24rpx"></view>
    </scroll-view>
  </view>
</template>

<script setup lang="ts">
import { ref, computed } from 'vue'
import { api } from '@/api/request'
const form = ref({ accountName: '', cookieHeader: '', remark: '' })
const canSubmit = computed(() => !!form.value.accountName && !!form.value.cookieHeader)

async function createAccount() {
  if (!canSubmit.value) return
  try {
    await api.post('/api/mini/accounts/login', form.value, false)
    uni.showToast({ title: '添加成功', icon: 'success' })
    setTimeout(() => uni.navigateBack(), 800)
  } catch (e: any) {
    uni.showToast({ title: e?.message || '添加失败', icon: 'none' })
  }
}
</script>

<style scoped lang="scss">
.pg .ph-back { display: flex; align-items: center; gap: 6rpx; font-size: 28rpx; color: $primary; font-weight: 600; }
.pg .ph-title { font-size: 32rpx; font-weight: 700; color: $ink; }
.pg .ph-spacer { flex: 1; }

.tip { background: $primary-tint; border: 1rpx solid $primary-tint-2; border-radius: $r-lg; padding: 20rpx; margin-bottom: 20rpx; }
.tip-t { font-size: 24rpx; font-weight: 700; color: $primary-deep; display: block; margin-bottom: 8rpx; }
.tip-x { font-size: 22rpx; color: $ink-3; line-height: 1.6; }

.card-g .field-label { display: block; font-size: 24rpx; color: $ink-3; margin-bottom: 12rpx; }
.field-ta { width: 100%; min-height: 200rpx; background: $canvas; border: 1rpx solid $hairline-input; border-radius: $r-md; padding: 20rpx 24rpx; font-size: 24rpx; color: $ink; line-height: 1.6; }
.btn-primary { margin-top: 8rpx; }
</style>
