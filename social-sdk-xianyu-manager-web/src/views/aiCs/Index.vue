<template>
  <div class="page-root">
    <el-card shadow="never" style="margin-bottom: var(--space-4);">
      <template #header>
        <div class="card-head">
          <div class="card-head-left">
            <div class="card-chip chip-violet"><el-icon><ChatLineRound /></el-icon></div>
            <div class="card-head-text">
              <div class="card-title">AI 客服</div>
              <div class="card-sub">会话管理、议价记录与知识条目维护</div>
            </div>
          </div>
          <el-button size="small" @click="loadData"><el-icon><Refresh /></el-icon> 刷新</el-button>
        </div>
      </template>
      <el-tabs v-model="activeTab">
        <el-tab-pane label="会话管理" name="sessions" />
        <el-tab-pane label="议价记录" name="bargains" />
        <el-tab-pane label="知识库" name="knowledge" />
      </el-tabs>

      <!-- 会话管理 -->
      <div class="tab-content" v-show="activeTab === 'sessions'">
        <PagedTable
          :rows="sessions" :loading="loading" :total="sessionsTotal"
          v-model:page="sessionsPage" v-model:pageSize="sessionsSize"
          :page-sizes="[20, 50, 100]" empty-text="暂无会话"
          @page-change="loadSessions" @size-change="onSessionsSize"
        >
          <el-table-column prop="buyerNickname" label="买家昵称" width="140" />
          <el-table-column prop="buyerId" label="买家ID" width="140" />
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <el-tag :type="row.status === 'ACTIVE' ? 'success' : 'info'" size="small">{{ row.status }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="lastMessageAt" label="最后消息" width="180" />
          <el-table-column prop="createdAt" label="创建时间" width="180" />
        </PagedTable>
      </div>

      <!-- 议价记录 -->
      <div class="tab-content" v-show="activeTab === 'bargains'">
        <PagedTable
          :rows="sessionStates" :loading="loading" :total="bargainTotal"
          v-model:page="bargainPage" v-model:pageSize="bargainSize"
          :page-sizes="[20, 50, 100]" empty-text="暂无议价记录"
          @page-change="loadBargains" @size-change="onBargainSize"
        >
          <el-table-column prop="sessionId" label="会话ID" width="100" />
          <el-table-column prop="bargainRound" label="议价轮次" sortable width="100" />
          <el-table-column prop="originalPrice" label="原价" width="100" />
          <el-table-column prop="lowestOffer" label="买家最低" width="100" />
          <el-table-column prop="currentOffer" label="AI 当前报价" width="120" />
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <el-tag :type="row.dealClosed ? (row.closedReason === 'DEAL' ? 'success' : 'danger') : 'warning'" size="small">
                {{ row.dealClosed ? (row.closedReason === 'DEAL' ? '已成交' : '丢单') : '进行中' }}
              </el-tag>
            </template>
          </el-table-column>
        </PagedTable>
      </div>

      <!-- 知识库 -->
      <div class="tab-content" v-show="activeTab === 'knowledge'">
        <div class="page-toolbar">
          <el-button type="primary" size="small" @click="showAddDialog"><el-icon><Plus /></el-icon> 新增知识条目</el-button>
        </div>
        <PagedTable
          :rows="knowledgeList" :loading="loading" :total="knowledgeTotal"
          v-model:page="knowledgePageIndex" v-model:pageSize="knowledgePageSize"
          :page-sizes="[20, 50, 100]"
          empty-text="暂无知识条目"
          @page-change="loadKnowledge" @size-change="onKnowledgeSize"
        >
          <el-table-column prop="question" label="问题" min-width="200" />
          <el-table-column prop="answer" label="答案" min-width="300" />
          <el-table-column label="分类" width="100">
            <template #default="{ row }">
              <el-tag size="small">{{ row.category }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="priority" label="优先级" sortable width="100" />
          <el-table-column label="操作" width="120" fixed="right">
            <template #default="{ row }">
              <el-button size="small" type="danger" link @click="deleteKnowledge(row)">删除</el-button>
            </template>
          </el-table-column>
        </PagedTable>
      </div>

      <!-- 新增知识条目弹窗 -->
      <el-dialog v-model="dialogVisible" title="新增知识条目" width="500px">
        <el-form :model="knowledgeForm" label-width="80px">
          <el-form-item label="问题" required>
            <el-input v-model="knowledgeForm.question" placeholder="请输入问题关键词" />
          </el-form-item>
          <el-form-item label="答案" required>
            <el-input v-model="knowledgeForm.answer" type="textarea" :rows="4" placeholder="请输入标准答案" />
          </el-form-item>
          <el-form-item label="分类" required>
            <el-select v-model="knowledgeForm.category" placeholder="请选择分类" style="width: 100%;">
              <el-option label="价格议价" value="PRICE" />
              <el-option label="物流咨询" value="SHIPPING" />
              <el-option label="售后问题" value="AFTERSALES" />
              <el-option label="商品咨询" value="PRODUCT" />
              <el-option label="通用问题" value="GENERAL" />
            </el-select>
          </el-form-item>
          <el-form-item label="优先级">
            <el-input-number v-model="knowledgeForm.priority" :min="0" :max="99" />
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button @click="dialogVisible = false">取消</el-button>
          <el-button type="primary" @click="submitKnowledge">确定</el-button>
        </template>
      </el-dialog>
    </el-card>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import api from '@/api/request'
import PagedTable from '@/components/PagedTable.vue'
import { ElMessage } from 'element-plus'
import { ChatLineRound, Refresh, Plus } from '@element-plus/icons-vue'

const activeTab = ref('sessions')
const loading = ref(false)
const sessions = ref([])
const sessionsTotal = ref(0)
const sessionsPage = ref(1)
const sessionsSize = ref(20)
const sessionStates = ref([])
const bargainTotal = ref(0)
const bargainPage = ref(1)
const bargainSize = ref(20)
const knowledgeList = ref([])
const knowledgeTotal = ref(0)
const knowledgePageIndex = ref(1)
const knowledgePageSize = ref(20)

function onSessionsSize() { sessionsPage.value = 1; loadSessions() }
function onBargainSize() { bargainPage.value = 1; loadBargains() }
function onKnowledgeSize() { knowledgePageIndex.value = 1 }

async function loadSessions() {
  loading.value = true
  try {
    const res = await api.get('/ai/cs/sessions', { params: { page: sessionsPage.value, size: sessionsSize.value } })
    sessions.value = res.data?.records || res.data || []
    sessionsTotal.value = res.data?.total ?? sessions.value.length
  } catch (e) {
    ElMessage.error('加载会话失败：' + (e?.response?.data?.message || e.message))
  } finally { loading.value = false }
}

async function loadBargains() {
  loading.value = true
  try {
    const res = await api.get('/ai/cs/session-states', { params: { page: bargainPage.value, size: bargainSize.value } })
    sessionStates.value = res.data?.records || res.data || []
    bargainTotal.value = res.data?.total ?? sessionStates.value.length
  } catch (e) {
    ElMessage.error('加载议价记录失败：' + (e?.response?.data?.message || e.message))
  } finally { loading.value = false }
}

async function loadData() {
  loading.value = true
  try {
    const kr = await api.get('/ai/cs/knowledge', {
      params: { page: knowledgePageIndex.value, size: knowledgePageSize.value }
    })
    knowledgeList.value = kr.data?.records || kr.data || []
    knowledgeTotal.value = kr.data?.total ?? knowledgeList.value.length
  } catch (e) {
    ElMessage.error('加载知识库失败：' + (e?.response?.data?.message || e.message))
  } finally { loading.value = false }
  await Promise.all([loadSessions(), loadBargains()])
}

const dialogVisible = ref(false)
const knowledgeForm = ref({
  question: '',
  answer: '',
  category: 'GENERAL',
  priority: 0
})

function showAddDialog() {
  knowledgeForm.value = { question: '', answer: '', category: 'GENERAL', priority: 0 }
  dialogVisible.value = true
}

async function submitKnowledge() {
  const form = knowledgeForm.value
  if (!form.question || !form.answer || !form.category) return
  try {
    const res = await api.post('/ai/cs/knowledge', form)
    if (res.success) {
      dialogVisible.value = false
      loadData()
    }
  } catch (e) { console.warn('[api] submitKnowledge failed', e); }
}

async function deleteKnowledge(row) {
  try {
    const res = await api.delete(`/ai/cs/knowledge/${row.id}`)
    if (res.success) loadData()
  } catch (e) { console.warn('[api] deleteKnowledge failed', e); }
}

onMounted(loadData)
</script>

<style scoped>
.tab-content { padding-top: var(--space-3); }
</style>
