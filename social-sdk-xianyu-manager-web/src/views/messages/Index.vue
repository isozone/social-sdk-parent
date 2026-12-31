<template>
  <div class="page-root">
  <!-- 顶部工具栏：账号、同步按钮始终可见 -->
  <div class="top-toolbar">
    <el-select v-model="selectedAccount" placeholder="选择账号" @change="onAccountChange" style="width: 180px;" size="default">
      <el-option v-for="a in accounts" :key="a.id" :label="a.accountName || a.displayName" :value="a.id" />
    </el-select>
    <el-button type="primary" :loading="syncing" @click="handleSyncNow">
      {{ syncing ? '同步中...' : '同步消息' }}
    </el-button>
    <el-tag v-if="selectedAccount" type="success" effect="plain" class="countdown-tag">
      <el-icon><Loading /></el-icon>
      {{ countdown }}s
    </el-tag>
  </div>

  <div class="message-container">
    <el-row :gutter="0" class="chat-row">
      <!-- 左栏：会话列表 -->
      <el-col :span="6">
        <div class="session-list">
          <div class="session-list-header">
            <span class="title">会话列表</span>
            <el-badge :value="unreadSet.size" :hidden="unreadSet.size === 0" />
          </div>
          <div class="session-search">
            <el-input v-model="searchText" placeholder="搜索会话" size="small" clearable :prefix-icon="Search" />
          </div>
          <div class="session-list-body">
            <div v-if="filteredSessions.length === 0" class="empty-tip">
              暂无会话
            </div>
            <div
              v-for="s in filteredSessions" :key="s.sessionId"
              class="session-item"
              :class="{ active: s.sessionId === selectedSession, unread: unreadSet.has(s.sessionId) }"
              @click="selectSession(s)"
            >
              <el-badge :is-dot="unreadSet.has(s.sessionId)">
                <el-avatar :size="44" :src="s.counterpartyAvatar || ''">
                  {{ avatarText(s.counterpartyName || s.counterpartyId) }}
                </el-avatar>
              </el-badge>
              <div class="session-info">
                <div class="session-row-1">
                  <span class="name">{{ s.counterpartyName || s.counterpartyId || '未知用户' }}<span v-if="takeoverMap[s.sessionId]" class="tag-takeover">人工接管</span></span>
                  <span class="time">{{ formatTime(s.lastTime) }}</span>
                </div>
                <div class="session-row-2">
                  <span class="last-msg">
                    {{ sessionPreview(s) }}
                  </span>
                </div>
              </div>
            </div>
          </div>
        </div>
      </el-col>

      <!-- 右栏：聊天窗口 -->
      <el-col :span="18">
        <div class="chat-panel">
          <!-- 聊天头部 -->
          <div class="chat-header" v-if="selectedSession">
            <div class="chat-title">
              <span class="name">{{ selectedSessionData.counterpartyName || '未选择会话' }}</span>
              <span class="status" v-if="selectedSessionData.lastTime">最后消息 {{ formatTime(selectedSessionData.lastTime) }}</span>
            </div>
            <div class="chat-header-actions" v-if="takeoverMap[selectedSession]">
              <span class="tag-takeover">人工接管中{{ takeoverMap[selectedSession] ? '，至 ' + formatTime(takeoverMap[selectedSession]) : '' }}</span>
              <el-button size="small" type="warning" plain @click="releaseSessionTakeover">解除接管</el-button>
            </div>
          </div>
          <div class="chat-header empty" v-else>
            <span>请从左侧选择会话</span>
          </div>

          <!-- 消息列表 -->
          <div ref="chatBoxRef" class="chat-messages">
            <div v-if="!selectedSession" class="chat-empty">
              <el-empty description="请先选择一个会话开始聊天" />
            </div>
            <div v-else class="messages-list">
              <div
                v-for="msg in messages" :key="msg.id"
                class="msg-wrapper"
                :class="{ mine: msg.direction === 'OUTGOING' }"
              >
                <div class="msg-time" v-if="msg.messageTime">
                  <span>{{ formatTime(msg.messageTime) }}</span>
                </div>
                <div class="msg-row">
                  <el-avatar v-if="msg.direction === 'INCOMING'" :size="32">
                    {{ avatarText(selectedSessionData.counterpartyName || selectedSessionData.counterpartyId || '') }}
                  </el-avatar>
                  <div class="bubble">
                    <div v-if="isJsonCard(msg.content)" class="bubble-card" :class="'card-kind-' + (parseJsonCard(msg.content).kind || 'raw')">
                      <!-- tip：交易状态提示，居中灰字 -->
                      <div v-if="parseJsonCard(msg.content).kind === 'tip'" class="card-tip">{{ parseJsonCard(msg.content).text }}</div>
                      <!-- call：通话记录 -->
                      <div v-else-if="parseJsonCard(msg.content).kind === 'call'" class="card-tip">{{ parseJsonCard(msg.content).text }}</div>
                      <!-- text：纯文本 / AI 流式回复 -->
                      <template v-else-if="parseJsonCard(msg.content).kind === 'text'">
                        <div v-if="parseJsonCard(msg.content).title" class="card-title">{{ parseJsonCard(msg.content).title }}</div>
                        <div class="bubble-text">{{ parseJsonCard(msg.content).text }}</div>
                      </template>
                      <!-- card：dxCard / 通用卡片 -->
                      <template v-else-if="parseJsonCard(msg.content).kind === 'card'">
                        <div v-if="parseJsonCard(msg.content).title" class="card-title">{{ parseJsonCard(msg.content).title }}</div>
                        <div v-if="parseJsonCard(msg.content).subtitle" class="card-subtitle">{{ parseJsonCard(msg.content).subtitle }}</div>
                        <img v-if="parseJsonCard(msg.content).leftImg" :src="parseJsonCard(msg.content).leftImg" class="card-left-img" />
                        <div v-if="parseJsonCard(msg.content).desc" class="card-desc">{{ parseJsonCard(msg.content).desc }}</div>
                        <el-button
                          v-if="parseJsonCard(msg.content).buttonText"
                          size="small"
                          :color="parseJsonCard(msg.content).buttonBgColor || 'var(--brand)'"
                          class="card-btn"
                          @click="openMedia(parseJsonCard(msg.content).targetUrl)"
                        >{{ parseJsonCard(msg.content).buttonText }}</el-button>
                      </template>
                      <!-- 兜底：解析不出时显示 [卡片消息] 而不是原始 JSON -->
                      <div v-else class="card-raw">[卡片消息]</div>
                    </div>
                    <div class="bubble-text" v-else-if="msg.msgType === 'TEXT'">{{ msg.content || '[空消息]' }}</div>
                    <img v-else-if="msg.msgType === 'IMAGE'" :src="msg.content" alt="图片" class="bubble-img" @click="openMedia(msg.content)" />
                    <video v-else-if="msg.msgType === 'VIDEO'" :src="msg.content" controls class="bubble-img"></video>
                    <div class="bubble-text" v-else>{{ msg.content || '[空消息]' }}</div>
                    <el-tag v-if="msg.autoReply" size="small" type="warning" effect="plain" class="auto-reply-tag">自动回复</el-tag>
                  </div>
                  <el-avatar v-if="msg.direction === 'OUTGOING'" :size="32">我</el-avatar>
                </div>
              </div>
            </div>
          </div>

          <!-- 输入框 -->
          <div class="chat-input">
            <div class="quick-reply-bar">
              <span class="quick-reply-label">
                <el-icon><ChatDotRound /></el-icon>快捷话术
              </span>
              <el-select
                v-model="quickReplyPlaceholder"
                placeholder="选择常用话术，选中即填入输入框"
                size="small"
                clearable
                popper-class="quick-reply-popper"
                :disabled="!selectedSession"
                @change="applyQuickReply"
              >
                <el-option v-for="s in QUICK_REPLIES" :key="s" :label="s" :value="s">
                  <span class="quick-reply-opt">{{ s }}</span>
                </el-option>
              </el-select>
              <span class="quick-reply-tip">选中即填入输入框，可再编辑后发送</span>
            </div>
            <el-input
              v-model="newMessage"
              type="textarea"
              :rows="3"
              placeholder="输入消息，按 Enter 发送（Shift+Enter 换行）"
              @keydown.enter="onEnterKey"
              :disabled="!selectedSession"
            />
            <div class="input-footer">
              <span class="tip">Enter 发送 | Shift+Enter 换行</span>
              <el-button type="primary" :loading="sending" :disabled="!newMessage.trim() || !selectedSession || sending" @click="handleSend">发送</el-button>
            </div>
          </div>
        </div>
      </el-col>
    </el-row>
  </div>
  </div>
