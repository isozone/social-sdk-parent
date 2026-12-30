<template>
  <div class="page-root">
    <el-card shadow="never">
      <div class="card-head">
        <div class="card-head-left">
          <div class="card-chip chip-purple"><el-icon><ChatLineSquare /></el-icon></div>
          <div class="card-head-text">
            <div class="card-title">商品专属回复</div>
            <div class="card-sub">指定商品在触发场景下回复固定内容，优先级高于通用关键词回复（BOT-D1）</div>
          </div>
        </div>
        <el-button type="primary" @click="openCreate"><el-icon><Plus /></el-icon> 新建回复</el-button>
      </div>

      <el-form inline style="margin-top: 12px">
        <el-form-item label="账号">
          <el-select v-model="filter.accountId" placeholder="全部账号" clearable filterable style="width: 220px" @change="loadList">
            <el-option v-for="a in accounts" :key="a.id" :label="a.accountName || a.id" :value="a.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="商品ID">
          <el-input v-model="filter.itemId" placeholder="精确 itemId" clearable style="width: 220px" @change="loadList" />
        </el-form-item>
        <el-form-item label="场景">
          <el-select v-model="filter.triggerScene" placeholder="全部场景" clearable style="width: 180px" @change="loadList">
            <el-option label="首次询单（FIRST_INQUIRY）" value="FIRST_INQUIRY" />
            <el-option label="拍下（ORDER_PLACED）" value="ORDER_PLACED" />
            <el-option label="付款（ORDER_PAID）" value="ORDER_PAID" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button @click="loadList"><el-icon><Search /></el-icon> 查询</el-button>
        </el-form-item>
      </el-form>

      <el-table :data="rows" v-loading="loading" border stripe style="margin-top: 8px">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column label="账号" width="140">
          <template #default="{ row }">{{ accountName(row.accountId) }}</template>
        </el-table-column>
        <el-table-column prop="itemId" label="商品ID" width="160" />
        <el-table-column prop="itemTitle" label="商品标题" min-width="200" show-overflow-tooltip />
        <el-table-column prop="triggerScene" label="场景" width="140" />
        <el-table-column prop="replyContent" label="回复内容" min-width="280" show-overflow-tooltip />
        <el-table-column prop="priority" label="优先级" width="80" />
        <el-table-column label="启用" width="80">
          <template #default="{ row }">
            <el-switch :model-value="row.enabled === 1" @change="onToggle(row)" />
          </template>
        </el-table-column>
        <el-table-column prop="useCount" label="使用次数" width="90" />
        <el-table-column label="操作" width="160" fixed="right">
          <template #default="{ row }">
            <el-button size="small" @click="openEdit(row)">编辑</el-button>
            <el-popconfirm title="确认删除？" @confirm="onDelete(row.id)">
              <template #reference><el-button size="small" type="danger">删除</el-button></template>
            </el-popconfirm>
          </template>
        </el-table-column>
      </el-table>

      <el-pagination style="margin-top: 12px" :current-page="page" :page-size="size" :total="total"
        layout="total, prev, pager, next" @current-change="onPage" />
    </el-card>

    <el-dialog v-model="dialogVisible" :title="editing.id ? '编辑回复' : '新建回复'" width="560px">
      <div v-if="previewText" style="margin-bottom: 12px; padding: 10px; background: #f5f7fa; border-radius: 6px; border-left: 3px solid #409eff">
        <div style="font-size: 12px; color: #909399; margin-bottom: 4px">预览结果</div>
        <div style="white-space: pre-wrap; line-height: 1.6">{{ previewText }}</div>
      </div>
      <el-form :model="editing" label-width="100px">
        <el-form-item label="账号">
          <el-select v-model="editing.accountId" placeholder="必选账号" filterable style="width: 100%">
            <el-option v-for="a in accounts" :key="a.id" :label="a.accountName || a.id" :value="a.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="商品ID">
          <el-input v-model="editing.itemId" placeholder="闲鱼 itemId" />
        </el-form-item>
        <el-form-item label="商品标题">
          <el-input v-model="editing.itemTitle" placeholder="冗余字段，便于管理端识别" />
        </el-form-item>
        <el-form-item label="触发场景">
          <el-select v-model="editing.triggerScene" style="width: 100%">
            <el-option label="首次询单（FIRST_INQUIRY）" value="FIRST_INQUIRY" />
            <el-option label="拍下（ORDER_PLACED）" value="ORDER_PLACED" />
            <el-option label="付款（ORDER_PAID）" value="ORDER_PAID" />
          </el-select>
        </el-form-item>
        <el-form-item label="回复内容">
          <el-input v-model="editing.replyContent" type="textarea" :rows="4" placeholder="支持占位符：{商品名} {买家昵称} {订单号} {账号名}" />
        </el-form-item>
        <el-form-item label="优先级">
          <el-input-number v-model="editing.priority" :min="0" :max="9999" style="width: 100%" />
        </el-form-item>
        <el-form-item label="启用">
          <el-switch v-model="editing.enabled" :active-value="1" :inactive-value="0" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="editing.remark" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button :loading="previewing" @click="onPreview">预览</el-button>
        <el-button type="primary" :loading="saving" @click="onSave">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import api from '@/api/request.js'
