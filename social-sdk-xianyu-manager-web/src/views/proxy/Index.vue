<template>
  <div class="page-root">
    <header class="px-head">
      <div class="px-head-l">
        <div class="card-chip chip-slate"><el-icon><Connection /></el-icon></div>
        <div>
          <div class="card-title">代理管理</div>
          <div class="card-sub">多账号多代理统一管理，支持阿布云 / 青果 / Smartproxy / 快代理</div>
        </div>
        <el-tag v-if="!status.available" type="warning" size="small">IP 池未就绪</el-tag>
      </div>
      <div class="px-head-r">
        <el-button text :loading="loading" @click="loadAll"><el-icon><Refresh /></el-icon>刷新</el-button>
        <el-button :loading="checking" @click="handleHealthCheck"><el-icon><FirstAidKit /></el-icon>手动检查</el-button>
        <el-button type="primary" :loading="reloading" @click="handleReload"><el-icon><Refresh /></el-icon>应用配置</el-button>
      </div>
    </header>

    <el-alert v-if="error" :title="error" type="error" closable class="px-alert" @close="error = ''" />

    <el-tabs v-model="mainTab" class="px-tabs">
      <!-- ============ 1. 统计 ============ -->
      <el-tab-pane label="统计" name="stats">
        <div class="px-metrics">
          <div class="px-metric"><div class="px-metric-k">已注册供应商</div><div class="px-metric-v">{{ status.metrics?.registeredProviders ?? 0 }}</div></div>
          <div class="px-metric"><div class="px-metric-k">活跃租约</div><div class="px-metric-v">{{ status.metrics?.activeLeases ?? 0 }}</div></div>
          <div class="px-metric"><div class="px-metric-k">绑定账号</div><div class="px-metric-v">{{ status.metrics?.bindings ?? 0 }}</div></div>
          <div class="px-metric"><div class="px-metric-k">冷名单</div><div class="px-metric-v">{{ status.metrics?.coolingDown ?? 0 }}</div></div>
          <div class="px-metric"><div class="px-metric-k">取 IP 成功率</div><div class="px-metric-v ok">{{ status.metrics?.successRate ?? '100.0%' }}</div></div>
          <div class="px-metric"><div class="px-metric-k">累计取用</div><div class="px-metric-v">{{ status.metrics?.totalAcquire ?? 0 }}</div></div>
        </div>

        <section class="px-panel">
          <div class="px-panel-head">
            <div class="card-chip chip-amber"><el-icon><Coin /></el-icon></div>
            <div class="px-panel-title">供应商余额</div>
          </div>
          <el-empty v-if="!status.balances || !Object.keys(status.balances).length" description="暂无余额数据" :image-size="60" />
          <div v-else>
            <div v-for="(bal, k) in status.balances" :key="k" class="balance-row">
              <el-tag size="small">{{ providerLabel(k) }}</el-tag>
              <el-text size="small">{{ bal }}</el-text>
            </div>
          </div>
        </section>
      </el-tab-pane>

      <!-- ============ 2. 全局策略 ============ -->
      <el-tab-pane label="全局策略" name="global">
        <section class="px-panel">
          <div class="px-panel-head">
            <div class="card-chip chip-violet"><el-icon><Setting /></el-icon></div>
            <div>
              <div class="px-panel-title">IP 复用与兜底策略</div>
              <div class="px-panel-sub">作用于所有供应商，保存后需点「应用配置」生效</div>
            </div>
          </div>

          <el-form v-if="globalCfg" :model="globalCfg.config" label-width="140px" size="default" class="px-form">
            <el-form-item label="复用已绑定 IP">
              <el-switch v-model="globalCfg.config.reuseBoundIp" />
            </el-form-item>
            <el-form-item label="最大复用次数">
              <el-input-number v-model="globalCfg.config.maxBindingUseCount" :min="1" :max="10000" />
            </el-form-item>
            <el-form-item label="直连兜底">
              <el-switch v-model="globalCfg.config.directModeAutoFallback" />
              <el-text size="small" :type="globalCfg.config.directModeAutoFallback ? 'info' : 'warning'" class="inline-hint">
                {{ globalCfg.config.directModeAutoFallback ? '无代理时不报错，直接走本地网络' : '无代理时抛异常，必须走代理' }}
              </el-text>
            </el-form-item>
            <div class="proxy-form-actions">
              <el-button type="primary" :loading="saving" @click="saveConfig(globalCfg)">保存全局配置</el-button>
            </div>
          </el-form>
          <el-empty v-else description="未找到全局策略配置" :image-size="60" />
        </section>
      </el-tab-pane>

      <!-- ============ 3. 厂商管理 ============ -->
      <el-tab-pane label="厂商管理" name="providers">
        <section class="px-panel">
          <div class="px-panel-head">
            <div class="card-chip chip-cyan"><el-icon><Connection /></el-icon></div>
            <div>
              <div class="px-panel-title">供应商接入配置</div>
              <div class="px-panel-sub">凭证、接入地址与提取策略；切换厂商查看各自配置</div>
            </div>
            <el-button class="px-head-btn" type="primary" plain @click="showAddDialog = true">
              <el-icon><Plus /></el-icon>新增供应商
            </el-button>
          </div>

          <el-tabs v-model="activeTab" class="px-subtabs">
            <el-tab-pane
              v-for="cfg in vendors"
              :key="cfg.providerType"
              :label="providerLabel(cfg.providerType)"
              :name="cfg.providerType"
            >
              <el-form v-if="fieldsOf(cfg.providerType).length" :model="cfg" label-width="140px" size="default" class="px-form">
                <el-form-item label="启用">
                  <el-switch v-model="cfg.enabled" />
                </el-form-item>
                <el-form-item v-for="f in fieldsOf(cfg.providerType)" :key="f.key" :label="f.label">
                  <el-input v-if="f.type === 'text'" v-model="cfg.config[f.key]" :placeholder="f.placeholder || ''" />
                  <el-input v-else-if="f.type === 'secret'" v-model="cfg.config[f.key]" show-password :placeholder="f.placeholder || ''" />
                  <el-input-number v-else-if="f.type === 'number'" v-model="cfg.config[f.key]" :min="f.min ?? 0" :max="f.max" />
                  <el-switch v-else-if="f.type === 'switch'" v-model="cfg.config[f.key]" />
                  <el-select v-else-if="f.type === 'select'" v-model="cfg.config[f.key]">
                    <el-option v-for="o in f.options" :key="String(o.value)" :value="o.value" :label="o.label" />
                  </el-select>
                  <el-radio-group v-else-if="f.type === 'radio'" v-model="cfg.config[f.key]">
                    <el-radio-button v-for="o in f.options" :key="String(o.value)" :value="o.value">{{ o.label }}</el-radio-button>
                  </el-radio-group>
                  <div v-if="f.hint" class="field-hint">{{ f.hint }}</div>
                </el-form-item>
                <div class="proxy-form-actions">
                  <el-button type="primary" :loading="saving" @click="saveConfig(cfg)">保存配置</el-button>
                  <span class="spacer" />
                  <el-button text type="danger" :loading="deleting" @click="deleteConfig(cfg)">删除</el-button>
                </div>
              </el-form>
              <el-text v-else type="warning">未识别供应商类型：{{ cfg.providerType }}</el-text>
            </el-tab-pane>
          </el-tabs>
          <el-empty v-if="!vendors.length" description="尚未配置供应商，请点击右上角新增" :image-size="60" />
        </section>
      </el-tab-pane>

      <!-- ============ 4. 账号绑定 ============ -->
      <el-tab-pane label="账号绑定" name="bindings">
        <section class="px-panel">
          <div class="px-panel-head">
            <div class="card-chip chip-green"><el-icon><Link /></el-icon></div>
            <div>
              <div class="px-panel-title">账号与出口 IP 绑定</div>
              <div class="px-panel-sub">每个闲鱼账号当前占用的代理出口；解绑后下次取用会重新分配</div>
            </div>
            <span class="px-count">{{ status.bindings ? Object.keys(status.bindings).length : 0 }} 个绑定</span>
          </div>
          <el-empty v-if="!status.bindings || !Object.keys(status.bindings).length" description="暂无绑定" :image-size="60" />
          <div v-else>
            <div v-for="(info, accountId) in status.bindings" :key="accountId" class="binding-row">
              <el-tag size="small">账号 {{ accountId }}</el-tag>
              <code class="mono">{{ info.host }}:{{ info.port }}</code>
              <el-button text type="warning" size="small" @click="handleUnbind(accountId)">解绑</el-button>
            </div>
          </div>
        </section>
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="showAddDialog" title="新增供应商" width="520">
      <el-form :model="newProvider" label-width="120px" size="default">
        <el-form-item label="供应商类型">
          <el-select v-model="newProvider.providerType" placeholder="请选择...">
            <el-option value="abuyun" label="阿布云" />
            <el-option value="smartproxy" label="Smartproxy" />
            <el-option value="qg_tunnel" label="青果隧道" />
            <el-option value="qg_short_lived" label="青果短效" />
            <el-option value="kuaidaili_tunnel" label="快代理隧道" />
            <el-option value="kuaidaili_private" label="快代理私密" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="newProvider.providerType" label="启用">
          <el-switch v-model="newProvider.enabled" />
        </el-form-item>
        <el-form-item v-if="newProvider.providerType" label="排序">
          <el-input-number v-model="newProvider.sortOrder" :min="0" :max="100" />
          <el-text size="small" type="info" style="margin-left: 8px;">数字越小优先级越高</el-text>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="showAddDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="confirmAdd">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Connection, Pointer, Link, ColdDrink, TrendCharts, Refresh,
  FirstAidKit, Plus, Coin
} from '@element-plus/icons-vue'
import * as proxyApi from '@/api/proxy'

