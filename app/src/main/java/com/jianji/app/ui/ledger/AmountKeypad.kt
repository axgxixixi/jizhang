package com.jianji.app.ui.ledger

import com.jianji.app.util.MoneyFormat

/**
 * 记一笔面板的金额输入规则（纯逻辑，可 JVM 单测）。
 *
 * 输入来自**系统输入法**（不再是自绘键盘）：[sanitize] 在每次输入时过滤——
 * 只留数字与一个小数点，整数最多 7 位、小数最多 2 位（与设计稿的输入语义一致）。
 * [toCents] 直接复用 [MoneyFormat.parseUserInputToMinor]：它已经定义了
 * "什么算合法金额"（0~2 位小数、> 0、上限 100 万元）——表单校验与输入校验
 * 因此不会分叉（"12." 这类"正在输入"的中间态按 12.00 解析）。
 */
object AmountKeypad {

    /** 整数位上限（设计稿：最多 7 位数字）。 */
    private const val MAX_INT_DIGITS = 7

    /** 小数位上限。 */
    private const val MAX_DECIMALS = 2

    /**
     * 过滤输入法的原始文本（每次 onValueChange 都过一遍）：
     * - 只保留数字与小数点（中文句号 / 全角点折成半角，千分位逗号等直接剔除）；
     * - 只认第一个小数点，之后的内容按小数位截取；
     * - 整数位截到 [MAX_INT_DIGITS]，小数位截到 [MAX_DECIMALS]；
     * - 以小数点开头自动补前导 0（".5" → "0.5"）；
     * - 结尾的小数点保留（"12." 是"正在输入小数"，不能吃掉）。
     */
    fun sanitize(raw: String): String {
        val cleaned = raw
            .replace('。', '.')
            .replace('．', '.')
            .filter { it.isDigit() || it == '.' }
        val dot = cleaned.indexOf('.')
        if (dot < 0) return cleaned.take(MAX_INT_DIGITS)
        val intPart = cleaned.take(dot).take(MAX_INT_DIGITS).ifEmpty { "0" }
        val decPart = cleaned.substring(dot + 1).filter { it.isDigit() }.take(MAX_DECIMALS)
        return if (decPart.isEmpty()) "$intPart." else "$intPart.$decPart"
    }

    /**
     * 输入文本 → 分；空 / 0 / 非法 / 超过上限返回 null（提交按钮禁用）。
     */
    fun toCents(input: String): Long? = MoneyFormat.parseUserInputToMinor(input)
}