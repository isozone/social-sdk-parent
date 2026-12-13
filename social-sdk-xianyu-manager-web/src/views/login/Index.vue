<template>
  <div class="login-page">
    <div class="bg-glow bg-glow-1"></div>
    <div class="bg-glow bg-glow-2"></div>

    <div class="login-split">
      <!-- ==================== 品牌展示区 ==================== -->
      <section class="brand-panel">
        <div class="brand-top">
          <div class="brand-logo">
            <div class="brand-mark">AI</div>
            <span class="brand-name">AI鱼多宝</span>
          </div>

          <h1 class="brand-title">AI 驱动的<br />闲鱼经营智能平台</h1>
          <p class="brand-sub">
            统一管理多账号、AI 自动客服与实时数据看板，<br />
            让闲置交易更高效、更省心。
          </p>
        </div>

        <ul class="feature-list">
          <li>
            <span class="feature-icon"><el-icon><Cpu /></el-icon></span>
            <div>
              <div class="feature-title">AI 智能客服</div>
              <div class="feature-desc">自动回复买家咨询，7×24 小时不间断</div>
            </div>
          </li>
          <li>
            <span class="feature-icon"><el-icon><Connection /></el-icon></span>
            <div>
              <div class="feature-title">多账号统一管控</div>
              <div class="feature-desc">一站式管理所有闲鱼店铺与风控状态</div>
            </div>
          </li>
          <li>
            <span class="feature-icon"><el-icon><DataLine /></el-icon></span>
            <div>
              <div class="feature-title">实时数据看板</div>
              <div class="feature-desc">经营、消息、订单动态尽在掌握</div>
            </div>
          </li>
        </ul>

        <div class="brand-footer">© 2026 AI鱼多宝 · 让每一笔交易更省心</div>
      </section>

      <!-- ==================== 登录表单区 ==================== -->
      <section class="form-panel">
        <div class="form-header">
          <h2>欢迎回来</h2>
          <p>请登录 AI鱼多宝 控制台</p>
        </div>

        <el-form :model="form" @submit.prevent="handleLogin">
          <el-form-item>
            <el-input
              v-model="form.username"
              placeholder="用户名 / 手机号"
              prefix-icon="User"
              size="large"
            />
          </el-form-item>
          <el-form-item>
            <el-input
              v-model="form.password"
              type="password"
              placeholder="密码"
              prefix-icon="Lock"
              size="large"
              show-password
              @keyup.enter="handleLogin"
            />
          </el-form-item>
          <el-form-item>
            <el-button
              class="login-btn"
              type="primary"
              size="large"
              :loading="loading"
              style="width: 100%"
              @click="handleLogin"
            >
              登 录
            </el-button>
          </el-form-item>
        </el-form>

        <div class="form-footer">
          登录即代表同意
          <router-link to="/service" class="legal-link">《服务协议》</router-link>
          与
          <router-link to="/privacy" class="legal-link">《隐私政策》</router-link>
        </div>
      </section>
    </div>

    <!-- ==================== 页脚 ==================== -->
    <div class="page-footer">
      <span class="coop-label">商务合作</span>
      <button class="coop-item" type="button" @click="openWechatQr" title="点击查看二维码">
        <svg class="coop-ico wechat" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
          <path d="M8.5 3C4.9 3 2 5.6 2 8.8c0 1.8 1 3.4 2.6 4.4L4 15.5l2.7-1.4c.8.2 1.6.3 2.5.3h.4c-.2-.7-.3-1.4-.3-2.1 0-3.1 2.9-5.5 6.5-5.5h.5C15.6 4.9 12.4 3 8.5 3z" />
          <path d="M21.5 13.2c0-2.5-2.5-4.5-5.6-4.5S10.3 10.7 10.3 13.2s2.5 4.5 5.6 4.5c.7 0 1.4-.1 2-.3l2.4 1.2-.5-1.9c1.2-.7 1.8-1.8 1.8-3z" />
        </svg>
        worker_680
      </button>
      <a class="coop-item" href="tel:18268185209">
        <svg class="coop-ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <path d="M22 16.9v3a2 2 0 0 1-2.2 2 19.8 19.8 0 0 1-8.6-3.1 19.5 19.5 0 0 1-6-6A19.8 19.8 0 0 1 2 4.1 2 2 0 0 1 4 2h3a2 2 0 0 1 2 1.7c.1 1 .3 1.9.7 2.8a2 2 0 0 1-.5 2.1L8 9.9a16 16 0 0 0 6 6l1.3-1.3a2 2 0 0 1 2.1-.4c.9.3 1.8.6 2.8.7A2 2 0 0 1 22 16.9z" />
        </svg>
        18268185209
      </a>
      <a class="coop-item" href="https://aius.autos" target="_blank" rel="noopener noreferrer">
        <svg class="coop-ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <path d="M10 13a5 5 0 0 0 7 0l3-3a5 5 0 0 0-7-7l-1 1" />
          <path d="M14 11a5 5 0 0 0-7 0l-3 3a5 5 0 0 0 7 7l1-1" />
        </svg>
        aius.autos
      </a>
    </div>

    <el-dialog v-model="qrVisible" title="扫码添加微信" width="340px" align-center>
      <div class="qr-wrap">
        <el-image :src="qrSrc" fit="contain" class="qr-img" :preview-src-list="[qrSrc]" />
        <p class="qr-tip">请使用微信「扫一扫」添加：<strong>{{ wechatId }}</strong></p>
        <el-button type="primary" @click="copyWechat">复制微信号</el-button>
      </div>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { POST_LOGIN_REDIRECT, useAuthStore } from '@/store/auth'
