<template>
  <view class="pg">
    <!-- Hero: 问候 + 在线状态（唯一保留的渐变氛围区，一条） -->
    <view class="hero">
      <view class="hero-top">
        <view class="hero-greet">
          <text class="greeting">{{ greeting }}，{{ auth.profile?.displayName || '鱼友' }}</text>
          <text class="hero-sub">闲鱼多账号运营中心 · 今天也要稳稳经营</text>
        </view>
        <view class="hero-avatar" @click="goTo('/pages/profile/index')">{{ avatarText }}</view>
      </view>
      <view class="hero-stats" v-if="dash.overview">
        <view class="hero-stat">
          <text class="hs-num num">{{ dash.overview.onlineAccounts ?? 0 }}<text class="hs-slash">/{{ dash.overview.totalAccounts ?? 0 }}</text></text>
          <text class="hs-label">在线账号</text>
        </view>
        <view class="hero-stat">
          <text class="hs-num num">{{ dash.overview.todayReplies ?? 0 }}</text>
          <text class="hs-label">今日自动回复</text>
        </view>
        <view class="hero-stat">
          <text class="hs-num num">{{ dash.overview.onSaleProducts ?? 0 }}</text>
          <text class="hs-label">在售商品</text>
        </view>
      </view>
    </view>

    <scroll-view scroll-y class="main-scroll" @refresherpulling="onPullRefresh" :refresher-enabled="true" :refresher-triggered="dash.loading">
      <!-- 核心数据卡 -->
      <view class="section card-g">
        <view class="sec"><text class="sec-title">经营数据</text><text v-if="dash.lastRefreshedAt" class="section-time">{{ refreshLabel }}</text></view>
        <view class="kpi-grid">
          <view class="kpi-card" v-for="k in kpis" :key="k.label">
            <view class="kpi-head"><text class="kpi-icon">{{ k.icon }}</text><text class="kpi-label">{{ k.label }}</text></view>
            <text class="kpi-value num">{{ k.value }}</text>
            <text class="kpi-sub">{{ k.sub }}</text>
          </view>
        </view>
      </view>

      <!-- 多账号基础信息 -->
      <view class="section card-g">
        <view class="sec"><text class="sec-title">账号运营</text><navigator url="/packages/accounts/list/index" class="sec-action">管理账号 ›</navigator></view>
        <view v-if="dash.accounts.length === 0" class="empty">
          <text class="empty-ico">📭</text>
          <text class="empty-txt">{{ dash.loading ? '加载中…' : '暂无账号，去添加一个吧' }}</text>
          <navigator v-if="!dash.loading" url="/packages/accounts/add/index" class="btn-ghost" style="margin-top: 20rpx;">添加账号</navigator>
        </view>
        <view v-else class="account-list">
          <view class="account-card" v-for="acc in dash.accounts" :key="acc.accountId" @click="goTo('/packages/accounts/detail/index?id=' + acc.accountId)">
            <view class="acc-avatar">
              <image v-if="acc.avatar" :src="acc.avatar" class="acc-avatar-img" mode="aspectFill" />
              <text v-else class="acc-avatar-text">{{ (acc.displayName || acc.accountName || 'X').slice(0, 1) }}</text>
            </view>
            <view class="acc-info">
              <view class="acc-name-row">
                <text class="acc-name">{{ acc.displayName || acc.accountName }}</text>
                <text class="pill" :class="acc.isOnline ? 'pill-success' : 'pill-muted'">{{ acc.isOnline ? '在线' : '离线' }}</text>
              </view>
              <text class="acc-sub">@{{ acc.accountName }} · {{ acc.status || '-' }}</text>
            </view>
            <view class="acc-metrics">
              <view class="metric"><text class="m-num num">{{ acc.onSaleCount ?? 0 }}</text><text class="m-label">在售</text></view>
              <view class="metric"><text class="m-num num">{{ acc.todayReplies ?? 0 }}</text><text class="m-label">今日回复</text></view>
            </view>
            <text class="acc-arrow">›</text>
          </view>
        </view>
      </view>

      <!-- 近 14 日成交趋势 -->
      <view class="section card-g" v-if="dash.orderTrend.length">
        <view class="sec"><text class="sec-title">近 14 日成交</text><view class="legend"><text class="lg lg-sold">卖出</text><text class="lg lg-bought">买入</text></view></view>
        <view class="trend-chart">
          <view class="trend-bars">
            <view class="trend-col" v-for="(t, i) in dash.orderTrend" :key="i">
              <view class="trend-bar-pair">
                <view class="bar bar-sold" :style="{ height: barH(t.sold, 'sold') }"></view>
                <view class="bar bar-bought" :style="{ height: barH(t.bought, 'bought') }"></view>
              </view>
            </view>
          </view>
          <view class="trend-labels">
            <text class="trend-label" v-for="(t, i) in dash.orderTrend" :key="i">{{ shortDate(t.date) }}</text>
          </view>
        </view>
      </view>

      <!-- 消息活跃 -->
      <view class="section card-g" v-if="dash.messageActivity.length">
        <view class="sec"><text class="sec-title">消息活跃</text><navigator url="/pages/messages/list" class="sec-action">进入消息 ›</navigator></view>
        <view class="msg-grid">
          <view class="msg-col" v-for="(m, i) in dash.messageActivity.slice(0, 7)" :key="i">
            <view class="msg-bars">
              <view class="mbar in" :style="{ height: barH(m.incoming, 'in') }"></view>
              <view class="mbar out" :style="{ height: barH(m.outgoing, 'out') }"></view>
            </view>
            <text class="msg-date">{{ shortDate(m.date) }}</text>
          </view>
        </view>
      </view>

      <!-- 快捷操作 -->
      <view class="section card-g">
        <view class="sec"><text class="sec-title">快捷操作</text></view>
        <view class="quick-grid">
          <navigator url="/packages/accounts/list/index" class="quick-item"><view class="qi-icon qi-indigo">📇</view><text class="qi-label">账号管理</text></navigator>
          <navigator url="/packages/agents/index/index" class="quick-item"><view class="qi-icon qi-purple">🤖</view><text class="qi-label">代理管理</text></navigator>
          <navigator url="/pages/orders/list" class="quick-item"><view class="qi-icon qi-green">📦</view><text class="qi-label">订单管理</text></navigator>
          <navigator url="/packages/virtualShip/tasks/index" class="quick-item"><view class="qi-icon qi-cyan">🚚</view><text class="qi-label">发货管理</text></navigator>
          <navigator url="/packages/products/publish/index" class="quick-item"><view class="qi-icon qi-amber">✨</view><text class="qi-label">发布商品</text></navigator>
          <navigator url="/packages/collect/list/index" class="quick-item"><view class="qi-icon qi-rose">❤️</view><text class="qi-label">收藏关注</text></navigator>
          <navigator url="/packages/wallet/index/index" class="quick-item"><view class="qi-icon qi-blue">💰</view><text class="qi-label">钱包资产</text></navigator>
          <navigator url="/packages/monitor/index/index" class="quick-item"><view class="qi-icon qi-slate">📊</view><text class="qi-label">监控中心</text></navigator>
        </view>
      </view>

      <view style="height: 40rpx;"></view>
    </scroll-view>
  </view>
