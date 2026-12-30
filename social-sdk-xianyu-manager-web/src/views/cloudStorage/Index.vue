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
              <el-button size="small" @click="enterDir('/xianyu-virtual-ship')">素材池</el-button>
              <el-button size="small" :disabled="!canOperate" @click="onMkdir">新建目录</el-button>
              <el-button size="small" type="primary" :disabled="!canOperate" @click="pickUpload">上传文件</el-button>
              <input ref="fileInput" type="file" multiple class="cs-hidden" @change="onUpload" />
            </div>
              <el-alert v-if="currentPath === '/xianyu-virtual-ship'" type="success" :closable="false" class="cs-pool-alert">
                当前目录为虚拟发货「网盘文件」素材池，买家下单时系统自动从此目录生成外链发货
              </el-alert>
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
        <div class="toolbar">
          <el-button type="primary" size="small" @click="openCreate">新增挂载</el-button>
          <el-button size="small" :loading="loadingAll" @click="reloadAll">重载全部挂载</el-button>
          <el-input v-model="storageFilter.name" size="small" placeholder="按挂载路径搜索" clearable style="width:180px" @keyup.enter="storagePage=1;loadStorages()" />
          <el-input v-model="storageFilter.driver" size="small" placeholder="按驱动搜索" clearable style="width:150px" @keyup.enter="storagePage=1;loadStorages()" />
          <el-button size="small" :loading="storageLoading" @click="loadStorages">查询</el-button>
          <el-button size="small" @click="batchEnable(true)">全部启用</el-button>
          <el-button size="small" @click="batchEnable(false)">全部停用</el-button>
          <el-button size="small" @click="exportStorages">导出配置</el-button>
          <el-button size="small" @click="importDialog = true">导入配置</el-button>
          <el-button size="small" type="danger" :disabled="!storageSelection.length" :loading="batchBusy" @click="batchDelete">删除选中 {{ storageSelection.length }}</el-button>
          <span class="hint-inline">共 {{ storageTotal }} 个挂载</span>
        </div>

        <el-table :data="storages" v-loading="storageLoading" size="small" max-height="440" @selection-change="storageSelection = $event">
          <el-table-column type="selection" width="42" />
          <el-table-column prop="id" label="ID" width="70" />
          <el-table-column label="驱动" min-width="150"><template #default="{ row }"><span>{{ driverLabel(row.driver) }}</span><span class="drv-eng"> {{ row.driver }}</span></template></el-table-column>
          <el-table-column prop="mount_path" label="挂载路径" min-width="160" show-overflow-tooltip />
          <el-table-column prop="order" label="排序" width="72" />
          <el-table-column label="状态" width="96">
            <template #default="{ row }">
              <el-tag size="small" :type="isDisabled(row) ? 'info' : 'success'">{{ isDisabled(row) ? '已停用' : '已启用' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="连通性" width="104">
            <template #default="{ row }">
              <el-tag v-if="row.status" size="small" :type="row.status === 'work' ? 'success' : 'warning'">{{ row.status === 'work' ? '正常' : row.status }}</el-tag>
              <span v-else class="muted">-</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="230" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="enterMount(row)">进入</el-button>
              <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
              <el-button link size="small" @click="toggleStorage(row)">{{ isDisabled(row) ? '启用' : '停用' }}</el-button>
              <el-button link type="danger" size="small" @click="removeStorage(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>

        <el-pagination v-if="storageTotal > storagePerPage" class="pager" layout="prev, pager, next, total, sizes"
          :total="storageTotal" v-model:current-page="storagePage" v-model:page-size="storagePerPage"
          :page-sizes="[10,20,50,100]" size="small" @current-change="loadStorages" @size-change="storagePage=1;loadStorages()" />
      </el-tab-pane>

      <!-- 挂载编辑弹窗：字段由 OpenList driver schema 动态生成 -->
      <!-- ============ 4. Token 获取 ============ -->
      <el-tab-pane label="Token 获取" name="token">
        <div class="tk-card">
          <div class="tk-head">
            <span class="tk-title">OpenList Token 工具</span>
            <el-tag size="small" type="info">第三方站点 · 新窗口打开</el-tag>
          </div>
          <div class="tk-desc">
            用于获取网盘 API 访问令牌。该站点位于 Cloudflare 浏览器校验之后，
            校验脚本在跨源内嵌环境中无法执行完成，因此不做页面内嵌，只作直达入口。
          </div>
          <div class="tk-url">{{ TOKEN_SITE }}</div>
          <div class="tk-actions">
            <el-button type="primary" size="small" @click="openTokenSite">新窗口打开</el-button>
            <el-button size="small" @click="copyTokenUrl">复制地址</el-button>
          </div>
        </div>

        <div class="tk-block">
          <div class="tk-block-title">挂载取 token 的顺序</div>
          <ol class="tk-steps">
            <li>先在「存储挂载」点「新增挂载」选定驱动，看清它要求哪些凭证字段（弹窗里会自动列出）。</li>
            <li>在 Token 工具里按该驱动完成授权，拿到令牌值。</li>
            <li>回到挂载弹窗填入对应字段；<code>mount_path</code> 决定它在「文件管理」里的入口路径。</li>
            <li>保存后看列表「连通性」，再点「进入」验证能否列出文件；列不出通常是凭证或挂载路径问题。</li>
          </ol>
        </div>

        <div class="tk-block">
          <div class="tk-block-title">常见凭证字段含义</div>
          <table class="tk-table">
            <tr><td><code>refresh_token</code></td><td>长期刷新令牌，多数网盘驱动靠它续期，优先用它而非短期 access_token</td></tr>
            <tr><td><code>cookie</code></td><td>从已登录网页端抓取，有效期短、易失效，需要定期更换</td></tr>
            <tr><td><code>access_key / secret_key</code></td><td>对象存储类（S3 及兼容服务）的子账号密钥对，建议只授予目标桶权限</td></tr>
            <tr><td><code>client_id / client_secret</code></td><td>OAuth 应用凭据，一般还要配合 refresh_token 一起使用</td></tr>
          </table>
          <div class="tk-warn">
            令牌等同网盘凭证：不要粘贴到聊天记录、日志或截图里；怀疑泄漏时先到网盘侧吊销再重新获取。
          </div>
        </div>
      </el-tab-pane>

      <el-dialog v-model="storageDialog" :title="storageForm.id ? '编辑挂载 #' + storageForm.id : '新增挂载'" width="720px" top="6vh">
        <div v-loading="schemaLoading">
          <el-form label-width="190px" label-position="right" size="small">
            <el-form-item label="驱动" required>
              <el-select v-model="storageForm.driver" filterable :disabled="!!storageForm.id" style="width:280px" @change="onDriverChange">
                <el-option v-for="d in driverNames" :key="d" :label="driverLabel(d) + ' （' + d + '）'" :value="d" />
              </el-select>
              <el-button link type="primary" size="small" @click="openTokenSite">新窗口打开 Token 工具</el-button>
              <div v-if="schemaLoading" class="field-help">正在读取该驱动的配置项…</div>
              <div v-else-if="sensitiveFields.length" class="tk-need">
                该驱动需要的凭证字段：<b>{{ sensitiveFields.join('、') }}</b>
              </div>
              <div v-else-if="storageForm.driver" class="field-help">该驱动未声明密码类字段，按配置项填写即可。</div>
            </el-form-item>
            <el-form-item v-for="f in schemaFields" :key="f.name" :label="f.label">
              <el-input v-if="f.type === 'password'" v-model="storageForm.values[f.name]" show-password :placeholder="f.default || ''" />
              <el-input v-else-if="f.type === 'text'" v-model="storageForm.values[f.name]" type="textarea" :rows="2" :placeholder="f.default || ''" />
              <el-input v-else-if="f.type === 'number'" v-model="storageForm.values[f.name]" :placeholder="f.default || ''" />
              <el-select v-else-if="f.type === 'select'" v-model="storageForm.values[f.name]" clearable :placeholder="f.default || ''">
                <el-option v-for="o in f.options" :key="o" :label="o" :value="o" />
              </el-select>
              <el-switch v-else-if="f.type === 'bool'" v-model="storageForm.values[f.name]" />
              <el-input v-else v-model="storageForm.values[f.name]" :placeholder="f.default || ''" />
              <div v-if="f.help" class="field-help">{{ f.help }}</div>
              <div v-if="f.required && isEmptyVal(storageForm.values[f.name])" class="field-warn">此项为必填</div>
            </el-form-item>
            <el-form-item label="启用"><el-switch v-model="storageForm.disabled" :active-value="false" :inactive-value="true" /></el-form-item>

            <el-collapse v-if="schemaFields.length" class="adv">
              <el-collapse-item title="高级设置（对齐 OpenList 后台挂载项）" name="adv">
                <el-form-item v-for="k in ADV_FIELDS" :key="k.name" :label="k.label">
                  <el-switch v-if="k.type === 'bool'" v-model="storageForm.adv[k.name]" />
                  <el-input v-else-if="k.type === 'number'" v-model="storageForm.adv[k.name]" :placeholder="String(k.default)" />
                  <el-select v-else-if="k.type === 'select'" v-model="storageForm.adv[k.name]" clearable>
                    <el-option v-for="o in k.options" :key="o" :label="o" :value="o" />
                  </el-select>
                  <el-input v-else-if="k.type === 'text'" v-model="storageForm.adv[k.name]" type="textarea" :rows="2" />
                  <el-input v-else v-model="storageForm.adv[k.name]" :placeholder="String(k.default)" />
                  <div v-if="k.help" class="field-help">{{ k.help }}</div>
                </el-form-item>
              </el-collapse-item>
            </el-collapse>
          </el-form>
        </div>
        <template #footer>
          <el-button size="small" @click="storageDialog = false">取消</el-button>
          <el-button size="small" type="primary" :loading="savingStorage" @click="saveStorage">保存</el-button>
        </template>
      </el-dialog>

      <el-dialog v-model="importDialog" title="导入挂载配置" width="620px">
        <div class="field-help">粘贴导出的 JSON 数组，或选择导出的 .json 文件。已存在的同名挂载会作为失败项跳过。</div>
        <el-input v-model="importText" type="textarea" :rows="10" placeholder='[{"mount_path":"/x","driver":"Local","config":{...}}]' />
        <input ref="importFileEl" type="file" accept="application/json,.json" style="display:none" @change="onImportFile" />
        <template #footer>
          <el-button size="small" @click="importFileEl && importFileEl.click()">选择文件</el-button>
          <el-button size="small" @click="importDialog = false">取消</el-button>
          <el-button size="small" type="primary" :loading="importing" @click="runImport">导入</el-button>
        </template>
      </el-dialog>
      <!-- ============ 5. 站点设置 ============ -->
      <el-tab-pane label="站点设置" name="settings">
        <div class="toolbar">
          <el-select v-model="settingGroup" size="small" style="width:150px" @change="settingPage = 1">
            <el-option label="全部分组" :value="-1" />
            <el-option v-for="g in settingGroups" :key="g" :label="'分组 ' + g" :value="g" />
          </el-select>
          <el-input v-model="settingSearch" size="small" placeholder="按 key 搜索" clearable style="width:200px" @input="settingPage = 1" />
          <el-button size="small" :loading="settingsLoading" @click="loadSettings">刷新</el-button>
          <el-button size="small" type="primary" :disabled="!changedCount" :loading="savingSettings" @click="submitSettings">保存修改 {{ changedCount ? '(' + changedCount + ')' : '' }}</el-button>
          <el-button size="small" :disabled="!changedCount" @click="discardSettings">放弃</el-button>
          <span class="hint-inline">共 {{ filteredSettings.length }} 项</span>
        </div>
        <div class="st-tip">
          设置项、类型与 help 全部来自 OpenList 的 setting/list，未做人工维护清单。
          保存只提交<b>已改动</b>的项（数组体，实测 v4.2.9 走 /api/admin/setting/save）。
        </div>

        <el-table :data="pagedSettings" v-loading="settingsLoading" size="small" max-height="520">
          <el-table-column prop="key" label="键" min-width="220" show-overflow-tooltip />
          <el-table-column label="值" min-width="320">
            <template #default="{ row }">
              <el-select v-if="row.type === 'select'" v-model="row.value" size="small" style="width:100%">
                <el-option v-for="o in row.optList" :key="o" :label="o" :value="o" />
              </el-select>
              <el-switch v-else-if="row.type === 'bool'" :model-value="row.value === 'true'" @update:model-value="(v) => (row.value = v ? 'true' : 'false')" />
              <el-input v-else-if="row.type === 'text'" v-model="row.value" type="textarea" :rows="1" size="small" />
              <el-input v-else-if="row.type === 'password'" v-model="row.value" type="password" show-password size="small" />
              <el-input v-else v-model="row.value" size="small" :placeholder="row.type" />
              <div v-if="row.help" class="field-help">{{ row.help }}</div>
            </template>
          </el-table-column>
          <el-table-column prop="type" label="类型" width="92" />
          <el-table-column prop="group" label="分组" width="72" />
          <el-table-column label="" width="80">
            <template #default="{ row }"><el-tag v-if="isChanged(row.key)" size="small" type="warning">已改</el-tag></template>
          </el-table-column>
        </el-table>

        <el-pagination class="pager" layout="prev, pager, next, total" :total="filteredSettings.length"
          v-model:current-page="settingPage" :page-size="settingPageSize" size="small" />
      </el-tab-pane>

      <!-- ============ 6. 用户管理 ============ -->
      <el-tab-pane label="用户管理" name="users">
        <div class="toolbar">
          <el-button type="primary" size="small" @click="openUserCreate">新建用户</el-button>
          <el-button size="small" :loading="usersLoading" @click="loadUsers">刷新</el-button>
          <span class="hint-inline">共 {{ userTotal }} 个用户</span>
        </div>
        <div class="st-tip">
          该 OpenList 版本<b>没有</b> token 管理接口（实测 /api/admin/user/token 与 del_token 均无路由）。
          要强制某用户重新登录，可行做法是改其密码；下面不提供假的 token 操作。
        </div>

        <el-table :data="users" v-loading="usersLoading" size="small" max-height="460">
          <el-table-column prop="id" label="ID" width="66" />
          <el-table-column prop="username" label="用户名" min-width="140" />
          <el-table-column label="角色" width="130">
            <template #default="{ row }">{{ roleLabel(row.role) }}</template>
          </el-table-column>
          <el-table-column prop="permission" label="权限位" width="86" />
          <el-table-column label="状态" width="92">
            <template #default="{ row }">
              <el-tag size="small" :type="row.disabled ? 'info' : 'success'">{{ row.disabled ? '已禁用' : '正常' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="base_path" label="根路径" min-width="120" show-overflow-tooltip />
          <el-table-column label="操作" width="200" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="openUserEdit(row)">编辑</el-button>
              <el-button link size="small" @click="toggleUser(row)">{{ row.disabled ? '启用' : '禁用' }}</el-button>
              <el-button link type="danger" size="small" @click="removeUser(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>

        <el-pagination class="pager" layout="prev, pager, next, total, sizes" :total="userTotal"
          v-model:current-page="userPage" v-model:page-size="userPerPage" :page-sizes="[10,20,50]"
          size="small" @current-change="loadUsers" @size-change="userPage = 1; loadUsers()" />
      </el-tab-pane>

      <el-dialog v-model="userDialog" :title="userForm.id ? '编辑用户 #' + userForm.id : '新建用户'" width="520px">
        <el-form label-width="96px" size="small">
          <el-form-item label="用户名" required><el-input v-model="userForm.username" :disabled="!!userForm.id" /></el-form-item>
          <el-form-item :label="userForm.id ? '新密码' : '密码'" :required="!userForm.id">
            <el-input v-model="userForm.password" type="password" show-password :placeholder="userForm.id ? '留空表示不修改' : '必填'" />
          </el-form-item>
          <el-form-item label="角色">
            <el-select v-model="userForm.role" style="width:100%">
              <el-option v-for="r in ROLES" :key="r.value" :label="r.label + '（' + r.value + '）'" :value="r.value" />
            </el-select>
          </el-form-item>
          <el-form-item label="权限位"><el-input v-model="userForm.permission" placeholder="0 = 使用默认，1 = 仅只读" /></el-form-item>
          <el-form-item label="根路径"><el-input v-model="userForm.basePath" placeholder="/，留空为全部可见" /></el-form-item>
          <el-form-item label="禁用"><el-switch v-model="userForm.disabled" /></el-form-item>
        </el-form>
        <template #footer>
          <el-button size="small" @click="userDialog = false">取消</el-button>
          <el-button size="small" type="primary" :loading="savingUser" @click="saveUser">保存</el-button>
        </template>
      </el-dialog>

    </el-tabs>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, onMounted, onBeforeUnmount } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { FolderOpened, Folder, Refresh } from '@element-plus/icons-vue'
import PagedTable from '@/components/PagedTable.vue'
import {
  getOpenListStatus, installOpenList, startOpenList, stopOpenList, restartOpenList,
  getOpenListProgress, listStorages, deleteStorage, enableStorage, disableStorage,
  listOpenListStoragesPaged, getOpenListStorage, loadAllOpenListStorages,
  listAllOpenListDrivers, getOpenListDriverSchema, createOpenListStorage, updateOpenListStorage,
  enableAllOpenListStorages, disableAllOpenListStorages, importOpenListStorages,
  getOpenListSettings, saveOpenListSettings, deleteOpenListSetting,
  listOpenListUsers, getOpenListUser, createOpenListUser, updateOpenListUser, deleteOpenListUser,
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

const storagePage = ref(1)
const storagePerPage = ref(20)
const storageTotal = ref(0)
const storageFilter = reactive({ name: '', driver: '' })
const loadingAll = ref(false)
const driverNames = ref([])
const schemaFields = ref([])
const schemaLoading = ref(false)
const storageDialog = ref(false)
const savingStorage = ref(false)
// adv 延迟由 openCreate / openEdit 填充：ADV_FIELDS 在此行之后声明，初始化期调用会踩 TDZ
const storageForm = reactive({ id: null, driver: '', disabled: true, values: {}, adv: {} })

const COMMON_TOP = ['mount_path', 'order']

function isDisabled(row) {
  if (typeof row.disabled === 'boolean') return row.disabled
  if (typeof row.enabled === 'boolean') return !row.enabled
  return String(row.disabled ?? '').toLowerCase() === 'true'
}
function isEmptyVal(v) { return v === '' || v === null || v === undefined }

function unwrap(res) {
  // 后端 ApiResponse + OpenList 自身 code 双层包装
  const outer = res?.data ?? res
  if (typeof outer === 'string') {
    try { return JSON.parse(outer) } catch { return null }
  }
  return outer
}

async function loadStorages() {
  storageLoading.value = true
  try {
    const raw = unwrap(await listOpenListStoragesPaged({
      page: storagePage.value, perPage: storagePerPage.value,
      searchName: storageFilter.name, searchDriver: storageFilter.driver
    }))
    const dd = raw?.data || {}
    storages.value = Array.isArray(dd.content) ? dd.content : []
    storageTotal.value = Number(dd.total || 0)
  } catch (err) {
    ElMessage.error('读取挂载列表失败：' + (err?.message || err))
    storages.value = []; storageTotal.value = 0
  } finally { storageLoading.value = false }
}

const DRIVER_CN = {
  BaiduNetdisk: '百度网盘', AliyundriveOpen: '阿里云盘 Open', AliyundriveV2: '阿里云盘 V2',
  Quark: '夸克网盘', '115 Cloud': '115 Cloud', '115 Cloud': '115 Cloud', '115 Open': '115 Open',
  GoogleDrive: '谷歌云盘', OneDrive: 'OneDrive', '123 Pan': '123 网盘', '123Pan': '123 网盘',
  Thunder: '迅雷网盘', XunLei: '迅雷网盘', S3: 'S3 对象存储', WebDAV: 'WebDAV', FTP: 'FTP',
  SFTP: 'SFTP', SMB: 'SMB', Local: '本地存储', Teambition: 'Teambition', PikPak: 'PikPak',
  Terabox: '国际版迅雷', Mopan: '魔盘', OnList: 'OnList', URL: 'URL 聚合', Encry: '加密层',
  Imgbox: 'Imgbox', SmStorage: 'SM.MS', Pgsql: 'PostgreSQL', OneDriveV2: 'OneDrive V2',
  OneDriveApp: 'OneDrive (App)', 'OpenAlist': 'OpenAlist', AlistV2: 'Alist V2', PanguPan: '盘古网盘',
  Cloudreve1: 'Cloudreve 1', Cloudreve2: 'Cloudreve 2', Cloudreve3: 'Cloudreve 3',
  Seafile: 'Seafile', Dav: 'WebDAV (旧)', Dropbox: 'Dropbox', YandexDisk: 'Yandex 磁盘',
  Halcyon: 'Halcyon', 'offtp': 'OFFTP', 'pans': '盘古网盘', 'alias': '别名聚合', Alias: '别名聚合'
}
const driverLabel = (d) => DRIVER_CN[d] || d

const ADV_FIELDS = [
  { name: 'web_proxy', label: 'WebDAV 代理策略外流量', type: 'bool', default: false },
  { name: 'webdav_policy', label: 'WebDAV 策略', type: 'select', default: 'native_proxy', options: ['302_url', 'use_proxy_url', 'native_proxy'] },
  { name: 'direct_link', label: '直链', type: 'bool', default: false, help: '直接返回源地址，跳过 302 中转页' },
  { name: 'readonly', label: '只读', type: 'bool', default: false },
  { name: 'offset', label: '接口偏移', type: 'number', default: 0 },
  { name: 'cache_expiration', label: '缓存过期(秒)', type: 'number', default: 0 },
  { name: 'sorter_regex', label: '排序正则', type: 'string', default: '^(?i)\d+\..+$' },
  { name: 'extract_folder', label: '解包文件夹', type: 'select', default: '', options: ['', 'first', 'never', 'always'] },
  { name: 'disable_index', label: '取消索引', type: 'bool', default: false },
  { name: 'other', label: '其他配置 JSON', type: 'text', default: '' }
]
const TOKEN_SITE = 'https://api.oplist.org/'

function openTokenSite() {
  window.open(TOKEN_SITE, '_blank', 'noopener,noreferrer')
}

function copyTokenUrl() {
  const done = () => ElMessage.success('地址已复制')
  if (navigator.clipboard && window.isSecureContext) {
    navigator.clipboard.writeText(TOKEN_SITE).then(done).catch(() => ElMessage.error('复制失败，请手动选取地址'))
    return
  }
  const ta = document.createElement('textarea')
  ta.value = TOKEN_SITE
  ta.style.position = 'fixed'
  ta.style.opacity = '0'
  document.body.appendChild(ta)
  ta.select()
  try { document.execCommand('copy'); done() } catch { ElMessage.error('复制失败，请手动选取地址') }
  document.body.removeChild(ta)
}

// 凭证字段直接来自 OpenList 返回的 driver schema，不维护人工驱动清单
const sensitiveFields = computed(() =>
  schemaFields.value.filter((x) => x.type === 'password').map((x) => x.label || x.name))

const storageSelection = ref([])
const batchBusy = ref(false)
const importDialog = ref(false)
const importText = ref('')
const importing = ref(false)
const importFileEl = ref(null)

function blankAdv() {
  const o = {}
  for (const k of ADV_FIELDS) o[k.name] = k.type === 'bool' ? !!k.default : (k.default ?? '')
  return o
}

async function batchEnable(on) {
  const r = unwrap(await (on ? enableAllOpenListStorages() : disableAllOpenListStorages()).catch((e) => ({ message: e?.message })))
  if (r?.code !== undefined && r.code !== 200) return ElMessage.error(r.message || '操作失败')
  ElMessage.success(on ? '已启用全部挂载' : '已停用全部挂载')
  loadStorages()
}

async function batchDelete() {
  try {
    await ElMessageBox.confirm(`删除选中的 ${storageSelection.value.length} 个挂载？不影响源数据。`, '确认批量删除', { type: 'warning' })
  } catch { return }
  batchBusy.value = true
  let ok = 0, fail = 0
  for (const row of storageSelection.value) {
    const r = unwrap(await deleteStorage(row.id).catch(() => ({ code: -1 })))
    r?.code !== undefined && r.code !== 200 ? fail++ : ok++
  }
  batchBusy.value = false
  storageSelection.value = []
  ElMessage[fail ? 'warning' : 'success'](`已删除 ${ok} 个${fail ? `，失败 ${fail} 个` : ''}`)
  loadStorages()
}

async function exportStorages() {
  try {
    const raw = unwrap(await listOpenListStoragesPaged({ page: 1, perPage: 500 }))
    const list = raw?.data?.content || []
    if (!list.length) return ElMessage.warning('没有可导出的挂载')
    const slim = list.map((x) => ({
      mount_path: x.mount_path, driver: x.driver, order: x.order, disabled: isDisabled(x),
      config: x.addition || x.config || {}, other: x.other ?? '', web_proxy: !!x.web_proxy,
      direct_link: !!x.direct_link, readonly: !!x.readonly, offset: x.offset || 0,
      cache_expiration: x.cache_expiration || 0, sorter_regex: x.sorter_regex ?? '',
      extract_folder: x.extract_folder ?? '', disable_index: !!x.disable_index
    }))
    const url = URL.createObjectURL(new Blob([JSON.stringify(slim, null, 2)], { type: 'application/json' }))
    const el = document.createElement('a')
    el.href = url
    el.download = 'openlist-storages.json'
    el.click()
    URL.revokeObjectURL(url)
    ElMessage.success(`已导出 ${slim.length} 个挂载`)
  } catch (e) {
    ElMessage.error('导出失败：' + (e?.message || e))
  }
}

function onImportFile(ev) {
  const file = ev.target.files && ev.target.files[0]
  if (!file) return
  const reader = new FileReader()
  reader.onload = () => { importText.value = String(reader.result || '') }
  reader.onerror = () => ElMessage.error('文件读取失败')
  reader.readAsText(file, 'utf-8')
  ev.target.value = ''
}

async function runImport() {
  let items
  try {
    const parsed = JSON.parse(importText.value)
    items = Array.isArray(parsed) ? parsed : [parsed]
  } catch { return ElMessage.error('JSON 解析失败，请粘贴导出的完整数组') }
  importing.value = true
  const r = unwrap(await importOpenListStorages(items).catch((e) => ({ message: e?.message })))
  importing.value = false
  const dd = r?.data ?? r
  if (r?.code !== undefined && r.code !== 200) return ElMessage.error(r.message || '导入失败')
  importDialog.value = false
  importText.value = ''
  ElMessage.success(`导入完成：成功 ${dd?.created ?? 0}，失败 ${dd?.failed ?? 0}${dd?.errors?.length ? '（' + dd.errors[0] + '）' : ''}`)
  loadStorages()
}

async function reloadAll() {
  loadingAll.value = true
  const r = unwrap(await loadAllOpenListStorages().catch((e) => ({ message: e?.message })))
  loadingAll.value = false
  r?.code === 200 || r?.success !== false ? ElMessage.success('已重载全部挂载') : ElMessage.error(r?.message || '重载失败')
}

function parseSchema(data) {
  if (!data) return []
  const groups = Array.isArray(data) ? [data] : [data.common, data.additional]
  const out = []
  for (const list of groups) {
    if (!Array.isArray(list)) continue
    for (const it of list) {
      const name = it.name || it.key
      if (!name) continue
      let options = []
      if (Array.isArray(it.options)) options = it.options
      else if (typeof it.options === 'string' && it.options.trim()) options = it.options.split(',').map((x) => x.trim()).filter(Boolean)
      out.push({
        name,
        label: it.label || name,
        type: (it.type || 'string').toLowerCase(),
        required: !!it.required,
        default: it.default === undefined || it.default === null ? '' : String(it.default),
        help: it.help || '',
        options
      })
    }
  }
  return out
}

async function ensureDrivers() {
  if (driverNames.value.length) return
  try {
    const raw = unwrap(await listAllOpenListDrivers())
    const dd = raw?.data
    driverNames.value = Array.isArray(dd) ? dd.slice().sort() : Object.keys(dd || {}).sort()
  } catch (e) {
    ElMessage.warning('驱动列表获取失败，可先点「刷新」重试：' + (e?.message || e))
  }
}

function castDefault(f) {
  if (f.type === 'bool') return f.default === 'true'
  return f.default ?? ''
}

async function loadSchema(driver) {
  schemaFields.value = []
  if (!driver) return
  schemaLoading.value = true
  try {
    const raw = unwrap(await getOpenListDriverSchema(driver))
    const fields = parseSchema(raw?.data)
    schemaFields.value = fields
    for (const f of fields) {
      if (!(f.name in storageForm.values)) storageForm.values[f.name] = castDefault(f)
    }
  } catch (e) {
    ElMessage.error('驱动配置项加载失败：' + (e?.message || e))
  } finally { schemaLoading.value = false }
}

async function onDriverChange(d) { await loadSchema(d) }

async function openCreate() {
  storageForm.id = null
  storageForm.driver = ''
  storageForm.disabled = true
  storageForm.values = {}
  storageForm.adv = blankAdv()
  schemaFields.value = []
  storageDialog.value = true
  await ensureDrivers()
}

async function openEdit(row) {
  storageForm.id = row.id
  storageForm.driver = row.driver
  storageForm.disabled = isDisabled(row)
  storageForm.values = {}
  storageForm.adv = blankAdv()
  for (const k of ADV_FIELDS) {
    if (k.name in row) storageForm.adv[k.name] = k.type === 'bool' ? !!row[k.name] : (row[k.name] ?? storageForm.adv[k.name])
  }
  storageDialog.value = true
  await ensureDrivers()
  await loadSchema(row.driver)
  let detail = row
  try {
    const raw = unwrap(await getOpenListStorage(row.id))
    if (raw?.data) detail = raw.data
  } catch (e) { /* 详情失败则退回列表行 */ }
  const addition = detail.addition || detail.config || {}
  const merged = typeof addition === 'string' ? (() => { try { return JSON.parse(addition) } catch { return {} } })() : addition
  for (const f of schemaFields.value) {
    if (COMMON_TOP.includes(f.name)) {
      storageForm.values[f.name] = f.name === 'order' ? String(detail.order ?? 0) : String(detail.mount_path ?? '')
    } else if (f.name in merged) {
      storageForm.values[f.name] = f.type === 'bool' ? String(merged[f.name]) === 'true' : merged[f.name]
    } else if (f.name in detail) {
      storageForm.values[f.name] = f.type === 'bool' ? String(detail[f.name]) === 'true' : detail[f.name]
    } else {
      storageForm.values[f.name] = castDefault(f)
    }
  }
}

async function saveStorage() {
  const missing = schemaFields.value.filter((f) => f.required && isEmptyVal(storageForm.values[f.name]))
  if (missing.length) return ElMessage.error('请填写必填项：' + missing.map((m) => m.label).join('、'))
  const config = {}
  for (const f of schemaFields.value) {
    if (COMMON_TOP.includes(f.name)) continue
    const v = storageForm.values[f.name]
    config[f.name] = f.type === 'number' && v !== '' && !isNaN(Number(v)) ? Number(v) : v
  }
  const body = {
    mount_path: storageForm.values.mount_path || '',
    order: Number(storageForm.values.order || 0),
    driver: storageForm.driver,
    disabled: storageForm.disabled,
    config
  }
  for (const k of ADV_FIELDS) {
    const v = storageForm.adv[k.name]
    body[k.name] = k.type === 'number' ? Number(v || 0) : v
  }
  if (body.other === '' || body.other === null) delete body.other
  if (storageForm.id) body.id = storageForm.id
  savingStorage.value = true
  try {
    const raw = unwrap(storageForm.id ? await updateOpenListStorage(body) : await createOpenListStorage(body))
    const code = raw?.code
    if (code !== undefined && code !== 200) return ElMessage.error(raw?.message || '保存失败')
    ElMessage.success(storageForm.id ? '挂载已更新' : '挂载已添加')
    storageDialog.value = false
    await loadStorages()
  } catch (e) {
    ElMessage.error('保存失败：' + (e?.message || e))
  } finally { savingStorage.value = false }
}

function enterMount(row) {
  mainTab.value = 'files'
  currentPath.value = row.mount_path || '/'
  filePage.value = 1
  loadFiles()
}

async function toggleStorage(row) {
  const fn = isDisabled(row) ? enableStorage : disableStorage
  const r = unwrap(await fn(row.id).catch((e) => ({ message: e?.message })))
  r?.code !== undefined && r.code !== 200 ? ElMessage.error(r.message || '切换失败') : (ElMessage.success('已切换'), loadStorages())
}

async function removeStorage(row) {
  try {
    await ElMessageBox.confirm(`删除挂载 ${row.mount_path}？该操作不影响源数据。`, '确认删除', { type: 'warning' })
  } catch { return }
  const r = unwrap(await deleteStorage(row.id).catch((e) => ({ message: e?.message })))
  r?.code !== undefined && r.code !== 200 ? ElMessage.error(r.message || '删除失败') : (ElMessage.success('已删除'), loadStorages())
}


// ===== 站点设置 =====
const settings = ref([])
const settingsLoading = ref(false)
const savingSettings = ref(false)
const settingGroup = ref(-1)
const settingSearch = ref('')
const settingPage = ref(1)
const settingPageSize = 20
const settingOriginal = reactive({})

const settingGroups = computed(() =>
  Array.from(new Set(settings.value.map((x) => Number(x.group)).filter((g) => !isNaN(g)))).sort((a, b) => a - b))

const filteredSettings = computed(() => {
  const kw = settingSearch.value.trim().toLowerCase()
  return settings.value.filter((x) => {
    if (settingGroup.value !== -1 && Number(x.group) !== settingGroup.value) return false
    if (kw && !String(x.key).toLowerCase().includes(kw)) return false
    return true
  })
})

const pagedSettings = computed(() => {
  const st = (settingPage.value - 1) * settingPageSize
  return filteredSettings.value.slice(st, st + settingPageSize)
})

function isChanged(key) {
  const cur = settings.value.find((x) => x.key === key)
  return !!cur && String(cur.value) !== String(settingOriginal[key])
}

const changedKeys = computed(() => settings.value.filter((x) => isChanged(x.key)).map((x) => x.key))
const changedCount = computed(() => changedKeys.value.length)

async function loadSettings() {
  settingsLoading.value = true
  try {
    const raw = unwrap(await getOpenListSettings(-1))
    if (raw?.code !== 200) throw new Error(raw?.message || '接口返回非 200')
    const list = Array.isArray(raw.data) ? raw.data : []
    list.forEach((x) => {
      x.optList = typeof x.options === 'string' && x.options.trim()
        ? x.options.split(',').map((t) => t.trim()).filter(Boolean)
        : (Array.isArray(x.options) ? x.options : [])
      x.value = x.value === null || x.value === undefined ? '' : String(x.value)
      settingOriginal[x.key] = x.value
    })
    settings.value = list
  } catch (e) {
    ElMessage.error('读取站点设置失败：' + (e?.message || e))
    settings.value = []
  } finally { settingsLoading.value = false }
}

function discardSettings() {
  settings.value.forEach((x) => { if (x.key in settingOriginal) x.value = settingOriginal[x.key] })
  ElMessage.info('已还原改动')
}

async function submitSettings() {
  const items = settings.value.filter((x) => isChanged(x.key)).map((x) => ({
    key: x.key, value: x.value, type: x.type, help: x.help || '',
    options: typeof x.options === 'string' ? x.options : (x.options || []).join(','),
    group: Number(x.group) || 0, flag: x.flag, flags: x.flag, index: x.index ?? 0
  }))
  if (!items.length) return
  savingSettings.value = true
  const r = unwrap(await saveOpenListSettings(items).catch((e) => ({ message: e?.message })))
  savingSettings.value = false
  if (r?.code !== 200) return ElMessage.error(r?.message || '保存失败')
  items.forEach((x) => { settingOriginal[x.key] = x.value })
  ElMessage.success(`已保存 ${items.length} 项设置`)
  loadSettings()
}

// ===== 用户管理 =====
const ROLES = [
  { value: 1, label: '访客（只读）' },
  { value: 2, label: '访客（可写）' },
  { value: 3, label: '普通用户' },
  { value: 4, label: '管理员' }
]
const roleLabel = (r) => (ROLES.find((x) => x.value === Number(r))?.label || ('role=' + r))
const users = ref([])
const usersLoading = ref(false)
const userPage = ref(1)
const userPerPage = ref(20)
const userTotal = ref(0)
const userDialog = ref(false)
const savingUser = ref(false)
const userForm = reactive({ id: null, username: '', password: '', role: 3, permission: '0', basePath: '', disabled: false })

async function loadUsers() {
  usersLoading.value = true
  try {
    const raw = unwrap(await listOpenListUsers({ page: userPage.value, perPage: userPerPage.value }))
    if (raw?.code !== 200) throw new Error(raw?.message || '接口返回非 200')
    users.value = raw.data?.content || []
    userTotal.value = Number(raw.data?.total || 0)
  } catch (e) {
    ElMessage.error('读取用户列表失败：' + (e?.message || e))
    users.value = []; userTotal.value = 0
  } finally { usersLoading.value = false }
}

function openUserCreate() {
  userForm.id = null; userForm.username = ''; userForm.password = ''
  userForm.role = 3; userForm.permission = '0'; userForm.basePath = ''; userForm.disabled = false
  userDialog.value = true
}

function openUserEdit(row) {
  userForm.id = row.id; userForm.username = row.username; userForm.password = ''
  userForm.role = Number(row.role) || 3; userForm.permission = String(row.permission ?? '0')
  userForm.basePath = row.base_path ?? ''; userForm.disabled = !!row.disabled
  userDialog.value = true
}

async function saveUser() {
  if (!userForm.username) return ElMessage.error('用户名不能为空')
  if (!userForm.id && !userForm.password) return ElMessage.error('新建用户必须设置密码')
  const body = {
    username: userForm.username,
    role: Number(userForm.role),
    permission: Number(userForm.permission || 0),
    disabled: !!userForm.disabled,
    base_path: userForm.basePath || '/',
  }
  if (userForm.password) body.password = userForm.password
  if (userForm.id) {
    body.id = userForm.id
    if (!body.password) delete body.password
  }
  savingUser.value = true
  const r = unwrap(await (userForm.id ? updateOpenListUser(body) : createOpenListUser(body)).catch((e) => ({ message: e?.message })))
  savingUser.value = false
  if (r?.code !== 200) return ElMessage.error(r?.message || '保存失败')
  userDialog.value = false
  ElMessage.success(userForm.id ? '用户已更新' : '用户已创建')
  loadUsers()
}

async function toggleUser(row) {
  const body = { id: row.id, username: row.username, role: Number(row.role), permission: Number(row.permission || 0), disabled: !row.disabled, base_path: row.base_path || '/' }
  const r = unwrap(await updateOpenListUser(body).catch((e) => ({ message: e?.message })))
  r?.code !== 200 ? ElMessage.error(r?.message || '切换失败') : (ElMessage.success('已切换'), loadUsers())
}

async function removeUser(row) {
  try { await ElMessageBox.confirm(`删除用户 ${row.username}？`, '确认删除', { type: 'warning' }) } catch { return }
  const r = unwrap(await deleteOpenListUser(row.id).catch((e) => ({ message: e?.message })))
  r?.code !== 200 ? ElMessage.error(r?.message || '删除失败') : (ElMessage.success('已删除'), loadUsers())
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

.toolbar { display: flex; align-items: center; gap: 8px; margin-bottom: 10px; flex-wrap: wrap; }
.pager { margin-top: 10px; justify-content: flex-end; }
.hint-inline { color: var(--text-3, #888); font-size: 12px; }
.muted { color: var(--text-3, #888); }
.field-help { color: var(--text-3, #888); font-size: 12px; line-height: 1.5; }
.field-warn { color: var(--el-color-danger, #f56c6c); font-size: 12px; }
.drv-eng { color: var(--text-3, #888); font-size: 11px; }
.adv { margin: 6px 0 0 190px; width: calc(100% - 190px); }
.tk-card { padding: 16px 18px; border: 1px solid var(--border-1, #eee); border-radius: var(--radius-2, 8px); background: var(--bg-1, #fff); }
.tk-head { display: flex; align-items: center; gap: 10px; margin-bottom: 6px; }
.tk-title { font-size: 15px; font-weight: 600; color: var(--text-1, #222); }
.tk-desc { font-size: 12px; line-height: 1.8; color: var(--text-2, #666); max-width: 820px; }
.tk-url { margin: 10px 0 12px; font-size: 12px; color: var(--text-2, #666); font-family: var(--font-mono, monospace); word-break: break-all; }
.tk-actions { display: flex; gap: 10px; flex-wrap: wrap; }
.tk-block { margin-top: 16px; padding: 14px 18px; border: 1px solid var(--border-1, #eee); border-radius: var(--radius-2, 8px); background: var(--bg-1, #fff); }
.tk-block-title { font-size: 13px; font-weight: 600; color: var(--text-1, #222); margin-bottom: 8px; }
.tk-steps { margin: 0; padding-left: 20px; font-size: 12px; line-height: 2; color: var(--text-2, #666); }
.tk-table { width: 100%; border-collapse: collapse; font-size: 12px; }
.tk-table td { padding: 7px 10px; border-bottom: 1px solid var(--border-1, #f0f0f0); color: var(--text-2, #666); vertical-align: top; }
.tk-table td:first-child { white-space: nowrap; width: 230px; color: var(--text-1, #222); }
.tk-warn { margin-top: 10px; font-size: 12px; line-height: 1.8; color: var(--el-color-warning, #b8860b); }
.tk-need { font-size: 12px; color: var(--text-2, #666); }
.tk-need b { color: var(--text-1, #222); }
.cs-pool-alert { margin-bottom: 10px; }
.st-tip { font-size: 12px; line-height: 1.8; color: var(--text-2, #666); padding: 8px 10px; margin-bottom: 10px; background: var(--bg-2, #fafafa); border: 1px solid var(--border-1, #eee); border-radius: var(--radius-2, 6px); }
</style>