/* ===== 供应商字段 schema：新增/调整供应商只改这里，模板不再逐字段复制 ===== */
const ISP_OPTIONS = [
  { value: 0, label: '不筛选' }, { value: 1, label: '电信' },
  { value: 2, label: '移动' }, { value: 3, label: '联通' }
]
const AUTH_TYPE_OPTIONS = [{ value: 'token', label: 'TOKEN' }, { value: 'hmacsha1', label: 'HMAC-SHA1' }]

const PROVIDER_FIELDS = {
  abuyun: [
    { key: 'username', label: '用户名', type: 'text' },
    { key: 'password', label: '密码', type: 'secret' },
    { key: 'host', label: 'Host', type: 'text', placeholder: 'http-dyn.abuyun.com' },
    { key: 'port', label: 'Port', type: 'number', min: 1, max: 65535 }
  ],
  smartproxy: [
    { key: 'username', label: '用户名', type: 'text' },
    { key: 'password', label: '密码', type: 'secret' },
    { key: 'host', label: 'Host', type: 'text', placeholder: 'gate.smartproxy.com' },
    { key: 'port', label: 'Port', type: 'number', min: 1, max: 65535 },
    { key: 'city', label: '城市', type: 'text', placeholder: 'Shanghai' }
  ],
  qg_tunnel: [
    { key: 'apiKey', label: 'ApiKey', type: 'secret' },
    { key: 'authKey', label: '用户名', type: 'text' },
    { key: 'authPwd', label: '密码', type: 'secret' },
    { key: 'host', label: 'Host', type: 'text' },
    { key: 'port', label: 'Port', type: 'number', min: 1, max: 65535 },
    { key: 'areaCode', label: '地区编码', type: 'text', placeholder: '110100' },
    { key: 'protocol', label: '协议', type: 'radio',
      options: [{ value: 'http', label: 'HTTP' }, { value: 'socks5', label: 'SOCKS5' }] }
  ],
  qg_short_lived: [
    { key: 'apiKey', label: 'ApiKey', type: 'secret' },
    { key: 'plan', label: '提取模式', type: 'select', options: [
      { value: 'extract_by_count', label: '按量' }, { value: 'elastic', label: '弹性' },
      { value: 'uniform', label: '均匀' }, { value: 'channel', label: '渠道' }
    ] },
    { key: 'areaCode', label: '地区编码', type: 'text' },
    { key: 'isp', label: '运营商', type: 'select', options: ISP_OPTIONS },
    { key: 'distinct', label: '去重提取', type: 'switch' },
    { key: 'keepAliveSec', label: '存活秒数', type: 'number', min: 1 },
    { key: 'maxLatencyMs', label: '最大延迟(ms)', type: 'number', min: 0 }
  ],
  kuaidaili_tunnel: [
    { key: 'secretId', label: 'SecretId', type: 'secret' },
    { key: 'secretKey', label: 'SecretKey', type: 'secret' },
    { key: 'authType', label: '鉴权方式', type: 'radio', options: AUTH_TYPE_OPTIONS }
  ],
  kuaidaili_private: [
    { key: 'secretId', label: 'SecretId', type: 'secret' },
    { key: 'secretKey', label: 'SecretKey', type: 'secret' },
    { key: 'authType', label: '鉴权方式', type: 'radio', options: AUTH_TYPE_OPTIONS },
    { key: 'areaCode', label: '地区编码', type: 'text' },
    { key: 'isp', label: '运营商', type: 'select', options: ISP_OPTIONS },
    { key: 'distinct', label: '去重', type: 'switch' },
    { key: 'keepAliveSec', label: '存活(秒)', type: 'number', min: 1 }
  ]
}

