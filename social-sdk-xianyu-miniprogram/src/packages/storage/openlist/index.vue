<template>
  <view class="page">
    <!-- 分段：与 PC 端「一个功能点一个 tab」保持一致 -->
    <view class="seg">
      <view v-for="t in TABS" :key="t.k" :class="['seg-i', cur === t.k ? 'on' : '']" @tap="switchTab(t.k)">
        {{ t.n }}
      </view>
    </view>

    <!-- ========== 基础信息 ========== -->
    <view v-if="cur === 'info'" class="body">
      <view class="card">
        <view class="row">
          <text class="k">服务状态</text>
          <text :class="['v', status.running ? 'ok' : 'off']">
            {{ status.running ? '运行中' : (status.installed ? '已安装未启动' : '未安装') }}
          </text>
        </view>
        <view class="row"><text class="k">版本</text><text class="v">{{ status.version || '-' }}</text></view>
        <view class="row"><text class="k">端口</text><text class="v">{{ status.port || '-' }}</text></view>
        <view class="row"><text class="k">访问地址</text><text class="v">{{ status.url || '-' }}</text></view>
        <view class="row">
          <text class="k">管理员</text>
          <text class="v">{{ status.username || '-' }}</text>
        </view>
        <view class="btns">
          <button class="btn" size="mini" @tap="act(start, '已启动')" v-if="!status.running">启动</button>
          <button class="btn" size="mini" @tap="act(stop, '已停止')" v-if="status.running">停止</button>
          <button class="btn" size="mini" @tap="act(restart, '已重启')" v-if="status.running">重启</button>
          <button class="btn" size="mini" @tap="loadStatus">刷新</button>
        </view>
      </view>

      <view class="card">
        <view class="card-t">初始口令</view>
        <view class="row">
          <text class="k">口令</text>
          <text class="v">{{ showPwd ? (status.initialPassword || '-') : '********' }}</text>
        </view>
        <view class="btns">
          <button class="btn" size="mini" @tap="showPwd = !showPwd">{{ showPwd ? '隐藏' : '显示' }}</button>
          <button class="btn" size="mini" @tap="copy(status.initialPassword)">复制</button>
        </view>
        <view class="tip">建议改用环境变量 OPENLIST_PASSWORD 注入强口令，不要长期用默认弱口令。</view>
      </view>
    </view>

    <!-- ========== 存储挂载 ========== -->
    <view v-if="cur === 'mount'" class="body">
      <view class="btns">
        <button class="btn pri" size="mini" @tap="openAdd">新增挂载</button>
        <button class="btn" size="mini" @tap="act(loadAllStorages, '已重载')">重载全部</button>
        <button class="btn" size="mini" @tap="act(enableAllStorages, '已全部启用')">全部启用</button>
        <button class="btn" size="mini" @tap="act(disableAllStorages, '已全部停用')">全部停用</button>
      </view>

      <view v-for="m in mounts" :key="m.id" class="card">
        <view class="row">
          <text class="k">#{{ m.id }}</text>
          <text :class="['v', isOff(m) ? 'off' : 'ok']">{{ isOff(m) ? '已停用' : '已启用' }}</text>
        </view>
        <view class="row"><text class="k">驱动</text><text class="v">{{ m.driver }}</text></view>
        <view class="row"><text class="k">挂载路径</text><text class="v">{{ m.mount_path }}</text></view>
        <view class="row" v-if="m.status"><text class="k">连通性</text><text class="v">{{ m.status }}</text></view>
        <view class="btns">
          <button class="btn" size="mini" @tap="enterFiles(m)">进入</button>
          <button class="btn" size="mini" @tap="toggle(m)">{{ isOff(m) ? '启用' : '停用' }}</button>
          <button class="btn warn" size="mini" @tap="remove(m)">删除</button>
        </view>
      </view>
      <view v-if="!mounts.length" class="empty">暂无挂载，点「新增挂载」</view>
      <view v-if="mountTotal > mounts.length" class="more" @tap="loadMounts(true)">加载更多</view>

      <!-- 新增挂载：字段来自 OpenList driver schema -->
      <view v-if="addOpen" class="mask" @tap="addOpen = false">
        <view class="sheet" @tap.stop>
          <view class="sheet-t">新增挂载</view>
          <scroll-view scroll-y class="sheet-b">
            <picker :range="driverNames" @change="onDriverPick">
              <view class="fi"><text class="fk">驱动</text><text class="fv">{{ form.driver || '请选择' }}</text></view>
            </picker>
            <view v-if="schemaLoading" class="tip">正在读取该驱动配置项…</view>
            <view class="fi">
              <text class="fk">挂载路径</text>
              <input class="finput" v-model="form.mountPath" placeholder="/baidu" />
            </view>
            <view class="fi">
              <text class="fk">排序</text>
              <input class="finput" type="number" v-model="form.order" placeholder="0" />
            </view>
            <view v-for="fd in schemaFields" :key="fd.name" class="fi-col">
              <text class="fk">{{ fd.label }}<text v-if="fd.required" class="req"> *</text></text>
              <switch v-if="fd.type === 'bool'" :checked="form.values[fd.name] === true" @change="(e: any) => (form.values[fd.name] = e.detail.value)" />
              <input v-else class="finput" :password="fd.type === 'password'" :value="form.values[fd.name]"
                :placeholder="fd.default || ''" @input="(e: any) => (form.values[fd.name] = e.detail.value)" />
              <text v-if="fd.help" class="help">{{ fd.help }}</text>
            </view>
          </scroll-view>
          <view class="btns">
            <button class="btn" size="mini" @tap="addOpen = false">取消</button>
            <button class="btn pri" size="mini" :loading="saving" @tap="submitAdd">保存</button>
          </view>
        </view>
      </view>
    </view>

    <!-- ========== 文件管理 ========== -->
    <view v-if="cur === 'files'" class="body">
      <view class="crumb">
        <text class="crumb-i" @tap="chDir('/')">根目录</text>
        <text v-for="(p, i) in crumbs" :key="i" class="crumb-i" @tap="chDir(p.path)">/{{ p.name }}</text>
      </view>
      <view class="btns">
        <button class="btn" size="mini" v-if="path !== '/'" @tap="upDir">上一级</button>
        <button class="btn" size="mini" @tap="doMkdir">新建目录</button>
        <button class="btn" size="mini" @tap="loadFiles">刷新</button>
      </view>
      <view v-for="fi in files" :key="fi.name" class="fitem" @tap="openItem(fi)">
        <text class="fn">{{ fi.is_dir ? '📁 ' : '📄 ' }}{{ fi.name }}</text>
        <text class="fs">{{ fi.is_dir ? '' : fmtSize(fi.size) }}</text>
        <text v-if="!fi.is_dir" class="fdel" @tap.stop="delItem(fi)">删除</text>
      </view>
      <view v-if="!files.length" class="empty">该目录为空</view>
      <view v-if="fileTotal > files.length" class="more" @tap="loadFiles(true)">加载更多</view>
    </view>

    <!-- ========== 站点设置 ========== -->
    <view v-if="cur === 'set'" class="body">
      <view class="fi">
        <text class="fk">搜索 key</text>
        <input class="finput" v-model="setSearch" placeholder="如 site_title" />
      </view>
      <view class="btns">
        <button class="btn" size="mini" :loading="setLoading" @tap="loadSettings">刷新</button>
        <button class="btn pri" size="mini" :disabled="!setChanged.length" :loading="setSaving" @tap="submitSettings">保存{{ setChanged.length ? '(' + setChanged.length + ')' : '' }}</button>
        <button class="btn" size="mini" :disabled="!setChanged.length" @tap="discardSettings">放弃</button>
        <picker :range="groupNames" @change="onGroupPick"><view class="chip">{{ groupLabel }}</view></picker>
      </view>
      <view class="tip">设置项、类型与 help 全部来自 OpenList 的 setting/list，共 {{ settings.length }} 项；仅提交已改动项。</view>
      <view v-for="it in shownSettings" :key="it.key" class="card">
        <view class="fi">
          <text class="fk">{{ it.key }}<text v-if="setDirty[it.key]" class="req"> *</text></text>
          <switch v-if="it.type === 'bool'" :checked="String(it.value) === 'true'" @change="(e: any) => (it.value = e.detail.value ? 'true' : 'false')" />
          <input v-else class="finput" :value="String(it.value ?? '')" @input="(e: any) => (it.value = e.detail.value)" />
        </view>
        <text v-if="it.help" class="help">{{ it.help }}</text>
      </view>
      <view v-if="!shownSettings.length" class="empty">{{ setLoading ? '加载中…' : '无匹配设置项' }}</view>
    </view>

    <!-- ========== 用户管理 ========== -->
    <view v-if="cur === 'user'" class="body">
      <view class="btns">
        <button class="btn pri" size="mini" @tap="openUserAdd">新建用户</button>
        <button class="btn" size="mini" :loading="userLoading" @tap="loadUsers">刷新</button>
        <text class="tip">共 {{ userTotal }} 个用户；该版本无 token 管理接口，强制下线只能改其密码。</text>
      </view>
      <view v-for="u in users" :key="u.id" class="card">
        <view class="row"><text class="k">#{{ u.id }} {{ u.username }}</text><text :class="['v', u.disabled ? 'off' : 'ok']">{{ u.disabled ? '已禁用' : '正常' }}</text></view>
        <view class="row"><text class="k">角色 / 权限</text><text class="v">{{ roleLabel(u.role) }} / {{ u.permission }}</text></view>
        <view class="row"><text class="k">根路径</text><text class="v">{{ u.base_path || '/' }}</text></view>
        <view class="btns">
          <button class="btn" size="mini" @tap="openUserEdit(u)">编辑</button>
          <button class="btn" size="mini" @tap="toggleUser(u)">{{ u.disabled ? '启用' : '禁用' }}</button>
          <button class="btn warn" size="mini" @tap="removeUser(u)">删除</button>
        </view>
      </view>
      <view v-if="userTotal > users.length" class="more" @tap="loadUsers(true)">加载更多</view>

      <view v-if="userOpen" class="mask" @tap="userOpen = false">
        <view class="sheet" @tap.stop>
          <view class="sheet-t">{{ userForm.id ? '编辑用户 #' + userForm.id : '新建用户' }}</view>
          <view class="fi"><text class="fk">用户名</text><input class="finput" v-model="userForm.username" :disabled="!!userForm.id" /></view>
          <view class="fi"><text class="fk">{{ userForm.id ? '新密码' : '密码' }}</text><input class="finput" password v-model="userForm.password" :placeholder="userForm.id ? '留空不改' : '必填'" /></view>
          <picker :range="roleNames" @change="onRolePick"><view class="fi"><text class="fk">角色</text><text class="fv">{{ roleLabel(userForm.role) }}</text></view></picker>
          <view class="fi"><text class="fk">权限位</text><input class="finput" type="number" v-model="userForm.permission" /></view>
          <view class="fi"><text class="fk">根路径</text><input class="finput" v-model="userForm.basePath" placeholder="/" /></view>
          <view class="fi"><text class="fk">禁用</text><switch :checked="userForm.disabled" @change="(e: any) => (userForm.disabled = e.detail.value)" /></view>
          <view class="btns">
            <button class="btn" size="mini" @tap="userOpen = false">取消</button>
            <button class="btn pri" size="mini" :loading="userSaving" @tap="saveUser">保存</button>
          </view>
        </view>
      </view>
    </view>

    <!-- ========== Token 获取 ========== -->
    <view v-if="cur === 'token'" class="body">
      <view class="card">
        <view class="card-t">OpenList Token 工具</view>
        <view class="tip">
          用于获取网盘 API 访问令牌。该站点在 Cloudflare 浏览器校验之后，小程序 web-view 需配置业务域名，
          因此这里优先提供复制后到浏览器打开。
        </view>
        <view class="url">{{ TOKEN_SITE }}</view>
        <view class="btns">
          <button class="btn pri" size="mini" @tap="copy(TOKEN_SITE)">复制地址</button>
        </view>
        <view class="tip">令牌等同网盘凭证：不要贴进聊天、日志或截图；怀疑泄漏先到网盘侧吊销再重新获取。</view>
      </view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref, reactive, computed } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import {
  getStatus, start, stop, restart,
  listStoragesPaged, deleteStorage, enableStorage, disableStorage,
  loadAllStorages, enableAllStorages, disableAllStorages,
  createStorage, remoteDrivers, driverSchema,
  listFiles, mkdir, deleteFile,
  getSettings, saveSettings, listUsers, createUser, updateUser, deleteUser
} from '@/api/openList'

