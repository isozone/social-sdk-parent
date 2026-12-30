<template>
  <div class="page-root">
    <el-tabs v-model="activeTab" type="border-card" class="ship-tabs">
      <el-tab-pane label="全局配置" name="config" lazy>
        <GlobalConfig />
      </el-tab-pane>
      <el-tab-pane label="商品发货配置" name="product" lazy>
        <ProductShip />
      </el-tab-pane>
      <el-tab-pane label="卡密池" name="card" lazy>
        <CardPool />
      </el-tab-pane>
      <el-tab-pane label="网盘文件" name="file" lazy>
        <StorageFiles />
      </el-tab-pane>
      <el-tab-pane label="发货任务" name="task" lazy>
        <ShipTasks />
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import GlobalConfig from './tabs/GlobalConfig.vue'
import ProductShip from './tabs/ProductShip.vue'
import CardPool from './tabs/CardPool.vue'
import StorageFiles from './tabs/StorageFiles.vue'
import ShipTasks from './tabs/ShipTasks.vue'

const activeTab = ref('config')
</script>

<!--
  原 Index.vue 单文件 777 行，5 个 Tab 的模板、状态、弹窗、样式全部堆在一起。
  现按 Tab 拆为独立自包含组件：各自持有取数、分页与弹窗状态，进入 Tab 才加载（lazy），
  共享文案与格式化统一放 shared/format.js，避免各 Tab 重复实现。
-->

<style scoped>
.ship-tabs {
  padding: 0;
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
.ship-tabs :deep(.el-tabs__content) {
  flex: 1;
  min-height: 0;
}
.ship-tabs :deep(.el-tab-pane) {
  height: 100%;
  overflow-y: auto;
}
</style>
