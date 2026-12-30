<template>
  <div class="rp">
    <el-empty v-if="!result" :description="idleText" :image-size="70" />
    <template v-else>
      <div class="rp-summary" :class="result.ok ? 'is-ok' : 'is-warn'">
        <div class="rp-main">{{ result.headline }}</div>
        <div v-if="result.scope" class="rp-sub">{{ result.scope }}</div>
      </div>

      <el-descriptions v-if="result.detailRows && result.detailRows.length" :column="2" border size="small">
        <el-descriptions-item v-for="d in result.detailRows" :key="d.k" :label="d.k">{{ d.v }}</el-description-item>
      </el-descriptions>

      <ul v-if="result.items && result.items.length" class="rp-list">
        <li v-for="(it, i) in result.items" :key="i">{{ it }}</li>
      </ul>

      <el-collapse v-if="result.raw" style="margin-top:12px;">
        <el-collapse-item title="原始响应 JSON" name="raw">
          <pre class="rp-json">{{ stringify(result.raw) }}</pre>
        </el-collapse-item>
      </el-collapse>
    </template>
  </div>
</template>

<script setup>
/**
 * 结构化结果面板：摘要 + 明细 + 可折叠原始 JSON。
 * 用途：替代各页面直接 JSON.stringify 甩给用户的做法
 * （products / notify / reviews 均存在此问题）。
 */
const props = defineProps({
  result: { type: Object, default: null },
  idleText: { type: String, default: '执行后结果会显示在这里' }
})

function stringify(o) {
  try { return JSON.stringify(o, null, 2) } catch { return String(o) }
}
</script>

<style scoped>
.rp-summary {
  border: 1px solid var(--border); background: var(--bg-soft);
  border-radius: 10px; padding: 14px 16px; margin-bottom: 12px;
}
.rp-summary.is-ok { border-color: rgba(103,194,58,.35); }
.rp-summary.is-warn { border-color: rgba(230,162,60,.4); }
.rp-main { font-size: 16px; font-weight: 600; color: var(--text-1); }
.rp-sub { font-size: 12px; color: var(--text-3); margin-top: 4px; }
.rp-list { margin: 10px 0 0; padding-left: 18px; color: var(--text-2); font-size: 13px; }
.rp-json {
  background: var(--bg-soft); padding: 14px; border-radius: 8px;
  max-height: 320px; overflow: auto; font-size: 12px; line-height: 1.5;
}
</style>
