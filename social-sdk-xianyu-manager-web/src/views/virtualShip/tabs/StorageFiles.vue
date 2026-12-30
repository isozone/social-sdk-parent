<template>
  <el-card shadow="never" class="tab-card">
    <div class="tab-head">
      <div class="tab-head-text">
        <div class="tab-title">网盘文件（发货素材）</div>
        <div class="tab-sub">上传本地素材，下单后自动创建分享链接发给买家</div>
      </div>
      <el-button type="primary" size="small" :disabled="!fileFilterAccountId" @click="dialogVisible = true">
        <el-icon><Upload /></el-icon>上传文件
      </el-button>
    </div>

    <div class="toolbar">
      <el-select v-model="fileFilterAccountId" placeholder="选择网盘账号" clearable class="w220" @change="loadFiles">
        <el-option v-for="acc in accounts" :key="acc.id"
                   :label="`${providerLabel(acc.provider)} (${acc.uid || '-'})`" :value="acc.id" />
      </el-select>
      <span class="stat">{{ fileFilterAccountId ? `共 ${files.length} 个文件` : '请先选择网盘账号' }}</span>
    </div>

    <el-alert type="info" :closable="false" class="tip-alert">
      买家下单后，系统自动从已完成上传的文件中选择可用素材，创建网盘分享链接发送。
    </el-alert>

    <el-table :data="files" v-loading="fileLoading" height="420" stripe>
      <template #empty>
        <el-empty :description="fileFilterAccountId ? '暂无文件，可点击右上角上传' : '请先选择网盘账号'" :image-size="60" />
      </template>
      <el-table-column prop="fileName" label="文件名" min-width="240" show-overflow-tooltip />
      <el-table-column label="大小" width="110">
        <template #default="{ row }">{{ formatSize(row.fileSize) }}</template>
      </el-table-column>
      <el-table-column label="状态" width="120">
        <template #default="{ row }">
          <el-tag :type="statusType(row.uploadStatus)" size="small">{{ uploadStatusLabel(row.uploadStatus) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="上传时间" width="180">
        <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="130" fixed="right">
        <template #default="{ row }">
          <el-button v-if="row.uploadStatus === 'COMPLETED'" size="small" type="success" @click="testShare(row)">
            测试分享
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" title="上传文件（网盘）" width="500px">
      <el-upload drag :auto-upload="false" :on-change="onFileChange" :show-file-list="true" accept="*">
        <el-icon class="el-icon--upload"><UploadFilled /></el-icon>
        <div class="el-upload__text">拖拽文件到此处或点击上传</div>
      </el-upload>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="uploading" @click="upload">上传</el-button>
      </template>
    </el-dialog>
  </el-card>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { Upload, UploadFilled } from '@element-plus/icons-vue'
import {
  listStorageAccounts, listStorageFiles, shareStorageFile, uploadStorageFile
} from '@/api/virtualShip'
import { providerLabel, formatTime, formatSize, statusType, uploadStatusLabel } from '../shared/format'

const accounts = ref([])
const files = ref([])
const fileLoading = ref(false)
const fileFilterAccountId = ref(null)
const dialogVisible = ref(false)
const uploading = ref(false)
const selectedFile = ref(null)

async function loadAccounts() {
  try {
    const r = await listStorageAccounts()
    accounts.value = r.data || []
    if (!fileFilterAccountId.value && accounts.value.length) {
      fileFilterAccountId.value = accounts.value[0].id
      loadFiles()
    }
  } catch (e) {
    ElMessage.error('加载网盘账号失败：' + (e?.response?.data?.message || e.message))
  }
}

async function loadFiles() {
  if (!fileFilterAccountId.value) { files.value = []; return }
  fileLoading.value = true
  try {
    const r = await listStorageFiles(fileFilterAccountId.value)
    files.value = r.data || []
  } catch (e) {
    files.value = []
    ElMessage.error('加载文件列表失败：' + (e?.response?.data?.message || e.message))
  } finally { fileLoading.value = false }
}

const onFileChange = (f) => { selectedFile.value = f.raw }

async function upload() {
  if (!selectedFile.value || !fileFilterAccountId.value) return ElMessage.warning('请选择账号和文件')
  uploading.value = true
  try {
    await uploadStorageFile(fileFilterAccountId.value, selectedFile.value)
    ElMessage.success('上传成功')
    dialogVisible.value = false
    selectedFile.value = null
    loadFiles()
  } catch (e) {
    ElMessage.error('上传失败：' + (e?.response?.data?.message || e.message))
  } finally { uploading.value = false }
}

async function testShare(row) {
  try {
    const r = await shareStorageFile(row.id)
    ElMessage.success(`分享链接：${r.data}`)
    loadFiles()
  } catch (e) {
    ElMessage.error('创建分享失败：' + (e?.response?.data?.message || e.message))
  }
}

onMounted(loadAccounts)
defineExpose({ reload: loadFiles })
</script>

<style scoped>
.tab-card { margin: 0; }
.tab-head { display: flex; align-items: flex-start; justify-content: space-between; margin-bottom: 14px; }
.tab-title { font-size: 15px; font-weight: 600; color: var(--text-1); }
.tab-sub { font-size: 12px; color: var(--text-3); margin-top: 4px; }
.toolbar { display: flex; align-items: center; gap: 8px; margin-bottom: 12px; }
.w220 { width: 220px; }
.stat { font-size: 12px; color: var(--text-3); margin-left: auto; }
.tip-alert { margin-bottom: 12px; }
</style>
