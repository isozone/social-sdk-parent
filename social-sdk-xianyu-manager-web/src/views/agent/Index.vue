<template>
  <div class="page-root">
    <el-card shadow="never">
      <template #header>
        <div class="hd">
          <span>外部 Agent 回复</span>
          <div class="hd-tools">
            <el-select v-model="accountId" placeholder="全部账号" clearable style="width: 170px;" @change="load">
              <el-option v-for="a in accounts" :key="a.id" :label="a.accountName || ('账号' + a.id)" :value="a.id" />
            </el-select>
            <el-button type="primary" size="small" @click="openNew">新增配置</el-button>
          </div>
        </div>
      </template>

      <el-alert type="info" :closable="false" style="margin-bottom:12px;"
        title="买家消息在关键词规则未命中时，会先转发给这里配置的外部 Agent；分组绑定的 Agent 优先于账号级、账号级优先于全局。Agent 无结果再回退内置 AI 客服。" />

      <el-table :data="rows" stripe v-loading="loading">
        <el-table-column prop="name" label="名称" min-width="140" />
        <el-table-column prop="protocol" label="协议" width="110">
          <template #default="{ row }"><el-tag size="small">{{ row.protocol }}</el-tag></template>
        </el-table-column>
        <el-table-column prop="baseUrl" label="服务地址" min-width="220" show-overflow-tooltip />
        <el-table-column label="适用" width="170">
          <template #default="{ row }">
            <span v-if="row.groupId">分组 #{{ row.groupId }}</span>
            <span v-else-if="row.accountId">账号 #{{ row.accountId }}</span>
            <span v-else>全局</span>
          </template>
        </el-table-column>
        <el-table-column prop="priority" label="优先级" width="90" />
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag size="small" :type="row.enabled ? 'success' : 'info'">{{ row.enabled ? '启用' : '停用' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="200" fixed="right">
          <template #default="{ row }">
            <el-button size="small" @click="onTest(row)">测试</el-button>
            <el-button size="small" type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button size="small" type="danger" @click="onDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && rows.length === 0" description="还没有 Agent 配置" />
    </el-card>

    <el-dialog v-model="showDialog" :title="form.id ? '编辑 Agent 配置' : '新增 Agent 配置'" width="620px">
      <el-form label-width="110px">
        <el-form-item label="名称"><el-input v-model="form.name" placeholder="如：售后 Agent" /></el-form-item>
        <el-form-item label="协议">
          <el-select v-model="form.protocol" style="width:100%;">
            <el-option label="Dify" value="DIFY" />
            <el-option label="FastGPT" value="FASTGPT" />
            <el-option label="OpenAI 兼容" value="OPENAI" />
            <el-option label="自定义 HTTP" value="CUSTOM" />
          </el-select>
        </el-form-item>
        <el-form-item label="服务地址">
          <el-input v-model="form.baseUrl" placeholder="Dify 填 https://api.dify.ai/v1；FastGPT 填 https://api.fastgpt.in" />
        </el-form-item>
        <el-form-item label="API Key">
          <el-input v-model="form.apiKey" type="password" show-password placeholder="仅写入，回显为掩码" />
        </el-form-item>
        <el-form-item label="模型/AppId" v-if="form.protocol === 'OPENAI'">
          <el-input v-model="form.appId" placeholder="model 名称" />
        </el-form-item>
        <el-form-item label="取值字段" v-if="form.protocol === 'CUSTOM'">
          <el-input v-model="form.responsePaths" placeholder="answer,content,text（逗号分隔，留空用默认）" />
        </el-form-item>
        <el-form-item label="适用账号">
          <el-select v-model="form.accountId" clearable placeholder="留空=全局" style="width:100%;">
            <el-option v-for="a in accounts" :key="a.id" :label="a.accountName || ('账号' + a.id)" :value="a.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="适用分组">
          <el-select v-model="form.groupId" clearable placeholder="留空=不限分组" style="width:100%;">
            <el-option v-for="g in groups" :key="g.id" :label="g.name" :value="g.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="超时(ms)">
          <el-input-number v-model="form.timeoutMs" :min="2000" :max="120000" :step="1000" />
        </el-form-item>
        <el-form-item label="优先级">
          <el-input-number v-model="form.priority" :min="1" :max="999" />
        </el-form-item>
        <el-form-item label="启用"><el-switch v-model="form.enabled" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="showDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="onSave">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import api from '@/api/request'
import { listAgentConfigs, saveAgentConfig, deleteAgentConfig, testAgentConfig } from '@/api/agent'
import { listProductGroups } from '@/api/productGroup'

const accounts = ref([])
const groups = ref([])
const rows = ref([])
const accountId = ref(null)
const loading = ref(false)
const saving = ref(false)
const showDialog = ref(false)
const blank = () => ({
  id: null, name: '', protocol: 'DIFY', baseUrl: '', apiKey: '', appId: '',
  responsePaths: '', timeoutMs: 20000, priority: 100, enabled: true,
  accountId: null, groupId: null
})
const form = ref(blank())

const load = async () => {
  loading.value = true
  try {
    const r = await listAgentConfigs(accountId.value || undefined)
    rows.value = (r && r.data) || []
  } finally { loading.value = false }
}

const openNew = () => { form.value = blank(); showDialog.value = true }
const openEdit = (row) => {
  form.value = { ...blank(), ...row, apiKey: '' }
  showDialog.value = true
}

const onSave = async () => {
  if (!form.value.name || !form.value.baseUrl) return ElMessage.warning('名称与服务地址必填')
  saving.value = true
  try {
    const body = { ...form.value }
    if (!body.apiKey) delete body.apiKey
    const r = await saveAgentConfig(body)
    if (r && r.success) { ElMessage.success('已保存'); showDialog.value = false; load() }
    else ElMessage.error((r && r.message) || '保存失败')
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || '保存失败')
  } finally { saving.value = false }
}

const onDelete = async (row) => {
  await ElMessageBox.confirm(`确认删除「${row.name}」？`, '提示', { type: 'warning' })
  const r = await deleteAgentConfig(row.id)
  if (r && r.success) { ElMessage.success('已删除'); load() }
}

const onTest = async (row) => {
  const loadingMsg = ElMessage({ message: '正在调用 Agent…', duration: 0 })
  try {
    const r = await testAgentConfig(row.id, '你好，这个商品还在吗')
    await ElMessageBox.alert((r && r.data) || '无返回', 'Agent 测试结果', { confirmButtonText: '知道了' })
  } finally { loadingMsg.close() }
}

onMounted(async () => {
  try {
    const [a, g] = await Promise.all([api.get('/accounts'), listProductGroups()])
    accounts.value = (a && a.data?.records) || (a && a.data) || []
    groups.value = (g && g.data) || []
  } catch (e) { /* 忽略 */ }
  load()
})
</script>

<style scoped>
.hd { display: flex; align-items: center; justify-content: space-between; }
.hd-tools { display: flex; gap: 8px; }
</style>
