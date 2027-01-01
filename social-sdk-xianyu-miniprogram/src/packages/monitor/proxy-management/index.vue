<template>
  <view class="pg">
    <view class="pg-header">
      <text class="ph-title">代理管理</text>
    </view>

    <view class="seg">
      <view v-for="t in TABS" :key="t.k" :class="['seg-i', cur === t.k ? 'on' : '']" @tap="switchTab(t.k)">{{ t.n }}</view>
    </view>

    <!-- 状态 -->
    <view v-if="cur === 'status'" class="pg-body">
      <view class="card-g grid">
        <view class="cell"><text class="cv num">{{ st.metrics?.bindings ?? 0 }}</text><text class="ck">绑定账号</text></view>
        <view class="cell"><text class="cv num">{{ st.metrics?.registeredProviders ?? cfgs.length }}</text><text class="ck">已配厂商</text></view>
        <view class="cell"><text class="cv num">{{ st.metrics?.activeLeases ?? '-' }}</text><text class="ck">活跃租约</text></view>
        <view class="cell"><text class="cv num">{{ st.metrics?.successRate ?? '-' }}</text><text class="ck">获取成功率</text></view>
        <view class="cell"><text class="cv num">{{ st.metrics?.coolingDown ?? 0 }}</text><text class="ck">冷却中</text></view>
        <view class="cell"><text class="cv num">{{ st.metrics?.totalAcquire ?? 0 }}</text><text class="ck">累计获取</text></view>
      </view>
      <view class="btns">
        <button class="btn-ghost" :loading="busy" @tap="loadAll">刷新</button>
        <button class="btn-ghost" :loading="busy" @tap="doHealth">健康检查</button>
        <button class="btn-primary" :loading="busy" @tap="doReload">重载配置</button>
      </view>
      <view class="card-g">
        <view class="kv" v-for="item in stSummary" :key="item.k"><text class="k">{{ item.k }}</text><text class="v">{{ item.v }}</text></view>
        <view v-if="!stSummary.length" class="tip">后端未返回可展示的状态字段</view>
      </view>
    </view>

    <!-- 厂商配置 -->
    <view v-if="cur === 'provider'" class="pg-body">
      <view class="btns">
        <picker :range="PROVIDERS" @change="onPick"><button class="btn-primary">+ 配置厂商</button></picker>
        <button class="btn-ghost" @tap="loadAll">刷新</button>
      </view>
      <view class="tip">可选厂商：{{ PROVIDERS.join(' / ') }}。字段名与后端保持一致；新增厂商请确认其字段后再填。</view>

      <view v-for="c in cfgs" :key="c.providerType" class="card-g">
        <view class="row"><text class="k">{{ c.providerType }}</text><text class="v num">{{ Object.keys(c.config || {}).length }} 个字段</text></view>
        <view class="fi" v-for="(v, k) in c.config" :key="k">
          <text class="fk">{{ k }}</text>
          <input class="finput" :password="isSecret(String(k))" :value="String(v ?? '')" @input="(e:any) => (c.config[k] = e.detail.value)" />
        </view>
        <view class="btns">
          <button class="btn-primary" :loading="busy" @tap="save(c)">保存</button>
          <button class="btn-danger" @tap="del(c)">删除</button>
        </view>
      </view>
      <view v-if="!cfgs.length" class="empty">
        <text class="empty-ico">🏷️</text>
        <text class="empty-txt">暂无厂商配置</text>
      </view>

      <view v-if="addOpen" class="mask" @tap="addOpen = false">
        <view class="sheet" @tap.stop>
          <view class="sheet-t">新增 {{ picking }}</view>
          <view class="fi" v-for="(row, i) in newRows" :key="i">
            <input class="fk2" :value="row.k" placeholder="字段名" @input="(e:any) => (newRows[i].k = e.detail.value)" />
            <input class="finput" :value="row.v" placeholder="值" @input="(e:any) => (newRows[i].v = e.detail.value)" />
            <text class="del" @tap="newRows.splice(i, 1)">✕</text>
          </view>
          <view class="btns">
            <button class="btn-ghost" @tap="newRows.push({ k: '', v: '' })">加一行</button>
            <button class="btn-ghost" @tap="addOpen = false">取消</button>
            <button class="btn-primary" :loading="busy" @tap="createProvider">保存</button>
          </view>
        </view>
      </view>
    </view>

    <!-- 账号绑定 -->
    <view v-if="cur === 'bind'" class="pg-body">
      <view class="tip">共 {{ bindingCount }} 个账号绑定了代理。解绑只影响代理归属，不删除代理配置；后端暂无绑定明细端点，无法在此列出具体的账号ID与所属厂商。</view>
      <view v-for="b in bindingList" :key="b.id" class="card-g">
        <view class="row"><text class="k">账号 <text class="num">#{{ b.id }}</text></text><text class="v ok">{{ b.provider || '-' }}</text></view>
        <view class="row"><text class="k">代理</text><text class="v">{{ b.proxy || b.ip || '-' }}</text></view>
        <view class="btns"><button class="btn-danger" @tap="unbind(b)">解绑</button></view>
      </view>
      <view v-if="!bindingList.length" class="empty">
        <text class="empty-ico">🔗</text>
        <text class="empty-txt">暂无绑定</text>
      </view>
      <view style="height: 40rpx"></view>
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
  const m = st.value?.metrics
  if (!m || typeof m !== 'object') return []
  const LABELS: Record<string, string> = {
    registeredProviders: '已注册厂商',
    activeLeases: '活跃租约',
    bindings: '绑定账号数',
    coolingDown: '冷却中',
    totalAcquire: '累计获取次数',
    successRate: '获取成功率',
  }
  return Object.keys(m).map((k) => ({ k: LABELS[k] || k, v: String(m[k]) }))
})

