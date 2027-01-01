<template>
  <view class="pg">
    <view class="pg-header">
      <view class="ph-back" @click="goBack"><text>‹</text><text>返回</text></view>
      <text class="ph-title">{{ isEdit ? '编辑规则' : '新建规则' }}</text>
      <text class="ph-action" v-if="isEdit" @click="confirmDelete">删除</text>
    </view>

    <scroll-view scroll-y class="pg-body">
      <view class="sec">
        <text class="sec-label">关键词 <text class="req">*</text></text>
        <input v-model="form.keyword" class="field-input" placeholder="触发自动回复的关键词" />
      </view>

      <view class="sec">
        <text class="sec-label">回复内容 <text class="req">*</text></text>
        <textarea v-model="form.replyText" class="field-ta" placeholder="买家消息含关键词时自动回复的内容" maxlength="500" />
        <view class="field-count">{{ form.replyText.length }} / 500</view>
      </view>

      <view class="sec">
        <text class="sec-label">匹配方式</text>
        <view class="seg">
          <view class="seg-btn" :class="{ active: form.matchType === 'CONTAINS' }" @click="form.matchType = 'CONTAINS'">包含</view>
          <view class="seg-btn" :class="{ active: form.matchType === 'EXACT' }" @click="form.matchType = 'EXACT'">完全相同</view>
          <view class="seg-btn" :class="{ active: form.matchType === 'STARTS_WITH' }" @click="form.matchType = 'STARTS_WITH'">前缀</view>
        </view>
      </view>

      <view class="sec">
        <text class="sec-label">优先级 <text class="sec-sub">数字越大越先匹配</text></text>
        <input v-model="form.priority" class="field-input" type="number" placeholder="0" />
      </view>

      <view class="sec">
        <text class="sec-label">适用账号</text>
        <view class="account-pick" @click="pickAccount">
          <text class="ap-name">{{ form.accountName || '请选择账号' }}</text>
          <text class="ap-arrow">›</text>
        </view>
      </view>

      <view class="sec">
        <view class="test-row">
          <input v-model="testText" class="test-input" placeholder="输入测试文本，验证规则是否命中" />
          <view class="test-btn" @click="runTest">测试</view>
        </view>
        <view class="test-result" v-if="testResult">
          <text class="tr-label">{{ testResult.matched ? '✓ 命中' : '✗ 未命中' }}</text>
          <text class="tr-reply" v-if="testResult.replyText">{{ testResult.replyText }}</text>
        </view>
      </view>

      <view class="bottom-actions">
        <view class="ba-primary" :class="{ disabled: !canSave }" @click="save">{{ isEdit ? '保存修改' : '创建规则' }}</view>
      </view>
    </scroll-view>
  </view>
</template>

<script setup lang="ts">
import { ref, computed } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { getRules, createRule, updateRule, deleteRule, testRule } from '@/api/rules'
import { useAccountStore } from '@/store/modules/account'
import type { TestRuleMatchResult } from '@/types/rule'

const accountStore = useAccountStore()
const isEdit = ref(false)
const ruleId = ref<number | null>(null)
const form = ref({
  keyword: '',
  replyText: '',
  matchType: 'CONTAINS' as string,
  priority: '0',
  accountId: 0,
  accountName: '',
  enabled: true,
})
const testText = ref('')
const testResult = ref<TestRuleMatchResult | null>(null)

const canSave = computed(() => form.value.keyword && form.value.replyText && form.value.accountId)

function accountLabel(a: any) {
  return a?.nickname || a?.accountName || a?.username || `账号 ${a?.id ?? ''}`
}

onLoad(async (options: any) => {
  if (!accountStore.list.length) {
    await accountStore.fetchList().catch(() => {})
  }
  if (options?.id) {
    isEdit.value = true
    ruleId.value = Number(options.id)
    await load()
  } else if (accountStore.current) {
    form.value.accountId = Number(accountStore.current.id) || 0
    form.value.accountName = accountLabel(accountStore.current)
  }
  // 编辑模式下若未指定 accountId，则用当前账号
  if (isEdit.value && !form.value.accountId && accountStore.current) {
    form.value.accountId = Number(accountStore.current.id)
  }
})

async function load() {
  try {
    // 后端无 GET /{id}；用 getRules(accountId) 拉列表后本地查找
    const accountId = form.value.accountId || accountStore.current?.id
    const res: any = await getRules(accountId)
    const rows: any[] = Array.isArray(res) ? res : (res?.records || [])
    const r = rows.find((x: any) => Number(x.id) === Number(ruleId.value))
    if (!r) { uni.showToast({ title: '规则不存在', icon: 'none' }); return }
    Object.assign(form.value, {
      keyword: r.keyword, replyText: r.replyText, matchType: r.matchType,
      priority: String(r.priority ?? 0), accountId: r.accountId, enabled: r.enabled,
    })
    form.value.accountName = (r as any).accountName || ''
    if (!form.value.accountName && form.value.accountId) {
      const hit = accountStore.list.find((a: any) => Number(a.id) === Number(form.value.accountId))
      if (hit) form.value.accountName = accountLabel(hit)
    }
  } catch (e: any) {
    uni.showToast({ title: e?.message || '加载失败', icon: 'none' })
  }
}

