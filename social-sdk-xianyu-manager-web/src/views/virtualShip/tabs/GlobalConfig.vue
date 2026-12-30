<template>
  <el-card shadow="never" class="tab-card">
    <div class="tab-head">
      <div class="tab-head-text">
        <div class="tab-title">虚拟发货全局配置</div>
        <div class="tab-sub">控制自动发货、延迟策略、确认收货与通知规则</div>
      </div>
      <el-button type="primary" size="small" :loading="saving" @click="save">
        <el-icon><Check /></el-icon>保存配置
      </el-button>
    </div>

    <el-form :model="form" label-width="160px" class="config-form">
      <el-form-item label="启用自动发货">
        <el-switch v-model="form.enabled" />
      </el-form-item>
      <el-form-item label="发货延迟(秒)">
        <el-input-number v-model="form.delaySeconds" :min="0" />
        <span class="hint">支付成功后延时发货（防风控）</span>
      </el-form-item>
      <el-form-item label="自动确认收货">
        <span class="hint-inline">
          订单在
          <el-input-number v-model="form.autoConfirmDays" :min="1" :max="30" size="small" class="inline-num" />
          天后自动确认收货
        </span>
      </el-form-item>
      <el-form-item label="发货后通知">
        <el-switch v-model="form.notifyAfterShip" />
        <span class="hint">发货后站内通知运营</span>
      </el-form-item>
    </el-form>
  </el-card>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { Check } from '@element-plus/icons-vue'
import api from '@/api/request'
import { getVirtualShipConfig, saveVirtualShipConfig } from '@/api/virtualShip'

const saving = ref(false)
const accountId = ref(null)
const form = ref({ enabled: true, delaySeconds: 30, autoConfirmDays: 7, notifyAfterShip: true })

async function load() {
  try {
    const ar = await api.get('/accounts')
    const list = ar.data || []
    if (!list.length) { ElMessage.warning('尚未添加账号，无法配置虚拟发货'); return }
    accountId.value = list[0].id
    const r = await getVirtualShipConfig(accountId.value)
    if (r.data) {
      form.value = {
        enabled: r.data.enabled,
        delaySeconds: r.data.delaySeconds,
        autoConfirmDays: r.data.autoConfirmDays,
        notifyAfterShip: r.data.notifyAfterShip
      }
    }
  } catch (e) {
    ElMessage.error('加载全局配置失败：' + (e?.response?.data?.message || e.message))
  }
}

async function save() {
  if (!accountId.value) return ElMessage.warning('请先添加账号')
  saving.value = true
  try {
    await saveVirtualShipConfig({ accountId: accountId.value, ...form.value })
    ElMessage.success('配置已保存')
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
.tab-head { display: flex; align-items: flex-start; justify-content: space-between; margin-bottom: 18px; }
.tab-title { font-size: 15px; font-weight: 600; color: var(--text-1); }
.tab-sub { font-size: 12px; color: var(--text-3); margin-top: 4px; }
.config-form :deep(.el-form-item) { margin-bottom: 20px; }
.hint { color: var(--text-3); font-size: 12px; margin-left: 8px; }
.hint-inline { color: var(--text-3); font-size: 12px; }
.inline-num { width: 90px; margin: 0 8px; }
</style>