const fieldsOf = (type) => PROVIDER_FIELDS[type] || []

function syncDefaultVendor() {
  if (!activeTab.value && vendors.value.length) activeTab.value = vendors.value[0].providerType
}

const mainTab = ref('stats')
const activeTab = ref('')
const configs = ref([])
const vendors = computed(() => configs.value.filter(c => c.providerType !== 'global'))
const globalCfg = computed(() => configs.value.find(c => c.providerType === 'global') || null)
const status = ref({})
const loading = ref(false)
const saving = ref(false)
const deleting = ref(false)
const reloading = ref(false)
const checking = ref(false)
const error = ref('')
const showAddDialog = ref(false)
const newProvider = reactive({ providerType: '', enabled: true, sortOrder: 10 })

async function loadAll() {
  try {
    loading.value = true
    const [{ data: cs }, { data: st }] = await Promise.all([
      proxyApi.listProxyConfigs(),
      proxyApi.getProxyStatus()
    ])
    configs.value = cs
    syncDefaultVendor()
    status.value = st
    if (cs.length && !cs.find(c => c.providerType === 'global')) {
      activeTab.value = cs[0].providerType
    }
  } catch (e) {
    error.value = `加载失败: ${e.message}`
  } finally {
    loading.value = false
  }
}

async function saveConfig(cfg) {
  try {
    saving.value = true
    await proxyApi.saveProxyConfig(cfg.providerType, cfg.config)
    ElMessage.success('配置已保存，请点击「应用配置」使其生效')
    await loadAll()
  } catch (e) {
    ElMessage.error(`保存失败: ${e.message}`)
  } finally {
    saving.value = false
  }
}

