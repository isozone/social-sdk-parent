<template>
  <div class="page-root">
    <el-card shadow="never" class="accounts-page">
      <!-- ===== 头部 ===== -->
      <div class="card-head">
        <div class="card-head-left">
          <div class="card-chip chip-violet">
            <el-icon><User /></el-icon>
          </div>
          <div class="card-head-text">
            <div class="card-title">账号管理</div>
            <div class="card-sub">管理与维护闲鱼账号状态</div>
          </div>
        </div>
        <el-button type="primary" @click="showLoginDialog = true">
          <el-icon><Plus /></el-icon> 添加账号
        </el-button>
      </div>

      <!-- ===== 列表 ===== -->
      <el-alert
        v-if="accounts.some(a => ['COOKIE_EXPIRED','OFFLINE'].includes(a.status))"
        type="info" show-icon :closable="true" class="relogin-guide"
        title="离线不等于过期，请先检查网络。如需重新授权，请在闲鱼官方页面验证原账号。"
      >
        <a href="https://www.goofish.com/" target="_blank" rel="noopener noreferrer">打开闲鱼官网</a>
      </el-alert>
      <el-alert v-if="recoveryUnavailable" :closable="false" type="warning"
        title="暂时无法核对发货队列，请勿重试发货。">
        <el-button text @click="loadAccounts">重新核对</el-button>
      </el-alert>
      <section v-if="recoveries.length" aria-label="发货授权与核对" class="delivery-recovery">
        <div class="recovery-heading">
          <strong>发货授权与核对</strong>
          <el-button text @click="loadAccounts" :loading="loading">刷新状态</el-button>
        </div>
        <div v-for="item in recoveries" :key="item.accountId" class="recovery-row">
          <div>
            <strong>{{ accountFor(item)?.accountName || ('账号 #' + item.accountId) }}</strong>
            <span> · {{ recoveryLabel(item.state) }}</span>
            <p>未提交 {{ item.waiting }} 笔 · 已发待回执 {{ item.awaitingAck }} 笔 · 需核对 {{ item.review }} 笔</p>
            <p v-if="item.review || item.awaitingAck">请先核对原始订单和发货记录。待回执及结果不明的任务不会自动重发。</p>
          </div>
        </div>
      </section>
      <el-table :data="accounts" stripe v-loading="loading" class="accounts-table">
        <el-table-column prop="id" label="ID" width="60" />
        <el-table-column prop="accountName" label="账号名称" width="150">
          <template #default="{ row }">
            <span class="acc-name">{{ row.accountName }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="displayName" label="昵称" width="150">
          <template #default="{ row }">
            <span class="acc-display">{{ row.displayName || '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="userId" label="用户ID" width="150" show-overflow-tooltip />
        <el-table-column prop="status" label="状态" width="130">
          <template #default="{ row }">
            <el-tag :type="statusType(row.status)" size="small" effect="light" round>{{ statusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="remark" label="备注" min-width="120" show-overflow-tooltip />
        <el-table-column label="最后登录" width="180">
          <template #default="{ row }">
            <span class="time-cell">{{ formatTime(row.lastLoginAt) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="420" fixed="right" class-name="accounts-action-cell">
          <template #default="{ row }">
            <el-button size="small" type="primary" text @click="viewDetail(row)">详情</el-button>
            <el-button size="small" type="warning" text @click="editAccount(row)">编辑</el-button>
            <el-button
              size="small" type="success" text
              @click="openChromeRelogin(row)"
            >Chrome 内扫码</el-button>
            <el-button
              size="small" type="warning" text
              @click="openCaptchaControl(row)"
            >验证码接管</el-button>
            <el-button size="small" text @click="editStatus(row)">切换状态</el-button>
            <el-button size="small" type="danger" text @click="deleteAccount(row.id)">删除</el-button>
          </template>
        </el-table-column>
        <template #empty><el-empty description="暂无账号" /></template>
      </el-table>
    </el-card>

    <!-- 添加账号对话框 -->
    <el-dialog v-model="showLoginDialog" title="添加账号" width="520px" destroy-on-close center>
      <el-tabs v-model="loginMode" class="login-tabs">
        <el-tab-pane label="二维码登录" name="qr" />
        <el-tab-pane label="Cookie 登录" name="cookie" />
      </el-tabs>

      <div v-if="loginMode === 'qr'" class="dialog-body">
        <el-alert title="扫码前请确认设备是否可信" type="info" :closable="false" show-icon style="margin-bottom:12px">
          扫码后出现的「保持登录状态」弹窗由系统自动点击「保持」（页面 8 秒后会自动选不保持），无需人工干预。仅在本人可信设备上选「保持」，共享设备请选「不保持」。有效期由闲鱼决定。
        </el-alert>
        <el-form :model="qrForm" label-width="90px">
          <el-form-item label="账号名称">
            <el-input v-model="qrForm.accountName" placeholder="如：账号A" clearable />
          </el-form-item>
          <el-form-item label="备注">
            <el-input v-model="qrForm.remark" placeholder="可选" clearable />
          </el-form-item>
        </el-form>
        <div v-if="qrState.loading" class="qr-wrap">
          <el-icon class="is-loading" :size="40"><Loading /></el-icon>
          <p>正在生成二维码...</p>
        </div>
        <div v-else-if="qrState.qrCodeDataUrl" class="qr-wrap">
          <img :src="qrState.qrCodeDataUrl" alt="二维码" class="qr-image" />
          <p class="qr-tip">请使用闲鱼 APP 扫码登录</p>
          <p v-if="qrState.status === 'SCANNED'" class="qr-msg qr-scanned">
            <el-icon><SuccessFilled /></el-icon> 已扫码，请在手机上确认
          </p>
          <p v-if="qrState.status === 'VERIFICATION_REQUIRED'" class="qr-msg">
            <el-alert title="需要验证" type="warning" :closable="false" show-icon />
          </p>
          <p v-if="qrState.status === 'EXPIRED'" class="qr-msg">
            <el-alert title="二维码已过期" type="error" :closable="false" show-icon>
              <template #default>请重新生成二维码</template>
            </el-alert>
          </p>
          <p v-if="qrState.status === 'ERROR'" class="qr-msg">
            <el-alert :title="qrState.message || '生成失败'" type="error" :closable="false" show-icon />
          </p>
        </div>
        <div v-else-if="qrState.error" class="qr-wrap">
          <el-alert :title="qrState.message || '生成失败'" type="error" :closable="false" show-icon />
        </div>
        <div class="qr-actions" v-if="qrState.qrCodeDataUrl || qrState.error">
          <el-button v-if="qrState.status === 'EXPIRED'" type="primary" @click="refreshQrCode">
            <el-icon><Refresh /></el-icon> 刷新二维码
          </el-button>
          <el-button v-if="['WAITING','SCANNED'].includes(qrState.status)" type="danger" plain @click="cancelQrLogin">
            <el-icon><Close /></el-icon> 取消登录
          </el-button>
        </div>
      </div>

      <div v-if="loginMode === 'cookie'" class="dialog-body">
        <el-form :model="loginForm" label-width="90px">
          <el-form-item label="账号名称">
            <el-input v-model="loginForm.accountName" placeholder="如：账号A" clearable />
          </el-form-item>
          <el-form-item label="Cookie">
            <el-input v-model="loginForm.cookieHeader" type="textarea" :rows="4" placeholder="粘贴 Cookie 字符串" />
          </el-form-item>
          <el-form-item label="备注">
            <el-input v-model="loginForm.remark" placeholder="可选" clearable />
          </el-form-item>
        </el-form>
      </div>

      <template #footer>
        <el-button @click="closeDialog">取消</el-button>
        <el-button
          v-if="loginMode === 'cookie'" type="primary" :loading="submitting"
          @click="handleCookieLogin"
        >确定</el-button>
        <el-button
          v-else type="primary" :loading="qrState.submitting" :disabled="!qrForm.accountName || !!qrState.qrCodeDataUrl"
          @click="handleQrLogin"
        >生成二维码</el-button>
      </template>
    </el-dialog>

    <!-- 切换状态对话框 -->
    <el-dialog v-model="showStatusDialog" title="切换状态" width="360px" center>
      <el-form :model="statusForm" label-width="90px">
        <el-form-item label="状态">
          <el-select v-model="statusForm.status" style="width:100%;">
            <el-option label="活跃" value="ACTIVE" />
            <el-option label="禁用" value="DISABLED" />
            <el-option label="冻结" value="FROZEN" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="statusForm.remark" clearable />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="showStatusDialog = false">取消</el-button>
        <el-button type="primary" @click="handleStatusUpdate">确定</el-button>
      </template>
    </el-dialog>

    <!-- 编辑账号对话框 -->
    <el-dialog v-model="showEditDialog" title="编辑账号" width="520px" center>
      <el-form :model="editForm" label-width="90px">
        <el-form-item label="账号名称">
          <el-input v-model="editForm.accountName" placeholder="账号名称" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="editForm.status" style="width: 100%;">
            <el-option label="活跃" value="ACTIVE" />
            <el-option label="禁用" value="DISABLED" />
            <el-option label="冻结" value="FROZEN" />
            <el-option label="Cookie 过期" value="COOKIE_EXPIRED" />
          </el-select>
        </el-form-item>
        <el-form-item label="Cookie">
          <el-input v-model="editForm.cookieHeader" type="textarea" :rows="6" placeholder="粘贴新的 Cookie 字符串以更换；留空则保持原 Cookie 不变" />
          <div style="font-size:12px;color:var(--text-3);margin-top:4px;">传入新 Cookie 会自动重置登录时间并将状态置为 ACTIVE</div>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="editForm.remark" placeholder="可选" clearable />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="showEditDialog = false">取消</el-button>
        <el-button type="primary" :loading="editSubmitting" @click="handleEdit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 重新登录二维码对话框 -->
    <el-dialog v-model="showReloginDialog" title="重新登录" width="420px" center>
      <el-alert
        v-if="reloginForm.status === 'COOKIE_EXPIRED'"
        title="登录已失效，请本人使用原闲鱼账号重新授权"
        type="warning" :closable="false" show-icon
        style="margin-bottom:16px;"
      />
      <el-alert
        v-else
        title="离线不一定是登录过期，请先检查网络。若平台要求验证，请本人完成验证。"
        type="info" :closable="false" show-icon
        style="margin-bottom:16px;"
      />

      <div style="margin-bottom:12px;font-weight:600;">账号：<span class="brand-gradient-text">{{ reloginForm.accountName }}</span></div>

      <el-alert title="扫码后请留意闲鱼官方页面的倒计时" type="info" :closable="false" show-icon style="margin-bottom:12px">
        若出现「保持登录状态」，仅在本人可信设备上自行选择「保持」；共享设备选「不保持」。登录有效期由闲鱼决定。
      </el-alert>
      <div v-if="reloginState.loading" class="qr-wrap">
        <el-icon class="is-loading" :size="40"><Loading /></el-icon>
        <p>正在生成二维码...</p>
      </div>
      <div v-else-if="reloginState.qrCodeDataUrl" class="qr-wrap">
        <img :src="reloginState.qrCodeDataUrl" alt="二维码" class="qr-image" />
        <p class="qr-tip">请使用闲鱼 APP 扫码登录</p>
        <p v-if="reloginState.status === 'SCANNED'" class="qr-msg qr-scanned">
          <el-icon><SuccessFilled /></el-icon> 已扫码，请在手机上确认
        </p>
        <p v-if="reloginState.status === 'EXPIRED'" class="qr-msg">
          <el-alert title="二维码已过期" type="error" :closable="false" show-icon>
            <template #default>请重新生成二维码</template>
          </el-alert>
        </p>
      </div>
      <div v-else-if="reloginState.error" class="qr-wrap">
        <el-alert :title="reloginState.message || '生成失败'" type="error" :closable="false" show-icon />
      </div>

      <div class="qr-actions" v-if="reloginState.qrCodeDataUrl || reloginState.error">
        <el-button v-if="reloginState.status === 'EXPIRED'" type="primary" @click="refreshReloginQr">
          <el-icon><Refresh /></el-icon> 刷新二维码
        </el-button>
        <el-button v-if="['WAITING','SCANNED'].includes(reloginState.status)" type="danger" plain @click="cancelRelogin">
          <el-icon><Close /></el-icon> 取消登录
        </el-button>
      </div>

      <template #footer>
        <el-button @click="closeReloginDialog">关闭</el-button>
        <el-button type="primary" :loading="reloginState.submitting" :disabled="!!reloginState.qrCodeDataUrl" @click="handleReloginQr">生成二维码</el-button>
      </template>
    </el-dialog>
    <!-- Chrome 扫码画面（headless 无窗口，必须回显截图） -->
    <el-dialog v-model="chromeShotVisible" title="Chrome 内扫码" width="760px"
               :close-on-click-modal="false" @close="closeChromeShot">
      <div class="shot-box">
        <el-image v-if="chromeShotData" :src="chromeShotData" :preview-src-list="[chromeShotData]"
             :initial-index="0" fit="contain" class="shot-img" preview-teleport
             alt="登录页画面" />
        <div v-else class="shot-empty">{{ chromeShotMsg || '载入中…' }}</div>
      </div>
      <div class="shot-tip">{{ chromeShotMsg }}　·　点击图片可全屏放大后再扫码</div>
      <template #footer>
        <el-button @click="doChromeLogout" :loading="chromeLogouting">退出登录并重新出码</el-button>
        <el-button @click="refreshChromeShot">刷新画面</el-button>
        <el-button type="primary" @click="closeChromeShot">关闭</el-button>
      </template>
    </el-dialog>


    <!-- 账号详情抽屉 -->
    <el-drawer v-model="showDetailDrawer" :title="`账号详情 — ${detailForm.accountName || ''}`" size="560px" destroy-on-close>
      <div v-loading="detailLoading" class="drawer-body">
        <!-- 头像 + 基本信息 -->
        <div class="detail-header">
          <el-avatar :size="72" :src="detailForm.avatar" class="detail-avatar">
            {{ detailForm.displayName ? detailForm.displayName.charAt(0) : '?' }}
          </el-avatar>
          <div>
            <h3 class="detail-name">{{ detailForm.displayName || '—' }}</h3>
            <p class="detail-account">{{ detailForm.accountName }}</p>
            <el-tag :type="statusType(detailForm.status)" size="small" round>{{ statusLabel(detailForm.status) }}</el-tag>
          </div>
        </div>

        <!-- 统计 -->
        <div class="stat-grid">
          <div class="stat-item">
            <div class="metric-value" style="color:var(--brand-2);">{{ detailForm.followers || 0 }}</div>
            <div class="metric-label">粉丝</div>
          </div>
          <div class="stat-item">
            <div class="metric-value" style="color:var(--color-success);">{{ detailForm.following || 0 }}</div>
            <div class="metric-label">关注</div>
          </div>
          <div class="stat-item">
            <div class="metric-value" style="color:var(--color-warning);">{{ detailForm.soldCount || 0 }}</div>
            <div class="metric-label">卖出</div>
          </div>
          <div class="stat-item">
            <div class="metric-value" style="color:var(--color-danger);">{{ detailForm.purchaseCount || 0 }}</div>
            <div class="metric-label">买过</div>
          </div>
        </div>

        <!-- 详细资料 -->
        <el-descriptions :column="2" border class="detail-desc" size="default">
          <el-descriptions-item label="用户ID">{{ detailForm.userId || '—' }}</el-descriptions-item>
          <el-descriptions-item label="IP 属地">{{ detailForm.ipLocation || '—' }}</el-descriptions-item>
          <el-descriptions-item label="个人简介" :span="2">{{ detailForm.introduction || '—' }}</el-descriptions-item>
          <el-descriptions-item label="在售宝贝">{{ detailForm.onSaleCount || 0 }}</el-descriptions-item>
          <el-descriptions-item label="收藏数">{{ detailForm.collectionCount || 0 }}</el-descriptions-item>
          <el-descriptions-item label="店铺等级">{{ detailForm.shopLevel || '—' }}</el-descriptions-item>
          <el-descriptions-item label="信用分">{{ detailForm.creditScore || 0 }}</el-descriptions-item>
          <el-descriptions-item label="评价数">{{ detailForm.reviewNum || 0 }}</el-descriptions-item>
          <el-descriptions-item label="备注" :span="2">{{ detailForm.remark || '—' }}</el-descriptions-item>
          <el-descriptions-item label="最后登录">{{ formatTime(detailForm.lastLoginAt) }}</el-descriptions-item>
          <el-descriptions-item label="上次同步">{{ formatTime(detailForm.profileSyncedAt) }}</el-descriptions-item>
        </el-descriptions>

        <!-- 操作 -->
        <div class="detail-actions">
          <el-button type="primary" :loading="detailSyncing" @click="syncProfile" class="full-btn">
            <el-icon><Refresh /></el-icon> 刷新实时数据
          </el-button>
          <el-button @click="copyCookie" class="full-btn">复制 Cookie</el-button>
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, watch, onMounted, onUnmounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  User, Plus, Refresh, Avatar, ChatLineSquare,
  Loading, SuccessFilled, Close, UserFilled
} from '@element-plus/icons-vue'
import {
  chromeReloginStart,
  chromeReloginStatus,
  chromeReloginShot,
  chromeReloginLogout,
} from '@/api/renew'
import api from '@/api/request'

// ==================== 工具函数 ====================
function formatTime(t) {
  if (!t) return '—'
  return t.replace('T', ' ').substring(0, 19)
}

const statusMap = {
  ACTIVE: { type: 'success', label: '在线' },
  DISABLED: { type: 'info', label: '离线' },
  FROZEN: { type: 'danger', label: '冻结' },
  COOKIE_EXPIRED: { type: 'warning', label: '过期' },
  OFFLINE: { type: 'info', label: '离线' }
}
function statusType(s) { return (statusMap[s] || statusMap.OFFLINE).type }
function statusLabel(s) { return (statusMap[s] || statusMap.OFFLINE).label }

// ==================== 列表 ====================
const accounts = ref([])
const loading = ref(false)
const recoveries = ref([])
const recoveryUnavailable = ref(false)
let loadGeneration = 0
const accountFor = item => accounts.value.find(row => row.id === item.accountId)
const recoveryLabel = state => ({
  READY: '原账号已核验，仅未提交且符合规则的任务进入正常调度',
  REAUTH: '已暂停，请使用原账号扫码验证',
  UNKNOWN: '暂时无法确认登录状态，等待下次检查',
  LOCKED: '已暂停，请先处理账号限制'
})[state] || '已暂停，待核对'

async function loadAccounts() {
  const current = ++loadGeneration
  loading.value = true
  recoveries.value = []
  recoveryUnavailable.value = false
  try {
    const res = await api.get('/accounts')
    if (current !== loadGeneration) return
    if (!res.success) {
      accounts.value = []
      ElMessage.error(res.message || '加载账号列表失败')
      return
    }
    accounts.value = res.data
    const status = await api.get('/accounts/recovery/status')
    if (current !== loadGeneration) return
    if (status.success && Array.isArray(status.data)) recoveries.value = status.data.filter(accountFor)
    else recoveryUnavailable.value = true
  } catch (e) {
    if (current === loadGeneration) recoveryUnavailable.value = true
  } finally { if (current === loadGeneration) loading.value = false }
}

// ==================== 状态切换 ====================
const showStatusDialog = ref(false)
const statusForm = ref({ id: null, status: 'ACTIVE', remark: '' })

function editStatus(row) {
  statusForm.value = { id: row.id, status: row.status, remark: row.remark || '' }
  showStatusDialog.value = true
}

async function handleStatusUpdate() {
  try {
    const res = await api.put(`/accounts/${statusForm.value.id}/status`, {
      status: statusForm.value.status,
      remark: statusForm.value.remark
    })
    if (res.success) {
      ElMessage.success('状态已更新')
      showStatusDialog.value = false
      await loadAccounts()
    } else {
      ElMessage.error(res.message || '状态更新失败')
    }
  } catch (e) { /* 拦截器已提示 */ }
}

async function deleteAccount(id) {
  await ElMessageBox.confirm('确认删除该账号？', '提示', { type: 'warning' })
  try {
    const res = await api.delete(`/accounts/${id}`)
    if (res.success) {
      ElMessage.success('已删除')
      await loadAccounts()
    } else {
      ElMessage.error(res.message || '删除账号失败')
    }
  } catch (e) { /* 拦截器已提示 */ }
}

// ==================== 编辑账号 ====================
const showEditDialog = ref(false)
const editSubmitting = ref(false)
const editForm = ref({ id: null, accountName: '', status: 'ACTIVE', cookieHeader: '', remark: '' })

function editAccount(row) {
  editForm.value = {
    id: row.id,
    accountName: row.accountName || '',
    status: row.status || 'ACTIVE',
    cookieHeader: '',
    remark: row.remark || ''
  }
  showEditDialog.value = true
}

async function handleEdit() {
  if (!editForm.value.id) return
  if (!editForm.value.accountName) {
    ElMessage.warning('请填写账号名称')
    return
  }
  editSubmitting.value = true
  try {
    const payload = {
      accountName: editForm.value.accountName,
      status: editForm.value.status,
      remark: editForm.value.remark
    }
    if (editForm.value.cookieHeader && editForm.value.cookieHeader.trim()) {
      payload.cookieHeader = editForm.value.cookieHeader.trim()
    }
    const res = await api.put(`/accounts/${editForm.value.id}`, payload)
    if (res.success) {
      ElMessage.success('账号已更新')
      showEditDialog.value = false
      await loadAccounts()
    }
  } catch (e) { /* handled by interceptor */ }
  finally { editSubmitting.value = false }
}

// ==================== 重新登录 ====================
const showReloginDialog = ref(false)

// This random generation belongs to a manager dialog, never a browser identity.
function qrGeneration(attempt) {
  return attempt.generation ? { headers: { 'X-Sdk-Dialog-Generation': attempt.generation } } : {}
}
function discardManaged(attempt, data = attempt) {
  if (!attempt.generation || !data?.owned || !data.sessionId || attempt.discarded ||
      ['SUCCESS', 'CANCELLED', 'ERROR', 'EXPIRED'].includes(data.status)) return
  attempt.discarded = true
  api.delete('/accounts/qr-login/attempt', {
    ...qrGeneration(attempt), params: { sessionId: data.sessionId }
  }).catch(() => {}) // The server also expires abandoned attempts.
}
const reloginForm = ref({ id: null, accountName: '', status: '' })
const reloginState = ref({
  loading: false, sessionId: null, status: null,
  qrCodeDataUrl: null, message: null, error: false, submitting: false
})
let reloginPollTimer = null

function resetReloginState() {
  discardManaged(reloginState.value)
  stopReloginPolling()
  reloginState.value = {
    loading: false, sessionId: null, status: null,
    qrCodeDataUrl: null, message: null, error: false, submitting: false
  }
}

function stopReloginPolling() {
  if (reloginPollTimer) { clearInterval(reloginPollTimer); reloginPollTimer = null }
}

function closeReloginDialog() {
  showReloginDialog.value = false
  stopReloginPolling()
  resetReloginState()
}

async function handleReloginQr() {
  if (!reloginForm.value.id) return
  if (!(showReloginDialog.value) || reloginState.value.submitting || reloginState.value.qrCodeDataUrl) return
  const attempt = reloginState.value
  attempt.generation = globalThis.crypto?.randomUUID?.()
  reloginState.value.submitting = true
  reloginState.value.loading = true
  reloginState.value.error = false

  try {
    const res = await api.post('/accounts/qr-login', {
      accountName: reloginForm.value.accountName,
      accountId: reloginForm.value.id
    }, qrGeneration(attempt))
    if (attempt !== reloginState.value) {
      discardManaged(attempt, res.data)
      return
    }
    if (res.success && res.data) {
      attempt.owned = res.data.owned === true
      const data = res.data
      Object.assign(reloginState.value, {
        sessionId: data.sessionId, qrCodeDataUrl: data.qrCodeDataUrl,
        status: data.status, message: data.message, loading: false
      })
      if (data.status === 'SUCCESS') {
        ElMessage.success('原账号已重新登录，请核对发货状态')
        closeReloginDialog()
        await loadAccounts()
      } else {
        startReloginPolling()
      }
    } else {
      reloginState.value.error = true
      reloginState.value.message = res.message || '生成二维码失败'
      reloginState.value.loading = false
    }
  } catch (e) {
    if (attempt !== reloginState.value) return
    reloginState.value.error = true
    reloginState.value.message = '生成二维码失败: ' + (e.message || '未知错误')
    reloginState.value.loading = false
  } finally {
    if (attempt === reloginState.value) attempt.submitting = false
  }
}

function startReloginPolling() {
  stopReloginPolling()
  const attempt = reloginState.value
  let pending = false
  reloginPollTimer = setInterval(async () => {
    if (pending || attempt !== reloginState.value || !attempt.sessionId) return
    pending = true
    try {
      const res = await api.get('/accounts/qr-login/status', { ...qrGeneration(attempt), params: { sessionId: attempt.sessionId } })
      if (attempt !== reloginState.value) return
      if (res.code === 'ATTEMPT_UNAVAILABLE') {
        stopReloginPolling()
        Object.assign(attempt, { status: 'ERROR', message: '本次登录已不可用，请重新发起', error: true, qrCodeDataUrl: null })
        return
      }
      if (res.success && res.data) {
        if (res.data.sessionId && res.data.sessionId !== attempt.sessionId) return
        const data = res.data
        reloginState.value.status = data.status
        reloginState.value.message = data.message

        if (data.status === 'SUCCESS') {
          stopReloginPolling()
          ElMessage.success('原账号已重新登录，请核对发货状态')
          closeReloginDialog()
          await loadAccounts()
        } else if (data.status === 'SCANNED') {
          reloginState.value.message = '已扫码，请在手机上确认'
        } else if (['EXPIRED','CANCELLED','ERROR'].includes(data.status)) {
          stopReloginPolling()
          if (data.status === 'CANCELLED') {
            ElMessage.info('已取消登录')
            closeReloginDialog()
          } else {
            reloginState.value.error = true
            if (data.status === 'ERROR') reloginState.value.qrCodeDataUrl = null
            reloginState.value.message = data.message || '登录失败或已过期'
          }
        }
      }
    } catch (e) { /* transient: wait for the next scheduled check */ }
    finally { pending = false }
  }, 3000)
}

async function refreshReloginQr() {
  resetReloginState()
  reloginState.value.loading = true
  await handleReloginQr()
}

async function cancelRelogin() {
  stopReloginPolling()
  discardManaged(reloginState.value)
  reloginState.value.status = 'CANCELLED'
  ElMessage.info('已取消登录')
  closeReloginDialog()
}

function reloginAccount(row) {
  reloginForm.value = {
    id: row.id,
    accountName: row.accountName || row.displayName || ('账号#' + row.id),
    status: row.status || ''
  }
  resetReloginState()
  showReloginDialog.value = true
  handleReloginQr()
}

// ==================== Cookie 登录 ====================
const showLoginDialog = ref(false)
const loginMode = ref('qr')
const submitting = ref(false)
const loginForm = ref({ accountName: '', cookieHeader: '', remark: '' })

async function handleCookieLogin() {
  if (!loginForm.value.accountName || !loginForm.value.cookieHeader) {
    ElMessage.warning('请填写账号名称和 Cookie')
    return
  }
  submitting.value = true
  try {
    const res = await api.post('/accounts/login', loginForm.value)
    if (res.success) {
      ElMessage.success('账号添加成功')
      closeDialog()
      await loadAccounts()
    }
  } catch (e) { /* handled by interceptor */ }
  finally { submitting.value = false }
}

// ==================== 二维码登录 ====================
const qrForm = ref({ accountName: '', remark: '' })
const qrState = ref({
  loading: false, sessionId: null, status: null,
  qrCodeDataUrl: null, message: null, error: false, submitting: false
})
let qrPollTimer = null

function closeDialog() {
  showLoginDialog.value = false
  stopQrPolling()
  resetQrState()
  loginMode.value = 'qr'
  qrForm.value = { accountName: '', remark: '' }
  loginForm.value = { accountName: '', cookieHeader: '', remark: '' }
}

function resetQrState() {
  discardManaged(qrState.value)
  stopQrPolling()
  qrState.value = {
    loading: false, sessionId: null, status: null,
    qrCodeDataUrl: null, message: null, error: false, submitting: false
  }
}

function stopQrPolling() {
  if (qrPollTimer) { clearInterval(qrPollTimer); qrPollTimer = null }
}

async function handleQrLogin() {
  if (!qrForm.value.accountName) {
    ElMessage.warning('请填写账号名称')
    return
  }
  if (!(showLoginDialog.value && loginMode.value === 'qr') || qrState.value.submitting || qrState.value.qrCodeDataUrl) return
  const attempt = qrState.value
  attempt.generation = globalThis.crypto?.randomUUID?.()
  qrState.value.submitting = true
  qrState.value.loading = true
  qrState.value.error = false

  try {
    const res = await api.post('/accounts/qr-login', qrForm.value, qrGeneration(attempt))
    if (attempt !== qrState.value) {
      discardManaged(attempt, res.data)
      return
    }
    if (res.success && res.data) {
      attempt.owned = res.data.owned === true
      const data = res.data
      Object.assign(qrState.value, {
        sessionId: data.sessionId, qrCodeDataUrl: data.qrCodeDataUrl,
        status: data.status, message: data.message, loading: false
      })
      if (data.status === 'SUCCESS') {
        ElMessage.success('二维码登录成功！账号已添加')
        closeDialog()
        await loadAccounts()
      } else {
        startQrPolling()
      }
    } else {
      qrState.value.error = true
      qrState.value.message = res.message || '生成二维码失败'
      qrState.value.loading = false
    }
  } catch (e) {
    if (attempt !== qrState.value) return
    qrState.value.error = true
    qrState.value.message = '生成二维码失败: ' + (e.message || '未知错误')
    qrState.value.loading = false
  } finally {
    if (attempt === qrState.value) attempt.submitting = false
  }
}

function startQrPolling() {
  stopQrPolling()
  const attempt = qrState.value
  let pending = false
  qrPollTimer = setInterval(async () => {
    if (pending || attempt !== qrState.value || !attempt.sessionId) return
    pending = true
    try {
      const res = await api.get('/accounts/qr-login/status', { ...qrGeneration(attempt), params: { sessionId: attempt.sessionId } })
      if (attempt !== qrState.value) return
      if (res.code === 'ATTEMPT_UNAVAILABLE') {
        stopQrPolling()
        Object.assign(attempt, { status: 'ERROR', message: '本次登录已不可用，请重新发起', error: true, qrCodeDataUrl: null })
        return
      }
      if (res.success && res.data) {
        if (res.data.sessionId && res.data.sessionId !== attempt.sessionId) return
        const data = res.data
        qrState.value.status = data.status
        qrState.value.message = data.message
        if (data.status === 'SUCCESS') {
          stopQrPolling()
          ElMessage.success('二维码登录成功！账号已添加')
          closeDialog()
          await loadAccounts()
        } else if (data.status === 'SCANNED') {
          qrState.value.message = '已扫码，请在手机上确认'
        } else if (['EXPIRED','CANCELLED','ERROR'].includes(data.status)) {
          stopQrPolling()
          if (data.status === 'CANCELLED') {
            ElMessage.info('已取消登录')
            closeDialog()
          } else {
            qrState.value.error = true
            if (data.status === 'ERROR') qrState.value.qrCodeDataUrl = null
            qrState.value.message = data.message || '登录失败或已过期'
          }
        }
      }
    } catch (e) { /* transient: wait for the next scheduled check */ }
    finally { pending = false }
  }, 3000)
}

async function refreshQrCode() {
  resetQrState()
  qrState.value.loading = true
  await handleQrLogin()
}

async function cancelQrLogin() {
  stopQrPolling()
  discardManaged(qrState.value)
  qrState.value.status = 'CANCELLED'
  ElMessage.info('已取消登录')
  closeDialog()
}

// ==================== 详情抽屉 ====================
const showDetailDrawer = ref(false)
const detailLoading = ref(false)
const detailSyncing = ref(false)
const detailForm = ref({
  id: null, accountName: '', displayName: '', userId: '', avatar: '', status: '',
  remark: '', introduction: '', ipLocation: '', followers: 0, following: 0,
  soldCount: 0, purchaseCount: 0, collectionCount: 0, onSaleCount: 0,
  shopLevel: '', creditScore: 0, reviewNum: 0, lastLoginAt: '', profileSyncedAt: '', cookieHeader: ''
})

function openChromeRelogin(row) {
  // 先弹窗再发请求：chrome-start 需要启动容器并做退出+两次导航，
  // 同步等待会让用户盯 5~10 秒空白；先给可见反馈，画面到了再替换。
  chromeShotAccId.value = row.id
  chromeShotData.value = ''
  chromeShotMsg.value = '正在打开登录页，请稍候…'
  chromeShotVisible.value = true
  chromeStarting.value = true
  startChromePoll(row.id)
  chromeReloginStart(row.id).then((res) => {
    if (res && res.success === false) {
      chromeShotMsg.value = res.message || '打开登录页失败'
      stopChromePoll()
      return
    }
    // 首次截图若被 shotBusy 挡掉或失败，定时刷新永远不会建立，弹窗会永久停在
    // 「正在打开登录页，请稍候…」。这里先释放守卫并强制建立 5s 兜底轮询，保证自愈。
    shotBusy = false
    refreshChromeShot()
    ensureChromeShotTimer()
  }).catch((e) => {
    chromeShotMsg.value = '打开失败：' + (e?.message || e)
    stopChromePoll()
    ensureChromeShotTimer()
  }).finally(() => {
    chromeStarting.value = false
  })
}

function openCaptchaControl(row) {
  window.open(`/captcha-control?accountId=${row.id}`, '_blank')
}

const chromeShotVisible = ref(false)
const chromeShotData = ref('')
const chromeShotMsg = ref('')
const chromeShotAccId = ref(null)
const chromeLogouting = ref(false)
const chromeStarting = ref(false)
const shotBusy = ref(false)

async function doChromeLogout() {
  const id = chromeShotAccId.value
  if (!id) return
  chromeLogouting.value = true
  chromeShotMsg.value = '正在退出容器内登录态…'
  try {
    const res = await chromeReloginLogout(id)
    const d = (res && res.data) || {}
    chromeShotMsg.value = d.message || (res && res.message) || '已退出登录'
    setTimeout(refreshChromeShot, 1500)
  } catch (e) {
    chromeShotMsg.value = '退出登录失败：' + (e?.message || e)
  } finally {
    chromeLogouting.value = false
  }
}
let chromePoll = null
let shotTimer = null

function ensureChromeShotTimer() {
  if (shotTimer == null && chromeShotVisible.value) {
    shotTimer = setInterval(refreshChromeShot, 5000)
  }
}

async function refreshChromeShot() {
  const id = chromeShotAccId.value
  if (!id) return
  // 上次截图尚未返回时安排短延时重试，不直接丢弃本次刷新请求
  if (shotBusy) {
    setTimeout(refreshChromeShot, 500)
    return
  }
  shotBusy = true
  try {
    const res = await chromeReloginShot(id)
    if (res && res.success === false) {
      chromeShotMsg.value = res.message || '截图失败'
      return
    }
    const d = (res && res.data) || {}
    if (d.image) {
      chromeShotData.value = 'data:image/jpeg;base64,' + d.image
      chromeShotMsg.value = d.message || '请用闲鱼 App 扫描画面中的二维码'
    }
  } catch (e) {
    chromeShotMsg.value = '截图请求失败：' + (e?.message || e)
  } finally {
    shotBusy = false
    ensureChromeShotTimer()
  }
}

function closeChromeShot() {
  chromeShotVisible.value = false
  stopChromePoll()
  if (shotTimer) { clearInterval(shotTimer); shotTimer = null }
}

function stopChromePoll() {
  if (chromePoll) { clearInterval(chromePoll); chromePoll = null }
}

function startChromePoll(accountId) {
  stopChromePoll()
  let ticks = 0
  chromePoll = setInterval(async () => {
    if (++ticks > 90) {
      stopChromePoll()
      ElMessage.warning('等待扫码超时（3 分钟），可重新点击「Chrome 内扫码」')
      return
    }
    try {
      const res = await chromeReloginStatus(accountId)
      const d = (res && res.data) || {}
      if (d.status === 'SUCCESS') {
        stopChromePoll()
        if (d.ticketType === 'LONG_TERM') {
          ElMessage.success('登录态已回写，并已确认持久票据（unb+sgcookie），不再是 24 小时过期')
        } else {
          ElMessage.warning('登录态已回写，但未检测到持久票据，可能仍会约 24h 失效')
        }
        loadAccounts()
      }
    } catch (e) { /* 单次轮询失败忽略，等下一轮 */ }
  }, 2000)
}

async function viewDetail(row) {  detailForm.value = { ...row }
  showDetailDrawer.value = true
  detailLoading.value = true
  try {
    const res = await api.get(`/accounts/${row.id}/profile`)
    if (res.success && res.data) {
      const d = res.data
      Object.assign(detailForm.value, {
        displayName: d.displayName || detailForm.value.displayName,
        avatar: d.avatar || detailForm.value.avatar,
        introduction: d.introduction || '',
        ipLocation: d.ipLocation || '',
        followers: d.followers || 0, following: d.following || 0,
        soldCount: d.soldCount || 0, purchaseCount: d.purchaseCount || 0,
        collectionCount: d.collectionCount || 0, onSaleCount: d.onSaleCount || 0,
        shopLevel: d.shopLevel || '', creditScore: d.creditScore || 0, reviewNum: d.reviewNum || 0
      })
    } else {
      ElMessage.warning('未能确认最新状态，请查看账号列表。')
      await loadAccounts()
      const current = accounts.value.find(a => a.id === row.id)
      if (detailForm.value.id === row.id && current) detailForm.value.status = current.status
    }
  } catch (e) { ElMessage.warning('连接失败，未确认是否需要重新登录。') }
  finally { detailLoading.value = false }
}

async function syncProfile() {
  if (!detailForm.value.id) return
  detailSyncing.value = true
  try {
    const res = await api.post(`/accounts/${detailForm.value.id}/profile/sync`)
    if (res.success && res.data) {
      const d = res.data
      Object.assign(detailForm.value, {
        displayName: d.displayName || detailForm.value.displayName,
        avatar: d.avatar || detailForm.value.avatar,
        introduction: d.introduction || '',
        ipLocation: d.ipLocation || '',
        followers: d.followers || 0, following: d.following || 0,
        soldCount: d.soldCount || 0, purchaseCount: d.purchaseCount || 0,
        collectionCount: d.collectionCount || 0, onSaleCount: d.onSaleCount || 0,
        shopLevel: d.shopLevel || '', creditScore: d.creditScore || 0, reviewNum: d.reviewNum || 0,
        profileSyncedAt: d.syncedAt || ''
      })
      ElMessage.success('数据已同步到数据库')
      await loadAccounts()
    } else {
      ElMessage.warning(res.message || '同步失败，请检查 Cookie 状态')
      await loadAccounts()
    }
  } catch (e) { ElMessage.error('同步失败') }
  finally { detailSyncing.value = false }
}

async function copyCookie() {
  if (!detailForm.value.cookieHeader) {
    ElMessage.warning('该账号暂无 Cookie')
    return
  }
  try {
    await navigator.clipboard.writeText(detailForm.value.cookieHeader)
    ElMessage.success('Cookie 已复制到剪贴板')
  } catch (e) {
    const textarea = document.createElement('textarea')
    textarea.value = detailForm.value.cookieHeader
    document.body.appendChild(textarea)
    textarea.select()
    document.execCommand('copy')
    document.body.removeChild(textarea)
    ElMessage.success('Cookie 已复制到剪贴板')
  }
}

// Closing via the title bar, pressing Escape, changing tabs or replacing the
// target account invalidates that dialog instance, including in-flight replies.
watch([showLoginDialog, loginMode], ([open, mode]) => {
  if (!open || mode !== 'qr') resetQrState()
}, { flush: 'sync' })
watch(showReloginDialog, open => {
  if (!open) resetReloginState()
}, { flush: 'sync' })
onUnmounted(() => {
  stopChromePoll()
  if (shotTimer) { clearInterval(shotTimer); shotTimer = null }
  ++loadGeneration
  resetQrState()
  resetReloginState()
})

onMounted(loadAccounts)
</script>

<style scoped>
.shot-box { display: flex; justify-content: center; min-height: 520px; background: var(--bg-surface-2, #f7f8fa); border-radius: 8px; overflow: hidden; }
.shot-img { width: 100%; object-fit: contain; }
.shot-empty { align-self: center; color: var(--el-text-color-secondary, #909399); font-size: 14px; padding: 20px; }
.shot-tip { margin-top: 10px; font-size: 13px; color: var(--el-text-color-secondary, #909399); text-align: center; }

/* ===== 页面布局 ===== */
.accounts-page .el-card__header { padding: 20px; }
.accounts-table { margin-top: 16px; }

/* ===== 账号名单元格 ===== */
.acc-name { font-weight: 600; color: var(--text-1); }
.acc-display { color: var(--text-2); }
.time-cell { color: var(--text-3); font-size: var(--font-sm); }

/* ===== 二维码区域 ===== */
.qr-wrap { text-align: center; padding: 24px 0; }
.qr-image { width: 260px; height: 260px; border: 1px solid var(--border); border-radius: var(--radius-lg); padding: 12px; background: var(--bg-surface-1); box-shadow: 0 4px 16px rgba(0,0,0,0.06); }
.qr-tip { margin-top: 14px; color: var(--text-2); font-size: var(--font-md); }
.qr-msg { margin-top: 12px; display: flex; align-items: center; justify-content: center; gap: 6px; }
.qr-scanned { color: var(--color-success) !important; font-weight: 600; }
.qr-actions { display: flex; justify-content: center; gap: 12px; margin-top: 16px; }

/* ===== 对话框 tabs ===== */
.login-tabs { margin-bottom: 20px; }
.dialog-body { max-height: 60vh; overflow-y: auto; }

/* ===== 详情抽屉 ===== */
.drawer-body { padding: 24px; }
.detail-header { display: flex; align-items: center; gap: 16px; margin-bottom: 24px; padding-bottom: 20px; border-bottom: 1px solid var(--border); }
.detail-avatar { background: var(--brand); color: #fff; font-size: 28px; }
.detail-name { margin: 0 0 2px; font-size: 18px; font-weight: 700; color: var(--text-1); }
.detail-account { margin: 0 0 8px; font-size: 13px; color: var(--text-3); }
.stat-grid { display: grid; grid-template-columns: repeat(4, 1fr); gap: 12px; margin-bottom: 24px; }
.stat-item { text-align: center; padding: 14px 8px; background: var(--bg-soft); border-radius: var(--radius-md); }
.stat-item .metric-value { font-size: 22px; font-weight: 700; }
.stat-item .metric-label { font-size: 12px; color: var(--text-3); margin-top: 4px; }
.detail-desc { margin-bottom: 20px; }
.detail-actions { display: flex; gap: 12px; }
.full-btn { flex: 1; }
.brand-gradient-text { font-weight: 600; }
</style>

<style scoped>
.delivery-recovery { border: 1px solid var(--el-border-color); border-radius: 10px; padding: 12px 16px; margin-bottom: 16px; }
.recovery-heading, .recovery-row { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 8px; }
.recovery-row { padding: 12px 0 6px; border-top: 1px solid var(--el-border-color-lighter); font-size: 14px; }
.recovery-row p { color: var(--el-text-color-regular); margin: 6px 0; line-height: 1.55; }
.accounts-action-cell .cell { white-space: nowrap; display: flex; flex-wrap: nowrap; gap: 8px; align-items: center; }
.accounts-action-cell .cell .el-button { flex: 0 0 auto; margin-left: 0 !important; }
</style>
