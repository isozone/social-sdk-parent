<template>
  <view class="page-login">
    <view class="bg-soft"></view>
    <view class="content">
      <view class="logo-wrap">
        <view class="logo">🐟</view>
        <text class="brand">AI 鱼多宝</text>
        <text class="tagline">闲鱼卖家智能经营助手</text>
      </view>

      <view class="form-card">
        <view class="input-group">
          <text class="field-label">用户名</text>
          <view class="field">
            <text class="f-ico">👤</text>
            <input class="f-inp" v-model="username" type="text" placeholder="请输入用户名或手机号" placeholder-class="ph" />
          </view>
        </view>

        <view class="input-group">
          <text class="field-label">密码</text>
          <view class="field">
            <text class="f-ico">🔒</text>
            <input class="f-inp" v-model="password" :type="showPwd ? 'text' : 'password'" placeholder="请输入密码" placeholder-class="ph" />
            <text class="show-pwd" @click="showPwd = !showPwd">{{ showPwd ? '🙈' : '👁️' }}</text>
          </view>
        </view>

        <view class="remember-row">
          <view class="remember" @click="remember = !remember">
            <view class="check" :class="{ on: remember }">✓</view>
            <text>记住我</text>
          </view>
          <text class="forgot" @click="showForgotTip">忘记密码？</text>
        </view>

        <button class="login-btn" :disabled="loading" @click="onLogin">登 录</button>

      </view>

      <view class="version">v{{ version }}</view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { useAuthStore } from '@/store/modules/auth'


const auth = useAuthStore()

const username = ref('')
const password = ref('')
const loading = ref(false)
const showPwd = ref(false)
const remember = ref(true)

onMounted(() => {
  const saved = uni.getStorageSync('aiyudb_remember_user')
  if (saved) { username.value = saved; remember.value = true }
})

async function onLogin() {
  if (!username.value || !password.value) {
    uni.showToast({ title: '请填写完整', icon: 'none' }); return
  }
  loading.value = true
  try {
    await auth.login(username.value, password.value)
    if (remember.value) uni.setStorageSync('aiyudb_remember_user', username.value)
    uni.showToast({ title: '登录成功', icon: 'success' })
    setTimeout(() => uni.switchTab({ url: '/pages/index/index' }), 500)
  } catch (e: any) {
    uni.showToast({ title: e?.message || '登录失败', icon: 'none' })
  } finally {
    loading.value = false
  }
}

function showForgotTip() {
  uni.showToast({ title: '请联系管理员重置密码', icon: 'none' })
}
function showServerSwitch() {
  uni.showModal({ title: '服务器', content: '当前连接默认服务器\n（多服务器切换尚未接入）', showCancel: false })
}
function showAbout() {
  uni.showModal({
    title: 'AI 鱼多宝',
    content: '闲鱼卖家智能经营助手\n当前版本 1.0.0',
    showCancel: false,
  })
}

const version = ref('1.0.0')
</script>

<style scoped lang="scss">
.page-login { min-height: 100vh; background: $canvas; position: relative; overflow: hidden; }
.bg-soft { position: absolute; top: -120rpx; right: -120rpx; width: 560rpx; height: 560rpx; border-radius: 50%; background: $primary-tint; z-index: 0; }
.content { position: relative; z-index: 1; padding: 120rpx 48rpx 80rpx; max-width: 720rpx; margin: 0 auto; }

.logo-wrap { display: flex; flex-direction: column; align-items: center; margin-bottom: 64rpx; }
.logo { width: 140rpx; height: 140rpx; border-radius: $r-lg; background: $canvas; border: 1rpx solid $hairline; box-shadow: $shadow-md; display: flex; align-items: center; justify-content: center; font-size: 76rpx; margin-bottom: 32rpx; }
.brand { font-size: 52rpx; font-weight: 800; color: $ink; letter-spacing: 2rpx; }
.tagline { font-size: 26rpx; color: $ink-3; margin-top: 12rpx; letter-spacing: 1rpx; }

.form-card { background: $canvas; border-radius: $r-xl; border: 1rpx solid $hairline; box-shadow: $shadow-sm; padding: 48rpx 40rpx; }

.input-group { margin-bottom: 28rpx; }
.field-label { display: block; font-size: 24rpx; font-weight: 600; color: $ink-2; margin-bottom: 10rpx; }
.field { position: relative; display: flex; align-items: center; }
.f-ico { position: absolute; left: 24rpx; font-size: 34rpx; z-index: 2; }
.f-inp { width: 100%; height: 96rpx; background: $canvas-soft; border: 1rpx solid $hairline-input; border-radius: $r-md; padding: 0 80rpx; font-size: 30rpx; color: $ink; box-sizing: border-box; }
.ph { color: $ink-4; }
.show-pwd { position: absolute; right: 24rpx; font-size: 34rpx; z-index: 2; }

.remember-row { display: flex; justify-content: space-between; align-items: center; margin: 8rpx 0 36rpx; }
.remember { display: flex; align-items: center; gap: 12rpx; font-size: 24rpx; color: $ink-3; }
.check { width: 32rpx; height: 32rpx; border-radius: $r-pill; border: 3rpx solid $hairline-2; display: flex; align-items: center; justify-content: center; font-size: 22rpx; color: transparent; }
.check.on { background: $primary; border-color: $primary; color: #fff; }
.forgot { font-size: 24rpx; color: $primary-deep; }

.login-btn { width: 100%; height: 96rpx; background: $primary; color: #fff; border: none; border-radius: $r-md; font-size: 30rpx; font-weight: 700; letter-spacing: 2rpx; box-shadow: $shadow-primary; }
.login-btn:active { background: $primary-deep; }
.login-btn[disabled] { opacity: 0.6; }


.version { text-align: center; margin-top: 48rpx; font-size: 22rpx; color: $ink-4; font-variant-numeric: tabular-nums; }
</style>