const TOKEN_SITE = 'https://api.oplist.org/'
const TABS = [{ k: 'info', n: '信息' }, { k: 'mount', n: '挂载' }, { k: 'files', n: '文件' }, { k: 'set', n: '设置' }, { k: 'user', n: '用户' }, { k: 'token', n: 'Token' }]

const cur = ref('info')
const status = ref<any>({})
const showPwd = ref(false)

const mounts = ref<any[]>([])
const mountPage = ref(1)
const mountTotal = ref(0)
const driverNames = ref<string[]>([])
const schemaFields = ref<any[]>([])
const schemaLoading = ref(false)
const addOpen = ref(false)
const saving = ref(false)
const form = reactive({ driver: '', mountPath: '', order: '0', values: {} as any })

const files = ref<any[]>([])
const path = ref('/')
const filePage = ref(1)
const fileTotal = ref(0)

const crumbs = computed(() =>
  path.value.split('/').filter(Boolean).map((n, i, a) => ({ name: n, path: '/' + a.slice(0, i + 1).join('/') }))
)

/** 后端 ApiResponse 里 data 可能是 JSON 字符串（PC 端同款），统一解包 */
function unwrap(res: any) {
  const outer = res && res.data !== undefined ? res.data : res
  if (typeof outer === 'string') { try { return JSON.parse(outer) } catch { return null } }
  return outer
}

