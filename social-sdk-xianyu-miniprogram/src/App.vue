<script setup lang="ts">
import { onLaunch, onShow, onHide } from '@dcloudio/uni-app'
import { useAuthStore } from '@/store/modules/auth'

onLaunch(() => {})

onShow(() => {
  const auth = useAuthStore()
  if (auth.token && !auth.isRefreshing) {
    auth.fetchProfile().catch(() => {})
  }
})

onHide(() => {})
</script>

<style lang="scss">
/* ========== Light · Stripe-inspired base ========== */
page {
  background-color: $canvas-soft;
  font-family: -apple-system, BlinkMacSystemFont, "PingFang SC", "Helvetica Neue", "Segoe UI", Roboto, sans-serif;
  font-size: 28rpx;
  color: $ink;
  box-sizing: border-box;
  min-height: 100vh;
  -webkit-font-smoothing: antialiased;
}

view, text, button, image, input, scroll-view, swiper, swiper-item, navigator, picker, picker-view, form, label, canvas, camera, cover-image, cover-view, icon, map, progress, rich-text, slider, switch, video, web-view {
  box-sizing: border-box;
  margin: 0;
  padding: 0;
}

.safe-bottom { padding-bottom: env(safe-area-inset-bottom); }
button::after { border: none; }
button { background: transparent; border-radius: 0; }

.link { color: $primary; text-decoration: none; }

/* ========== Layout ========== */
.pg {
  min-height: 100vh;
  padding: $s-lg;
  padding-bottom: calc($s-lg + env(safe-area-inset-bottom));
  background: $canvas-soft;
}

.pg-header {
  position: sticky; top: 0; z-index: 20;
  display: flex; align-items: center; gap: $s-sm;
  padding: $s-lg $s-lg $s-md;
  background: $canvas;
  border-bottom: 1rpx solid $hairline;
}
.pg-header .ph-title { font-size: 36rpx; font-weight: 700; color: $ink; letter-spacing: -0.4rpx; }
.pg-header .ph-sub { font-size: 22rpx; color: $ink-3; margin-top: 4rpx; }
.pg-header .ph-spacer { flex: 1; }
.pg-body { padding: $s-lg; }

/* ========== Card ========== */
.card-g {
  background: $canvas;
  border: 1rpx solid $hairline;
  border-radius: $r-lg;
  padding: $s-lg;
  margin-bottom: $s-md;
  box-shadow: $shadow-sm;
}

.sec {
  display: flex; align-items: center; justify-content: space-between;
  margin: $s-lg 0 $s-sm;
}
.sec:first-child { margin-top: 0; }
.sec-title { font-size: 26rpx; font-weight: 600; color: $ink-3; letter-spacing: 0.4rpx; }
.sec-action { font-size: 24rpx; color: $primary; }
.divider { height: 1rpx; background: $hairline; margin: $s-md 0; }

/* ========== Typography helpers ========== */
.t-title { font-size: 32rpx; font-weight: 600; color: $ink; }
.t-body { font-size: 28rpx; color: $ink; }
.t-sub { font-size: 24rpx; color: $ink-3; }
.t-ghost { font-size: 22rpx; color: $ink-4; }
.num { font-variant-numeric: tabular-nums; }

/* ========== Pill tag ========== */
.pill {
  display: inline-flex; align-items: center; gap: 6rpx;
  font-size: 22rpx; line-height: 1.2; padding: 6rpx 16rpx;
  border-radius: $r-pill;
  background: $primary-tint; color: $primary-deep;
  border: 1rpx solid transparent;
  white-space: nowrap;
}
.pill-success { background: $success-tint; color: $success; }
.pill-warning { background: $warning-tint; color: $warning; }
.pill-danger  { background: $danger-tint;  color: $danger; }
.pill-muted   { background: $canvas-soft; color: $ink-3; border-color: $hairline; }

/* ========== Buttons ========== */
.btn-primary {
  width: 100%; text-align: center;
  background: $primary; color: $on-primary;
  font-size: 28rpx; font-weight: 600;
  border-radius: $r-pill; padding: 24rpx;
  box-shadow: $shadow-primary;
}
.btn-primary:active { background: $primary-deep; }
.btn-secondary {
  width: 100%; text-align: center;
  background: $canvas; color: $primary;
  font-size: 28rpx; font-weight: 600;
  border-radius: $r-pill; padding: 22rpx;
  border: 1rpx solid $hairline-2;
}
.btn-secondary:active { background: $primary-tint; }
.btn-ghost {
  display: inline-flex; align-items: center; justify-content: center;
  padding: 12rpx 24rpx; border-radius: $r-pill;
  font-size: 24rpx; color: $ink-2; background: $canvas;
  border: 1rpx solid $hairline;
}
.btn-ghost:active { background: $primary-tint; border-color: $primary-tint-2; }

/* ========== Inputs ========== */
.field { margin-bottom: $s-md; }
.field-label { display: block; font-size: 24rpx; color: $ink-3; margin-bottom: 8rpx; }
.field-input, .inp {
  width: 100%; height: 84rpx; padding: 0 24rpx;
  background: $canvas; border: 1rpx solid $hairline-input;
  border-radius: $r-md; font-size: 28rpx; color: $ink;
}
.inp:focus, .field-input:focus { border-color: $primary; }

/* ========== Empty / Hint ========== */
.empty {
  display: flex; flex-direction: column; align-items: center;
  padding: 80rpx 20rpx; color: $ink-3; text-align: center;
}
.empty-ico { font-size: 72rpx; margin-bottom: 16rpx; opacity: .75; }
.empty-txt { font-size: 26rpx; color: $ink-3; }
.hint { text-align: center; padding: 40rpx 0; font-size: 24rpx; color: $ink-4; }
</style>