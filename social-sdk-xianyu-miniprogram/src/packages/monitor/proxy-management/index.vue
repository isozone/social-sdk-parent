<template>
  <view class="page">
    <view class="seg">
      <view v-for="t in TABS" :key="t.k" :class="['seg-i', cur === t.k ? 'on' : '']" @tap="switchTab(t.k)">{{ t.n }}</view>
    </view>

    <!-- 状态 -->
    <view v-if="cur === 'status'" class="body">
      <view class="grid">
        <view class="cell"><text class="cv">{{ st.metrics?.bindings ?? 0 }}</text><text class="ck">绑定账号</text></view>
        <view class="cell"><text class="cv">{{ st.metrics?.providers ?? cfgs.length }}</text><text class="ck">已配厂商</text></view>
        <view class="cell"><text class="cv">{{ st.metrics?.alive ?? '-' }}</text><text class="ck">可用代理</text></view>
        <view class="cell"><text class="cv">{{ st.metrics?.poolSize ?? '-' }}</text><text class="ck">池内数量</text></view>
      </view>
      <view class="btns">
        <button class="btn" size="mini" :loading="busy" @tap="loadAll">刷新</button>
        <button class="btn" size="mini" :loading="busy" @tap="doHealth">健康检查</button>
        <button class="btn pri" size="mini" :loading="busy" @tap="doReload">重载配置</button>
      </view>
      <view class="card">
        <view class="row" v-for="(v, k) in stSummary" :key="k"><text class="k">{{ k }}</text><text class="v">{{ v }}</text></view>
        <view v-if="!stSummary.length" class="tip">后端未返回可展示的状态字段</view>
      </view>
    </view>

    <!-- 厂商配置：字段按后端实际返回的 key 动态渲染，不复制 PC 的硬编码清单 -->
    <view v-if="cur === 'provider'" class="body">
      <view class="btns">
        <picker :range="PROVIDERS" @change="onPick"><button class="btn pri" size="mini">+ 配置厂商</button></picker>
        <button class="btn" size="mini" @tap="loadAll">刷新</button>
      </view>
      <view class="tip">可选厂商：{{ PROVIDERS.join(' / ') }}。字段名与后端保持一致；新增厂商请确认其字段后再填。</view>

      <view v-for="c in cfgs" :key="c.providerType" class="card">
        <view class="row"><text class="k">{{ c.providerType }}</text><text class="v">{{ Object.keys(c.config || {}).length }} 个字段</text></view>
        <view class="fi" v-for="(v, k) in c.config" :key="k">
          <text class="fk">{{ k }}</text>
          <input class="finput" :password="isSecret(String(k))" :value="String(v ?? '')" @input="(e:any) => (c.config[k] = e.detail.value)" />
        </view>
        <view class="btns">
          <button class="btn pri" size="mini" :loading="busy" @tap="save(c)">保存</button>
          <button class="btn warn" size="mini" @tap="del(c)">删除</button>
        </view>
      </view>
      <view v-if="!cfgs.length" class="empty">暂无厂商配置</view>

      <view v-if="addOpen" class="mask" @tap="addOpen = false">
        <view class="sheet" @tap.stop>
          <view class="sheet-t">新增 {{ picking }}</view>
          <view class="fi" v-for="(row, i) in newRows" :key="i">
            <input class="fk2" :value="row.k" placeholder="字段名" @input="(e:any) => (newRows[i].k = e.detail.value)" />
            <input class="finput" :value="row.v" placeholder="值" @input="(e:any) => (newRows[i].v = e.detail.value)" />
            <text class="del" @tap="newRows.splice(i, 1)">✕</text>
          </view>
          <view class="btns">
            <button class="btn" size="mini" @tap="newRows.push({ k: '', v: '' })">加一行</button>
            <button class="btn" size="mini" @tap="addOpen = false">取消</button>
            <button class="btn pri" size="mini" :loading="busy" @tap="createProvider">保存</button>
          </view>
        </view>
      </view>
    </view>

    <!-- 账号绑定 -->
    <view v-if="cur === 'bind'" class="body">
      <view class="tip">共 {{ bindingList.length }} 个绑定。解绑只影响代理归属，不删除代理配置。</view>
      <view v-for="b in bindingList" :key="b.id" class="card">
        <view class="row"><text class="k">账号 #{{ b.id }}</text><text class="v ok">{{ b.provider || '-' }}</text></view>
        <view class="row"><text class="k">代理</text><text class="v">{{ b.proxy || b.ip || '-' }}</text></view>
        <view class="btns"><button class="btn warn" size="mini" @tap="unbind(b)">解绑</button></view>
      </view>
      <view v-if="!bindingList.length" class="empty">暂无绑定</view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref, computed } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { getStatus, healthCheck, reload, listConfigs, saveProviderConfig, deleteConfig, unbindAccount } from '@/api/proxy'

