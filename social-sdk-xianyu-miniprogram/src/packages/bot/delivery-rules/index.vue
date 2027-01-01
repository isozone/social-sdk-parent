<template>
  <view class="pg page">
    <view class="pg-header">
      <text class="ph-back" @tap="back">‹</text>
      <view class="ph-title-wrap"><text class="ph-title">发货匹配规则</text></view>
      <button class="btn-primary btn-sm" size="mini" @tap="openForm(null)">＋ 新增</button>
    </view>
    <view class="pg-body">
      <button class="btn-ghost" size="mini" :loading="loading" @tap="reload">刷新</button>
      <view class="tip">命中「账号 + 商品 + 关键词」后按匹配模式发货，deliveryCount 为每次发货张数。</view>

      <view v-for="r in rules" :key="r.id" class="card-g card">
        <view class="row"><text class="k num">#{{ r.id }}</text>
          <view class="pill" :class="r.enabled === 1 ? 'pill-success' : 'pill-muted'"><text>{{ r.enabled === 1 ? '已启用' : '已停用' }}</text></view>
        </view>
        <view class="row"><text class="k">账号</text><text class="v">{{ r.accountId ? '#' + r.accountId : '全局' }}</text></view>
        <view class="row" v-if="r.itemId"><text class="k">商品ID</text><text class="v num">{{ r.itemId }}</text></view>
        <view class="row" v-if="r.keyword"><text class="k">关键词</text><text class="v">{{ r.keyword }}</text></view>
        <view class="row" v-if="r.matchMode"><text class="k">匹配</text><text class="v">{{ r.matchMode }}</text></view>
        <view class="row" v-if="r.cardId"><text class="k">卡券</text><text class="v num">#{{ r.cardId }}</text></view>
        <view class="row" v-if="r.deliveryCount != null"><text class="k">发货张数</text><text class="v num">{{ r.deliveryCount }}</text></view>
        <view class="row" v-if="r.priority != null"><text class="k">优先级</text><text class="v num">P{{ r.priority }}</text></view>
        <view class="row" v-if="r.hitCount"><text class="k">命中次数</text><text class="v num">{{ r.hitCount }}</text></view>
        <view class="btns">
          <button class="btn-ghost" size="mini" @tap="toggleOn(r)">{{ r.enabled === 1 ? '停用' : '启用' }}</button>
          <button class="btn-ghost" size="mini" @tap="openForm(r)">编辑</button>
          <button class="btn-ghost btn-danger" size="mini" @tap="doDel(r)">删除</button>
        </view>
      </view>
      <view v-if="!rules.length" class="empty"><text class="empty-txt">{{ loading ? '加载中…' : '暂无发货匹配规则' }}</text></view>

      <view v-if="form.open" class="mask" @tap="form.open = false">
        <view class="sheet" @tap.stop>
          <view class="sheet-t">{{ editId ? '编辑规则 #' + editId : '新增发货匹配规则' }}</view>
          <view class="field"><text class="field-label">账号ID</text><input class="field-input" type="number" v-model="form.accountId" placeholder="留空为全局" /></view>
          <view class="field"><text class="field-label">商品ID</text><input class="field-input" type="number" v-model="form.itemId" placeholder="留空为不限" /></view>
          <view class="field"><text class="field-label">关键词</text><input class="field-input" v-model="form.keyword" placeholder="留空为不限" /></view>
          <view class="field"><text class="field-label">匹配模式</text><input class="field-input" v-model="form.matchMode" placeholder="CONTAINS" /></view>
          <view class="field"><text class="field-label">卡券ID</text><input class="field-input" type="number" v-model="form.cardId" placeholder="留空为不限" /></view>
          <view class="field"><text class="field-label">发货张数</text><input class="field-input" type="number" v-model="form.deliveryCount" placeholder="1" /></view>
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
import { ref, reactive } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import {
  listAllDeliveryRules, createDeliveryRule, updateDeliveryRule, deleteDeliveryRule,
} from '@/api/bot'

const rules = ref<any[]>([])
const loading = ref(false)
const saving = ref(false)
const editId = ref<number | string | null>(null)

const form = reactive({
  open: false, accountId: '', itemId: '', keyword: '', matchMode: '',
  cardId: '', deliveryCount: '1', priority: '0', remark: '',
})