</template>

<script setup>
import { ref, onMounted, nextTick, watch, onUnmounted, computed } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Loading, Search } from '@element-plus/icons-vue'
import api from '@/api/request'
import { listPausedTakeovers, releaseTakeover } from '@/api/takeover'
const route = useRoute()

const accounts = ref([])
const sessions = ref([])
const messages = ref([])
const selectedAccount = ref(null)
const selectedSession = ref('')
const newMessage = ref('')
// 快捷话术：卖家用预话术一键填入输入框，可再编辑后发送（不直接发，避免误触）
const quickReplyPlaceholder = ref('')
const QUICK_REPLIES = [
  '亲，您好！请问有什么可以帮您的？',
  '亲，您下单后我们会尽快为您发货，请耐心等待～',
  '亲，您的订单已经发货，请注意查收哦～',
  '亲，如果您收到商品满意的话，麻烦帮忙给个好评，非常感谢！🙏',
  '亲，有什么问题随时联系我，祝您使用愉快！',
  '亲，确认收货后有任何问题都可以联系我们售后，感谢支持！'
]
function applyQuickReply(val) {
  if (!val) return
  newMessage.value = val
  quickReplyPlaceholder.value = ''  // 清空选中态，避免重复点同一条不触发 change
}
const syncing = ref(false)
const sending = ref(false)
const chatBoxRef = ref(null)
const searchText = ref('')

// 搜索过滤会话
const filteredSessions = computed(() => {
  if (!searchText.value) return sessions.value
  const kw = searchText.value.toLowerCase()
  return sessions.value.filter(s =>
    (s.counterpartyName || '').toLowerCase().includes(kw) ||
    (s.counterpartyId || '').toLowerCase().includes(kw) ||
    sessionPreview(s).toLowerCase().includes(kw)
  )
})

function openMedia(url) {
  if (url) window.open(url, '_blank')
}

// 判断 content 是否为 JSON 卡片（dxCard/textCard/tip/rtc/streamStruct 等）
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
  // 去掉 HTML 标签与实体，还原纯文本
  const el = document.createElement('div')
  el.innerHTML = String(s).replace(/<\/?[^>]+>/g, ' ')
  return el.textContent.replace(/\s+/g, ' ').trim()
}

