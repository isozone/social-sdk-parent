<template>
  <view class="page">
    <view class="btns">
      <button class="btn pri" size="mini" @tap="form.open = true">新增 Agent</button>
      <button class="btn" size="mini" :loading="loading" @tap="load">刷新</button>
    </view>
    <view class="tip">外部答复引擎（DIFY / FASTGPT / OPENAI / CUSTOM）。消息命中后按「账号 + 商品分组」解析配置。</view>
    <view v-for="a in list" :key="a.id" class="card">
      <view class="row"><text class="k">{{ a.name }}</text><text class="v ok">{{ a.enabled === false ? '已停用' : '已启用' }}</text></view>
      <view class="row"><text class="k">类型</text><text class="v">{{ a.provider || a.type || '-' }}</text></view>
      <view class="row"><text class="k">适用范围</text><text class="v">{{ a.accountId ? '账号 #' + a.accountId : '全局' }}{{ a.groupId ? ' / 分组 #' + a.groupId : '' }}</text></view>
      <view class="btns">
        <button class="btn" size="mini" @tap="doTest(a)">测试</button>
        <button class="btn warn" size="mini" @tap="doDel(a)">删除</button>
      </view>
    </view>
    <view v-if="!list.length" class="empty">{{ loading ? '加载中…' : '暂无 Agent 配置' }}</view>
    <view v-if="form.open" class="mask" @tap="form.open = false">
      <view class="sheet" @tap.stop>
        <view class="sheet-t">新增 Agent</view>
        <view class="fi"><text class="fk">名称</text><input class="finput" v-model="form.name" placeholder="主答复引擎" /></view>
        <view class="fi"><text class="fk">类型</text><input class="finput" v-model="form.provider" placeholder="DIFY" /></view>
        <view class="fi"><text class="fk">接口地址</text><input class="finput" v-model="form.baseUrl" placeholder="https://api.dify.ai/v1" /></view>
        <view class="fi"><text class="fk">密钥</text><input class="finput" password v-model="form.apiKey" /></view>
        <view class="fi"><text class="fk">账号ID</text><input class="finput" type="number" v-model="form.accountId" placeholder="留空为全局" /></view>
        <view class="fi"><text class="fk">分组ID</text><input class="finput" type="number" v-model="form.groupId" placeholder="留空为不限" /></view>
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
import { listAgents, createAgent, deleteAgent, testAgent } from '@/api/agent'

const list = ref<any[]>([])
const loading = ref(false)
const saving = ref(false)
const form = reactive({ open: false, name: '', provider: 'DIFY', baseUrl: '', apiKey: '', accountId: '', groupId: '' })

function toast(t: string, icon: any = 'none') { uni.showToast({ title: t, icon }) }

async function load() {
  loading.value = true
  try {
    const r: any = await listAgents()
    list.value = r?.data?.records || r?.data || []
  } catch (e: any) { toast('读取失败：' + (e?.message || e), 'error') }
  finally { loading.value = false }
}

async function submit() {
  if (!form.name || !form.baseUrl) return toast('名称与接口地址必填', 'error')
  const body: any = { name: form.name, provider: form.provider, baseUrl: form.baseUrl, apiKey: form.apiKey, enabled: true }
  if (form.accountId) body.accountId = Number(form.accountId)
  if (form.groupId) body.groupId = Number(form.groupId)
  saving.value = true
  try {
    const r: any = await createAgent(body)
    if (r && r.success === false) return toast(r.message || '保存失败', 'error')
    toast('已创建', 'success'); form.open = false; load()
  } catch (e: any) { toast('保存失败：' + (e?.message || e), 'error') }
  finally { saving.value = false }
}

function doDel(a: any) {
  uni.showModal({ title: '确认删除', content: '删除 Agent ' + a.name + '？', success: async (r) => {
    if (!r.confirm) return
    try { const res: any = await deleteAgent(a.id); if (res && res.success === false) return toast(res.message || '删除失败', 'error'); toast('已删除', 'success'); load() }
    catch (e: any) { toast('删除失败：' + (e?.message || e), 'error') }
  } })
}

async function doTest(a: any) {
  try {
    const r: any = await testAgent(a.id, '你好，这个商品还在吗')
    const out = r?.data?.answer || r?.data?.content || JSON.stringify(r?.data ?? r)
    uni.showModal({ title: '测试结果', content: String(out).slice(0, 300), showCancel: false })
  } catch (e: any) { toast('测试失败：' + (e?.message || e), 'error') }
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
