<template>
  <div class="legal-page">
    <div class="bg-glow"></div>

    <div class="legal-card">
      <header class="legal-header">
        <div class="legal-brand">
          <span class="brand-mark">AI</span>
          <span class="brand-name">AI鱼多宝</span>
        </div>
        <router-link to="/login" class="back-link">
          <el-icon><ArrowLeft /></el-icon> 返回登录
        </router-link>
      </header>

      <div class="legal-body">
        <h1 class="legal-title">{{ title }}</h1>
        <p class="legal-updated">最后更新：{{ updatedAt }}</p>
        <article class="legal-content">
          <slot />
        </article>
      </div>
    </div>
  </div>
</template>

<script setup>
defineProps({
  title: { type: String, required: true },
  updatedAt: { type: String, default: '' }
})
</script>

<style scoped>
.legal-page {
  position: relative;
  min-height: 100vh;
  padding: 40px 16px;
  display: flex;
  justify-content: center;
  align-items: flex-start;
  background: var(--bg-canvas);
  overflow: hidden;
  font-family: -apple-system, "PingFang SC", "Segoe UI", "Microsoft YaHei", sans-serif;
}
.bg-glow {
  position: absolute;
  top: -200px;
  left: 50%;
  transform: translateX(-50%);
  width: 720px;
  height: 420px;
  border-radius: 50%;
  background: rgba(0, 82, 217, 0.10);
  filter: blur(100px);
  pointer-events: none;
}

.legal-card {
  position: relative;
  z-index: 2;
  width: 100%;
  max-width: 880px;
  border-radius: 10px;
  background: #ffffff;
  border: 1px solid var(--border-hairline);
  box-shadow: 0 8px 32px rgba(29, 33, 41, 0.08);
  overflow: hidden;
}

.legal-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16px 28px;
  border-bottom: 1px solid var(--border-hairline);
  background: #ffffff;
}
.legal-brand { display: flex; align-items: center; gap: 10px; }
.brand-mark {
  width: 30px; height: 30px;
  border-radius: 7px;
  background: linear-gradient(135deg, #0052d9, #3f7ce8);
  color: #fff;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.5px;
  display: flex; align-items: center; justify-content: center;
}
.brand-name {
  font-size: 16px;
  font-weight: 600;
  letter-spacing: 0.5px;
  color: var(--text-1);
}
.back-link {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--brand);
  font-size: 13px;
  text-decoration: none;
  transition: color 0.2s;
}
.back-link:hover { color: var(--brand-hover); }

.legal-body {
  max-height: calc(100vh - 160px);
  overflow-y: auto;
  padding: 32px 40px 44px;
}
.legal-title {
  color: var(--text-1);
  font-size: 24px;
  font-weight: 700;
  letter-spacing: -0.3px;
}
.legal-updated {
  color: var(--text-3);
  font-size: 13px;
  margin: 8px 0 24px;
}
.legal-content { color: var(--text-2); line-height: 1.85; font-size: 14px; }
.legal-content :deep(h2) {
  color: var(--text-1);
  font-size: 16px;
  font-weight: 600;
  margin: 26px 0 10px;
  padding-left: 10px;
  border-left: 3px solid var(--brand);
}
.legal-content :deep(p) { margin: 0 0 12px; }
.legal-content :deep(ul) { margin: 0 0 14px; padding-left: 22px; }
.legal-content :deep(li) { margin-bottom: 6px; }
.legal-content :deep(strong) { color: var(--text-1); }
.legal-content :deep(a) { color: var(--brand); }

@media (max-width: 640px) {
  .legal-body { padding: 24px 20px 32px; }
}
</style>
