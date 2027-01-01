<template>
  <view class="pg">
    <view class="pg-header">
      <text class="ph-title">智能体</text>
      <view class="ph-spacer"></view>
      <button class="btn-ghost" size="mini" @tap="load(true)">刷新</button>
    </view>
    <scroll-view class="pg-body" :scroll-y="true">
      <view v-if="loading && !list.length" class="empty"><text class="empty-txt">加载中…</text></view>
      <view v-else-if="!list.length" class="empty"><text class="empty-ico">🤖</text><text class="empty-txt">暂无智能体</text></view>
      <view v-for="a in list" :key="a.id" class="card-g">
        <view class="agent-head">
          <text class="agent-name">{{ a.name }}</text>
          <text class="pill" :class="a.enabled === false ? 'pill-muted' : 'pill-success'">{{ a.enabled === false ? '停用' : '启用' }}</text>
        </view>
        <view class="agent-desc" v-if="a.remark">{{ a.remark }}</view>
        <view class="agent-meta">{{ a.protocol || 'HTTP' }} · {{ a.appId || a.baseUrl || '未配置' }}</view>
        <view class="btns"><button class="btn-secondary" size="mini" @tap="edit(a)">编辑</button><button class="btn-ghost" size="mini" @tap="doDelete(a)">删除</button></view>
      </view>
      <view class="hint" v-if="list.length">共 {{ list.length }} 个</view>
      <view class="fab" @tap="edit(null)">＋</view>
    </scroll-view>
  </view>
</template>
<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { listAgents, deleteAgent } from '@/api/agent'

const list = ref<any[]>([])
const loading = ref(false)

async function load(force: boolean) {
  loading.value = true
  try {
    const r: any = await listAgents()
    list.value = Array.isArray(r) ? r : (r?.records || [])
  } catch (e: any) {
    uni.showToast({ title: e?.message || '读取失败', icon: 'none' })
  } finally { loading.value = false }
}

function edit(a: any) {
  uni.navigateTo({ url: a ? `/packages/agents/edit/index?id=${a.id}` : '/packages/agents/edit/index' })
}
function doDelete(a: any) {
  uni.showModal({
    title: '确认删除', content: `确定删除智能体 ${a.name}？`,
    success: async res => {
      if (!res.confirm) return
      try { await deleteAgent(a.id); uni.showToast({ title: '已删除', icon: 'success' }); load(false) }
      catch (e: any) { uni.showToast({ title: e?.message || '删除失败', icon: 'none' }) }
    }
  })
}

onLoad(() => load(false))
</script>
<style scoped lang="scss">
.pg .ph-title { font-size: 32rpx; font-weight: 700; color: $ink; }
.pg .ph-spacer { flex: 1; }
.pg-body { flex: 1; padding: 24rpx; padding-bottom: 120rpx; }

.agent-head { display: flex; align-items: center; justify-content: space-between; gap: 12rpx; }
.agent-name { font-size: 30rpx; font-weight: 700; color: $ink; }
.agent-desc { font-size: 24rpx; color: $ink-2; line-height: 1.5; margin-top: 12rpx; }
.agent-meta { font-size: 22rpx; color: $ink-3; margin-top: 12rpx; }
.btns { display: flex; gap: 12rpx; margin-top: 20rpx; }
.btns .btn-secondary { flex: 1; }
.btns .btn-ghost { flex: 1; }
.hint { text-align: center; font-size: 22rpx; color: $ink-4; margin-top: 24rpx; }

.fab { position: fixed; right: 32rpx; bottom: 48rpx; width: 96rpx; height: 96rpx; border-radius: 50%; background: $primary; color: $on-primary; font-size: 56rpx; display: flex; align-items: center; justify-content: center; box-shadow: $shadow-primary; z-index: 5; }
</style>