// 后端 /status 的 bindings 是数量而非明细对象，暂无独立明细端点；
// 只能展示数量，明细需要后端补一个 /bindings 列表接口
const bindingCount = computed(() => Number(st.value?.metrics?.bindings ?? 0) || 0)
const bindingList = computed(() => [])

function toast(t: string, icon: any = 'none') { uni.showToast({ title: t, icon }) }
function isSecret(k: string) { return /pass|secret|token|key/i.test(k) }

async function loadAll() {
  busy.value = true
  try {
    const [s, c] = await Promise.all([getStatus(), listConfigs()])
    st.value = s && typeof s === 'object' ? s : {}
    // listConfigs 已被 request.ts 解包为数组（后端 /config 返回 data:[{...}]）
    const list = Array.isArray(c) ? c : []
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
  try {
    const r: any = await healthCheck()
    // 后端 /health-check 成功时 data=null，不能覆盖 st；只提示结果并刷新状态
    if (r && typeof r === 'object' && Object.keys(r).length) st.value = r
    toast('检查完成', 'success')
    loadAll()
  } catch (e: any) { toast('检查失败：' + (e?.message || e), 'error') }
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

<style scoped lang="scss">
.pg { min-height: 100vh; background: $canvas-soft; }
.seg { display: flex; background: $canvas; border-bottom: 1rpx solid $hairline; position: sticky; top: 0; z-index: 5; }
.seg-i { flex: 1; text-align: center; padding: 24rpx 0; font-size: 27rpx; color: $ink-3; }
.seg-i.on { color: $primary; font-weight: 600; border-bottom: 4rpx solid $primary; }
.grid { display: flex; flex-wrap: wrap; gap: 16rpx; margin-bottom: 16rpx; }
.cell { flex: 1; min-width: 150rpx; background: $canvas-soft; border: 1rpx solid $hairline; border-radius: $r-sm; padding: 20rpx; text-align: center; }
.cv { display: block; font-size: 36rpx; font-weight: 700; color: $ink; }
.ck { font-size: 22rpx; color: $ink-3; display: block; margin-top: 4rpx; }
.tip { font-size: 22rpx; color: $ink-3; padding: 12rpx 0; }
.card-g { position: relative; }
.kv, .row { display: flex; justify-content: space-between; align-items: center; padding: 16rpx 0; border-bottom: 1rpx solid $hairline; }
.kv:last-child, .row:last-child { border-bottom: none; }
.k { font-size: 24rpx; color: $ink-3; }
.v { font-size: 24rpx; color: $ink; }
.v.ok { color: $success; font-weight: 600; }
.fi { display: flex; align-items: center; gap: 12rpx; padding: 12rpx 0; border-bottom: 1rpx solid $hairline; }
.fi:last-child { border-bottom: none; }
.fk { font-size: 24rpx; color: $ink-2; flex: 0 0 220rpx; }
.fk2 { flex: 0 0 220rpx; font-size: 24rpx; color: $ink; background: $canvas-soft; border: 1rpx solid $hairline; border-radius: $r-xs; padding: 10rpx 12rpx; }
.finput { flex: 1; font-size: 24rpx; color: $ink; background: $canvas-soft; border: 1rpx solid $hairline; border-radius: $r-xs; padding: 10rpx 12rpx; }
.del { color: $danger; font-size: 26rpx; padding: 0 10rpx; }
.mask { position: fixed; inset: 0; background: rgba(0, 0, 0, .45); display: flex; align-items: flex-end; z-index: 20; }
.sheet { width: 100%; background: $canvas; border-radius: 20rpx 20rpx 0 0; padding: 24rpx; }
.sheet-t { font-size: 30rpx; font-weight: 700; color: $ink; margin-bottom: 16rpx; }
.btns { display: flex; gap: 12rpx; margin-top: 16rpx; }
.btns .btn-ghost { flex: 1; }
.btns .btn-primary { flex: 1; }
.btns .btn-danger { flex: 1; }
.btns button { min-width: 160rpx; }
.empty { text-align: center; padding: 60rpx 0; }
</style>