</template>

<script setup lang="ts">
import { computed, onMounted } from 'vue'
import { useAuthStore } from '@/store/modules/auth'
import { useDashboardStore } from '@/store/modules/dashboard'

const auth = useAuthStore()
const dash = useDashboardStore()

const greeting = computed(() => {
  const h = new Date().getHours()
  if (h < 6) return '凌晨好'
  if (h < 12) return '早上好'
  if (h < 18) return '下午好'
  return '晚上好'
})

const avatarText = computed(() => (auth.profile?.displayName || auth.profile?.username || '鱼').slice(0, 1))

const refreshLabel = computed(() => {
  if (!dash.lastRefreshedAt) return ''
  const d = new Date(dash.lastRefreshedAt)
  return '更新于 ' + String(d.getHours()).padStart(2, '0') + ':' + String(d.getMinutes()).padStart(2, '0')
})

const kpis = computed(() => {
  const o = dash.overview || {}
  return [
    { icon: '📇', label: '账号总数', value: o.totalAccounts ?? 0, sub: (o.offlineAccounts ?? 0) + ' 离线' },
    { icon: '🟢', label: '在线账号', value: o.onlineAccounts ?? 0, sub: '运行中' },
    { icon: '📦', label: '商品总数', value: o.totalProducts ?? 0, sub: (o.draftProducts ?? 0) + ' 草稿' },
    { icon: '🏷️', label: '在售商品', value: o.onSaleProducts ?? 0, sub: (o.offSaleProducts ?? 0) + ' 下架' },
    { icon: '🤖', label: '今日回复', value: o.todayReplies ?? 0, sub: '自动应答' },
    { icon: '👀', label: '商品浏览', value: o.totalViews ?? 0, sub: '累计' },
    { icon: '⭐', label: '收藏关注', value: o.totalFavorites ?? 0, sub: '累计' },
    { icon: '⚠️', label: 'Cookie 异常', value: o.cookieExpiredAccounts ?? 0, sub: '需处理' },
  ]
})

