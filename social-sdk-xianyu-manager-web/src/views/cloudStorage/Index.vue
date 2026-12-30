<template>
  <div class="page-root">
    <!-- OpenList 状态面板 -->
    <el-card class="cs-section" shadow="never">
      <template #header>
        <div class="cs-head">
          <span>📦 OpenList</span>
          <div class="cs-tools">
            <el-button
              v-if="!status.installed"
              type="primary"
              size="small"
              @click="handleInstall"
              :loading="busy"
              :disabled="busy"
            >
              <el-icon><Download /></el-icon>
              {{ phaseText }}
            </el-button>
            <el-button
              v-if="status.installed && !status.running"
              type="success"
              size="small"
              @click="handleStart"
              :loading="starting"
            >
              <el-icon><VideoPlay /></el-icon>
              {{ starting ? '启动中...' : '启动' }}
            </el-button>
            <el-button
              v-if="status.running"
              type="warning"
              size="small"
              @click="handleStop"
            >
              <el-icon><VideoPause /></el-icon> 停止
            </el-button>
            <el-button
              v-if="status.installed"
              type="info"
              size="small"
              @click="handleRestart"
              :loading="restarting"
            >
              <el-icon><RefreshRight /></el-icon>
              {{ restarting ? '重启中...' : '重启' }}
            </el-button>
          </div>
        </div>
      </template>

      <!-- 进度条 -->
      <div v-if="busy || status.phase === 'downloading' || status.phase === 'extracting' || status.phase === 'starting'" class="cs-progress">
        <el-progress
          :percentage="Math.round(progressPercent)"
          :status="progressStatus"
          :stroke-width="20"
          striped
          striped-flow
        />
        <p class="cs-note">
          {{ status.message || '处理中...' }}
        </p>
      </div>

      <div class="cs-grid">
        <el-descriptions :column="1" border>
          <el-descriptions-item label="状态">
            <el-tag :type="statusTagType(status)">
              {{ statusText(status) }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="版本">{{ status.version || '未安装' }}</el-descriptions-item>
          <el-descriptions-item label="端口">{{ status.port || '-' }}</el-descriptions-item>
          <el-descriptions-item label="访问地址">
            <el-link :href="status.url" target="_blank" type="primary" v-if="status.url">
              {{ status.url }}
            </el-link>
            <span v-else>-</span>
          </el-descriptions-item>
          <el-descriptions-item label="默认账号">{{ status.username || 'admin' }}</el-descriptions-item>
          <el-descriptions-item label="默认密码">
            <span class="cs-cred">
              <span class="mono">{{ showDefaultCreds ? (status.password || 'openlist') : '••••••••' }}</span>
              <el-button size="small" text @click="showDefaultCreds = !showDefaultCreds">{{ showDefaultCreds ? '隐藏' : '显示' }}</el-button>
              <el-button size="small" text @click="copyText(status.password || 'openlist')">复制</el-button>
            </span>
          </el-descriptions-item>
          <el-descriptions-item label="系统架构">{{ status.arch || '检测中...' }}</el-descriptions-item>
          <el-descriptions-item label="初始账号" v-if="status.initialCredsCaptured">
            <el-tag size="small" type="success">{{ status.initialUsername }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="初始密码" v-if="status.initialCredsCaptured">
            <el-tag size="small" type="warning">{{ status.initialPassword }}</el-tag>
            <el-button size="small" text class="cs-ml" @click="copyText(status.initialPassword)">复制</el-button>
          </el-descriptions-item>
        </el-descriptions>

        <el-alert
          v-if="!status.installed"
          title="OpenList 尚未安装"
          type="info"
          :closable="false"
          show-icon
        >
          <template #default>
            点击"下载安装"按钮自动检测系统架构并下载对应版本。
          </template>
        </el-alert>

        <el-alert
          v-if="status.installed && !status.running"
          title="OpenList 已安装但未启动"
          type="warning"
          :closable="false"
          show-icon
        >
          <template #default>
            点击"启动"按钮运行 OpenList 服务，将监听 <code>0.0.0.0:{{ status.port }}</code>。
          </template>
        </el-alert>

        <el-alert
          v-if="status.running"
          title="OpenList 运行中"
          type="success"
          :closable="false"
          show-icon
        >
          <template #default>
            访问 <a :href="status.url" target="_blank">{{ status.url }}</a> 管理网盘挂载和存储驱动。
          </template>
        </el-alert>
      </div>
    </el-card>

    <!-- 文件管理卡片 -->
    <el-card>
      <template #header>
        <div class="cs-head">
          <span>📄 文件管理</span>
          <div class="cs-tools">
            <el-input v-model="filterMountPath" placeholder="输入挂载路径，如 /baidu" clearable class="cs-path" @change="onPathChange" />
            <el-button type="primary" size="small" @click="showUploadDialog = true" :disabled="!filterMountPath">
              <el-icon><Upload /></el-icon> 上传文件
            </el-button>
            <el-button size="small" @click="loadFiles" :disabled="!filterMountPath">
              <el-icon><RefreshRight /></el-icon> 刷新
            </el-button>
          </div>
        </div>
      </template>

      <PagedTable
        :rows="files" :loading="fileLoading" :total="fileTotal"
        v-model:page="filePage" v-model:pageSize="fileSize" :page-sizes="[20, 50, 100]"
        max-height="520" empty-text="该目录下暂无文件"
        @page-change="loadFiles" @size-change="onFileSize"
      >
        <el-table-column prop="name" label="文件名" min-width="200" />
        <el-table-column label="大小" width="100">
          <template #default="{ row }">{{ formatSize(row.size) }}</template>
        </el-table-column>
        <el-table-column label="类型" width="80">
          <template #default="{ row }">
            <el-tag :type="row.type === 1 ? 'primary' : 'success'" size="small">
              {{ row.type === 1 ? '目录' : '文件' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="modified" label="修改时间" width="180" />
        <el-table-column label="操作" width="180" fixed="right">
          <template #default="{ row }">
            <el-button size="small" type="primary" @click="downloadFile(row)" v-if="row.type !== 1">
              下载
            </el-button>
            <el-button size="small" type="danger" @click="deleteFile(row)" v-if="row.type !== 1">
              删除
            </el-button>
          </template>
        </el-table-column>
      </PagedTable>

    </el-card>

    <!-- 上传文件对话框 -->
    <el-dialog v-model="showUploadDialog" title="上传文件" width="500px">
      <el-upload
        drag
        :auto-upload="false"
        :on-change="handleFileChange"
        :show-file-list="true"
        accept="*"
      >
        <el-icon class="el-icon--upload"><Upload-filled /></el-icon>
        <div class="el-upload__text">拖拽文件到此处或 <em>点击上传</em></div>
      </el-upload>
      <template #footer>
        <el-button @click="showUploadDialog = false">取消</el-button>
        <el-button type="primary" @click="uploadFile" :loading="uploading">开始上传</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import PagedTable from '@/components/PagedTable.vue'
import { ref, computed, onMounted, onUnmounted, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Upload, UploadFilled, Download, VideoPlay, VideoPause, RefreshRight
} from '@element-plus/icons-vue'
import {
  getOpenListStatus, installOpenList, startOpenList, stopOpenList, restartOpenList,
  listOpenListFiles, uploadOpenListFile, deleteOpenListFile
} from '@/api/openList'

// ============== OpenList 状态 ==============
const status = ref({
  installed: false,
  running: false,
  version: '',
  port: 5244,
  url: 'http://127.0.0.1:5244',
  username: 'admin',
  password: 'openlist',
  arch: 'unknown',
  phase: 'idle',
  progress: 0,
  message: '空闲'
})

const starting = ref(false)
const restarting = ref(false)

const copyText = (text) => {
  if (!text) return
  navigator.clipboard.writeText(text).then(() => {
    ElMessage.success('已复制到剪贴板')
  }).catch(() => {
    ElMessage.error('复制失败')
  })
}

const busy = computed(() => {
  const p = status.value.phase
  return p === 'downloading' || p === 'extracting' || p === 'starting'
})

const phaseText = computed(() => {
  const p = status.value.phase
  if (p === 'downloading') return '下载中...'
  if (p === 'extracting') return '解压中...'
  return '下载安装'
})

const progressPercent = computed(() => (status.value.progress || 0) * 100)

const progressStatus = computed(() => {
  if (status.value.phase === 'running') return 'success'
  if (status.value.phase === 'failed') return 'exception'
  return ''
})

let pollTimer = null

const loadStatus = async () => {
  try {
    const res = await getOpenListStatus()
    if (res.data) {
      status.value = res.data
    }
  } catch (e) {
    console.error('加载状态失败:', e)
  }
}

const startPolling = () => {
  if (pollTimer) return
  pollTimer = setInterval(loadStatus, 2000)
}

const stopPolling = () => {
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
}

const handleInstall = async () => {
  try {
    await installOpenList()
    ElMessage.info('安装已在后台启动')
    startPolling()
  } catch (e) {
    ElMessage.error('启动安装失败')
  }
}

const handleStart = async () => {
  starting.value = true
  try {
    await startOpenList()
    ElMessage.info('启动中...')
    startPolling()
  } catch (e) {
    ElMessage.error('启动失败')
  } finally {
    starting.value = false
  }
}

const handleStop = async () => {
  try {
    await stopOpenList()
    ElMessage.success('已停止')
    loadStatus()
  } catch (e) {
    ElMessage.error('停止失败')
  }
}

const handleRestart = async () => {
  restarting.value = true
  try {
    await restartOpenList()
    ElMessage.info('重启中...')
    startPolling()
  } catch (e) {
    ElMessage.error('重启失败')
  } finally {
    restarting.value = false
  }
}

const statusTagType = s => {
  if (!s.installed) return 'info'
  if (s.running) return 'success'
  if (s.phase === 'failed') return 'danger'
  return 'warning'
}

const statusText = s => {
  if (!s.installed) return '未安装'
  if (s.running) return '运行中'
  if (s.phase === 'downloading') return '下载中...'
  if (s.phase === 'extracting') return '解压中...'
  if (s.phase === 'starting') return '启动中...'
  if (s.phase === 'failed') return '失败'
  if (s.phase === 'stopped') return '已停止'
  return '空闲'
}

// ============== 文件管理 ==============
const files = ref([])
const showDefaultCreds = ref(false)
const filePage = ref(1)
const fileSize = ref(20)
const fileTotal = ref(0)
function onFileSize() { filePage.value = 1 }
function onPathChange() { filePage.value = 1; fileTotal.value = 0; loadFiles() }
const fileLoading = ref(false)
const filterMountPath = ref(null)
const showUploadDialog = ref(false)
const uploading = ref(false)
const selectedFile = ref(null)

const formatSize = bytes => {
  if (!bytes) return '0 B'
  const units = ['B', 'KB', 'MB', 'GB']
  let i = 0
  while (bytes >= 1024 && i < units.length - 1) { bytes /= 1024; i++ }
  return `${bytes.toFixed(1)} ${units[i]}`
}

const loadFiles = async () => {
  if (!filterMountPath.value) {
    files.value = []
    fileTotal.value = 0
    return
  }
  fileLoading.value = true
  try {
    const res = await listOpenListFiles(filterMountPath.value, filePage.value, fileSize.value)
    // 解析 OpenList 返回的文件列表
    if (res.data) {
      let fileList = []
      try {
        const data = typeof res.data === 'string' ? JSON.parse(res.data) : res.data
        if (data && data.data && data.data.content) {
          fileTotal.value = data.data.total ?? data.data.content.length
          fileList = data.data.content.map(item => ({
            name: item.name,
            size: item.size || 0,
            type: item.type, // 1=目录, 0=文件
            modified: item.modified || '',
            raw: item
          }))
        }
      } catch (e) {
        console.error('解析文件列表失败:', e)
      }
      files.value = fileList
    } else {
      files.value = []
    }
  } catch (e) {
    console.error('加载文件列表失败:', e)
    files.value = []
  } finally {
    fileLoading.value = false
  }
}

const handleFileChange = (uploadFile) => {
  selectedFile.value = uploadFile.raw
}

const uploadFile = async () => {
  if (!selectedFile.value) return ElMessage.warning('请先选择文件')
  if (!filterMountPath.value) return ElMessage.warning('请先选择网盘')
  uploading.value = true
  try {
    await uploadOpenListFile(filterMountPath.value, selectedFile.value)
    ElMessage.success('上传成功')
    showUploadDialog.value = false
    loadFiles()
  } catch (e) {
    ElMessage.error('上传失败')
  } finally {
    uploading.value = false
  }
}

const downloadFile = async (row) => {
  if (!filterMountPath.value) return
  try {
    // 直接构建 OpenList 下载链接
    const url = `${status.value.url}/d${filterMountPath.value}/${row.name}`
    window.open(url, '_blank')
  } catch (e) {
    ElMessage.error('下载失败')
  }
}

const deleteFile = async (row) => {
  if (!filterMountPath.value) return
  await ElMessageBox.confirm(`确定删除 ${row.name} 吗？`, '提示', { type: 'warning' })
  try {
    await deleteOpenListFile(filterMountPath.value, row.name)
    ElMessage.success('已删除')
    loadFiles()
  } catch (e) {
    ElMessage.error('删除失败')
  }
}

watch(filterMountPath, () => loadFiles())

onMounted(() => {
  loadStatus()
  startPolling()
})

onUnmounted(() => {
  stopPolling()
})
</script>

<style scoped>
/* 网盘存储版式：cs- 前缀防全局污染，尺寸与颜色全部走主题变量 */
.cs-section { margin-bottom: var(--space-5); }
.cs-head { display: flex; justify-content: space-between; align-items: center; gap: var(--space-3); flex-wrap: wrap; }
.cs-tools { display: flex; align-items: center; gap: var(--space-2); flex-wrap: wrap; }
.cs-progress { margin-bottom: var(--space-4); }
.cs-note { margin-top: var(--space-2); color: var(--text-3); font-size: 13px; }
.cs-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(300px, 1fr)); gap: var(--space-4); align-items: start; }
.cs-path { width: 220px; }
.cs-ml { margin-left: var(--space-2); }
.cs-cred { display: inline-flex; align-items: center; gap: var(--space-1); }
.mono { font-family: var(--font-mono, ui-monospace, monospace); font-size: 13px; }
</style>
