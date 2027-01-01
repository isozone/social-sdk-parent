<template>
  <view class="pg page">
    <view class="pg-header">
      <text class="ph-back" @tap="back">‹</text>
      <view class="ph-title-wrap"><text class="ph-title">商品自动回复</text></view>
      <button class="btn-primary btn-sm" size="mini" @tap="openForm(null)">＋ 新增</button>
    </view>
    <view class="pg-body">
      <button class="btn-ghost" size="mini" :loading="loading" @tap="reload">刷新</button>
      <view class="tip">按「账号 + 商品 + 触发场景」回复固定话术，优先级高于通用关键词规则。占位符：{商品名}{买家昵称}{订单号}。</view>

      <view v-for="x in list" :key="x.id" class="card-g card">
        <view class="row"><text class="k num">#{{ x.id }}</text>
          <view class="pill" :class="x.enabled === 1 ? 'pill-success' : 'pill-muted'"><text>{{ x.enabled === 1 ? '已启用' : '已停用' }}</text></view>
        </view>
        <view class="row"><text class="k">账号</text><text class="v">{{ x.accountId ? '#' + x.accountId : '全局' }}</text></view>
        <view class="row"><text class="k">商品</text><text class="v num">{{ x.itemTitle || ('#' + x.itemId) }}</text></view>
        <view class="row"><text class="k">触发场景</text><text class="v">{{ sceneLabel(x.triggerScene) }}</text></view>
        <view class="row" v-if="x.priority != null"><text class="k">优先级</text><text class="v num">{{ x.priority }}</text></view>
        <view class="row" v-if="x.useCount"><text class="k">使用次数</text><text class="v num">{{ x.useCount }}</text></view>
        <view class="reply-box">{{ x.replyContent || '（无回复内容）' }}</view>
        <view class="btns">
          <button class="btn-ghost" size="mini" @tap="toggle(x)">{{ x.enabled === 1 ? '停用' : '启用' }}</button>
          <button class="btn-ghost" size="mini" @tap="openForm(x)">编辑</button>
          <button class="btn-ghost btn-danger" size="mini" @tap="doDel(x)">删除</button>
        </view>
      </view>
      <view v-if="!list.length" class="empty"><text class="empty-txt">{{ loading ? '加载中…' : '暂无商品自动回复' }}</text></view>

      <view v-if="form.open" class="mask" @tap="form.open = false">
        <view class="sheet" @tap.stop>
          <view class="sheet-t">{{ editId ? '编辑商品自动回复' : '新增商品自动回复' }}</view>
          <view class="field"><text class="field-label">账号ID</text><input class="field-input" type="number" v-model="form.accountId" placeholder="必填" /></view>
          <view class="field"><text class="field-label">商品ID (itemId)</text><input class="field-input" v-model="form.itemId" placeholder="闲鱼 itemId" /></view>
          <view class="field"><text class="field-label">触发场景</text>
            <view class="seg">
              <text v-for="s in scenes" :key="s.value" class="seg-item" :class="{on: form.triggerScene === s.value}" @tap="form.triggerScene = s.value">{{ s.label }}</text>
            </view>
          </view>
          <view class="field"><text class="field-label">回复内容</text>
            <input class="ftext" v-model="form.replyContent" placeholder="支持 {商品名} {买家昵称} {订单号} 占位符" />
          </view>
          <view class="field"><text class="field-label">优先级</text><input class="field-input" type="number" v-model="form.priority" placeholder="0" /></view>
          <view class="btns">
            <button class="btn-secondary" size="mini" @tap="form.open = false">取消</button>
            <button class="btn-primary btn-sm" size="mini" :loading="saving" @tap="submit">保存</button>
          </view>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref, reactive } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import {
  listItemReplies, createItemReply, updateItemReply, deleteItemReply, toggleItemReplyEnabled,
} from '@/api/bot'

const list = ref<any[]>([])
const loading = ref(false)
const saving = ref(false)
const editId = ref<number | string | null>(null)

const scenes = [
  { value: 'FIRST_INQUIRY', label: '首次询单' },
  { value: 'ORDER_PLACED', label: '拍下' },
  { value: 'ORDER_PAID', label: '付款' },
]
function sceneLabel(v: any) {
  const m = scenes.find(s => s.value === v)
  return m ? m.label : (v || '-')
}

const form = reactive({
  open: false, accountId: '', itemId: '', itemTitle: '', triggerScene: 'FIRST_INQUIRY',
  priority: '0', replyContent: '',
})

function toast(t: string, icon: any = 'none') { uni.showToast({ title: t, icon }) }

async function reload() {
  loading.value = true
  try {
    const r: any = await listItemReplies()
    list.value = r?.data?.records || r?.data || (Array.isArray(r) ? r : [])
  } catch (e: any) { toast('读取失败：' + (e?.message || e)) }
  finally { loading.value = false }
}

