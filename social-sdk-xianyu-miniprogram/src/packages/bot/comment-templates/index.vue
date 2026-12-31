<template>
  <view class="page">
    <view class="nav">
      <text class="nav-back" @tap="back">‹</text>
      <text class="nav-title">评价模板</text>
      <text class="nav-add" @tap="openForm(null)">＋ 新增</text>
    </view>
    <view class="bar"><button class="btn" size="mini" :loading="loading" @tap="reload">刷新</button></view>
    <view class="tip">用于订单评价时随机抽取回复，按分类 + 账号匹配，priority 越高越优先。</view>

    <view v-for="t in rows" :key="t.id" class="card">
      <view class="row"><text class="k">#{{ t.id }}</text>
        <text :class="['v', t.enabled ? 'ok' : '']">{{ t.enabled ? '已启用' : '已停用' }}</text></view>
      <view class="row"><text class="k">名称</text><text class="v">{{ t.name || t.title || '-' }}</text></view>
      <view class="row"><text class="k">分类</text><text class="v">{{ t.category || 'POSITIVE' }}</text></view>
      <view class="row" v-if="t.useCount"><text class="k">使用次数</text><text class="v">{{ t.useCount }}</text></view>
      <view class="row" v-if="t.priority != null"><text class="k">优先级</text><text class="v">P{{ t.priority }}</text></view>
      <view class="content">{{ t.content || t.template || '-' }}</view>
      <view class="btns">
        <button class="btn" size="mini" @tap="toggle(t)">{{ t.enabled ? '停用' : '启用' }}</button>
        <button class="btn" size="mini" @tap="openForm(t)">编辑</button>
        <button class="btn warn" size="mini" @tap="doDel(t)">删除</button>
      </view>
    </view>
    <view v-if="!rows.length" class="empty">{{ loading ? '加载中…' : '暂无评价模板' }}</view>

    <view v-if="form.open" class="mask" @tap="form.open = false">
      <view class="sheet" @tap.stop>
        <view class="sheet-t">{{ editId ? '编辑模板 #' + editId : '新增评价模板' }}</view>
        <view class="fi"><text class="fk">名称</text><input class="finput" v-model="form.name" placeholder="选填" /></view>
        <view class="fi"><text class="fk">分类</text><input class="finput" v-model="form.category" placeholder="POSITIVE / NEGATIVE" /></view>
        <view class="fi"><text class="fk">内容</text><textarea class="ftext" v-model="form.content" placeholder="评价正文，支持变量" /></view>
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
  listAllCommentTemplates, createCommentTemplate, updateCommentTemplate,
  deleteCommentTemplate, toggleCommentTemplateEnabled,
} from '@/api/bot'

const rows = ref<any[]>([])
const loading = ref(false)
const saving = ref(false)
const editId = ref<number | string | null>(null)
const form = reactive({ open: false, name: '', category: '', content: '', priority: '0', remark: '' })

function toast(t: string, icon: any = 'none') { uni.showToast({ title: t, icon }) }

async function reload() {
  loading.value = true
  try {
    const r: any = await listAllCommentTemplates()
    rows.value = r?.data?.records || r?.data || (Array.isArray(r) ? r : [])
  } catch (e: any) { toast('读取失败：' + (e?.message || e)) }
  finally { loading.value = false }
}

function openForm(t: any) {
  if (t) {
    editId.value = t.id
    Object.assign(form, { open: true, name: String(t.name ?? ''), category: String(t.category ?? ''),
      content: String(t.content ?? ''), priority: String(t.priority ?? '0'), remark: String(t.remark ?? '') })
  } else {
    editId.value = null
    Object.assign(form, { open: true, name: '', category: '', content: '', priority: '0', remark: '' })
  }
}

async function submit() {
  const body: any = {
    name: form.name || undefined, category: form.category || undefined,
    content: form.content, priority: form.priority === '' ? 0 : Number(form.priority),
    remark: form.remark || undefined, enabled: 1,
  }
  saving.value = true
  try {
    if (editId.value != null) {
      const r: any = await updateCommentTemplate(editId.value, body)
      if (r && r.success === false) return toast(r.message || '保存失败')
      toast('已更新', 'success')
    } else {
      const r: any = await createCommentTemplate(body)
      if (r && r.success === false) return toast(r.message || '保存失败')
      toast('已创建', 'success')
    }
    form.open = false; await reload()
  } catch (e: any) { toast('保存失败：' + (e?.message || e)) }
  finally { saving.value = false }
}

async function toggle(t: any) {
  const enabled = !t.enabled
  try {
    const res: any = await toggleCommentTemplateEnabled(t.id, enabled)
    if (res && res.success === false) return toast(res.message || '切换失败')
    t.enabled = enabled; toast(enabled ? '已启用' : '已停用', 'success')
  } catch (e: any) { toast('切换失败：' + (e?.message || e)) }
}

function doDel(t: any) {
  uni.showModal({ title: '确认删除', content: '删除模板 #' + t.id + '？', success: async (res) => {
    if (!res.confirm) return
    try { const out: any = await deleteCommentTemplate(t.id); if (out && out.success === false) return toast(out.message || '删除失败'); toast('已删除', 'success'); reload() }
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