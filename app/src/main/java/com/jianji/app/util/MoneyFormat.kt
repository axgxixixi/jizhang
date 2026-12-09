package com.jianji.app.util

/**
 * 金额格式化与用户输入解析。
 *
 * 全流程以「分」为单位的整数运算，展示时才转成人民币字符串，
 * 避免任何 Float/Double 参与金额计算。
 */
object MoneyFormat {

    /** 用户输入允许的最大金额：100 万元（分），与通知解析的上限保持一致。 */
    private const val MAX_INPUT_MINOR = 100_000_000L

    /** 把「分」格式化为带千分位的金额文本，如 123456 -> "1,234.56"。 */
    fun formatMinor(minor: Long): String {
        val negative = minor < 0
        val abs = if (negative) -minor else minor
        val yuan = abs / 100
        val cents = abs % 100
        val yuanText = yuan.toString()
            .reversed()
            .chunked(3)
            .joinToString(",")
            .reversed()
        val centsText = cents.toString().padStart(2, '0')
        return buildString {
            if (negative) append('-')
            append(yuanText)
            append('.')
            append(centsText)
        }
    }

    /** 带人民币符号，如 "¥1,234.56"。 */
    fun formatMinorWithSymbol(minor: Long): String = "¥" + formatMinor(minor)

    /**
     * 解析用户输入的金额文本为「分」。
     *
     * 校验规则（不满足返回 null）：
     * - 允许 0~2 位小数，不接受负号、空格、中文数字等；
     * - 结果必须大于 0；
     * - 不超过 [MAX_INPUT_MINOR]。
     *
     * @param input 用户输入，如 "12"、"12.5"、"12.50"、".5" 不合法（必须补 0）
     */
    fun parseUserInputToMinor(input: String): Long? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        // 只接受「整数部分（必填）+ 可选 0~2 位小数」
        val match = Regex("""^(\d{1,9})(?:\.(\d{0,2}))?$""").matchEntire(trimmed) ?: return null
        val yuan = match.groupValues[1].toLongOrNull() ?: return null
        val decimals = match.groupValues[2]
        val fraction = when (decimals.length) {
            0 -> 0L
            1 -> decimals.toLong() * 10
            else -> decimals.toLong()
        }
        val minor = yuan * 100 + fraction
        if (minor <= 0L || minor > MAX_INPUT_MINOR) return null
        return minor
    }
}