function openForm(x: any) {
  if (x) {
    editId.value = x.id
    Object.assign(form, { open: true, accountId: String(x.accountId ?? ''), itemId: String(x.itemId ?? ''),
      itemTitle: String(x.itemTitle ?? ''), triggerScene: String(x.triggerScene ?? 'FIRST_INQUIRY'),
      priority: String(x.priority ?? '0'), replyContent: String(x.replyContent ?? '') })
  } else {
    editId.value = null
    Object.assign(form, { open: true, accountId: '', itemId: '', itemTitle: '', triggerScene: 'FIRST_INQUIRY', priority: '0', replyContent: '' })
  }
}

function numOrUndef(v: string) { if (v === '') return undefined; return Number(v) }

async function submit() {
  if (!form.accountId) return toast('账号ID必填', 'error')
  if (!form.itemId) return toast('商品ID必填', 'error')
  if (!form.replyContent) return toast('回复内容必填', 'error')
  const body: any = {
    accountId: Number(form.accountId),
    itemId: String(form.itemId),
    itemTitle: form.itemTitle || undefined,
    triggerScene: form.triggerScene,
    priority: numOrUndef(form.priority) ?? 0,
    replyContent: form.replyContent,
    enabled: 1,
  }
  saving.value = true
  try {
    if (editId.value != null) {
      const r: any = await updateItemReply(editId.value, body)
      if (r && r.success === false) return toast(r.message || '保存失败')
      toast('已更新', 'success')
    } else {
      const r: any = await createItemReply(body)
      if (r && r.success === false) return toast(r.message || '保存失败')
      toast('已创建', 'success')
    }
    form.open = false; await reload()
  } catch (e: any) { toast('保存失败：' + (e?.message || e)) }
  finally { saving.value = false }
}

async function toggle(x: any) {
  const enabled = x.enabled === 1 ? false : true
  try {
    const res: any = await toggleItemReplyEnabled(x.id, enabled)
    if (res && res.success === false) return toast(res.message || '切换失败')
    x.enabled = enabled ? 1 : 0; toast(enabled ? '已启用' : '已停用', 'success')
  } catch (e: any) { toast('切换失败：' + (e?.message || e)) }
}

function doDel(x: any) {
  uni.showModal({ title: '确认删除', content: '删除回复 #' + x.id + '？', success: async (res) => {
    if (!res.confirm) return
    try { const out: any = await deleteItemReply(x.id); if (out && out.success === false) return toast(out.message || '删除失败'); toast('已删除', 'success'); reload() }
    catch (e: any) { toast('删除失败：' + (e?.message || e)) }
  } })
}

function back() { uni.navigateBack({ fail: () => uni.switchTab({ url: '/pages/profile/index' }) }) }

onLoad(reload)
</script>

<style scoped lang="scss">
.page { min-height: 100vh; background: $canvas-soft; }
.ph-back { font-size: 48rpx; color: $ink-3; }
.tip { font-size: 23rpx; color: $ink-3; line-height: 1.7; margin: $s-md 0; }
.card { padding: $s-lg; }
.row { display: flex; justify-content: space-between; align-items: center; padding: 8rpx 0; font-size: 27rpx; }
.k { color: $ink-3; }
.v { color: $ink; word-break: break-all; }
.reply-box { margin-top: 12rpx; padding: 16rpx; background: $canvas-soft; border-radius: $r-sm; font-size: 24rpx; color: $ink-2; line-height: 1.6; }
.seg { display: flex; gap: 12rpx; }
.seg-item { padding: 12rpx 20rpx; font-size: 24rpx; border-radius: $r-sm; background: $canvas-soft; color: $ink-3; border: 1rpx solid $hairline; }
.seg-item.on { background: $primary-tint; color: $primary; border-color: $primary; font-weight: 600; }
.btns { display: flex; flex-wrap: wrap; gap: $s-sm; align-items: center; margin-top: $s-md; }
.btn-sm { width: auto; padding: 12rpx 28rpx; font-size: 24rpx; margin: 0; }
.btn-ghost { margin: 0; }
.btn-danger { color: $danger; border-color: $danger-tint; background: $danger-tint; }
.btn-danger:active { opacity: .8; }
.ftext { width: 100%; min-height: 80rpx; padding: $s-md; background: $canvas; border: 1rpx solid $hairline-input; border-radius: $r-md; font-size: 24rpx; color: $ink; box-sizing: border-box; }
.field { margin-bottom: $s-md; }
.field-label { display: block; font-size: 24rpx; color: $ink-3; margin-bottom: 10rpx; }
.field-input { height: 72rpx; padding: 0 20rpx; background: $canvas; border: 1rpx solid $hairline-input; border-radius: $r-md; font-size: 24rpx; color: $ink; box-sizing: border-box; }
.empty { padding: 60rpx 0; }
.mask { position: fixed; inset: 0; background: rgba(0, 0, 0, .45); display: flex; align-items: flex-end; z-index: 20; }
.sheet { width: 100%; background: $canvas; border-radius: $r-xl $r-xl 0 0; padding: $s-lg; }
.sheet-t { font-size: 30rpx; font-weight: 600; color: $ink; margin-bottom: $s-sm; }
</style>