function parseJsonCard(content) {
  const fallback = { kind: 'raw', title: '', subtitle: '', desc: '', buttonText: '', buttonBgColor: '', buttonFontColor: '', targetUrl: '', leftImg: '', text: '', callDuration: '', hasContent: false }
  if (!content || typeof content !== 'string') return fallback
  let obj
  try { obj = JSON.parse(content) } catch { return fallback }
  if (!obj || typeof obj !== 'object') return fallback

  // 按已知卡片结构做针对性解析，优先级高于通用展平
  // 1) 交易提示 tip（contentType 14）：{"tip":{"tip":"..."}}
  if (obj.tip && typeof obj.tip === 'object' && obj.tip.tip) {
    return { ...fallback, kind: 'tip', text: stripHtml(String(obj.tip.tip)), hasContent: true }
  }
  // 2) 纯文本卡（contentType 6）：textCard.content 常带 HTML 富文本
  if (obj.textCard && typeof obj.textCard === 'object') {
    const titlePlain = stripHtml(obj.textCard.title || '')
    const raw = obj.textCard.content || obj.textCard.text || ''
    const plain = stripHtml(raw)
    if (plain || titlePlain) return { ...fallback, kind: 'text', title: titlePlain, text: plain, hasContent: true }
  }
  // 3) 通话记录（contentType 18）：rtc
  if (obj.rtc && typeof obj.rtc === 'object') {
    const d = obj.rtc.callDuration || obj.rtc.duration || obj.rtc.durationSec
    if (d != null) {
      const sec = Math.max(0, Math.round(Number(d) || 0))
      const mm = String(Math.floor(sec / 60)).padStart(2, '0')
      const ss = String(sec % 60).padStart(2, '0')
      return { ...fallback, kind: 'call', text: '通话时长 ' + mm + ':' + ss, hasContent: true }
    }
  }
  // 4) dxCard 结构（contentType 25/26/28/40 等）：dxCard.item.main.exContent
  if (obj.dxCard && typeof obj.dxCard === 'object') {
    const dxMain = (obj.dxCard.item && obj.dxCard.item.main) || obj.dxCard.item || {}
    const ex = dxMain.exContent || dxMain
    if (ex && typeof ex === 'object') {
      const title = ex.title || ex.header || ''
      // desc 兼容多种 key：desc/subTitle/sub_title/content/description/summary/text/message
      const subtitle = ex.subTitle || ex.desc || ex.description || ex.summary || ''
      const desc = ex.content || ex.text || ex.message || ex.body || ''
      const btn = ex.button && typeof ex.button === 'object' ? ex.button : {}
      const buttonText = btn.text || btn.actionText || btn.label || (ex.clickParam && ex.clickParam.args && ex.clickParam.args.button_text) || ''
      const buttonBgColor = btn.bgColor || btn.color || btn.buttonColor || ''
      const buttonFontColor = btn.fontColor || btn.buttonFontColor || ''
      let targetUrl = btn.targetUrl || btn.url || btn.jumpUrl || ex.targetUrl || ex.actionUrl || ''
      // 闲鱼常用 intent 跳转结构：intent.page.jumpUrl
      if (!targetUrl && btn.intent && btn.intent.page && btn.intent.page.jumpUrl) targetUrl = btn.intent.page.jumpUrl
      if (!targetUrl && ex.intent && ex.intent.page && ex.intent.page.jumpUrl) targetUrl = ex.intent.page.jumpUrl
      const leftImg = btn.leftImg || ex.leftImg || ex.img || ex.icon || ex.avatar || ex.thumbnail || ''
      const hasContent = !!(title || subtitle || desc || buttonText || leftImg)
      return { ...fallback, kind: 'card', title: title || '', subtitle: subtitle || '', desc: desc || '', buttonText: buttonText || '', buttonBgColor: buttonBgColor || '', buttonFontColor: buttonFontColor || '', targetUrl: targetUrl || '', leftImg: leftImg || '', hasContent }
    }
  }
  // 5) AI 流式回复（contentType 40 等）：streamStruct / pieces
  if (obj.streamStruct && typeof obj.streamStruct === 'object') {
    const ss = obj.streamStruct
    const query = (ss.streamParams && (ss.streamParams.query || ss.streamParams.prompt)) || ss.text || ss.content || ''
    const pieces = extractStreamText(obj)
    const txt = (pieces || String(query || '')).trim()
    if (txt) return { ...fallback, kind: 'text', text: txt, hasContent: true }
    if (ss.status === 'STREAMING') return { ...fallback, kind: 'text', text: '[AI 回复生成中…]', hasContent: true }
  }
  const streamText = extractStreamText(obj)
  if (streamText) return { ...fallback, kind: 'text', text: streamText, hasContent: true }

  // 6) 兜底：通用展平提取 title/副标题/按钮
  const generic = extractGeneric(obj)
  if (generic.hasContent) return { ...fallback, ...generic, kind: 'card' }

  // 7) 完全解析不出 → 标记为原始卡片，前端展示 [卡片消息]
  return { ...fallback, hasContent: false }
}

// 从 AI 流式结构里抽取纯文本回复
function extractStreamText(obj) {
  const arr = obj.streamStruct && (obj.streamStruct.pieces || obj.streamStruct.items || obj.streamStruct.parts)
  if (Array.isArray(arr)) {
    const txt = arr.map(p => (p && typeof p === 'object') ? (p.text || p.content || p.value || '') : (p || '')).join('').trim()
    if (txt) return txt
  }
  const t = (obj.streamStruct && obj.streamStruct.text) || (obj.streamStruct && obj.streamStruct.content) || (obj.streamText && obj.streamText.text)
  if (t) return String(t).trim()
  return ''
}

// 通用展平：收集叶子值，按 key 归类
function extractGeneric(obj) {
  const empty = { title: '', subtitle: '', desc: '', buttonText: '', buttonBgColor: '', targetUrl: '', leftImg: '', hasContent: false }
  const leaves = []
  const walk = (node, depth = 0) => {
    if (depth > 12) return
    if (Array.isArray(node)) {
      node.forEach((item, i) => {
        if (item && typeof item === 'object') walk(item, depth + 1)
        else leaves.push({ key: '[' + i + ']', value: item })
      })
    } else if (node && typeof node === 'object') {
      for (const [k, v] of Object.entries(node)) {
        if (v && typeof v === 'object') walk(v, depth + 1)
        else leaves.push({ key: k, value: v })
      }
    }
  }
  walk(obj)
  const byKey = {}
  for (const { key, value } of leaves) {
    const k = key.toLowerCase()
    if (!byKey[k]) byKey[k] = []
    byKey[k].push(value)
  }
  const pick = (...keys) => {
    for (const k of keys) {
      const arr = byKey[k.toLowerCase()]
      if (arr && arr.length > 0) {
        const s = arr.find(v => typeof v === 'string' && v.trim())
        if (s) return s.trim()
        const n = arr.find(v => typeof v === 'number')
        if (n != null) return String(n)
      }
    }
    return ''
  }
  const title = pick('title', 'name', 'subject', 'headline', 'header')
  const subtitle = pick('subtitle', 'sub_title', 'desc', 'description', 'summary')
  const desc = pick('body', 'remark', 'note', 'footer')
  const buttonText = pick('buttontext', 'btnText', 'btn', 'actionText', 'label', 'button')
  const buttonBgColor = pick('buttonBgColor', 'bgcolor', 'color', 'buttonColor')
  const targetUrl = pick('targetUrl', 'url', 'link', 'href', 'jumpUrl', 'actionUrl', 'target')
  const leftImg = pick('leftImg', 'img', 'image', 'icon', 'avatar', 'pic', 'thumbnail')
  const hasContent = !!(title || subtitle || desc || buttonText || leftImg)
  return { ...empty, title, subtitle, desc, buttonText, buttonBgColor, targetUrl, leftImg, hasContent }
}

