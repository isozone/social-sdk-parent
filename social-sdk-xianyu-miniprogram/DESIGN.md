# DESIGN.md — AI 鱼多宝小程序（Light / Stripe-inspired）

参考自 awesome-design-md 的 Stripe 设计语言：深色 navy 墨水 + 电光 indigo 主色 + 近白 surface + hairline 分隔线 + 圆角 pill 按钮。克制、高密度、专业。

## 1. Colors（uni.scss 中的 $ 变量，全项目必须使用，不要 hardcode）

### 品牌与语义
| Token | 值 | 用途 |
|---|---|---|
| $primary | #533afd | 主 CTA、选中态、链接、tab active |
| $primary-deep | #4434d4 | 按压/深色强调 |
| $primary-soft | #665efd | 次级 indigo |
| $primary-tint | #f1efff | 浅 indigo 底（tag、icon 底、hover） |
| $primary-tint-2 | #e4e1ff | 稍深 indigo 底（选中行、focus） |
| $success | #0e9f6e | 成功/在线/绿 |
| $success-tint | #e6f7f1 | 成功浅底 |
| $warning | #b45309 | 提醒（amber 深） |
| $warning-tint | #fef3e2 | 提醒浅底 |
| $danger | #d6335c | 危险/下架/红 |
| $danger-tint | #fdeef2 | 危险浅底 |
| $info | #533afd | 提示 |

### 文本（ink）
| Token | 值 | 用途 |
|---|---|---|
| $ink | #0d253d | 主文字、标题 |
| $ink-2 | #273951 | 次级文字、副标题 |
| $ink-3 | #64748d | 说明文字、占位 |
| $ink-4 | #98a6ba | 极弱文字、禁用 |
| $on-primary | #ffffff | 主色底上的文字 |

### 背景（surface）
| Token | 值 | 用途 |
|---|---|---|
| $canvas | #ffffff | 卡片底、弹窗底、输入框底 |
| $canvas-soft | #f6f9fc | 页面底、section 底 |
| $canvas-warm | #fbfaf7 | 暖底（VIP/特色区） |
| $hairline | #e3e8ee | 卡片描边、分隔线 |
| $hairline-2 | #cfd7e3 | 强描边 |
| $hairline-input | #a8c3de | 输入框描边 |

## 2. Radius
`$r-xs:8rpx $r-sm:12rpx $r-md:16rpx $r-lg:24rpx $r-xl:32rpx $r-pill:999rpx`
卡片默认 lg(24)，按钮/sm pill(999)，icon 底 sm-md(12-16)。

## 3. Spacing
`$s-xxs:4 $s-xs:8 $s-sm:12 $s-md:16 $s-lg:24 $s-xl:32 $s-xxl:48 rpx`；页面 padding 统一 lg(24)，卡片内 lg。

## 4. Shadow
- `$shadow-sm: 0 1rpx 3rpx rgba(13,37,61,.05)` 卡片
- `$shadow-md: 0 8rpx 24rpx rgba(13,37,61,.08)` 弹窗/浮层
- `$shadow-primary: 0 8rpx 24rpx rgba(83,58,253,.28)` 主 CTA 按钮

## 5. Typography
- 标题 30-36rpx weight 600 色 $ink；大数字 48rpx weight 700
- 正文 28rpx weight 400 $ink；辅助 24rpx $ink-3；极小 22rpx $ink-4
- 数字用 `font-variant-numeric: tabular-nums`

## 6. 组件规则
1. **按钮**：主按钮 pill 全宽 indigo solid 白字（`.btn-primary`），次按钮白底 indigo 字 hairline 描边，危险按钮 danger solid。
2. **卡片**：白底 + hairline 描边 + `$r-lg` + `$shadow-sm`，不叠加多色渐变。KPI/分组 icon 底用浅色 tint（$primary-tint / $success-tint / $warning-tint / $danger-tint）。
3. **标签/状态**：pill 形，浅底 tint + 深色文字（如 在线 = $success-tint 底 + $success 字）；不用高饱和渐变。
4. **导航/顶栏**：白底 + 底部 hairline，不使用 indigo 渐变满幅。仅「首页 hero」可保留一条 indigo→violet 渐变带作为唯一氛围区（高度不超过 1/3 屏）。
5. **输入框**：白底 + $hairline-input 描边 + $r-md，focus 时描边变 $primary。
6. **图标底**：圆角方形 $r-md 浅色 tint 底 + 图标主色文字/emoji，避免高饱和渐变。

## 7. 禁忌
- 禁止大面积紫/靛渐变背景（首页 hero 一条除外）
- 禁止 dark navy 背景残留
- 禁止 #1f2937/#111827 作为背景
- 禁止 emoji 图标底色用高饱和渐变，改用浅色 tint
- 禁止直接写死颜色，必须用 uni.scss 的 $ 变量

## 8. 页面结构模板
- 每个页面：`<view class="pg">` 外层（$canvas-soft 底）
- 固定顶栏 `.pg-header`（白底 hairline 底边，sticky）
- 内容区 `.pg-body` padding $s-lg
- 分组标题 `.sec` 用 24rpx $ink-3 小号字 + 可选右侧操作
- 列表卡片 `.card`
- 空态 `.empty`

## 9. 移动端信息密度规则
- 一行最多 2 个 KPI 卡
- 卡片内 3-4 行内容；超出折叠
- 表单 label 左对齐，输入框全宽
- 操作按钮：主操作一个全宽；多操作用 2 列网格或底部固定条