<template>
  <view class="pg page">
    <view class="pg-header">
      <text class="ph-back" @tap="back">‹</text>
      <view class="ph-title-wrap"><text class="ph-title">评价模板</text></view>
      <button class="btn-primary btn-sm" size="mini" @tap="openForm(null)">＋ 新增</button>
    </view>
    <view class="pg-body">
      <button class="btn-ghost" size="mini" :loading="loading" @tap="reload">刷新</button>
      <view class="tip">用于订单评价时随机抽取回复，按分类 + 账号匹配，priority 越高越优先。</view>

      <view v-for="t in rows" :key="t.id" class="card-g card">
        <view class="row"><text class="k num">#{{ t.id }}</text>
          <view class="pill" :class="t.enabled ? 'pill-success' : 'pill-muted'"><text>{{ t.enabled ? '已启用' : '已停用' }}</text></view></view>
        <view class="row"><text class="k">名称</text><text class="v">{{ t.name || t.title || '-' }}</text></view>
        <view class="row"><text class="k">分类</text><text class="v">{{ t.category || 'POSITIVE' }}</text></view>
        <view class="row" v-if="t.useCount"><text class="k">使用次数</text><text class="v num">{{ t.useCount }}</text></view>
        <view class="row" v-if="t.priority != null"><text class="k">优先级</text><text class="v num">P{{ t.priority }}</text></view>
        <view class="content">{{ t.content || t.template || '-' }}</view>
        <view class="btns">
          <button class="btn-ghost" size="mini" @tap="toggle(t)">{{ t.enabled ? '停用' : '启用' }}</button>
          <button class="btn-ghost" size="mini" @tap="openForm(t)">编辑</button>
          <button class="btn-ghost btn-danger" size="mini" @tap="doDel(t)">删除</button>
        </view>
      </view>
      <view v-if="!rows.length" class="empty"><text class="empty-txt">{{ loading ? '加载中…' : '暂无评价模板' }}</text></view>

      <view v-if="form.open" class="mask" @tap="form.open = false">
        <view class="sheet" @tap.stop>
          <view class="sheet-t">{{ editId ? '编辑模板 #' + editId : '新增评价模板' }}</view>
          <view class="field"><text class="field-label">名称</text><input class="field-input" v-model="form.name" placeholder="选填" /></view>
          <view class="field"><text class="field-label">分类</text><input class="field-input" v-model="form.category" placeholder="POSITIVE / NEGATIVE" /></view>
          <view class="field"><text class="field-label">内容</text><textarea class="ftext" v-model="form.content" placeholder="评价正文，支持变量" /></view>
          <view class="field"><text class="field-label">优先级</text><input class="field-input" type="number" v-model="form.priority" placeholder="0" /></view>
          <view class="field"><text class="field-label">备注</text><input class="field-input" v-model="form.remark" placeholder="选填" /></view>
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

<style scoped lang="scss">
.page { min-height: 100vh; background: $canvas-soft; }
.ph-back { font-size: 48rpx; color: $ink-3; }
.tip { font-size: 23rpx; color: $ink-3; line-height: 1.7; margin: $s-md 0; }
.card { padding: $s-lg; }
.row { display: flex; justify-content: space-between; align-items: center; padding: 6rpx 0; font-size: 27rpx; }
.k { color: $ink-3; }
.v { color: $ink; word-break: break-all; }
.content { background: $canvas-soft; border-radius: $r-sm; padding: 16rpx; margin-top: 12rpx; font-size: 24rpx; color: $ink-3; line-height: 1.6; word-break: break-all; }
.btns { display: flex; flex-wrap: wrap; gap: $s-sm; align-items: center; margin-top: $s-md; }
.btn-sm { width: auto; padding: 12rpx 28rpx; font-size: 24rpx; margin: 0; }
.btn-ghost { margin: 0; }
.btn-danger { color: $danger; border-color: $danger-tint; background: $danger-tint; }
.btn-danger:active { opacity: .8; }
.ftext { width: 100%; min-height: 80rpx; padding: $s-md; background: $canvas; border: 1rpx solid $hairline-input; border-radius: $r-md; font-size: 24rpx; color: $ink; box-sizing: border-box; }
.empty { padding: 60rpx 0; }
.mask { position: fixed; inset: 0; background: rgba(0, 0, 0, .45); display: flex; align-items: flex-end; z-index: 20; }
.sheet { width: 100%; background: $canvas; border-radius: $r-xl $r-xl 0 0; padding: $s-lg; }
.sheet-t { font-size: 30rpx; font-weight: 600; color: $ink; margin-bottom: $s-sm; }
</style>