// 会话列表预览：把 JSON 卡片摘要成人类可读文案，避免直接外显原始 JSON
function sessionPreview(s) {
  if (!s) return ''
  const ct = s.contentType || ''
  if (ct === 'IMAGE') return '[图片]'
  if (ct === 'VIDEO') return '[视频]'
  if (ct === 'AUDIO') return '[语音]'
  if (ct === 'FILE') return '[文件]'
  if (ct === 'SYSTEM') return '[系统消息]'
  const c = s.lastContent || ''
  if (!c) return '无消息'
  if (isJsonCard(c)) {
    const card = parseJsonCard(c)
    if (card.kind === 'tip') return card.text
    if (card.kind === 'call') return card.text
    if (card.kind === 'text') return card.text.slice(0, 60)
    if (card.hasContent) return card.title || card.subtitle || card.desc || '[卡片]'
    return '[卡片消息]'
  }
  return c
}

const syncMsg = ref('')

let syncMsgTimer = null

const selectedSessionData = ref({ counterpartyName: '', lastContent: '' })

// 会话最后消息时间缓存（用于检测新消息到达 -> 未读标红）
const sessionLastTimeCache = ref({})
// 未读会话 id 集合
const unreadSet = ref(new Set())

// 人工接管：当前账号处于自动回复暂停中的会话集合（sessionId -> pauseUntil 文本）
const takeoverMap = ref({})

// ==================== 工具函数 ====================

function formatTime(t) {
  if (!t) return ''
  const str = String(t)
  if (str.includes('T')) return str.replace('T', ' ').substring(0, 16)
  return str.substring(0, 16)
}

function avatarText(name) {
  const str = String(name || '').trim()
  return str ? str.slice(0, 1) : '?'
}

function scrollToBottom() {
  nextTick(() => {
    if (chatBoxRef.value) {
      chatBoxRef.value.scrollTop = chatBoxRef.value.scrollHeight
    }
  })
}

// 前端兜底分组：/sessions 为空时从 /messages/list 重建会话列表。
// 关键修复（Bug C）：之前 peerName/peerAvatar/peerId 只在 INCOMING 时取，OUTGOING 时回退 old/''。
// 当会话最新一条是 OUTGOING（自己发的），peerName 会变成空字符串 → 列表显示"未知用户"。
// 修复思路：peer 信息在 INCOMING 消息上「累积填充」，OUTGOING 消息只更新 lastContent/lastTime/direction，
// 不覆盖已找到的 peer 信息。这样即使最新一条是自己发的，也能正确显示对方名/头像。
function buildSessionsFromMessages(rows) {
  const map = new Map()
  for (const msg of rows || []) {
    if (!msg?.sessionId) continue
    const old = map.get(msg.sessionId) || {
      sessionId: msg.sessionId,
      counterpartyName: '',
      counterpartyId: '',
      counterpartyAvatar: '',
      lastContent: '',
      contentType: 'TEXT',
      lastTime: '',
      direction: msg.direction
    }
    const oldTime = old.lastTime || ''
    const msgTime = msg.messageTime ? String(msg.messageTime) : ''

    // INCOMING 消息：累积填充 peer 信息（不覆盖已有非空值，保留最早找到的稳定展示）
    if (msg.direction === 'INCOMING') {
      if (!old.counterpartyName) old.counterpartyName = msg.senderName || msg.senderId || ''
      if (!old.counterpartyId) old.counterpartyId = msg.senderId || ''
      if (!old.counterpartyAvatar) old.counterpartyAvatar = msg.senderAvatar || ''
    }

    // 更新「最后消息」字段：只在 msgTime 更新时刷新（按时间排序，最新覆盖）
    if (!oldTime || msgTime >= oldTime) {
      old.lastContent = msg.content
      old.contentType = msg.msgType || 'TEXT'
      old.lastTime = msgTime
      old.direction = msg.direction
    }

    map.set(msg.sessionId, old)
  }
  // 兜底：peerName 仍空时优先用 peerId，再不行显示"未知用户"
  for (const s of map.values()) {
    if (!s.counterpartyName) s.counterpartyName = s.counterpartyId || '未知用户'
  }
  return Array.from(map.values())
}

// ==================== 数据加载 ====================

async function loadAccounts() {
  try {
    const res = await api.get('/accounts')
    if (res.success) accounts.value = res.data
  } catch (e) { console.warn('[api] loadAccounts failed', e); }
}

async function loadSessions() {
  if (!selectedAccount.value) return
  const prevSelected = selectedSession.value
  try {
    // 会话摘要由后端按 sessionId 聚合，并且优先返回对方(INCOMING)用户信息；
    // 不能在前端用最新消息 senderName 推断，否则最后一条是自己发出时会展示自己的账号名。
    const res = await api.get('/messages/sessions', { params: { accountId: selectedAccount.value } })
    let list = res.success && Array.isArray(res.data) ? res.data : []

    // 兜底：如果 /sessions 为空，再拉 /messages/list 从本地已同步消息前端分组。
    // 这样可以直接区分：/list 有数据就是页面聚合展示问题；/list 也为空就是同步没入库。
    if (list.length === 0) {
      const localRes = await api.get('/messages/list', { params: { accountId: selectedAccount.value, limit: 500 } })
      if (localRes.success && Array.isArray(localRes.data) && localRes.data.length > 0) {
        list = buildSessionsFromMessages(localRes.data)
      }
    }

    // 按最后消息时间倒序（最新的在前面）
    list.sort((a, b) => {
      const ta = a.lastTime || ''
      const tb = b.lastTime || ''
      return tb.localeCompare(ta)
    })
    // 检测新消息 -> 未读标红（当前选中会话不标红）
    const newUnread = new Set(unreadSet.value)
    for (const s of list) {
      const sid = s.sessionId
      const newTime = s.lastTime || ''
      const cached = sessionLastTimeCache.value[sid]
      if (cached !== undefined && newTime > cached && sid !== selectedSession.value) {
        newUnread.add(sid)
      }
      sessionLastTimeCache.value[sid] = newTime
    }
    unreadSet.value = newUnread
    sessions.value = list
    loadTakeovers()
    // 保持之前选中的会话，或选第一个
    if (prevSelected && list.find(s => s.sessionId === prevSelected)) {
      const found = list.find(s => s.sessionId === prevSelected)
      selectedSession.value = prevSelected
      selectedSessionData.value = found
    } else if (list.length > 0) {
      selectSession(list[0])
    } else {
      selectedSession.value = ''
      selectedSessionData.value = { counterpartyName: '', lastContent: '' }
    }
  } catch (e) {
    sessions.value = []
  }
}