import { listItemReplies, createItemReply, updateItemReply, deleteItemReply, toggleItemReplyEnabled, previewItemReply } from '@/api/bot.js'

const accounts = ref([])
const rows = ref([])
const loading = ref(false)
const page = ref(1)
const size = ref(20)
const total = ref(0)
const filter = reactive({ accountId: null, itemId: '', triggerScene: '' })
const dialogVisible = ref(false)
const editing = reactive({})
const saving = ref(false)
const previewing = ref(false)
const previewText = ref('')

const accountName = (id) => {
  const a = accounts.value.find(x => x.id === id)
  return a ? (a.accountName || a.id) : ''
}

async function loadAccounts() {
  try { const res = await api.get('/accounts'); if (res.success) accounts.value = res.data } catch (e) { console.warn('[api] loadAccounts failed', e); }
}

async function loadList() {
  loading.value = true
  try {
    const res = await listItemReplies({ page: page.value, size: size.value, accountId: filter.accountId, itemId: filter.itemId, triggerScene: filter.triggerScene })
    if (res.success) { rows.value = res.data.records || []; total.value = res.data.total || 0 }
    else ElMessage.error(res.message || '加载失败')
  } catch (e) { console.warn('[api] loadList failed', e); } finally { loading.value = false }
}

function onPage(p) { page.value = p; loadList() }

function openCreate() {
  Object.assign(editing, { id: null, accountId: null, itemId: '', itemTitle: '', triggerScene: 'FIRST_INQUIRY', replyContent: '', priority: 100, enabled: 1, remark: '' })
  dialogVisible.value = true
}

function openEdit(row) { Object.assign(editing, JSON.parse(JSON.stringify(row))); dialogVisible.value = true }

async function onSave() {
  if (!editing.accountId || !editing.itemId || !editing.replyContent) { ElMessage.warning('账号、商品ID、回复内容必填'); return }
  saving.value = true
  try {
    const res = editing.id ? await updateItemReply(editing.id, editing) : await createItemReply(editing)
    if (res.success) { ElMessage.success('已保存'); dialogVisible.value = false; await loadList() }
    else ElMessage.error(res.message || '保存失败')
  } catch (e) { console.warn('[api] onSave failed', e); } finally { saving.value = false }
}

async function onPreview() {
  previewing.value = true
  previewText.value = ''
  if (!editing.accountId || !editing.itemId) { ElMessage.warning('请先选择账号和商品ID'); return }
  try {
    const res = await previewItemReply({
      accountId: editing.accountId,
      itemId: editing.itemId,
      triggerScene: editing.triggerScene,
      buyerNick: undefined
    })
    if (res.success) {
      previewText.value = res.data || '（无可用回复，未命中预览）'
    } else {
      ElMessage.error(res.message || '预览失败')
    }
  } catch (e) {
    ElMessage.error('预览失败')
  } finally { previewing.value = false }
}

async function onToggle(row) {
  try {
    const res = await toggleItemReplyEnabled(row.id, row.enabled !== 1)
    if (res.success) { ElMessage.success(row.enabled === 1 ? '已停用' : '已启用'); await loadList() }
    else ElMessage.error(res.message || '切换失败')
  } catch (e) { console.warn('[api] onToggle failed', e); }
}

async function onDelete(id) {
  try {
    const res = await deleteItemReply(id)
    if (res.success) { ElMessage.success('已删除'); await loadList() }
    else ElMessage.error(res.message || '删除失败')
  } catch (e) { console.warn('[api] onDelete failed', e); }
}

onMounted(async () => { await loadAccounts(); await loadList() })
</script>

<style scoped>
.page-root { padding: 16px; }
.card-head { display: flex; justify-content: space-between; align-items: center; }
.card-head-left { display: flex; align-items: center; gap: 12px; }
.card-chip { width: 40px; height: 40px; border-radius: 8px; display: flex; align-items: center; justify-content: center; color: #fff; font-size: 20px; }
.chip-purple { background: #8b5cf6; }
.card-title { font-size: var(--font-lg); font-weight: 600; }
.card-sub { font-size: var(--font-sm); color: var(--text-3); margin-top: 2px; }
</style>