function isOff(row: any) {
  if (typeof row.disabled === 'boolean') return row.disabled
  if (typeof row.enabled === 'boolean') return !row.enabled
  return String(row.disabled || '') === 'true'
}

function toast(t: string, icon: 'success' | 'none' | 'error' = 'none') {
  uni.showToast({ title: t, icon })
}
function copy(t: string) {
  if (!t) return toast('内容为空')
  uni.setClipboardData({ data: t, success: () => toast('已复制', 'success') })
}
function fmtSize(n: number) {
  if (!n) return ''
  const u = ['B', 'KB', 'MB', 'GB']
  let i = 0, v = Number(n)
  while (v >= 1024 && i < 3) { v /= 1024; i++ }
  return v.toFixed(i ? 1 : 0) + u[i]
}

async function act(fn: any, okMsg: string) {
  try {
    const r = unwrap(await fn())
    if (r && r.code && r.code !== 200) return toast(r.message || '操作失败', 'error')
    toast(okMsg, 'success')
    if (fn === loadAllStorages || fn === enableAllStorages || fn === disableAllStorages) loadMounts()
  } catch (e: any) { toast(e && e.message ? e.message : '请求失败', 'error') }
}

async function loadStatus() {
  try { status.value = unwrap(await getStatus()) || {} }
  catch (e: any) { toast('读取状态失败：' + (e?.message || e), 'error') }
}