function toast(t: string, icon: any = 'none') { uni.showToast({ title: t, icon }) }

async function reload() {
  loading.value = true
  try {
    const r: any = await listAllDeliveryRules()
    rules.value = r?.data?.records || r?.data || (Array.isArray(r) ? r : [])
  } catch (e: any) { toast('读取失败：' + (e?.message || e)) }
  finally { loading.value = false }
}

function openForm(r: any) {
  if (r) {
    editId.value = r.id
    Object.assign(form, {
      open: true, accountId: String(r.accountId ?? ''), itemId: String(r.itemId ?? ''), keyword: String(r.keyword ?? ''),
      matchMode: String(r.matchMode ?? '') || 'CONTAINS', cardId: String(r.cardId ?? ''),
      deliveryCount: String(r.deliveryCount ?? '1'), priority: String(r.priority ?? '0'),
      remark: String(r.remark ?? ''),
    })
  } else {
    editId.value = null
    Object.assign(form, { open: true, accountId: '', itemId: '', keyword: '', matchMode: 'CONTAINS', cardId: '', deliveryCount: '1', priority: '100', remark: '' })
  }
}

function numOrUndef(v: string) { if (v === '') return undefined; return Number(v) }

async function submit() {
  const body: any = {
    accountId: form.accountId ? Number(form.accountId) : undefined,
    itemId: form.itemId ? Number(form.itemId) : undefined,
    keyword: form.keyword || undefined,
    matchMode: form.matchMode || 'CONTAINS', remark: form.remark || undefined,
    cardId: numOrUndef(form.cardId), deliveryCount: numOrUndef(form.deliveryCount) ?? 1,
    priority: numOrUndef(form.priority) ?? 100, enabled: editId.value != null ? rules.find(x => x.id === editId.value)?.enabled ?? 1 : 1,
  }
  saving.value = true
  try {
    if (editId.value != null) {
      const r: any = await updateDeliveryRule(editId.value, body)
      if (r && r.success === false) return toast(r.message || '保存失败')
      toast('已更新', 'success')
    } else {
      const r: any = await createDeliveryRule(body)
      if (r && r.success === false) return toast(r.message || '保存失败')
      toast('已创建', 'success')
    }
    form.open = false; await reload()
  } catch (e: any) { toast('保存失败：' + (e?.message || e)) }
  finally { saving.value = false }
}

async function toggleOn(r: any) {
  const enabled = r.enabled === 1 ? 0 : 1
  try {
    const res: any = await updateDeliveryRule(r.id, { enabled })
    if (res && res.success === false) return toast(res.message || '切换失败')
    r.enabled = enabled; toast(enabled === 1 ? '已启用' : '已停用', 'success')
  } catch (e: any) { toast('切换失败：' + (e?.message || e)) }
}

function doDel(r: any) {
  uni.showModal({ title: '确认删除', content: '删除规则 #' + r.id + '？', success: async (res) => {
    if (!res.confirm) return
    try { const out: any = await deleteDeliveryRule(r.id); if (out && out.success === false) return toast(out.message || '删除失败'); toast('已删除', 'success'); reload() }
    catch (e: any) { toast('删除失败：' + (e?.message || e)) }
  } })
}

function back() {
  uni.navigateBack({ fail: () => uni.switchTab({ url: '/pages/profile/index' }) })
}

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
.btns { display: flex; flex-wrap: wrap; gap: $s-sm; align-items: center; margin-top: $s-md; }
.btn-sm { width: auto; padding: 12rpx 28rpx; font-size: 24rpx; margin: 0; }
.btn-ghost { margin: 0; }
.btn-danger { color: $danger; border-color: $danger-tint; background: $danger-tint; }
.btn-danger:active { opacity: .8; }
.empty { padding: 60rpx 0; }
.mask { position: fixed; inset: 0; background: rgba(0, 0, 0, .45); display: flex; align-items: flex-end; z-index: 20; }
.sheet { width: 100%; background: $canvas; border-radius: $r-xl $r-xl 0 0; padding: $s-lg; }
.sheet-t { font-size: 30rpx; font-weight: 600; color: $ink; margin-bottom: $s-sm; }
</style>