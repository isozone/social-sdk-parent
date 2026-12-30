<template>
  <div class="page-root noflex">
    <el-card style="margin: 0;">
      <!-- 卡片头 -->
      <div class="card-head">
        <div class="card-head-left">
          <div class="card-chip chip-green"><el-icon><Star /></el-icon></div>
          <div class="card-head-text">
            <div class="card-title">收藏关注</div>
            <div class="card-sub">管理闲鱼商品收藏、用户/店铺关注、降价监控与变动记录</div>
          </div>
        </div>
        <div class="toolbar-right">
          <el-select v-model="selectedAccountId" @change="onAccountChange" placeholder="选择账号" style="width: 200px;">
            <el-option v-for="a in accounts" :key="a.id" :label="a.accountName" :value="a.id" />
          </el-select>
        </div>
      </div>

      <el-tabs v-model="activeTab" @tab-change="onTabChange" class="collect-tabs">
        <el-tab-pane label="收藏商品" name="items" />
        <el-tab-pane label="我的关注" name="follows" />
        <el-tab-pane label="降价监控" name="tracking" />
        <el-tab-pane label="变动记录" name="events" />
      </el-tabs>

      <!-- ============ 收藏商品 ============ -->
      <div v-show="activeTab === 'items'">
        <div class="page-toolbar">
          <div class="toolbar-left">
            <el-form inline @submit.prevent>
              <el-form-item label="状态">
                <el-select v-model="itemFilter.status" clearable placeholder="全部状态" style="width: 120px;" @change="handleSearchItems">
                  <el-option label="在售" value="ON_SALE" />
                  <el-option label="已下架" value="OFF_SALE" />
                  <el-option label="已售出" value="SOLD" />
                  <el-option label="已删除" value="DELETED" />
                  <el-option label="未知" value="UNKNOWN" />
                </el-select>
              </el-form-item>
              <el-form-item label="跟踪">
                <el-select v-model="itemFilter.trackEnabled" placeholder="全部" style="width: 100px;" @change="handleSearchItems">
                  <el-option label="全部" value="" />
                  <el-option label="已开启" value="true" />
                  <el-option label="已关闭" value="false" />
                </el-select>
              </el-form-item>
              <el-form-item label="关键词">
                <el-input v-model="itemFilter.keyword" placeholder="名称/ID，回车搜索" clearable style="width: 200px;" @keyup.enter="handleSearchItems" @clear="handleSearchItems" />
              </el-form-item>
              <el-form-item label="分组">
                <el-select v-model="itemFilter.groupName" clearable placeholder="全部分组" style="width: 130px;" @change="handleSearchItems">
                  <el-option v-for="g in itemGroups" :key="g" :label="g" :value="g" />
                </el-select>
              </el-form-item>
            </el-form>
          </div>
          <div class="toolbar-right">
            <el-button type="primary" size="small" :loading="syncing" :disabled="!selectedAccountId" @click="handleSync">
              <el-icon><Refresh /></el-icon> 同步闲鱼收藏
            </el-button>
            <el-button type="success" size="small" @click="handleOpenAddDialog">
              <el-icon><Plus /></el-icon> 添加收藏
            </el-button>
            <el-button type="danger" size="small" :disabled="!selectedItems.length" :loading="batchDeleting" @click="handleBatchDelete">批量删除</el-button>
            <el-button size="small" :disabled="!selectedItems.length" :loading="batchTracking" @click="handleBatchTrack(true)">批量开启跟踪</el-button>
            <el-button size="small" :disabled="!selectedItems.length" :loading="batchTracking" @click="handleBatchTrack(false)">批量关闭跟踪</el-button>
          </div>
        </div>

        <PagedTable
          v-model:page="itemsPage" v-model:pageSize="itemsSize"
          :rows="items" :loading="itemsLoading" :total="itemsTotal"
          :page-sizes="[20, 50, 100]" height="420" empty-text="暂无商品收藏"
          @page-change="loadItems" @size-change="onItemsSize"
          @selection-change="rows => selectedItems = rows"
        >
          <el-table-column type="selection" width="45" />
          <el-table-column label="封面" width="70">
            <template #default="{ row }">
              <el-image v-if="row.targetImage" :src="row.targetImage" style="width:48px;height:48px;border-radius:8px;" fit="cover" />
              <span v-else class="cell-dim">-</span>
            </template>
          </el-table-column>
          <el-table-column label="商品" min-width="220" show-overflow-tooltip>
            <template #default="{ row }">
              <a class="item-link" @click.prevent="openItem(row)">{{ row.targetName || row.targetId }}</a>
            </template>
          </el-table-column>
          <el-table-column label="现价" width="90">
            <template #default="{ row }">{{ formatPrice(row.currentPrice) }}</template>
          </el-table-column>
          <el-table-column label="原价" width="90">
            <template #default="{ row }">
              <span v-if="row.originalPrice != null" class="price-orig">¥{{ row.originalPrice }}</span>
              <span v-else class="cell-dim">-</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <el-tag size="small" :type="statusColor(row.targetStatus)">{{ statusLabel(row.targetStatus) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="跟踪" width="80">
            <template #default="{ row }">
              <el-switch :model-value="!!row.trackEnabled" @change="v => handleToggleTrack(row, v)" />
            </template>
          </el-table-column>
          <el-table-column label="收藏时间" width="170">
            <template #default="{ row }">{{ formatTime(row.collectedAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="90" fixed="right">
            <template #default="{ row }">
              <el-button size="small" text type="danger" @click="handleRemove(row)">移除</el-button>
            </template>
          </el-table-column>
        </PagedTable>
      </div>

      <!-- ============ 我的关注 ============ -->
      <div v-show="activeTab === 'follows'">
        <div class="page-toolbar">
          <div class="toolbar-left">
            <span class="cell-dim" style="font-size:13px;">共 {{ followsTotal }} 条用户/店铺关注</span>
          </div>
          <div class="toolbar-right">
            <el-button type="primary" size="small" :disabled="!selectedAccountId" :loading="followsLoadingRefresh" @click="handleRefreshFollows">刷新关注状态</el-button>
            <el-button size="small" :disabled="!follows.length" @click="handleLocalValidate">本地校验（逐条）</el-button>
            <el-button type="success" size="small" @click="handleOpenFollowDialog">
              <el-icon><Plus /></el-icon> 添加关注
            </el-button>
          </div>
        </div>

        <PagedTable
          v-model:page="followsPage" v-model:pageSize="followsSize"
          :rows="follows" :loading="followsLoading" :total="followsTotal"
          :page-sizes="[20, 50, 100]" height="420" empty-text="暂无关注"
          @page-change="loadFollows" @size-change="onFollowsSize"
        >
          <el-table-column label="名称" min-width="200" show-overflow-tooltip>
            <template #default="{ row }">
              <span>{{ row.targetName || row.targetId }}</span>
            </template>
          </el-table-column>
          <el-table-column label="类型" width="90">
            <template #default="{ row }">
              <el-tag size="small" :type="row.targetType === 'SHOP' ? 'warning' : 'info'">{{ row.targetType === 'SHOP' ? '店铺' : '用户' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="关注状态" width="110">
            <template #default="{ row }">
              <el-tag size="small" :type="followColor(row.followStatus)">{{ followLabel(row.followStatus) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="粉丝数" width="100">
            <template #default="{ row }">
              <span v-if="getFollowers(row.targetMeta) != null">{{ getFollowers(row.targetMeta) }}</span>
              <span v-else class="cell-dim">-</span>
            </template>
          </el-table-column>
          <el-table-column label="关注时间" width="170">
            <template #default="{ row }">{{ formatTime(row.collectedAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="160" fixed="right">
            <template #default="{ row }">
              <el-button size="small" text type="primary" @click="handleValidateFollow(row)">校验</el-button>
              <el-button size="small" text type="danger" @click="handleRemoveFollow(row)">取消关注</el-button>
            </template>
          </el-table-column>
        </PagedTable>
      </div>

      <!-- ============ 降价监控 ============ -->
      <div v-show="activeTab === 'tracking'">
        <div class="page-toolbar">
          <div class="toolbar-left">
            <el-switch v-model="onlyDrops" active-text="仅看降价" style="margin-right: 16px;" />
            <span class="cell-dim" style="font-size:13px;">{{ onlyDrops ? trackingItems.filter(isDropped).length : trackingTotal }} / {{ trackingTotal }} 条参与跟踪</span>
          </div>
          <div class="toolbar-right">
            <el-button size="small" @click="handleRefreshTracking">立即刷新</el-button>
            <el-button type="primary" size="small" :disabled="!selectedAccountId" :loading="checkingNow" @click="handleRunCheck">立即检查一次</el-button>
          </div>
        </div>

        <PagedTable
          v-model:page="trackingPage" v-model:pageSize="trackingSize"
          :rows="onlyDrops ? trackingItems.filter(isDropped) : trackingItems"
          :loading="trackingLoading"
          :total="onlyDrops ? trackingItems.filter(isDropped).length : trackingTotal"
          :page-sizes="[20, 50, 100]" height="420" empty-text="暂无开启跟踪的商品"
          @page-change="loadTracking" @size-change="onTrackingSize"
        >
          <el-table-column label="商品" min-width="200" show-overflow-tooltip>
            <template #default="{ row }">
              <a class="item-link" @click.prevent="openItem(row)">{{ row.targetName || row.targetId }}</a>
            </template>
          </el-table-column>
          <el-table-column label="现价" width="90">
            <template #default="{ row }">{{ formatPrice(row.currentPrice) }}</template>
          </el-table-column>
          <el-table-column label="上次价" width="90">
            <template #default="{ row }">
              <span v-if="row.lastPrice != null" class="price-orig">¥{{ row.lastPrice }}</span>
              <span v-else class="cell-dim">-</span>
            </template>
          </el-table-column>
          <el-table-column label="降幅" width="110">
            <template #default="{ row }">
              <span v-if="priceDropInfo(row)" class="price-drop">
                <b>-{{ priceDropInfo(row).percent }}%</b>
                <small>（-¥{{ priceDropInfo(row).diff }}）</small>
              </span>
              <span v-else class="cell-dim">-</span>
            </template>
          </el-table-column>
          <el-table-column label="价格更新" width="170">
            <template #default="{ row }">{{ formatTime(row.priceUpdatedAt) || "-" }}</template>
          </el-table-column>
          <el-table-column label="最近跟踪" width="170">
            <template #default="{ row }">{{ formatTime(row.lastTrackedAt) || "-" }}</template>
          </el-table-column>
          <el-table-column label="分组" width="110">
            <template #default="{ row }">
              <el-popover trigger="click" :width="180">
                <template #reference>
                  <el-tag :type="row.groupName ? 'primary' : 'info'" size="small" style="cursor: pointer;">
                    {{ row.groupName || '未分组' }}
                  </el-tag>
                </template>
                <div style="display: flex; flex-direction: column; gap: 6px;">
                  <div style="font-size: 12px; color: #999;">选择分组</div>
                  <el-select v-model="editGroup" size="small" clearable placeholder="未分组" @change="handleSetGroup(row, editGroup)">
                    <el-option v-for="g in itemGroups" :key="g" :label="g" :value="g" />
                  </el-select>
                </div>
              </el-popover>
            </template>
          </el-table-column>
          <el-table-column label="期望价" width="110">
            <template #default="{ row }">
              <span v-if="row.targetPrice != null" class="price-drop">¥{{ row.targetPrice }}</span>
              <span v-else class="cell-dim">-</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="130">
            <template #default="{ row }">
              <el-button size="small" text type="primary" @click="handleOpenPriceDialog(row)">价格曲线</el-button>
              <el-button size="small" text type="primary" @click="handleToggleTargetPrice(row)">期望价</el-button>
            </template>
          </el-table-column>
        </PagedTable>
      </div>

      <!-- ============ 变动记录 ============ -->
      <div v-show="activeTab === 'events'">
        <div class="page-toolbar">
          <div class="toolbar-left">
            <el-select v-model="eventFilter.eventType" clearable placeholder="全部类型" style="width: 140px;" @change="handleSearchEvents">
              <el-option label="降价" value="PRICE_DROP" />
              <el-option label="涨价" value="PRICE_RISE" />
              <el-option label="命中期望价" value="PRICE_HIT_TARGET" />
              <el-option label="下架" value="OFF_SALE" />
              <el-option label="恢复在售" value="BACK_ON_SALE" />
              <el-option label="售出" value="SOLD" />
              <el-option label="失效" value="DELETED" />
              <el-option label="关注变化" value="FOLLOW_CHANGED" />
              <el-option label="卖家上新" value="FOLLOW_NEW_ITEM" />
            </el-select>
            <el-select v-model="eventStatsDays" style="width: 100px;" @change="loadEventStats">
              <el-option label="近7天" :value="7" />
              <el-option label="近30天" :value="30" />
            </el-select>
            <div v-if="eventStats && Object.keys(eventStats).length > 0" class="event-stats-bar">
              <el-tag v-for="(n, t) in eventStats" :key="t" v-show="t !== 'TOTAL'" size="small" :type="eventColor(t)" :class="['stats-tag', { active: eventFilter.eventType === t }]" @click="handleEventQuickFilter(t)">
                {{ eventTypeLabel(t) }} {{ n }}
              </el-tag>
            </div>
            <el-button size="small" @click="handleEventQuickFilter('PRICE_DROP')">仅看降价</el-button>
            <el-button size="small" @click="handleEventQuickFilter('OFF_SALE')">仅看下架/失效</el-button>
          </div>
        </div>

        <PagedTable
          v-model:page="eventsPage" v-model:pageSize="eventsSize"
          :rows="events" :loading="eventsLoading" :total="eventsTotal"
          :page-sizes="[20, 50, 100]" height="420" empty-text="暂无变动记录"
          @page-change="loadEvents" @size-change="onEventsSize"
        >
          <el-table-column label="时间" width="170">
            <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="类型" width="100">
            <template #default="{ row }">
              <el-tag size="small" :type="eventColor(row.eventType)">{{ eventTypeLabel(row.eventType) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="对象" min-width="180" show-overflow-tooltip>
            <template #default="{ row }">{{ row.targetName || row.targetId }}</template>
          </el-table-column>
          <el-table-column label="变化" width="160">
            <template #default="{ row }">
              <span v-if="row.oldValue || row.newValue">
                <span class="price-orig">{{ row.oldValue ?? "-" }}</span>
                <span style="margin: 0 4px;">→</span>
                <b>{{ row.newValue ?? "-" }}</b>
              </span>
              <span v-else class="cell-dim">-</span>
            </template>
          </el-table-column>
          <el-table-column label="说明" min-width="180" show-overflow-tooltip>
            <template #default="{ row }">
              <span v-if="row.message">{{ row.message }}</span>
              <span v-else class="cell-dim">-</span>
            </template>
          </el-table-column>
          <el-table-column label="已通知" width="80">
            <template #default="{ row }">
              <el-tag v-if="row.notified === 1 || row.notified === true" size="small" type="success">是</el-tag>
              <el-tag v-else size="small" type="info">否</el-tag>
            </template>
          </el-table-column>
        </PagedTable>
      </div>
    </el-card>

    <!-- 添加收藏/关注弹窗 -->
    <el-dialog v-model="showAddDialog" :title="addForm.targetType === 'ITEM' ? '添加收藏' : '添加关注'" width="660px" destroy-on-close>
      <el-form :model="addForm" label-width="80px">
        <el-form-item label="类别">
          <el-radio-group v-model="addForm.targetType" @change="onTypeChange">
            <el-radio-button value="ITEM">商品</el-radio-button>
            <el-radio-button value="USER">用户</el-radio-button>
            <el-radio-button value="SHOP">店铺</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="账号">
          <el-select v-model="addForm.accountId" style="width: 100%;" :disabled="!!selectedAccountId">
            <el-option v-for="a in accounts" :key="a.id" :label="a.accountName" :value="a.id" />
          </el-select>
        </el-form-item>
      </el-form>

      <el-divider>快速输入</el-divider>
      <el-form :model="addForm" label-width="80px">
        <el-form-item label="链接/ID">
          <el-input v-model="quickInput" :placeholder="quickInputPlaceholder" clearable @clear="onQuickInputClear">
            <template #append>
              <el-button :loading="parsing" @click="onQuickInputConfirm">识别</el-button>
            </template>
          </el-input>
          <div class="input-tip">
            粘贴
            <a v-if="addForm.targetType==='ITEM'" href="https://www.goofish.com/" target="_blank">闲鱼商品链接</a>
            <a v-else-if="addForm.targetType==='USER'" href="https://www.goofish.com/" target="_blank">用户主页链接</a>
            <span v-else>店铺链接或ID</span>
            ，或直接在输入框中填写目标ID
          </div>
        </el-form-item>
      </el-form>

      <div v-if="addForm.targetId" class="selected-preview">
        <el-descriptions :column="2" size="small" border>
          <el-descriptions-item label="类型">{{ addForm.targetType === 'ITEM' ? '商品' : addForm.targetType === 'USER' ? '用户' : '店铺' }}</el-descriptions-item>
          <el-descriptions-item label="ID">{{ addForm.targetId }}</el-descriptions-item>
          <el-descriptions-item label="名称" :span="2">
            <el-input v-model="addForm.targetName" placeholder="自动识别失败时可手填" size="small" />
          </el-descriptions-item>
        </el-descriptions>
      </div>

      <template v-if="addForm.targetType === 'ITEM' && !addForm.targetId">
        <el-divider>或 关键词搜索</el-divider>
        <el-form :model="addForm" label-width="80px">
          <el-form-item label="关键词">
            <el-input v-model="searchKeyword" placeholder="搜索商品名称..." clearable @keyup.enter="handleSearch">
              <template #append>
                <el-button :loading="searching" @click="handleSearch">
                  <el-icon><Search /></el-icon>搜索
                </el-button>
              </template>
            </el-input>
          </el-form-item>
        </el-form>

        <div v-if="searchResults.length > 0" class="search-results">
          <div style="font-size: 13px; color: var(--text-3); margin-bottom: 8px;">搜索结果：点击选中</div>
          <el-table :data="searchResults" max-height="280" @row-click="onSelectItem" size="small" stripe>
            <el-table-column label="商品" min-width="300">
              <template #default="{ row }">
                <div class="item-cell">
                  <el-image v-if="row.pic" :src="row.pic" style="width:40px;height:40px;border-radius:8px;flex-shrink:0;" fit="cover" />
                  <span class="item-title">{{ row.title }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="价格" width="100">
              <template #default="{ row }">
                <span style="color: var(--color-danger); font-weight: 600;">¥{{ row.price }}</span>
              </template>
            </el-table-column>
          </el-table>
        </div>

        <div v-else-if="searchKeyword && !searching && searched" class="no-result">
          无搜索结果，换个关键词试试
        </div>
      </template>

      <template #footer>
        <el-button @click="handleCloseAddDialog">取消</el-button>
        <el-button type="primary" :loading="adding" @click="handleAdd">{{ addForm.targetType === 'ITEM' ? '确定收藏' : '确定关注' }}</el-button>
      </template>
    </el-dialog>

    <!-- G2 价格历史曲线 + 期望价设置弹窗 -->
    <el-dialog v-model="showPriceDialog" :title="'价格曲线 - ' + (priceDialogRow?.targetName || '')" width="640px" destroy-on-close>
      <div v-if="priceDialogRow" class="price-dialog-body">
        <el-descriptions :column="3" size="small" border style="margin-bottom: 16px;">
          <el-descriptions-item label="当前价">¥{{ priceDialogRow.currentPrice ?? "-" }}</el-descriptions-item>
          <el-descriptions-item label="上次价">¥{{ priceDialogRow.lastPrice ?? "-" }}</el-descriptions-item>
          <el-descriptions-item label="期望价">
            <el-input-number v-model="priceTargetInput" :min="0" :precision="2" :step="1" size="small" controls-position="right" style="width: 120px;" />
          </el-descriptions-item>
        </el-descriptions>
        <div style="display: flex; gap: 8px; margin-bottom: 12px;">
          <el-button type="primary" size="small" :loading="priceSaving" @click="handleSaveTargetPrice">保存期望价</el-button>
          <el-button size="small" @click="handleClearTargetPrice">清除期望价</el-button>
          <span class="cell-dim" style="font-size: 12px; align-self: center;">降价至 ≤ 期望价时触发「命中期望价」事件并推送通知</span>
        </div>
        <div v-if="priceHistory.length === 0" class="cell-dim" style="text-align: center; padding: 24px;">暂无价格历史记录（价格发生变化后自动记录）</div>
        <div v-else>
          <div class="price-history-chart">
            <svg :viewBox="'0 0 ' + chartW + ' ' + chartH" preserveAspectRatio="none" style="width: 100%; height: 160px;">
              <polyline :points="chartPoints" fill="none" stroke="#e6a23c" stroke-width="2" />
              <circle v-for="(pt, i) in chartCoords" :key="i" :cx="pt.x" :cy="pt.y" r="3" fill="#e6a23c" />
            </svg>
            <div class="chart-axis">
              <span>{{ formatTime(priceHistory[priceHistory.length - 1]?.recordedAt) }}</span>
              <span>{{ formatTime(priceHistory[0]?.recordedAt) }}</span>
            </div>
          </div>
          <el-table :data="priceHistory" size="small" style="margin-top: 12px;" max-height="220">
            <el-table-column label="时间" width="170">
              <template #default="{ row }">{{ formatTime(row.recordedAt) }}</template>
            </el-table-column>
            <el-table-column label="价格" width="110">
              <template #default="{ row }">
                <span style="color: var(--color-danger); font-weight: 600;">¥{{ row.price }}</span>
              </template>
            </el-table-column>
            <el-table-column label="来源" width="90">
              <template #default="{ row }">{{ row.source || "TRACK" }}</template>
            </el-table-column>
          </el-table>
        </div>
      </div>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Star, Refresh, Plus, Search } from '@element-plus/icons-vue'
import PagedTable from '@/components/PagedTable.vue'
import api from '@/api/request'
import {
  listCollects,
  addCollect,
  removeCollect,
  syncCollects,
  searchCollectItems,
  lookupCollectTarget,
  getCollectStats,
  listCollectEvents,
  setCollectTrack,
  batchTrackCollects,
  batchDeleteCollects,
  runCollectTrack,
  refreshCollectFollows,
  setCollectTargetPrice,
  getCollectPriceHistory,
  listCollectGroups,
  setCollectGroup,
  getCollectEventStats
} from '@/api/collect'

const activeTab = ref('items')
const accounts = ref([])
const selectedAccountId = ref(null)

// 各 Tab 首次进入懒加载
const loadedTabs = ref({ items: false, follows: false, tracking: false, events: false })

// ===== items Tab =====
const items = ref([])
const itemsLoading = ref(false)
const itemsTotal = ref(0)
const itemsPage = ref(1)
const itemsSize = ref(20)
const itemFilter = ref({ status: '', trackEnabled: '', keyword: '', groupName: '' })
const itemGroups = ref([])

// ===== G2 期望价 + 价格历史弹窗 =====
const showPriceDialog = ref(false)
const priceDialogRow = ref(null)
const priceTargetInput = ref(null)
const priceHistory = ref([])
const priceSaving = ref(false)

// ===== G5 事件统计 =====
const eventStats = ref({})
const eventStatsDays = ref(7)
const editGroup = ref('')
const selectedItems = ref([])
const batchDeleting = ref(false)
const batchTracking = ref(false)
const syncing = ref(false)

// ===== follows Tab =====
const follows = ref([])
const followsLoading = ref(false)
const followsTotal = ref(0)
const followsPage = ref(1)
const followsSize = ref(20)
const followsLoadingRefresh = ref(false)

// ===== tracking Tab =====
const trackingItems = ref([])
const trackingLoading = ref(false)
const trackingTotal = ref(0)
const trackingPage = ref(1)
const trackingSize = ref(20)
const onlyDrops = ref(false)
const checkingNow = ref(false)

// ===== events Tab =====
const events = ref([])
const eventsLoading = ref(false)
const eventsTotal = ref(0)
const eventsPage = ref(1)
const eventsSize = ref(20)
const eventFilter = ref({ eventType: '' })

// ===== 添加收藏/关注弹窗 =====
const showAddDialog = ref(false)
const adding = ref(false)
const addForm = ref({ targetType: 'ITEM', targetId: '', targetName: '', accountId: null })
const quickInput = ref('')
const parsing = ref(false)
const searchKeyword = ref('')
const searchResults = ref([])
const searching = ref(false)
const searched = ref(false)

const quickInputPlaceholder = computed(() => {
  if (addForm.value.targetType === 'ITEM') return '粘贴商品链接，如 https://www.goofish.com/item?id=xxx'
  if (addForm.value.targetType === 'USER') return '粘贴用户主页链接，如 https://www.goofish.com/user?id=xxx'
  return '粘贴店铺链接或输入店铺ID'
})

// ===== 通用数据加载 =====
function isDropped(row) {
  return row.currentPrice != null && row.lastPrice != null && row.currentPrice < row.lastPrice
}

async function loadItems() {
  if (!selectedAccountId.value) return
  itemsLoading.value = true
  try {
    const params = { accountId: selectedAccountId.value, targetType: 'ITEM', page: itemsPage.value, size: itemsSize.value }
    if (itemFilter.value.status) params.status = itemFilter.value.status
    if (itemFilter.value.trackEnabled !== '') params.trackEnabled = itemFilter.value.trackEnabled
    if (itemFilter.value.keyword) params.keyword = itemFilter.value.keyword
    if (itemFilter.value.groupName) params.groupName = itemFilter.value.groupName
    const res = await listCollects(params)
    if (res.success) {
      items.value = res.data?.records || []
      itemsTotal.value = res.data?.total ?? items.value.length
    } else ElMessage.error(res.message || '加载商品收藏失败')
  } catch (e) {
    ElMessage.error('加载商品收藏失败：' + (e?.response?.data?.message || e.message))
    items.value = []
    itemsTotal.value = 0
  } finally { itemsLoading.value = false }
}

// ===== G4 分组加载 / 设置 =====
async function loadItemGroups() {
  if (!selectedAccountId.value) { itemGroups.value = []; return }
  try {
    const res = await listCollectGroups(selectedAccountId.value)
    if (res.success) itemGroups.value = res.data || []
  } catch (e) {
    console.warn('[collect] loadItemGroups failed', e)
  }
}

async function handleSetGroup(row, groupName) {
  if (!row) return
  try {
    const res = await setCollectGroup(row.id, groupName || null)
    if (res.success) {
      ElMessage.success(groupName ? '已设置分组：' + groupName : '已清除分组')
      row.groupName = groupName || null
      loadItemGroups()
    } else ElMessage.error(res.message || '设置分组失败')
  } catch (e) { ElMessage.error('设置分组失败：' + (e?.response?.data?.message || e.message)) }
}

// ===== G2 期望价 + 价格曲线弹窗 =====
function handleOpenPriceDialog(row) {
  if (!row) return
  priceDialogRow.value = row
  priceTargetInput.value = row.targetPrice != null ? Number(row.targetPrice) : null
  showPriceDialog.value = true
  loadPriceHistory(row)
}

async function loadPriceHistory(row) {
  try {
    const res = await getCollectPriceHistory(row.id, selectedAccountId.value, 100)
    if (res.success) priceHistory.value = res.data || []
  } catch (e) {
    console.warn('[collect] loadPriceHistory failed', e)
    priceHistory.value = []
  }
}

async function handleSaveTargetPrice() {
  if (!priceDialogRow.value) return
  const v = priceTargetInput.value
  priceSaving.value = true
  try {
    const res = await setCollectTargetPrice(priceDialogRow.value.id, v != null ? Number(v) : null)
    if (res.success) {
      ElMessage.success(v != null ? '期望价已保存：¥' + v : '期望价已清除')
      priceDialogRow.value.targetPrice = v != null ? Number(v) : null
    } else ElMessage.error(res.message || '保存期望价失败')
  } catch (e) { ElMessage.error('保存期望价失败：' + (e?.response?.data?.message || e.message)) }
  finally { priceSaving.value = false }
}

async function handleClearTargetPrice() {
  if (!priceDialogRow.value) return
  priceSaving.value = true
  try {
    const res = await setCollectTargetPrice(priceDialogRow.value.id, null)
    if (res.success) {
      ElMessage.success('期望价已清除')
      priceTargetInput.value = null
      priceDialogRow.value.targetPrice = null
    } else ElMessage.error(res.message || '清除期望价失败')
  } catch (e) { ElMessage.error('清除期望价失败：' + (e?.response?.data?.message || e.message)) }
  finally { priceSaving.value = false }
}

function handleToggleTargetPrice(row) {
  if (row.targetPrice != null) {
    ElMessageBox.confirm('确认清除「' + (row.targetName || row.targetId) + '」的期望价？', '清除期望价', { type: 'warning' })
      .then(async () => {
        try {
          const res = await setCollectTargetPrice(row.id, null)
          if (res.success) { row.targetPrice = null; ElMessage.success('期望价已清除') }
          else ElMessage.error(res.message || '操作失败')
        } catch (e) { ElMessage.error('操作失败：' + (e?.response?.data?.message || e.message)) }
      })
      .catch(() => {})
  } else {
    handleOpenPriceDialog(row)
  }
}

// 价格曲线 SVG 坐标（priceHistory 时间升序；图表从左到右为旧→新）
const chartW = 600
const chartH = 140
const chartCoords = computed(() => {
  const data = priceHistory.value
  if (data.length === 0) return []
  const prices = data.map(r => Number(r.price))
  const min = Math.min(...prices)
  const max = Math.max(...prices)
  const span = max - min || 1
  const n = data.length
  return data.map((r, i) => ({
    x: n === 1 ? chartW / 2 : (i / (n - 1)) * chartW,
    y: chartH - ((Number(r.price) - min) / span) * (chartH - 20) - 10,
  }))
})
const chartPoints = computed(() => chartCoords.value.map(p => p.x.toFixed(1) + ',' + p.y.toFixed(1)).join(' '))

// ===== G5 事件统计 =====
async function loadEventStats() {
  if (!selectedAccountId.value) { eventStats.value = {}; return }
  try {
    const res = await getCollectEventStats(selectedAccountId.value, eventStatsDays.value)
    if (res.success) eventStats.value = res.data || {}
  } catch (e) {
    console.warn('[collect] loadEventStats failed', e)
    eventStats.value = {}
  }
}

async function loadFollows() {
  if (!selectedAccountId.value) return
  followsLoading.value = true
  try {
    // USER 与 SHOP 各请求一次，客户端合并 + 排序 + 切页（后端 targetType 只支持单值）
    const base = { accountId: selectedAccountId.value, page: 1, size: followsPage.value * followsSize.value }
    const [userRes, shopRes] = await Promise.all([
      listCollects({ ...base, targetType: 'USER' }),
      listCollects({ ...base, targetType: 'SHOP' }),
    ])
    if (userRes.success && shopRes.success) {
      const merged = [
        ...(userRes.data?.records || []),
        ...(shopRes.data?.records || [])
      ].sort((a, b) => new Date(b.collectedAt) - new Date(a.collectedAt))
      followsTotal.value = (userRes.data?.total || 0) + (shopRes.data?.total || 0)
      const start = (followsPage.value - 1) * followsSize.value
      follows.value = merged.slice(start, start + followsSize.value)
    } else ElMessage.error((userRes.success ? '' : userRes.message) || (shopRes.success ? '' : shopRes.message) || '加载关注列表失败')
  } catch (e) {
    ElMessage.error('加载关注列表失败：' + (e?.response?.data?.message || e.message))
    follows.value = []
    followsTotal.value = 0
  } finally { followsLoading.value = false }
}

async function loadTracking() {
  if (!selectedAccountId.value) return
  trackingLoading.value = true
  try {
    const res = await listCollects({ accountId: selectedAccountId.value, targetType: 'ITEM', trackEnabled: true, page: trackingPage.value, size: trackingSize.value })
    if (res.success) {
      trackingItems.value = res.data?.records || []
      trackingTotal.value = res.data?.total ?? trackingItems.value.length
    } else ElMessage.error(res.message || '加载跟踪列表失败')
  } catch (e) {
    ElMessage.error('加载跟踪列表失败：' + (e?.response?.data?.message || e.message))
    trackingItems.value = []
    trackingTotal.value = 0
  } finally { trackingLoading.value = false }
}

async function loadEvents() {
  if (!selectedAccountId.value) return
  eventsLoading.value = true
  try {
    const params = { accountId: selectedAccountId.value, page: eventsPage.value, size: eventsSize.value }
    if (eventFilter.value.eventType) params.eventType = eventFilter.value.eventType
    const res = await listCollectEvents(params)
    if (res.success) {
      events.value = res.data?.records || []
      eventsTotal.value = res.data?.total ?? events.value.length
    } else ElMessage.error(res.message || '加载变动记录失败')
  } catch (e) {
    ElMessage.error('加载变动记录失败：' + (e?.response?.data?.message || e.message))
    events.value = []
    eventsTotal.value = 0
  } finally { eventsLoading.value = false }
}

function loadTabData(tab) {
  if (tab === 'items') return Promise.all([loadItems(), loadItemGroups()])
  if (tab === 'follows') return loadFollows()
  if (tab === 'tracking') return loadTracking()
  if (tab === 'events') return Promise.all([loadEvents(), loadEventStats()])
  return Promise.resolve()
}

function reloadLoadedTabs() {
  return Promise.all(['items', 'follows', 'tracking', 'events'].filter(t => loadedTabs.value[t]).map(loadTabData))
}

function onItemsSize() { itemsPage.value = 1; loadItems() }
function onFollowsSize() { followsPage.value = 1; loadFollows() }
function onTrackingSize() { trackingPage.value = 1; loadTracking() }
function onEventsSize() { eventsPage.value = 1; loadEvents() }

async function onTabChange(name) {
  if (!selectedAccountId.value) return
  if (!loadedTabs.value[name]) {
    loadedTabs.value[name] = true
    await loadTabData(name)
  }
}

function resetAllTabs() {
  loadedTabs.value = { items: false, follows: false, tracking: false, events: false }
  items.value = []; itemsTotal.value = 0; itemsPage.value = 1
  follows.value = []; followsTotal.value = 0; followsPage.value = 1
  trackingItems.value = []; trackingTotal.value = 0; trackingPage.value = 1
  events.value = []; eventsTotal.value = 0; eventsPage.value = 1
  selectedItems.value = []
  itemFilter.value = { status: '', trackEnabled: '', keyword: '', groupName: '' }
  eventFilter.value = { eventType: '' }
  itemGroups.value = []
  eventStats.value = {}
  onTabChange(activeTab.value)
}

// ===== 账号 =====
async function loadAccounts() {
  try {
    const res = await api.get('/accounts')
    if (res.success) {
      accounts.value = res.data || []
      if (accounts.value.length > 0 && !selectedAccountId.value) {
        selectedAccountId.value = accounts.value[0].id
        addForm.value.accountId = accounts.value[0].id
        await onTabChange(activeTab.value)
      }
    }
  } catch (e) { /* 账号列表加载失败不影响页面结构 */ }
}

async function onAccountChange() {
  addForm.value.accountId = selectedAccountId.value
  resetAllTabs()
}

// ===== items 操作 =====
function handleSearchItems() {
  itemsPage.value = 1
  loadItems()
}

function handleBatchDelete() {
  if (!selectedItems.value.length) { ElMessage.warning('请先勾选要删除的收藏'); return }
  ElMessageBox.confirm(`确认删除选中的 ${selectedItems.value.length} 条收藏？`, '批量删除', { type: 'warning' }).then(async () => {
    batchDeleting.value = true
    try {
      const res = await batchDeleteCollects(selectedItems.value.map(r => r.id))
      if (res.success) {
        ElMessage.success(`已删除 ${res.data ?? selectedItems.value.length} 条`)
        selectedItems.value = []
        await loadItems()
        await reloadLoadedTabs()
      } else ElMessage.error(res.message || '批量删除失败')
    } catch (e) { ElMessage.error('批量删除失败') }
    finally { batchDeleting.value = false }
  }).catch(() => {})
}

async function handleBatchTrack(enabled) {
  if (!selectedItems.value.length) { ElMessage.warning('请先勾选商品'); return }
  batchTracking.value = true
  try {
    const res = await batchTrackCollects(selectedItems.value.map(r => r.id), enabled)
    if (res.success) {
      ElMessage.success(`已${enabled ? '开启' : '关闭'} ${res.data ?? selectedItems.value.length} 条跟踪`)
      await reloadLoadedTabs()
    } else ElMessage.error(res.message || '批量操作失败')
  } catch (e) { ElMessage.error('批量操作失败') }
  finally { batchTracking.value = false }
}

async function handleToggleTrack(row, v) {
  try {
    const res = await setCollectTrack(row.id, v)
    if (res.success) {
      row.trackEnabled = v
      ElMessage.success(v ? '已开启跟踪' : '已关闭跟踪')
      await reloadLoadedTabs()
    } else {
      ElMessage.error(res.message || '操作失败')
    }
  } catch (e) { ElMessage.error('操作失败') }
}

async function handleRemove(row) {
  try {
    await ElMessageBox.confirm(`确定要移除「${row.targetName || row.targetId}」？`, '确认移除', { type: 'warning' })
  } catch { return }
  try {
    const res = await removeCollect(row.id)
    if (res.success) {
      ElMessage.success('已移除')
      await reloadLoadedTabs()
    } else ElMessage.error(res.message || '移除失败')
  } catch (e) { ElMessage.error('移除失败') }
}

async function handleSync() {
  if (!selectedAccountId.value) return
  syncing.value = true
  try {
    const res = await syncCollects(selectedAccountId.value)
    if (res.success) {
      ElMessage.success(res.data > 0 ? `同步完成，新增 ${res.data} 条` : '同步完成，无新增')
      await reloadLoadedTabs()
    } else ElMessage.error(res.message || '同步失败')
  } catch (e) { ElMessage.error('同步失败') }
  finally { syncing.value = false }
}

// ===== G1 本地校验（逐条 getFollowStatus 交叉校验，复用后端 /follow/refresh）=====
async function handleValidateFollow(row) {
  if (!row) return
  try {
    const res = await refreshCollectFollows(selectedAccountId.value)
    if (res.success) {
      ElMessage.success('已校验「' + (row.targetName || row.targetId) + '」（共刷新 ' + (res.data ?? 0) + ' 条关注状态）')
      await reloadLoadedTabs()
    } else ElMessage.error(res.message || '校验失败')
  } catch (e) { ElMessage.error('校验失败：' + ((e && e.response && e.response.data && e.response.data.message) || (e && e.message))) }
}

async function handleLocalValidate() {
  if (!follows.value.length) { ElMessage.warning('暂无关注记录可校验'); return }
  followsLoadingRefresh.value = true
  try {
    const res = await refreshCollectFollows(selectedAccountId.value)
    if (res.success) {
      ElMessage.success('本地校验完成，共校验 ' + (res.data ?? 0) + ' 条关注目标（含 G3 卖家上新检测）')
      await reloadLoadedTabs()
    } else ElMessage.error(res.message || '校验失败')
  } catch (e) { ElMessage.error('校验失败：' + ((e && e.response && e.response.data && e.response.data.message) || (e && e.message))) }
  finally { followsLoadingRefresh.value = false }
}
// ===== follows 操作 =====
async function handleRemoveFollow(row) {
  try {
    await ElMessageBox.confirm(`确定取消关注「${row.targetName || row.targetId}」？`, '确认取消关注', { type: 'warning' })
  } catch { return }
  try {
    const res = await removeCollect(row.id)
    if (res.success) {
      ElMessage.success('已取消关注')
      await reloadLoadedTabs()
    } else ElMessage.error(res.message || '取消关注失败')
  } catch (e) { ElMessage.error('取消关注失败') }
}

async function handleRefreshFollows() {
  if (!selectedAccountId.value) return
  followsLoadingRefresh.value = true
  try {
    const res = await refreshCollectFollows(selectedAccountId.value)
    if (res.success) {
      ElMessage.success(`已刷新 ${res.data ?? 0} 条关注状态`)
      await reloadLoadedTabs()
    } else ElMessage.error(res.message || '刷新失败')
  } catch (e) { ElMessage.error('刷新失败') }
  finally { followsLoadingRefresh.value = false }
}

function handleOpenFollowDialog() {
  addForm.value = { targetType: 'USER', targetId: '', targetName: '', accountId: selectedAccountId.value }
  quickInput.value = ''
  searchKeyword.value = ''
  searchResults.value = []
  searched.value = false
  showAddDialog.value = true
}

// ===== tracking 操作 =====
async function handleRunCheck() {
  if (!selectedAccountId.value) return
  checkingNow.value = true
  try {
    const res = await runCollectTrack(selectedAccountId.value)
    if (res.success) {
      const d = res.data || {}
      ElMessage.success(`检查完成：共 ${d.checked ?? 0} 条，降价 ${d.priceDrops ?? 0} 条，下架/失效 ${d.offSales ?? 0} 条，已通知 ${d.notified ?? 0} 条`)
      await reloadLoadedTabs()
    } else ElMessage.error(res.message || '检查失败')
  } catch (e) { ElMessage.error('检查失败') }
  finally { checkingNow.value = false }
}

function handleRefreshTracking() {
  loadTracking()
}

// ===== events 操作 =====
function handleSearchEvents() {
  eventsPage.value = 1
  loadEvents()
}

function handleEventQuickFilter(type) {
  eventFilter.value.eventType = eventFilter.value.eventType === type ? '' : type
  eventsPage.value = 1
  loadEvents()
}

// ===== 添加弹窗 =====
function handleOpenAddDialog() {
  addForm.value = { targetType: 'ITEM', targetId: '', targetName: '', accountId: selectedAccountId.value }
  quickInput.value = ''
  searchKeyword.value = ''
  searchResults.value = []
  searched.value = false
  showAddDialog.value = true
}

function handleCloseAddDialog() {
  showAddDialog.value = false
  quickInput.value = ''
  searchKeyword.value = ''
  searchResults.value = []
  searched.value = false
}

function onTypeChange() {
  addForm.value.targetId = ''
  addForm.value.targetName = ''
  quickInput.value = ''
  searchResults.value = []
  searchKeyword.value = ''
}

function onQuickInputClear() {
  addForm.value.targetId = ''
  addForm.value.targetName = ''
  quickInput.value = ''
}

function parseXianyuUrl(input) {
  if (!input) return null
  input = input.trim()
  if (/^\d+$/.test(input)) return input
  try {
    const url = new URL(input)
    const id = url.searchParams.get('id')
    if (id) return id
    const pathMatch = url.pathname.match(/\/(item|user|shop)\/(\d+)/)
    if (pathMatch) return pathMatch[1]
  } catch (e) {
    const numMatch = input.match(/(\d{6,})/)
    if (numMatch) return numMatch[1]
  }
  return null
}

async function onQuickInputConfirm() {
  if (!quickInput.value.trim()) { ElMessage.warning('请输入链接或目标ID'); return }
  if (!addForm.value.accountId) { ElMessage.warning('请先选择账号'); return }
  const targetId = parseXianyuUrl(quickInput.value)
  if (!targetId) { ElMessage.warning('无法识别目标ID，请检查输入'); return }
  parsing.value = true
  try {
    const res = await lookupCollectTarget(addForm.value.accountId, addForm.value.targetType, targetId)
    if (res.success) {
      addForm.value.targetId = res.data.targetId
      addForm.value.targetName = res.data.targetName || ''
      ElMessage.success('识别成功')
    } else {
      addForm.value.targetId = targetId
      addForm.value.targetName = ''
      ElMessage.warning(res.message || '自动查询名称失败，可手填名称后继续')
    }
  } catch (e) {
    addForm.value.targetId = targetId
    addForm.value.targetName = ''
    ElMessage.warning('自动查询名称失败，可手填名称后继续')
  } finally { parsing.value = false }
}

async function handleSearch() {
  if (!searchKeyword.value.trim()) { ElMessage.warning('请输入搜索关键词'); return }
  if (!addForm.value.accountId) { ElMessage.warning('请先选择账号'); return }
  searching.value = true
  searched.value = true
  try {
    const res = await searchCollectItems(addForm.value.accountId, searchKeyword.value.trim())
    if (res.success) {
      searchResults.value = res.data || []
      if (!searchResults.value.length) ElMessage.info('无搜索结果，可尝试更换关键词')
    } else {
      ElMessage.error(res.message || '搜索失败')
      searchResults.value = []
    }
  } catch (e) { searchResults.value = [] }
  finally { searching.value = false }
}

function onSelectItem(row) {
  addForm.value.targetId = row.itemId
  addForm.value.targetName = row.title
  ElMessage.success(`已选中：${row.title}`)
}

async function handleAdd() {
  if (!addForm.value.targetId) { ElMessage.warning('请填写或搜索选择目标ID'); return }
  if (!addForm.value.accountId) { ElMessage.warning('请选择账号'); return }
  adding.value = true
  try {
    const res = await addCollect({
      accountId: addForm.value.accountId,
      targetType: addForm.value.targetType,
      targetId: addForm.value.targetId,
      targetName: addForm.value.targetName
    })
    if (res.success) {
      ElMessage.success(addForm.value.targetType === 'ITEM' ? '已添加并同步到闲鱼' : '已添加')
      handleCloseAddDialog()
      await reloadLoadedTabs()
    } else ElMessage.error(res.message || '添加失败')
  } catch (e) { ElMessage.error('添加失败') }
  finally { adding.value = false }
}

// ===== 展示辅助 =====
function openItem(row) {
  const url = row.detailUrl || `https://www.goofish.com/item?id=${row.targetId}`
  window.open(url, '_blank')
}

function statusLabel(s) {
  return { ON_SALE: '在售', OFF_SALE: '已下架', SOLD: '已售出', DELETED: '已删除', UNKNOWN: '未知' }[s] || s || '未知'
}
function statusColor(s) {
  return { ON_SALE: 'success', OFF_SALE: 'danger', SOLD: 'warning', DELETED: 'info', UNKNOWN: 'info' }[s] || 'info'
}
function followLabel(s) {
  return { FOLLOWING: '已关注', MUTUAL: '互相关注', NOT_FOLLOWING: '未关注', UNKNOWN: '未知' }[s] || s || '未知'
}
function followColor(s) {
  return { FOLLOWING: 'success', MUTUAL: 'primary', NOT_FOLLOWING: 'warning', UNKNOWN: 'info' }[s] || 'info'
}
function eventTypeLabel(t) {
  return { PRICE_DROP: '降价', PRICE_RISE: '涨价', PRICE_HIT_TARGET: '命中期望价', OFF_SALE: '下架', BACK_ON_SALE: '恢复在售', SOLD: '售出', DELETED: '失效', FOLLOW_CHANGED: '关注变化', FOLLOW_NEW_ITEM: '卖家上新' }[t] || t
}
function eventColor(t) {
  return { PRICE_DROP: 'danger', PRICE_RISE: 'warning', PRICE_HIT_TARGET: 'success', OFF_SALE: 'danger', BACK_ON_SALE: 'success', SOLD: 'warning', DELETED: 'info', FOLLOW_CHANGED: 'primary', FOLLOW_NEW_ITEM: 'success' }[t] || 'info'
}

function priceDropInfo(row) {
  if (row.currentPrice == null || row.lastPrice == null || row.currentPrice >= row.lastPrice) return null
  const diff = row.lastPrice - row.currentPrice
  const percent = ((diff / row.lastPrice) * 100).toFixed(1)
  return { diff, percent }
}

function formatPrice(v) {
  if (v == null || v === '') return '-'
  return `¥${v}`
}

function formatTime(t) {
  if (!t) return ''
  try { return new Date(t).toLocaleString('zh-CN') } catch { return t }
}

function getFollowers(meta) {
  if (!meta) return null
  try {
    const m = typeof meta === 'string' ? JSON.parse(meta) : meta
    return m?.followers != null ? m.followers : m?.followerCount ?? null
  } catch { return null }
}

// 统计入口：卡片头右侧或后续扩展用
async function loadStats() {
  if (!selectedAccountId.value) return null
  const res = await getCollectStats(selectedAccountId.value)
  return res.success ? res.data : null
}

onMounted(loadAccounts)
</script>

<style scoped>
.filter-bar :deep(.el-form-item) { margin-bottom: 0; }

/* 单元格弱色文本 */
.cell-dim { color: var(--text-3); }

/* 商品链接 */
.item-link {
  color: var(--brand-2);
  cursor: pointer;
  text-decoration: none;
  &:hover { text-decoration: underline; }
}

/* 划线价 */
.price-orig { color: var(--text-3); text-decoration: line-through; }

/* 降幅（红色） */
.price-drop { color: var(--color-danger); }

/* 搜索结果 */
.search-results {
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  overflow: hidden;
  margin-bottom: 12px;
}
.search-results :deep(.el-table__row) { cursor: pointer; }
.search-results :deep(.el-table__row:hover) { background-color: #f8f7ff !important; }

.item-cell { display: flex; align-items: center; gap: 10px; }
.item-title { flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 13px; }

.no-result { text-align: center; color: var(--text-3); padding: 24px 0; font-size: 13px; }

.selected-preview {
  margin-top: 12px;
  padding: 12px;
  background-color: var(--el-color-primary-light-9);
  border-radius: var(--radius-md);
  border: 1px solid var(--border);
}

.input-tip { font-size: 12px; color: var(--text-3); margin-top: 4px; line-height: 1.5; }
.input-tip a { color: var(--brand-2); text-decoration: none; }
.input-tip a:hover { text-decoration: underline; }
</style>
