<template>
  <view class="page">
    <view class="btns">
      <button class="btn pri" size="mini" @tap="form.open = true">新增分组</button>
      <button class="btn" size="mini" :loading="loading" @tap="load">刷新</button>
    </view>
    <view class="tip">分组承载规则 / AI / Agent 等分组级配置；消息链路按「商品 → 分组」解析。</view>
    <view v-for="g in list" :key="g.id" class="card">
      <view class="row"><text class="k">{{ g.name }}</text><text class="v">#{{ g.id }}</text></view>
      <view class="row"><text class="k">归属</text><text class="v">{{ g.accountId ? '账号 #' + g.accountId : '全局' }}</text></view>
      <view class="row"><text class="k">备注</text><text class="v">{{ g.remark || g.description || '-' }}</text></view>
      <view class="btns">
        <button class="btn" size="mini" @tap="openAssign(g)">分配商品</button>
        <button class="btn warn" size="mini" @tap="doDel(g)">删除</button>
      </view>
    </view>
    <view v-if="!list.length" class="empty">{{ loading ? '加载中…' : '暂无分组' }}</view>
    <view v-if="form.open" class="mask" @tap="form.open = false">
      <view class="sheet" @tap.stop>
        <view class="sheet-t">新增分组</view>
        <view class="fi"><text class="fk">名称</text><input class="finput" v-model="form.name" placeholder="如：高客单价" /></view>
        <view class="fi"><text class="fk">账号ID</text><input class="finput" type="number" v-model="form.accountId" placeholder="留空为全局" /></view>
        <view class="fi"><text class="fk">备注</text><input class="finput" v-model="form.remark" /></view>
        <view class="btns"><button class="btn" size="mini" @tap="form.open = false">取消</button><button class="btn pri" size="mini" :loading="saving" @tap="submit">保存</button></view>
      </view>
    </view>
    <view v-if="form.assignOpen" class="mask" @tap="form.assignOpen = false">
      <view class="sheet" @tap.stop>
        <view class="sheet-t">分配商品到 #{{ form.assignId }}</view>
        <view class="fi"><text class="fk">商品ID</text><input class="finput" type="number" v-model="form.itemId" /></view>
        <view class="fi"><text class="fk">商品编号</text><input class="finput" v-model="form.bizItemId" placeholder="或填平台编号" /></view>
        <view class="btns"><button class="btn" size="mini" @tap="form.assignOpen = false">取消</button><button class="btn pri" size="mini" :loading="saving" @tap="submitAssign">确定</button></view>
      </view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref, reactive } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { listGroups, createGroup, deleteGroup, assignGroup } from '@/api/productGroup'

const list = ref<any[]>([])
const loading = ref(false)
const saving = ref(false)
const form = reactive({ open: false, assignOpen: false, assignId: null as any, name: '', accountId: '', remark: '', itemId: '', bizItemId: '' })

function toast(t: string, icon: any = 'none') { uni.showToast({ title: t, icon }) }

async function load() {
  loading.value = true
  try { const r: any = await listGroups(); list.value = r?.data?.records || r?.data || [] }
  catch (e: any) { toast('读取失败：' + (e?.message || e), 'error') }
  finally { loading.value = false }
}

async function submit() {
  if (!form.name) return toast('请填写分组名称', 'error')
  const body: any = { name: form.name }
  if (form.accountId) body.accountId = Number(form.accountId)
  if (form.remark) body.remark = form.remark
  saving.value = true
  try {
    const r: any = await createGroup(body)
    if (r && r.success === false) return toast(r.message || '保存失败', 'error')
    toast('已创建', 'success'); form.open = false; load()
  } catch (e: any) { toast('保存失败：' + (e?.message || e), 'error') }
  finally { saving.value = false }
}

function openAssign(g: any) { form.assignId = g.id; form.assignOpen = true }

async function submitAssign() {
  if (!form.itemId && !form.bizItemId) return toast('填商品ID或编号', 'error')
  const body: any = { groupId: form.assignId }
  if (form.itemId) body.itemId = Number(form.itemId)
  if (form.bizItemId) body.bizItemId = form.bizItemId
  saving.value = true
  try {
    const r: any = await assignGroup(body)
    if (r && r.success === false) return toast(r.message || '分配失败', 'error')
    toast('已分配', 'success'); form.assignOpen = false
  } catch (e: any) { toast('分配失败：' + (e?.message || e), 'error') }
  finally { saving.value = false }
}

function doDel(g: any) {
  uni.showModal({ title: '确认删除', content: '删除分组 ' + g.name + '？关联商品会解除分组。', success: async (r) => {
    if (!r.confirm) return
    try { const res: any = await deleteGroup(g.id); if (res && res.success === false) return toast(res.message || '删除失败', 'error'); toast('已删除', 'success'); load() }
    catch (e: any) { toast('删除失败：' + (e?.message || e), 'error') }
  } })
}

onLoad(load)
</script>

<style scoped>
.page { min-height: 100vh; background: var(--bg-canvas, #f5f6f8); padding: 20rpx 20rpx 60rpx; }
.card { background: var(--bg-surface-1, #fff); border-radius: 16rpx; padding: 24rpx; margin-bottom: 20rpx; border: 1rpx solid var(--border-hairline, #f0f0f0); }
.row { display: flex; justify-content: space-between; align-items: center; padding: 8rpx 0; font-size: 27rpx; }
.k { color: var(--el-text-color-secondary, #909399); }
.v { color: var(--text-1, #222); word-break: break-all; }
.v.ok { color: var(--color-success, #52c41a); }
.btns { display: flex; flex-wrap: wrap; gap: 12rpx; margin-top: 14rpx; align-items: center; }
.btn { background: var(--bg-surface-2, #f2f3f5); color: var(--text-1, #333); border-radius: 10rpx; font-size: 25rpx; margin: 0; }
.btn.pri { background: var(--color-primary, #1890ff); color: #fff; }
.btn.warn { background: var(--color-danger, #f56c6c); color: #fff; }
.tip { font-size: 23rpx; color: var(--el-text-color-secondary, #909399); line-height: 1.7; }
.empty { text-align: center; color: var(--el-text-color-placeholder, #bbb); font-size: 26rpx; padding: 60rpx 0; }
.mask { position: fixed; inset: 0; background: rgba(0, 0, 0, .45); display: flex; align-items: flex-end; z-index: 20; }
.sheet { width: 100%; background: var(--bg-surface-1, #fff); border-radius: 20rpx 20rpx 0 0; padding: 24rpx; }
.sheet-t { font-size: 30rpx; font-weight: 600; color: var(--text-1, #222); margin-bottom: 12rpx; }
.fi { display: flex; align-items: center; justify-content: space-between; padding: 16rpx 0; border-bottom: 1rpx solid var(--border-hairline, #f2f2f2); font-size: 27rpx; }
.fk { color: var(--text-1, #333); font-size: 26rpx; }
.finput { flex: 1; text-align: right; font-size: 26rpx; color: var(--text-1, #222); }
</style>