import { ElMessage } from 'element-plus'
import { Cpu, Connection, DataLine } from '@element-plus/icons-vue'

const router = useRouter()
const authStore = useAuthStore()
const form = ref({ username: '', password: '' })
const loading = ref(false)

async function handleLogin() {
  if (loading.value) return
  if (!form.value.username || !form.value.password) {
    ElMessage.warning('请输入用户名和密码')
    return
  }
  loading.value = true
  try {
    const ok = await authStore.login(form.value.username, form.value.password)
    if (ok) {
      ElMessage.success('登录成功')
      router.push(POST_LOGIN_REDIRECT)
    } else {
      ElMessage.error('登录失败：账号或密码错误')
    }
  } catch (e) {
    ElMessage.error('登录失败：' + (e.message || '网络异常'))
  } finally {
    loading.value = false
  }
}

const wechatId = 'worker_680'
const qrSrc = '/wechat.jpg'
const qrVisible = ref(false)
function openWechatQr() {
  qrVisible.value = true
}
function copyWechat() {
  const ok = () => ElMessage.success('微信号已复制：' + wechatId)
  const fallback = () => {
    const ta = document.createElement('textarea')
    ta.value = wechatId
    ta.style.position = 'fixed'
    ta.style.opacity = '0'
    document.body.appendChild(ta)
    ta.select()
    try {
      document.execCommand('copy')
      ok()
    } catch (e) {
      ElMessage.error('复制失败，请手动复制：' + wechatId)
    }
    document.body.removeChild(ta)
  }
  if (navigator.clipboard && navigator.clipboard.writeText) {
    navigator.clipboard.writeText(wechatId).then(ok).catch(fallback)
  } else {
    fallback()
  }
}
</script>

<style scoped>
/* ==================== 页面底：浅灰 + 两团蓝色柔光 ==================== */
.login-page {
  position: relative;
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-direction: column;
  gap: 28px;
  padding: 40px 20px;
  overflow: hidden;
  background: var(--bg-canvas);
  font-family: -apple-system, "PingFang SC", "Segoe UI", "Microsoft YaHei", sans-serif;
}
.bg-glow {
  position: absolute;
  border-radius: 50%;
  filter: blur(90px);
  pointer-events: none;
}
.bg-glow-1 {
  width: 520px; height: 520px;
  top: -180px; left: -120px;
  background: rgba(0, 82, 217, 0.16);
}
.bg-glow-2 {
  width: 460px; height: 460px;
  bottom: -160px; right: -100px;
  background: rgba(75, 135, 255, 0.14);
}

