<template>
  <el-dialog v-model="visible" title="批量导入本地商品" width="780px" :close-on-click-modal="false" @close="reset">
    <el-steps :active="step" finish-status="success" class="steps">
      <el-step title="上传文件" />
      <el-step title="预览校验" />
      <el-step title="确认导入" />
    </el-steps>

    <!-- Step 1: 上传 -->
    <div v-if="step === 0">
      <el-upload drag :auto-upload="false" :on-change="onFileChange" :show-file-list="false" accept=".csv,.xlsx,.xls">
        <el-icon class="el-icon--upload"><UploadFilled /></el-icon>
        <div class="el-upload__text">拖拽 CSV / Excel 文件到此处，或 <em>点击上传</em></div>
        <template #tip>
          <div class="tip-line">
            列：account_name, title, price, stock, images, goods_type, deliver_type,
            deliver_content_template, description, shipping_mode
          </div>
        </template>
      </el-upload>
      <div v-if="file" class="mt12">
        <el-tag type="success">已选择：{{ file.name }}</el-tag>
      </div>
      <el-divider>导入选项</el-divider>
      <el-form :model="form" label-width="140px">
        <el-form-item label="默认商品类型">
          <el-radio-group v-model="form.defaultGoodsType">
            <el-radio value="PHYSICAL">实物</el-radio>
            <el-radio value="VIRTUAL">虚拟</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="发货内容分隔符">
          <el-input v-model="form.deliverContentSeparator" class="w200" />
          <span class="hint">虚拟商品卡密分隔符（默认 |||）</span>
        </el-form-item>
        <el-form-item label="去重"><el-switch v-model="form.deduplicate" /></el-form-item>
        <el-form-item label="重复时覆盖" v-if="form.deduplicate">
          <el-switch v-model="form.overwriteDuplicate" />
        </el-form-item>
      </el-form>
    </div>

    <!-- Step 2: 预览 -->
    <div v-if="step === 1">
      <el-alert v-if="preview" type="info" :closable="false" class="mb16">
        <template #title>
          共 {{ preview.totalRows }} 行，有效 {{ preview.validRows }} 行，
          错误 {{ (preview.errors || []).length }} 条，重复 {{ preview.duplicateCount }} 条
        </template>
      </el-alert>
      <el-table v-if="preview && preview.items && preview.items.length" :data="preview.items" stripe max-height="300">
        <el-table-column prop="rowNum" label="行号" width="60" />
        <el-table-column prop="title" label="标题" min-width="160" show-overflow-tooltip />
        <el-table-column prop="shippingMode" label="运费" width="90">
          <template #default="{ row }">
            <el-tag size="small" effect="plain" :type="fn.shippingTagType(row.shippingMode)">
              {{ fn.shippingLabel(row.shippingMode) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="价格" width="80">
          <template #default="{ row }">¥{{ row.price }}</template>
        </el-table-column>
        <el-table-column prop="stock" label="库存" width="60" />
        <el-table-column label="类型" width="70">
          <template #default="{ row }">
            <el-tag size="small">{{ row.goodsType === 'VIRTUAL' ? '虚拟' : '实物' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="图片" width="60">
          <template #default="{ row }">
            <el-tag v-if="row.images && row.images.length" size="small" type="success">{{ row.images.length }} 张</el-tag>
            <span v-else class="muted">-</span>
          </template>
        </el-table-column>
      </el-table>
      <el-alert v-if="preview && preview.errors && preview.errors.length" type="error" class="mt16">
        <template #title>错误详情</template>
        <div class="scroll-box">
          <div v-for="(e, idx) in preview.errors" :key="idx" class="err-line">
            第 {{ e.row }} 行 / {{ e.field }}：{{ e.message }}
          </div>
        </div>
      </el-alert>
    </div>

    <!-- Step 3: 结果 -->
    <div v-if="step === 2 && result">
      <el-result icon="success" title="导入完成">
        <template #sub-title>
          成功 {{ result.imported }} 条，跳过 {{ result.skipped }} 条，失败 {{ result.failed }} 条
        </template>
      </el-result>
      <el-alert v-if="result.errors && result.errors.length" type="warning" class="mt16">
        <template #title>失败详情</template>
        <div class="scroll-box">
          <div v-for="(e, idx) in result.errors" :key="idx" class="err-line">{{ e }}</div>
        </div>
      </el-alert>
    </div>

    <template #footer>
      <el-button @click="step > 0 ? step-- : visible = false">{{ step > 0 ? '上一步' : '取消' }}</el-button>
      <el-button v-if="step === 0" type="primary" :loading="uploading" :disabled="!file" @click="doPreview">
        预览校验
      </el-button>
      <el-button v-if="step === 1" type="success" :loading="uploading" @click="doConfirm">确认导入</el-button>
      <el-button v-if="step === 2" @click="visible = false">完成</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { UploadFilled } from '@element-plus/icons-vue'

/**
 * 本地商品批量导入三步向导（从 products/Index.vue 拆出）。
 * 导入接口与运费标签函数由父级注入：本组件不依赖 api 模块路径与父级状态，
 * 导入成功后 emit('imported')，由父级刷新列表。
 */
const props = defineProps({
  fn: { type: Object, required: true },
  previewApi: { type: Function, required: true },
  confirmApi: { type: Function, required: true }
})
const emit = defineEmits(['imported'])

const visible = ref(false)
const step = ref(0)
const file = ref(null)
const preview = ref(null)
const result = ref(null)
const uploading = ref(false)
const form = reactive({
  defaultGoodsType: 'PHYSICAL',
  deliverContentSeparator: '|||',
  deduplicate: true,
  overwriteDuplicate: false
})

function open() {
  reset()
  step.value = 0
  visible.value = true
}

function onFileChange(f) {
  file.value = f.raw
}

function reset() {
  preview.value = null
  result.value = null
  file.value = null
}

function payload() {
  return {
    file: file.value,
    deduplicate: form.deduplicate,
    overwriteDuplicate: form.overwriteDuplicate,
    defaultGoodsType: form.defaultGoodsType,
    deliverContentSeparator: form.deliverContentSeparator
  }
}

async function doPreview() {
  if (!file.value) return ElMessage.warning('请选择 CSV 文件')
  uploading.value = true
  try {
    const res = await props.previewApi(payload())
    if (res.success) {
      preview.value = res.data
      const total = res.data.totalRows || 0
      const valid = res.data.validRows || 0
      const errs = (res.data.errors || []).length
      ElMessage.success(`预览完成：共 ${total} 行，有效 ${valid} 行，错误 ${errs} 条`)
      step.value = 1
    } else {
      ElMessage.error(res.message || '预览失败')
    }
  } catch (e) {
    ElMessage.error('预览失败：' + (e?.message || ''))
  } finally { uploading.value = false }
}

async function doConfirm() {
  if (!file.value) return ElMessage.warning('请选择 CSV 文件')
  try {
    await ElMessageBox.confirm(
      `确认导入？将把 ${preview.value?.validRows || 0} 个商品写入本地商品表。`,
      '确认导入', { type: 'warning' }
    )
  } catch { return }
  uploading.value = true
  try {
    const res = await props.confirmApi(payload())
    if (res.success) {
      result.value = res.data
      ElMessage.success(`导入完成：成功 ${res.data.imported}，跳过 ${res.data.skipped}，失败 ${res.data.failed}`)
      step.value = 2
      emit('imported')
    } else {
      ElMessage.error(res.message || '导入失败')
    }
  } catch (e) {
    ElMessage.error('导入失败：' + (e?.message || ''))
  } finally { uploading.value = false }
}

defineExpose({ open })
</script>

<style scoped>
.steps { margin-bottom: 20px; }
.tip-line { font-size: 12px; color: var(--text-3); margin-top: 8px; }
.hint { font-size: 12px; color: var(--text-3); margin-left: 8px; }
.mt12 { margin-top: 12px; }
.mb16 { margin-bottom: 16px; }
.mt16 { margin-top: 16px; }
.w200 { width: 200px; }
.muted { color: var(--text-3); }
.scroll-box { max-height: 120px; overflow-y: auto; }
.err-line { font-size: 12px; line-height: 1.8; }
</style>
