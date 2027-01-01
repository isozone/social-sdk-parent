<template>
  <view class="pg">
    <!-- 管理员资料卡 -->
    <view class="hero">
      <view class="hero-row">
        <view class="avatar"><text class="avatar-text">{{ initial }}</text></view>
        <view class="hero-info">
          <view class="name-row">
            <text class="display-name">{{ auth.profile?.displayName || '管理员' }}</text>
            <text class="pill" :class="auth.profile?.roleLevel === 9 ? '' : 'pill-muted'">{{ roleText }}</text>
          </view>
          <text class="username">@{{ auth.profile?.username || '-' }} · ID {{ auth.profile?.id ?? '-' }}</text>
        </view>
        <view class="logout-chip" @click="confirmLogout">退出</view>
      </view>
      <view class="contact-card">
        <view class="contact-item" @click="editItem('email')">
          <view class="ci-icon">✉️</view>
          <view class="ci-body"><text class="ci-label">邮箱</text><text class="ci-value">{{ auth.profile?.email || '未设置' }}</text></view>
          <text class="ci-edit">编辑 ›</text>
        </view>
        <view class="contact-divider"></view>
        <view class="contact-item" @click="editItem('phone')">
          <view class="ci-icon">📱</view>
          <view class="ci-body"><text class="ci-label">手机</text><text class="ci-value">{{ auth.profile?.phone || '未设置' }}</text></view>
          <text class="ci-edit">编辑 ›</text>
        </view>
      </view>
    </view>

    <scroll-view scroll-y class="content-scroll" @refresherpulling="onRefresh" :refresher-enabled="true" :refresher-triggered="loading">
      <!-- 核心管理 -->
      <view class="sec"><text class="sec-title">核心管理</text><text class="section-sub">{{ overviewText }}</text></view>
      <view class="quad-grid">
        <view class="quad-card" v-for="q in quads" :key="q.label" @click="goTo(q.url)">
          <view class="quad-icon" :class="q.cls"><text>{{ q.icon }}</text></view>
          <text class="quad-label">{{ q.label }}</text>
          <text class="quad-desc">{{ q.desc }}</text>
        </view>
      </view>

      <!-- 经营工具 -->
      <view class="group-card">
        <text class="group-title">经营工具</text>
        <view class="group-grid">
          <view class="g-item" v-for="it in tools" :key="it.label" @click="goTo(it.url)">
            <view class="g-icon"><text>{{ it.icon }}</text></view>
            <text class="g-label">{{ it.label }}</text>
          </view>
        </view>
      </view>

      <!-- 服务与消息 -->
      <view class="group-card">
        <text class="group-title">服务与消息</text>
        <view class="group-grid">
          <view class="g-item" v-for="it in services" :key="it.label" @click="goTo(it.url)">
            <view class="g-icon"><text>{{ it.icon }}</text></view>
            <text class="g-label">{{ it.label }}</text>
          </view>
        </view>
      </view>

      <!-- 系统与监控 -->
      <view class="group-card">
        <text class="group-title">系统与监控</text>
        <view class="group-grid">
          <view class="g-item" v-for="it in systems" :key="it.label" @click="goTo(it.url)">
            <view class="g-icon"><text>{{ it.icon }}</text></view>
            <text class="g-label">{{ it.label }}</text>
          </view>
        </view>
      </view>

      <!-- 账户安全 -->
      <view class="group-card">
        <text class="group-title">账户与安全</text>
        <view class="row" @click="showPasswordModal = true">
          <text class="row-icon">🔒</text><text class="row-label">修改密码</text><text class="row-arrow">›</text>
        </view>
        <view class="row" @click="showServerSwitch">
          <text class="row-icon">🌐</text><text class="row-label">后台地址</text><text class="row-value">{{ serverBaseLabel }}</text><text class="row-arrow">›</text>
        </view>
        <view class="row" @click="showAbout">
          <text class="row-icon">ℹ️</text><text class="row-label">关于 AI 鱼多宝</text><text class="row-value">v1.0.0</text><text class="row-arrow">›</text>
        </view>
      </view>

      <view class="version-note"><text>© AI 鱼多宝 · 闲鱼多账号经营助手</text></view>
      <view style="height: 40rpx"></view>
    </scroll-view>

    <!-- 修改密码 -->
    <view v-if="showPasswordModal" class="modal-mask" @click="showPasswordModal = false">
      <view class="modal-content" @click.stop>
        <text class="modal-title">修改密码</text>
        <view class="input-group"><text class="label">新密码</text><input type="password" v-model="newPwd" placeholder="请输入新密码" class="inp" /></view>
        <view class="input-group"><text class="label">确认新密码</text><input type="password" v-model="newPwdConfirm" placeholder="请再次输入新密码" class="inp" /></view>
        <view class="modal-actions">
          <button class="btn-secondary" @click="showPasswordModal = false">取消</button>
          <button class="btn-primary" @click="changePassword">确认</button>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { useAuthStore } from '@/store/modules/auth'
