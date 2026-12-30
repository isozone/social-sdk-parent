<template>
  <div class="page-root">
    <header class="cs-head">
      <div class="cs-head-l">
        <div class="card-chip chip-cyan"><el-icon><FolderOpened /></el-icon></div>
        <div>
          <div class="card-title">网盘存储</div>
          <div class="card-sub">OpenList 服务状态、文件管理与存储挂载，统一在后台操作</div>
        </div>
        <el-tag :type="status.running ? 'success' : 'info'" size="small">
          {{ status.running ? '运行中' : (status.phase || '未运行') }}
        </el-tag>
      </div>
      <div class="cs-head-r">
        <el-button v-if="!status.installed" type="primary" :loading="busy" @click="doInstall">安装 OpenList</el-button>
        <el-button v-else-if="!status.running" type="success" :loading="busy" @click="act(startOpenList,'已启动')">启动</el-button>
        <template v-else>
          <el-button :loading="busy" @click="act(stopOpenList,'已停止')">停止</el-button>
          <el-button :loading="busy" @click="act(restartOpenList,'已重启')">重启</el-button>
        </template>
        <el-button text :loading="statusLoading" @click="loadStatus"><el-icon><Refresh /></el-icon>刷新</el-button>
      </div>
    </header>

    <el-alert v-if="error" :title="error" type="error" closable class="cs-alert" @close="error = ''" />

    <el-tabs v-model="mainTab" class="cs-tabs">
      <!-- ============ 1. 基础信息 ============ -->
      <el-tab-pane label="基础信息" name="info">
        <section class="cs-panel">
          <div v-if="busy" class="cs-progress">
            <el-progress :percentage="progress.percent || 0" :status="progress.failed ? 'exception' : undefined" />
            <p class="cs-note">{{ progress.message || '处理中…' }}</p>
          </div>

          <div class="cs-grid">
            <el-descriptions :column="1" border>
              <el-descriptions-item label="运行状态">
                <el-tag :type="status.running ? 'success' : 'info'" size="small">{{ status.running ? '运行中' : '未运行' }}</el-tag>
              </el-descriptions-item>
              <el-descriptions-item label="安装状态">{{ status.installed ? '已安装' : '未安装' }}</el-descriptions-item>
              <el-descriptions-item label="版本">{{ status.version || '未安装' }}</el-descriptions-item>
              <el-descriptions-item label="端口">{{ status.port || '-' }}</el-descriptions-item>
              <el-descriptions-item label="访问地址">
                <el-link v-if="status.url" :href="status.url" target="_blank" type="primary">{{ status.url }}</el-link>
                <span v-else>-</span>
              </el-descriptions-item>
              <el-descriptions-item label="系统架构">{{ status.arch || '检测中…' }}</el-descriptions-item>
            </el-descriptions>

            <el-descriptions :column="1" border>
              <el-descriptions-item label="管理员账号">{{ status.username || 'admin' }}</el-descriptions-item>
              <el-descriptions-item label="管理员密码">
                <span class="cs-cred">
                  <span class="mono">{{ showCreds ? (status.password || '-') : '••••••••' }}</span>
                  <el-button size="small" text @click="showCreds = !showCreds">{{ showCreds ? '隐藏' : '显示' }}</el-button>
                  <el-button size="small" text :disabled="!status.password" @click="copyText(status.password)">复制</el-button>
                </span>
              </el-descriptions-item>
              <el-descriptions-item v-if="status.initialCredsCaptured" label="初始口令">
                <span class="cs-cred">
                  <span class="mono">{{ status.initialUsername }} / {{ showCreds ? status.initialPassword : '••••••' }}</span>
                  <el-button size="small" text @click="copyText(status.initialPassword)">复制</el-button>
                </span>
              </el-descriptions-item>
              <el-descriptions-item label="口令提示">
                <span class="cs-note">
                  应用通过环境变量 <code>OPENLIST_PASSWORD</code> 覆盖配置；口令为弱值时建议尽快改为环境变量注入。
                </span>
              </el-descriptions-item>
            </el-descriptions>
          </div>
        </section>
      </el-tab-pane>

      <!-- ============ 2. 文件管理 ============ -->
      <el-tab-pane label="文件管理" name="files">
        <section class="cs-panel">
          <div class="cs-head2">
            <div class="cs-crumbs">
              <el-link :underline="false" @click="enterDir('/')">根目录</el-link>
              <template v-for="(seg, i) in pathSegs" :key="i">
                <span class="cs-sep">/</span>
                <el-link :underline="false" @click="enterDir('/' + pathSegs.slice(0, i + 1).join('/'))">{{ seg }}</el-link>
              </template>
            </div>
            <div class="cs-tools">
              <el-input v-model="typedPath" placeholder="直接输入路径，如 /localhost" clearable class="cs-path" @change="enterDir(typedPath)" />
              <el-button size="small" :disabled="!canOperate" @click="onMkdir">新建目录</el-button>
              <el-button size="small" type="primary" :disabled="!canOperate" @click="pickUpload">上传文件</el-button>
              <input ref="fileInput" type="file" multiple class="cs-hidden" @change="onUpload" />
            </div>
          </div>

          <PagedTable
            :rows="files" :loading="fileLoading" :total="fileTotal"
            v-model:page="filePage" v-model:pageSize="fileSize" :page-sizes="[20, 50, 100]"
            max-height="520" :empty-text="currentPath === '/' ? '请先在「存储挂载」添加并启用挂载点' : '该目录为空'"
            @page-change="loadFiles" @size-change="onFileSize"
          >
            <el-table-column label="名称" min-width="260" show-overflow-tooltip>
              <template #default="{ row }">
                <el-link v-if="isDir(row)" :underline="false" @click="enterDir(join(row))">
                  <el-icon><Folder /></el-icon> {{ row.name }}
                </el-link>
                <span v-else>{{ row.name }}</span>
              </template>
            </el-table-column>
            <el-table-column label="类型" width="90">
              <template #default="{ row }">
                <el-tag :type="isDir(row) ? 'primary' : 'success'" size="small">{{ isDir(row) ? '目录' : '文件' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="大小" width="110">
              <template #default="{ row }">{{ isDir(row) ? '-' : formatSize(row.size) }}</template>
            </el-table-column>
            <el-table-column label="修改时间" width="200">
              <template #default="{ row }">{{ formatTime(row.modified) }}</template>
            </el-table-column>
            <el-table-column label="操作" width="290" fixed="right">
              <template #default="{ row }">
                <el-button v-if="isDir(row)" size="small" @click="enterDir(join(row))">进入</el-button>
                <template v-else>
                  <el-button size="small" @click="onRaw(join(row))">直链</el-button>
                  <el-button size="small" type="primary" plain @click="onDownload(join(row))">下载</el-button>
                </template>
                <el-button size="small" @click="onRename(row)">重命名</el-button>
                <el-button size="small" type="danger" @click="onDelete(row)">删除</el-button>
              </template>
            </el-table-column>
          </PagedTable>
        </section>
      </el-tab-pane>

      <!-- ============ 3. 存储挂载 ============ -->
      <el-tab-pane label="存储挂载" name="storages">
        <section class="cs-panel">
          <div class="cs-head2">
            <div class="cs-panel-title">已挂载存储</div>
            <el-button size="small" :loading="storageLoading" @click="loadStorages">刷新</el-button>
          </div>
          <el-table :data="storages" v-loading="storageLoading" max-height="420">
            <template #empty><el-empty description="暂无挂载，可先通过 OpenList 自身界面添加" :image-size="60" /></template>
            <el-table-column prop="mount_path" label="挂载路径" min-width="150" />
            <el-table-column prop="driver" label="驱动" width="140" />
            <el-table-column label="状态" width="110">
              <template #default="{ row }">
                <el-tag :type="row.enabled === false ? 'info' : 'success'" size="small">
                  {{ row.enabled === false ? '已停用' : '已启用' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="order" label="排序" width="90" />
            <el-table-column label="操作" width="230" fixed="right">
              <template #default="{ row }">
                <el-button size="small" @click="enterDir(row.mount_path)">进入</el-button>
                <el-button size="small" @click="toggleStorage(row)">{{ row.enabled === false ? '启用' : '停用' }}</el-button>
                <el-button size="small" type="danger" @click="removeStorage(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
        </section>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onBeforeUnmount } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { FolderOpened, Folder, Refresh } from '@element-plus/icons-vue'
import PagedTable from '@/components/PagedTable.vue'
import {
  getOpenListStatus, installOpenList, startOpenList, stopOpenList, restartOpenList,
  getOpenListProgress, listStorages, deleteStorage, enableStorage, disableStorage,
  listOpenListFiles, uploadOpenListFile, deleteOpenListFile,
  openListMkdir, openListRename, openListRawUrl, openListDownloadUrl
} from '@/api/openList'

const mainTab = ref('info')
const error = ref('')
const status = ref({})
const statusLoading = ref(false)
const busy = ref(false)
const showCreds = ref(false)
const progress = ref({})
let poll = null

const files = ref([])
const fileLoading = ref(false)
const filePage = ref(1)
const fileSize = ref(20)
const fileTotal = ref(0)
const currentPath = ref('/')
const typedPath = ref('/')
const fileInput = ref(null)

const storages = ref([])
const storageLoading = ref(false)

const pathSegs = computed(() => currentPath.value.split('/').filter(Boolean))
const canOperate = computed(() => pathSegs.value.length > 0)

const isDir = (row) => row.type === 1 || row.is_dir === true
const join = (row) => (currentPath.value === '/' ? '/' : currentPath.value) + '/' + row.name
const formatTime = (t) => (t ? new Date(t).toLocaleString('zh-CN', { hour12: false }) : '-')
function formatSize(b) {
  if (!b) return '0 B'
  const u = ['B', 'KB', 'MB', 'GB', 'TB']
  let n = b, i = 0
  while (n >= 1024 && i < u.length - 1) { n /= 1024; i++ }
  return `${n.toFixed(1)} ${u[i]}`
}
async function copyText(t) {
  try { await navigator.clipboard.writeText(t || ''); ElMessage.success('已复制') }
  catch { ElMessage.warning('浏览器未授权剪贴板') }
}

async function loadStatus() {
  statusLoading.value = true
  try {
    const r = await getOpenListStatus()
    status.value = r.data || {}
  } catch (e) {
    error.value = '读取 OpenList 状态失败：' + (e?.response?.data?.message || e.message)
  } finally { statusLoading.value = false }
}

async function loadProgress() {
  try {
    const r = await getOpenListProgress()
    progress.value = r.data || {}
    if (!r.data?.running && poll) { clearInterval(poll); poll = null; busy.value = false }
  } catch { /* 忽略轮询错误 */ }
}

async function act(fn, okMsg) {
  busy.value = true
  try {
    const r = await fn()
    if (r && r.success === false) error.value = r.message || '操作失败'
    else ElMessage.success(okMsg)
    await loadStatus()
  } catch (e) {
    error.value = '操作失败：' + (e?.response?.data?.message || e.message)
  } finally { busy.value = false }
}

async function doInstall() {
  busy.value = true
  try {
    await installOpenList()
    poll = setInterval(loadProgress, 2000)
    ElMessage.info('开始安装，进度见基础信息页')
  } catch (e) {
    error.value = '安装失败：' + (e?.response?.data?.message || e.message)
    busy.value = false
  }
}

async function loadFiles() {
  if (!currentPath.value) return
  fileLoading.value = true
  try {
    const r = await listOpenListFiles(currentPath.value, filePage.value, fileSize.value)
    const raw = typeof r.data === 'string' ? JSON.parse(r.data) : r.data
    const dd = raw?.data || {}
    files.value = (dd.content || []).map(x => ({ ...x }))
    fileTotal.value = dd.total ?? files.value.length
    error.value = raw && raw.code !== 200 ? (raw.message || '列举失败') : ''
  } catch (e) {
    files.value = []
    fileTotal.value = 0
    error.value = '读取目录失败：' + (e?.response?.data?.message || e.message)
  } finally { fileLoading.value = false }
}

function enterDir(p) {
  if (!p) return
  currentPath.value = p.startsWith('/') ? p : '/' + p
  typedPath.value = currentPath.value
  filePage.value = 1
  mainTab.value = 'files'
  loadFiles()
}
function onFileSize() { filePage.value = 1; loadFiles() }

async function onMkdir() {
  const name = await prompt('新建目录名称')
  if (!name) return
  const path = (currentPath.value === '/' ? '' : currentPath.value) + '/' + name
  const r = await openListMkdir(path)
  r?.success === false ? ElMessage.error(r.message) : (ElMessage.success('目录已创建'), loadFiles())
}

async function onRename(row) {
  const name = await prompt('新的名称', row.name)
  if (!name || name === row.name) return
  const r = await openListRename(join(row), name)
  r?.success === false ? ElMessage.error(r.message) : (ElMessage.success('重命名成功'), loadFiles())
}

async function onDelete(row) {
  try { await ElMessageBox.confirm(`确认删除 ${row.name}？`, '危险操作', { type: 'warning' }) } catch { return }
  const r = await deleteOpenListFile(currentPath.value, row.name)
  r?.success === false ? ElMessage.error(r.message) : (ElMessage.success('已删除'), loadFiles())
}

async function onRaw(path) {
  const r = await openListRawUrl(path)
  if (r?.success !== false && r?.data) {
    await ElMessageBox.alert(r.data, '直链地址', { confirmButtonText: '复制', showCancelButton: true } )
    copyText(r.data)
  } else ElMessage.error(r?.message || '获取直链失败')
}

function onDownload(path) {
  window.open(openListDownloadUrl(path), '_blank')
}

function pickUpload() { fileInput.value?.click() }
async function onUpload(e) {
  const list = Array.from(e.target.files || [])
  if (!list.length) return
  let ok = 0
  for (const f of list) {
    try {
      const r = await uploadOpenListFile(currentPath.value, f)
      if (r?.success !== false) ok++
      else ElMessage.error(`${f.name}：${r?.message || '上传失败'}`)
    } catch (err) {
      ElMessage.error(`${f.name}：` + (err?.response?.data?.message || err.message))
    }
  }
  e.target.value = ''
  if (ok) ElMessage.success(`已上传 ${ok} 个文件`)
  loadFiles()
}

async function loadStorages() {
  storageLoading.value = true
  try {
    const r = await listStorages()
    const raw = typeof r.data === 'string' ? JSON.parse(r.data) : r.data
    const inner = raw?.data ?? raw
    storages.value = Array.isArray(inner) ? inner : (inner?.content || [])
  } catch (e) {
    storages.value = []
  } finally { storageLoading.value = false }
}

async function toggleStorage(row) {
  const fn = row.enabled === false ? enableStorage : disableStorage
  const r = await fn(row.id)
  r?.success === false ? ElMessage.error(r.message) : (ElMessage.success('已切换'), loadStorages())
}

async function removeStorage(row) {
  try { await ElMessageBox.confirm(`删除挂载 ${row.mount_path}？`, '确认', { type: 'warning' }) } catch { return }
  const r = await deleteStorage(row.id)
  r?.success === false ? ElMessage.error(r.message) : (ElMessage.success('已删除'), loadStorages())
}

async function prompt(message, def = '') {
  try { const { value } = await ElMessageBox.prompt(message, '输入', { inputValue: def }); return value }
  catch { return null }
}

onMounted(() => { loadStatus(); loadStorages(); loadFiles() })
onBeforeUnmount(() => { if (poll) clearInterval(poll) })
</script>

<style scoped>
.cs-head { display: flex; align-items: center; justify-content: space-between; gap: var(--space-4); flex-wrap: wrap; padding: var(--space-4); background: var(--bg-surface-1); border: 1px solid var(--border-hairline); border-radius: var(--radius-lg); }
.cs-head-l { display: flex; align-items: center; gap: var(--space-3); }
.cs-head-r { display: flex; align-items: center; gap: var(--space-2); flex-wrap: wrap; }
.cs-alert { margin-top: var(--space-3); }
.cs-tabs { margin-top: var(--space-3); }
.cs-tabs :deep(.el-tabs__header) { margin-bottom: var(--space-4); }
.cs-panel { padding: var(--space-5); background: var(--bg-surface-1); border: 1px solid var(--border-hairline); border-radius: var(--radius-lg); }
.cs-head2 { display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); margin-bottom: var(--space-4); flex-wrap: wrap; }
.cs-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(320px, 1fr)); gap: var(--space-4); align-items: start; }
.cs-progress { margin-bottom: var(--space-4); }
.cs-note { margin-top: var(--space-2); color: var(--text-3); font-size: 12px; }
.cs-crumbs { display: flex; align-items: center; gap: 4px; flex-wrap: wrap; font-size: 13px; }
.cs-sep { color: var(--text-3); }
.cs-tools { display: flex; align-items: center; gap: var(--space-2); flex-wrap: wrap; }
.cs-path { width: 220px; }
.cs-hidden { display: none; }
.cs-cred { display: inline-flex; align-items: center; gap: var(--space-1); }
.cs-panel-title { font-size: 14px; font-weight: 600; color: var(--text-1); }
.mono { font-family: var(--font-mono, ui-monospace, monospace); font-size: 13px; }
</style>
