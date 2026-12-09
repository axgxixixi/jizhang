package com.jianji.app.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * 简记配色（液态玻璃版）。
 *
 * 视觉语言从「暖白纸感 + 植物绿」改为「冷白 / 银灰中性玻璃」：
 * 玻璃材质靠透出下层色晕成立，所以页面底色、卡片底色不再是纯色块，
 * 而是低透明度的玻璃层（材质本身见 [Glass.kt]）。
 *
 * **这里保留的全部色名都是历史符号**：组件里已经按这些名字引用，
 * 所以不删名、只改值——所有旧引用自动跟随新色调，不必逐个文件改 import。
 * 新代码请直接读 [glassTokens]（深浅模式自动切换），不要再新增这里的色名。
 *
 * 浅色组对应 [LightGlassTokens]，深色组对应 [DarkGlassTokens]。
 */

// —— 基础色（浅色） ——
/** 正文深色 */
val Ink = LightGlassTokens.ink

/** 次要文字 / 说明文字 */
val Muted = LightGlassTokens.inkMuted

/** 页面背景（玻璃后面透出来的底色） */
val Paper = LightGlassTokens.background

/** 卡片背景（玻璃体本身） */
val CardWhite = LightGlassTokens.fill

/** 分隔线（玻璃上用极低透明度的墨色，而不是实色灰） */
val LineSoft = LightGlassTokens.hairline.copy(alpha = 0.08f)

/** 浅色填充（输入框、药丸标签等） */
val FillSoft = LightGlassTokens.fill.copy(alpha = 0.30f)

// —— 主色（保留植物绿作为品牌强调色） ——
/** 主色：深绿，用于金额卡片、主按钮 */
val Green = LightGlassTokens.accent

/** 主色文字（比主色略亮，用于可点击文字） */
val GreenText = LightGlassTokens.accent

/** 浅绿底 */
val GreenSoft = LightGlassTokens.accentSoft

/** 图标底色 */
val GreenIconBg = LightGlassTokens.accentSoft.copy(alpha = 0.6f)

/** 深色卡片上的浅绿文字 */
val GreenOnDark = Color(0xFFD8E6DE)

/** 收入金额文字（深色卡片上） */
val IncomeOnDark = Color(0xFFF0DFB4)

// —— 来源标识色 ——
val NeutralTagText = Color(0xFF4A5568)
val NeutralTagBg = Color(0xFFDDE3EC)

// —— 状态色 ——
/** 支出金额 */
val ExpenseRed = LightGlassTokens.expense

// —— 首页概览卡（玻璃卡上的中性渐变） ——
/** 首页 hero 卡的渐变三色（150° 对角渐变）。改为中性冷灰蓝，玻璃卡不再用深绿实底。 */
val HeroGreenTop = Color(0xFF3C4654)
val HeroGreenMid = Color(0xFF333C49)
val HeroGreenDeep = Color(0xFF283039)

/** hero 卡内的预算进度条（暖金，在深色底上）。 */
val BudgetBarGold = Color(0xFFE9C46A)

/** 强调绿（比主绿更亮，用于次级强调与筛选面板选中态）。 */
val AccentGreen = LightGlassTokens.accent

/** 收入金额的暖金色（与 ＋/− 符号双通道表达方向，不只靠颜色）。 */
val IncomeGold = LightGlassTokens.income

/** 异常状态橙（「通知读取权限」未运行等，比 WarningText 更醒目）。 */
val WarningOrange = LightGlassTokens.warning

/** 「待确认」分类徽标（暖橙底 + 橙字，深浅模式下都醒目）。 */
val PendingBadgeBg = LightGlassTokens.warning.copy(alpha = 0.16f)
val PendingBadgeFg = LightGlassTokens.warning

// —— 表单（登录 / 注册 / 重置密码） ——
/** 输入框底色（玻璃薄层） */
val FieldSurface = LightGlassTokens.fieldFill.copy(alpha = 0.55f)

/** 输入框描边（未聚焦常态） */
val FieldBorder = LightGlassTokens.fieldBorder.copy(alpha = 0.55f)

/** 占位符 / 弱图标（只用于"还没输入"的提示文字） */
val Faint = LightGlassTokens.faint

/** 表单错误态：描边与提示文字 */
val FieldErrorInk = LightGlassTokens.errorInk

/** 表单错误态：输入框底色（极浅的暖红） */
val FieldErrorSurface = LightGlassTokens.errorFill

// —— 深色模式 ——
val DarkBackground = DarkGlassTokens.background
val DarkSurface = DarkGlassTokens.fill
val DarkSurfaceVariant = DarkGlassTokens.fill.copy(alpha = 0.45f)
val DarkInk = DarkGlassTokens.ink
val DarkMuted = DarkGlassTokens.inkMuted
val DarkLine = DarkGlassTokens.hairline.copy(alpha = 0.12f)
val DarkGreen = DarkGlassTokens.accent
val DarkGreenContainer = DarkGlassTokens.accentSoft

/** 深色模式下的表单令牌（对应上面浅色组） */
val DarkFieldSurface = DarkGlassTokens.fieldFill.copy(alpha = 0.55f)
val DarkFieldBorder = DarkGlassTokens.fieldBorder.copy(alpha = 0.7f)
val DarkFaint = DarkGlassTokens.faint
val DarkFieldErrorInk = DarkGlassTokens.errorInk
val DarkFieldErrorSurface = DarkGlassTokens.errorFill