async function loadHistory() {
  if (!selectedAccount.value || !selectedSession.value) return
  try {
    const res = await api.get('/messages/history', {
      params: { accountId: selectedAccount.value, sessionId: selectedSession.value, limit: 50 }
    })
    if (res.success) {
      // 后端 selectBySession 已按 message_time ASC 返回（最老在前、最新在后），
      // 不再 reverse，直接渲染：最新消息在底部，与闲鱼客户端顺序一致。
      const list = Array.isArray(res.data) ? [...res.data] : []
      // 兜底：再按 messageTime 升序排一次，避免同时间戳乱序
      list.sort((a, b) => {
        const ta = a.messageTime ? String(a.messageTime) : ''
        const tb = b.messageTime ? String(b.messageTime) : ''
        if (ta === tb) return (a.id || 0) - (b.id || 0)
        return ta.localeCompare(tb)
      })
      messages.value = list
      setTimeout(() => scrollToBottom(), 100)
    }
  } catch (e) {
    messages.value = []
  }
}

// ==================== 事件处理 ====================

function onAccountChange() {
  loadSessions()
}

function selectSession(s) {
  selectedSession.value = s.sessionId
  selectedSessionData.value = s
  // 清除该会话未读标记
  if (unreadSet.value.has(s.sessionId)) {
    const n = new Set(unreadSet.value)
    n.delete(s.sessionId)
    unreadSet.value = n
  }
  // loadHistory 由下方 watch(selectedSession) 统一触发，避免重复请求
}

async function handleSyncNow() {
  if (!selectedAccount.value) {
    ElMessage.warning('请先选择账号')
    return
  }
  syncing.value = true
  syncMsg.value = '同步中...'
  try {
    // 调单账号同步接口（比 syncNow 全账号更轻量）
    const res = await api.post('/messages/sync', null, { params: { accountId: selectedAccount.value } })
    if (res.success) {
      syncMsg.value = '同步成功'
      ElMessage.success('同步完成')
      await loadSessions()
      if (selectedSession.value) await loadHistory()
    } else {
      syncMsg.value = '同步失败：' + (res.message || '请重试')
      ElMessage.error(syncMsg.value)
    }
  } catch (e) {
    syncMsg.value = '错误: ' + (e?.response?.data?.message || e?.message || '请重试')
    ElMessage.error('同步失败：' + syncMsg.value)
  } finally {
    syncing.value = false
    if (syncMsgTimer) clearTimeout(syncMsgTimer)
    syncMsgTimer = setTimeout(() => { syncMsg.value = '' }, 3000)
  }
}

function onEnterKey(e) {
  if (e.shiftKey) return // Shift+Enter 保留默认换行行为
  e.preventDefault()
  handleSend()
}

async function handleSend() {
  if (sending.value) return
  if (!selectedAccount.value || !selectedSession.value || !newMessage.value.trim()) return
  sending.value = true
  try {
    await api.post('/messages/send', {
      accountId: selectedAccount.value,
      sessionId: selectedSession.value,
      content: newMessage.value.trim(),
      manualReply: true
    })
    ElMessage.success('已发送')
    newMessage.value = ''
    // 本地刷新一下历史，看能不能拿到
    await loadHistory()
    // 真人手动发送会触发后端人工接管，刷新接管状态
    loadTakeovers()
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || '发送失败')
  } finally {
    sending.value = false
  }
}

// ==================== 实时监听倒计时 ====================
const POLL_INTERVAL = 30 // 秒
const countdown = ref(POLL_INTERVAL)
let pollTimer = null
let countdownTimer = null

function startPolling() {
  stopPolling()
  countdown.value = POLL_INTERVAL
  // 每秒减一显示倒计时
  countdownTimer = setInterval(() => {
    countdown.value = countdown.value > 0 ? countdown.value - 1 : POLL_INTERVAL
  }, 1000)
  // 每 30s 触发真实消息同步（MTOP 拉远端最新消息入库），再刷新列表 + 当前聊天
  pollTimer = setInterval(async () => {
    if (!selectedAccount.value) return
    try {
      // 真正触发同步：走 MTOP 拉最新消息写库
      await api.post('/messages/sync', null, { params: { accountId: selectedAccount.value } })
    } catch (e) {
      // 同步失败（如风控）不阻塞后续刷新
    }
    await loadSessions()
    if (selectedSession.value) await loadHistory()
    countdown.value = POLL_INTERVAL
  }, POLL_INTERVAL * 1000)
}

function stopPolling() {
  if (pollTimer) { clearInterval(pollTimer); pollTimer = null }
  if (countdownTimer) { clearInterval(countdownTimer); countdownTimer = null }
}

// 人工接管：拉取当前账号处于暂停中的会话集合（sessionId -> pauseUntil）
async function loadTakeovers() {
  if (!selectedAccount.value) { takeoverMap.value = {}; return }
  try {
    const res = await listPausedTakeovers(selectedAccount.value)
    const m = {}
    if (res && res.success && Array.isArray(res.data)) {
      for (const it of res.data) { if (it && it.sessionId) m[it.sessionId] = it.pauseUntil || '' }
    }
    takeoverMap.value = m
  } catch (e) {
    // 拉取失败不影响消息列表
  }
}

// 解除当前会话的人工接管，立即恢复自动回复
async function releaseSessionTakeover() {
  if (!selectedAccount.value || !selectedSession.value) return
  try {
    const res = await releaseTakeover({ accountId: selectedAccount.value, sessionId: selectedSession.value })
    if (res && res.success) {
      ElMessage.success('已解除接管，自动回复恢复')
      loadTakeovers()
    } else {
      ElMessage.error((res && res.message) || '解除失败')
    }
  } catch (e) {
    ElMessage.error((e && e.response && e.response.data && e.response.data.message) || '解除失败')
  }
}

// 选中账号后启动轮询
watch(selectedAccount, (val) => {
  if (val) {
    loadSessions()
    startPolling()
  } else {
    stopPolling()
    takeoverMap.value = {}
  }
})

