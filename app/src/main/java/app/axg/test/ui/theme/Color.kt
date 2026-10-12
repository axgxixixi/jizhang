package app.axg.test.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * 设计稿色板（记录页面.html 的 :root）。
 *
 * 刻意保持小集合：这套界面几乎只用「纸白底 + 细边框 + 墨绿/砖红」，
 * 颜色多了反而会走味。
 */
val PaperBg = Color(0xFFF7F7F5) // 页面背景（米白）
val PaperSurface = Color(0xFFFFFFFF) // 卡片 / 弹窗表面
val PaperBorder = Color(0xFFE6E4DF) // 1px 边框（设计稿里几乎所有结构都靠它）
val BorderStrong = Color(0xFFCFCDC7) // 边框的按压态
val Ink = Color(0xFF1F1F1D) // 正文
val InkDim = Color(0xFF6B6B66) // 次要文字
val Accent = Color(0xFF2F6F5E) // 墨绿：主色，同时也是「收入」色
val AccentSoft = Color(0xFFF2F7F5) // 选中态的浅绿底
val Expense = Color(0xFFB4453A) // 砖红：支出
val TagBg = Color(0xFFF0EFEC) // 方形文字标签底
val DangerSoft = Color(0xFFF7ECEA) // 危险操作的浅底

/**
 * 认证页色板（Anthropic 风格）。
 *
 * 认证页（登录 / 注册 / 忘记密码）是对外的"门面"，刻意与主界面的
 * 墨绿纸感区分开：象牙白底 + 陶土橙 + 近黑衬线标题。
 */
val AnthropicBg = Color(0xFFFAF9F5) // 象牙白页面底
val AnthropicSurface = Color(0xFFFFFFFF) // 输入框 / 按钮表面
val AnthropicBorder = Color(0xFFE4E1D8) // 暖灰细边框
val AnthropicInk = Color(0xFF191919) // 近黑正文（衬线标题同色）
val AnthropicInkDim = Color(0xFF78766E) // 暖灰次要文字 / 占位符
val AnthropicAccent = Color(0xFFD97757) // 陶土橙：主按钮 / 聚焦 / 链接
val AnthropicAccentSoft = Color(0xFFF5EAE4) // 浅陶土底
val AnthropicDanger = Color(0xFFB4453A) // 错误
val AnthropicDangerSoft = Color(0xFFF9EDEB) // 错误横幅底
val AnthropicInfoSoft = Color(0xFFF0EEE6) // 中性信息横幅底（Claude 的浅米灰）