async function deleteConfig(cfg) {
  try {
    await ElMessageBox.confirm(
      `确认删除「${providerLabel(cfg.providerType)}」？这会导致使用该供应商的代理回到直连模式或上游供应商。`,
      '删除确认', { type: 'warning' }
    )
    deleting.value = true
    await proxyApi.deleteProxyConfig(cfg.providerType)
    ElMessage.success('已删除')
    await loadAll()
  } catch (e) {
    if (e !== 'cancel') ElMessage.error(`删除失败: ${e.message}`)
  } finally {
    deleting.value = false
  }
}

async function handleReload() {
  try {
    reloading.value = true
    await proxyApi.reloadProxy()
    ElMessage.success('代理池已重新加载')
    await loadAll()
  } catch (e) {
    ElMessage.error(`重载失败: ${e.message}`)
  } finally {
    reloading.value = false
  }
}

async function handleHealthCheck() {
  try {
    checking.value = true
    await proxyApi.triggerHealthCheck()
    ElMessage.success('已触发健康检查')
    await loadAll()
  } catch (e) {
    ElMessage.error(`检查失败: ${e.message}`)
  } finally {
    checking.value = false
  }
}

async function handleUnbind(accountId) {
  try {
    await ElMessageBox.confirm(`确认解绑账号 ${accountId}？解绑后下次 acquire 将走供应商策略重新分配。`, '解绑确认', { type: 'warning' })
    await proxyApi.unbindAccount(accountId)
    ElMessage.success('已解绑')
    await loadAll()
  } catch (e) {
    if (e !== 'cancel') ElMessage.error(`解绑失败: ${e.message}`)
  }
}

async function confirmAdd() {
  if (!newProvider.providerType) {
    ElMessage.warning('请选择供应商类型')
    return
  }
  try {
    saving.value = true
    const cfg = {
      providerType: newProvider.providerType,
      config: defaultConfigFor(newProvider.providerType),
      enabled: newProvider.enabled,
      sortOrder: newProvider.sortOrder,
    }
    await proxyApi.saveProxyConfig(cfg.providerType, cfg.config)
    ElMessage.success('已添加')
    showAddDialog.value = false
    newProvider.providerType = ''
    newProvider.enabled = true
    newProvider.sortOrder = 10
    await loadAll()
    activeTab.value = cfg.providerType
  } catch (e) {
    ElMessage.error(`添加失败: ${e.message}`)
  } finally {
    saving.value = false
  }
}

