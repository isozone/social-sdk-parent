<template>
  <el-dialog v-model="visible" title="配置商品发货信息" width="640px" :close-on-click-modal="false">
    <el-form label-width="120px">
      <el-form-item label="商品"><span class="dlg-title">{{ form.title }}</span></el-form-item>
      <el-form-item label="商品类型">
        <el-radio-group v-model="form.goodsType">
          <el-radio-button value="VIRTUAL">虚拟商品</el-radio-button>
          <el-radio-button value="PHYSICAL">实物商品</el-radio-button>
        </el-radio-group>
      </el-form-item>
      <el-form-item label="发货类型" v-if="form.goodsType === 'VIRTUAL'">
        <el-select v-model="form.deliverType" style="width: 100%;" @change="onTypeChange">
          <el-option label="卡密" value="CARD" />
          <el-option label="账号" value="ACCOUNT" />
          <el-option label="链接文本" value="LINK" />
          <el-option label="网盘文件" value="FILE" />
        </el-select>
      </el-form-item>

      <template v-if="form.goodsType === 'VIRTUAL' && form.deliverType">
        <el-form-item label="发货链接" v-if="form.deliverType === 'LINK'">
          <el-input v-model="df.link" placeholder="https://pan.quark.cn/s/xxx" />
        </el-form-item>
        <el-form-item label="卡密列表" v-if="form.deliverType === 'CARD'">
          <el-input v-model="df.cardsText" type="textarea" :rows="4" placeholder="每行一条，格式：卡号|密码" />
        </el-form-item>
        <el-form-item label="账号列表" v-if="form.deliverType === 'ACCOUNT'">
          <el-input v-model="df.accountsText" type="textarea" :rows="4" placeholder="每行一个，格式：账号|密码|服务器" />
        </el-form-item>
        <el-form-item label="发货文件" v-if="form.deliverType === 'FILE'">
          <el-select v-model="df.filePath" filterable allow-create default-first-option clearable
                     placeholder="从素材池选择，或直接输入本地文件路径" style="width: 100%;">
            <el-option v-for="m in poolMaterials" :key="m.path" :label="m.name" :value="m.path">
              <span>{{ m.name }}</span>
              <span style="float: right; color: var(--text-3); font-size: 11px;">{{ m.path }}</span>
            </el-option>
          </el-select>
          <div style="font-size: 12px; color: var(--text-3); margin-top: 4px;">素材池文件直接发货；输入本地磁盘路径则首次发货时自动同步进素材池</div>
        </el-form-item>
        <el-form-item label="发货消息模板">
          <el-input v-model="df.message" type="textarea" :rows="4" :placeholder="placeholder" />
        </el-form-item>
      </template>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="saving" @click="save">保存</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { ref, reactive, computed } from 'vue'
import { ElMessage } from 'element-plus'
import api from '@/api/request'
import { listShipMaterial } from '@/api/shipMaterial'

/**
 * 闲鱼商品发货配置弹窗（从 products/Index.vue 拆出）。
 * 自持表单状态与校验，保存成功后 emit('saved') 让父级刷新列表。
 * 模板兼容旧格式：非 JSON 的历史内容一律当作消息文本。
 */
const emit = defineEmits(['saved'])
const visible = ref(false)
const saving = ref(false)
const form = ref({ id: null, title: '', goodsType: 'VIRTUAL', deliverType: 'CARD', deliverContentTemplate: '' })
const df = reactive({ link: '', cardsText: '', accountsText: '', filePath: '', message: '' })
const poolMaterials = ref([])

async function loadPoolMaterials() {
  try {
    const r = await listShipMaterial()
    poolMaterials.value = (r.data?.files || []).filter((f) => !f.isDir)
  } catch {
    poolMaterials.value = []
  }
}

const MSG_DEFAULTS = {
  CARD: '卡号：${cardCode}\n密码：${cardPassword}',
  ACCOUNT: '账号：${account}\n密码：${password}\n服务器：${server}',
  LINK: '感谢购买【${itemTitle}】，下载链接：${link}\n订单号：${orderId}',
  FILE: '下载链接：${link}\n有效期：长期有效'
}
const placeholder = computed(() => MSG_DEFAULTS[form.value.deliverType] || '')

function parseTpl(str) {
  Object.assign(df, { link: '', cardsText: '', accountsText: '', filePath: '', message: '' })
  if (!str) return
  try {
    const o = JSON.parse(str)
    if (o && typeof o === 'object' && !Array.isArray(o) && o.type) {
      df.link = o.link || ''
      df.cardsText = Array.isArray(o.cards) ? o.cards.join('\n') : ''
      df.accountsText = Array.isArray(o.accounts) ? o.accounts.join('\n') : ''
      df.filePath = o.filePath || ''
      df.message = o.message || ''
      return
    }
  } catch { /* 旧格式 */ }
  df.message = str
}

function buildTpl() {
  const t = form.value.deliverType
  if (!t) return ''
  const o = { type: t, message: df.message || '' }
  if (t === 'LINK') o.link = df.link || ''
  else if (t === 'CARD') o.cards = df.cardsText.split('\n').map(s => s.trim()).filter(Boolean)
  else if (t === 'ACCOUNT') o.accounts = df.accountsText.split('\n').map(s => s.trim()).filter(Boolean)
  else if (t === 'FILE') o.filePath = df.filePath || ''
  return JSON.stringify(o)
}

function onTypeChange() {
  Object.assign(df, { link: '', cardsText: '', accountsText: '', filePath: '' })
  df.message = MSG_DEFAULTS[form.value.deliverType] || ''
}

async function open(row) {
  form.value = {
    id: row.id,
    title: row.title,
    goodsType: row.goodsType || 'VIRTUAL',
    deliverType: row.deliverType || 'CARD',
    deliverContentTemplate: row.deliverContentTemplate || ''
  }
  parseTpl(row.deliverContentTemplate || '')
  if (!poolMaterials.value.length) await loadPoolMaterials()
  visible.value = true
}

async function save() {
  const isVirtual = form.value.goodsType === 'VIRTUAL'
  const t = form.value.deliverType
  if (isVirtual && !t) return ElMessage.warning('请选择发货类型')
  if (isVirtual && t === 'CARD' && !df.cardsText.trim()) return ElMessage.warning('请填写卡密列表（每行一条）')
  if (isVirtual && t === 'ACCOUNT' && !df.accountsText.trim()) return ElMessage.warning('请填写账号列表（每行一个）')
  if (isVirtual && t === 'LINK' && !df.link.trim()) return ElMessage.warning('请填写发货链接')
  if (isVirtual && t === 'FILE' && !df.filePath.trim()) return ElMessage.warning('请选择素材池文件或填写本地文件路径')
  saving.value = true
  try {
    const res = await api.put(`/products/${form.value.id}/virtual-ship-config`, {
      goodsType: form.value.goodsType,
      deliverType: isVirtual ? t : null,
      deliverContentTemplate: isVirtual ? buildTpl() : null
    })
    if (res.success) {
      ElMessage.success('发货配置已保存')
      visible.value = false
      emit('saved')
    } else {
      ElMessage.error(res.message || '保存失败')
    }
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || '保存失败')
  } finally { saving.value = false }
}

defineExpose({ open })
</script>

<style scoped>
.dlg-title { font-weight: 600; color: var(--text-1); }
</style>
