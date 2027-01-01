<template>
  <view class="pg">
    <view class="pg-header">
      <text class="ph-title">{{ isEdit ? '编辑智能体' : '新建智能体' }}</text>
      <view class="ph-spacer"></view>
      <button class="btn-ghost" size="mini" @tap="save">保存</button>
    </view>
    <scroll-view class="pg-body" :scroll-y="true">
      <view class="card-g">
        <text class="field-label">名称 <text class="req">*</text></text>
        <input class="field-input" v-model="form.name" placeholder="如：售后客服 / 议价助手" />
        <text class="field-label mt">协议类型</text>
        <view class="seg">
          <view class="seg-btn" :class="{active: form.protocol === 'DIFY'}" @tap="form.protocol = 'DIFY'">Dify</view>
          <view class="seg-btn" :class="{active: form.protocol === 'FASTGPT'}" @tap="form.protocol = 'FASTGPT'">FastGPT</view>
          <view class="seg-btn" :class="{active: form.protocol === 'OPENAI_COMPATIBLE'}" @tap="form.protocol = 'OPENAI_COMPATIBLE'">OpenAI 兼容</view>
          <view class="seg-btn" :class="{active: form.protocol === 'CUSTOM_HTTP'}" @tap="form.protocol = 'CUSTOM_HTTP'">自定义 HTTP</view>
        </view>
        <text class="field-label mt">Base URL</text>
        <input class="field-input" v-model="form.baseUrl" placeholder="https://..." />
        <text class="field-label mt">API Key</text>
        <input class="field-input" v-model="form.apiKey" placeholder="API Key（加密存储）" />
        <text class="field-label mt">App ID / 模型</text>
        <input class="field-input" v-model="form.appId" placeholder="Dify App ID 或模型名" />
        <text class="field-label mt">备注</text>
        <textarea class="field-ta" v-model="form.remark" placeholder="用途说明" />
        <text class="field-label mt">状态</text>
        <view class="pill pill-soft" @tap="toggleEnabled">{{ form.enabled ? '启用' : '停用' }}（点击切换）</view>
      </view>
      <view class="card-g test-card" v-if="isEdit && agentId">
        <text class="field-label">连通性自检</text>
        <input class="field-input" v-model="testQ" placeholder="输入一个问题" />
        <button class="btn-secondary mt" size="mini" @tap="runTest">{{ testing ? '测试中…' : '测试' }}</button>
        <view v-if="testResult" class="hint">回复：{{ testResult }}</view>
      </view>
      <view style="height: 60rpx"></view>
    </scroll-view>
  </view>
</template>
<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { listAgents, createAgent, testAgent } from '@/api/agent'

const form = ref({ name: '', protocol: 'OPENAI_COMPATIBLE', baseUrl: '', apiKey: '', appId: '', remark: '', enabled: true })
const isEdit = ref(false)
const agentId = ref<number | null>(null)
const testing = ref(false)
const testQ = ref('')
const testResult = ref('')

function toggleEnabled() { form.value.enabled = !form.value.enabled }

onLoad(async (options: any) => {
  if (options?.id) {
    isEdit.value = true
    agentId.value = Number(options.id)
    try {
      const list: any = await listAgents()
      const d = (Array.isArray(list) ? list : (list?.records || [])).find((x: any) => x.id === agentId.value)
      if (d) form.value = {
        name: d.name || '', protocol: d.protocol || 'OPENAI_COMPATIBLE', baseUrl: d.baseUrl || '',
        apiKey: '', appId: d.appId || '', remark: d.remark || '', enabled: d.enabled !== false
      }
    } catch (e: any) { uni.showToast({ title: e?.message || '读取失败', icon: 'none' }) }
  }
})

async function runTest() {
  if (!agentId.value) return
  testing.value = true
  testResult.value = ''
  try { testResult.value = String(await testAgent(agentId.value, testQ.value)) } catch (e: any) { testResult.value = e?.message || '测试失败' } finally { testing.value = false }
}

async function save() {
  if (!form.value.name) return uni.showToast({ title: '请填写名称', icon: 'none' })
  const body: any = { ...form.value, id: isEdit.value ? agentId.value : undefined, accountId: undefined }
  if (body.id === undefined) delete body.id
  try {
    await createAgent(body)
    uni.showToast({ title: isEdit.value ? '已更新' : '已创建', icon: 'success' })
    setTimeout(() => uni.navigateBack(), 600)
  } catch (e: any) { uni.showToast({ title: e?.message || '保存失败', icon: 'none' }) }
}
</script>
<style scoped lang="scss">
.pg .ph-title { font-size: 32rpx; font-weight: 700; color: $ink; }
.pg .ph-spacer { flex: 1; }
.pg-body { flex: 1; padding: 24rpx; }
.req { color: $danger; font-size: 22rpx; }
.field-label { display: block; font-size: 26rpx; color: $ink-2; font-weight: 600; margin-top: 8rpx; }
.field-label.mt { margin-top: 24rpx; }
.seg { display: flex; flex-wrap: wrap; gap: 10rpx; margin-top: 10rpx; }
.seg-btn { font-size: 22rpx; color: $ink-2; background: $canvas-soft; border: 1rpx solid $hairline; border-radius: $r-pill; padding: 8rpx 20rpx; }
.seg-btn.active { background: $primary-tint; color: $primary-deep; border-color: $primary; font-weight: 600; }
.pill-soft { display: inline-block; padding: 12rpx 20rpx; font-size: 24rpx; color: $ink-2; background: $canvas-soft; border-radius: 999rpx; }
.test-card { margin-top: 24rpx; }
.hint { font-size: 22rpx; color: $ink-3; margin-top: 16rpx; line-height: 1.5; }
.mt { margin-top: 12rpx; }
</style>