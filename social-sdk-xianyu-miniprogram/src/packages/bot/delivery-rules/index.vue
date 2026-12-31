<template>
  <view class="page">
    <view class="nav">
      <text class="nav-back" @tap="back">‹</text>
      <text class="nav-title">发货匹配规则</text>
      <text class="nav-add" @tap="openForm(null)">＋ 新增</text>
    </view>

    <view class="bar">
      <button class="btn" size="mini" :loading="loading" @tap="reload">刷新</button>
    </view>

    <view class="tip">命中「账号 + 商品 + 关键词」后按匹配模式发货，deliveryCount 为每次发货张数。</view>

    <view v-for="r in rules" :key="r.id" class="card">
      <view class="row"><text class="k">#{{ r.id }}</text>
        <text :class="['v', r.enabled === 1 ? 'ok' : '']">{{ r.enabled === 1 ? '已启用' : '已停用' }}</text>
      </view>
      <view class="row"><text class="k">账号</text><text class="v">{{ r.accountId ? '#' + r.accountId : '全局' }}</text></view>
      <view class="row" v-if="r.itemId"><text class="k">商品ID</text><text class="v">{{ r.itemId }}</text></view>
      <view class="row" v-if="r.keyword"><text class="k">关键词</text><text class="v">{{ r.keyword }}</text></view>
      <view class="row" v-if="r.matchMode"><text class="k">匹配</text><text class="v">{{ r.matchMode }}</text></view>
      <view class="row" v-if="r.cardId"><text class="k">卡券</text><text class="v">#{{ r.cardId }}</text></view>
      <view class="row" v-if="r.deliveryCount != null"><text class="k">发货张数</text><text class="v">{{ r.deliveryCount }}</text></view>
      <view class="row" v-if="r.priority != null"><text class="k">优先级</text><text class="v">P{{ r.priority }}</text></view>
      <view class="row" v-if="r.hitCount"><text class="k">命中次数</text><text class="v">{{ r.hitCount }}</text></view>
      <view class="btns" style="margin-top:12rpx">
        <button class="btn" size="mini" @tap="toggleOn(r)">{{ r.enabled === 1 ? '停用' : '启用' }}</button>
        <button class="btn" size="mini" @tap="openForm(r)">编辑</button>
        <button class="btn warn" size="mini" @tap="doDel(r)">删除</button>
      </view>
    </view>
    <view v-if="!rules.length" class="empty">{{ loading ? '加载中…' : '暂无发货匹配规则' }}</view>

    <view v-if="form.open" class="mask" @tap="form.open = false">
      <view class="sheet" @tap.stop>
        <view class="sheet-t">{{ editId ? '编辑规则 #' + editId : '新增发货匹配规则' }}</view>
        <view class="fi"><text class="fk">商品ID</text><input class="finput" v-model="form.itemId" placeholder="留空为全局" /></view>
        <view class="fi"><text class="fk">关键词</text><input class="finput" v-model="form.keyword" placeholder="留空为不限" /></view>
        <view class="fi"><text class="fk">匹配模式</text><input class="finput" v-model="form.matchMode" placeholder="CONTAINS" /></view>
        <view class="fi"><text class="fk">卡券ID</text><input class="finput" type="number" v-model="form.cardId" placeholder="留空为不限" /></view>
        <view class="fi"><text class="fk">发货张数</text><input class="finput" type="number" v-model="form.deliveryCount" placeholder="1" /></view>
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
  open: false, itemId: '', keyword: '', matchMode: '',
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
      open: true, itemId: String(r.itemId ?? ''), keyword: String(r.keyword ?? ''),
      matchMode: String(r.matchMode ?? ''), cardId: String(r.cardId ?? ''),
      deliveryCount: String(r.deliveryCount ?? '1'), priority: String(r.priority ?? '0'),
      remark: String(r.remark ?? ''),
    })
  } else {
    editId.value = null
    Object.assign(form, { open: true, itemId: '', keyword: '', matchMode: '', cardId: '', deliveryCount: '1', priority: '0', remark: '' })
  }
}

function numOrUndef(v: string) { return v === '' ? undefined : Number(v) }

async function submit() {
  const body: any = {
    itemId: form.itemId || undefined, keyword: form.keyword || undefined,
    matchMode: form.matchMode || undefined, remark: form.remark || undefined,
    cardId: numOrUndef(form.cardId), deliveryCount: numOrUndef(form.deliveryCount) ?? 1,
    priority: numOrUndef(form.priority) ?? 0, enabled: 1,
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

<style scoped>
.page { min-height: 100vh; background: var(--bg-canvas, #f5f6f8); }
.nav { height: 88rpx; background: var(--bg-surface-1, #fff); display: flex; align-items: center; justify-content: space-between; padding: 0 24rpx; position: sticky; top: 0; z-index: 5; }
.nav-back { font-size: 48rpx; color: var(--el-text-color-secondary, #909399); width: 60rpx; }
.nav-title { font-size: 32rpx; font-weight: 700; flex: 1; text-align: center; }
.nav-add { font-size: 28rpx; color: var(--color-primary, #1890ff); font-weight: 600; width: 120rpx; text-align: right; }
.bar { display: flex; gap: 12rpx; padding: 16rpx 20rpx 0; }
.tip { font-size: 23rpx; color: var(--el-text-color-secondary, #909399); line-height: 1.7; padding: 12rpx 20rpx; }
.card { background: var(--bg-surface-1, #fff); border-radius: 16rpx; padding: 24rpx; margin: 0 20rpx 20rpx; border: 1rpx solid var(--border-hairline, #f0f0f0); }
.row { display: flex; justify-content: space-between; align-items: center; padding: 8rpx 0; font-size: 27rpx; }
.k { color: var(--el-text-color-secondary, #909399); }
.v { color: var(--text-1, #222); word-break: break-all; }
.v.ok { color: var(--color-success, #52c41a); }
.btns { display: flex; flex-wrap: wrap; gap: 12rpx; align-items: center; }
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
</style>