function defaultConfigFor(type) {
  switch (type) {
    case 'abuyun': return { username: '', password: '', host: 'http-dyn.abuyun.com', port: 9020 }
    case 'smartproxy': return { username: '', password: '', host: 'gate.smartproxy.com', port: 7000, city: '' }
    case 'qg_tunnel': return { apiKey: '', authKey: '', authPwd: '', host: '', port: 0, areaCode: '', keepAliveSec: 60, protocol: 'http' }
    case 'qg_short_lived': return { apiKey: '', plan: 'extract_by_count', areaCode: '', isp: 0, distinct: true, num: 1, keepAliveSec: 60, maxLatencyMs: 3000 }
    case 'kuaidaili_tunnel': return { secretId: '', secretKey: '', authType: 'token', num: 1, format: 'json' }
    case 'kuaidaili_private': return { secretId: '', secretKey: '', authType: 'token', num: 1, pt: 1, distinct: true, format: 'json', areaCode: '', isp: 0, keepAliveSec: 120 }
    default: return {}
  }
}

function providerLabel(type) {
  const m = {
    global: '全局策略', abuyun: '阿布云', smartproxy: 'Smartproxy',
    qg_tunnel: '青果·隧道', qg_short_lived: '青果·短效',
    kuaidaili_tunnel: '快代理·隧道', kuaidaili_private: '快代理·私密',
  }
  return m[type] || type
}

onMounted(loadAll)
</script>

<style scoped>
.page-root { padding: 0; }
.page-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 16px; gap: 12px; }
.metrics-card { border-radius: 12px; margin-bottom: 16px; border: 1px solid var(--line-2); }
.metrics-bar { display: flex; flex-wrap: wrap; gap: 24px; margin-bottom: 12px; }
.metric { display: flex; align-items: center; gap: 6px; font-size: 14px; color: var(--text-2); }
.actions { display: flex; gap: 8px; align-items: center; border-top: 1px solid var(--line-2); padding-top: 12px; }
.mini-panel { border-radius: 12px; }
.balance-row, .binding-row { display: flex; justify-content: space-between; align-items: center; gap: 8px; padding: 4px 0; border-bottom: 1px solid var(--hover-1); }
.balance-row:last-child, .binding-row:last-child { border-bottom: none; }

/* ===== 代理管理版式统一：跟随主题 token，去掉内联魔法数 ===== */
.proxy-tabs-card { margin-top: var(--space-3); }
.proxy-tabs-card :deep(.el-tabs__header) { margin-bottom: var(--space-4); }
.proxy-tabs-card :deep(.el-form-item) { margin-bottom: var(--space-4); }
.proxy-tabs-card :deep(.el-form-item__label) { color: var(--text-2); }
.proxy-tabs-card :deep(.el-tabs__item.is-active) { font-weight: 500; }

/* 每个供应商 tab 内的表单收成一张浅面板 */
.proxy-provider-form {
  max-width: 680px;
  padding: var(--space-5);
  background: var(--bg-surface-2);
  border: 1px solid var(--border-hairline);
  border-radius: var(--radius-lg);
}

.inline-hint { margin-left: var(--space-3); }
.field-hint { font-size: 12px; color: var(--text-3); line-height: 1.5; }
.proxy-form-actions {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-top: var(--space-2);
  padding-top: var(--space-4);
  border-top: 1px solid var(--border-hairline);
}
.proxy-form-actions .spacer { margin-left: auto; }
.proxy-panels { margin-top: var(--space-4); }

/* ===== 代理管理重构版式：全部走主题变量，明暗自适应 ===== */
.px-actions { display: flex; align-items: center; gap: var(--space-2); flex: 0 0 auto; }

