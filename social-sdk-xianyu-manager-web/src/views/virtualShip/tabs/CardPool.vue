<template>
  <el-card shadow="never" class="tab-card">
    <div class="tab-head">
      <div class="tab-head-text">
        <div class="tab-title">卡密池</div>
        <div class="tab-sub">批量管理卡密/密码资源，用于虚拟商品自动发货</div>
      </div>
      <el-button type="primary" size="small" @click="dialogVisible = true">
        <el-icon><Plus /></el-icon>批量添加卡密
      </el-button>
    </div>

    <div class="toolbar">
      <el-select v-model="status" placeholder="全部状态" clearable class="w160" @change="onQuery">
        <el-option label="可用" value="AVAILABLE" />
        <el-option label="已使用" value="USED" />
        <el-option label="已过期" value="EXPIRED" />
      </el-select>
      <el-button size="small" @click="onQuery">查询</el-button>
      <span class="stat">共 {{ total }} 条</span>
    </div>

    <PagedTable
      :rows="rows" :loading="loading" :total="total"
      v-model:page="page" v-model:pageSize="size" :page-sizes="[20, 50, 100]"
      height="480" empty-text="暂无卡密"
      @page-change="load" @size-change="onSize"
    >
      <el-table-column prop="id" label="ID" width="70" />
      <el-table-column label="卡密内容" min-width="240" show-overflow-tooltip>
        <template #default="{ row }">
          <code class="card-code">{{ row.cardCode }}{{ row.cardPassword ? '|' + row.cardPassword : '' }}</code>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag :type="row.status === 'USED' ? 'info' : 'success'" size="small">
            {{ row.status === 'USED' ? '已使用' : (row.status === 'EXPIRED' ? '已过期' : '可用') }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="添加时间" width="180">
        <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="100" fixed="right">
        <template #default="{ row }">
          <el-button size="small" type="danger" :disabled="row.status === 'USED'" @click="remove(row.id)">删除</el-button>
        </template>
      </el-table-column>
    </PagedTable>

    <el-dialog v-model="dialogVisible" title="批量添加卡密" width="500px">
      <el-alert type="info" :closable="false" class="mb12">每行一个卡密，如：XXXX-XXXX-XXXX-XXXX；带密码用 卡号|密码</el-alert>
      <el-input v-model="cardText" type="textarea" :rows="8" placeholder="粘贴卡密..." />
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="add">确定添加</el-button>
      </template>
    </el-dialog>
  </el-card>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus } from '@element-plus/icons-vue'
import PagedTable from '@/components/PagedTable.vue'
import { listVirtualCards, importVirtualCards, deleteVirtualCard } from '@/api/virtualShip'
import { formatTime } from '../shared/format'

const rows = ref([])
const loading = ref(false)
const total = ref(0)
const page = ref(1)
const size = ref(20)
const status = ref('')
const dialogVisible = ref(false)
const cardText = ref('')

async function load() {
  loading.value = true
  try {
    const r = await listVirtualCards({ page: page.value, size: size.value, status: status.value || undefined })
    rows.value = r.data?.records || r.data || []
    total.value = r.data?.total ?? rows.value.length
  } catch (e) {
    rows.value = []
    ElMessage.error('加载卡密失败：' + (e?.response?.data?.message || e.message))
  } finally { loading.value = false }
}

function onQuery() { page.value = 1; load() }
function onSize() { page.value = 1; load() }

async function add() {
  const list = cardText.value.split('\n').map(s => s.trim()).filter(Boolean)
  if (!list.length) return ElMessage.warning('请输入至少一个卡密')
  try {
    const res = await importVirtualCards({ productId: null, cards: list })
    if (res && res.success) {
      ElMessage.success(`已添加 ${list.length} 个卡密`)
      dialogVisible.value = false
      cardText.value = ''
      load()
    } else ElMessage.error((res && res.message) || '添加失败')
  } catch (e) {
    ElMessage.error('添加失败：' + (e.message || ''))
  }
}

async function remove(id) {
  try {
    await ElMessageBox.confirm('确认删除该卡密？', '提示', { type: 'warning' })
  } catch { return }
  try {
    const res = await deleteVirtualCard(id)
    if (res && res.success) { ElMessage.success('已删除'); load() }
    else ElMessage.error((res && res.message) || '删除失败')
  } catch (e) {
    ElMessage.error('删除失败：' + (e.message || ''))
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
.card-code { font-size: 12px; color: var(--text-2); }
.mb12 { margin-bottom: 12px; }
</style>
