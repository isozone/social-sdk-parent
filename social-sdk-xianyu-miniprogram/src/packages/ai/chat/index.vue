<template>
  <view class="pg page-ai-chat">
    <view class="pg-header">
      <view class="ph-back" @click="goBack"><text class="ph-arrow">‹</text><text>返回</text></view>
      <view class="ph-title-wrap"><text class="ph-title">AI 对话测试</text></view>
      <text class="sec-action" @click="clearChat">清空</text>
    </view>
    <view v-if="!modelReady && !modelErr" class="model-pick">
      <text class="mp-label">选择模型</text>
      <view class="mp-list">
        <view class="mp-item" v-for="m in models" :key="m.id" @click="pickModel(m.id)">
          <text class="mp-name">{{ m.displayName || m.modelName }}</text>
          <text class="mp-tag" v-if="m.defaultModel === 1">默认</text>
        </view>
      </view>
      <text v-if="!models.length" class="mp-empty">暂无可用模型，请先在 AI 厂商中配置</text>
    </view>
    <scroll-view scroll-y class="chat-area" :scroll-into-view="anchorId" :scroll-with-animation="true">
      <view v-if="!modelReady" class="empty">
        <text class="empty-ico">💬</text>
        <text class="empty-txt">请先选择模型</text>
      </view>
      <template v-else>
        <view v-if="messages.length === 0" class="empty">
          <text class="empty-ico">💬</text>
          <text class="empty-txt">发送消息测试 AI 回复效果</text>
          <view class="quick-row">
            <view class="qr" v-for="(q, i) in quickPrompts" :key="i" @click="usePrompt(q)">{{ q }}</view>
          </view>
        </view>
        <view class="msg-row" :class="m.role" v-for="(m, i) in messages" :key="i" :id="'m-' + i">
          <view class="msg-avatar" :class="m.role">{{ m.role === 'user' ? '我' : 'AI' }}</view>
          <view class="msg-bubble">{{ m.content }}</view>
        </view>
        <view style="height: 20rpx;" />
      </template>
    </scroll-view>
    <view class="input-bar">
      <input v-model="input" class="field-input input-box" :disabled="!modelReady" placeholder="发消息给 AI..." confirm-type="send" @confirm="send" />
      <view class="send-btn" :class="{ disabled: !input || sending || !modelReady }" @click="send"><text>➤</text></view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref, onMounted, nextTick } from 'vue'
import { testChat, getProviders, getModels } from '@/api/ai'

const messages = ref<{ role: 'user' | 'assistant'; content: string }[]>([])
const input = ref('')
const sending = ref(false)
const anchorId = ref('')
const quickPrompts = ['写一段商品描述', '帮我还价 80', '生成发货提醒', '优化我的标题']

const models = ref<any[]>([])
const modelReady = ref(false)
const modelErr = ref(false)
let currentModelId: number | string | null = null
const SYSTEM_PROMPT = '你是闲鱼卖家专属客服助手，语气简洁友好，直接回答用户问题。'

onMounted(async () => {
  try {
    const res: any = await getProviders()
    const records = res?.data?.records || res?.records || []
    if (!records.length) { modelErr.value = true; return }
    const p = records[0]
    const mres: any = await getModels(p.id)
    const mlist = mres?.data || (Array.isArray(mres) ? mres : [])
    models.value = mlist.filter((m: any) => m.enabled !== false)
    if (!models.value.length) { modelErr.value = true; return }
    const def = models.value.find((m: any) => m.defaultModel === 1) || models.value[0]
    pickModel(def.id)
  } catch (e: any) {
    modelErr.value = true
    uni.showToast({ title: e?.message || '加载模型失败', icon: 'none' })
  }
})

function pickModel(id: number | string) {
  currentModelId = id
  modelReady.value = true
}

