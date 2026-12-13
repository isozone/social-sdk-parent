# DESIGN.md — AI鱼多宝 · 闲鱼多账号智能运营平台

> Design system for the Xianyu Manager admin UI. Built on the **腾讯云控制台亮色体系** —
> 浅灰画布、白色卡片、1px 发丝边框、单一品牌蓝强调、固定左侧菜单 + 顶部 Header。
> 数据密集、克制、可长时间盯盘。
>
> Agent rule: read this file before touching any `.vue` file. All colors/shadows/radii
> MUST come from the CSS custom properties defined in `src/styles/theme.css`.

## 1. Visual Theme & Atmosphere

- **Light-first operations console.** `#f3f5f9` 画布 + 纯白卡片，层次靠边框和间距，不靠重投影。
- 主色 `#0052d9`（腾讯云蓝）只出现在：主操作按钮、激活导航、聚焦环、链接、品牌标记 —— **绝不做装饰**。
- 侧边栏固定 220px（可收起 64px），顶栏 56px；页面自带滚动区（`.page-root`），外壳不滚动。
- 密度优先：表格/工具栏紧凑（12–16px 内边距），字号 12–14px；数字用 mono + tabular-nums。

## 2. Color Palette & Roles

| Token | Hex | Role |
|---|---|---|
| `--bg-canvas` | `#f3f5f9` | 页面画布（body、内容区底色） |
| `--bg-surface-1` | `#ffffff` | 卡片、面板、表格容器、侧边栏、顶栏 |
| `--bg-surface-2` | `#f7f8fa` | 表头、hover 填充、输入框内嵌区、分组底 |
| `--bg-surface-3` | `#ffffff` | 弹层、下拉、抽屉 |
| `--border-hairline` | `#e7e9ec` | 卡片/表格/分隔线（1px） |
| `--border-hairline-strong` | `#d4d7db` | 输入框边框、hover 边框、滚动条 |
| `--text-1` | `#1d2129` | 标题、主数据 |
| `--text-2` | `#4e5969` | 正文、次级数据 |
| `--text-3` | `#86909c` | 说明、占位、弱标签 |
| `--brand` | `#0052d9` | 主操作、激活导航、聚焦环、链接 |
| `--brand-hover` | `#266fe8` | 主色 hover |
| `--brand-soft` | `#e6f0ff` | 主色浅底（激活菜单、tag、图标 chip） |
| `--color-success` | `#2ba471` | 已发货 / 完成 / ACTIVE |
| `--color-warning` | `#e37318` | 待处理 / 临期 / 冷却 |
| `--color-danger` | `#d54941` | 失败 / 过期 / 危险操作 |
| `--color-info` | `#86909c` | 中性状态 |

语义色规则：success/warning/danger **只**用于状态标签、指标增减、图标 chip，不做卡片大底。

## 3. Typography

| Level | Size/Weight | Tracking | Use |
|---|---|---|---|
| Page title | 20px / 600 | -0.4px | `.page-head__title` |
| Card title | 16px / 600 | -0.2px | `.card-title` |
| Body | 14px / 400 | 0 | 表格、表单、默认正文 |
| Caption | 12px / 400 | 0 | `.card-sub`、标签、辅助说明 |
| Metric | 26px / 700 | -0.5px | `.metric-value`、仪表盘 KPI |
| Mono | 12.5px | 0 | ID、Cookie、邮箱、Token、日志行 |

Font stack: `-apple-system, "PingFang SC", "Segoe UI", "Microsoft YaHei", sans-serif`；mono：`"SF Mono", "JetBrains Mono", Menlo, Consolas, monospace`。

## 4. Component Stylings

- **Card**：白底、1px `--border-hairline`、圆角 8px、`0 1px 2px rgba(29,33,41,.04)` 微影；hover 边框转 `--border-hairline-strong`，无位移动画。
- **Table**：表头 `--bg-surface-2` + 12px 弱字色；行 hover `#f5f8ff`；行分隔 `--border-hairline`；容器白底。
- **Primary button**：`--brand` 实底 + 白字，圆角 6px；hover `--brand-hover`。Secondary：白底 + `--border-hairline-strong`，hover 变浅蓝底。
- **Input/select**：白底 + 1px `--border-hairline-strong`；聚焦 = 1px `--brand` + 3px `rgba(0,82,217,.12)` 外环。
- **Sidebar**：白底、右侧 1px 分隔；分组标题 11px 弱字色；菜单项高 38px、圆角 6px；hover `#f3f5f9`；激活 `#e6f0ff` 底 + `#0052d9` 字 + 左侧 3px 竖条。
- **Header**：白底 56px、底边 1px；左侧品牌区宽度与侧边栏对齐；中间面包屑；右侧图标按钮（浏览器配置/大屏/通知）+ 用户下拉。
- **Tag/status-badge**：圆角 4px，tint 底 + 语义字色（如成功 `#e8f7f0` / `#1d8a5c`）。
- **Dialog/dropdown**：白底、圆角 8px、发丝边框、`0 6px 24px rgba(29,33,41,.12)`。

## 5. Layout Principles

- 固定外壳：顶栏 56px + 左侧 220px（<1200px 自动收起为 64px 图标态）；内容区自带滚动。
- 间距刻度：4/8/12/16/24/32。页面内边距 16px；卡片内边距 20px；工具栏间距 10px。
- 工具栏：左筛选、右主操作；表格撑满剩余高度并内部滚动。
- 菜单结构集中在 `layouts/MainLayout.vue` 的 `menuGroups`，面包屑/标题自动派生 —— 新增页面只改这一处。

## 6. Depth & Elevation

扁平层级，阴影只给浮层：弹窗/抽屉 `0 6px 24px rgba(29,33,41,.12)`；气泡 `0 4px 16px rgba(29,33,41,.10)`。
卡片靠 1px 边框 + 极轻投影，不叠加重阴影。

## 7. Do's and Don'ts

- DO 使用语义 token；DO NOT 在 `.vue` 里硬编码 hex。
- DO 只用一个强调色；DO NOT 引入新色相（橙/红仅作语义）。
- DO NOT 在白卡上再套深色底或大面积渐变按钮。
- DO NOT 卡片圆角 > 12px、DO NOT 用发光/扫描线/角框装饰。
- 空状态：图标 + 弱字色文案居中，不堆插画。

## 8. Responsive Behavior

Console-first：内容最小宽度 1200px；<1200px 侧边栏自动收起为图标态；表格横向滚动，单元格不换行。
登录页 <860px 隐藏品牌区，只留表单卡。

## 9. Agent Prompt Guide

Palette quick ref：canvas `#f3f5f9`，surface `#ffffff / #f7f8fa`，border `#e7e9ec`，text `#1d2129 / #4e5969 / #86909c`，accent `#0052d9`（hover `#266fe8`，soft `#e6f0ff`），success `#2ba471`，warning `#e37318`，danger `#d54941`。

Prompt: "Build/adjust this page in the Tencent Cloud console light style per DESIGN.md: light-gray canvas with white cards and hairline borders, single blue accent, fixed left sidebar + top header, compact data density, mono for IDs."
