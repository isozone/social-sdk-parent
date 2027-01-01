<template>
  <view class="pg">
    <view class="pg-header">
      <text class="ph-title">商品分组</text>
      <view class="ph-spacer"></view>
    </view>

    <scroll-view scroll-y class="pg-body">
      <view class="btns">
        <button class="btn-primary" size="mini" @tap="form.open = true">新增分组</button>
        <button class="btn-ghost" size="mini" :loading="loading" @tap="load">刷新</button>
      </view>
      <view class="tip">分组承载规则 / AI / Agent 等分组级配置；消息链路按「商品 → 分组」解析。</view>

      <view v-for="g in list" :key="g.id" class="card-g">
        <view class="row"><text class="k">{{ g.name }}</text><text class="v">#{{ g.id }}</text></view>
        <view class="row"><text class="k">归属</text><text class="v">{{ g.accountId ? '账号 #' + g.accountId : '全局' }}</text></view>
        <view class="row"><text class="k">备注</text><text class="v">{{ g.remark || g.description || '-' }}</text></view>
        <view class="btns">
          <button class="btn-ghost" size="mini" @tap="openAssign(g)">分配商品</button>
          <button class="btn-danger-ghost" size="mini" @tap="doDel(g)">删除</button>
        </view>
      </view>

      <view v-if="!list.length" class="empty">
        <text class="empty-txt">{{ loading ? '加载中…' : '暂无分组' }}</text>
      </view>

      <view v-if="form.open" class="mask" @tap="form.open = false">
        <view class="sheet" @tap.stop>
          <view class="sheet-t">新增分组</view>
          <view class="fi"><text class="fk">名称</text><input class="finput" v-model="form.name" placeholder="如：高客单价" /></view>
          <view class="fi"><text class="fk">账号ID</text><input class="finput" type="number" v-model="form.accountId" placeholder="留空为全局" /></view>
          <view class="fi"><text class="fk">备注</text><input class="finput" v-model="form.remark" /></view>
          <view class="btns"><button class="btn-ghost" size="mini" @tap="form.open = false">取消</button><button class="btn-primary" size="mini" :loading="saving" @tap="submit">保存</button></view>
        </view>
      </view>

      <view v-if="form.assignOpen" class="mask" @tap="form.assignOpen = false">
        <view class="sheet" @tap.stop>
          <view class="sheet-t">分配商品到 #{{ form.assignId }}</view>
          <view class="fi"><text class="fk">商品ID</text><input class="finput" type="number" v-model="form.itemId" /></view>
          <view class="fi"><text class="fk">商品编号</text><input class="finput" v-model="form.bizItemId" placeholder="或填平台编号" /></view>
          <view class="btns"><button class="btn-ghost" size="mini" @tap="form.assignOpen = false">取消</button><button class="btn-primary" size="mini" :loading="saving" @tap="submitAssign">确定</button></view>
        </view>
      </view>
    </scroll-view>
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
  // 后端 /assign 期望 { groupId, productIds: number[] }（groupId 为空=移出分组）
  if (!form.itemId && !form.bizItemId) return toast('填商品ID或编号', 'error')
  const ids: number[] = []
  if (form.itemId) { try { ids.push(Number(form.itemId)) } catch {} }
  const biz = String(form.bizItemId || '')
  if (!form.itemId && biz) return toast('批量分组暂只支持商品ID，请填商品ID', 'error')
  const body: any = { groupId: form.assignId ? Number(form.assignId) : null, productIds: ids }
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

<style scoped lang="scss">
.pg .ph-title { font-size: 32rpx; font-weight: 700; color: $ink; }
.pg .ph-spacer { flex: 1; }

.btns { display: flex; flex-wrap: wrap; gap: 12rpx; margin-bottom: 16rpx; align-items: center; }
.btns .btn-primary { flex: 1; }
.btns .btn-ghost { flex: 1; justify-content: center; padding: 18rpx; }
.btn-danger-ghost { display: inline-flex; align-items: center; justify-content: center; padding: 18rpx; border-radius: $r-pill; font-size: 24rpx; color: $danger; background: $canvas; border: 1rpx solid $danger-tint; flex: 1; }
.btn-danger-ghost:active { background: $danger-tint; }

.tip { font-size: 22rpx; color: $ink-3; line-height: 1.7; margin-bottom: 16rpx; }

.row { display: flex; justify-content: space-between; align-items: center; padding: 8rpx 0; font-size: 27rpx; }
.row .k { color: $ink-3; }
.row .v { color: $ink; word-break: break-all; }

.mask { position: fixed; inset: 0; background: rgba(13,37,61,.45); display: flex; align-items: flex-end; z-index: 40; }
.sheet { width: 100%; background: $canvas; border-radius: $r-lg $r-lg 0 0; padding: 24rpx; box-shadow: $shadow-md; }
.sheet-t { font-size: 30rpx; font-weight: 600; color: $ink; margin-bottom: 12rpx; }
.fi { display: flex; align-items: center; justify-content: space-between; padding: 16rpx 0; border-bottom: 1rpx solid $hairline; font-size: 27rpx; }
.fk { color: $ink-2; font-size: 26rpx; }
.finput { flex: 1; text-align: right; font-size: 26rpx; color: $ink; }
.sheet .btns { margin-top: 24rpx; margin-bottom: 0; }
</style>