async function send() {
  const text = input.value.trim()
  if (!text || sending.value || !modelReady.value || currentModelId == null) return
  input.value = ''
  messages.value.push({ role: 'user', content: text })
  await scrollToBottom()
  sending.value = true
  try {
    const res: any = await testChat({ modelId: currentModelId, systemPrompt: SYSTEM_PROMPT, userMessage: text })
    const reply = res?.data?.reply || res?.reply || (typeof res === 'string' ? res : '（AI 暂未返回内容）')
    messages.value.push({ role: 'assistant', content: reply })
    await scrollToBottom()
  } catch (e: any) {
    uni.showToast({ title: e?.message || 'AI 调用失败', icon: 'none' })
  } finally { sending.value = false }
}

async function scrollToBottom() {
  await nextTick()
  if (messages.value.length > 0) anchorId.value = 'm-' + (messages.value.length - 1)
}

function usePrompt(p: string) { input.value = p; send() }
function clearChat() {
  uni.showModal({ title: '提示', content: '清空当前对话？', success: r => { if (r.confirm) messages.value = [] } })
}
function goBack() { uni.navigateBack() }
</script>

<style scoped lang="scss">
.page-ai-chat { min-height: 100vh; background: $canvas; display: flex; flex-direction: column; }
.ph-back { display: flex; align-items: center; gap: 8rpx; font-size: 28rpx; color: $primary; font-weight: 600; }
.ph-arrow { font-size: 36rpx; font-weight: 300; }
.ph-title-wrap { flex: 1; }
.model-pick { padding: $s-md $s-lg 0; }
.mp-label { font-size: 24rpx; color: $ink-3; font-weight: 600; }
.mp-list { display: flex; flex-wrap: wrap; gap: 12rpx; margin-top: 12rpx; }
.mp-item { display: flex; align-items: center; gap: 8rpx; padding: 10rpx 20rpx; border-radius: $r-md; background: $canvas-soft; border: 1rpx solid $hairline; font-size: 24rpx; color: $ink-2; }
.mp-name { font-weight: 600; }
.mp-tag { font-size: 18rpx; background: $primary; color: $on-primary; padding: 2rpx 8rpx; border-radius: 6rpx; }
.mp-empty { font-size: 24rpx; color: $ink-3; margin-top: 12rpx; }
.chat-area { flex: 1; padding: $s-lg; }
.empty { padding: 100rpx 0; gap: 20rpx; }
.quick-row { display: flex; flex-wrap: wrap; justify-content: center; gap: $s-sm; margin-top: $s-lg; }
.qr { padding: 12rpx 24rpx; border-radius: $r-pill; background: $primary-tint; color: $primary; font-size: $text-xs; }
.msg-row { display: flex; align-items: flex-end; gap: $s-sm; margin-bottom: 20rpx; }
.msg-row.user { flex-direction: row-reverse; }
.msg-avatar { width: 64rpx; height: 64rpx; border-radius: $r-md; display: flex; align-items: center; justify-content: center; font-size: $text-xs; flex-shrink: 0; font-weight: 600; }
.msg-avatar.user { background: $primary-tint; color: $primary; }
.msg-avatar.assistant { background: $success-tint; color: $success; }
.msg-bubble { max-width: 76%; padding: 18rpx 22rpx; font-size: $text-md; line-height: 1.55; color: $ink; border-radius: $r-lg; }
.msg-row.assistant .msg-bubble { background: $canvas; border: 1rpx solid $hairline; border-bottom-left-radius: $r-xs; }
.msg-row.user .msg-bubble { background: $primary; color: $on-primary; border-bottom-right-radius: $r-xs; }
.input-bar { background: $canvas; border-top: 1rpx solid $hairline; padding: $s-md $s-lg calc($s-lg + env(safe-area-inset-bottom)); display: flex; align-items: center; gap: $s-md; flex-shrink: 0; }
.input-box { flex: 1; height: 72rpx; border: 1rpx solid $hairline-input; border-radius: $r-pill; padding: 0 28rpx; font-size: $text-md; background: $canvas-soft; color: $ink; }
.send-btn { width: 72rpx; height: 72rpx; border-radius: 50%; background: $primary; color: $on-primary; font-size: 32rpx; display: flex; align-items: center; justify-content: center; flex-shrink: 0; box-shadow: $shadow-primary; }
.send-btn.disabled { opacity: .5; }
</style>