const TABS = [{ k: 'status', n: '状态' }, { k: 'provider', n: '厂商配置' }, { k: 'bind', n: '账号绑定' }]
const PROVIDERS = ['abuyun', 'smartproxy', 'qg_tunnel', 'qg_short_lived', 'kuaidaili_tunnel', 'kuaidaili_private']

const cur = ref('status')
const st = ref<any>({})
const cfgs = ref<any[]>([])
const busy = ref(false)
const addOpen = ref(false)
const picking = ref('')
const newRows = ref<any[]>([{ k: '', v: '' }])

const stSummary = computed(() => {
  const src = st.value && typeof st.value === 'object' ? st.value : {}
  const out: any = {}
  Object.keys(src).forEach((k) => {
    const v = src[k]
    if (v === null || v === undefined || typeof v === 'object') return
    out[k] = String(v)
  })
  return out
})

const bindingList = computed(() => {
  const b = st.value?.bindings
  if (!b || typeof b !== 'object') return []
  return Object.keys(b).map((id) => ({ id, ...(b[id] || {}) }))
})

function toast(t: string, icon: any = 'none') { uni.showToast({ title: t, icon }) }
function isSecret(k: string) { return /pass|secret|token|key/i.test(k) }

async function loadAll() {
  busy.value = true
  try {
    const [s, c] = await Promise.all([getStatus(), listConfigs()])
    st.value = (s && (s as any).data) || s || {}
    const list = (c as any)?.data?.records || (c as any)?.data || []
    cfgs.value = (Array.isArray(list) ? list : []).map((x: any) => ({
      providerType: x.providerType || x.provider || x.type,
      config: x.config && typeof x.config === 'object' ? x.config : {}
    }))
  } catch (e: any) { toast('加载失败：' + (e?.message || e), 'error') }
  finally { busy.value = false }
}

function switchTab(k: string) { cur.value = k; if (!Object.keys(st.value).length) loadAll() }
function onPick(e: any) {
  picking.value = PROVIDERS[Number(e.detail.value)]
  newRows.value = [{ k: '', v: '' }]
  addOpen.value = true
}

async function save(c: any) {
  busy.value = true
  try {
    const r: any = await saveProviderConfig(c.providerType, c.config)
    if (r && r.success === false) return toast(r.message || '保存失败', 'error')
    toast('已保存', 'success'); loadAll()
  } catch (e: any) { toast('保存失败：' + (e?.message || e), 'error') }
  finally { busy.value = false }
}

function del(c: any) {
  uni.showModal({ title: '删除配置', content: '删除厂商 ' + c.providerType + ' 的代理配置？', success: async (r) => {
    if (!r.confirm) return
    try { const res: any = await deleteConfig(c.providerType); if (res && res.success === false) return toast(res.message || '删除失败', 'error'); toast('已删除', 'success'); loadAll() }
    catch (e: any) { toast('删除失败：' + (e?.message || e), 'error') }
  } })
}

async function createProvider() {
  const cfg: any = {}
  for (const row of newRows.value) { if (row.k && String(row.k).trim()) cfg[String(row.k).trim()] = row.v }
  if (!Object.keys(cfg).length) return toast('请至少填写一个字段', 'error')
  busy.value = true
  try {
    const r: any = await saveProviderConfig(picking.value, cfg)
    if (r && r.success === false) return toast(r.message || '保存失败', 'error')
    toast('已保存', 'success'); addOpen.value = false; loadAll()
  } catch (e: any) { toast('保存失败：' + (e?.message || e), 'error') }
  finally { busy.value = false }
}