/* 指标改为统计卡网格，替代原先挤成一行的文字串 */
.px-metrics {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
  gap: var(--space-3);
  margin-top: var(--space-3);
}
.px-metric {
  padding: var(--space-3) var(--space-4);
  background: var(--bg-surface-2);
  border: 1px solid var(--border-hairline);
  border-radius: var(--radius-lg);
}
.px-metric-k { font-size: 12px; color: var(--text-3); }
.px-metric-v {
  margin-top: var(--space-1);
  font-size: 22px; font-weight: 600; color: var(--text-1);
  font-variant-numeric: tabular-nums;
}
.px-metric-v.ok { color: var(--color-success); }
.px-metric-v.warn { color: var(--color-warning); font-size: 16px; }

/* 供应商卡片与下方双栏的层次 */
.proxy-tabs-card { margin-top: var(--space-3); }
.proxy-panels { margin-top: var(--space-3); }
.proxy-panels .mini-panel { height: 100%; }
.balance-row, .binding-row {
  display: flex; align-items: center; gap: var(--space-3);
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-md);
}
.balance-row:hover, .binding-row:hover { background: var(--bg-surface-2); }
.binding-row .el-button { margin-left: auto; }

.inline-hint { margin-left: var(--space-3); }
.field-hint { font-size: 12px; color: var(--text-3); line-height: 1.5; }
.proxy-form-actions {
  display: flex; align-items: center; gap: var(--space-2);
  margin-top: var(--space-2); padding-top: var(--space-4);
  border-top: 1px solid var(--border-hairline);
}
.proxy-form-actions .spacer { margin-left: auto; }

/* ===== 代理管理：四 tab 分区版式（全走主题变量） ===== */
.px-head {
  display: flex; align-items: center; justify-content: space-between;
  gap: var(--space-4); flex-wrap: wrap; padding: var(--space-4);
  background: var(--bg-surface-1); border: 1px solid var(--border-hairline);
  border-radius: var(--radius-lg);
}
.px-head-l { display: flex; align-items: center; gap: var(--space-3); }
.px-head-r { display: flex; align-items: center; gap: var(--space-2); }
.px-alert { margin-top: var(--space-3); }
.px-tabs { margin-top: var(--space-3); }
.px-tabs :deep(.el-tabs__header) { margin-bottom: var(--space-4); }
.px-tabs :deep(.el-tabs__item) { font-size: 14px; }
.px-tabs :deep(.el-tabs__nav-wrap::after) { background: var(--border-hairline); }

.px-metrics {
  display: grid; grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
  gap: var(--space-3); margin-bottom: var(--space-3);
}
.px-metric {
  padding: var(--space-3) var(--space-4);
  background: var(--bg-surface-1); border: 1px solid var(--border-hairline);
  border-radius: var(--radius-lg);
}
.px-metric-k { font-size: 12px; color: var(--text-3); }
.px-metric-v { margin-top: var(--space-1); font-size: 22px; font-weight: 600; color: var(--text-1); font-variant-numeric: tabular-nums; }
.px-metric-v.ok { color: var(--color-success); }

.px-panel {
  background: var(--bg-surface-1); border: 1px solid var(--border-hairline);
  border-radius: var(--radius-lg); padding: var(--space-5);
}
.px-panel + .px-panel { margin-top: var(--space-3); }
.px-panel-head { display: flex; align-items: center; gap: var(--space-3); margin-bottom: var(--space-5); }
.px-panel-title { font-size: 14px; font-weight: 600; color: var(--text-1); }
.px-panel-sub { font-size: 12px; color: var(--text-3); margin-top: 2px; }
.px-count { margin-left: auto; font-size: 12px; color: var(--text-3); }
.px-head-btn { margin-left: auto; }
.px-form { max-width: 660px; }
.px-subtabs :deep(.el-tabs__item) { font-size: 13px; }

.balance-row, .binding-row {
  display: flex; align-items: center; gap: var(--space-3);
  padding: var(--space-2) var(--space-3); border-radius: var(--radius-md);
}
.balance-row:hover, .binding-row:hover { background: var(--bg-surface-2); }
.binding-row .el-button { margin-left: auto; }
.inline-hint { margin-left: var(--space-3); }
.field-hint { font-size: 12px; color: var(--text-3); line-height: 1.5; }
.proxy-form-actions {
  display: flex; align-items: center; gap: var(--space-2);
  margin-top: var(--space-2); padding-top: var(--space-4);
  border-top: 1px solid var(--border-hairline);
}
.proxy-form-actions .spacer { margin-left: auto; }
</style>
