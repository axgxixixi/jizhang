package app.axg.test.data.ledger

/**
 * 金额处理：内部一律「分」（Long），只在与用户交互的两个边界转字符串。
 *
 * 解析刻意严格：最多两位小数、单段数字——记账金额宁可让用户改，
 * 也不要"帮"他猜（`1.2.3` 这类输入直接判非法）。
 */
object Money {

    /** 分 → 显示串："8.80"、"12,345.00"（千分位，对齐设计稿）。 */
    fun format(cents: Long): String {
        val sign = if (cents < 0) "-" else ""
        val abs = if (cents < 0) -cents else cents
        val yuan = abs / 100
        val fen = abs % 100
        return "$sign${group(yuan)}.${fen.toString().padStart(2, '0')}"
    }

    /** 带方向符号的金额："+3,500.00" / "-32.00"（列表右侧用）。 */
    fun formatSigned(cents: Long, isIncome: Boolean): String =
        (if (isIncome) "+" else "-") + format(if (cents < 0) -cents else cents)

    /**
     * 解析用户输入的金额（元）→ 分。支持全角数字/小数点、千分位逗号、
     * 前缀 ¥/￥。非法输入返回 null（由 UI 提示）。
     */
    fun parseInput(raw: String): Long? {
        val cleaned = normalizeDigits(raw.trim())
            .replace(",", "")
            .removePrefix("¥")
            .removePrefix("￥")
        if (cleaned.isEmpty() || cleaned.length > 12) return null

        val match = Regex("""^(\d{1,9})(?:\.(\d{1,2}))?$""").find(cleaned) ?: return null
        val yuan = match.groupValues[1].toLongOrNull() ?: return null
        val frac = match.groupValues[2]
        val fen = if (frac.isEmpty()) 0L else frac.padEnd(2, '0').toLong()
        return yuan * 100 + fen
    }

    private fun group(value: Long): String {
        val s = value.toString()
        val sb = StringBuilder(s.length + s.length / 3)
        for ((i, c) in s.withIndex()) {
            if (i > 0 && (s.length - i) % 3 == 0) sb.append(',')
            sb.append(c)
        }
        return sb.toString()
    }
}

/**
 * 全角数字/小数点归一。部分定制 ROM 的通知文本会出全角字符
 * （"１２３４５．６７"），金额解析前必须先过这里。
 */
internal fun normalizeDigits(raw: String): String = buildString(raw.length) {
    for (c in raw) {
        append(
            when {
                c in '０'..'９' -> '0' + (c - '０')
                c == '．' -> '.'
                else -> c
            }
        )
    }
}