function unbind(b: any) {
  uni.showModal({ title: '解绑', content: '解绑账号 #' + b.id + ' 的代理？', success: async (r) => {
    if (!r.confirm) return
    try { const res: any = await unbindAccount(b.id); if (res && res.success === false) return toast(res.message || '解绑失败', 'error'); toast('已解绑', 'success'); loadAll() }
    catch (e: any) { toast('解绑失败：' + (e?.message || e), 'error') }
  } })
}

async function doHealth() {
  busy.value = true
  try { const r: any = await healthCheck(); st.value = r?.data || r || {}; toast('检查完成', 'success') }
  catch (e: any) { toast('检查失败：' + (e?.message || e), 'error') }
  finally { busy.value = false }
}

async function doReload() {
  busy.value = true
  try { await reload(); toast('已重载', 'success'); loadAll() }
  catch (e: any) { toast('重载失败：' + (e?.message || e), 'error') }
  finally { busy.value = false }
}

onLoad(loadAll)
</script>

<style scoped>
.page { min-height: 100vh; background: var(--bg-canvas, #f5f6f8); }
.seg { display: flex; background: var(--bg-surface-1, #fff); border-bottom: 1rpx solid var(--border-hairline, #eee); position: sticky; top: 0; z-index: 5; }
.seg-i { flex: 1; text-align: center; padding: 24rpx 0; font-size: 27rpx; color: var(--el-text-color-secondary, #909399); }
.seg-i.on { color: var(--color-primary, #1890ff); font-weight: 600; border-bottom: 4rpx solid var(--color-primary, #1890ff); }
.body { padding: 20rpx; }
.grid { display: flex; flex-wrap: wrap; gap: 16rpx; margin-bottom: 16rpx; }
.cell { flex: 1; min-width: 150rpx; background: var(--bg-surface-1, #fff); border-radius: 16rpx; padding: 22rpx; text-align: center; border: 1rpx solid var(--border-hairline, #f0f0f0); }
.cv { display: block; font-size: 36rpx; font-weight: 700; color: var(--text-1, #222); }
.ck { display: block; font-size: 23rpx; color: var(--el-text-color-secondary, #909399); margin-top: 6rpx; }
.card { background: var(--bg-surface-1, #fff); border-radius: 16rpx; padding: 24rpx; margin-bottom: 20rpx; border: 1rpx solid var(--border-hairline, #f0f0f0); }
.row { display: flex; justify-content: space-between; align-items: center; padding: 8rpx 0; font-size: 27rpx; }
.k { color: var(--el-text-color-secondary, #909399); }
.v { color: var(--text-1, #222); word-break: break-all; }
.v.ok { color: var(--color-success, #52c41a); }
.btns { display: flex; flex-wrap: wrap; gap: 12rpx; align-items: center; margin: 12rpx 0; }
.btn { background: var(--bg-surface-2, #f2f3f5); color: var(--text-1, #333); border-radius: 10rpx; font-size: 25rpx; margin: 0; }
.btn.pri { background: var(--color-primary, #1890ff); color: #fff; }
.btn.warn { background: var(--color-danger, #f56c6c); color: #fff; }
.tip { font-size: 23rpx; color: var(--el-text-color-secondary, #909399); line-height: 1.7; margin-bottom: 12rpx; }
.empty { text-align: center; color: var(--el-text-color-placeholder, #bbb); font-size: 26rpx; padding: 60rpx 0; }
.fi { display: flex; align-items: center; gap: 12rpx; padding: 14rpx 0; border-bottom: 1rpx solid var(--border-hairline, #f2f2f2); }
.fk { width: 220rpx; font-size: 25rpx; color: var(--text-1, #333); }
.fk2 { width: 220rpx; font-size: 25rpx; color: var(--text-1, #333); }
.finput { flex: 1; font-size: 26rpx; color: var(--text-1, #222); }
.del { color: var(--color-danger, #f56c6c); font-size: 26rpx; padding: 0 10rpx; }
.mask { position: fixed; inset: 0; background: rgba(0, 0, 0, .45); display: flex; align-items: flex-end; z-index: 20; }
.sheet { width: 100%; background: var(--bg-surface-1, #fff); border-radius: 20rpx 20rpx 0 0; padding: 24rpx; }
.sheet-t { font-size: 30rpx; font-weight: 600; color: var(--text-1, #222); margin-bottom: 12rpx; }
</style>
