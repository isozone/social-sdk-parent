<template>
  <view class="pg page">
    <view class="pg-header">
      <view class="ph-title-wrap"><text class="ph-title">Agent 配置</text></view>
      <text class="sec-action" @tap="load">刷新</text>
      <button class="btn-primary btn-sm" size="mini" @tap="form.open = true">＋ 新增</button>
    </view>
    <view class="pg-body">
      <view class="tip">外部答复引擎（DIFY / FASTGPT / OPENAI / CUSTOM）。消息命中后按「账号 + 商品分组」解析配置。</view>
      <view v-for="a in list" :key="a.id" class="card-g card">
        <view class="row"><text class="k">{{ a.name }}</text><view class="pill" :class="a.enabled === false ? 'pill-muted' : 'pill-success'"><text>{{ a.enabled === false ? '已停用' : '已启用' }}</text></view></view>
        <view class="row"><text class="k">类型</text><text class="v">{{ a.protocol || a.type || '-' }}</text></view>
        <view class="row"><text class="k">适用范围</text><text class="v">{{ a.accountId ? '账号 #' + a.accountId : '全局' }}{{ a.groupId ? ' / 分组 #' + a.groupId : '' }}</text></view>
        <view class="btns">
          <button class="btn-ghost" size="mini" @tap="doTest(a)">测试</button>
          <button class="btn-ghost btn-danger" size="mini" @tap="doDel(a)">删除</button>
        </view>
      </view>
      <view v-if="!list.length" class="empty"><text class="empty-txt">{{ loading ? '加载中…' : '暂无 Agent 配置' }}</text></view>

      <view v-if="form.open" class="mask" @tap="form.open = false">
        <view class="sheet" @tap.stop>
          <view class="sheet-t">新增 Agent</view>
          <view class="field"><text class="field-label">名称</text><input class="field-input" v-model="form.name" placeholder="主答复引擎" /></view>
          <view class="field"><text class="field-label">类型</text><input class="field-input" v-model="form.protocol" placeholder="DIFY / FASTGPT / OPENAI / CUSTOM" /></view>
          <view class="field"><text class="field-label">接口地址</text><input class="field-input" v-model="form.baseUrl" placeholder="https://api.dify.ai/v1" /></view>
          <view class="field"><text class="field-label">密钥</text><input class="field-input" password v-model="form.apiKey" /></view>
          <view class="field"><text class="field-label">账号ID</text><input class="field-input" type="number" v-model="form.accountId" placeholder="留空为全局" /></view>
          <view class="field"><text class="field-label">分组ID</text><input class="field-input" type="number" v-model="form.groupId" placeholder="留空为不限" /></view>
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
import { listAgents, createAgent, deleteAgent, testAgent } from '@/api/agent'

const list = ref<any[]>([])
const loading = ref(false)
const saving = ref(false)
const form = reactive({ open: false, name: '', protocol: 'DIFY', baseUrl: '', apiKey: '', accountId: '', groupId: '' })

function toast(t: string, icon: any = 'none') { uni.showToast({ title: t, icon }) }

async function load() {
  loading.value = true
  try {
    const r: any = await listAgents()
    list.value = Array.isArray(r) ? r : (r?.data?.records || r?.data || [])
  } catch (e: any) { toast('读取失败：' + (e?.message || e), 'error') }
  finally { loading.value = false }
}

async function submit() {
  if (!form.name || !form.baseUrl) return toast('名称与接口地址必填', 'error')
  const body: any = { name: form.name, protocol: form.protocol, baseUrl: form.baseUrl, apiKey: form.apiKey, enabled: true }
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

<style scoped lang="scss">
.page { min-height: 100vh; background: $canvas-soft; }
.tip { font-size: 23rpx; color: $ink-3; line-height: 1.7; margin-bottom: $s-lg; }
.card { padding: $s-lg; }
.row { display: flex; justify-content: space-between; align-items: center; padding: 8rpx 0; font-size: 27rpx; }
.k { color: $ink-3; }
.v { color: $ink; word-break: break-all; }
.btns { display: flex; flex-wrap: wrap; gap: $s-sm; margin-top: 14rpx; align-items: center; }
.btn-sm { width: auto; padding: 12rpx 28rpx; font-size: 24rpx; margin: 0; }
.btn-danger { color: $danger; border-color: $danger-tint; background: $danger-tint; }
.btn-danger:active { opacity: .8; }
.btn-ghost { margin: 0; }
.empty { padding: 60rpx 0; }
.mask { position: fixed; inset: 0; background: rgba(0, 0, 0, .45); display: flex; align-items: flex-end; z-index: 20; }
.sheet { width: 100%; background: $canvas; border-radius: $r-xl $r-xl 0 0; padding: $s-lg; }
.sheet-t { font-size: 30rpx; font-weight: 600; color: $ink; margin-bottom: $s-sm; }
</style>