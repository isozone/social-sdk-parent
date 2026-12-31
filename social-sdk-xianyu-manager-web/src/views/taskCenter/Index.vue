<template>
  <div class="page-root">
    <div class="tc-stats">
      <div class="tc-stat">
        <div class="tc-stat-k">已注册任务</div>
        <div class="tc-stat-v">{{ rows.length }}</div>
      </div>
      <div class="tc-stat">
        <div class="tc-stat-k">启用中</div>
        <div class="tc-stat-v ok">{{ enabledCount }}</div>
      </div>
      <div class="tc-stat">
        <div class="tc-stat-k">已停用</div>
        <div class="tc-stat-v off">{{ rows.length - enabledCount }}</div>
      </div>
      <div class="tc-stat">
        <div class="tc-stat-k">最近失败</div>
        <div class="tc-stat-v bad">{{ failedCount }}</div>
      </div>
    </div>

    <el-card shadow="never">
      <template #header>
        <div class="tc-hd">
          <div>
            <div class="tc-title">任务中心</div>
            <div class="tc-sub">统一管理商品/订单同步、Cookie 与登录续期、发货、擦亮、评价等自动化任务的启停与执行</div>
          </div>
          <div class="tc-tools">
            <el-select v-model="category" placeholder="全部分类" clearable style="width:150px;" @change="load">
              <el-option label="续期" value="renew" />
              <el-option label="发货" value="ship" />
              <el-option label="同步" value="sync" />
              <el-option label="监控" value="monitor" />
              <el-option label="运营" value="maintenance" />
            </el-select>
            <el-button size="small" @click="load">刷新</el-button>
          </div>
        </div>
      </template>

      <el-alert type="info" :closable="false" style="margin-bottom:12px;"
        title="开关即时生效：停用后该任务到点会被跳过并记录为 SKIPPED。修改 cron 需重启服务后按新周期执行。" />

      <el-table :data="rows" stripe v-loading="loading" max-height="calc(100vh - 300px)">
        <el-table-column prop="taskName" label="任务" min-width="200" show-overflow-tooltip />
        <el-table-column prop="taskKey" label="标识" width="240" class-name="mono" show-overflow-tooltip />
        <el-table-column label="分类" width="100">
          <template #default="{ row }">{{ catLabel(row.category) }}</template>
        </el-table-column>
        <el-table-column label="调度" width="150" class-name="mono cron-col">
          <template #default="{ row }">
            <el-link type="primary" :underline="false" @click="editCron(row)">{{ row.cron }}</el-link>
          </template>
        </el-table-column>
        <el-table-column label="启用" width="90">
          <template #default="{ row }">
            <el-switch :model-value="row.enabled === 1" @change="v => onToggle(row, v)" />
          </template>
        </el-table-column>
        <el-table-column label="最近执行" width="170">
          <template #default="{ row }">{{ fmt(row.lastRunAt) || '未执行' }}</template>
        </el-table-column>
        <el-table-column label="结果" width="100">
          <template #default="{ row }">
            <el-tag v-if="row.lastResult" size="small" :type="resType(row.lastResult)">{{ row.lastResult }}</el-tag>
            <span v-else>—</span>
          </template>
        </el-table-column>
        <el-table-column label="耗时" width="100">
          <template #default="{ row }">{{ row.lastDurationMs != null ? row.lastDurationMs + ' ms' : '—' }}</template>
        </el-table-column>
        <el-table-column label="失败原因" min-width="200" show-overflow-tooltip>
          <template #default="{ row }">{{ row.lastError || '—' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="110" fixed="right">
          <template #default="{ row }">
            <el-button size="small" :loading="running === row.taskKey" :disabled="row.enabled !== 1"
                       @click="onRun(row)">立即执行</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && rows.length === 0" description="暂无注册任务" />
    </el-card>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  listScheduledTasks, toggleScheduledTask, updateScheduledTaskCron, runScheduledTask
} from '@/api/scheduledTasks'

const rows = ref([])
const category = ref('')
const loading = ref(false)
const running = ref('')

const enabledCount = computed(() => rows.value.filter(r => r.enabled === 1).length)
const failedCount = computed(() => rows.value.filter(r => r.lastResult === 'FAILED').length)

const catLabel = (c) => ({
  renew: '续期', ship: '发货', sync: '同步', monitor: '监控', maintenance: '运营'
}[c] || c || '—')

const resType = (r) => ({ SUCCESS: 'success', FAILED: 'danger', SKIPPED: 'warning' }[r] || 'info')

const fmt = (s) => (s ? String(s).replace('T', ' ').slice(0, 19) : '')

const load = async () => {
  loading.value = true
  try {
    const r = await listScheduledTasks(category.value ? { category: category.value } : {})
    rows.value = (r && r.data?.records) || (r && r.data) || []
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || '加载任务失败')
  } finally { loading.value = false }
}

const onToggle = async (row, val) => {
  const r = await toggleScheduledTask(row.taskKey, val)
  if (r && r.success) {
    row.enabled = val ? 1 : 0
    ElMessage.success(val ? `已启用「${row.taskName}」` : `已停用「${row.taskName}」，到点将被跳过`)
  } else {
    ElMessage.error((r && r.message) || '操作失败')
  }
}

const onRun = async (row) => {
  running.value = row.taskKey
  try {
    const r = await runScheduledTask(row.taskKey)
    if (r && r.success) {
      ElMessage.success(`「${row.taskName}」执行完成（${r.data?.durationMs ?? '—'} ms）`)
    } else {
      await ElMessageBox.alert(r?.message || '执行失败', '任务执行失败', { type: 'error' })
    }
    load()
  } finally { running.value = '' }
}

const editCron = async (row) => {
  try {
    const { value } = await ElMessageBox.prompt('输入新的 cron（5/6 段），重启服务后生效', row.taskName, {
      inputValue: row.cron, confirmButtonText: '保存', cancelButtonText: '取消'
    })
    if (!value) return
    const r = await updateScheduledTaskCron(row.taskKey, value.trim())
    if (r && r.success) { ElMessage.success('cron 已保存，重启服务后生效'); load() }
    else ElMessage.error((r && r.message) || '保存失败')
  } catch (e) { /* 取消 */ }
}

onMounted(load)
</script>

<style scoped>
.tc-stats { display: grid; grid-template-columns: repeat(4, 1fr); gap: 12px; margin-bottom: 14px; }
.tc-stat {
  background: var(--bg-surface-1);
  border: 1px solid var(--border);
  border-radius: 10px;
  padding: 12px 16px;
}
.tc-stat-k { font-size: 12px; color: var(--text-3); }
.tc-stat-v { font-size: 24px; font-weight: 600; color: var(--text-1); margin-top: 4px; }
.tc-stat-v.ok { color: var(--color-success); }
.tc-stat-v.off { color: var(--text-3); }
.tc-stat-v.bad { color: var(--color-danger); }
.tc-hd { display: flex; align-items: center; justify-content: space-between; }
.tc-title { font-size: 15px; font-weight: 600; color: var(--text-1); }
.tc-sub { font-size: 12px; color: var(--text-3); margin-top: 4px; }
.tc-tools { display: flex; gap: 8px; }
:deep(.mono) { font-family: var(--font-mono, ui-monospace, monospace); font-size: 12px; }
:deep(.cron-col .cell) { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
:deep(.cron-col .el-link) { white-space: nowrap; }
</style>
