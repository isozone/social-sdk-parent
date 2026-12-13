/**
 * 全局统一色板常量
 * 所有组件、ECharts、inline style 中涉及的颜色都应引用此文件，确保视觉一致。
 * 与 src/styles/theme.css 中的 CSS 变量保持同值（亮色控制台体系：浅灰画布 + 腾讯云蓝强调）。
 */

// ===== 语义状态色 =====
export const COLORS = {
  success: '#2ba471',
  warning: '#e37318',
  danger: '#d54941',
  info: '#86909c',
}

// ===== 品牌色 =====
export const BRAND = {
  primary: '#0052d9',
  primary2: '#4b87ff',
  accent: '#266fe8',
}

// ===== 文本层级 =====
export const TEXT = {
  primary: '#1d2129',
  regular: '#4e5969',
  secondary: '#86909c',
  disabled: '#a8b0ba',
  muted: '#86909c',
}

// ===== 背景 / 边框 =====
export const BG = {
  soft: '#f7f8fa',
  subtle: '#ffffff',
  chat: '#f7f8fa',
  border: '#e7e9ec',
  borderSoft: '#f0f2f5',
}

// ===== Element Plus 派生色（与 theme.css --el-color-primary-light-* 对齐）=====
export const EL = {
  primaryLight9: '#e6f0ff',
  primaryLight7: '#b3d0ff',
}

// ===== 图表色板（对应 --chart-1..6：主色蓝系 + 语义辅助）=====
export const CHART = [
  '#0052d9', // chart-1: 主色蓝
  '#4b87ff', // chart-2: 亮蓝
  '#f5a623', // chart-3: 琥珀（语义警示）
  '#2ba471', // chart-4: 绿（语义成功）
  '#d54941', // chart-5: 红（语义危险）
  '#86909c', // chart-6: 中性灰
]

// ===== Element Plus 业务色（兼容旧代码）=====
export const EL_COLORS = {
  success: '#2ba471',
  warning: '#e37318',
  danger: '#d54941',
  info: '#86909c',
}
