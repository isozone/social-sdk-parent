<template>
  <el-card shadow="never" class="tab-card">
    <div class="tab-head">
      <div class="tab-head-text">
        <div class="tab-title">虚拟发货任务记录</div>
        <div class="tab-sub">查看卡密 / 网盘发货任务的状态与执行明细</div>
      </div>
      <el-button size="small" :loading="loading" @click="load"><el-icon><RefreshRight /></el-icon>刷新</el-button>
    </div>

    <div class="toolbar">
      <el-select v-model="status" placeholder="全部状态" clearable class="w160" @change="onQuery">
        <el-option label="待发货" value="PENDING" />
        <el-option label="发货成功" value="SUCCESS" />
        <el-option label="已发货" value="SHIPPED" />
        <el-option label="发货失败" value="FAILED" />
        <el-option label="消息已发待确认" value="MESSAGE_SENT" />
      </el-select>
      <el-button size="small" @click="onQuery">查询</el-button>
      <span class="stat">共 {{ total }} 条任务</span>
    </div>

    <PagedTable
      :rows="rows" :loading="loading" :total="total"
      v-model:page="page" v-model:pageSize="size" :page-sizes="[20, 50, 100]"
      height="480" empty-text="暂无发货任务"
      @page-change="load" @size-change="onSize"
    >
      <el-table-column prop="id" label="ID" width="70" />
      <el-table-column prop="orderId" label="订单号" width="150" show-overflow-tooltip />
      <el-table-column label="发货类型" width="110">
        <template #default="{ row }">
          <el-tag :type="deliverTypeTag(row.deliverType)" size="small">{{ deliverTypeLabel(row.deliverType) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="130">
        <template #default="{ row }">
          <el-tag :type="taskStatusType(row.status)" size="small">{{ taskStatusLabel(row.status) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="发货内容" min-width="220" show-overflow-tooltip>
        <template #default="{ row }">
          <span v-if="row.status !== 'FAILED' || row.deliverContent">{{ brief(row.deliverContent) }}</span>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="失败原因" min-width="180" show-overflow-tooltip>
        <template #default="{ row }">
          <span :class="row.errorMessage ? 'err' : 'muted'">{{ row.errorMessage || '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="创建时间" width="180">
        <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="130" fixed="right">
        <template #default="{ row }">
          <el-button v-if="row.status === 'PENDING'" size="small" type="primary" @click="trigger(row)">
            手动发货
          </el-button>
        </template>
      </el-table-column>
    </PagedTable>
  </el-card>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { RefreshRight } from '@element-plus/icons-vue'
import api from '@/api/request'
import PagedTable from '@/components/PagedTable.vue'
import { listVirtualShipTasks } from '@/api/virtualShip'
import {
  formatTime, deliverTypeLabel, deliverTypeTag, taskStatusLabel, taskStatusType
} from '../shared/format'

const rows = ref([])
const loading = ref(false)
const total = ref(0)
const page = ref(1)
const size = ref(20)
const status = ref('')

async function load() {
  loading.value = true
  try {
    const r = await listVirtualShipTasks({ page: page.value, size: size.value, status: status.value || undefined })
    rows.value = r.data?.records || r.data || []
    total.value = r.data?.total ?? rows.value.length
  } catch (e) {
    rows.value = []
    ElMessage.error('加载任务失败：' + (e?.response?.data?.message || e.message))
  } finally { loading.value = false }
}

function onQuery() { page.value = 1; load() }
function onSize() { page.value = 1; load() }

/** 发货内容可能是 JSON 或长链接，做单行摘要，完整内容靠悬浮提示 */
function brief(v) {
  if (!v) return '—'
  const s = String(v)
  try {
    const o = JSON.parse(s)
    if (o && typeof o === 'object') {
      if (o.link) return o.link
      if (Array.isArray(o.cards)) return o.cards[0] || `卡密 ${o.cards.length} 条`
      if (o.message) return o.message.split('\n')[0]
    }
  } catch { /* 纯文本 */ }
  return s.length > 60 ? s.slice(0, 60) + '…' : s
}

async function trigger(row) {
  try {
    await api.post(`/virtual-ship/tasks/${row.id}/trigger`)
    ElMessage.success('发货已触发')
    load()
  } catch (e) {
    ElMessage.error('触发失败：' + (e?.response?.data?.message || e.message))
  }
}

onMounted(load)
defineExpose({ reload: load })
</script>

<style scoped>
.tab-card { margin: 0; }
.tab-head { display: flex; align-items: flex-start; justify-content: space-between; margin-bottom: 14px; }
.tab-title { font-size: 15px; font-weight: 600; color: var(--text-1); }
.tab-sub { font-size: 12px; color: var(--text-3); margin-top: 4px; }
.toolbar { display: flex; align-items: center; gap: 8px; margin-bottom: 12px; }
.w160 { width: 160px; }
.stat { font-size: 12px; color: var(--text-3); margin-left: auto; }
.err { color: var(--color-danger); font-size: 12px; }
.muted { color: var(--text-3); }
</style>