import { useDashboardStore } from '@/store/modules/dashboard'
import { readServerBase } from '@/api/request'

const auth = useAuthStore()
const dash = useDashboardStore()
const showPasswordModal = ref(false)
const newPwd = ref('')
const newPwdConfirm = ref('')
const loading = ref(false)
const serverBase = ref('')

const initial = computed(() => (auth.profile?.displayName || auth.profile?.username || '管').slice(0, 1))
const roleText = computed(() => (auth.profile?.roleLevel === 9 ? '超级管理员' : '管理员'))

const overviewText = computed(() => {
  const o: any = dash.overview || {}
  if (!o.totalAccounts && !o.totalProducts) return ''
  return o.totalAccounts + ' 账号 · ' + o.totalProducts + ' 商品'
})

const quads = [
  { label: '账号管理', icon: '📇', desc: '多账号 · 登录态', url: '/packages/accounts/list/index', cls: 'q-indigo' },
  { label: '代理管理', icon: '🤖', desc: 'Agent 回复配置', url: '/packages/agents/index/index', cls: 'q-purple' },
  { label: '订单管理', icon: '📦', desc: '卖出 / 买入订单', url: '/pages/orders/list', cls: 'q-green' },
  { label: '发货管理', icon: '🚚', desc: '虚拟发货 · 匹配规则', url: '/packages/ship/index/index', cls: 'q-cyan' }
]

const tools = [
  { label: '商品管理', icon: '🏷️', url: '/pages/products/list' },
  { label: '发布商品', icon: '✨', url: '/packages/products/publish/index' },
  { label: '商品分组', icon: '🗂️', url: '/packages/products/group/index' },
  { label: '商品擦亮', icon: '💡', url: '/packages/polish/index/index' },
  { label: '收藏关注', icon: '❤️', url: '/packages/collect/list/index' },
  { label: '关键词规则', icon: '🔑', url: '/packages/rules/list/index' },
  { label: '买家画像', icon: '👤', url: '/packages/market/index/index' },
  { label: '虚拟发货任务', icon: '🚀', url: '/packages/virtualShip/tasks/index' }
]

const services = [
  { label: 'AI 助手', icon: '🧠', url: '/packages/ai/index/index' },
  { label: 'AI 客服', icon: '💬', url: '/packages/ai/cs/index' },
  { label: '智能运营', icon: '⚙️', url: '/packages/ai/ops/index' },
  { label: '钱包资产', icon: '💰', url: '/packages/wallet/index/index' },
  { label: '站内通知', icon: '🔔', url: '/packages/notify/index/index' },
  { label: '评价退款', icon: '⭐', url: '/packages/reviews/index/index' },
  { label: '发货匹配规则', icon: '📐', url: '/packages/bot/delivery-rules/index' },
  { label: '评价模板', icon: '📝', url: '/packages/bot/comment-templates/index' }
]

const systems = [
  { label: '监控中心', icon: '📊', url: '/packages/monitor/index/index' },
  { label: '定时任务', icon: '⏰', url: '/packages/tasks/index/index' },
  { label: '代理管理(网络)', icon: '🌍', url: '/packages/monitor/proxy-management/index' },
  { label: '熔断管理', icon: '🛡️', url: '/packages/monitor/circuit-breaker/index' },
  { label: '审计日志', icon: '📜', url: '/packages/monitor/audit-logs/index' },
  { label: '回复日志', icon: '🗒️', url: '/packages/report/replyLogs/index/index' },
  { label: 'Cookie 刷新', icon: '🍪', url: '/packages/logs/cookies-refresh/index' },
  { label: 'OpenList 网盘', icon: '☁️', url: '/packages/storage/openlist/index' }
]