/* ==================== 分屏卡片 ==================== */
.login-split {
  position: relative;
  z-index: 2;
  width: 100%;
  max-width: 940px;
  display: flex;
  border-radius: 12px;
  overflow: hidden;
  background: #ffffff;
  border: 1px solid var(--border-hairline);
  box-shadow: 0 12px 40px rgba(29, 33, 41, 0.10);
  animation: splitIn 0.5s cubic-bezier(0.22, 1, 0.36, 1) both;
}
@keyframes splitIn {
  from { opacity: 0; transform: translateY(16px); }
  to { opacity: 1; transform: none; }
}

/* ==================== 左：品牌区（品牌蓝渐变） ==================== */
.brand-panel {
  width: 46%;
  flex-shrink: 0;
  padding: 40px 36px 28px;
  display: flex;
  flex-direction: column;
  gap: 28px;
  color: #ffffff;
  background: linear-gradient(160deg, #0052d9 0%, #1a6bea 55%, #2f7cf6 100%);
}
.brand-top { display: flex; flex-direction: column; gap: 14px; }
.brand-logo { display: flex; align-items: center; gap: 10px; }
.brand-mark {
  width: 34px; height: 34px;
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.18);
  border: 1px solid rgba(255, 255, 255, 0.3);
  display: flex; align-items: center; justify-content: center;
  font-size: 12px; font-weight: 700; letter-spacing: 0.5px;
}
.brand-name { font-size: 16px; font-weight: 600; letter-spacing: 0.5px; }
.brand-title {
  font-size: 25px;
  line-height: 1.35;
  font-weight: 700;
  letter-spacing: -0.3px;
  margin: 0;
}
.brand-sub {
  font-size: 13px;
  line-height: 1.7;
  color: rgba(255, 255, 255, 0.82);
  margin: 0;
}

.feature-list {
  list-style: none;
  padding: 0;
  margin: 0;
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.feature-list li { display: flex; align-items: flex-start; gap: 10px; }
.feature-icon {
  width: 28px; height: 28px;
  flex-shrink: 0;
  border-radius: 7px;
  background: rgba(255, 255, 255, 0.16);
  border: 1px solid rgba(255, 255, 255, 0.24);
  display: flex; align-items: center; justify-content: center;
  font-size: 14px;
}
.feature-title { font-size: 13.5px; font-weight: 600; }
.feature-desc { font-size: 12px; color: rgba(255, 255, 255, 0.75); margin-top: 2px; }

.brand-footer {
  margin-top: auto;
  font-size: 11.5px;
  color: rgba(255, 255, 255, 0.6);
}

/* ==================== 右：表单区 ==================== */
.form-panel {
  flex: 1;
  min-width: 0;
  padding: 56px 48px 40px;
  display: flex;
  flex-direction: column;
  justify-content: center;
  background: #ffffff;
}
.form-header { margin-bottom: 26px; }
.form-header h2 {
  font-size: 22px;
  font-weight: 600;
  color: var(--text-1);
  letter-spacing: -0.3px;
  margin: 0 0 6px;
}
.form-header p { font-size: 13px; color: var(--text-3); margin: 0; }
.form-panel :deep(.el-form-item) { margin-bottom: 18px; }
.login-btn { height: 42px; font-size: 15px; letter-spacing: 4px; }

.form-footer {
  margin-top: 6px;
  font-size: 12px;
  color: var(--text-3);
  text-align: center;
}
.legal-link { color: var(--brand); text-decoration: none; }
.legal-link:hover { text-decoration: underline; }

/* ==================== 页脚 ==================== */
.page-footer {
  position: relative;
  z-index: 2;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-wrap: wrap;
  gap: 6px 16px;
  font-size: 12px;
  color: var(--text-3);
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

/* ==================== 二维码弹窗 ==================== */
.qr-wrap { display: flex; flex-direction: column; align-items: center; gap: 12px; }
.qr-img { width: 200px; height: 200px; border-radius: var(--radius-md); border: 1px solid var(--border-hairline); }
.qr-tip { font-size: 13px; color: var(--text-2); margin: 0; }

/* ==================== 窄屏：品牌区隐藏 ==================== */
@media (max-width: 860px) {
  .brand-panel { display: none; }
  .login-split { max-width: 420px; }
  .form-panel { padding: 40px 28px 32px; }
}
</style>
