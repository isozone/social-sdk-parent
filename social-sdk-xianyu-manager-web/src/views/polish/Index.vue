<template>
  <div class="page-root">
    <!-- 顶部操作条 -->
    <div class="pl-headbar">
      <div class="pl-headbar-l">
        <div class="card-chip chip-amber"><el-icon><Promotion /></el-icon></div>
        <div>
          <div class="card-title">商品擦亮</div>
          <div class="card-sub">勾选在售商品后执行单擦 / 批量擦 / 超级擦亮，提升搜索曝光优先级</div>
        </div>
      </div>
      <div class="pl-headbar-r">
        <el-select v-model="accountId" placeholder="选择账号" :loading="accountsLoading"
                   style="width: 180px;" @change="onAccountChange">
          <el-option v-for="a in accounts" :key="a.id" :label="a.accountName || a.id" :value="a.id" />
        </el-select>
        <el-input v-model="kw" placeholder="搜索商品标题" clearable style="width: 200px;" @change="loadProducts" />
        <el-button size="small" @click="loadProducts">刷新</el-button>
      </div>
    </div>

    <div class="pl-grid">
      <!-- 左：在售商品 -->
      <el-card shadow="never" class="pl-left">
        <template #header>
          <div class="pl-card-hd">
            <span>在售商品（{{ products.length }}）</span>
            <span class="pl-picked">已选 {{ selected.length }}</span>
          </div>
        </template>

        <div class="pl-actions">
          <el-button type="primary" size="small" :loading="loading"
                     :disabled="!selected.length || !accountId" @click="doBatchPolish">
            <el-icon><Grid /></el-icon> 批量擦亮（{{ selected.length }}）
          </el-button>
          <el-button size="small" :loading="loading"
                     :disabled="selected.length !== 1 || !accountId" @click="doPolish">
            <el-icon><RefreshLeft /></el-icon> 单擦
          </el-button>
          <el-divider direction="vertical" />
          <span class="pl-times">次数</span>
          <el-input-number v-model="superTimes" :min="2" :max="10" size="small" style="width:110px;" />
          <el-button size="small" type="warning" :loading="loading"
                     :disabled="selected.length !== 1 || !accountId" @click="doSuperPolish">
            <el-icon><TrendCharts /></el-icon> 超级擦亮
          </el-button>
        </div>

        <el-table :data="products" v-loading="productLoading" height="calc(100vh - 330px)"
                  row-key="itemId" @selection-change="s => selected = s">
          <el-table-column type="selection" width="44" reserve-selection />
          <el-table-column prop="title" label="商品" min-width="220" show-overflow-tooltip />
          <el-table-column prop="itemId" label="商品ID" width="150" class-name="mono" />
          <el-table-column prop="price" label="价格" width="100">
            <template #default="{ row }"><span class="price-now">¥{{ row.price }}</span></template>
          </el-table-column>
          <el-table-column prop="stock" label="库存" width="80" />
          <el-table-column label="更新时间" width="160">
            <template #default="{ row }">{{ formatTime(row.updatedAt) || '—' }}</template>
          </el-table-column>
        </el-table>
        <el-empty v-if="!productLoading && !products.length"
                  description="该账号暂无已同步的在售商品，请先在「商品管理」同步闲鱼" />
      </el-card>

      <!-- 右：执行结果 -->
      <div class="pl-right">
        <el-card shadow="never">
          <template #header><span>执行结果</span></template>

          <el-empty v-if="!lastResult" description="选择商品后执行擦亮，结果会显示在这里" />

          <template v-else>
            <div class="pl-summary" :class="lastResult.ok ? 'is-ok' : 'is-warn'">
              <div class="pl-summary-main">{{ lastResult.headline }}</div>
              <div class="pl-summary-sub">{{ lastResult.scope }}</div>
            </div>

            <div v-if="lastResult.item" class="pl-item">
              <el-image v-if="lastResult.item.imageUrls?.[0]" :src="lastResult.item.imageUrls[0]"
                        fit="cover" class="pl-item-img" />
              <div class="pl-item-meta">
                <div class="pl-item-title">{{ lastResult.item.title }}</div>
                <div class="pl-item-line">
                  <span class="price-now">¥{{ lastResult.item.price }}</span>
                  <el-tag size="small" :type="lastResult.item.itemStatus === 0 && !lastResult.item.itemDeleted ? 'success' : 'info'">
                    {{ lastResult.item.itemDeleted ? '已删除' : (lastResult.item.itemStatus === 0 ? '在售' : '非在售') }}
                  </el-tag>
                  <span class="pl-item-stat">浏览 {{ lastResult.item.browseCount ?? 0 }}</span>
                  <span class="pl-item-stat">收藏 {{ lastResult.item.favorNum ?? lastResult.item.collectNum ?? 0 }}</span>
                </div>
                <div class="pl-item-line muted">
                  {{ lastResult.item.city || '—' }} · 擦亮于 {{ formatTime(lastResult.raw?.polishedAt) || '—' }}
                </div>
              </div>
            </div>

            <el-descriptions v-if="lastResult.detailRows?.length" :column="2" border size="small"
                             style="margin-top:12px;">
              <el-descriptions-item v-for="d in lastResult.detailRows" :key="d.k" :label="d.k">
                {{ d.v }}
              </el-descriptions-item>
            </el-descriptions>

            <el-collapse style="margin-top:14px;">
              <el-collapse-item title="原始响应 JSON" name="raw">
                <pre class="json-block">{{ JSON.stringify(lastResult.raw, null, 2) }}</pre>
              </el-collapse-item>
            </el-collapse>
          </template>
        </el-card>

        <el-card shadow="never" style="margin-top:14px;">
          <template #header>
            <div class="pl-card-hd">
              <span>最近擦亮记录</span>
              <el-button size="small" text @click="loadLogs">刷新</el-button>
            </div>
          </template>
          <el-table :data="logs" v-loading="logsLoading" height="220" size="small">
            <el-table-column label="时间" width="150">
              <template #default="{ row }">{{ formatTime(row.createdAt || row.polishedAt || row.created_at) }}</template>
            </el-table-column>
            <el-table-column prop="itemId" label="商品ID" min-width="130" class-name="mono" />
            <el-table-column label="结果" width="90">
              <template #default="{ row }">
                <el-tag size="small" :type="isFail(row) ? 'danger' : 'success'">
                  {{ isFail(row) ? '失败' : '成功' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="remark" label="备注" min-width="120" show-overflow-tooltip />
          </el-table>
          <el-empty v-if="!logsLoading && !logs.length" description="暂无记录" />
        </el-card>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import request from '@/api/request'
import { polishItem, batchPolish, superPolish } from '@/api/polish'
import { listAccounts } from '@/api/account'
import { Promotion, RefreshLeft, Grid, TrendCharts } from '@element-plus/icons-vue'

const accounts = ref([])
const accountsLoading = ref(false)
const accountId = ref(null)
const kw = ref('')
const products = ref([])
const productLoading = ref(false)
const selected = ref([])
const loading = ref(false)
const superTimes = ref(3)
const lastResult = ref(null)
const logs = ref([])
const logsLoading = ref(false)

function formatTime(t) {
  if (!t) return ''
  const s = String(t).replace('T', ' ').replace('Z', '')
  const d = new Date(s)
  return isNaN(d.getTime()) ? String(t) : d.toLocaleString('zh-CN', { hour12: false })
}

const isFail = (row) => {
  const st = (row.result || row.status || row.lastResult || '').toUpperCase()
  return st === 'FAILED' || row.success === false
}

onMounted(async () => {
  accountsLoading.value = true
  try {
    const res = await listAccounts()
    accounts.value = res.data || []
    if (accounts.value.length) {
      accountId.value = accounts.value[0].id
      await onAccountChange()
    }
  } catch (e) {
    ElMessage.error('拉账号列表失败')
  } finally {
    accountsLoading.value = false
  }
  loadLogs()
})

async function onAccountChange() {
  selected.value = []
  products.value = []
  lastResult.value = null
  if (!accountId.value) return
  productLoading.value = true
  try {
    const res = await request.get('/products', {
      params: { accountId: accountId.value, status: 'ON_SALE', page: 1, size: 200, keyword: kw.value || undefined }
    })
    products.value = (res.data?.records || res.data || []).filter(p => p.itemId)
  } catch (e) {
    ElMessage.error('拉取商品列表失败')
  } finally {
    productLoading.value = false
  }
}

async function loadLogs() {
  logsLoading.value = true
  try {
    const res = await request.get('/polish/logs', { params: { accountId: accountId.value || undefined, size: 30 } })
    logs.value = res.data?.records || res.data || []
  } catch (e) {
    logs.value = []
  } finally {
    logsLoading.value = false
  }
}

async function doPolish() {
  const itemId = selected.value[0]?.itemId
  if (!accountId.value || !itemId) return ElMessage.warning('请勾选 1 个商品')
  loading.value = true
  try {
    const res = await polishItem(accountId.value, itemId)
    const d = res.data || {}
    const item = d.response?.data?.itemDO || null
    lastResult.value = {
      ok: d.success !== false,
      headline: d.success ? '擦亮成功' : '擦亮已提交，请以详情确认',
      scope: `单擦 · ${item?.title || itemId}`,
      item, raw: d,
      detailRows: item ? [
        { k: '商品ID', v: item.id || itemId },
        { k: '卖家', v: item.userNick || '—' },
        { k: '地区', v: `${item.province || '—'} / ${item.city || '—'}` },
        { k: '取货方式', v: item.onlyTakeSelf ? '仅自提' : (item.onlyInSameCity ? '同城' : '支持邮寄') }
      ] : []
    }
    ElMessage.success(d.success ? '擦亮成功' : '擦亮已发（请看结果面板）')
    loadLogs()
  } catch (e) {
    ElMessage.error('擦亮失败: ' + e.message)
  } finally { loading.value = false }
}

async function doBatchPolish() {
  const itemIds = selected.value.map(p => p.itemId)
  if (!accountId.value || !itemIds.length) return ElMessage.warning('请先勾选商品')
  loading.value = true
  try {
    const res = await batchPolish(accountId.value, itemIds)
    const d = res.data || {}
    lastResult.value = {
      ok: (d.failed ?? 0) === 0,
      headline: `批量擦亮：成功 ${d.success || 0} / ${d.total || itemIds.length}`,
      scope: (d.failed ?? 0) > 0 ? `失败 ${d.failed} 个，详见原始响应` : '全部成功',
      raw: d,
      detailRows: [
        { k: '成功', v: d.success ?? 0 },
        { k: '失败', v: d.failed ?? 0 }
      ]
    }
    ElMessage.success('批量擦亮完成')
    loadLogs()
  } catch (e) {
    ElMessage.error('批量擦亮失败: ' + e.message)
  } finally { loading.value = false }
}

async function doSuperPolish() {
  const itemId = selected.value[0]?.itemId
  if (!accountId.value || !itemId) return ElMessage.warning('超级擦亮请只勾选 1 个商品')
  loading.value = true
  try {
    const res = await superPolish(accountId.value, itemId, superTimes.value)
    const d = res.data || {}
    lastResult.value = {
      ok: (d.failed ?? 0) === 0,
      headline: `超级擦亮：成功 ${d.success || 0} / ${d.times || superTimes.value}`,
      scope: `同一商品连续 ${d.times || superTimes.value} 次，间隔 60s 防风控`,
      item: d.response?.data?.itemDO || null, raw: d
    }
    ElMessage.success('超级擦亮完成')
    loadLogs()
  } catch (e) {
    ElMessage.error('超级擦亮失败: ' + e.message)
  } finally { loading.value = false }
}
</script>

<style scoped>
.pl-headbar {
  display: flex; align-items: center; justify-content: space-between;
  gap: 12px; margin-bottom: 14px; flex-wrap: wrap;
}
.pl-headbar-l { display: flex; align-items: center; gap: 12px; }
.pl-headbar-r { display: flex; align-items: center; gap: 8px; }
.card-chip {
  width: 34px; height: 34px; border-radius: 9px;
  display: flex; align-items: center; justify-content: center;
}
.chip-amber { background: rgba(230,162,60,.14); color: var(--color-warning); }
.card-title { font-size: 15px; font-weight: 600; color: var(--text-1); }
.card-sub { font-size: 12px; color: var(--text-3); margin-top: 3px; }

.pl-grid { display: grid; grid-template-columns: minmax(0, 1.35fr) minmax(360px, 1fr); gap: 14px; align-items: start; }
@media (max-width: 1400px) { .pl-grid { grid-template-columns: 1fr; } }

.pl-card-hd { display: flex; align-items: center; justify-content: space-between; }
.pl-picked { font-size: 12px; color: var(--text-3); }
.pl-actions { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; margin-bottom: 10px; }
.pl-times { font-size: 12px; color: var(--text-3); }

.pl-summary {
  border-radius: 10px; padding: 14px 16px; margin-bottom: 14px;
  border: 1px solid var(--border); background: var(--bg-soft);
}
.pl-summary.is-ok { border-color: rgba(103,194,58,.35); }
.pl-summary.is-warn { border-color: rgba(230,162,60,.4); }
.pl-summary-main { font-size: 16px; font-weight: 600; color: var(--text-1); }
.pl-summary-sub { font-size: 12px; color: var(--text-3); margin-top: 4px; }

.pl-item { display: flex; gap: 12px; align-items: flex-start; }
.pl-item-img { width: 72px; height: 72px; border-radius: 8px; border: 1px solid var(--border); flex-shrink: 0; }
.pl-item-meta { min-width: 0; }
.pl-item-title { font-size: 13px; font-weight: 600; color: var(--text-1); margin-bottom: 6px; word-break: break-all; }
.pl-item-line { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.pl-item-line.muted { font-size: 12px; color: var(--text-3); margin-top: 6px; }
.pl-item-stat { font-size: 12px; color: var(--text-3); }
.price-now { color: var(--color-danger); font-weight: 700; font-size: 15px; }

.json-block {
  background: var(--bg-soft); padding: 14px; border-radius: 8px;
  max-height: 320px; overflow: auto; font-size: 12px; line-height: 1.5;
}
:deep(.mono) { font-family: var(--font-mono, ui-monospace, monospace); font-size: 12px; }
</style>