onMounted(async () => {
  await loadAccounts()
  // 跨页跳转定位：orders 页「联系买家」跳过来带 buyerId/orderId/buyerNick，自动选中该买家会话
  const q = route.query || {}
  const jumpBuyerId = q.buyerId ? String(q.buyerId) : ''
  const jumpOrderId = q.orderId ? String(q.orderId) : ''
  const jumpBuyerNick = q.buyerNick ? String(q.buyerNick) : ''
  if (jumpBuyerId || jumpBuyerNick) {
    // 在所有账号里找含该买家会话的：先按 buyerNick 显式匹配会话标题，找不到再跨账号搜 buyerId
    let matched = false
    for (const acc of accounts.value) {
      selectedAccount.value = acc.id
      await loadSessions()
      const hit = sessions.value.find(s =>
        (jumpBuyerNick && s.counterpartyName && s.counterpartyName.includes(jumpBuyerNick))
        || (jumpBuyerId && s.counterpartyId && String(s.counterpartyId).includes(jumpBuyerId))
      )
      if (hit) { selectSession(hit); matched = true; break }
    }
    if (!matched) ElMessage.warning(`未找到该买家的会话（buyerId=${jumpBuyerId || '空'} orderId=${jumpOrderId || '空'}），请手动在左侧列表选择`)
  } else {
    // 默认：自动选中第一个账号 → 触发 watch(selectedAccount) → 启动轮询 + 倒计时
    if (accounts.value.length > 0 && !selectedAccount.value) {
      selectedAccount.value = accounts.value[0].id
    }
  }
})

// 暴露给父级 layout 用：确保切回消息页时倒计时已启动
watch(() => selectedSession.value, () => { if (selectedSession.value) loadHistory() })

onUnmounted(() => {
  stopPolling()
  if (syncMsgTimer) clearTimeout(syncMsgTimer)
})
</script>

<style scoped>
/* ==================== 单屏根容器 ==================== */
.page-root {
  display: flex;
  flex-direction: column;
  height: 100%;
  width: 100%;
  /* 局部变量已并入全局 Linear 暗色体系（DESIGN.md）：不再覆盖品牌色/主色，
     仅保留聊天气泡的差异化配色 */
  --msg-accent: var(--brand);
  --msg-incoming-bg: var(--bg-surface-2);
  --msg-outgoing-bg: var(--brand);
  --msg-outgoing-text: #ffffff;
  --msg-panel-bg: var(--bg-canvas);
  --msg-app-bg: var(--bg-canvas);
}

/* ==================== 顶部工具栏 ==================== */
.top-toolbar {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 10px 20px;
  background: var(--bg-surface-1);
  border-bottom: 1px solid var(--border);
}
.countdown-tag {
  display: flex;
  align-items: center;
  gap: 4px;
  background: var(--brand);
  color: #fff;
  border: none;
  font-size: 13px;
  font-weight: 600;
  padding: 3px 10px;
  border-radius: 8px;
  box-shadow: none;
}
.countdown-tag :deep(.el-icon) {
  animation: spin 2s linear infinite;
}
@keyframes spin {
  from { transform: rotate(0deg); }
  to { transform: rotate(360deg); }
}

/* ==================== 主区域 ==================== */
.message-container {
  flex: 1;
  min-height: 0;          /* 允许收缩，左右两栏高度正确撑满 */
  overflow: hidden;       /* 滚动交给内部列表区域 */
  display: flex;
  flex-direction: row;    /* 左列表 + 右聊天并排 */
  background: var(--msg-app-bg);
}
/* nowrap 是关键：若 flex-wrap 换行且加了 gap，两栏会被挤到上下堆叠。
   宽度策略：左栏固定 320px（聊天软件标准做法），右栏 flex:1 自适应。
   不用 el-col 百分比：25% 相对 auto 宽 flex 父级会循环解析，把 row 撑到内容宽（曾致会话列表占满全屏） */
.chat-row { height: 100%; flex: 1; min-width: 0; display: flex; flex-wrap: nowrap; }
.chat-row .el-col { height: 100%; min-width: 0; }
.chat-row .el-col:first-child { width: 320px; flex: 0 0 320px; padding-right: 7px; }
.chat-row .el-col:last-child { flex: 1 1 0; padding-left: 7px; }