async function loadMounts(append = false) {
  try {
    const p = append ? mountPage.value + 1 : 1
    const raw = unwrap(await listStoragesPaged({ page: p, perPage: 20 }))
    const dd = (raw && raw.data) || {}
    const list = Array.isArray(dd.content) ? dd.content : []
    mounts.value = append ? mounts.value.concat(list) : list
    mountTotal.value = Number(dd.total || 0)
    mountPage.value = p
  } catch (e: any) { toast('读取挂载失败：' + (e?.message || e), 'error') }
}

async function openAdd() {
  form.driver = ''; form.mountPath = ''; form.order = '0'; form.values = {}
  schemaFields.value = []
  addOpen.value = true
  if (!driverNames.value.length) {
    try {
      const raw = unwrap(await remoteDrivers())
      const dd = raw && raw.data
      driverNames.value = Array.isArray(dd) ? dd.slice().sort() : Object.keys(dd || {}).sort()
    } catch (e: any) { toast('驱动列表获取失败：' + (e?.message || e), 'error') }
  }
}

async function onDriverPick(e: any) {
  const d = driverNames.value[Number(e.detail.value)]
  if (!d) return
  form.driver = d
  await loadSchema(d)
}

async function loadSchema(driver: string) {
  schemaLoading.value = true
  schemaFields.value = []
  try {
    const raw = unwrap(await driverSchema(driver))
    const data = raw && raw.data
    const groups = Array.isArray(data) ? [data] : [(data && data.common) || [], (data && data.additional) || []]
    const out: any[] = []
    for (const g of groups) {
      if (!Array.isArray(g)) continue
      for (const it of g) {
        const name = it.name || it.key
        if (!name) continue
        out.push({
          name,
          label: it.label || name,
          type: String(it.type || 'string').toLowerCase(),
          required: !!it.required,
          default: it.default == null ? '' : String(it.default),
          help: it.help || ''
        })
        if (!(name in form.values)) form.values[name] = ''
      }
    }
    // 与 PC 端一致：挂载路径与排序走顶层字段，不在表单重复
    schemaFields.value = out.filter((x) => x.name !== 'mount_path' && x.name !== 'order')
  } catch (e: any) { toast('配置项读取失败：' + (e?.message || e), 'error') }
  finally { schemaLoading.value = false }
}

