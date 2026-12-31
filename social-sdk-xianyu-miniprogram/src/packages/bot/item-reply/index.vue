<template>
  <view class="page">
    <view class="nav">
      <text class="nav-back" @tap="back">‹</text>
      <text class="nav-title">商品专属回复</text>
      <text class="nav-add" @tap="openForm(null)">＋ 新增</text>
    </view>
    <view class="bar"><button class="btn" size="mini" :loading="loading" @tap="reload">刷新</button></view>
    <view class="tip">为指定商品配置专属回复语，触发场景（如「下单后/发货后」）命中时优先于通用回复。</view>

    <view v-for="r in rows" :key="r.id" class="card">
      <view class="row"><text class="k">#{{ r.id }}</text>
        <text :class="['v', r.enabled ? 'ok' : '']">{{ r.enabled ? '已启用' : '已停用' }}</text></view>
      <view class="row" v-if="r.itemTitle"><text class="k">商品</text><text class="v">{{ r.itemTitle }}</text></view>
      <view class="row" v-if="r.itemId"><text class="k">商品ID</text><text class="v">{{ r.itemId }}</text></view>
      <view class="row" v-if="r.triggerScene"><text class="k">触发场景</text><text class="v">{{ r.triggerScene }}</text></view>
      <view class="row" v-if="r.useCount"><text class="k">使用次数</text><text class="v">{{ r.useCount }}</text></view>
      <view class="content">{{ r.replyContent || r.content || '-' }}</view>
      <view class="btns">
        <button class="btn" size="mini" @tap="toggle(r)">{{ r.enabled ? '停用' : '启用' }}</button>
        <button class="btn" size="mini" @tap="openForm(r)">编辑</button>
        <button class="btn warn" size="mini" @tap="doDel(r)">删除</button>
      </view>
    </view>
    <view v-if="!rows.length" class="empty">{{ loading ? '加载中…' : '暂无商品专属回复' }}</view>

    <view v-if="form.open" class="mask" @tap="form.open = false">
      <view class="sheet" @tap.stop>
        <view class="sheet-t">{{ editId ? '编辑回复 #' + editId : '新增商品专属回复' }}</view>
        <view class="fi"><text class="fk">商品ID</text><input class="finput" v-model="form.itemId" placeholder="必填" /></view>
        <view class="fi"><text class="fk">商品标题</text><input class="finput" v-model="form.itemTitle" placeholder="选填，仅展示用" /></view>
        <view class="fi"><text class="fk">触发场景</text><input class="finput" v-model="form.triggerScene" placeholder="如 AFTER_ORDER" /></view>
        <view class="fi"><text class="fk">回复内容</text><textarea class="ftext" v-model="form.replyContent" placeholder="买家消息命中时的回复" /></view>
        <view class="fi"><text class="fk">优先级</text><input class="finput" type="number" v-model="form.priority" placeholder="0" /></view>
        <view class="fi"><text class="fk">备注</text><input class="finput" v-model="form.remark" placeholder="选填" /></view>
        <view class="btns">
          <button class="btn" size="mini" @tap="form.open = false">取消</button>
          <button class="btn pri" size="mini" :loading="saving" @tap="submit">保存</button>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import {
  listAllItemReplies, createItemReply, updateItemReply,
  deleteItemReply, toggleItemReplyEnabled,
} from '@/api/bot'

const rows = ref<any[]>([])
const loading = ref(false)
const saving = ref(false)
const editId = ref<number | string | null>(null)
const form = reactive({ open: false, itemId: '', itemTitle: '', triggerScene: '', replyContent: '', priority: '0', remark: '' })

function toast(t: string, icon: any = 'none') { uni.showToast({ title: t, icon }) }

async function reload() {
  loading.value = true
  try {
    const r: any = await listAllItemReplies()
    rows.value = r?.data?.records || r?.data || (Array.isArray(r) ? r : [])
  } catch (e: any) { toast('读取失败：' + (e?.message || e)) }
  finally { loading.value = false }
}

function openForm(r: any) {
  if (r) {
    editId.value = r.id
    Object.assign(form, { open: true, itemId: String(r.itemId ?? ''), itemTitle: String(r.itemTitle ?? ''),
      triggerScene: String(r.triggerScene ?? ''), replyContent: String(r.replyContent ?? r.content ?? ''),
      priority: String(r.priority ?? '0'), remark: String(r.remark ?? '') })
  } else {
    editId.value = null
    Object.assign(form, { open: true, itemId: '', itemTitle: '', triggerScene: '', replyContent: '', priority: '0', remark: '' })
  }
}