/* ==================== 会话列表 ==================== */
.session-list {
  display: flex;
  flex-direction: column;
  height: 100%;
  background: var(--msg-panel-bg);
  border: 1px solid var(--border);
  border-radius: 12px;
  overflow: hidden;
}
.session-list-header {
  padding: 14px 18px;
  font-weight: 600;
  font-size: 15px;
  color: var(--text-1);
  border-bottom: 1px solid var(--border);
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.session-search {
  padding: 10px 16px;
  background: transparent;
  border-bottom: 1px solid var(--border);
}
.session-list-body {
  flex: 1;
  overflow-y: auto;
}
.empty-tip {
  text-align: center;
  color: var(--text-3);
  padding: 40px 0;
  font-size: 13px;
}
.session-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 18px;
  cursor: pointer;
  border-bottom: 1px solid var(--border);
  transition: background 0.15s ease;
}
.session-item:hover { background: var(--bg-surface-2); }
.session-item.active { background: rgba(94, 106, 210, 0.16); box-shadow: inset 2px 0 0 var(--brand); }
.unread .name { color: var(--color-danger); font-weight: 600; }
.unread .last-msg { color: var(--color-danger); }
.session-info {
  flex: 1;
  min-width: 0;
}
.session-row-1 {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 4px;
}
.name {
  font-size: 14px;
  color: var(--text-1);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.tag-takeover {
  display: inline-block;
  margin-left: 6px;
  padding: 0 5px;
  border-radius: 4px;
  background: rgba(230, 162, 60, 0.14);
  color: var(--color-warning);
  font-size: 11px;
  line-height: 18px;
  vertical-align: middle;
}
.session-row-1 .time {
  font-size: 11px;
  color: var(--text-3);
  flex-shrink: 0;
  margin-left: 8px;
}
.session-row-2 .last-msg {
  font-size: 12px;
  color: var(--text-3);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* 底部账号选择 */
.session-list-footer {
  padding: 12px;
  border-top: 1px solid var(--line-2);
  background: var(--surface-1);
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.footer-btns {
  display: flex;
  gap: 8px;
  align-items: center;
}

/* ==================== 聊天面板 ==================== */
.chat-panel {
  display: flex;
  flex-direction: column;
  height: 100%;
  width: 100%;
  background: var(--surface-1);
  border: 1px solid var(--border);
  border-radius: 12px;
  overflow: hidden;
}
.chat-header {
  padding: 14px 20px;
  background: var(--bg-surface-1);
  border-bottom: 1px solid var(--border);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.chat-header-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}
.chat-header-actions .tag-takeover { margin-left: 0; }
.chat-header.empty {
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--text-3);
  font-size: 14px;
  flex: 1;
}
.chat-title .name {
  font-weight: 600;
  font-size: 15px;
  color: var(--text-1);
}
.chat-title .status {
  font-size: 12px;
  color: var(--text-3);
  margin-left: 12px;
}

/* 消息列表 */
.chat-messages {
  flex: 1;
  overflow-y: auto;
  padding: 16px 20px;
}
.chat-empty {
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
}
.messages-list {
  min-height: 100%;
  display: flex;
  flex-direction: column;
  justify-content: flex-end;
}
.msg-wrapper {
  margin-bottom: 16px;
}
.msg-time {
  text-align: center;
  font-size: 11px;
  color: var(--text-3);
  margin-bottom: 8px;
}
.msg-row {
  display: flex;
  align-items: flex-start;
  gap: 8px;
}
.msg-wrapper.mine .msg-row {
  flex-direction: row-reverse;
}
.bubble {
  max-width: 65%;
  padding: 10px 14px;
  border-radius: 8px;
  font-size: 14px;
  line-height: 1.6;
  word-break: break-word;
}
.msg-wrapper:not(.mine) .bubble {
  background: var(--msg-incoming-bg);
  color: var(--text-1);
  border-top-left-radius: 0;
  box-shadow: none;
}
.msg-wrapper.mine .bubble {
  background: var(--msg-outgoing-bg);
  color: var(--msg-outgoing-text);
  border-top-right-radius: 0;
}
.bubble-text {
  white-space: pre-wrap;
}
.bubble-img {
  max-width: 140px;
  max-height: 140px;
  border-radius: 4px;
  cursor: zoom-in;
  display: block;
}
.auto-reply-tag {
  margin-top: 4px;
}
.bubble-card {
  padding: 12px 16px;
  background: var(--bg-surface-1);
  border-radius: 8px;
  border: 1px solid var(--line-2);
  min-width: 200px;
  max-width: 280px;
}
.card-title {
  font-weight: 600;
  font-size: var(--font-lg);
  color: var(--text-1);
  margin-bottom: 4px;
}
.card-subtitle {
  font-size: 13px;
  color: var(--text-2);
  margin-bottom: 8px;
}
.card-desc {
  font-size: 12px;
  color: var(--text-3);
  margin-bottom: 8px;
}
.card-left-img {
  width: 24px;
  height: 24px;
  margin-bottom: 8px;
  display: block;
}
.card-btn {
  color: #fff !important;
  border: none !important;
  font-weight: 500;
}
.card-raw {
  margin-top: 8px;
  padding: 8px;
  background: var(--surface-1);
  border-radius: 4px;
  font-size: 11px;
  color: var(--text-2);
  white-space: pre-wrap;
  word-break: break-all;
  max-height: 120px;
  overflow-y: auto;
}

/* 输入框 */
.chat-input {
  padding: 12px 16px;
  border-top: 1px solid var(--line-2);
  background: var(--surface-0);
}
/* 快捷话术栏 */
.quick-reply-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
  padding: 8px 12px;
  background: var(--surface-1);
  border: 1px solid var(--line-2);
  border-radius: 8px;
}
.quick-reply-label {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  flex-shrink: 0;
  font-size: 13px;
  font-weight: 600;
  color: var(--text-2);
}
.quick-reply-label .el-icon {
  color: var(--brand, var(--brand-hover));
}
.quick-reply-bar .el-select {
  width: 260px;
  flex-shrink: 0;
}
.quick-reply-tip {
  flex: 1;
  font-size: 11px;
  color: var(--text-3);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.quick-reply-opt {
  display: inline-block;
  width: 100%;
  white-space: normal;
  line-height: 1.5;
}
.input-footer {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-top: 8px;
}
.input-footer .tip {
  font-size: 11px;
  color: var(--text-3);
}
</style>

<style>
/* 快捷话术下拉面板（el-select popper 挂载在 body，需全局样式） */
.quick-reply-popper {
  border-radius: 8px;
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.4);
}
.quick-reply-popper .el-select-dropdown__item {
  height: auto;
  min-height: 32px;
  padding: 6px 12px;
  line-height: 1.5;
  white-space: normal;
  border-radius: 6px;
  margin: 0 4px;
}
.quick-reply-popper .el-select-dropdown__item:hover {
  background: var(--bg-surface-2);
}
.quick-reply-popper .el-select-dropdown__item.is-selected {
  color: var(--brand, var(--brand-hover));
  font-weight: 600;
}

/* ============ 会话区视觉：完全由主题 token 派生，随明暗主题自适应 ============ */

/* 左栏会话项：头像 + 名称/摘要，选中态用品牌浅底 */
.session-list-body .session-item {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-3);
  margin: 2px var(--space-2);
  border-radius: var(--radius-md);
  border-left: 2px solid transparent;
  transition: background-color .14s ease, border-color .14s ease;
}
.session-list-body .session-item:hover { background: var(--bg-surface-2); }
.session-list-body .session-item.active {
  background: var(--brand-soft);
  border-left-color: var(--brand);
}
.session-list-body .session-item.active .name { color: var(--brand); font-weight: 500; }

.session-list-body .session-row-1 .name {
  font-size: 14px;
  font-weight: 400;
  color: var(--text-1);
  max-width: 60%;
}
.session-list-body .session-row-1 .time {
  font-size: 12px;
  color: var(--text-3);
}
.session-list-body .session-row-2 .last-msg {
  font-size: 13px;
  color: var(--text-2);
}

/* 未读：品牌化的弱强调，不用刺眼纯红 */
.session-list-body .session-item.unread .name { font-weight: 600; }
.session-list-body :deep(.el-badge__content.is-dot) {
  background: var(--color-danger);
  border: 1px solid var(--bg-surface-1);
}

/* 聊天区背景用画布色，与卡片表面形成层次 */
.chat-messages {
  background: var(--bg-canvas);
  padding: var(--space-5);
}