const serverBaseLabel = computed(() => {
  const v = readServerBase()
  return v || '默认（同源）'
})

function normalizeServerBase(input: string): string {
  const raw = String(input || '').trim()
  if (!raw || raw === '默认（同源）') return ''
  return raw.replace(/\/+$/, '')
}

function goTo(url: string) { uni.navigateTo({ url }) }

async function editItem(key: string) {
  const labelMap: Record<string, string> = { displayName: '昵称', email: '邮箱', phone: '手机' }
  const current = (auth.profile as any)?.[key] || ''
  uni.showModal({
    title: '编辑' + (labelMap[key] || key),
    editable: true,
    placeholderText: '请输入' + (labelMap[key] || key),
    content: String(current),
    success: async (m) => {
      if (!m.confirm) return
      try {
        await auth.updateProfile({ [key]: m.content || '' } as any)
        uni.showToast({ title: '已保存', icon: 'success' })
      } catch (e: any) {
        uni.showToast({ title: e?.message || '保存失败', icon: 'none' })
      }
    }
  })
}

async function changePassword() {
  if (!newPwd.value || !newPwdConfirm.value) { uni.showToast({ title: '请填写完整', icon: 'none' }); return }
  if (newPwd.value !== newPwdConfirm.value) { uni.showToast({ title: '两次新密码不一致', icon: 'none' }); return }
  try {
    await auth.changePassword(newPwd.value)
    uni.showToast({ title: '密码修改成功', icon: 'success' })
    showPasswordModal.value = false
    newPwd.value = ''
    newPwdConfirm.value = ''
  } catch (e: any) {
    uni.showToast({ title: e?.message || '修改失败', icon: 'none' })
  }
}

function showServerSwitch() {
  const current = normalizeServerBase(serverBase.value) || '默认（同源）'
  uni.showActionSheet({
    itemList: ['默认（同源）', '自定义后台基础 URL'],
    success: (r) => {
      if (r.tapIndex === 1) {
        uni.showModal({
          title: '自定义后台基础 URL',
          editable: true,
          placeholderText: 'https://your-server.com',
          content: current === '默认（同源）' ? '' : current,
          success: (m) => {
            if (!m.confirm) return
            const base = normalizeServerBase(m.content || '')
            if (base) uni.setStorageSync('aiyudb_server_base', base)
            else uni.removeStorageSync('aiyudb_server_base')
            serverBase.value = readServerBase()
            uni.showToast({ title: '已保存，立即生效', icon: 'none' })
          }
        })
      } else if (r.tapIndex === 0) {
        uni.removeStorageSync('aiyudb_server_base')
        serverBase.value = readServerBase()
        uni.showToast({ title: '已切回同源，立即生效', icon: 'none' })
      }
    }
  })
}

function showAbout() {
  uni.showModal({
    title: '关于 AI 鱼多宝',
    content: '闲鱼卖家智能经营助手 · v1.0.0',
    showCancel: false,
    confirmText: '知道了'
  })
}

function confirmLogout() {
  uni.showModal({
    title: '提示', content: '确定要退出登录吗？',
    success: (res) => { if (res.confirm) auth.logout() }
  })
}

function onRefresh() {
  loading.value = true
  Promise.all([auth.fetchProfile(), dash.refresh(undefined, true)]).finally(() => { loading.value = false })
}

onShow(() => {
  serverBase.value = readServerBase()
  if (auth.token) auth.fetchProfile()
  dash.refresh(undefined, true)
})
</script>

<style scoped lang="scss">
/* Hero：浅色主题 —— 淡 indigo 氛围过渡到页面底色 */
.hero {
  background: linear-gradient(180deg, $primary-tint 0%, $canvas-soft 100%);
  padding: 44rpx 32rpx 72rpx;
  border-radius: 0 0 40rpx 40rpx;
}
.hero-row { display: flex; align-items: center; gap: 20rpx; }
.avatar { width: 108rpx; height: 108rpx; border-radius: 50%; background: $primary-tint-2; border: 4rpx solid $canvas; box-shadow: $shadow-sm; display: flex; align-items: center; justify-content: center; flex-shrink: 0; }
.avatar-text { font-size: 48rpx; font-weight: 800; color: $primary-deep; }
.hero-info { flex: 1; min-width: 0; }
.name-row { display: flex; align-items: center; gap: 12rpx; }
.display-name { font-size: 38rpx; font-weight: 800; color: $ink; }
.username { font-size: 22rpx; color: $ink-3; margin-top: 8rpx; display: block; }
.logout-chip { font-size: 22rpx; color: $ink-2; background: $canvas; border: 1rpx solid $hairline; box-shadow: $shadow-sm; padding: 10rpx 22rpx; border-radius: $r-pill; }