async function pickAccount() {
  try {
    if (!accountStore.list.length) {
      await accountStore.fetchList()
    }
  } catch (e: any) {
    uni.showToast({ title: e?.message || '账号列表加载失败', icon: 'none' })
    return
  }
  const items = accountStore.list || []
  if (!items.length) {
    uni.showToast({ title: '暂无可用账号', icon: 'none' })
    return
  }
  const labels = items.map((a: any) => accountLabel(a))
  uni.showActionSheet({
    itemList: labels,
    success: async (res) => {
      const picked = items[res.tapIndex]
      if (!picked) return
      form.value.accountId = Number(picked.id)
      form.value.accountName = accountLabel(picked)
      await accountStore.setCurrent(picked)
    },
  })
}

async function runTest() {
  if (!testText.value) return
  try {
    const matched: boolean = await testRule({
      matchType: form.value.matchType,
      keyword: form.value.keyword,
      message: testText.value,
    })
    testResult.value = { matched, replyText: matched ? form.value.replyText : '' }
  } catch (e: any) {
    uni.showToast({ title: e?.message || '测试失败', icon: 'none' })
  }
}

async function save() {
  if (!canSave.value) {
    uni.showToast({ title: '请补全关键词和回复内容', icon: 'none' })
    return
  }
  uni.showLoading({ title: '保存中...' })
  try {
    const payload = {
      keyword: form.value.keyword,
      replyText: form.value.replyText,
      matchType: form.value.matchType,
      priority: Number(form.value.priority) || 0,
      accountId: form.value.accountId || 0,
      enabled: form.value.enabled,
    }
    if (isEdit.value) {
      await updateRule(ruleId.value!, payload)
    } else {
      await createRule(payload)
    }
    uni.showToast({ title: '保存成功', icon: 'success' })
    setTimeout(() => uni.navigateBack(), 1000)
  } catch (e: any) {
    uni.showToast({ title: e?.message || '保存失败', icon: 'none' })
  } finally { uni.hideLoading() }
}

async function confirmDelete() {
  uni.showModal({
    title: '确认删除', content: '该规则将无法恢复', success: async r => {
      if (!r.confirm) return
      try {
        await deleteRule(ruleId.value!)
        uni.showToast({ title: '已删除', icon: 'success' })
        setTimeout(() => uni.navigateBack(), 1000)
      } catch (e: any) { uni.showToast({ title: e?.message || '删除失败', icon: 'none' }) }
    }
  })
}

function goBack() { uni.navigateBack() }
</script>
<style scoped lang="scss">
.pg .ph-back { display: flex; align-items: center; gap: 6rpx; font-size: 28rpx; color: $primary; font-weight: 600; }
.pg .ph-title { font-size: 32rpx; font-weight: 700; color: $ink; }
.pg .ph-action { font-size: 26rpx; color: $danger; }

.sec { background: $canvas; border-radius: $r-lg; padding: 24rpx; margin-bottom: 20rpx; box-shadow: $shadow-sm; }
.sec-label { font-size: 26rpx; font-weight: 600; color: $ink-2; margin-bottom: 16rpx; display: block; }
.req { color: $danger; font-weight: 600; }
.sec-sub { font-size: 20rpx; color: $ink-3; font-weight: 400; margin-left: 12rpx; }

.field-input { width: 100%; height: 80rpx; border: 1rpx solid $hairline-input; border-radius: $r-md; padding: 0 20rpx; font-size: 28rpx; color: $ink; background: $canvas; box-sizing: border-box; }
.field-ta { width: 100%; min-height: 200rpx; border: 1rpx solid $hairline-input; border-radius: $r-md; padding: 16rpx 20rpx; font-size: 28rpx; color: $ink; background: $canvas; box-sizing: border-box; }
.field-count { text-align: right; font-size: 20rpx; color: $ink-3; margin-top: 8rpx; }

.seg { display: flex; gap: 8rpx; }
.seg-btn { flex: 1; height: 72rpx; line-height: 72rpx; text-align: center; font-size: 24rpx; color: $ink-3; background: $canvas-soft; border-radius: $r-md; }
.seg-btn.active { background: $primary; color: $on-primary; font-weight: 600; }

.account-pick { display: flex; align-items: center; justify-content: space-between; padding: 20rpx; background: $canvas-soft; border: 1rpx solid $hairline; border-radius: $r-md; }
.ap-name { font-size: 28rpx; color: $ink; }
.ap-arrow { font-size: 32rpx; color: $ink-3; }

.test-row { display: flex; gap: 16rpx; align-items: stretch; }
.test-input { flex: 1; height: 72rpx; border: 1rpx solid $hairline-input; border-radius: $r-md; padding: 0 20rpx; font-size: 26rpx; color: $ink; background: $canvas; box-sizing: border-box; }
.test-btn { padding: 0 32rpx; line-height: 72rpx; border-radius: $r-md; background: $primary; color: $on-primary; font-size: 26rpx; font-weight: 600; }
.test-result { margin-top: 16rpx; padding: 20rpx; background: $primary-tint; border-radius: $r-md; }
.tr-label { font-size: 26rpx; font-weight: 600; color: $primary-deep; display: block; }
.tr-reply { font-size: 26rpx; color: $ink-2; margin-top: 8rpx; display: block; }

.bottom-actions { padding: 20rpx 24rpx 40rpx; }
.ba-primary { height: 88rpx; line-height: 88rpx; text-align: center; background: $primary; color: $on-primary; border-radius: $r-pill; font-size: 30rpx; font-weight: 600; box-shadow: $shadow-primary; }
.ba-primary.disabled { opacity: .5; }
</style>
