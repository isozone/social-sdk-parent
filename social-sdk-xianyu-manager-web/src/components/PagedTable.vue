<template>
  <div class="pt-wrap">
    <el-table
      v-loading="loading"
      :data="rows"
      :height="height"
      :max-height="maxHeight"
      stripe
      v-bind="$attrs"
      class="pt-table"
    >
      <slot />
      <template #empty>
        <el-empty :description="emptyText" :image-size="60" />
      </template>
    </el-table>

    <div v-if="showPager" class="pt-pager">
      <el-pagination
        :current-page="page"
        :page-size="pageSize"
        :total="total"
        :page-sizes="pageSizes"
        layout="total, sizes, prev, pager, next, jumper"
        @update:current-page="v => $emit('update:page', v)"
        @update:page-size="v => $emit('update:pageSize', v)"
        @current-change="v => $emit('page-change', v)"
        @size-change="() => $emit('size-change')"
      />
    </div>
  </div>
</template>

<script setup>
/**
 * 统一列表表格：内置 loading、空态、分页条。
 * 用途：解决 20 个页面「有表格但缺分页 / 缺空态」的共性缺陷，
 * 页面只需声明列与取数，不再各写一份分页样板。
 */
defineProps({
  rows: { type: Array, default: () => [] },
  loading: { type: Boolean, default: false },
  total: { type: Number, default: 0 },
  page: { type: Number, default: 1 },
  pageSize: { type: Number, default: 20 },
  pageSizes: { type: Array, default: () => [20, 50, 100] },
  showPager: { type: Boolean, default: true },
  emptyText: { type: String, default: '暂无数据' },
  height: { type: [String, Number], default: undefined },
  maxHeight: { type: [String, Number], default: undefined }
})
defineEmits(['update:page', 'update:pageSize', 'page-change', 'size-change'])
</script>

<style scoped>
.pt-wrap { display: flex; flex-direction: column; gap: 12px; }
.pt-pager { display: flex; justify-content: flex-end; }
</style>
