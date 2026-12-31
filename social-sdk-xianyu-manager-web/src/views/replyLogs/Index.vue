<template>
  <div class="page-root">
    <el-card shadow="never" style="margin: 0;">
      <!-- 卡片头 -->
      <div class="card-head">
        <div class="card-head-left">
          <div class="card-chip chip-cyan"><el-icon><Document /></el-icon></div>
          <div class="card-head-text">
            <div class="card-title">自动回复日志</div>
            <div class="card-sub">追踪每条自动回复的触发规则、命中状态与对话明细</div>
          </div>
        </div>
      </div>

      <!-- 筛选工具栏 -->
      <div class="page-toolbar">
        <div class="toolbar-left">
          <el-form :inline="true" :model="filterForm" class="filter-bar">
            <el-form-item label="账号">
              <el-select v-model="filterForm.accountId" placeholder="全部账号" clearable style="width: 180px;">
                <el-option v-for="a in accounts" :key="a.id" :label="a.displayName || a.accountName" :value="a.id" />
              </el-select>
            </el-form-item>
            <el-form-item label="类型">
              <el-select v-model="filterForm.replyType" clearable style="width: 120px;">
                <el-option label="关键词" value="KEYWORD" />
                <el-option label="AI" value="AI" />
                <el-option label="兜底" value="AUTO" />
              </el-select>
            </el-form-item>
            <el-form-item label="匹配">
              <el-select v-model="filterForm.matched" clearable style="width: 100px;">
                <el-option label="命中" :value="true" />
                <el-option label="未命中" :value="false" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="loadLogs">查询</el-button>
              <el-button @click="resetFilter">重置</el-button>
            </el-form-item>
          </el-form>
        </div>
      </div>

      <el-table :data="logs" stripe v-loading="loading">
        <el-table-column prop="id" label="ID" width="60" />
        <el-table-column label="账号" width="120">
          <template #default="{ row }">
            {{ getAccountName(row.accountId) }}
          </template>
        </el-table-column>
        <el-table-column label="类型" width="80">
          <template #default="{ row }">
            <el-tag size="small" :type="{ KEYWORD: 'success', AI: 'primary', AUTO: 'warning' }[row.replyType] || 'info'">
              {{ { KEYWORD: '关键词', AI: 'AI', AUTO: '兜底' }[row.replyType] || row.replyType || '-' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="ruleName" label="规则" width="120" show-overflow-tooltip />
        <el-table-column prop="keyword" label="关键词" width="100" show-overflow-tooltip />
        <el-table-column label="买家消息" min-width="200" :show-overflow-tooltip="{ popperClass: 'cell-overflow-tip' }">
          <template #default="{ row }">
            <div v-if="isJsonCard(row.buyerMessage)" class="card-cell" :class="'card-kind-' + (parseJsonCard(row.buyerMessage).kind || 'raw')">
              <template v-if="parseJsonCard(row.buyerMessage).kind === 'tip' || parseJsonCard(row.buyerMessage).kind === 'call'">{{ parseJsonCard(row.buyerMessage).text }}</template>
              <template v-else-if="parseJsonCard(row.buyerMessage).kind === 'text'">
                <div v-if="parseJsonCard(row.buyerMessage).title" class="card-title">{{ parseJsonCard(row.buyerMessage).title }}</div>
                <div class="card-text">{{ parseJsonCard(row.buyerMessage).text }}</div>
              </template>
              <template v-else-if="parseJsonCard(row.buyerMessage).kind === 'card'">
                <div v-if="parseJsonCard(row.buyerMessage).title" class="card-title">{{ parseJsonCard(row.buyerMessage).title }}</div>
                <div v-if="parseJsonCard(row.buyerMessage).subtitle" class="card-subtitle">{{ parseJsonCard(row.buyerMessage).subtitle }}</div>
                <div v-if="parseJsonCard(row.buyerMessage).desc" class="card-text">{{ parseJsonCard(row.buyerMessage).desc }}</div>
                <span v-if="parseJsonCard(row.buyerMessage).buttonText" class="card-btn-text">{{ parseJsonCard(row.buyerMessage).buttonText }}</span>
              </template>
              <span v-else>[卡片消息]</span>
            </div>
            <span v-else>{{ displayPlain(row.buyerMessage) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="回复内容" min-width="200" :show-overflow-tooltip="{ popperClass: 'cell-overflow-tip' }">
          <template #default="{ row }">
            <span>{{ displayReply(row.replyText) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="80">
          <template #default="{ row }">
            <el-tag size="small" :type="row.matched ? 'success' : 'danger'">
              {{ row.matched ? '命中' : '未命中' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="时间" width="180">
          <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
        </el-table-column>
        <template #empty><el-empty description="暂无回复日志" /></template>
      </el-table>

      <div style="margin-top: 16px; display: flex; justify-content: flex-end;">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="size"
          :total="total"
          layout="total, prev, pager, next"
          @current-change="loadLogs"
        />
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { Document, Refresh, Search } from '@element-plus/icons-vue'
import { listAccounts } from '@/api/account'
import { listReplyLogs } from '@/api/replyLogs'

const logs = ref([])
const accounts = ref([])
const loading = ref(false)
const page = ref(1)
const size = ref(20)
const total = ref(0)

const filterForm = reactive({ accountId: null, replyType: null, matched: null })

function formatTime(t) {
  if (!t) return '—'
  return t.replace('T', ' ').substring(0, 19)
}

function getAccountName(id) {
  if (!id) return '-'
  const a = accounts.value.find(x => x.id === id)
  return a ? (a.displayName || a.accountName) : `账号${id}`
}

// ---------- 卡片消息解析（与消息页保持一致）----------
function isJsonCard(content) {
  if (!content || typeof content !== 'string') return false
  const t = content.trim()
  if (!t.startsWith('{') || !t.endsWith('}')) return false
  try {
    const obj = JSON.parse(t)
    return obj && typeof obj === 'object' && !Array.isArray(obj) && Object.keys(obj).length > 0
  } catch {
    return false
  }
}

function stripHtml(s) {
  if (!s) return ''
  const el = document.createElement('div')
  el.innerHTML = String(s).replace(/<[^>]+>/g, ' ')
  return el.textContent.replace(/\s+/g, ' ').trim()
}

function parseJsonCard(content) {
  const fb = { kind: 'raw', title: '', subtitle: '', desc: '', text: '', callDuration: '' }
  if (!content || typeof content !== 'string') return fb
  let obj
  try { obj = JSON.parse(content) } catch { return fb }
  if (!obj || typeof obj !== 'object') return fb
  if (obj.tip && typeof obj.tip === 'object' && obj.tip.tip) return { ...fb, kind: 'tip', text: stripHtml(String(obj.tip.tip)) }
  if (obj.textCard && typeof obj.textCard === 'object') {
    const t = stripHtml(obj.textCard.title || '')
    const c = stripHtml(obj.textCard.content || obj.textCard.text || '')
    if (c || t) return { ...fb, kind: 'text', title: t, text: c }
  }
  if (obj.rtc && typeof obj.rtc === 'object') {
    const d = obj.rtc.callDuration || obj.rtc.duration || obj.rtc.durationSec
    if (d != null) {
      const sec = Math.max(0, Math.round(Number(d) || 0))
      const mm = String(Math.floor(sec / 60)).padStart(2, '0')
      const ss = String(sec % 60).padStart(2, '0')
      return { ...fb, kind: 'call', text: `通话时长 ${mm}:${ss}` }
    }
  }
  if (obj.dxCard && typeof obj.dxCard === 'object') {
    const item = obj.dxCard.item && obj.dxCard.item.main ? obj.dxCard.item.main : (obj.dxCard.item || {})
    const main = item.exContent || item
    if (main && typeof main === 'object') {
      const btn = main.button && typeof main.button === 'object' ? main.button : {}
      const title = main.title || main.header || ''
      const subtitle = main.subTitle || main.desc || main.description || ''
      const desc = main.content || main.text || main.message || main.body || ''
      const buttonText = btn.text || btn.actionText || btn.label || ''
      if (title || subtitle || desc || buttonText) return { ...fb, kind: 'card', title, subtitle, desc, text: desc, buttonText }
    }
  }
  if (obj.streamStruct && typeof obj.streamStruct === 'object') {
    const q = obj.streamStruct.streamParams && (obj.streamStruct.streamParams.query || obj.streamStruct.streamParams.prompt) || obj.streamStruct.text || ''
    if (q) return { ...fb, kind: 'text', text: String(q) }
  }
  // 通用兜底
  for (const [k, v] of Object.entries(obj)) {
    if (k === 'contentType') continue
    if (typeof v === 'string' && v.trim()) return { ...fb, kind: 'text', text: v.trim() }
    if (v && typeof v === 'object') {
      for (const [k2, v2] of Object.entries(v)) {
        if (typeof v2 === 'string' && v2.trim() && !['contentType'].includes(k2)) return { ...fb, kind: 'text', text: v2.trim() }
      }
    }
  }
  return fb
}

function displayPlain(text) {
  if (!text) return '—'
  return /<[a-z][\s\S]*>/i.test(text) ? stripHtml(text) || '—' : text
}

function displayReply(text) {
  if (!text) return '—'
  if (isJsonCard(text)) {
    const card = parseJsonCard(text)
    if (card.kind === 'tip' || card.kind === 'call') return card.text
    if (card.kind === 'text') return card.title ? `[${card.title}] ${card.text}` : card.text
    if (card.kind === 'card') {
      const parts = [card.title, card.subtitle || card.desc, card.buttonText ? `[${card.buttonText}]` : ''].filter(Boolean)
      return parts.join(' · ') || '[卡片消息]'
    }
    return '[卡片消息]'
  }
  return displayPlain(text)
}

async function loadAccounts() {
  try {
    const res = await listAccounts()
    if (res.success) {
      accounts.value = Array.isArray(res.data) ? res.data : (res.data?.records || [])
    }
  } catch (e) { console.warn('[api] loadAccounts failed', e); }
}

async function loadLogs() {
  loading.value = true
  try {
    const params = { page: page.value, size: size.value }
    if (filterForm.accountId) params.accountId = filterForm.accountId
    if (filterForm.replyType) params.replyType = filterForm.replyType
    if (filterForm.matched !== null && filterForm.matched !== undefined) params.matched = filterForm.matched
    const res = await listReplyLogs(params)
    if (res.success) {
      logs.value = res.data.records || []
      total.value = res.data.total || 0
    }
  } catch (e) { console.warn('[api] loadLogs failed', e); }
  finally { loading.value = false }
}

function resetFilter() {
  filterForm.accountId = null
  filterForm.replyType = null
  filterForm.matched = null
  page.value = 1
  loadLogs()
}

onMounted(async () => {
  await loadAccounts()
  await loadLogs()
})
</script>

<style scoped>
.filter-bar :deep(.el-form-item) {
  margin-bottom: 0;
}
.card-cell { display: flex; flex-direction: column; gap: 2px; max-width: 100%; overflow: hidden; }
.card-cell .card-title { font-size: 13px; font-weight: 600; color: var(--text-1, #1f2937); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.card-cell .card-subtitle { font-size: 12px; color: var(--text-2, #6b7280); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.card-cell .card-text { font-size: 12px; color: var(--text-2, #6b7280); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.card-cell .card-btn-text { display: inline-block; align-self: flex-start; margin-top: 2px; font-size: 11px; padding: 0 8px; line-height: 20px; border-radius: 10px; color: #0e7490; background: #ecfeff; border: 1px solid #a5f3fc; }
</style>
