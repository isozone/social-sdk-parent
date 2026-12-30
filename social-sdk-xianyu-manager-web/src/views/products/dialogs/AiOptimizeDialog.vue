<template>
  <el-dialog v-model="visible" title="AI 商品文案优化" width="600px" :close-on-click-modal="false">
    <el-form :model="form" label-width="90px">
      <el-form-item label="AI 模型">
        <el-select v-model="form.modelId" placeholder="选择 AI 模型" style="width: 100%;">
          <el-option v-for="m in models" :key="m.id" :label="`${m.modelName} (${m.providerName})`" :value="m.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="商品名">
        <el-input v-model="form.productTitle" placeholder="如：iPhone 15 Pro 256G 原色钛金属" />
      </el-form-item>
      <el-form-item label="关键词">
        <el-input v-model="form.keywordsRaw" placeholder="逗号分隔，如：iPhone,15 Pro,256G,原色钛金属" />
      </el-form-item>
      <el-form-item label="成色">
        <el-select v-model="form.condition" class="w150">
          <el-option label="全新" value="全新" />
          <el-option label="九成新" value="九成新" />
          <el-option label="八成新" value="八成新" />
          <el-option label="七成新" value="七成新" />
        </el-select>
      </el-form-item>
    </el-form>

    <el-divider />

    <el-tabs v-model="activeTab">
      <el-tab-pane label="📝 标题优化" name="title">
        <el-input v-model="result.title" type="textarea" :rows="3" readonly />
        <el-button type="primary" size="small" class="mt8" :loading="loading" @click="genTitle">生成标题</el-button>
      </el-tab-pane>
      <el-tab-pane label="📄 描述优化" name="desc">
        <el-input v-model="result.description" type="textarea" :rows="6" readonly />
        <el-button type="primary" size="small" class="mt8" :loading="loading" @click="genDesc">生成描述</el-button>
      </el-tab-pane>
      <el-tab-pane label="🏷️ 关键词提取" name="kw">
        <div class="kw-box">
          <el-tag v-for="kw in result.keywords" :key="kw" class="kw-tag">{{ kw }}</el-tag>
          <span v-if="!result.keywords.length" class="muted">暂无关键词</span>
        </div>
        <el-button type="primary" size="small" class="mt8" :loading="loading" @click="genKeywords">提取关键词</el-button>
      </el-tab-pane>
    </el-tabs>

    <template #footer>
      <el-button @click="visible = false">关闭</el-button>
      <el-button v-if="result.title || result.description" type="success" @click="apply">应用为商品信息</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  optimizeTitle as optimizeTitleApi,
  optimizeDescription as optimizeDescriptionApi,
  extractKeywords as extractKeywordsApi
} from '@/api/ai'

/**
 * AI 商品文案优化弹窗（从 products/Index.vue 拆出）。
 * 自持表单/结果/加载状态；结果通过 emit('apply') 交回父级写入创建表单，
 * 组件本身不感知父级的 createForm，避免反向耦合。
 */
defineProps({ models: { type: Array, default: () => [] } })
const emit = defineEmits(['apply'])

const visible = ref(false)
const loading = ref(false)
const activeTab = ref('title')
const form = ref({ modelId: null, productTitle: '', keywordsRaw: '', condition: '九成新' })
const result = ref({ title: '', description: '', keywords: [] })

function open(prefill = {}) {
  form.value = {
    modelId: prefill.modelId ?? form.value.modelId ?? null,
    productTitle: prefill.productTitle ?? form.value.productTitle,
    keywordsRaw: prefill.keywordsRaw ?? form.value.keywordsRaw,
    condition: prefill.condition ?? form.value.condition ?? '九成新'
  }
  result.value = { title: '', description: '', keywords: [] }
  visible.value = true
}

const parseKeywords = () =>
  (form.value.keywordsRaw || '').split(/[,，、\s]+/).map(s => s.trim()).filter(Boolean)

function guard() {
  if (!form.value.productTitle) { ElMessage.warning('请填写商品名'); return false }
  return true
}

async function genTitle() {
  if (!guard()) return
  loading.value = true
  try {
    const res = await optimizeTitleApi(form.value.modelId, form.value.productTitle, parseKeywords(), form.value.condition)
    if (res.success) {
      result.value.title = res.data?.generatedTitle || res.data?.title || res.data || ''
      ElMessage.success('标题已生成')
    }
  } finally { loading.value = false }
}

async function genDesc() {
  if (!guard()) return
  loading.value = true
  try {
    const res = await optimizeDescriptionApi(form.value.modelId, form.value.productTitle, parseKeywords(), form.value.condition)
    if (res.success) {
      result.value.description = res.data?.optimizedDescription || res.data?.description || res.data || ''
      ElMessage.success('描述已生成')
    }
  } finally { loading.value = false }
}

async function genKeywords() {
  if (!guard()) return
  loading.value = true
  try {
    const res = await extractKeywordsApi(form.value.modelId, form.value.productTitle)
    if (res.success) {
      result.value.keywords = Array.isArray(res.data) ? res.data : (res.data?.keywords || [])
      ElMessage.success(`已提取 ${result.value.keywords.length} 个关键词`)
    }
  } finally { loading.value = false }
}

function apply() {
  emit('apply', { title: result.value.title, description: result.value.description })
  visible.value = false
}

defineExpose({ open })
</script>

<style scoped>
.w150 { width: 150px; }
.mt8 { margin-top: 8px; }
.kw-box { min-height: 50px; }
.kw-tag { margin: 4px; }
.muted { color: var(--text-3); }
</style>
