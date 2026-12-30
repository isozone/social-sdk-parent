<template>
  <div class="console-shell" :class="{ 'is-collapsed': collapsed }">
    <!-- ==================== 顶部 Header ==================== -->
    <header class="console-header">
      <div class="header-brand">
        <div class="brand-mark">AI</div>
        <div class="brand-text" v-show="!collapsed">
          <div class="brand-name">AI鱼多宝</div>
          <div class="brand-sub">闲鱼智能运营控制台</div>
        </div>
      </div>

      <button class="collapse-btn" type="button" :title="collapsed ? '展开菜单' : '收起菜单'" @click="toggleCollapse">
        <el-icon :size="16"><component :is="collapsed ? 'Expand' : 'Fold'" /></el-icon>
      </button>

      <div class="header-crumb">
        <span class="crumb-group">{{ currentGroup }}</span>
        <el-icon class="crumb-sep"><ArrowRight /></el-icon>
        <span class="crumb-page">{{ currentTitle }}</span>
      </div>

      <div class="header-right">
        <el-tooltip content="浏览器配置" placement="bottom">
          <button class="icon-btn" type="button" @click="openBrowserConfig">
            <el-icon :size="17"><Setting /></el-icon>
          </button>
        </el-tooltip>
        <el-tooltip content="实时大屏（新窗口）" placement="bottom">
          <button class="icon-btn" type="button" @click="openDataBoard">
            <el-icon :size="17"><FullScreen /></el-icon>
          </button>
        </el-tooltip>
        <el-tooltip content="站内通知" placement="bottom">
          <button class="icon-btn" type="button" @click="openInbox">
            <el-icon :size="17"><Bell /></el-icon>
            <span v-if="unread > 0" class="icon-dot">{{ unread > 99 ? '99+' : unread }}</span>
          </button>
        </el-tooltip>

        <span class="header-divider"></span>

        <el-dropdown trigger="click" @command="handleCommand">
          <span class="user-info">
            <span class="avatar">{{ (authStore.user?.displayName || '管').charAt(0) }}</span>
            <span class="user-name">{{ authStore.user?.displayName || '管理员' }}</span>
            <el-icon class="avatar-arrow"><ArrowDown /></el-icon>
          </span>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="profile">
                <el-icon><User /></el-icon> 个人中心
              </el-dropdown-item>
              <el-dropdown-item divided command="logout">
                <el-icon><SwitchButton /></el-icon> 退出登录
              </el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </div>
    </header>

    <div class="console-body">
      <!-- ==================== 左侧菜单 ==================== -->
      <aside class="console-sidebar">
        <nav class="sidebar-nav">
          <div v-for="group in menuGroups" :key="group.title" class="nav-group">
            <div class="nav-group-title" v-show="!collapsed">{{ group.title }}</div>
            <button
              v-for="item in group.items"
              :key="item.path"
              type="button"
              class="nav-item"
              :class="{ active: isActive(item.path) }"
              :title="collapsed ? item.title : ''"
              @click="go(item.path)"
            >
              <el-icon class="nav-icon" :size="16"><component :is="item.icon" /></el-icon>
              <span class="nav-text" v-show="!collapsed">{{ item.title }}</span>
            </button>
          </div>
        </nav>
      </aside>

      <!-- ==================== 主内容 ==================== -->
      <main class="console-main">
        <div class="main-scroll">
          <router-view v-slot="{ Component }">
            <transition name="fade-slide" mode="out-in">
              <component :is="Component" />
            </transition>
          </router-view>
        </div>

        <footer class="app-footer">
          <span class="coop-label">商务合作</span>
          <button class="coop-item" type="button" @click="openWechatQr" title="点击查看二维码">
            <svg class="coop-ico wechat" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
              <path d="M8.5 3C4.9 3 2 5.6 2 8.8c0 1.8 1 3.4 2.6 4.4L4 15.5l2.7-1.4c.8.2 1.6.3 2.5.3h.4c-.2-.7-.3-1.4-.3-2.1 0-3.1 2.9-5.5 6.5-5.5h.5C15.6 4.9 12.4 3 8.5 3z" />
              <path d="M21.5 13.2c0-2.5-2.5-4.5-5.6-4.5S10.3 10.7 10.3 13.2s2.5 4.5 5.6 4.5c.7 0 1.4-.1 2-.3l2.4 1.2-.5-1.9c1.2-.7 1.8-1.8 1.8-3z" />
            </svg>
            <span>worker_680</span>
          </button>
          <a class="coop-item" href="tel:18268185209">
            <svg class="coop-ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
              <path d="M22 16.9v3a2 2 0 0 1-2.2 2 19.8 19.8 0 0 1-8.6-3.1 19.5 19.5 0 0 1-6-6A19.8 19.8 0 0 1 2 4.1 2 2 0 0 1 4 2h3a2 2 0 0 1 2 1.7c.1 1 .3 1.9.7 2.8a2 2 0 0 1-.5 2.1L8 9.9a16 16 0 0 0 6 6l1.3-1.3a2 2 0 0 1 2.1-.4c.9.3 1.8.6 2.8.7A2 2 0 0 1 22 16.9z" />
            </svg>
            <span>18268185209</span>
          </a>
          <span class="footer-divider">·</span>
          <span class="copyright">© 2026 AI鱼多宝</span>
        </footer>
      </main>
    </div>

    <!-- ==================== 站内通知抽屉 ==================== -->
    <el-drawer v-model="inboxVisible" title="站内通知" direction="rtl" size="380px">
      <div class="inbox-head">
        <span v-if="unread > 0">有 <strong>{{ unread }}</strong> 条未读</span>
        <span v-else>全部已读</span>
        <el-button text type="primary" :disabled="unread === 0" @click="readAll">全部已读</el-button>
      </div>
      <el-empty v-if="!messages.length" description="暂无通知" />
      <div
        v-for="m in messages"
        :key="m.id"
        class="inbox-item"
        :class="{ unread: !m.isRead }"
        @click="readMsg(m)"
      >
        <div class="inbox-title">
          <span class="inbox-dot" v-if="!m.isRead" />
          {{ m.title }}
        </div>
        <div class="inbox-content">{{ m.content }}</div>
        <div class="inbox-meta">{{ scenarioLabel(m.scenario) }} · {{ m.createdAt }}</div>
      </div>
    </el-drawer>

    <!-- ==================== 商务合作二维码 ==================== -->
    <el-dialog v-model="qrVisible" title="商务合作" width="300px" align-center>
      <div class="qr-box">
        <img :src="qrSrc" alt="微信二维码" class="qr-img" />
        <div class="qr-id">
          微信号：<span class="mono">{{ wechatId }}</span>
          <el-button type="primary" link size="small" @click="copyWechat">复制</el-button>
        </div>
      </div>
    </el-dialog>

    <!-- ==================== 浏览器配置抽屉 ==================== -->
    <el-drawer
      v-model="browserConfigVisible"
      title="浏览器配置"
      direction="rtl"
      size="540px"
      :before-close="handleBrowserConfigClose"
    >
      <div class="browser-config-drawer">
        <div class="bc-summary">
          <div class="bc-summary-card" :class="browserSummary.status">
            <div class="bc-summary-icon">
              <el-icon :size="22"><Monitor /></el-icon>
            </div>
            <div class="bc-summary-info">
              <div class="bc-summary-title">{{ browserSummary.title }}</div>
              <div class="bc-summary-desc">{{ browserSummary.desc }}</div>
            </div>
          </div>
          <el-button type="primary" :loading="bcDetecting" @click="handleBrowserDetect">
            <el-icon><Search /></el-icon>
            重新探测
          </el-button>
          <el-button :loading="bcDownloading" @click="handleBrowserDownload">
            <el-icon><Download /></el-icon>
            自动下载
          </el-button>
        </div>

        <el-form ref="browserFormRef" :model="browserForm" label-position="top" class="bc-form">
          <el-divider content-position="left">浏览器路径</el-divider>
          <el-form-item>
            <template #label>
              <span>可执行文件路径</span>
              <el-tooltip content="Chrome、Chromium、Edge、Brave 均可。留空则自动探测。">
                <el-icon class="bc-tip-icon"><InfoFilled /></el-icon>
              </el-tooltip>
            </template>
            <div class="bc-input-row">
              <el-input v-model="browserForm.executablePath" placeholder="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome" clearable />
              <el-button @click="handleBrowserValidate">校验</el-button>
            </div>
            <div class="bc-form-hint" v-if="browserForm.detected.path">
              <el-icon><Check /></el-icon>
              已探测到 {{ browserForm.detected.type }}：{{ browserForm.detected.path }}
              <el-button type="primary" link size="small" @click="useDetected">使用</el-button>
            </div>
            <div class="bc-form-hint muted" v-else>未发现浏览器，请手动指定或下载</div>
          </el-form-item>

          <el-divider content-position="left">运行模式</el-divider>
          <el-form-item>
            <template #label>
              <span>启动模式</span>
              <el-tooltip content="有界面模式兼容性更好、滑块成功率更高；无头模式适合无显示器服务器。">
                <el-icon class="bc-tip-icon"><InfoFilled /></el-icon>
              </el-tooltip>
            </template>
            <el-radio-group v-model="browserForm.headless">
              <el-radio :value="false"><span>有界面模式</span><span class="bc-recommend">(推荐)</span></el-radio>
              <el-radio :value="true">无头模式</el-radio>
            </el-radio-group>
          </el-form-item>

          <el-form-item v-if="browserForm.headless">
            <template #label>
              <span>无头模式版本</span>
              <el-tooltip content="Chrome 112+ 推荐新版 headless，旧版兼容性更好。">
                <el-icon class="bc-tip-icon"><InfoFilled /></el-icon>
              </el-tooltip>
            </template>
            <el-radio-group v-model="browserForm.headlessMode">
              <el-radio value="new">新版 headless（推荐）</el-radio>
              <el-radio value="legacy">旧版 --headless</el-radio>
            </el-radio-group>
          </el-form-item>

          <el-divider content-position="left">高级配置</el-divider>
          <el-form-item>
            <template #label>
              <span>窗口尺寸</span>
              <el-tooltip content="模拟屏幕分辨率，影响指纹采集。">
                <el-icon class="bc-tip-icon"><InfoFilled /></el-icon>
              </el-tooltip>
            </template>
            <div class="bc-size-row">
              <el-input-number v-model="browserForm.windowWidth" :min="800" :max="3840" />
              <span class="bc-size-sep">×</span>
              <el-input-number v-model="browserForm.windowHeight" :min="600" :max="2160" />
              <span class="bc-form-hint muted">推荐 1366×768</span>
            </div>
          </el-form-item>
          <el-form-item>
            <template #label>
              <span>CDP 端口范围</span>
              <el-tooltip content="每个账号独占一个 CDP 端口，段宽需 ≥ 账号数量。">
                <el-icon class="bc-tip-icon"><InfoFilled /></el-icon>
              </el-tooltip>
            </template>
            <div class="bc-range-row">
              <el-input-number v-model="browserForm.portRangeStart" :min="1024" :max="65535" />
              <span class="bc-size-sep">至</span>
              <el-input-number v-model="browserForm.portRangeEnd" :min="1024" :max="65535" />
            </div>
          </el-form-item>
          <el-form-item>
            <template #label>
              <span>用户数据目录</span>
              <el-tooltip content="Chrome Profile 根目录，每个账号在此下创建独立子目录。">
                <el-icon class="bc-tip-icon"><InfoFilled /></el-icon>
              </el-tooltip>
            </template>
            <el-input v-model="browserForm.userDataDirRoot" placeholder="./chrome-profiles" />
          </el-form-item>
          <el-form-item>
            <template #label>
              <span>多账号指纹噪声</span>
              <el-tooltip content="按账号 seed 生成唯一 canvas/WebGL 噪声，避免账号间指纹关联被封。">
                <el-icon class="bc-tip-icon"><InfoFilled /></el-icon>
              </el-tooltip>
            </template>
            <el-switch v-model="browserForm.perAccountSeedNoise" active-text="启用" inactive-text="关闭" />
          </el-form-item>
          <el-form-item>
            <template #label>
              <span>启动超时</span>
              <el-tooltip content="Chrome 容器 IPC 启动最长等待时间，超时触发崩溃恢复。">
                <el-icon class="bc-tip-icon"><InfoFilled /></el-icon>
              </el-tooltip>
            </template>
            <el-input-number v-model="browserForm.launchTimeoutSeconds" :min="5" :max="120" :step="5" />
            <span class="bc-form-hint muted">　秒</span>
          </el-form-item>
          <el-form-item>
            <template #label>
              <span>崩溃恢复次数</span>
              <el-tooltip content="Chrome 异常退出后自动重启的次数上限。">
                <el-icon class="bc-tip-icon"><InfoFilled /></el-icon>
              </el-tooltip>
            </template>
            <el-input-number v-model="browserForm.maxCrashRecoveryAttempts" :min="0" :max="10" />
          </el-form-item>
          <el-form-item>
            <template #label>
              <span>自定义启动参数</span>
              <el-tooltip content="每行一个参数，保存后将覆盖默认反检测参数。">
                <el-icon class="bc-tip-icon"><InfoFilled /></el-icon>
              </el-tooltip>
            </template>
            <el-input
              v-model="browserForm.customLaunchArgsText"
              type="textarea"
              :rows="4"
              placeholder="--disable-gpu&#10;--no-sandbox&#10;--mute-audio"
            />
          </el-form-item>
        </el-form>

        <div class="bc-actions">
          <el-button type="primary" :loading="bcSaving" @click="handleBrowserSave">保存配置</el-button>
          <el-button @click="handleBrowserReset">重置</el-button>
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
import { computed, ref, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/store/auth'
import { ElMessageBox, ElMessage } from 'element-plus'
import {
  DataAnalysis, User, Goods, ChatDotRound, List, Star,
  UploadFilled, Monitor, Document, Bell, UserFilled, ArrowDown, ArrowRight, FullScreen,
  Medal, Connection, Service, Sunrise, Switch, Timer, Setting, Comment,
  Search, Download, Check, InfoFilled, Warning, SwitchButton,
  Refresh, Avatar, ChatLineSquare, Fold, Expand
} from '@element-plus/icons-vue'
import * as notify from '@/api/notification'
import { getChromeConfig, detectChrome, saveChromeConfig, downloadChrome, validateChromePath } from '@/api/chrome'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()

// ==================== 菜单结构（分组 → 二级菜单） ====================
// 侧边栏数据源：改这里即改菜单，面包屑 / 页面标题自动同步，无需再维护三张 map。
const menuGroups = [
  {
    title: '概览',
    items: [
      { path: '/app/dashboard', title: '仪表盘', icon: 'DataAnalysis' }
    ]
  },
  {
    title: '店铺管理',
    items: [
      { path: '/app/products', title: '商品管理', icon: 'Goods' },
      { path: '/app/product-groups', title: '商品分组', icon: 'Files' },
      { path: '/app/orders', title: '订单管理', icon: 'List' },
      { path: '/app/messages', title: '消息管理', icon: 'ChatDotRound' },
      { path: '/app/collect', title: '收藏关注', icon: 'Star' },
      { path: '/app/reviews', title: '评价与信用', icon: 'Medal' },
      { path: '/app/comment-templates', title: '评价模板', icon: 'ChatLineSquare' },
      { path: '/app/item-reply', title: '商品专属回复', icon: 'Comment' }
    ]
  },
  {
    title: 'AI 智能',
    items: [
      { path: '/app/ai', title: 'AI 厂商', icon: 'Connection' },
      { path: '/app/ai-cs', title: 'AI 客服', icon: 'Service' },
      { path: '/app/agents', title: '外部 Agent 回复', icon: 'MagicStick' },
      { path: '/app/polish', title: '商品擦亮', icon: 'Sunrise' }
    ]
  },
  {
    title: '发货仓储',
    items: [
      { path: '/app/virtual-ship', title: '虚拟发货', icon: 'Switch' },
      { path: '/app/cloud-storage', title: '网盘存储', icon: 'UploadFilled' },
      { path: '/app/tasks', title: '监控任务', icon: 'Timer' },
      { path: '/app/task-center', title: '任务中心', icon: 'SetUp' },
      { path: '/app/delivery-rules', title: '发货匹配规则', icon: 'Switch' }
    ]
  },
  {
    title: '自动化规则',
    items: [
      { path: '/app/rules', title: '规则管理', icon: 'Setting' },
      { path: '/app/notify', title: '消息通知', icon: 'Bell' },
      { path: '/app/reply-logs', title: '自动回复日志', icon: 'ChatLineSquare' },
      { path: '/app/close-notice', title: '关闭平台通知', icon: 'Bell' }
    ]
  },
  {
    title: '账号与环境',
    items: [
      { path: '/app/accounts', title: '账号管理', icon: 'UserFilled' },
      { path: '/app/chrome', title: '浏览器配置', icon: 'Monitor' },
      { path: '/app/proxy', title: '代理管理', icon: 'Connection' },
      { path: '/app/circuit-breaker', title: '熔断器管理', icon: 'Warning' }
    ]
  },
  {
    title: '监控与日志',
    items: [
      { path: '/app/monitor', title: '监控面板', icon: 'Monitor' },
      { path: '/app/audit', title: '审计日志', icon: 'Document' },
      { path: '/app/logs/cookies-refresh', title: 'Cookie 刷新日志', icon: 'Refresh' },
      { path: '/app/logs/login-renew', title: '登录续期日志', icon: 'Avatar' },
      { path: '/app/logs/token-renewal', title: 'Token 续期日志', icon: 'Key' },
      { path: '/app/logs', title: '日志管理', icon: 'Document' }
    ]
  },
  {
    title: '系统',
    items: [
      { path: '/app/profile', title: '个人中心', icon: 'User' }
    ]
  }
]

// 扁平索引：path → { group, title }，供面包屑与标题复用
const menuIndex = {}
menuGroups.forEach(g => g.items.forEach(it => { menuIndex[it.path] = { group: g.title, title: it.title } }))

const currentTitle = computed(() => menuIndex[route.path]?.title || '控制台')
const currentGroup = computed(() => menuIndex[route.path]?.group || '首页')

function isActive(path) {
  return route.path === path
}
function go(path) {
  if (route.path !== path) router.push(path)
}

// ==================== 侧边栏收起 ====================
const collapsed = ref(localStorage.getItem('sidebar-collapsed') === '1')
function toggleCollapse() {
  collapsed.value = !collapsed.value
  localStorage.setItem('sidebar-collapsed', collapsed.value ? '1' : '0')
}

function openDataBoard() { window.open('/data-board', '_blank') }

function handleCommand(cmd) {
  if (cmd === 'profile') router.push('/app/profile')
  else if (cmd === 'logout') {
    ElMessageBox.confirm('确认退出登录？', '提示', { type: 'warning' }).then(() => {
      authStore.logout(); router.push('/login')
    })
  }
}

// ===== 商务合作 =====
const wechatId = 'worker_680'
const qrSrc = '/wechat.jpg'
const qrVisible = ref(false)
function openWechatQr() { qrVisible.value = true }
function copyWechat() {
  const ok = () => ElMessage.success('微信号已复制：' + wechatId)
  const fallback = () => {
    const ta = document.createElement('textarea')
    ta.value = wechatId; ta.style.position = 'fixed'; ta.style.opacity = '0'
    document.body.appendChild(ta); ta.select()
    try { document.execCommand('copy'); ok() }
    catch (e) { ElMessage.error('复制失败，请手动复制：' + wechatId) }
    document.body.removeChild(ta)
  }
  if (navigator.clipboard && navigator.clipboard.writeText)
    navigator.clipboard.writeText(wechatId).then(ok).catch(fallback)
  else fallback()
}

// ===== 站内通知 =====
const inboxVisible = ref(false)
const messages = ref([])
const unread = ref(0)
const scenarioMap = ref({})

function scenarioLabel(s) { return scenarioMap.value[s] || s }
async function loadScenarios() {
  try {
    const res = await notify.listScenarios()
    if (res.success) {
      scenarioMap.value = {}
      ;(res.data || []).forEach(it => { scenarioMap.value[it.scenario] = it.label })
    }
  } catch (e) { console.warn('[api] loadScenarios failed', e); }
}
async function loadUnread() {
  try {
    const res = await notify.unreadCount()
    if (res.success) unread.value = res.data?.unread || 0
  } catch (e) { console.warn('[api] loadUnread failed', e); }
}
async function loadMessages() {
  try {
    const res = await notify.listMessages({ page: 1, size: 30 })
    if (res.success) messages.value = res.data?.records || []
  } catch (e) { console.warn('[api] loadMessages failed', e); }
}
async function openInbox() { inboxVisible.value = true; await loadMessages() }
async function readMsg(m) {
  if (!m.isRead) { try { await notify.markRead(m.id); m.isRead = true; await loadUnread() } catch (e) { console.warn('[api] readMsg failed', e); } }
}
async function readAll() {
  try {
    const res = await notify.markAllRead()
    if (res.success) { messages.value.forEach(m => { m.isRead = true }); unread.value = 0; ElMessage.success('已全部标记为已读') }
  } catch (e) { console.warn('[api] readAll failed', e); }
}

let pollTimer = null
onMounted(() => { loadScenarios(); loadUnread(); pollTimer = setInterval(loadUnread, 30000) })
onUnmounted(() => {
  if (pollTimer) clearInterval(pollTimer)
})

// ===== 浏览器配置 =====
const browserConfigVisible = ref(false)
const bcDetecting = ref(false)
const bcDownloading = ref(false)
const bcSaving = ref(false)
const browserFormRef = ref(null)
const browserForm = ref({
  executablePath: '', headless: false, headlessMode: 'new',
  portRangeStart: 9222, portRangeEnd: 9322, userDataDirRoot: './chrome-profiles',
  windowWidth: 1366, windowHeight: 768, perAccountSeedNoise: true,
  launchTimeoutSeconds: 30, maxCrashRecoveryAttempts: 3,
  customLaunchArgsText: '', detected: { found: false, path: '', type: '' }
})

const browserSummary = computed(() => {
  const f = browserForm.value
  if (!f.executablePath && !f.detected.path)
    return { status: 'warning', title: '未配置浏览器', desc: '请指定路径或先探测系统浏览器' }
  if (f.detected.found)
    return { status: 'success', title: '浏览器可用', desc: `${f.detected.type} · ${f.detected.path}` }
  return { status: 'success', title: '浏览器路径已设置', desc: f.executablePath }
})

function openBrowserConfig() {
  browserConfigVisible.value = true
  if (!browserForm.value.executablePath && !browserForm.value.detected.path) loadBrowserConfig()
}
function handleBrowserConfigClose(done) { done() }

async function loadBrowserConfig() {
  try {
    const res = await getChromeConfig()
    if (res.success && res.data) {
      const d = res.data
      browserForm.value = {
        executablePath: d.executablePath || '', headless: d.headless ?? false,
        headlessMode: d.headlessMode || 'new', portRangeStart: d.portRangeStart || 9222,
        portRangeEnd: d.portRangeEnd || 9322, userDataDirRoot: d.userDataDirRoot || './chrome-profiles',
        windowWidth: d.windowWidth || 1366, windowHeight: d.windowHeight || 768,
        perAccountSeedNoise: d.perAccountSeedNoise ?? true,
        launchTimeoutSeconds: d.launchTimeoutSeconds || 30,
        maxCrashRecoveryAttempts: d.maxCrashRecoveryAttempts || 3,
        customLaunchArgsText: (d.customLaunchArgs || []).join('\n'),
        detected: { found: d.detected?.found || false, path: d.detected?.path || '', type: d.detected?.type || '' }
      }
    }
  } catch (e) { ElMessage.error('加载浏览器配置失败：' + (e.message || e)) }
}

async function handleBrowserDetect() {
  bcDetecting.value = true
  try {
    const res = await detectChrome()
    if (res.success && res.data) {
      browserForm.value.detected = { found: res.data.found, path: res.data.path || '', type: res.data.type || '' }
      if (res.data.found) ElMessage.success(`发现浏览器：${res.data.type}`)
      else ElMessage.warning('未发现浏览器，请手动指定或下载')
    }
  } catch (e) { ElMessage.error('探测失败：' + (e.message || e)) }
  finally { bcDetecting.value = false }
}

function useDetected() {
  if (browserForm.value.detected.path) browserForm.value.executablePath = browserForm.value.detected.path
}

async function handleBrowserValidate() {
  if (!browserForm.value.executablePath) { ElMessage.warning('请先输入路径'); return }
  try {
    const res = await validateChromePath(browserForm.value.executablePath)
    if (res.success && res.data) {
      if (res.data.valid) ElMessage.success('路径校验通过，可执行')
      else ElMessage.warning('路径不可用：' + (res.data.reason || '不存在或无执行权限'))
    }
  } catch (e) { ElMessage.error('校验失败：' + (e.message || e)) }
}

async function handleBrowserDownload() {
  bcDownloading.value = true
  try {
    const res = await downloadChrome()
    if (res.success && res.data) ElMessage.success(res.data.message || '下载完成')
    else ElMessage.warning(res.message || res.data?.message || '下载失败，请使用系统包管理器安装')
  } catch (e) { ElMessage.error('下载失败：' + (e.message || e)) }
  finally { bcDownloading.value = false }
}

async function handleBrowserSave() {
  bcSaving.value = true
  try {
    const args = browserForm.value.customLaunchArgsText.split('\n').map(s => s.trim()).filter(Boolean)
    const payload = { ...browserForm.value, customLaunchArgs: args.length ? args : null }
    const res = await saveChromeConfig(payload)
    if (res.success) ElMessage.success('浏览器配置已保存')
    else ElMessage.error(res.message || '保存失败')
  } catch (e) { ElMessage.error('保存失败：' + (e.message || e)) }
  finally { bcSaving.value = false }
}

async function handleBrowserReset() {
  if (!browserConfigVisible.value) return
  browserConfigVisible.value = false
  await loadBrowserConfig()
  browserConfigVisible.value = true
  ElMessage.info('已重置为当前配置')
}
</script>

<style scoped>
/* ==================== 外壳 ==================== */
.console-shell {
  display: flex;
  flex-direction: column;
  height: 100vh;
  background: var(--bg-canvas);
}

/* ==================== 顶部 Header ==================== */
.console-header {
  height: var(--header-h);
  flex-shrink: 0;
  display: flex;
  align-items: center;
  gap: 12px;
  padding-right: 20px;
  background: var(--header-bg);
  border-bottom: 1px solid var(--border-hairline);
  box-shadow: 0 1px 2px rgba(29, 33, 41, 0.04);
  position: relative;
  z-index: 20;
}

/* 品牌区：宽度与侧边栏对齐，形成控制台左轴 */
.header-brand {
  width: var(--sidebar-w);
  flex-shrink: 0;
  display: flex;
  align-items: center;
  gap: 10px;
  padding-left: 18px;
  transition: width var(--transition-base);
  overflow: hidden;
}
.is-collapsed .header-brand { width: var(--sidebar-w-collapsed); padding-left: 14px; }
.brand-mark {
  width: 32px; height: 32px;
  border-radius: 8px;
  background: linear-gradient(135deg, #0052d9, #3f7ce8);
  color: #fff;
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 0.5px;
  display: flex; align-items: center; justify-content: center;
  flex-shrink: 0;
}
.brand-text { display: flex; flex-direction: column; line-height: 1.25; min-width: 0; }
.brand-name { font-size: 15px; font-weight: 600; color: var(--text-1); white-space: nowrap; }
.brand-sub { font-size: 11px; color: var(--text-3); white-space: nowrap; }

.collapse-btn {
  width: 28px; height: 28px;
  border-radius: var(--radius-md);
  border: none;
  background: transparent;
  color: var(--text-3);
  cursor: pointer;
  display: flex; align-items: center; justify-content: center;
  transition: background var(--transition-fast), color var(--transition-fast);
  flex-shrink: 0;
}
.collapse-btn:hover { background: var(--bg-surface-2); color: var(--brand); }

/* 面包屑 */
.header-crumb {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  min-width: 0;
  flex: 1;
}
.crumb-group { color: var(--text-3); white-space: nowrap; }
.crumb-sep { color: #c3c8d0; font-size: 11px; }
.crumb-page { color: var(--text-1); font-weight: 600; white-space: nowrap; }

/* 右侧工具区（原有头部菜单：浏览器配置 / 大屏 / 通知 / 用户） */
.header-right { display: flex; align-items: center; gap: 6px; flex-shrink: 0; }
.icon-btn {
  position: relative;
  width: 34px; height: 34px;
  border-radius: var(--radius-md);
  border: none;
  background: transparent;
  color: var(--text-2);
  cursor: pointer;
  display: flex; align-items: center; justify-content: center;
  transition: background var(--transition-fast), color var(--transition-fast);
}
.icon-btn:hover { background: var(--bg-surface-2); color: var(--brand); }
.icon-dot {
  position: absolute;
  top: 3px; right: 2px;
  min-width: 16px; height: 16px;
  padding: 0 4px;
  border-radius: 8px;
  background: var(--color-danger);
  color: #fff;
  font-size: 10px;
  line-height: 16px;
  text-align: center;
  font-weight: 600;
}
.header-divider { width: 1px; height: 20px; background: var(--border-hairline); margin: 0 6px; }

.user-info {
  display: flex; align-items: center; gap: 7px;
  cursor: pointer; color: var(--text-2); font-size: 13px;
  padding: 4px 8px; border-radius: var(--radius-md);
  transition: background 0.15s ease;
}
.user-info:hover { background: var(--bg-surface-2); }
.avatar {
  width: 28px; height: 28px;
  background: var(--brand-soft);
  color: var(--brand);
  border-radius: 50%;
  display: flex; align-items: center; justify-content: center;
  font-size: 12px; font-weight: 600;
}
.user-name { max-width: 84px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.avatar-arrow { font-size: 12px; color: var(--text-3); }

/* ==================== 主体：侧边栏 + 内容 ==================== */
.console-body {
  flex: 1;
  display: flex;
  min-height: 0;
}

/* 侧边栏 */
.console-sidebar {
  width: var(--sidebar-w);
  flex-shrink: 0;
  background: var(--sidebar-bg);
  border-right: 1px solid var(--border-hairline);
  overflow-y: auto;
  overflow-x: hidden;
  transition: width var(--transition-base);
}
.is-collapsed .console-sidebar { width: var(--sidebar-w-collapsed); }
.sidebar-nav { padding: 10px 8px 24px; }

.nav-group + .nav-group { margin-top: 4px; }
.nav-group-title {
  padding: 14px 10px 6px;
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.5px;
  color: var(--text-3);
  white-space: nowrap;
}

.nav-item {
  position: relative;
  width: 100%;
  display: flex;
  align-items: center;
  gap: 9px;
  height: 38px;
  padding: 0 10px;
  margin-bottom: 2px;
  border: none;
  border-radius: var(--radius-md);
  background: transparent;
  color: var(--text-2);
  font-size: 13px;
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  transition: background var(--transition-fast), color var(--transition-fast);
  white-space: nowrap;
}
.nav-item:hover { background: var(--sidebar-item-hover); color: var(--text-1); }
.nav-item.active {
  background: var(--sidebar-item-active-bg);
  color: var(--sidebar-item-active-text);
  font-weight: 600;
}
/* 激活态左侧竖条（腾讯云控制台标志性细节） */
.nav-item.active::before {
  content: "";
  position: absolute;
  left: 0; top: 9px; bottom: 9px;
  width: 3px;
  border-radius: 0 2px 2px 0;
  background: var(--brand);
}
.nav-icon { flex-shrink: 0; color: inherit; }
.nav-text { overflow: hidden; text-overflow: ellipsis; }
.is-collapsed .nav-item { justify-content: center; padding: 0; }
.is-collapsed .nav-group-title { height: 8px; padding: 0; overflow: hidden; }

/* 内容区 */
.console-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  background: var(--bg-canvas);
}
.main-scroll {
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: 16px;
  display: flex;
  flex-direction: column;
}

/* ==================== 页脚 ==================== */
.app-footer {
  flex-shrink: 0;
  min-height: 38px;
  display: flex; align-items: center; justify-content: center;
  flex-wrap: wrap; gap: 6px 18px;
  padding: 8px 16px;
  background: transparent;
  border-top: 1px solid var(--border-hairline);
  color: var(--text-3); font-size: 12px;
}
.coop-label { color: var(--text-2); font-weight: 600; letter-spacing: 0.5px; }
.coop-item {
  display: inline-flex; align-items: center; gap: 5px;
  color: var(--text-3); font-size: 12px; text-decoration: none;
  background: none; border: none; cursor: pointer;
  padding: 3px 8px; border-radius: var(--radius-md);
  transition: color 0.2s, background 0.2s;
}
.coop-item:hover { color: var(--brand); background: var(--brand-soft); }
.coop-ico { width: 14px; height: 14px; }
.coop-ico.wechat { color: #07c160; }
.footer-divider { color: var(--border-hairline-strong); }

/* ==================== 页面切换过渡 ==================== */
.fade-slide-enter-active, .fade-slide-leave-active { transition: opacity 0.2s ease, transform 0.2s ease; }
.fade-slide-enter-from { opacity: 0; transform: translateY(8px); }
.fade-slide-leave-to { opacity: 0; transform: translateY(-6px); }
.fade-slide-enter-to, .fade-slide-leave-from { opacity: 1; transform: translateY(0); }

/* ==================== 通知抽屉 ==================== */
.inbox-head {
  display: flex; align-items: center; justify-content: space-between;
  margin-bottom: 12px; color: var(--text-2); font-size: 13px;
}
.inbox-item {
  padding: 12px; border-radius: var(--radius-md);
  border: 1px solid var(--border-hairline); margin-bottom: 10px;
  cursor: pointer; transition: background 0.2s, border-color 0.2s;
}
.inbox-item:hover { background: var(--bg-surface-2); }
.inbox-item.unread { border-color: #b3d0ff; background: var(--brand-soft); }
.inbox-title { font-weight: 600; font-size: 14px; color: var(--text-1); display: flex; align-items: center; gap: 6px; }
.inbox-dot { width: 7px; height: 7px; border-radius: 50%; background: var(--brand); flex: 0 0 auto; }
.inbox-content { margin-top: 6px; color: var(--text-2); font-size: 13px; line-height: 1.5; white-space: pre-wrap; word-break: break-all; }
.inbox-meta { margin-top: 6px; color: var(--text-3); font-size: 12px; }

/* ==================== 浏览器配置抽屉 ==================== */
.browser-config-drawer { display: flex; flex-direction: column; gap: 16px; padding-bottom: 16px; }
.bc-summary { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; }
.bc-summary-card {
  display: flex; align-items: center; gap: 10px;
  padding: 10px 14px; border-radius: var(--radius-md);
  background: var(--bg-surface-2); border: 1px solid var(--border-hairline);
  flex: 1; min-width: 200px;
}
.bc-summary-card.success { background: #e8f7f0; border-color: #b8e5d1; color: var(--color-success); }
.bc-summary-card.warning { background: #fdf3e8; border-color: #f7d5b5; color: var(--color-warning); }
.bc-summary-icon { display: flex; align-items: center; justify-content: center; }
.bc-summary-info { flex: 1; }
.bc-summary-title { font-size: 14px; font-weight: 600; color: var(--text-1); }
.bc-summary-desc { font-size: 12px; color: var(--text-3); margin-top: 2px; word-break: break-all; }
.bc-form { background: var(--bg-surface-2); border-radius: var(--radius-md); padding: 16px 16px 4px; }
.bc-form :deep(.el-form-item__label) { display: flex; align-items: center; gap: 6px; font-weight: 500; }
.bc-tip-icon { color: var(--text-3); cursor: help; font-size: 14px; }
.bc-form-hint { margin-top: 6px; font-size: 12px; color: var(--color-success); display: flex; align-items: center; gap: 4px; }
.bc-form-hint.muted { color: var(--text-3); }
.bc-input-row { display: flex; gap: 8px; }
.bc-input-row :deep(.el-input) { flex: 1; }
.bc-recommend { font-size: 12px; color: var(--color-success); margin-left: 4px; }
.bc-size-row, .bc-range-row { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.bc-size-sep { color: var(--text-3); }
.bc-actions { display: flex; justify-content: flex-end; gap: 8px; padding-top: 16px; border-top: 1px solid var(--border-hairline); }

/* ==================== 商务合作二维码 ==================== */
.qr-box { display: flex; flex-direction: column; align-items: center; gap: 12px; }
.qr-img { width: 200px; height: 200px; object-fit: contain; border-radius: var(--radius-md); border: 1px solid var(--border-hairline); }
.qr-id { font-size: 13px; color: var(--text-2); display: flex; align-items: center; gap: 6px; }

/* ==================== 窄屏：自动收起 ==================== */
@media (max-width: 1200px) {
  .console-sidebar { width: var(--sidebar-w-collapsed); }
  .header-brand { width: var(--sidebar-w-collapsed); padding-left: 14px; }
  .nav-text, .brand-text { display: none; }
  .nav-item { justify-content: center; padding: 0; }
  .nav-group-title { height: 8px; padding: 0; overflow: hidden; }
}
</style>