/* 气泡：对方=表面色+hairline，自己=品牌色 */
.chat-messages .bubble {
  max-width: 64%;
  padding: 10px var(--space-4);
  border-radius: var(--radius-lg);
  font-size: 14px;
  line-height: 1.55;
  box-shadow: none;
}
.chat-messages .msg-wrapper:not(.mine) .bubble {
  background: var(--bg-surface-1);
  color: var(--text-1);
  border: 1px solid var(--border-hairline);
  border-bottom-left-radius: var(--radius-sm);
}
.chat-messages .msg-wrapper.mine .bubble {
  background: var(--brand);
  color: #ffffff;
  border-bottom-right-radius: var(--radius-sm);
}
.chat-messages .msg-wrapper.mine .bubble .auto-reply-tag {
  background: rgba(255, 255, 255, .18);
  color: #ffffff;
  border-color: transparent;
}
.chat-messages .msg-wrapper.mine .bubble-text a { color: #ffffff; }

/* 时间分隔：居中弱化 */
.msg-time {
  text-align: center;
  margin: var(--space-4) auto var(--space-3);
  font-size: 12px;
  color: var(--text-3);
}

/* 输入区：表面色 + 顶部 hairline，快捷话术条弱化为副层 */
.chat-input {
  background: var(--bg-surface-1);
  border-top: 1px solid var(--border-hairline);
  padding: var(--space-3) var(--space-4) var(--space-4);
}
.quick-reply-bar {
  background: var(--bg-surface-2);
  border-radius: var(--radius-md);
  padding: var(--space-2) var(--space-3);
}
.quick-reply-label { color: var(--text-2); }
.quick-reply-tip { color: var(--text-3); }

/* 人工接管：沿用主题 warning 语义色 */
.tag-takeover {
  background: var(--bg-surface-2);
  color: var(--color-warning);
  border: 1px solid var(--border-hairline);
  border-radius: var(--radius-sm);
  padding: 1px var(--space-2);
  font-size: 12px;
  font-weight: 400;
}

/* ============ 细化：工具栏 / 左栏头部 / 快捷话术 / JSON 卡片气泡 ============ */

/* 1) 顶部工具栏：统一节奏，避免控件粘连与高度跳动 */
.top-toolbar {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-4);
  background: var(--bg-surface-1);
  border: 1px solid var(--border-hairline);
  border-radius: var(--radius-lg);
  margin-bottom: var(--space-3);
}
.top-toolbar :deep(.el-select),
.top-toolbar :deep(.el-input) { max-width: 240px; }
.countdown-tag {
  margin-left: auto;
  font-variant-numeric: tabular-nums;
  color: var(--text-2);
  background: var(--bg-surface-2);
  border-color: var(--border-hairline);
}

/* 2) 会话列表头部：标题与信息数分行，搜索框内聚，弱化分隔线噪音 */
.session-list-header {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  padding: var(--space-3) var(--space-4) var(--space-2);
  border-bottom: none;
}
.session-list-header .title {
  font-size: 13px;
  font-weight: 600;
  letter-spacing: .02em;
  color: var(--text-2);
}
.session-search {
  padding: 0 var(--space-3) var(--space-3);
}
.session-search :deep(.el-input__wrapper) {
  background: var(--bg-surface-2);
  box-shadow: none;
  border: 1px solid transparent;
  border-radius: var(--radius-md);
  transition: border-color .14s ease, background-color .14s ease;
}
.session-search :deep(.el-input__wrapper:hover) { background: var(--bg-surface-3); }
.session-search :deep(.el-input__wrapper.is-focus) {
  border-color: var(--brand);
  background: var(--bg-surface-1);
}

/* 3) 快捷话术条：压成一行工具条，说明文字降级为次要提示 */
.quick-reply-bar {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  flex-wrap: nowrap;
  padding: var(--space-2) var(--space-3);
  margin-bottom: var(--space-2);
}
.quick-reply-label {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  flex-shrink: 0;
  font-size: 12px;
  color: var(--text-3);
}
.quick-reply-bar :deep(.el-select) { width: 260px; flex-shrink: 0; }
.quick-reply-tip {
  font-size: 12px;
  color: var(--text-3);
  opacity: .8;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* 4) JSON 卡片气泡：跟随主题表面与边框，按钮不再像贴皮广告 */
.chat-messages .bubble-card {
  border-radius: var(--radius-md);
  border: 1px solid var(--border-hairline);
  background: var(--bg-surface-1);
  overflow: hidden;
}
.chat-messages .msg-wrapper.mine .bubble-card {
  border-color: rgba(255, 255, 255, .28);
  background: var(--brand-hover);
}
.chat-messages .card-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--text-1);
  line-height: 1.4;
}
.chat-messages .msg-wrapper.mine .card-title { color: #ffffff; }
.chat-messages .card-subtitle,
.chat-messages .card-desc {
  font-size: 12px;
  color: var(--text-3);
  line-height: 1.5;
}
.chat-messages .msg-wrapper.mine .card-subtitle,
.chat-messages .msg-wrapper.mine .card-desc { color: rgba(255, 255, 255, .85); }
.chat-messages .card-left-img {
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-hairline);
  object-fit: cover;
}
.chat-messages .card-btn {
  border-radius: var(--radius-sm);
  font-size: 12px;
}
.chat-messages .card-raw {
  background: var(--bg-surface-2);
  color: var(--text-2);
  border-radius: var(--radius-sm);
  padding: var(--space-2);
  font-size: 12px;
  line-height: 1.5;
  white-space: pre-wrap;
  word-break: break-all;
}
.chat-messages .card-tip {
  font-size: 13px;
  color: var(--text-2);
  text-align: center;
  padding: 4px 0;
}
.chat-messages .msg-wrapper.mine .card-tip {
  color: rgba(255, 255, 255, .85);
}
.chat-messages .card-kind-tip, .chat-messages .card-kind-call {
  min-width: 120px;
}
.chat-messages .card-kind-raw {
  min-width: 100px;
  color: var(--text-3);
  font-size: 12px;
}
.chat-messages .msg-wrapper.mine .card-raw {
  background: rgba(255, 255, 255, .14);
  color: #ffffff;
}
.chat-messages .bubble-img {
  border-radius: var(--radius-md);
  border: 1px solid var(--border-hairline);
}
.chat-messages .auto-reply-tag {
  margin-top: var(--space-1);
  font-size: 11px;
}
</style>
