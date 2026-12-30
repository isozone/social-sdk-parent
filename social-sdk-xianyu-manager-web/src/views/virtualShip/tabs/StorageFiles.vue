<template>
  <el-card shadow="never" class="tab-card">
    <div class="tab-head">
      <div class="tab-head-text">
        <div class="tab-title">网盘文件（发货素材池）</div>
        <div class="tab-sub">素材统一存放在 OpenList 固定目录 /xianyu-virtual-ship，买家下单后系统自动生成直链发货</div>
      </div>
      <div class="head-actions">
        <el-button size="small" :loading="listLoading" @click="loadFiles"><el-icon><Refresh /></el-icon>刷新</el-button>
        <el-button type="primary" size="small" @click="dialogVisible = true"><el-icon><Upload /></el-icon>上传文件</el-button>
      </div>
    </div>

    <el-alert type="info" :closable="false" class="tip-alert">
      素材池是虚拟发货「网盘文件」类型的真实文件存储位置：选择该类型发货的商品，会自动从素材池内生成外链（长期有效，无提取码）发给买家。本地磁盘上的文件首次发货时也会自动同步进素材池。
    </el-alert>

    <div class="toolbar">
      <el-tag size="small" type="info">目录：/xianyu-virtual-ship</el-tag>
      <el-tag v-if="provider" size="small" type="success">{{ provider }}</el-tag>
      <span class="stat">{{ files.length ? `共 ${files.length} 个文件` : '暂无文件，可点击右上角上传' }}</span>
    </div>

    <el-table :data="files" v-loading="listLoading" height="420" stripe>
      <template #empty>
        <el-empty description="暂无文件，可点击右上角上传" :image-size="60" />
      </template>
      <el-table-column prop="name" label="文件名" min-width="240" show-overflow-tooltip />
      <el-table-column label="类型" width="90">
        <template #default="{ row }">
          <el-tag :type="row.isDir ? 'info' : 'primary'" size="small">{{ row.isDir ? '目录' : '文件' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="大小" width="110">
        <template #default="{ row }">{{ row.isDir ? '-' : formatSize(row.size) }}</template>
      </el-table-column>
      <el-table-column prop="path" label="池内路径" min-width="220" show-overflow-tooltip>
        <template #default="{ row }"><code class="link-cell">{{ row.path }}</code></template>
      </el-table-column>
      <el-table-column label="操作" width="200" fixed="right">
        <template #default="{ row }">
          <el-button v-if="!row.isDir" size="small" type="success" :loading="sharingPath === row.path" @click="copyLink(row)">复制外链</el-button>
          <el-button size="small" type="danger" text @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" title="上传文件到素材池" width="500px">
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
import { ElMessage, ElMessageBox } from 'element-plus'
import { Upload, UploadFilled, Refresh } from '@element-plus/icons-vue'
import { listShipMaterial, uploadShipMaterial, deleteShipMaterial, shareShipMaterial } from '@/api/shipMaterial'
import { formatSize } from '../shared/format'

const files = ref([])
const provider = ref('')
const listLoading = ref(false)
const dialogVisible = ref(false)
const uploading = ref(false)
const selectedFile = ref(null)
const sharingPath = ref('')

async function loadFiles() {
  listLoading.value = true
  try {
    const r = await listShipMaterial()
    const data = r.data || {}
    files.value = data.files || []
    provider.value = data.provider || ''
  } catch (e) {
    files.value = []
    ElMessage.error('加载素材池失败：' + (e?.response?.data?.message || e.message))
  } finally { listLoading.value = false }
}

const onFileChange = (f) => { selectedFile.value = f.raw }

async function upload() {
  if (!selectedFile.value) return ElMessage.warning('请选择文件')
  uploading.value = true
  try {
    const r = await uploadShipMaterial(selectedFile.value)
    ElMessage.success('上传成功：' + (r.data?.path || ''))
    dialogVisible.value = false
    selectedFile.value = null
    loadFiles()
  } catch (e) {
    ElMessage.error('上传失败：' + (e?.response?.data?.message || e.message))
  } finally { uploading.value = false }
}

/** 向后端请求真实外链（OpenList /d/ 直链，逐段编码），再写入剪贴板 */
async function copyLink(row) {
  sharingPath.value = row.path
  try {
    const r = await shareShipMaterial(row.path)
    const link = r.data?.link || ''
    if (!link) throw new Error('后端未返回外链')
    try {
      await navigator.clipboard.writeText(link)
      ElMessage.success('外链已复制：' + link)
    } catch {
      ElMessage.info('外链：' + link)
    }
  } catch (e) {
    ElMessage.error('获取外链失败：' + (e?.response?.data?.message || e.message))
  } finally { sharingPath.value = '' }
}

async function remove(row) {
  try {
    await ElMessageBox.confirm('确认删除「' + row.name + '」？删除后不可恢复。', '删除确认', { type: 'warning' })
  } catch { return }
  try {
    await deleteShipMaterial(row.path)
    ElMessage.success('已删除')
    loadFiles()
  } catch (e) {
    ElMessage.error('删除失败：' + (e?.response?.data?.message || e.message))
  }
}

onMounted(loadFiles)
</script>

<style scoped>
.tab-card { margin: 0; }
.tab-head { display: flex; align-items: flex-start; justify-content: space-between; margin-bottom: 14px; }
.tab-head-text { flex: 1; }
.tab-title { font-size: 15px; font-weight: 600; color: var(--text-1); }
.tab-sub { font-size: 12px; color: var(--text-3); margin-top: 4px; }
.head-actions { display: flex; gap: 8px; }
.toolbar { display: flex; align-items: center; gap: 8px; margin-bottom: 12px; }
.stat { font-size: 12px; color: var(--text-3); margin-left: auto; }
.tip-alert { margin-bottom: 12px; }
.link-cell { font-family: monospace; font-size: 11px; color: var(--text-2); word-break: break-all; }
</style>