function barH(v: number, kind: string): string {
  let max = 0
  const src: any[] = kind === 'sold' || kind === 'bought' ? dash.orderTrend : dash.messageActivity
  src.forEach(x => {
    if (kind === 'sold') max = Math.max(max, x.sold ?? 0)
    else if (kind === 'bought') max = Math.max(max, x.bought ?? 0)
    else if (kind === 'in') max = Math.max(max, x.incoming ?? 0)
    else max = Math.max(max, x.outgoing ?? 0)
  })
  if (max <= 0) return '8rpx'
  return Math.max(8, Math.round((Number(v || 0) / max) * 100)) + 'rpx'
}

function shortDate(d?: string): string {
  if (!d) return ''
  return d.length >= 10 ? d.slice(5, 10).replace('-', '/') : d
}

function goTo(url: string) { uni.navigateTo({ url }) }

function onPullRefresh() {
  dash.refresh(undefined, true)
}

onMounted(async () => {
  await dash.refresh()
})
</script>

<style scoped lang="scss">
.page { min-height: 100vh; }

/* Hero：唯一的 indigo 渐变氛围区（顶部一条），白字 */
.hero {
  background: linear-gradient(120deg, #533afd 0%, #7c5cff 60%, #a78bfa 100%);
  padding: 40rpx 32rpx 56rpx;
  border-radius: 0 0 40rpx 40rpx;
}
.hero-top { display: flex; align-items: center; gap: 20rpx; }
.hero-greet { flex: 1; min-width: 0; }
.greeting { font-size: 40rpx; font-weight: 700; color: #fff; display: block; letter-spacing: -0.5rpx; }
.hero-sub { font-size: 24rpx; color: rgba(255,255,255,.75); margin-top: 8rpx; display: block; }
.hero-avatar { width: 88rpx; height: 88rpx; border-radius: 50%; background: rgba(255,255,255,.18); border: 2rpx solid rgba(255,255,255,.4); display: flex; align-items: center; justify-content: center; font-size: 40rpx; color: #fff; font-weight: 700; flex-shrink: 0; }

.hero-stats { display: flex; align-items: center; margin-top: 36rpx; background: rgba(255,255,255,.14); border: 1rpx solid rgba(255,255,255,.24); border-radius: $r-lg; padding: 24rpx; }
.hero-stat { flex: 1; display: flex; flex-direction: column; align-items: center; gap: 6rpx; }
.hs-num { font-size: 40rpx; font-weight: 800; color: #fff; line-height: 1; font-variant-numeric: tabular-nums; }
.hs-slash { font-size: 24rpx; color: rgba(255,255,255,.6); }
.hs-label { font-size: 22rpx; color: rgba(255,255,255,.7); }

.main-scroll { height: calc(100vh - 320rpx); padding: 0 24rpx; margin-top: -40rpx; position: relative; z-index: 2; }

.section { background: $canvas; border: 1rpx solid $hairline; border-radius: $r-lg; padding: 28rpx 24rpx; margin-bottom: 24rpx; box-shadow: $shadow-sm; }
.section-time { font-size: 20rpx; color: $ink-4; }
.kpi-grid { display: grid; grid-template-columns: repeat(2, 1fr); gap: 16rpx; }
.kpi-card { background: $canvas-soft; border: 1rpx solid $hairline; border-radius: $r-md; padding: 20rpx; display: flex; flex-direction: column; gap: 6rpx; }
.kpi-head { display: flex; align-items: center; gap: 8rpx; }
.kpi-icon { font-size: 24rpx; }
.kpi-label { font-size: 22rpx; color: $ink-3; }
.kpi-value { font-size: 40rpx; font-weight: 800; color: $ink; line-height: 1.1; font-variant-numeric: tabular-nums; }
.kpi-sub { font-size: 20rpx; color: $ink-4; }

.account-list { display: flex; flex-direction: column; gap: 16rpx; }
.account-card { display: flex; align-items: center; gap: 16rpx; background: $canvas-soft; border: 1rpx solid $hairline; border-radius: $r-md; padding: 20rpx; }
.acc-avatar { width: 76rpx; height: 76rpx; border-radius: $r-md; background: $primary-tint; display: flex; align-items: center; justify-content: center; overflow: hidden; flex-shrink: 0; }
.acc-avatar-img { width: 100%; height: 100%; }
.acc-avatar-text { font-size: 34rpx; font-weight: 700; color: $primary-deep; }
.acc-info { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 4rpx; }
.acc-name-row { display: flex; align-items: center; gap: 8rpx; }
.acc-name { font-size: 28rpx; font-weight: 600; color: $ink; }
.acc-sub { font-size: 20rpx; color: $ink-3; }
.acc-metrics { display: flex; gap: 20rpx; }
.metric { display: flex; flex-direction: column; align-items: center; gap: 2rpx; }
.m-num { font-size: 28rpx; font-weight: 700; color: $ink; font-variant-numeric: tabular-nums; }
.m-label { font-size: 18rpx; color: $ink-4; }
.acc-arrow { font-size: 32rpx; color: $ink-4; }

.trend-chart { display: flex; flex-direction: column; }
.trend-bars { display: flex; align-items: flex-end; gap: 8rpx; height: 180rpx; }
.trend-col { flex: 1; display: flex; justify-content: center; }
.trend-bar-pair { display: flex; align-items: flex-end; gap: 4rpx; height: 100%; }
.bar { width: 12rpx; border-radius: 4rpx; min-height: 8rpx; }
.bar-sold { background: $primary; }
.bar-bought { background: $accent-cyan; }
.trend-labels { display: flex; gap: 8rpx; margin-top: 12rpx; }
.trend-label { flex: 1; text-align: center; font-size: 18rpx; color: $ink-4; }

.legend { display: flex; gap: 16rpx; font-size: 20rpx; color: $ink-3; }
.lg { display: flex; align-items: center; gap: 6rpx; }
.lg::before { content: ''; width: 12rpx; height: 12rpx; border-radius: 3rpx; }
.lg-sold::before { background: $primary; }
.lg-bought::before { background: $accent-cyan; }

.msg-grid { display: flex; gap: 12rpx; height: 180rpx; align-items: flex-end; }
.msg-col { flex: 1; display: flex; flex-direction: column; align-items: center; gap: 10rpx; height: 100%; justify-content: flex-end; }
.msg-bars { display: flex; gap: 4rpx; align-items: flex-end; height: 140rpx; }
.mbar { width: 10rpx; border-radius: 4rpx; min-height: 6rpx; }
.mbar.in { background: $success; }
.mbar.out { background: $warning; }
.msg-date { font-size: 18rpx; color: $ink-4; }

.quick-grid { display: grid; grid-template-columns: repeat(4, 1fr); gap: 20rpx 12rpx; }
.quick-item { display: flex; flex-direction: column; align-items: center; gap: 10rpx; }
.qi-icon { width: 84rpx; height: 84rpx; border-radius: $r-md; display: flex; align-items: center; justify-content: center; font-size: 40rpx; }
.qi-indigo { background: $primary-tint; }
.qi-purple { background: #f3f0ff; }
.qi-green { background: $success-tint; }
.qi-cyan { background: #e6f4fb; }
.qi-amber { background: $warning-tint; }
.qi-rose { background: $danger-tint; }
.qi-blue { background: $info-tint; }
.qi-slate { background: $canvas-soft; }
.qi-label { font-size: 22rpx; color: $ink-3; font-weight: 500; }
</style>