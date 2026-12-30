<template>
  <div class="page-root">
    <el-card shadow="never">
      <template #header>
        <div class="hd">
          <span>商品分组</span>
          <div class="hd-tools">
            <el-select v-model="accountId" placeholder="全部账号" clearable style="width:170px;" @change="load">
              <el-option v-for="a in accounts" :key="a.id" :label="a.accountName || ('账号' + a.id)" :value="a.id" />
            </el-select>
            <el-button type="primary" size="small" @click="openNew">新增分组</el-button>
          </div>
        </div>
      </template>

      <el-alert type="info" :closable="false" style="margin-bottom:12px;"
        title="分组可绑定专属外部 Agent，并可单独关闭该组商品的自动回复；消息链路按会话关联商品自动定位分组。" />

      <el-table :data="rows" stripe v-loading="loading">
        <el-table-column prop="name" label="分组名称" min-width="160" />
        <el-table-column prop="sort" label="排序" width="90" />
        <el-table-column label="绑定 Agent" min-width="160">
          <template #default="{ row }">{{ agentName(row.agentConfigId) }}</template>
        </el-table-column>
        <el-table-column label="自动回复" width="140">
          <template #default="{ row }">
            <el-tag size="small" :type="row.replyEnabled === false ? 'danger' : 'success'">
              {{ row.replyEnabled === false ? '整组关闭' : (row.replyEnabled ? '允许' : '跟随账号') }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="230" fixed="right">
          <template #default="{ row }">
            <el-button size="small" @click="openAssign(row)">分配商品</el-button>
            <el-button size="small" type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button size="small" type="danger" @click="onDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && rows.length === 0" description="还没有分组" />
    </el-card>

    <el-dialog v-model="showDialog" :title="form.id ? '编辑分组' : '新增分组'" width="560px">
      <el-form label-width="120px">
        <el-form-item label="分组名称"><el-input v-model="form.name" /></el-form-item>
        <el-form-item label="适用账号">
          <el-select v-model="form.accountId" clearable style="width:100%;">
            <el-option v-for="a in accounts" :key="a.id" :label="a.accountName || ('账号' + a.id)" :value="a.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="排序"><el-input-number v-model="form.sort" :min="1" :max="999" /></el-form-item>
        <el-form-item label="绑定 Agent">
          <el-select v-model="form.agentConfigId" clearable placeholder="不指定" style="width:100%;">
            <el-option v-for="g in agents" :key="g.id" :label="`${g.name}（${g.protocol}）`" :value="g.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="自动回复">
          <el-select v-model="form.replyEnabled" style="width:100%;">
            <el-option label="跟随账号设置" :value="null" />
            <el-option label="允许自动回复" :value="true" />
            <el-option label="整组关闭自动回复" :value="false" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="showDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="onSave">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="showAssign" title="分配商品到分组" width="720px">
      <div class="assign-hd">
        <span>分组：<b>{{ assignGroup && assignGroup.name }}</b></span>
        <el-input v-model="kw" placeholder="搜索商品标题" clearable style="width:220px;" @change="loadProducts" />
      </div>
      <el-table :data="products" height="360" v-loading="productLoading" @selection-change="s => selected = s"
                row-key="id">
        <el-table-column type="selection" width="46" />
        <el-table-column prop="title" label="商品" min-width="260" show-overflow-tooltip />
        <el-table-column prop="status" label="状态" width="100" />
        <el-table-column prop="itemId" label="商品ID" width="150" />
      </el-table>
      <template #footer>
        <el-button @click="showAssign = false">取消</el-button>
        <el-button @click="doAssign(null)">移出分组</el-button>
        <el-button type="primary" :loading="assigning" @click="doAssign(assignGroup && assignGroup.id)">加入分组</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import api from '@/api/request'
import { listAgentConfigs } from '@/api/agent'
import {
  listProductGroups, saveProductGroup, deleteProductGroup, assignProducts
} from '@/api/productGroup'

const accounts = ref([])
const agents = ref([])
const rows = ref([])
const accountId = ref(null)
const loading = ref(false)
const saving = ref(false)
const showDialog = ref(false)
const blank = () => ({ id: null, name: '', sort: 100, agentConfigId: null, replyEnabled: null, accountId: null })
const form = ref(blank())

const showAssign = ref(false)
const assignGroup = ref(null)
const products = ref([])
const productLoading = ref(false)
const assigning = ref(false)
const selected = ref([])
const kw = ref('')

const agentName = (id) => {
  if (!id) return '未绑定'
  const a = agents.value.find(x => x.id === id)
  return a ? `${a.name}（${a.protocol}）` : `#${id}`
}

const load = async () => {
  loading.value = true
  try {
    const r = await listProductGroups(accountId.value || undefined)
    rows.value = (r && r.data) || []
  } finally { loading.value = false }
}

const openNew = () => { form.value = blank(); showDialog.value = true }
const openEdit = (row) => { form.value = { ...blank(), ...row }; showDialog.value = true }

const onSave = async () => {
  if (!form.value.name) return ElMessage.warning('请填写分组名称')
  saving.value = true
  try {
    const r = await saveProductGroup(form.value)
    if (r && r.success) { ElMessage.success('已保存'); showDialog.value = false; load() }
    else ElMessage.error((r && r.message) || '保存失败')
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || '保存失败')
  } finally { saving.value = false }
}

const onDelete = async (row) => {
  await ElMessageBox.confirm(`删除分组「${row.name}」，组内商品会自动变为未分组`, '提示', { type: 'warning' })
  const r = await deleteProductGroup(row.id)
  if (r && r.success) { ElMessage.success('已删除'); load() }
}

const openAssign = (row) => {
  assignGroup.value = row
  selected.value = []
  showAssign.value = true
  loadProducts()
}

const loadProducts = async () => {
  productLoading.value = true
  try {
    const r = await api.get('/products', {
      params: { page: 1, size: 100, accountId: assignGroup.value?.accountId || undefined, keyword: kw.value || undefined }
    })
    products.value = (r && r.data?.records) || (r && r.data) || []
  } finally { productLoading.value = false }
}

const doAssign = async (groupId) => {
  if (!selected.value.length) return ElMessage.warning('请先勾选商品')
  assigning.value = true
  try {
    const r = await assignProducts({ groupId, productIds: selected.value.map(p => p.id) })
    if (r && r.success) {
      ElMessage.success(`已处理 ${r.data || 0} 个商品`)
      showAssign.value = false
      load()
    } else ElMessage.error((r && r.message) || '操作失败')
  } finally { assigning.value = false }
}

onMounted(async () => {
  try {
    const [a, ag] = await Promise.all([api.get('/accounts'), listAgentConfigs()])
    accounts.value = (a && a.data?.records) || (a && a.data) || []
    agents.value = (ag && ag.data) || []
  } catch (e) { /* 忽略 */ }
  load()
})
</script>

<style scoped>
.hd { display: flex; align-items: center; justify-content: space-between; }
.hd-tools { display: flex; gap: 8px; }
.assign-hd { display: flex; align-items: center; justify-content: space-between; margin-bottom: 10px; }
</style>