async function submitAdd() {
  if (!form.driver) return toast('请选择驱动', 'error')
  if (!form.mountPath) return toast('请填写挂载路径', 'error')
  const miss = schemaFields.value.filter((f) => f.required && !String(form.values[f.name] ?? '')).map((f) => f.label)
  if (miss.length) return toast('必填：' + miss.join('、'), 'error')
  const config: any = {}
  for (const f of schemaFields.value) {
    const v = form.values[f.name]
    config[f.name] = f.type === 'number' && v !== '' && !isNaN(Number(v)) ? Number(v) : v
  }
  saving.value = true
  try {
    const raw = unwrap(await createStorage({
      mount_path: form.mountPath, order: Number(form.order || 0), driver: form.driver, config, disabled: false
    }))
    if (raw && raw.code && raw.code !== 200) return toast(raw.message || '保存失败', 'error')
    toast('挂载已添加', 'success')
    addOpen.value = false
    loadMounts()
  } catch (e: any) { toast('保存失败：' + (e?.message || e), 'error') }
  finally { saving.value = false }
}

async function toggle(m: any) {
  const fn = isOff(m) ? enableStorage : disableStorage
  try {
    const raw = unwrap(await fn(m.id))
    if (raw && raw.code && raw.code !== 200) return toast(raw.message || '切换失败', 'error')
    toast('已切换', 'success'); loadMounts()
  } catch (e: any) { toast('切换失败：' + (e?.message || e), 'error') }
}

function remove(m: any) {
  uni.showModal({
    title: '确认删除', content: `删除挂载 ${m.mount_path}？不影响源数据。`,
    success: async (r) => {
      if (!r.confirm) return
      try {
        const raw = unwrap(await deleteStorage(m.id))
        if (raw && raw.code && raw.code !== 200) return toast(raw.message || '删除失败', 'error')
        toast('已删除', 'success'); loadMounts()
      } catch (e: any) { toast('删除失败：' + (e?.message || e), 'error') }
    }
  })
}

function enterFiles(m: any) {
  path.value = m.mount_path || '/'
  filePage.value = 1
  cur.value = 'files'
  loadFiles()
}

function switchTab(k: string) {
  cur.value = k
  if (k === 'mount' && !mounts.value.length) loadMounts()
  if (k === 'files' && !files.value.length) loadFiles()
  if (k === 'set' && !settings.value.length) loadSettings()
  if (k === 'user' && !users.value.length) loadUsers()
}

async function loadFiles(append = false) {
  try {
    const p = append ? filePage.value + 1 : 1
    const raw = unwrap(await listFiles({ path: path.value, page: p, perPage: 30 }))
    if (raw && raw.code && raw.code !== 200) return toast(raw.message || '读取目录失败', 'error')
    const dd = (raw && raw.data) || {}
    let list = Array.isArray(dd.content) ? dd.content : []
    list = list.slice().sort((a: any, b: any) => (b.is_dir ? 1 : 0) - (a.is_dir ? 1 : 0))
    files.value = append ? files.value.concat(list) : list
    fileTotal.value = Number(dd.total || 0)
    filePage.value = p
  } catch (e: any) { toast('读取目录失败：' + (e?.message || e), 'error') }
}