async function submit() {
  if (!form.itemId) return toast('请填写商品ID')
  if (!form.replyContent) return toast('请填写回复内容')
  const body: any = {
    itemId: form.itemId, itemTitle: form.itemTitle || undefined,
    triggerScene: form.triggerScene || undefined, replyContent: form.replyContent,
    priority: form.priority === '' ? 0 : Number(form.priority),
    remark: form.remark || undefined, enabled: 1,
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

async function toggle(r: any) {
  const enabled = !r.enabled
  try {
    const res: any = await toggleItemReplyEnabled(r.id, enabled)
    if (res && res.success === false) return toast(res.message || '切换失败')
    r.enabled = enabled; toast(enabled ? '已启用' : '已停用', 'success')
  } catch (e: any) { toast('切换失败：' + (e?.message || e)) }
}

function doDel(r: any) {
  uni.showModal({ title: '确认删除', content: '删除回复 #' + r.id + '？', success: async (res) => {
    if (!res.confirm) return
    try { const out: any = await deleteItemReply(r.id); if (out && out.success === false) return toast(out.message || '删除失败'); toast('已删除', 'success'); reload() }
    catch (e: any) { toast('删除失败：' + (e?.message || e)) }
  } })
}

function back() { uni.navigateBack({ fail: () => uni.switchTab({ url: '/pages/profile/index' }) }) }

onMounted(reload)
</script>

<style scoped>
.page { min-height: 100vh; background: var(--bg-canvas, #f5f6f8); }
.nav { height: 88rpx; background: var(--bg-surface-1, #fff); display: flex; align-items: center; justify-content: space-between; padding: 0 24rpx; position: sticky; top: 0; z-index: 5; }
.nav-back { font-size: 48rpx; color: var(--el-text-color-secondary, #909399); width: 60rpx; }
.nav-title { font-size: 32rpx; font-weight: 700; flex: 1; text-align: center; }
.nav-add { font-size: 28rpx; color: var(--color-primary, #1890ff); font-weight: 600; width: 120rpx; text-align: right; }
.bar { display: flex; gap: 12rpx; padding: 16rpx 20rpx 0; }
.tip { font-size: 23rpx; color: var(--el-text-color-secondary, #909399); line-height: 1.7; padding: 12rpx 20rpx; }
.card { background: var(--bg-surface-1, #fff); border-radius: 16rpx; padding: 24rpx; margin: 0 20rpx 20rpx; border: 1rpx solid var(--border-hairline, #f0f0f0); }
.row { display: flex; justify-content: space-between; align-items: center; padding: 6rpx 0; font-size: 27rpx; }
.k { color: var(--el-text-color-secondary, #909399); }
.v { color: var(--text-1, #222); word-break: break-all; }
.v.ok { color: var(--color-success, #52c41a); }
.content { background: var(--bg-canvas, #f8f9fa); border-radius: 10rpx; padding: 16rpx; margin-top: 12rpx; font-size: 24rpx; color: var(--text-2, #555); line-height: 1.6; word-break: break-all; }
.btns { display: flex; flex-wrap: wrap; gap: 12rpx; align-items: center; margin-top: 16rpx; }
.btn { background: var(--bg-surface-2, #f2f3f5); color: var(--text-1, #333); border-radius: 10rpx; font-size: 25rpx; margin: 0; }
.btn.pri { background: var(--color-primary, #1890ff); color: #fff; }
.btn.warn { background: var(--color-danger, #f56c6c); color: #fff; }
.empty { text-align: center; color: var(--el-text-color-placeholder, #bbb); font-size: 26rpx; padding: 60rpx 0; }
.mask { position: fixed; inset: 0; background: rgba(0, 0, 0, .45); display: flex; align-items: flex-end; z-index: 20; }
.sheet { width: 100%; background: var(--bg-surface-1, #fff); border-radius: 20rpx 20rpx 0 0; padding: 24rpx; }
.sheet-t { font-size: 30rpx; font-weight: 600; color: var(--text-1, #222); margin-bottom: 12rpx; }
.fi { display: flex; align-items: center; justify-content: space-between; padding: 16rpx 0; border-bottom: 1rpx solid var(--border-hairline, #f2f2f2); font-size: 27rpx; }
.fk { color: var(--text-1, #333); font-size: 26rpx; }
.finput { flex: 1; text-align: right; font-size: 26rpx; color: var(--text-1, #222); }
.ftext { flex: 1; text-align: right; font-size: 24rpx; color: var(--text-1, #222); min-height: 80rpx; padding: 8rpx 0; }
</style>