<template>
  <el-card shadow="never" class="tab-card">
    <div class="tab-head">
      <div class="tab-head-text">
        <div class="tab-title">商品虚拟发货配置</div>
        <div class="tab-sub">管理商品发货类型、内容模板与虚拟商品切换</div>
      </div>
      <el-button size="small" :loading="loading" @click="load"><el-icon><RefreshRight /></el-icon>刷新</el-button>
    </div>

    <el-alert type="info" :closable="false" class="tip-alert">
      点击行内「配置」修改发货方式。模板占位符：<b>${cardCode}</b> <b>${cardPassword}</b>
      <b>${link}</b> <b>${fileName}</b> <b>${itemTitle}</b> <b>${orderId}</b>（网盘文件为素材池直链，无提取码）
    </el-alert>

    <PagedTable
      :rows="rows" :loading="loading" :total="total"
      v-model:page="page" v-model:pageSize="size" :page-sizes="[20, 50, 100]"
      height="480" empty-text="暂无商品，请先在「商品管理」同步闲鱼"
      @page-change="load" @size-change="onSize"
    >
      <el-table-column prop="title" label="商品标题" min-width="220" show-overflow-tooltip />
      <el-table-column label="商品类型" width="100">
        <template #default="{ row }">
          <el-tag :type="row.goodsType === 'VIRTUAL' ? 'warning' : 'info'" size="small">
            {{ row.goodsType === 'VIRTUAL' ? '虚拟' : '实物' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="发货类型" width="110">
        <template #default="{ row }">
          <el-tag :type="deliverTypeTag(row.deliverType)" size="small">{{ deliverTypeLabel(row.deliverType) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="发货配置" width="110">
        <template #default="{ row }">
          <el-tag :type="isShipConfigured(row) ? 'success' : 'warning'" size="small">
            {{ isShipConfigured(row) ? '已配置' : '未配置' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="发货模板" min-width="200" show-overflow-tooltip>
        <template #default="{ row }"><code class="tpl-cell">{{ templateSummary(row.deliverContentTemplate) }}</code></template>
      </el-table-column>
      <el-table-column prop="stock" label="库存" width="80" align="center" />
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag :type="row.status === 'ON_SALE' ? 'success' : 'info'" size="small">{{ productStatusLabel(row.status) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="110" fixed="right">
        <template #default="{ row }">
          <el-button size="small" type="primary" @click="open(row)">配置</el-button>
        </template>
      </el-table-column>
    </PagedTable>

    <el-dialog v-model="dialogVisible" title="商品虚拟发货配置" width="640px">
      <el-form :model="cfg" label-width="120px">
        <el-form-item label="商品"><span class="dlg-title">{{ cfg.title }}</span></el-form-item>
        <el-form-item label="商品类型">
          <el-radio-group v-model="cfg.goodsType">
            <el-radio-button value="VIRTUAL">虚拟商品</el-radio-button>
            <el-radio-button value="PHYSICAL">实物商品</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="cfg.goodsType === 'VIRTUAL'" label="发货类型">
          <el-radio-group v-model="cfg.deliverType" @change="onTypeChange">
            <el-radio-button value="CARD">卡密</el-radio-button>
            <el-radio-button value="ACCOUNT">账号</el-radio-button>
            <el-radio-button value="LINK">链接文本</el-radio-button>
            <el-radio-button value="FILE">网盘文件</el-radio-button>
          </el-radio-group>
        </el-form-item>

        <template v-if="cfg.goodsType === 'VIRTUAL' && cfg.deliverType">
          <el-form-item v-if="cfg.deliverType === 'LINK'" label="发货链接">
            <el-input v-model="df.link" placeholder="https://pan.quark.cn/s/xxx（买家直接点击的下载链接）" />
          </el-form-item>
          <el-form-item v-if="cfg.deliverType === 'CARD'" label="卡密列表">
            <el-input v-model="df.cardsText" type="textarea" :rows="5" placeholder="每行一条：卡号|密码（密码可省略）" />
          </el-form-item>
          <el-form-item v-if="cfg.deliverType === 'ACCOUNT'" label="账号列表">
            <el-input v-model="df.accountsText" type="textarea" :rows="5" placeholder="每行一条：账号|密码|服务器（服务器可省略）" />
          </el-form-item>
          <el-form-item v-if="cfg.deliverType === 'FILE'" label="发货文件">
            <el-select v-model="df.filePath" filterable allow-create default-first-option clearable
                       placeholder="从素材池选择，或直接输入本地文件路径" style="width: 100%;">
              <el-option v-for="m in poolMaterials" :key="m.path" :label="m.name" :value="m.path">
                <span>{{ m.name }}</span>
                <span style="float: right; color: var(--text-3); font-size: 11px;">{{ m.path }}</span>
              </el-option>
            </el-select>
            <div class="msg-hint">素材池文件直接发货；输入本地磁盘路径则首次发货时自动同步进素材池。素材池维护见「网盘文件」tab</div>
          </el-form-item>
          <el-form-item label="发货消息模板">
            <el-input v-model="df.message" type="textarea" :rows="3" :placeholder="msgPlaceholder" />
            <div class="msg-hint">{{ msgHint }}</div>
          </el-form-item>
        </template>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </el-card>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { RefreshRight } from '@element-plus/icons-vue'
import api from '@/api/request'
import PagedTable from '@/components/PagedTable.vue'
import { listForVirtualShip, saveProductVirtualShipConfig } from '@/api/virtualShip'
import { listShipMaterial } from '@/api/shipMaterial'
import {
  deliverTypeLabel, deliverTypeTag, isShipConfigured, templateSummary, productStatusLabel
} from '../shared/format'

const rows = ref([])
const loading = ref(false)
const total = ref(0)
const page = ref(1)
const size = ref(20)
const accountId = ref(null)
const poolMaterials = ref([])

async function loadPoolMaterials() {
  try {
    const r = await listShipMaterial()
    poolMaterials.value = (r.data?.files || []).filter((f) => !f.isDir)
  } catch {
    poolMaterials.value = []
  }
}

async function load() {
  loading.value = true
  try {
    if (!accountId.value) {
      const ar = await api.get('/accounts')
      accountId.value = (ar.data || [])[0]?.id || null
    }
    const r = await listForVirtualShip(accountId.value, { page: page.value, size: size.value })
    rows.value = r.data?.records || r.data || []
    total.value = r.data?.total ?? rows.value.length
  } catch (e) {
    rows.value = []
    ElMessage.error('加载商品列表失败：' + (e?.response?.data?.message || e.message))
  } finally { loading.value = false }
}

function onSize() { page.value = 1; load() }

const dialogVisible = ref(false)
const saving = ref(false)
const cfg = ref({ id: null, title: '', goodsType: 'VIRTUAL', deliverType: 'CARD', deliverContentTemplate: '' })
const df = reactive({ link: '', cardsText: '', accountsText: '', filePath: '', message: '' })

const msgPlaceholder = computed(() => {
  const t = cfg.value.deliverType
  if (t === 'CARD') return '卡号：${cardCode}\n密码：${cardPassword}（留空走默认格式）'
  if (t === 'ACCOUNT') return '账号：${account}\n密码：${password}\n服务器：${server}（留空走默认格式）'
  if (t === 'LINK') return '感谢购买【${itemTitle}】，下载链接：${link}\n订单号：${orderId}'
  if (t === 'FILE') return '下载链接：${link}\n有效期：长期有效'
  return ''
})

const msgHint = computed(() => {
  const t = cfg.value.deliverType
  if (t === 'CARD') return '可用占位符：${cardCode} ${cardPassword}；每行一张卡密，格式 卡号|密码'
  if (t === 'ACCOUNT') return '可用占位符：${account} ${password} ${server}；每行一个账号，格式 账号|密码|服务器'
  if (t === 'LINK') return '可用占位符：${link} ${itemTitle} ${orderId}'
  if (t === 'FILE') return '可用占位符：${link} ${fileName}；OpenList 直链长期有效，无提取码'
  return ''
})

function onTypeChange() {
  Object.assign(df, { link: '', cardsText: '', accountsText: '', filePath: '', message: '' })
}

/** 兼容旧格式：纯文本/数组一律当作 message */
function parseTpl(str) {
  Object.assign(df, { link: '', cardsText: '', accountsText: '', filePath: '', message: '' })
  if (!str) return
  try {
    const o = JSON.parse(str)
    if (o && typeof o === 'object' && !Array.isArray(o) && o.type) {
      df.link = o.link || ''
      df.cardsText = Array.isArray(o.cards) ? o.cards.join('\n') : ''
      df.accountsText = Array.isArray(o.accounts) ? o.accounts.join('\n') : ''
      df.filePath = o.filePath || ''
      df.message = o.message || ''
      return
    }
  } catch { /* fallthrough */ }
  df.message = str
}

function buildTpl() {
  const t = cfg.value.deliverType
  if (!t) return ''
  const o = { type: t, message: df.message || '' }
  if (t === 'LINK') o.link = df.link || ''
  else if (t === 'CARD') o.cards = df.cardsText.split('\n').map(s => s.trim()).filter(Boolean)
  else if (t === 'ACCOUNT') o.accounts = df.accountsText.split('\n').map(s => s.trim()).filter(Boolean)
  else if (t === 'FILE') o.filePath = df.filePath || ''
  return JSON.stringify(o)
}

async function open(row) {
  cfg.value = {
    id: row.id,
    title: row.title,
    goodsType: row.goodsType || 'PHYSICAL',
    deliverType: row.deliverType || 'CARD',
    deliverContentTemplate: row.deliverContentTemplate || ''
  }
  parseTpl(row.deliverContentTemplate || '')
  if (!poolMaterials.value.length) await loadPoolMaterials()
  dialogVisible.value = true
}

async function save() {
  const isVirtual = cfg.value.goodsType === 'VIRTUAL'
  const t = cfg.value.deliverType
  if (isVirtual && t === 'CARD' && !df.cardsText.trim()) return ElMessage.warning('请填写卡密列表（每行一条）')
  if (isVirtual && t === 'ACCOUNT' && !df.accountsText.trim()) return ElMessage.warning('请填写账号列表（每行一个）')
  if (isVirtual && t === 'LINK' && !df.link.trim()) return ElMessage.warning('请填写发货链接')
  if (isVirtual && t === 'FILE' && !df.filePath.trim()) return ElMessage.warning('请选择素材池文件或填写本地文件路径')
  saving.value = true
  try {
    await saveProductVirtualShipConfig(cfg.value.id, {
      goodsType: cfg.value.goodsType,
      deliverType: isVirtual ? t : null,
      deliverContentTemplate: isVirtual ? buildTpl() : null
    })
    ElMessage.success('配置已保存')
    dialogVisible.value = false
    await load()
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || '保存配置失败')
  } finally { saving.value = false }
}

onMounted(load)
defineExpose({ reload: load })
</script>

<style scoped>
.tab-card { margin: 0; }
.tab-head { display: flex; align-items: flex-start; justify-content: space-between; margin-bottom: 14px; }
.tab-title { font-size: 15px; font-weight: 600; color: var(--text-1); }
.tab-sub { font-size: 12px; color: var(--text-3); margin-top: 4px; }
.tip-alert { margin-bottom: 14px; }
.tpl-cell { font-size: 12px; color: var(--text-2); }
.dlg-title { font-weight: 600; color: var(--text-1); }
.msg-hint { color: var(--text-3); font-size: 12px; margin-top: 6px; line-height: 1.6; }
</style>