.contact-card { margin-top: 28rpx; background: $canvas; border: 1rpx solid $hairline; box-shadow: $shadow-sm; border-radius: $r-lg; padding: 8rpx 24rpx; }
.contact-item { display: flex; align-items: center; gap: 16rpx; padding: 20rpx 0; }
.ci-icon { width: 48rpx; height: 48rpx; border-radius: $r-md; background: $primary-tint; display: flex; align-items: center; justify-content: center; font-size: 26rpx; }
.ci-body { flex: 1; display: flex; flex-direction: column; gap: 2rpx; }
.ci-label { font-size: 18rpx; color: $ink-3; }
.ci-value { font-size: 26rpx; color: $ink; font-weight: 500; }
.ci-edit { font-size: 20rpx; color: $ink-4; }
.contact-divider { height: 1rpx; background: $hairline; }

.content-scroll { height: calc(100vh - 440rpx); padding: 0 24rpx; margin-top: -44rpx; }
.section-sub { font-size: 22rpx; color: $ink-4; }

.quad-grid { display: grid; grid-template-columns: repeat(2, 1fr); gap: 16rpx; margin-bottom: 24rpx; }
.quad-card { background: $canvas; border: 1rpx solid $hairline; border-radius: $r-lg; padding: 24rpx; display: flex; flex-direction: column; gap: 6rpx; box-shadow: $shadow-sm; }
.quad-icon { width: 72rpx; height: 72rpx; border-radius: $r-md; display: flex; align-items: center; justify-content: center; font-size: 36rpx; margin-bottom: 6rpx; }
.q-indigo { background: $primary-tint; }
.q-purple { background: #f3f0ff; }
.q-green { background: $success-tint; }
.q-cyan { background: #e6f4fb; }
.quad-label { font-size: 30rpx; font-weight: 700; color: $ink; }
.quad-desc { font-size: 20rpx; color: $ink-3; }

.group-card { background: $canvas; border: 1rpx solid $hairline; border-radius: $r-lg; padding: 24rpx 12rpx 8rpx; margin-bottom: 24rpx; box-shadow: $shadow-sm; }
.group-title { font-size: 26rpx; font-weight: 700; color: $ink; padding: 0 16rpx; display: block; }
.group-grid { display: grid; grid-template-columns: repeat(4, 1fr); gap: 8rpx; margin-top: 16rpx; }
.g-item { display: flex; flex-direction: column; align-items: center; gap: 8rpx; padding: 12rpx 0; }
.g-icon { width: 76rpx; height: 76rpx; border-radius: $r-md; background: $canvas-soft; display: flex; align-items: center; justify-content: center; font-size: 36rpx; }
.g-label { font-size: 20rpx; color: $ink-3; text-align: center; }

.row { display: flex; align-items: center; gap: 14rpx; margin: 0 16rpx; padding: 24rpx 0; border-bottom: 1rpx solid $hairline; }
.row:last-child { border-bottom: none; }
.row-icon { font-size: 30rpx; }
.row-label { flex: 1; font-size: 26rpx; color: $ink; }
.row-value { font-size: 22rpx; color: $ink-3; max-width: 340rpx; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.row-arrow { font-size: 30rpx; color: $ink-4; }

.version-note { text-align: center; padding: 8rpx 0 24rpx; font-size: 20rpx; color: $ink-4; }

.modal-mask { position: fixed; inset: 0; background: rgba(13,37,61,.45); display: flex; align-items: center; justify-content: center; z-index: 999; }
.modal-content { width: 82%; background: $canvas; border-radius: $r-lg; padding: 36rpx; box-shadow: $shadow-md; }
.modal-title { font-size: 32rpx; font-weight: 700; color: $ink; margin-bottom: 24rpx; display: block; }
.input-group { margin-bottom: 20rpx; display: flex; flex-direction: column; gap: 8rpx; }
.label { font-size: 22rpx; color: $ink-3; }
.modal-actions { display: flex; gap: 16rpx; margin-top: 28rpx; }
.modal-actions button { flex: 1; }
</style>