function chDir(p: string) { path.value = p; filePage.value = 1; loadFiles() }
function upDir() {
  const arr = path.value.split('/').filter(Boolean)
  arr.pop()
  chDir('/' + arr.join('/'))
}
function openItem(fi: any) {
  if (fi.is_dir) return chDir((path.value === '/' ? '' : path.value) + '/' + fi.name)
  copy((status.value.url || '') + '/d' + (path.value === '/' ? '' : path.value) + '/' + fi.name)
}
function delItem(fi: any) {
  uni.showModal({
    title: '删除', content: `删除 ${fi.name}？`,
    success: async (r) => {
      if (!r.confirm) return
      try {
        const raw = unwrap(await deleteFile(path.value, fi.name))
        if (raw && raw.code && raw.code !== 200) return toast(raw.message || '删除失败', 'error')
        toast('已删除', 'success'); loadFiles()
      } catch (e: any) { toast('删除失败：' + (e?.message || e), 'error') }
    }
  })
}
function doMkdir() {
  uni.showModal({
    title: '新建目录', editable: true, placeholderText: '目录名',
    success: async (r) => {
      if (!r.confirm || !r.content) return
      const name = String(r.content).replace(/[\\/:*?"<>|]/g, '').trim()
      if (!name) return toast('名称不合法', 'error')
      try {
        const full = (path.value === '/' ? '' : path.value) + '/' + name
        const raw = unwrap(await mkdir(full))
        if (raw && raw.code && raw.code !== 200) return toast(raw.message || '创建失败', 'error')
        toast('已创建', 'success'); loadFiles()
      } catch (e: any) { toast('创建失败：' + (e?.message || e), 'error') }
    }
  })
}

// ===== 站点设置 =====
const settings = ref<any[]>([])
const original = reactive({} as any)
const setLoading = ref(false)
const setSaving = ref(false)
const setSearch = ref('')
const groupSel = ref(-1)
const groupNames = ['全部分组', '0', '1', '2', '3', '4', '5', '6', '7', '8', '9', '10', '11', '12', '13']
const groupLabel = computed(() => (groupSel.value === -1 ? '全部分组' : '分组 ' + groupSel.value))
const setDirty = computed(() => {
  const m: any = {}
  settings.value.forEach((x) => { if (String(x.value ?? '') !== String(original[x.key] ?? '')) m[x.key] = true })
  return m
})
const setChanged = computed(() => settings.value.filter((x) => setDirty.value[x.key]).map((x) => x.key))
const shownSettings = computed(() => {
  const kw = setSearch.value.trim().toLowerCase()
  return settings.value.filter((x) => {
    if (groupSel.value !== -1 && Number(x.group) !== groupSel.value) return false
    if (kw && !String(x.key).toLowerCase().includes(kw)) return false
    return true
  })
})

async function loadSettings() {
  setLoading.value = true
  try {
    const raw = unwrap(await getSettings(-1))
    if (raw && raw.code !== 200) return toast(raw.message || '读取设置失败', 'error')
    const list = Array.isArray(raw.data) ? raw.data : []
    list.forEach((x: any) => {
      x.value = x.value == null ? '' : String(x.value)
      if (!(x.key in original)) original[x.key] = x.value
    })
    settings.value = list
  } catch (e: any) { toast('读取设置失败：' + (e?.message || e), 'error') }
  finally { setLoading.value = false }
}
function onGroupPick(e: any) { groupSel.value = Number(e.detail.value) - 1 }
function discardSettings() { settings.value.forEach((x) => { x.value = String(original[x.key] ?? '') }); toast('已还原') }
async function submitSettings() {
  const items = settings.value.filter((x) => setDirty.value[x.key]).map((x) => ({
    key: x.key, value: String(x.value ?? ''), type: x.type, help: x.help || '',
    options: typeof x.options === 'string' ? x.options : (x.options || []).join(','),
    group: Number(x.group) || 0, flag: x.flag, flags: x.flag, index: x.index || 0
  }))
  if (!items.length) return
  setSaving.value = true
  try {
    const raw = unwrap(await saveSettings(items))
    if (raw && raw.code && raw.code !== 200) return toast(raw.message || '保存失败', 'error')
    items.forEach((x) => { original[x.key] = x.value })
    toast('已保存 ' + items.length + ' 项', 'success')
    loadSettings()
  } catch (e: any) { toast('保存失败：' + (e?.message || e), 'error') }
  finally { setSaving.value = false }
}

// ===== 用户管理 =====
const ROLES = [{ v: 1, n: '访客（只读）' }, { v: 2, n: '访客（可写）' }, { v: 3, n: '普通用户' }, { v: 4, n: '管理员' }]
const roleNames = ROLES.map((r) => r.n + '（' + r.v + '）')
const roleLabel = (r: any) => (ROLES.find((x) => x.v === Number(r)) || { n: 'role=' + r }).n
const users = ref<any[]>([])
const userPage = ref(1)
const userTotal = ref(0)
const userLoading = ref(false)
const userOpen = ref(false)
const userSaving = ref(false)
const userForm = reactive({ id: null as any, username: '', password: '', role: 3, permission: '0', basePath: '', disabled: false })

async function loadUsers(append = false) {
  userLoading.value = true
  try {
    const p = append ? userPage.value + 1 : 1
    const raw = unwrap(await listUsers({ page: p, perPage: 20 }))
    if (raw && raw.code && raw.code !== 200) return toast(raw.message || '读取用户失败', 'error')
    const dd = (raw && raw.data) || {}
    const list = Array.isArray(dd.content) ? dd.content : []
    users.value = append ? users.value.concat(list) : list
    userTotal.value = Number(dd.total || 0)
    userPage.value = p
  } catch (e: any) { toast('读取用户失败：' + (e?.message || e), 'error') }
  finally { userLoading.value = false }
}
function openUserAdd() {
  userForm.id = null; userForm.username = ''; userForm.password = ''
  userForm.role = 3; userForm.permission = '0'; userForm.basePath = ''; userForm.disabled = false
  userOpen.value = true
}
function openUserEdit(u: any) {
  userForm.id = u.id; userForm.username = u.username; userForm.password = ''
  userForm.role = Number(u.role) || 3; userForm.permission = String(u.permission ?? '0')
  userForm.basePath = u.base_path || ''; userForm.disabled = !!u.disabled
  userOpen.value = true
}
function onRolePick(e: any) { userForm.role = ROLES[Number(e.detail.value)].v }
async function saveUser() {
  if (!userForm.username) return toast('用户名不能为空', 'error')
  if (!userForm.id && !userForm.password) return toast('新建用户必须设置密码', 'error')
  const body: any = {
    username: userForm.username, role: Number(userForm.role), permission: Number(userForm.permission || 0),
    disabled: !!userForm.disabled, base_path: userForm.basePath || '/'
  }
  if (userForm.password) body.password = userForm.password
  if (userForm.id) { body.id = userForm.id }
  userSaving.value = true
  try {
    const raw = unwrap(await (userForm.id ? updateUser(body) : createUser(body)))
    if (raw && raw.code && raw.code !== 200) return toast(raw.message || '保存失败', 'error')
    toast(userForm.id ? '用户已更新' : '用户已创建', 'success')
    userOpen.value = false; loadUsers()
  } catch (e: any) { toast('保存失败：' + (e?.message || e), 'error') }
  finally { userSaving.value = false }
}
async function toggleUser(u: any) {
  try {
    const raw = unwrap(await updateUser({
      id: u.id, username: u.username, role: Number(u.role), permission: Number(u.permission || 0),
      disabled: !u.disabled, base_path: u.base_path || '/'
    }))
    if (raw && raw.code && raw.code !== 200) return toast(raw.message || '切换失败', 'error')
    toast('已切换', 'success'); loadUsers()
  } catch (e: any) { toast('切换失败：' + (e?.message || e), 'error') }
}
function removeUser(u: any) {
  uni.showModal({
    title: '确认删除', content: '删除用户 ' + u.username + '？',
    success: async (r) => {
      if (!r.confirm) return
      try {
        const raw = unwrap(await deleteUser(u.id))
        if (raw && raw.code && raw.code !== 200) return toast(raw.message || '删除失败', 'error')
        toast('已删除', 'success'); loadUsers()
      } catch (e: any) { toast('删除失败：' + (e?.message || e), 'error') }
    }
  })
}

onLoad(() => { loadStatus(); loadMounts(); loadFiles() })
</script>

<style scoped>
.page { min-height: 100vh; background: var(--bg-canvas, #f5f6f8); padding-bottom: 40rpx; }
.seg { display: flex; background: var(--bg-surface-1, #fff); border-bottom: 1rpx solid var(--border-hairline, #eee); position: sticky; top: 0; z-index: 5; }
.seg-i { flex: 1; text-align: center; padding: 24rpx 0; font-size: 27rpx; color: var(--el-text-color-secondary, #909399); }
.seg-i.on { color: var(--color-primary, #1890ff); font-weight: 600; border-bottom: 4rpx solid var(--color-primary, #1890ff); }
.body { padding: 20rpx; }
.card { background: var(--bg-surface-1, #fff); border-radius: 16rpx; padding: 24rpx; margin-bottom: 20rpx; border: 1rpx solid var(--border-hairline, #f0f0f0); }
.card-t { font-size: 29rpx; font-weight: 600; color: var(--text-1, #222); margin-bottom: 12rpx; }
.row { display: flex; justify-content: space-between; align-items: center; padding: 10rpx 0; font-size: 27rpx; }
.k { color: var(--el-text-color-secondary, #909399); }
.v { color: var(--text-1, #222); word-break: break-all; }
.v.ok { color: var(--color-success, #52c41a); }
.v.off { color: var(--el-text-color-placeholder, #bbb); }
.btns { display: flex; flex-wrap: wrap; gap: 12rpx; margin-top: 16rpx; }
.btn { background: var(--bg-surface-2, #f2f3f5); color: var(--text-1, #333); border-radius: 10rpx; font-size: 25rpx; margin: 0; }
.btn.pri { background: var(--color-primary, #1890ff); color: #fff; }
.btn.warn { background: var(--color-danger, #f56c6c); color: #fff; }
.chip { padding: 8rpx 20rpx; font-size: 24rpx; color: var(--el-text-color-secondary, #666); background: var(--bg-surface-2, #f2f3f5); border-radius: 10rpx; }
.tip { font-size: 23rpx; color: var(--el-text-color-secondary, #909399); line-height: 1.7; margin-top: 12rpx; }
.empty { text-align: center; color: var(--el-text-color-placeholder, #bbb); font-size: 26rpx; padding: 60rpx 0; }
.more { text-align: center; color: var(--color-primary, #1890ff); font-size: 26rpx; padding: 24rpx; }
.crumb { display: flex; flex-wrap: wrap; align-items: center; gap: 4rpx; font-size: 25rpx; margin-bottom: 12rpx; }
.crumb-i { color: var(--color-primary, #1890ff); padding: 4rpx 6rpx; }
.fitem { display: flex; align-items: center; background: var(--bg-surface-1, #fff); border-radius: 12rpx; padding: 22rpx 20rpx; margin-bottom: 12rpx; font-size: 27rpx; }
.fn { flex: 1; color: var(--text-1, #222); word-break: break-all; }
.fs { color: var(--el-text-color-secondary, #909399); font-size: 24rpx; margin-right: 16rpx; }
.fdel { color: var(--color-danger, #f56c6c); font-size: 24rpx; }
.mask { position: fixed; inset: 0; background: rgba(0, 0, 0, .45); display: flex; align-items: flex-end; z-index: 20; }
.sheet { width: 100%; background: var(--bg-surface-1, #fff); border-radius: 20rpx 20rpx 0 0; padding: 24rpx; max-height: 86vh; display: flex; flex-direction: column; }
.sheet-t { font-size: 30rpx; font-weight: 600; color: var(--text-1, #222); margin-bottom: 12rpx; }
.sheet-b { flex: 1; }
.fi { display: flex; align-items: center; justify-content: space-between; padding: 18rpx 0; border-bottom: 1rpx solid var(--border-hairline, #f2f2f2); font-size: 27rpx; }
.fi-col { padding: 14rpx 0; border-bottom: 1rpx solid var(--border-hairline, #f2f2f2); }
.fk { color: var(--text-1, #333); font-size: 26rpx; }
.fv { color: var(--el-text-color-secondary, #909399); }
.finput { flex: 1; text-align: right; font-size: 26rpx; color: var(--text-1, #222); }
.req { color: var(--color-danger, #f56c6c); }
.help { display: block; font-size: 22rpx; color: var(--el-text-color-placeholder, #bbb); margin-top: 6rpx; }
.url { font-size: 24rpx; color: var(--el-text-color-secondary, #666); word-break: break-all; margin: 10rpx 0; }
</style>
